package com.anurag.dastavez.model

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.anurag.dastavez.DastavezApp
import com.anurag.dastavez.core.meaning.TextEmbedder
import com.anurag.dastavez.diagnostics.CrashGuard
import com.anurag.dastavez.scan.ScanScheduler
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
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

sealed interface ModelState {
    data object NotDownloaded : ModelState
    /** Asked for, but there is no suitable connection yet. It starts by itself. */
    data class Waiting(val forWifi: Boolean) : ModelState
    data class Downloading(val percent: Int) : ModelState
    data class Failed(val reason: String) : ModelState
    data object Ready : ModelState
}

/** Downloads the model file once and checks that it is exactly the one this app was built for. */
class ModelStore(private val context: Context) {
    private val preferences = context.getSharedPreferences("model", Context.MODE_PRIVATE)
    private val directory = File(context.noBackupFilesDir, "model")
    val file = File(directory, "embeddinggemma-2-text-270m.litertlm")
    private val partial = File(directory, "download.part")
    val cacheDirectory: File get() = File(context.cacheDir, "model").apply { mkdirs() }

    private val mutableState = MutableStateFlow(stateAtRest())
    val state: StateFlow<ModelState> = mutableState.asStateFlow()

    private val downloading = Mutex()

    /** What to show while nothing is being downloaded. A download that was asked for survives a restart of the app. */
    private fun stateAtRest(): ModelState = when {
        isReady -> ModelState.Ready
        preferences.contains(FOR_WIFI) -> ModelState.Waiting(preferences.getBoolean(FOR_WIFI, true))
        else -> ModelState.NotDownloaded
    }

    val isReady: Boolean get() = preferences.getBoolean("verified", false) && file.length() == SIZE

    /** The model needs about 200 to 350 MB while it runs. */
    val phoneHasEnoughMemory: Boolean
        get() {
            val memory = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
            return memory.totalMem > 2_800_000_000L
        }

    /** Waits for Wi-Fi, unless the user chose [anyNetwork]. */
    fun startDownload(anyNetwork: Boolean = false) {
        preferences.edit().putBoolean(FOR_WIFI, !anyNetwork).apply()
        mutableState.value = stateAtRest()
        val network = if (anyNetwork) NetworkType.CONNECTED else NetworkType.UNMETERED
        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).setRequiresStorageNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, if (anyNetwork) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request)
    }

    fun delete() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
        preferences.edit().clear().apply()
        directory.deleteRecursively()
        cacheDirectory.deleteRecursively()
        mutableState.value = ModelState.NotDownloaded
    }

    /** Continues a download that was interrupted. */
    internal suspend fun download() = downloading.withLock { withContext(Dispatchers.IO) { fetchAndCheck() } }

    private suspend fun fetchAndCheck() {
        if (isReady) {
            mutableState.value = ModelState.Ready
            return
        }
        directory.mkdirs()
        mutableState.value = ModelState.Downloading((partial.length().coerceAtMost(SIZE) * 100 / SIZE).toInt())
        if (partial.length() > SIZE) partial.delete()
        if (partial.length() < SIZE) fetchRest()
        if (sha256(partial) != SHA256) {
            partial.delete()
            throw IOException("The downloaded file was damaged. Try again.")
        }
        file.delete()
        if (!partial.renameTo(file)) throw IOException("Could not store the model.")
        preferences.edit().putBoolean("verified", true).remove(FOR_WIFI).apply()
        mutableState.value = ModelState.Ready
    }

    internal fun failed(reason: String) {
        preferences.edit().remove(FOR_WIFI).apply()
        mutableState.value = ModelState.Failed(reason)
    }

    /** Wi-Fi went away, or the user cancelled. */
    internal fun stopped() {
        mutableState.value = stateAtRest()
    }

    private suspend fun fetchRest() {
        val start = partial.length()
        val connection = URL(ADDRESS).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 60_000
            if (start > 0) connection.setRequestProperty("Range", "bytes=$start-")
            val status = connection.responseCode
            if (status != 200 && status != 206) throw IOException("The model could not be downloaded ($status).")
            var done = if (status == 206) start else 0L
            java.io.FileOutputStream(partial, status == 206).use { out ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        out.write(buffer, 0, count)
                        done += count
                        if (done > SIZE) throw IOException("The downloaded file is not the expected one.")
                        mutableState.value = ModelState.Downloading((done * 100 / SIZE).toInt())
                    }
                }
            }
            if (done < SIZE) throw IOException("The download was interrupted.")
        } finally {
            connection.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(256 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val WORK = "model-download"
        private const val FOR_WIFI = "forWifi"
        const val SIZE = 164_626_432L
        // A fixed revision and checksum: the file can never change without an app update.
        private const val SHA256 = "2d079ee2f6f066b1f368e8d7c819f55214eaef1d0513b312321901f30ab286fb"
        private const val ADDRESS = "https://huggingface.co/litert-community/embeddinggemma-2-text-270m-litert-lm/resolve/" +
            "9be6e8b90982095dc05c2bd162e4b954ee4dbac7/embeddinggemma-2-text-270m.litertlm"
    }
}

class ModelDownloadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val app = (applicationContext as DastavezApp).container
        return try {
            app.modelStore.download()
            app.meaningModel.turnOn()
            // Papers found while this was downloading are sorted again, also when the app is closed or a scan is still running.
            if (app.settings.lastScan > 0 || app.scanner.progress.value != null) ScanScheduler.scanAfterThis(applicationContext)
            Result.success()
        } catch (e: CancellationException) {
            app.modelStore.stopped()
            throw e
        } catch (e: IOException) {
            if (isStopped || runAttemptCount < 4) {
                app.modelStore.stopped()
                return Result.retry()
            }
            app.modelStore.failed(e.message ?: "The model could not be downloaded.")
            Result.failure()
        }
    }
}

/** Runs the model on the phone. No text ever leaves it. Any problem means "no opinion", never a crash loop. */
class MeaningModel(private val context: Context, private val store: ModelStore, private val guard: CrashGuard) : TextEmbedder {
    private val preferences = context.getSharedPreferences("model-use", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private var engine: GemmaEngine? = null
    private val mutableOn: MutableStateFlow<Boolean>

    init {
        // The app died while the model was working. Do not try again by itself.
        if (guard.modelCrashed) preferences.edit().putBoolean(ON, false).putBoolean(PROBLEM, true).apply()
        mutableOn = MutableStateFlow(preferences.getBoolean(ON, false))
    }

    /** What the user chose. */
    val on: StateFlow<Boolean> = mutableOn.asStateFlow()
    val isUsable: Boolean get() = mutableOn.value && store.isReady
    val hadProblem: Boolean get() = preferences.getBoolean(PROBLEM, false)

    fun turnOn() {
        preferences.edit().putBoolean(ON, true).putBoolean(PROBLEM, false).apply()
        mutableOn.value = true
    }

    suspend fun turnOff() {
        preferences.edit().putBoolean(ON, false).apply()
        mutableOn.value = false
        release()
    }

    override suspend fun embed(text: String): FloatArray? = lock.withLock {
        if (!isUsable) return@withLock null
        withContext(Dispatchers.Default) {
            if (engine == null && !enoughFreeMemory()) return@withContext null // The rules alone decide this time.
            guard.begin(CrashGuard.Work.MODEL)
            try {
                val ready = engine ?: start()
                try {
                    ready.embed(text)
                } catch (e: RuntimeException) {
                    ready.embed(text.take(500)) // Text full of numbers can be too long for the model.
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) { // Also covers a missing native library on unusual phones.
                Log.w("MeaningModel", "The model is not usable on this phone", e)
                preferences.edit().putBoolean(ON, false).putBoolean(PROBLEM, true).apply()
                mutableOn.value = false
                null
            } finally {
                guard.end()
            }
        }
    }

    private fun start(): GemmaEngine {
        val created = GemmaEngine(store.file.path, store.cacheDirectory.path)
        engine = created
        return created
    }

    private fun enoughFreeMemory(): Boolean {
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        return !memory.lowMemory && memory.availMem > 700_000_000L
    }

    /** Gives the memory back when a scan is over. */
    suspend fun release() = lock.withLock {
        try {
            engine?.close()
        } catch (e: RuntimeException) {
            Log.w("MeaningModel", "Could not close the model", e)
        }
        engine = null
    }

    private companion object {
        const val ON = "on"
        const val PROBLEM = "problem"
    }
}
