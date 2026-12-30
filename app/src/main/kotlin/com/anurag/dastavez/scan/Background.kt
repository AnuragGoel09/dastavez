package com.anurag.dastavez.scan

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.anurag.dastavez.DastavezApp
import com.anurag.dastavez.MainActivity
import com.anurag.dastavez.R
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit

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

    fun scanNow(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            NOW, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<ScanWorker>().setInputData(mode(ScanWorker.OPEN)).build(),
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
        val app = (applicationContext as DastavezApp).container
        val mode = inputData.getString(MODE)
        val watching = app.settings.watchFiles
        if (StorageAccess.granted(applicationContext) && (mode == OPEN || watching)) {
            try {
                val summary = app.scanner.scan()
                if (mode != OPEN) Notifications.found(applicationContext, summary)
            } catch (_: IOException) {
                // The next check tries again.
            }
        }
        if (mode == REGULAR) Notifications.expiring(applicationContext)
        // A change trigger works once, so it is set again after each use.
        if (mode == CHANGE && watching) ScanScheduler.watch(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        const val MODE = "mode"
        const val OPEN = "open"
        const val CHANGE = "change"
        const val REGULAR = "regular"
    }
}

object Notifications {
    private const val FOUND = "found"
    private const val EXPIRY = "expiry"
    private val reminderDays = listOf(1, 7, 30)

    fun createChannels(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(FOUND, "New documents", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(EXPIRY, "Expiry reminders", NotificationManager.IMPORTANCE_HIGH),
            ),
        )
    }

    fun found(context: Context, summary: ScanSummary) {
        if (summary.saved.isNotEmpty()) {
            val one = summary.saved.singleOrNull()
            show(
                context, FOUND, 2,
                title = if (one != null) "Saved: ${one.title}" else "Saved ${summary.saved.size} documents",
                text = "Tap to see or undo.",
                openFound = true,
            )
        }
        val files = summary.toCheck
        if (files.isEmpty()) return
        val single = files.singleOrNull()
        show(
            context, FOUND, 1,
            title = if (single != null) "Looks like: ${single.title}" else "${files.size} new documents found",
            text = "Tap to tell Dastavez where it belongs.",
            openFound = true,
        )
    }

    suspend fun expiring(context: Context) {
        val app = (context.applicationContext as DastavezApp).container
        val today = LocalDate.now().toEpochDay()
        app.database.documents().getAll().forEach { document ->
            val expiry = document.expiryEpochDay ?: return@forEach
            val left = expiry - today
            val step = reminderDays.firstOrNull { left in 0..it.toLong() } ?: return@forEach
            if (step >= app.settings.remindedDays(document.id, expiry)) return@forEach
            val date = when (left) { 0L -> "today"; 1L -> "tomorrow"; else -> "in $left days" }
            show(context, EXPIRY, 1000 + document.id.toInt(), "${document.title} expires $date", "Renew it, then save the new one.", false)
            app.settings.setReminded(document.id, expiry, step)
        }
    }

    private fun show(context: Context, channel: String, id: Int, title: String, text: String, openFound: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val intent = Intent(context, MainActivity::class.java).putExtra(MainActivity.OPEN_FOUND, openFound)
        val tap = PendingIntent.getActivity(
            context, if (openFound) 1 else 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()
        NotificationManagerCompat.from(context).notify(id, notification)
    }
}
