package com.anurag.dastavez.core.classify

import com.anurag.dastavez.core.ai.AiException
import java.time.LocalDate

data class ClassificationInput(
    val text: String,
    val fileName: String,
    val existingCategories: List<String>,
    /** Registration or chassis number to category, learned from saved documents. */
    val vehicleCategories: Map<String, String> = emptyMap(),
    /** Registration or chassis number to the user's own vehicle. */
    val ownVehicles: Map<String, Vehicle> = emptyMap(),
)

data class Classification(
    val title: String,
    val category: String,
    val type: String,
    val expiry: LocalDate? = null,
    val vehicleNumber: String? = null,
    val isIdentity: Boolean = false,
    val source: Source,
    /** The vehicle was recognized by its name alone, without a number. */
    val byVehicleName: Boolean = false,
) {
    enum class Source { RULES, MODEL, AI }
}

data class ClassificationResult(val classification: Classification?, val warning: String? = null)

/** STRATEGY: returns null when this classifier does not recognize the document. */
fun interface DocumentClassifier {
    suspend fun classify(input: ClassificationInput): Classification?
}

/** CHAIN OF RESPONSIBILITY: the first classifier that recognizes the document wins. */
class ClassifierChain(private val classifiers: List<DocumentClassifier>) {
    suspend fun classify(input: ClassificationInput): ClassificationResult {
        var warning: String? = null
        for (classifier in classifiers) {
            try {
                val found = classifier.classify(input) ?: continue
                val category = CategoryMatcher.reuseOrCreate(found.category, input.existingCategories)
                return ClassificationResult(found.copy(category = category), warning)
            } catch (e: AiException) {
                warning = e.message // The user can still fill in the details by hand.
            }
        }
        return ClassificationResult(null, warning)
    }
}

/** Prevents near-duplicate categories such as "Car", "Cars" and "My Car". */
object CategoryMatcher {
    private val vehicleWords = setOf("vehicle", "automobile", "transport", "auto")
    private val groups = listOf(
        setOf("bike", "motorcycle", "motorbike", "scooter", "two wheeler"),
        setOf("car", "four wheeler"),
        setOf("house", "home", "rent", "rental", "flat", "apartment", "housing"),
        setOf("education", "school", "college", "university", "academic", "academics"),
        setOf("health", "medical", "hospital"),
        setOf("identity", "id", "id card", "identification"),
        setOf("work", "job", "office", "career", "employment"),
        setOf("finance", "bank", "banking", "tax", "financial"),
        setOf("bill", "utility", "utilities", "utility bill"),
        setOf("travel", "trip", "ticket"),
    )

    fun reuseOrCreate(proposed: String, existing: List<String>): String {
        val key = normalize(proposed)
        existing.firstOrNull { normalize(it) == key }?.let { return it }
        // A plain "Vehicle" category is never created next to an existing Bike or Car.
        if (key in vehicleWords) {
            existing.firstOrNull { it in listOf(VehicleKind.BIKE, VehicleKind.CAR) }?.let { return it }
        }
        val group = groups.firstOrNull { key in it }
        if (group != null) existing.firstOrNull { normalize(it) in group }?.let { return it }
        return proposed.trim().replaceFirstChar { it.uppercase() }
    }

    private fun normalize(value: String): String = value.trim().lowercase()
        .removePrefix("my ").removeSuffix(" documents").removeSuffix(" document")
        .let { if (it.length > 3 && it.endsWith("s") && !it.endsWith("ss")) it.dropLast(1) else it }
}
