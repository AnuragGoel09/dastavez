package com.anurag.dastavez.scan

import android.os.Environment
import android.util.Log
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
import com.anurag.dastavez.data.name
import com.anurag.dastavez.diagnostics.CrashGuard
import com.anurag.dastavez.model.MeaningModel
import com.anurag.dastavez.model.Recognition
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** [sorting] means that files found earlier are being sorted again, not read. */
data class ScanProgress(val done: Int, val total: Int, val sorting: Boolean = false)

/** [saved] were clearly the user's own. [toCheck] were recognized but need an answer. */
data class ScanSummary(val saved: List<DocumentEntity>, val toCheck: List<FoundFileEntity>)

/**
 * Finds documents on the phone and suggests where they belong. It only reads files.
 * Results are stored one by one, so an interrupted scan continues where it stopped.
 * Files are read on the phone. The rules recognize them, with a second opinion from [Recognition]: the AI service that
 * the user set up, or the model on the phone.
 */
class PhoneScanner(
    private val documents: DocumentDao,
    private val found: FoundFileDao,
    private val files: FileStore,
    private val pages: PageReader,
    private val settings: AppSettings,
    private val repository: DocumentRepository,
    private val recognition: Recognition,
    private val model: MeaningModel,
    private val guard: CrashGuard,
) {
    private val rules = RuleBasedClassifier()
    private val lock = Mutex()
    private val mutableProgress = MutableStateFlow<ScanProgress?>(null)
    val progress: StateFlow<ScanProgress?> = mutableProgress.asStateFlow()

    /** A scan the user did not start shows itself only when there is something to do. */
    suspend fun scan(byUser: Boolean = false): ScanSummary = lock.withLock {
        withContext(Dispatchers.IO) {
            try {
                if (byUser) mutableProgress.value = ScanProgress(0, 0)
                run()
            } finally {
                mutableProgress.value = null
                withContext(NonCancellable) { model.release() }
            }
        }
    }

    private suspend fun run(): ScanSummary {
        val root = Environment.getExternalStorageDirectory()
        // Without this check, a storage problem would look as if every file had been deleted.
        if (root.listFiles() == null) throw IOException("Could not read the phone's storage.")

        skipBadFile()
        val current = list(root)
        val diff = ScanRules.diff(found.stamps().map { FileStamp(it.path, it.size, it.modified) }, current)
        val recognized = mutableListOf<FoundFileEntity>()
        val saved = repository.autoSave { done, total -> mutableProgress.value = ScanProgress(done, total, sorting = true) }.toMutableList() // Results of earlier, unfinished scans come first.
        // Read files wait here until there are enough of them for one question to the AI service.
        val unsorted = mutableListOf<FoundFileEntity>()
        suspend fun sortNow() {
            val group = unsorted.toList()
            unsorted.clear()
            val results = try {
                repository.judge(group)
            } catch (e: RuntimeException) {
                if (e is CancellationException) throw e
                Log.w("PhoneScanner", "Files could not be sorted", e)
                group.map { it.copy(title = it.name.substringBeforeLast('.')) } // They stay under "Not sure".
            }
            for (result in results) {
                found.put(result)
                if (result.status != FoundFileEntity.SUGGESTED) continue
                val document = repository.autoSave(result)
                if (document != null) saved += document else recognized += result.copy(text = "")
            }
        }
        diff.toRead.forEachIndexed { index, stamp ->
            coroutineContext.ensureActive()
            // Counts files finished in earlier runs too, so reopening the app does not restart the number.
            mutableProgress.value = ScanProgress(current.size - diff.toRead.size + index, current.size)
            try {
                val file = File(stamp.path)
                val hash = files.hash(file)
                if (unsorted.any { it.sha256 == hash }) sortNow() // So that the second copy is seen as a copy.
                val result = known(stamp, hash) ?: read(file, FoundFileEntity(stamp.path, stamp.size, stamp.modified, hash, FoundFileEntity.UNSURE))
                if (result.status == FoundFileEntity.UNSURE && result.source == TO_SORT) unsorted += result.copy(source = "") else found.put(result)
                if (unsorted.size >= recognition.groupSize) sortNow()
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                // The file was removed or is locked right now. The next scan tries again.
            } catch (e: RuntimeException) {
                // Otherwise this one file would end every scan at the same place.
                Log.w("PhoneScanner", "A file could not be examined", e)
                found.put(FoundFileEntity(stamp.path, stamp.size, stamp.modified, "unreadable:${stamp.path}", FoundFileEntity.NOT_DOCUMENT))
            }
        }
        if (unsorted.isNotEmpty()) sortNow()
        diff.gone.forEach { path ->
            val old = found.find(path) ?: return@forEach
            found.delete(path)
            found.forgetDuplicates(old.sha256) // A remaining copy is looked at again next time.
        }
        settings.lastScan = System.currentTimeMillis()
        saved += repository.autoSave() // A chassis number learned during this scan can settle earlier files.
        val hashes = saved.map { it.sha256 }.toSet()
        val toCheck = recognized.filter { it.sha256 !in hashes }
        return ScanSummary(saved, if (toCheck.size == 1) toCheck.map { repository.complete(it) } else toCheck)
    }

    /** The app died while reading this file, so it is not opened again unless it changes. */
    private suspend fun skipBadFile() {
        if (guard.takeSecondChance()) found.forgetUnreadable()
        val path = guard.badFile ?: return
        val file = File(path)
        if (file.exists()) {
            found.put(FoundFileEntity(path, file.length(), file.lastModified(), "unreadable:$path", FoundFileEntity.NOT_DOCUMENT))
        }
        guard.badFileHandled()
    }

    private fun list(root: File): List<FileStamp> =
        root.walkTopDown()
            .onEnter { it == root || ScanRules.shouldEnter(it.relativeTo(root).invariantSeparatorsPath) }
            .filter { it.isFile && ScanRules.accepts(it.name, it.length(), settings.includePhotos) }
            .map { FileStamp(it.path, it.length(), it.lastModified()) }
            .toList()

    /** Null when this content was never seen before. */
    private suspend fun known(stamp: FileStamp, hash: String): FoundFileEntity? {
        val base = FoundFileEntity(stamp.path, stamp.size, stamp.modified, hash, FoundFileEntity.UNSURE)
        val twin = found.findByHash(hash)?.takeIf { it.path != stamp.path }
        return when {
            documents.findByHash(hash) != null -> base.copy(status = FoundFileEntity.SAVED)
            twin != null && File(twin.path).exists() -> base.copy(status = FoundFileEntity.DUPLICATE)
            twin != null -> { // Moved or renamed: keep what was already decided.
                found.delete(twin.path)
                twin.copy(path = stamp.path, size = stamp.size, modified = stamp.modified)
            }
            else -> null
        }
    }

    private suspend fun read(file: File, base: FoundFileEntity): FoundFileEntity {
        guard.begin(CrashGuard.Work.READING, file.path)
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
        } catch (_: OutOfMemoryError) {
            "" // One huge page must not stop the scan.
        } finally {
            guard.end()
        }
        // An ordinary photo is only listed when the rules are sure that it shows a document. No second opinion is needed for that.
        if (FileTypes.isImage(file.extension) && rules.classify(repository.input(text, file.name)) == null) {
            return base.copy(status = FoundFileEntity.NOT_DOCUMENT)
        }
        return base.copy(text = text.take(MAX_FOUND_TEXT), source = TO_SORT)
    }

    private companion object {
        const val TO_SORT = "to-sort" // Never stored.
        const val MAX_FOUND_TEXT = 20_000 // Many found files are kept in memory at once.
    }
}
