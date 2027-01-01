package com.anurag.dastavez.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import com.anurag.dastavez.BuildConfig
import java.io.File
import java.text.DateFormat
import java.util.Date

/**
 * Stops one bad file or a failing model from crashing the app again and again.
 *
 * Before risky work, a mark is written to storage. A crash inside native code cannot be caught, but the mark
 * survives it. On the next start, whatever the mark names is left alone.
 */
class CrashGuard(private val context: Context) {
    enum class Work { READING, MODEL }

    private val preferences = context.getSharedPreferences("guard", Context.MODE_PRIVATE)
    private val javaCrash = File(context.filesDir, "last-crash.txt")

    /** The app closed unexpectedly since the last start. */
    val crashed: Boolean

    /** The file that was being read when the app died. */
    var badFile: String? = null
        private set
    val modelCrashed: Boolean

    /** The app failed to open twice in a row, so [RescueActivity] opens instead. */
    var needsRescue: Boolean = false
        private set

    /** Several crashes in a short time. Automatic scans wait until the user starts one. */
    var scansPaused: Boolean
        get() = preferences.getBoolean(PAUSED, false)
        set(value) = preferences.edit().putBoolean(PAUSED, value).apply()

    init {
        val exits = recentExits()
        val seen = preferences.getLong(SEEN, 0)
        val mark = preferences.getString(WORK, null)
        val fresh = exits?.filter { it.timestamp > seen }
        crashed = fresh?.any { it.isCrash() } ?: (mark != null || (javaCrash.exists() && javaCrash.lastModified() > seen))
        badFile = if (crashed && mark == Work.READING.name) preferences.getString(DETAIL, null) else null
        // Some phones report running out of memory only as "stopped by the system". While the model works, that counts.
        modelCrashed = mark == Work.MODEL.name && (crashed || fresh.orEmpty().any { it.wasStopped() || it.ranOutOfMemory() })
        badFile?.let { preferences.edit().putString(SKIPPED, it.substringAfterLast('/')).apply() }
        val lately = System.currentTimeMillis() - 15 * 60_000
        if (exits != null && exits.count { it.timestamp > lately && it.isCrash() } >= 3) scansPaused = true
        preferences.edit().putLong(SEEN, System.currentTimeMillis()).remove(WORK).remove(DETAIL).apply()
        needsRescue = crashed && preferences.getInt(OPENINGS, 0) >= 2
        recordJavaCrashes()
    }

    /** Called when the main screen starts to open, and again once it has stayed open for a while. */
    fun opening() {
        preferences.edit().putInt(OPENINGS, preferences.getInt(OPENINGS, 0) + 1).commit()
    }
    fun opened() = preferences.edit().putInt(OPENINGS, 0).apply()

    fun leaveRescue() {
        needsRescue = false
        opened()
    }

    fun badFileHandled() { badFile = null }

    /** Version 0.4.4 blamed files for crashes they did not cause. True once, so those files get another chance. */
    fun takeSecondChance(): Boolean {
        if (preferences.getBoolean(SECOND_CHANCE, false)) return false
        preferences.edit().putBoolean(SECOND_CHANCE, true).remove(SKIPPED).apply()
        return true
    }

    /** Marks risky work. The mark is written at once, because the app may die in the very next moment. */
    fun begin(work: Work, detail: String = "") {
        preferences.edit().putString(WORK, work.name).putString(DETAIL, detail).commit()
    }

    fun end() {
        preferences.edit().remove(WORK).remove(DETAIL).apply()
    }

    private fun recordJavaCrashes() {
        val usual = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                javaCrash.writeText(error.stackTraceToString().take(12_000))
                // The scan catches its own errors, so this one came from somewhere else. The file being read is innocent.
                preferences.edit().remove(WORK).remove(DETAIL).commit()
            } catch (_: Exception) {
                // Reporting must never hide the original problem.
            }
            usual?.uncaughtException(thread, error)
        }
    }

    /** Text the user can read and share. It holds no document text, but may name a file. */
    fun report(): String = buildString {
        appendLine("Tuck ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}")
        val format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM)
        recentExits().orEmpty().forEach { exit ->
            appendLine("${format.format(Date(exit.timestamp))}: ${exit.reasonName()} ${if (exit.ranOutOfMemory() && !exit.wasInUse()) "in the background, which is normal " else ""}(memory ${exit.pss / 1024} MB) ${exit.description.orEmpty().take(300)}")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            recentExits().orEmpty().firstOrNull { it.reason == ApplicationExitInfo.REASON_ANR }?.let { exit ->
                val trace = try { exit.traceInputStream?.bufferedReader()?.use { it.readText() } } catch (_: Exception) { null }
                val main = trace?.substringAfter("\"main\"", "")?.lines()?.take(30)?.joinToString("\n")
                if (!main.isNullOrBlank()) appendLine("\nNot responding:\n$main")
            }
        }
        preferences.getString(SKIPPED, null)?.let { appendLine("\nSkipped because the app closed while reading it: $it") }
        if (javaCrash.exists()) appendLine("\nLast error, ${format.format(Date(javaCrash.lastModified()))}:\n${javaCrash.readText()}")
    }

    /** Null on Android 10 and older, which do not keep this. */
    private fun recentExits(): List<ApplicationExitInfo>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(context.packageName, 0, 8)
            .filter { it.pid != Process.myPid() }
    }

    private fun ApplicationExitInfo.isCrash(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && reason in setOf(
        ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
    ) || (ranOutOfMemory() && wasInUse())

    private fun ApplicationExitInfo.ranOutOfMemory(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && reason == ApplicationExitInfo.REASON_LOW_MEMORY

    /** On screen, or in a scan with a notification. Android closes other apps all the time to make room, and that is no crash. */
    private fun ApplicationExitInfo.wasInUse(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE

    /** Also happens when the user swipes the app away, so it is not a crash by itself. */
    private fun ApplicationExitInfo.wasStopped(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && reason == ApplicationExitInfo.REASON_SIGNALED

    private fun ApplicationExitInfo.reasonName(): String = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) "" else when (reason) {
        ApplicationExitInfo.REASON_CRASH -> "app error"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
        ApplicationExitInfo.REASON_ANR -> "not responding"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "closed to free memory"
        ApplicationExitInfo.REASON_SIGNALED -> "stopped by the system (signal $status)"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "used too much memory or battery"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "closed by you"
        ApplicationExitInfo.REASON_EXIT_SELF -> "closed itself"
        else -> "reason $reason"
    }

    private companion object {
        const val WORK = "work"
        const val DETAIL = "detail"
        const val SEEN = "seen"
        const val PAUSED = "paused"
        const val SKIPPED = "skipped"
        const val OPENINGS = "openings"
        const val SECOND_CHANCE = "second-chance"
    }
}
