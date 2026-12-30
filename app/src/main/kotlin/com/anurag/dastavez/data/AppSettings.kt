package com.anurag.dastavez.data

import android.content.Context

/** Simple on/off choices and dates. Secrets are kept in [AiSettings]. */
class AppSettings(context: Context) {
    private val preferences = context.getSharedPreferences("app", Context.MODE_PRIVATE)

    var watchFiles: Boolean
        get() = preferences.getBoolean("watch", false)
        set(value) = preferences.edit().putBoolean("watch", value).apply()

    var includePhotos: Boolean
        get() = preferences.getBoolean("photos", false)
        set(value) = preferences.edit().putBoolean("photos", value).apply()

    var lastScan: Long
        get() = preferences.getLong("lastScan", 0)
        set(value) = preferences.edit().putLong("lastScan", value).apply()

    var lastBackup: Long
        get() = preferences.getLong("lastBackup", 0)
        set(value) = preferences.edit().putLong("lastBackup", value).apply()

    /** The reminder already sent for a document and expiry date, so it is not repeated. */
    fun remindedDays(documentId: Long, expiry: Long): Int = preferences.getInt("reminded.$documentId.$expiry", Int.MAX_VALUE)
    fun setReminded(documentId: Long, expiry: Long, days: Int) =
        preferences.edit().putInt("reminded.$documentId.$expiry", days).apply()
}
