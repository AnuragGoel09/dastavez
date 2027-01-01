package com.anurag.dastavez.data

import android.content.Context
import com.anurag.dastavez.core.classify.OwnerProfile
import com.anurag.dastavez.core.classify.Vehicle
import com.anurag.dastavez.core.meaning.AutoSaveLevel

enum class ThemeChoice { SYSTEM, LIGHT, DARK }

/** The first steps of a new user. DONE for everyone else. */
enum class SetupStep { WELCOME, NAME, VEHICLES, FIND, DONE }

/** Simple on/off choices and dates. Secrets are kept in [AiSettings]. */
class AppSettings(context: Context) {
    private val preferences = context.getSharedPreferences("app", Context.MODE_PRIVATE)

    var setupStep: SetupStep
        get() = SetupStep.entries.firstOrNull { it.name == preferences.getString("setupStep", null) } ?: SetupStep.DONE
        set(value) = preferences.edit().putString("setupStep", value.name).apply()

    init {
        // Decided once, before the database is made. A phone that has one already belongs to an existing user.
        if (!preferences.contains("setupStep")) {
            setupStep = if (context.getDatabasePath(DATABASE).exists() || profile.isSet) SetupStep.DONE else SetupStep.WELCOME
        }
    }

    /** The vehicle shown first on Home. */
    var lastVehicle: String
        get() = preferences.getString("lastVehicle", "").orEmpty()
        set(value) = preferences.edit().putString("lastVehicle", value).apply()

    /** The user said there is no vehicle, so Home stops offering to add one. */
    var noVehicle: Boolean
        get() = preferences.getBoolean("noVehicle", false)
        set(value) = preferences.edit().putBoolean("noVehicle", value).apply()

    /** Notifications are offered once, after the first scan. */
    var notificationsOffered: Boolean
        get() = preferences.getBoolean("notificationsOffered", false)
        set(value) = preferences.edit().putBoolean("notificationsOffered", value).apply()

    /** Smarter recognition is offered once, during setup or on Home. */
    var modelOffered: Boolean
        get() = preferences.getBoolean("modelOffered", false)
        set(value) = preferences.edit().putBoolean("modelOffered", value).apply()

    var lockAfterSeconds: Int
        get() = preferences.getInt("lockAfter", 60)
        set(value) = preferences.edit().putInt("lockAfter", value).apply()

    var theme: ThemeChoice
        get() = ThemeChoice.entries.firstOrNull { it.name == preferences.getString("theme", null) } ?: ThemeChoice.SYSTEM
        set(value) = preferences.edit().putString("theme", value.name).apply()

    var autoSaveLevel: AutoSaveLevel
        get() = AutoSaveLevel.entries.firstOrNull { it.name == preferences.getString("autoSaveLevel", null) } ?: AutoSaveLevel.BALANCED
        set(value) = preferences.edit().putString("autoSaveLevel", value.name).apply()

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
            preferences.getString("vehicles", "").orEmpty().lines().mapNotNull(Vehicle::fromLine),
        )
        set(value) = preferences.edit()
            .putString("name", value.name)
            .putString("vehicles", value.vehicles.joinToString("\n") { it.toLine() })
            .apply()

    /** Documents saved automatically that the user has not looked at yet. */
    var autoSaved: Set<Long>
        get() = preferences.getStringSet("autoSaved", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
        set(value) = preferences.edit().putStringSet("autoSaved", value.map { it.toString() }.toSet()).apply()

    /** The rules and model that last sorted the waiting files. A change means that they are sorted again. */
    var sortedWith: String
        get() = preferences.getString("sortedWith", "").orEmpty()
        set(value) = preferences.edit().putString("sortedWith", value).apply()

    /** Waiting files that the second opinion has not seen, because the AI service could not be reached. */
    var unjudged: Set<String>
        get() = preferences.getStringSet("unjudged", emptySet()).orEmpty().toSet()
        set(value) = preferences.edit().putStringSet("unjudged", value).apply()

    /** Files already sorted again for [resortingFor], so an interrupted round continues instead of starting over. */
    var resorted: Set<String>
        get() = preferences.getStringSet("resorted", emptySet()).orEmpty().toSet()
        set(value) = preferences.edit().putStringSet("resorted", value).apply()

    var resortingFor: String
        get() = preferences.getString("resortingFor", "").orEmpty()
        set(value) = preferences.edit().putString("resortingFor", value).apply()

    /** The rules that last looked over the saved ID cards. */
    var savedCheckedWith: Int
        get() = preferences.getInt("savedCheckedWith", 0)
        set(value) = preferences.edit().putInt("savedCheckedWith", value).apply()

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

    companion object {
        const val DATABASE = "dastavez.db"
    }
}
