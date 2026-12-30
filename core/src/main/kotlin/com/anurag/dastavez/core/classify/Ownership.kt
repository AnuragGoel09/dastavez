package com.anurag.dastavez.core.classify

data class Vehicle(val kind: String, val number: String) {
    companion object {
        /** Null when the number does not look like an Indian registration number. */
        fun of(kind: String, number: String): Vehicle? {
            val clean = number.uppercase().filter { it.isLetterOrDigit() }
            return if (VehicleIds.registration(clean) == clean) Vehicle(kind, clean) else null
        }
    }
}

/** What the user told the app about themselves. It stays on the phone. */
data class OwnerProfile(val name: String = "", val vehicles: List<Vehicle> = emptyList()) {
    val isSet: Boolean get() = name.isNotBlank() || vehicles.isNotEmpty()
}

enum class Ownership {
    /** Clearly the user's own, so it may be saved without asking. */
    MINE,
    OTHER_VEHICLE,
    NO_VEHICLE_NUMBER,
    NAME_NOT_FOUND,
}

object OwnerMatcher {
    fun check(found: Classification, text: String, profile: OwnerProfile): Ownership {
        if (found.type in RuleBasedClassifier.vehicleTypes) {
            return when {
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
