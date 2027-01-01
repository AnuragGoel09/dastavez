package com.anurag.dastavez.core.meaning

import com.anurag.dastavez.core.classify.Categories
import com.anurag.dastavez.core.classify.CategoryMatcher
import com.anurag.dastavez.core.classify.Classification
import com.anurag.dastavez.core.classify.ClassificationInput
import com.anurag.dastavez.core.classify.DocumentKinds
import com.anurag.dastavez.core.classify.Ownership
import com.anurag.dastavez.core.classify.RuleBasedClassifier

enum class Confidence { STRONG, GOOD, WEAK }

/**
 * [alternative] is set when the rules and the model disagree, so the user can settle it.
 * [pending] means that the second opinion could not be asked. The rules decided alone for now.
 */
data class Judgement(
    val classification: Classification?,
    val confidence: Confidence,
    val alternative: Classification? = null,
    val pending: Boolean = false,
)

enum class AutoSaveLevel {
    /** The rules and the model must agree. */
    CAREFUL,

    /** Also when only one of them is sure, as long as the other does not object. */
    BALANCED,

    /** Anything that is probably right. */
    RELAXED,
}

/** Combines the exact rules with the model's sense of meaning. Works without the model too. */
class Judge(private val rules: RuleBasedClassifier, private val second: SecondOpinion) {

    suspend fun judge(input: ClassificationInput): Judgement = judgeAll(listOf(input)).single()

    /** Papers judged together share a request when the second opinion comes from an online service. */
    suspend fun judgeAll(inputs: List<ClassificationInput>): List<Judgement> {
        if (inputs.isEmpty()) return emptyList()
        val opinions = second.rank(inputs)
        return inputs.mapIndexed { index, input ->
            val scores = opinions.getOrNull(index)
            weigh(input, scores.orEmpty()).let { if (scores == null) it.copy(pending = true) else it }
        }
    }

    private suspend fun weigh(input: ClassificationInput, scores: List<MeaningScore>): Judgement {
        val byRule = rules.classify(input)
        if (scores.isEmpty()) return Judgement(byRule, if (byRule == null) Confidence.WEAK else Confidence.GOOD)

        val best = scores.first()
        val lead = best.score - (scores.getOrNull(1)?.score ?: 0f)
        if (byRule == null) {
            if (best.label.type.isBlank() || lead < SLIGHT) return Judgement(null, Confidence.WEAK)
            return Judgement(describe(best.label, input), if (lead >= CLEAR) Confidence.STRONG else Confidence.GOOD)
        }

        if (byRule.byVehicleName) vehicleObjection(byRule, best, scores, input)?.let { return it }
        val ruleType = base(byRule.type)
        if (best.label.type == ruleType) return Judgement(named(byRule, best.label.title), Confidence.STRONG)
        val ruleScore = scores.firstOrNull { it.label.type == ruleType }?.score
            ?: return Judgement(byRule, Confidence.GOOD) // The model has no opinion on this type.
        // A small difference is noise. A clear one means that the rule may have been fooled by a few words.
        if (best.score - ruleScore < CLEAR) return Judgement(byRule, Confidence.GOOD)
        return Judgement(byRule, Confidence.WEAK, describe(best.label, input))
    }

    /**
     * A bike's name alone is a weak clue: a brochure or a chat can mention it too. So the model gets a veto here.
     * It can stop such a paper from being saved alone, but it never adds confidence. Null when it does not object.
     */
    private fun vehicleObjection(byRule: Classification, best: MeaningScore, scores: List<MeaningScore>, input: ClassificationInput): Judgement? {
        if (best.label.type in RuleBasedClassifier.vehicleTypes) return null
        val vehicle = scores.filter { it.label.type in RuleBasedClassifier.vehicleTypes }.maxOfOrNull { it.score } ?: return null
        if (best.score - vehicle < CLEAR) return Judgement(byRule, Confidence.WEAK) // Doubtful, so the user is asked.
        return if (best.label.type.isBlank()) Judgement(null, Confidence.WEAK) else Judgement(byRule, Confidence.WEAK, describe(best.label, input))
    }

    private fun base(type: String) =
        if (type == DocumentKinds.CLASS_10 || type == DocumentKinds.CLASS_12) DocumentKinds.MARKSHEET else type

    private fun describe(label: MeaningLabel, input: ClassificationInput): Classification? {
        if (label.type.isBlank()) return null
        rules.describe(label.type, input, Classification.Source.MODEL)?.let { return named(it, label.title) }
        val category = CategoryMatcher.reuseOrCreate(label.category ?: return null, input.existingCategories)
        return Classification(title = label.title ?: label.type, category = category, type = label.type, source = Classification.Source.MODEL)
    }

    companion object {
        /** Vehicle papers and ID cards keep their usual name, such as "Bike Insurance". Others may get a more telling one. */
        fun named(found: Classification, title: String?): Classification =
            if (title.isNullOrBlank() || found.type in RuleBasedClassifier.vehicleTypes || found.type in RuleBasedClassifier.idCards) found
            else found.copy(title = title)

        // Starting values. They need tuning on real documents.
        private const val SLIGHT = 0.02f
        private const val CLEAR = 0.05f

        /**
         * Confidence says what a paper is. Ownership says whose it is. Both are needed to save without asking.
         * A new category is never created silently.
         */
        fun maySaveAlone(judgement: Judgement, owner: Ownership, level: AutoSaveLevel, modelInUse: Boolean, categories: List<String>): Boolean {
            val found = judgement.classification ?: return false
            if (owner != Ownership.MINE || judgement.alternative != null) return false
            if (found.category !in categories && found.category !in fixed) return false
            return when (level) {
                AutoSaveLevel.CAREFUL ->
                    found.source == Classification.Source.RULES && (judgement.confidence == Confidence.STRONG || !modelInUse)
                AutoSaveLevel.BALANCED ->
                    if (found.source == Classification.Source.RULES) judgement.confidence != Confidence.WEAK
                    else judgement.confidence == Confidence.STRONG
                AutoSaveLevel.RELAXED -> judgement.confidence != Confidence.WEAK
            }
        }

        private val fixed = with(Categories) { setOf(BIKE, CAR, HOUSE, EDUCATION, IDENTITY, WORK, FINANCE, BILLS, HEALTH, TRAVEL) }
    }
}
