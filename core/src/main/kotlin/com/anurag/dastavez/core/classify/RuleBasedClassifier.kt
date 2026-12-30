package com.anurag.dastavez.core.classify

import java.time.DateTimeException
import java.time.LocalDate

/** Free, offline and private. Handles documents with a predictable format. */
class RuleBasedClassifier : DocumentClassifier {

    private class Rule(
        val type: String,
        val category: String,
        val isIdentity: Boolean = false,
        val isVehicle: Boolean = false,
        vararg patterns: String,
    ) {
        private val regexes = patterns.map { Regex(it, RegexOption.IGNORE_CASE) }
        fun matches(text: String) = regexes.all { it.containsMatchIn(text) }
    }

    // Order matters: specific documents come before general ones.
    private val rules = listOf(
        Rule("PUC", "Vehicle", false, true, "pollution under control"),
        Rule("Insurance", "Vehicle", false, true, "insur", "policy", "chassis|engine no|registration (no|number|mark)|two wheeler|private car"),
        Rule("RC", "Vehicle", true, true, "registration certificate|certificate of registration", "chassis|engine|vehicle|maker"),
        Rule("Driving Licence", "Identity", true, false, "driving licen[cs]e"),
        Rule("Rent Agreement", "House", false, false, "rent(al)? agreement|lease (agreement|deed)|leave and licen[cs]e"),
        Rule("Rent Receipt", "House", false, false, "rent receipt"),
        Rule("Passport", "Identity", true, false, "republic of india", "passport"),
        Rule("Aadhaar", "Identity", true, false, "aadha+r|unique identification authority"),
        Rule("PAN Card", "Identity", true, false, "income tax department|permanent account number", "permanent account number"),
        Rule("Marksheet", "Education", false, false, "mark ?sheet|statement of marks|grade (card|sheet)|marks statement"),
        Rule("Degree Certificate", "Education", false, false, "university|institute|college", "degree of|bachelor of|master of"),
        Rule("Health Insurance", "Health", false, false, "health", "insur", "policy"),
    )

    override suspend fun classify(input: ClassificationInput): Classification? {
        val rule = rules.firstOrNull { it.matches(input.text) } ?: return null
        val number = if (rule.isVehicle) VehicleNumber.find(input.text) else null
        val category = if (rule.isVehicle) vehicleCategory(input, number) else rule.category
        return Classification(
            title = if (rule.isVehicle) "$category ${rule.type}" else rule.type,
            category = category,
            type = rule.type,
            expiry = ExpiryExtractor.find(input.text),
            vehicleNumber = number,
            isIdentity = rule.isIdentity,
            source = Classification.Source.RULES,
        )
    }

    private fun vehicleCategory(input: ClassificationInput, number: String?): String =
        number?.let { input.vehicleCategories[it] }
            ?: when {
                BIKE.containsMatchIn(input.text) -> "Bike"
                CAR.containsMatchIn(input.text) -> "Car"
                else -> "Vehicle"
            }

    private companion object {
        val BIKE = Regex("motor ?cycle|m-cycle|scooter|two[ -]?wheeler|\\b2WN\\b", RegexOption.IGNORE_CASE)
        val CAR = Regex("motor ?car|private car|\\bLMV\\b|four[ -]?wheeler", RegexOption.IGNORE_CASE)
    }
}

object VehicleNumber {
    private val pattern = Regex("""\b([A-Z]{2}[ -]?\d{1,2}[ -]?[A-Z]{1,3}[ -]?\d{4}|\d{2}[ -]?BH[ -]?\d{4}[ -]?[A-Z]{1,2})\b""")

    fun find(text: String): String? =
        pattern.find(text.uppercase())?.value?.filter { it.isLetterOrDigit() }
}

/** Finds a date that follows an expiry phrase. Day comes first, as in Indian documents. */
object ExpiryExtractor {
    private const val PHRASE =
        "valid(?:ity)?\\s*(?:up\\s*to|upto|till|until|to)|expiry(?:\\s*date)?|expires(?:\\s*on)?|date of expiry|regn?\\.?\\s*validity"
    private val numeric = Regex("(?:$PHRASE)[^\\d\\n]{0,20}(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{4})", RegexOption.IGNORE_CASE)
    private val named = Regex("(?:$PHRASE)[^\\d\\n]{0,20}(\\d{1,2})[-/. ]([a-z]{3})[a-z]*[-/. ,]+(\\d{4})", RegexOption.IGNORE_CASE)
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    fun find(text: String): LocalDate? {
        val dates = numeric.findAll(text).mapNotNull { date(it, it.groupValues[2].toInt()) } +
            named.findAll(text).mapNotNull { date(it, months.indexOf(it.groupValues[2].lowercase()) + 1) }
        return dates.maxOrNull()
    }

    private fun date(match: MatchResult, month: Int): LocalDate? = try {
        LocalDate.of(match.groupValues[3].toInt(), month, match.groupValues[1].toInt())
    } catch (_: DateTimeException) {
        null
    }
}
