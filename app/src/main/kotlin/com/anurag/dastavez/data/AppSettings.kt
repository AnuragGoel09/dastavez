package com.anurag.dastavez.data

import android.content.Context
import com.anurag.dastavez.core.classify.OwnerProfile
import com.anurag.dastavez.core.classify.Vehicle

/** Simple on/off choices and dates. Secrets are kept in [AiSettings]. */
class AppSettings(context: Context) {
    private val preferences = context.getSharedPreferences("app", Context.MODE_PRIVATE)

    var watchFiles: Boolean
        get() = preferences.getBoolean("watch", false)
        set(value) = preferences.edit().putBoolean("watch", value).apply()

    var includePhotos: Boolean
        get() = preferences.getBoolean("photos", false)
        set(value) = preferences.edit().putBoolean("photos", value).apply()

    /** Saves clear matches from a scan without asking. Needs a profile. */
    var autoSave: Boolean
        get() = preferences.getBoolean("autoSave", true)
        set(value) = preferences.edit().putBoolean("autoSave", value).apply()

    /** The user's name and vehicle numbers. Never sent anywhere. */
    var profile: OwnerProfile
        get() = OwnerProfile(
            preferences.getString("name", "").orEmpty(),
            preferences.getString("vehicles", "").orEmpty().lines().mapNotNull { line ->
                val parts = line.split("|")
                if (parts.size == 2) Vehicle(parts[0], parts[1]) else null
            },
        )
        set(value) = preferences.edit()
            .putString("name", value.name)
            .putString("vehicles", value.vehicles.joinToString("\n") { "${it.kind}|${it.number}" })
            .apply()

    /** Documents saved automatically that the user has not looked at yet. */
    var autoSaved: Set<Long>
        get() = preferences.getStringSet("autoSaved", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
        set(value) = preferences.edit().putStringSet("autoSaved", value.map { it.toString() }.toSet()).apply()

    /** The rules version that last looked at the files under "Not sure". */
    var rulesVersion: Int
        get() = preferences.getInt("rulesVersion", 0)
        set(value) = preferences.edit().putInt("rulesVersion", value).apply()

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
