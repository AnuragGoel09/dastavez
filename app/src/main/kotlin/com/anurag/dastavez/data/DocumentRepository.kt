package com.anurag.dastavez.data

import android.content.Context
import android.net.Uri
import com.anurag.dastavez.core.backup.BackupArchive
import com.anurag.dastavez.core.backup.BackupDocument
import com.anurag.dastavez.core.classify.Categories
import com.anurag.dastavez.core.classify.Classification
import com.anurag.dastavez.core.classify.ClassificationInput
import com.anurag.dastavez.core.classify.ClassifierChain
import com.anurag.dastavez.core.classify.OwnerMatcher
import com.anurag.dastavez.core.classify.Ownership
import com.anurag.dastavez.core.classify.RuleBasedClassifier
import com.anurag.dastavez.core.classify.Vehicle
import com.anurag.dastavez.core.classify.VehicleIds
import java.io.File
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A copied file waiting for the user to confirm its details. */
data class DocumentDraft(
    val file: StoredFile,
    val text: String,
    val suggestion: Classification?,
    val warning: String? = null,
    /** Where the scan found it, or null when the user added it. */
    val foundPath: String? = null,
)

data class RestoreResult(val added: Int, val skipped: Int)

/** REPOSITORY: the only class that combines files, the database and classification. */
class DocumentRepository(
    private val context: Context,
    private val dao: DocumentDao,
    private val found: FoundFileDao,
    private val files: FileStore,
    private val pages: PageReader,
    private val classifier: ClassifierChain,
    private val aiOnly: ClassifierChain,
    private val settings: AppSettings,
) {
    private val rules = RuleBasedClassifier()

    /** A scan and the settings screen may both save. Taking turns stops them saving one paper twice. */
    private val saving = Mutex()

    val documents: Flow<List<DocumentEntity>> = dao.observeAll()
    val waiting: Flow<List<FoundFileEntity>> = found.observeWaiting()

    suspend fun prepare(uri: Uri): DocumentDraft = withContext(Dispatchers.IO) {
        val stored = files.import(uri)
        keepOnlyIfSuccessful(stored) {
            var warning: String? = null
            val text = try {
                pages.readText(files.file(stored.storedName))
            } catch (e: IOException) {
                warning = e.message // It can still be stored without its text.
                ""
            }
            val result = classifier.classify(input(text, stored.originalName))
            DocumentDraft(stored, text, result.classification, warning ?: result.warning)
        }
    }

    suspend fun prepare(file: FoundFileEntity): DocumentDraft = withContext(Dispatchers.IO) {
        val stored = files.import(File(file.path))
        keepOnlyIfSuccessful(stored) { DocumentDraft(stored, file.text, file.suggestion(), foundPath = file.path) }
    }

    private suspend fun keepOnlyIfSuccessful(stored: StoredFile, block: suspend () -> DocumentDraft): DocumentDraft {
        try {
            dao.findByHash(stored.sha256)?.let {
                found.markSaved(stored.sha256)
                throw IOException("Already saved as \"${it.title}\".")
            }
            return block()
        } catch (e: Exception) {
            files.delete(stored.storedName)
            throw e
        }
    }

    /** Runs only when the user asks. Returns null when the document must stay on the phone or AI does not know it. */
    suspend fun suggestWithAi(draft: DocumentDraft): DocumentDraft? {
        val result = aiOnly.classify(input(draft.text, draft.file.originalName))
        result.warning?.let { throw IOException(it) }
        return result.classification?.let { draft.copy(suggestion = it, warning = null) }
    }

    suspend fun save(
        draft: DocumentDraft, title: String, category: String, type: String, expiry: LocalDate?, vehicleNumber: String?,
    ): Long {
        val id = dao.insert(
            DocumentEntity(
                title = title.trim(),
                category = category.trim(),
                type = type,
                storedName = draft.file.storedName,
                mimeType = draft.file.mimeType,
                sha256 = draft.file.sha256,
                text = draft.text,
                vehicleNumber = vehicleNumber,
                expiryEpochDay = expiry?.toEpochDay(),
            ),
        )
        found.markSaved(draft.file.sha256)
        return id
    }

    /**
     * Saves the found files that are clearly the user's own, and nothing else.
     * Checking again each time means a new name or vehicle number also works for older results.
     */
    suspend fun autoSave(): List<DocumentEntity> {
        recheckWaiting()
        if (!settings.autoSave || !settings.profile.isSet) return emptyList()
        return found.withStatus(FoundFileEntity.SUGGESTED).mapNotNull { autoSave(it) }
    }

    /** Saves one file right away, so an interrupted scan keeps what it has done. Null when it is not clearly the user's. */
    suspend fun autoSave(item: FoundFileEntity): DocumentEntity? = saving.withLock {
        val profile = settings.profile
        if (!settings.autoSave || !profile.isSet) return@withLock null
        val match = rules.classify(input(item.text, item.name)) ?: return@withLock null
        if (OwnerMatcher.check(match, item.text, profile) != Ownership.MINE) return@withLock null
        try {
            val draft = prepare(item)
            val id = save(draft, match.title, match.category, match.type, match.expiry, match.vehicleNumber)
            settings.autoSaved = settings.autoSaved + id
            dao.findByHash(draft.file.sha256)
        } catch (_: IOException) {
            null // Already saved, or the file is gone.
        }
    }

    /** Applies better rules to files that an older version missed or put in the wrong place. */
    private suspend fun recheckWaiting() {
        if (settings.rulesVersion == RuleBasedClassifier.VERSION) return
        val waiting = found.withStatus(FoundFileEntity.UNSURE) + found.withStatus(FoundFileEntity.SUGGESTED)
        for (item in waiting) {
            val match = rules.classify(input(item.text, item.name))
            found.put(
                item.copy(
                    status = if (match == null) FoundFileEntity.UNSURE else FoundFileEntity.SUGGESTED,
                    title = match?.title ?: item.name.substringBeforeLast('.'),
                    category = match?.category.orEmpty(),
                    type = match?.type.orEmpty(),
                    vehicleNumber = match?.vehicleNumber,
                    expiryEpochDay = match?.expiry?.toEpochDay(),
                ),
            )
        }
        settings.rulesVersion = RuleBasedClassifier.VERSION
    }

    suspend fun undoAutoSave() {
        val ids = settings.autoSaved
        dao.getAll().filter { it.id in ids }.forEach {
            delete(it)
            found.reopen(it.sha256)
        }
        settings.autoSaved = emptySet()
    }

    /** Links older documents to a vehicle once its number is known. A number that is already set is never changed. */
    suspend fun linkVehicles() {
        val own = ownVehicles(dao.getAll())
        dao.getAll().filter { it.type in RuleBasedClassifier.vehicleTypes }.forEach { document ->
            if (settings.profile.vehicles.any { it.number == document.vehicleNumber }) return@forEach
            val vehicle = own.entries.firstOrNull { VehicleIds.appearsIn(document.text, it.key) }?.value ?: return@forEach
            dao.update(document.copy(vehicleNumber = vehicle.number, category = vehicle.kind))
        }
    }

    /** Saves many found files with their suggested details. Returns how many could not be saved. */
    suspend fun saveFound(items: List<FoundFileEntity>, onProgress: (Int) -> Unit): Int {
        var failed = 0
        items.forEachIndexed { index, item ->
            onProgress(index + 1)
            try {
                val draft = prepare(item)
                save(draft, item.title, item.category, item.type, item.expiryEpochDay?.let(LocalDate::ofEpochDay), item.vehicleNumber)
            } catch (_: IOException) {
                if (found.find(item.path)?.status != FoundFileEntity.SAVED) failed++
            }
        }
        return failed
    }

    suspend fun ignore(paths: List<String>) =
        paths.chunked(500).forEach { found.setStatus(it, FoundFileEntity.IGNORED) }

    suspend fun forgetIgnored() = found.forgetIgnored()

    suspend fun discard(draft: DocumentDraft) = withContext(Dispatchers.IO) { files.delete(draft.file.storedName) }

    suspend fun update(document: DocumentEntity) = dao.update(document)

    suspend fun delete(document: DocumentEntity) = withContext(Dispatchers.IO) {
        dao.delete(document)
        files.delete(document.storedName)
    }

    suspend fun input(text: String, fileName: String): ClassificationInput {
        val saved = dao.getAll()
        return ClassificationInput(text, fileName, categories(saved), vehicleCategories(saved), ownVehicles(saved))
    }

    /** Registration numbers from the profile, plus chassis numbers seen on papers of those vehicles. */
    private fun ownVehicles(saved: List<DocumentEntity>): Map<String, Vehicle> {
        val vehicles = settings.profile.vehicles.associateBy { it.number }
        val chassis = saved.filter { it.vehicleNumber in vehicles }.flatMap { document ->
            VehicleIds.all(document.text).filter { it.length == 17 }.map { it to vehicles.getValue(document.vehicleNumber!!) }
        }
        return vehicles + chassis
    }

    /** The user's own choice for a vehicle decides where its next papers go. */
    private fun vehicleCategories(saved: List<DocumentEntity>): Map<String, String> =
        saved.filter { it.type in RuleBasedClassifier.vehicleTypes }
            .flatMap { document -> VehicleIds.all(document.text).map { it to document.category } }.toMap()

    suspend fun backup(target: Uri, password: CharArray): Int = withContext(Dispatchers.IO) {
        val documents = dao.getAll()
        val out = context.contentResolver.openOutputStream(target, "wt") ?: throw IOException("Could not write the backup.")
        BackupArchive.write(out, password, documents.map(::toBackup)) { files.file(it.fileName).inputStream() }
        documents.size
    }

    suspend fun restore(source: Uri, password: CharArray): RestoreResult = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(source) ?: throw IOException("Could not open the backup.")
        val existing = dao.getAll().map { it.sha256 }.toMutableSet()
        val restored = mutableListOf<DocumentEntity>()
        var skipped = 0
        try {
            BackupArchive.read(input, password) { document ->
                val extension = FileTypes.extensionOf(document.mimeType)
                if (extension == null || !existing.add(document.sha256)) {
                    skipped++
                    null
                } else {
                    val entity = fromBackup(document, files.newName(extension))
                    restored += entity
                    files.file(entity.storedName).outputStream()
                }
            }
        } catch (e: Exception) {
            restored.forEach { files.delete(it.storedName) }
            throw e
        }
        restored.forEach { dao.insert(it); found.markSaved(it.sha256) }
        RestoreResult(restored.size, skipped)
    }

    private fun toBackup(d: DocumentEntity) = BackupDocument(
        d.storedName, d.title, d.category, d.type, d.mimeType, d.sha256, d.text, d.vehicleNumber, d.expiryEpochDay, d.favourite, d.addedAt,
    )

    private fun fromBackup(d: BackupDocument, storedName: String) = DocumentEntity(
        title = d.title, category = d.category, type = d.type, storedName = storedName, mimeType = d.mimeType,
        sha256 = d.sha256, text = d.text, vehicleNumber = d.vehicleNumber, expiryEpochDay = d.expiryEpochDay,
        favourite = d.favourite, addedAt = d.addedAt,
    )

    companion object {
        /** A category exists because it is a default or a document uses it. */
        fun categories(documents: List<DocumentEntity>): List<String> =
            (Categories.defaults + documents.map { it.category }.sorted()).distinct()
    }
}

fun FoundFileEntity.suggestion(): Classification? =
    if (category.isBlank()) null
    else Classification(
        title = title, category = category, type = type, expiry = expiryEpochDay?.let(LocalDate::ofEpochDay),
        vehicleNumber = vehicleNumber, source = Classification.Source.RULES,
    )
