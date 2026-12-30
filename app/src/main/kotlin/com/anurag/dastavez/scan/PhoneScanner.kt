package com.anurag.dastavez.scan

import android.os.Environment
import com.anurag.dastavez.core.classify.Classification
import com.anurag.dastavez.core.classify.OwnerMatcher
import com.anurag.dastavez.core.classify.Ownership
import com.anurag.dastavez.core.classify.RuleBasedClassifier
import com.anurag.dastavez.core.files.FileStamp
import com.anurag.dastavez.core.files.ScanRules
import com.anurag.dastavez.data.AppSettings
import com.anurag.dastavez.data.DocumentDao
import com.anurag.dastavez.data.DocumentEntity
import com.anurag.dastavez.data.DocumentRepository
import com.anurag.dastavez.data.FileStore
import com.anurag.dastavez.data.FileTypes
import com.anurag.dastavez.data.FoundFileDao
import com.anurag.dastavez.data.FoundFileEntity
import com.anurag.dastavez.data.PageReader
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

data class ScanProgress(val done: Int, val total: Int)

/** [saved] were clearly the user's own. [toCheck] were recognized but need an answer. */
data class ScanSummary(val saved: List<DocumentEntity>, val toCheck: List<FoundFileEntity>)

/**
 * Finds documents on the phone and suggests where they belong. It only reads files.
 * Results are stored one by one, so an interrupted scan continues where it stopped.
 * Classification uses the offline rules only. A scan never sends anything to AI.
 */
class PhoneScanner(
    private val documents: DocumentDao,
    private val found: FoundFileDao,
    private val files: FileStore,
    private val pages: PageReader,
    private val settings: AppSettings,
    private val repository: DocumentRepository,
) {
    private val rules = RuleBasedClassifier()
    private val lock = Mutex()
    private val mutableProgress = MutableStateFlow<ScanProgress?>(null)
    val progress: StateFlow<ScanProgress?> = mutableProgress.asStateFlow()

    suspend fun scan(): ScanSummary = lock.withLock {
        withContext(Dispatchers.IO) {
            try {
                mutableProgress.value = ScanProgress(0, 0)
                run()
            } finally {
                mutableProgress.value = null
            }
        }
    }

    private suspend fun run(): ScanSummary {
        val root = Environment.getExternalStorageDirectory()
        // Without this check, a storage problem would look as if every file had been deleted.
        if (root.listFiles() == null) throw IOException("Could not read the phone's storage.")

        val current = list(root)
        val diff = ScanRules.diff(found.stamps().map { FileStamp(it.path, it.size, it.modified) }, current)
        val recognized = mutableListOf<FoundFileEntity>()
        val saved = repository.autoSave().toMutableList() // Results of earlier, unfinished scans come first.
        diff.toRead.forEachIndexed { index, stamp ->
            coroutineContext.ensureActive()
            // Counts files finished in earlier runs too, so reopening the app does not restart the number.
            mutableProgress.value = ScanProgress(current.size - diff.toRead.size + index, current.size)
            try {
                val result = examine(stamp)
                if (result.status == FoundFileEntity.SUGGESTED) {
                    val document = repository.autoSave(result)
                    if (document != null) saved += document else recognized += result
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                // The file was removed or is locked right now. The next scan tries again.
            }
        }
        diff.gone.forEach { path ->
            val old = found.find(path) ?: return@forEach
            found.delete(path)
            found.forgetDuplicates(old.sha256) // A remaining copy is looked at again next time.
        }
        settings.lastScan = System.currentTimeMillis()
        saved += repository.autoSave() // A chassis number learned during this scan can settle earlier files.
        val hashes = saved.map { it.sha256 }.toSet()
        return ScanSummary(saved, recognized.filter { it.sha256 !in hashes })
    }

    private fun list(root: File): List<FileStamp> =
        root.walkTopDown()
            .onEnter { it == root || ScanRules.shouldEnter(it.relativeTo(root).invariantSeparatorsPath) }
            .filter { it.isFile && ScanRules.accepts(it.name, it.length(), settings.includePhotos) }
            .map { FileStamp(it.path, it.length(), it.lastModified()) }
            .toList()

    private suspend fun examine(stamp: FileStamp): FoundFileEntity {
        val file = File(stamp.path)
        val hash = files.hash(file)
        val base = FoundFileEntity(stamp.path, stamp.size, stamp.modified, hash, FoundFileEntity.UNSURE)
        val twin = found.findByHash(hash)?.takeIf { it.path != stamp.path }
        val result = when {
            documents.findByHash(hash) != null -> base.copy(status = FoundFileEntity.SAVED)
            twin != null && File(twin.path).exists() -> base.copy(status = FoundFileEntity.DUPLICATE)
            twin != null -> { // Moved or renamed: keep what was already decided.
                found.delete(twin.path)
                twin.copy(path = stamp.path, size = stamp.size, modified = stamp.modified)
            }
            else -> read(file, base)
        }
        found.put(result)
        return result
    }

    private suspend fun read(file: File, base: FoundFileEntity): FoundFileEntity {
        val text = try {
            // Page 1 is usually enough. Later pages are read only when the owner is still unclear.
            pages.readText(file, maxPages = 3) { soFar ->
                val match = rules.classify(repository.input(soFar, file.name))
                match != null && OwnerMatcher.check(match, soFar, settings.profile) == Ownership.MINE
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            "" // Password protected or damaged. The file name may still tell what it is.
        }
        val match = rules.classify(repository.input(text, file.name))
        return when {
            match != null -> base.with(match, text)
            FileTypes.isImage(file.extension) -> base.copy(status = FoundFileEntity.NOT_DOCUMENT)
            else -> base.copy(title = file.nameWithoutExtension, text = text.take(MAX_FOUND_TEXT))
        }
    }

    private fun FoundFileEntity.with(match: Classification, text: String) = copy(
        status = FoundFileEntity.SUGGESTED,
        title = match.title,
        category = match.category,
        type = match.type,
        text = text.take(MAX_FOUND_TEXT),
        vehicleNumber = match.vehicleNumber,
        expiryEpochDay = match.expiry?.toEpochDay(),
    )

    private companion object {
        const val MAX_FOUND_TEXT = 20_000 // Many found files are kept in memory at once.
    }
}
