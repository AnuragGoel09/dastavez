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

    /** Every part of the name must appear close together, in any order. A single word is too weak to decide on. */
    private fun hasName(text: String, name: String): Boolean {
        val parts = words(name).filter { it.length > 1 }.toSet()
        if (parts.size < 2) return false
        return words(text).windowed(parts.size + 1, partialWindows = true).any { it.containsAll(parts) }
    }

    private fun words(value: String) = value.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
}
