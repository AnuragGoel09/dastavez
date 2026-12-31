package com.anurag.dastavez.scan

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.anurag.dastavez.AppContainer
import com.anurag.dastavez.DastavezApp
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object StorageAccess {
    fun granted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
}

/**
 * Three checks cover each other: Android's own file-change trigger, a check every six hours,
 * and a check whenever the app opens.
 */
object ScanScheduler {
    private const val NOW = "scan-now"
    private const val WATCH = "scan-watch"
    private const val DAILY = "scan-regular"

    /** [byUser] is true when the user tapped a scan button. Such a scan shows its progress as a notification. */
    fun scanNow(context: Context, byUser: Boolean = false) {
        // A tap replaces a quiet scan that is waiting or running. Finished files are not read again.
        WorkManager.getInstance(context).enqueueUniqueWork(
            NOW, if (byUser) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<ScanWorker>().setInputData(mode(if (byUser) ScanWorker.USER else ScanWorker.OPEN))
                .setInitialDelay(if (byUser) 0L else 5L, TimeUnit.SECONDS) // Lets the app open first.
                .build(),
        )
    }

    /** A quiet check once the running one is done. */
    fun scanAfterThis(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            NOW, ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<ScanWorker>().setInputData(mode(ScanWorker.OPEN)).build(),
        )
    }

    /** Also sends expiry reminders, so it runs even when file watching is off. */
    fun startRegularCheck(context: Context) {
        val request = PeriodicWorkRequestBuilder<ScanWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
            .setInputData(mode(ScanWorker.REGULAR)).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(DAILY, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun watch(context: Context, policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP) {
        val changed = Constraints.Builder()
            .addContentUriTrigger(MediaStore.AUTHORITY_URI, true)
            .setTriggerContentUpdateDelay(10, TimeUnit.SECONDS)
            .setTriggerContentMaxDelay(2, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            WATCH, policy,
            OneTimeWorkRequestBuilder<ScanWorker>().setConstraints(changed).setInputData(mode(ScanWorker.CHANGE)).build(),
        )
    }

    fun stopWatching(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WATCH)
    }

    private fun mode(value: String) = workDataOf(ScanWorker.MODE to value)
}

class ScanWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        if ((applicationContext as DastavezApp).guard.needsRescue) return Result.success() // The next check runs as usual.
        val app = (applicationContext as DastavezApp).container
        val mode = inputData.getString(MODE)
        val watching = app.settings.watchFiles
        if (mode == USER) app.guard.scansPaused = false
        if (!app.guard.scansPaused && StorageAccess.granted(applicationContext) && (mode == OPEN || mode == USER || watching)) {
            try {
                val summary = if (mode == USER) scanWithProgress(app) else app.scanner.scan()
                if (mode != OPEN) Notifications.finished(applicationContext, summary, byUser = mode == USER)
            } catch (_: IOException) {
                // The next check tries again.
            }
        }
        if (mode == REGULAR) Notifications.expiring(applicationContext)
        // A change trigger works once, so it is set again after each use.
        if (mode == CHANGE && watching) ScanScheduler.watch(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    /** Keeps a long scan alive while the app is closed, and shows how far it is. */
    private suspend fun scanWithProgress(app: AppContainer): ScanSummary = coroutineScope {
        try {
            setForeground(progressInfo(null))
        } catch (_: IllegalStateException) {
            // Android refused because the app is no longer on screen. The scan still runs, just without the notification.
        }
        val updates = launch {
            var shown = -1
            app.scanner.progress.collect { progress ->
                val percent = if (progress == null || progress.total == 0) 0 else progress.done * 100 / progress.total
                if (progress != null && percent != shown) { // At most a hundred updates, or Android starts to drop them.
                    shown = percent
                    Notifications.updateProgress(applicationContext, progress, id)
                }
            }
        }
        try {
            app.scanner.scan(byUser = true)
        } finally {
            withContext(NonCancellable) { updates.cancelAndJoin() } // Also when the user tapped Stop.
            Notifications.clearProgress(applicationContext)
        }
    }

    override suspend fun getForegroundInfo() = progressInfo(null)

    private fun progressInfo(progress: ScanProgress?) = ForegroundInfo(
        Notifications.PROGRESS_ID, Notifications.progress(applicationContext, progress, id),
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
    )

    companion object {
        const val MODE = "mode"
        const val USER = "user"
        const val OPEN = "open"
        const val CHANGE = "change"
        const val REGULAR = "regular"
    }
}
