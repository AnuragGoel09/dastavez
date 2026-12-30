package com.anurag.dastavez.core.classify

data class Vehicle(val kind: String, val number: String, val name: String = "") {
    /** Its name, such as "Classic 350", or simply "Bike". */
    val label: String get() = name.ifBlank { kind }

    fun toLine(): String = "$kind|$number|$name"

    companion object {
        /** Null when this is neither an Indian registration number nor a chassis number. */
        fun of(kind: String, number: String, name: String = ""): Vehicle? {
            val clean = number.uppercase().filter { it.isLetterOrDigit() }
            val cleanName = name.replace(Regex("[|\\s]+"), " ").trim()
            return if (VehicleIds.registration(clean) == clean || VehicleIds.isChassis(clean)) Vehicle(kind, clean, cleanName) else null
        }

        /** Older versions saved no name. */
        fun fromLine(line: String): Vehicle? {
            val parts = line.split("|")
            return if (parts.size in 2..3) Vehicle(parts[0], parts[1], parts.getOrElse(2) { "" }) else null
        }
    }
}

/** What the user told the app about themselves. It stays on the phone. */
data class OwnerProfile(val name: String = "", val vehicles: List<Vehicle> = emptyList()) {
    val isSet: Boolean get() = name.isNotBlank() || vehicles.isNotEmpty()

    /** Adds a vehicle, or puts it in the place of the one numbered [replacing]. Null when another vehicle has this number. */
    fun with(vehicle: Vehicle, replacing: String? = null): OwnerProfile? {
        if (vehicles.any { it.number == vehicle.number && it.number != replacing }) return null
        val known = vehicles.any { it.number == replacing }
        return copy(vehicles = if (known) vehicles.map { if (it.number == replacing) vehicle else it } else vehicles + vehicle)
    }

    fun without(number: String): OwnerProfile = copy(vehicles = vehicles.filter { it.number != number })
}

enum class Ownership {
    /** Clearly the user's own, so it may be saved without asking. */
    MINE,
    OTHER_VEHICLE,
    NO_VEHICLE_NUMBER,

    /** Only the name of the bike or car is on it. Many people own the same model, so this needs an answer. */
    ONLY_VEHICLE_NAME,
    NAME_NOT_FOUND,
}

object OwnerMatcher {
    fun check(found: Classification, text: String, profile: OwnerProfile): Ownership {
        if (found.type in RuleBasedClassifier.vehicleTypes) {
            return when {
                found.byVehicleName -> if (hasName(text, profile.name)) Ownership.MINE else Ownership.ONLY_VEHICLE_NAME
                profile.vehicles.any { it.number == found.vehicleNumber } -> Ownership.MINE
                found.vehicleNumber != null -> Ownership.OTHER_VEHICLE
                else -> Ownership.NO_VEHICLE_NUMBER
            }
        }
        return if (hasName(text, profile.name)) Ownership.MINE else Ownership.NAME_NOT_FOUND
    }

    /** True when the name is too short to decide on, such as a first name alone. */
    fun needsFullName(name: String): Boolean = nameParts(name).size < 2

    /**
     * The first and last name must appear close together, in any order. A middle name is optional, because
     * papers often leave it out. One misread letter is forgiven, and so is a missing space.
     */
    private fun hasName(text: String, name: String): Boolean {
        val parts = nameParts(name)
        if (parts.size < 2) return false
        val first = parts.first()
        val last = parts.last()
        val words = words(text)
        if (words.any { it == first + last || it == last + first }) return true
        return words.windowed(parts.size + 1, partialWindows = true).any { near ->
            (first in near && near.any { same(it, last) }) || (last in near && near.any { same(it, first) })
        }
    }

    private fun nameParts(name: String) = words(name).filter { it.length > 1 }

    /** Equal, or one letter wrong. Short names must match exactly. */
    private fun same(a: String, b: String): Boolean =
        a == b || (a.length == b.length && a.length >= 5 && a.indices.count { a[it] != b[it] } == 1)

    private fun words(value: String) = value.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
}
