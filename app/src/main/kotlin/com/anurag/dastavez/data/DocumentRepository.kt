package com.anurag.dastavez.data

import android.content.Context
import android.net.Uri
import com.anurag.dastavez.core.backup.BackupArchive
import com.anurag.dastavez.core.backup.BackupDocument
import com.anurag.dastavez.core.classify.Categories
import com.anurag.dastavez.core.classify.CategoryMatcher
import com.anurag.dastavez.core.classify.Classification
import com.anurag.dastavez.core.classify.ClassificationInput
import com.anurag.dastavez.core.classify.ClassifierChain
import com.anurag.dastavez.core.classify.OwnerMatcher
import com.anurag.dastavez.core.classify.OwnerProfile
import com.anurag.dastavez.core.classify.Ownership
import com.anurag.dastavez.core.classify.RuleBasedClassifier
import com.anurag.dastavez.core.classify.Vehicle
import com.anurag.dastavez.core.classify.VehicleIds
import com.anurag.dastavez.core.classify.VehicleNames
import com.anurag.dastavez.core.meaning.Confidence
import com.anurag.dastavez.core.meaning.Judge
import com.anurag.dastavez.core.meaning.Judgement
import com.anurag.dastavez.core.meaning.MeaningLabels
import com.anurag.dastavez.model.Recognition
import java.io.File
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** A copied file waiting for the user to confirm its details. */
data class DocumentDraft(
    val file: StoredFile,
    val text: String,
    val suggestion: Classification?,
    val warning: String? = null,
    /** Where the scan found it, or null when the user added it. */
    val foundPath: String? = null,
    /** What it could be instead, when the rules and the model disagree. */
    val alternative: Classification? = null,
)

data class RestoreResult(val added: Int, val skipped: Int)

/** REPOSITORY: the only class that combines files, the database and classification. */
class DocumentRepository(
    private val context: Context,
    private val dao: DocumentDao,
    private val found: FoundFileDao,
    private val files: FileStore,
    private val pages: PageReader,
    private val judge: Judge,
    private val aiOnly: ClassifierChain,
    private val settings: AppSettings,
    private val recognition: Recognition,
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
            val input = input(text, stored.originalName)
            val judgement = judge.judge(input)
            if (judgement.classification != null) {
                DocumentDraft(stored, text, judgement.classification, warning, alternative = judgement.alternative)
            } else {
                val result = aiOnly.classify(input)
                DocumentDraft(stored, text, result.classification, warning ?: result.warning)
            }
        }
    }

    /** Lists hold files without their text. This reads the whole row. */
    suspend fun complete(file: FoundFileEntity): FoundFileEntity = found.find(file.path) ?: file

    /** Whose paper a listed file is. */
    suspend fun ownership(listed: FoundFileEntity): Ownership? {
        val file = complete(listed)
        val match = file.suggestion() ?: return null
        val vehicle = settings.profile.vehicles.firstOrNull { it.number == match.vehicleNumber }
        // The row does not say how the vehicle was recognized, so that is worked out again.
        val byName = vehicle != null && !VehicleIds.appearsIn(file.text, vehicle.number) && VehicleNames.appearsIn("${file.text}\n${file.name}", vehicle.name)
        return OwnerMatcher.check(match.copy(byVehicleName = byName), file.text, settings.profile)
    }

    suspend fun prepare(file: FoundFileEntity): DocumentDraft = withContext(Dispatchers.IO) {
        val full = complete(file)
        val stored = files.import(File(full.path))
        keepOnlyIfSuccessful(stored) { DocumentDraft(stored, full.text, full.suggestion(), foundPath = full.path) }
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
        learned = null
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
        learned = null
        found.markSaved(draft.file.sha256)
        return id
    }

    /**
     * Saves the found files that are clearly the user's own, and nothing else.
     * Checking again each time means a new name or vehicle number also works for older results.
     */
    suspend fun autoSave(onProgress: (Int, Int) -> Unit = { _, _ -> }): List<DocumentEntity> {
        recheckWaiting(onProgress)
        recheckSaved()
        if (!settings.autoSave || !settings.profile.isSet) return emptyList()
        return found.pathsWithStatus(FoundFileEntity.SUGGESTED).mapNotNull { path -> found.find(path)?.let { autoSave(it) } }
    }

    /** Saves one file right away, so an interrupted scan keeps what it has done. Null when it is not clearly the user's. */
    suspend fun autoSave(item: FoundFileEntity): DocumentEntity? = saving.withLock {
        val profile = settings.profile
        if (!settings.autoSave || !profile.isSet) return@withLock null
        val input = input(item.text, item.name)
        val judgement = judgementOf(item, input)
        val match = judgement.classification ?: return@withLock null
        val owner = OwnerMatcher.check(match, item.text, profile)
        if (!Judge.maySaveAlone(judgement, owner, settings.autoSaveLevel, recognition.inUse, input.existingCategories)) return@withLock null
        try {
            val draft = prepare(item)
            val id = save(draft, match.title, match.category, match.type, match.expiry, match.vehicleNumber)
            settings.autoSaved = settings.autoSaved + id
            dao.findByHash(draft.file.sha256)
        } catch (_: IOException) {
            null // Already saved, or the file is gone.
        }
    }

    /** Uses the stored decision, but reads vehicle and dates again, because the user's details may have changed. */
    private fun judgementOf(item: FoundFileEntity, input: ClassificationInput): Judgement {
        return Judgement(
            classification = rules.describe(item.type, input, item.recognizedBy)?.let { Judge.named(it, item.title) } ?: item.suggestion(),
            confidence = Confidence.entries.firstOrNull { it.name == item.confidence } ?: Confidence.GOOD,
            alternative = item.alternative.ifBlank { null }?.let { rules.describe(it, input, Classification.Source.MODEL) },
        )
    }

    /** Judges found files together and remembers which ones still need the second opinion. */
    suspend fun judge(items: List<FoundFileEntity>): List<FoundFileEntity> {
        val judgements = judge.judgeAll(items.map { input(it.text, it.name) })
        val (later, done) = items.indices.partition { judgements[it].pending }
        val before = settings.unjudged
        val after = before - done.map { items[it].path }.toSet() + later.map { items[it].path }
        if (after != before) settings.unjudged = after
        return items.mapIndexed { index, item -> item.sorted(judgements[index]) }
    }

    /**
     * Sorts the waiting files again when the rules improved, or someone else gives the second opinion now.
     * Otherwise only files that the AI service has not seen yet are shown to it.
     * Phones stop long work in the background, so finished files are remembered and the next round continues from there.
     */
    private suspend fun recheckWaiting(onProgress: (Int, Int) -> Unit) {
        val second = recognition.id
        val current = "${RuleBasedClassifier.VERSION}-$second"
        val everything = settings.sortedWith != current
        val missed = settings.unjudged
        if (!everything && (missed.isEmpty() || !recognition.canAskService)) return
        val onlyRulesChanged = settings.sortedWith.substringAfter('-', "") == second
        if (everything && settings.resortingFor != current) {
            settings.resorted = emptySet()
            settings.resortingFor = current
        }
        val done = if (everything) settings.resorted.toMutableSet() else mutableSetOf()
        val waiting = (found.pathsWithStatus(FoundFileEntity.UNSURE) + found.pathsWithStatus(FoundFileEntity.SUGGESTED)).filter { everything || it in missed }
        for (group in waiting.filter { it !in done }.chunked(recognition.groupSize)) {
            coroutineContext.ensureActive()
            onProgress(waiting.count { it in done }, waiting.size)
            val items = group.mapNotNull { found.find(it) }.filter { item ->
                // A second opinion is slow. When the rules still say the same, its earlier answer holds.
                val before = if (item.source == Classification.Source.RULES.name) item.type else null
                val sameAnswer = onlyRulesChanged && item.path !in missed && rules.classify(input(item.text, item.name))?.type == before
                !sameAnswer
            }
            judge(items).forEach { found.put(it) }
            done += group
            if (everything && (done.size % 10 == 0 || group.size > 1)) settings.resorted = done
            if (!everything && !recognition.canAskService) return // It failed again. The rest waits for the next scan.
        }
        settings.unjudged = settings.unjudged.intersect(waiting.toSet()) // Without files that were saved or removed.
        if (!everything) return
        settings.sortedWith = "${RuleBasedClassifier.VERSION}-${recognition.id}" // The model may have failed meanwhile.
        settings.resorted = emptySet()
        settings.resortingFor = ""
    }

    /**
     * Older rules took tickets and forms for ID cards, and some policies for a PUC. They also missed when a policy ends.
     * Once per rule version, those are put right.
     * A paper that the user renamed is left alone, and so is one that the rules no longer know.
     */
    private suspend fun recheckSaved() {
        if (settings.savedCheckedWith == RuleBasedClassifier.VERSION) return
        for (document in dao.getAll()) {
            val noExpiry = document.type in setOf("Insurance", "RC", "Driving Licence") && document.expiryEpochDay == null
            val untouched = document.title == document.type || document.title == "${document.category} ${document.type}"
            val mayBeWrong = untouched && (document.type in RuleBasedClassifier.idCards || document.type == "PUC" || document.type == "Insurance")
            if (!noExpiry && !mayBeWrong) continue
            val now = rules.classify(input(document.text, document.title)) ?: continue
            if (now.type == document.type) {
                if (noExpiry && now.expiry != null && now.vehicleNumber == document.vehicleNumber) dao.update(document.copy(expiryEpochDay = now.expiry?.toEpochDay()))
                continue
            }
            if (!mayBeWrong) continue
            learned = null
            dao.update(document.copy(title = now.title, category = now.category, type = now.type, expiryEpochDay = now.expiry?.toEpochDay()))
        }
        learned = null
        settings.savedCheckedWith = RuleBasedClassifier.VERSION
    }

    /** The user settled a disagreement about what a file is. Whose it is may still be open. */
    suspend fun settle(listed: FoundFileEntity, type: String): DocumentEntity? {
        val item = complete(listed)
        val input = input(item.text, item.name)
        val decided = rules.describe(type, input, Classification.Source.RULES)
            ?: MeaningLabels.all.firstOrNull { it.type == type }?.category?.let {
                Classification(type, CategoryMatcher.reuseOrCreate(it, input.existingCategories), type, source = Classification.Source.MODEL)
            } ?: return null
        val settled = item.sorted(Judgement(decided, Confidence.STRONG))
        found.put(settled)
        return autoSave(settled)
    }

    suspend fun undoAutoSave(ids: Set<Long> = settings.autoSaved) {
        dao.getAll().filter { it.id in ids }.forEach {
            delete(it)
            found.reopen(it.sha256)
        }
        settings.autoSaved = settings.autoSaved - ids
    }

    /** Links older documents to a vehicle once its number is known. A number that is already set is never changed. */
    suspend fun linkVehicles() {
        val own = ownVehicles(dao.getAll())
        dao.getAll().filter { it.type in RuleBasedClassifier.vehicleTypes }.forEach { document ->
            if (settings.profile.vehicles.any { it.number == document.vehicleNumber }) return@forEach
            val vehicle = own.entries.firstOrNull { VehicleIds.appearsIn(document.text, it.key) }?.value
                ?: (if (document.vehicleNumber == null) VehicleNames.find(document.text, document.title, own) else null)
                ?: return@forEach
            learned = null
            dao.update(document.copy(vehicleNumber = vehicle.number, category = vehicle.kind))
        }
        learned = null
    }

    /**
     * A new or renamed vehicle can explain files that are already waiting. The rules look at all of them.
     * The slower model only checks the few that match by name.
     */
    suspend fun matchWaitingToVehicles() {
        val base = input("", "")
        for (path in found.pathsWithStatus(FoundFileEntity.UNSURE) + found.pathsWithStatus(FoundFileEntity.SUGGESTED)) {
            val item = found.find(path) ?: continue
            val input = base.copy(text = item.text, fileName = item.name)
            val sorted = when {
                item.status == FoundFileEntity.UNSURE ->
                    if (rules.classify(input)?.byVehicleName == true) item.sorted(judge.judge(input)) else null
                item.type in RuleBasedClassifier.vehicleTypes -> judgementOf(item, input).classification?.let { now ->
                    // A doubt about what it is stays, also when its vehicle is now known.
                    val byName = now.byVehicleName && item.vehicleNumber != now.vehicleNumber
                    val checked = if (byName) judge.judge(input) else null
                    if (checked?.classification != null && item.alternative.isBlank()) item.sorted(checked)
                    else item.copy(title = now.title, category = now.category, vehicleNumber = now.vehicleNumber)
                }
                else -> null
            }
            if (sorted != null && sorted != item) found.put(sorted)
        }
    }

    /** The user corrected a vehicle. Its papers move along, or they would no longer match the plate. */
    suspend fun changeVehicle(old: Vehicle, new: Vehicle) {
        dao.getAll().filter { it.vehicleNumber == old.number }.forEach { document ->
            learned = null
            dao.update(
                document.copy(
                    vehicleNumber = new.number,
                    category = if (document.category == old.kind) new.kind else document.category,
                    title = if (document.title.startsWith("${old.kind} ")) new.kind + document.title.removePrefix(old.kind) else document.title,
                ),
            )
        }
        learned = null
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

    /** Which waiting files contain each word. Two letters appear inside too many other words to mean anything. */
    suspend fun waitingWithWords(words: List<String>): Map<String, Set<String>> =
        words.filter { it.length >= 3 }.associateWith { found.waitingWithText(it).toSet() }

    /** Waiting files with the user's full name in their text, also those of an unknown kind. */
    suspend fun waitingWithName(): Set<String> {
        val name = settings.profile.name.filter { it != '%' && it != '_' }.trim()
        return if (OwnerMatcher.needsFullName(name)) emptySet() else found.waitingWithText(name).toSet()
    }

    suspend fun ignore(paths: List<String>) =
        paths.chunked(500).forEach { found.setStatus(it, FoundFileEntity.IGNORED) }

    /** Takes back an answer such as "Not mine". */
    suspend fun putBack(files: List<FoundFileEntity>) = files.groupBy { it.status }.forEach { (status, same) ->
        same.map { it.path }.chunked(500).forEach { found.setStatus(it, status) }
    }

    suspend fun forgetIgnored() = found.forgetIgnored()

    suspend fun discard(draft: DocumentDraft) = withContext(Dispatchers.IO) { files.delete(draft.file.storedName) }

    suspend fun update(document: DocumentEntity) {
        dao.update(document)
        learned = null
    }

    suspend fun delete(document: DocumentEntity) = withContext(Dispatchers.IO) {
        dao.delete(document)
        learned = null
        files.delete(document.storedName)
    }

    suspend fun input(text: String, fileName: String): ClassificationInput {
        val profile = settings.profile
        val known = learned?.takeIf { it.first == profile }?.second ?: dao.getAll().let { saved ->
            ClassificationInput("", "", categories(saved), vehicleCategories(saved), ownVehicles(saved)).also { learned = profile to it }
        }
        return known.copy(text = text, fileName = fileName)
    }

    /**
     * What the saved documents teach the rules. Working it out reads the text of every document, so a scan of
     * hundreds of files must not repeat it for each one. Forgotten whenever a document changes.
     */
    @Volatile private var learned: Pair<OwnerProfile, ClassificationInput>? = null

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
        learned = null
        RestoreResult(restored.size, skipped)
    }

    private fun toBackup(d: DocumentEntity) = BackupDocument(
        d.storedName, d.title, d.category, d.type, d.mimeType, d.sha256, d.text, d.vehicleNumber, d.expiryEpochDay, d.favourite, d.addedAt,
        d.chosenAsMain, d.standsAlone,
    )

    private fun fromBackup(d: BackupDocument, storedName: String) = DocumentEntity(
        title = d.title, category = d.category, type = d.type, storedName = storedName, mimeType = d.mimeType,
        sha256 = d.sha256, text = d.text, vehicleNumber = d.vehicleNumber, expiryEpochDay = d.expiryEpochDay,
        favourite = d.favourite, addedAt = d.addedAt, chosenAsMain = d.chosenAsMain, standsAlone = d.standsAlone,
    )

    companion object {
        /** A category exists because it is a default or a document uses it. */
        fun categories(documents: List<DocumentEntity>): List<String> =
            (Categories.defaults + documents.map { it.category }.sorted()).distinct()
    }
}

/** Stores a judgement in the row. A null classification puts the file under "Not sure". */
fun FoundFileEntity.sorted(judgement: Judgement): FoundFileEntity {
    val match = judgement.classification
    return copy(
        status = if (match == null) FoundFileEntity.UNSURE else FoundFileEntity.SUGGESTED,
        title = match?.title ?: name.substringBeforeLast('.'),
        category = match?.category.orEmpty(),
        type = match?.type.orEmpty(),
        vehicleNumber = match?.vehicleNumber,
        expiryEpochDay = match?.expiry?.toEpochDay(),
        confidence = judgement.confidence.name,
        alternative = judgement.alternative?.type.orEmpty(),
        source = match?.source?.name.orEmpty(),
    )
}

fun FoundFileEntity.suggestion(): Classification? =
    if (category.isBlank()) null
    else Classification(
        title = title, category = category, type = type, expiry = expiryEpochDay?.let(LocalDate::ofEpochDay),
        vehicleNumber = vehicleNumber, source = recognizedBy,
    )

/** Files found by older versions do not say it. Only the rules worked then. */
private val FoundFileEntity.recognizedBy: Classification.Source
    get() = Classification.Source.entries.firstOrNull { it.name == source } ?: Classification.Source.RULES
