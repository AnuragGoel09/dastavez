package com.anurag.dastavez.core.stacks

import com.anurag.dastavez.core.classify.DocumentKinds as Kind

data class StackDocument(
    val id: Long,
    val type: String,
    val category: String,
    val text: String,
    val vehicleNumber: String?,
    val expiryEpochDay: Long?,
    val isPdf: Boolean,
    val addedAt: Long,
    /** The user picked this as the main copy. */
    val chosenAsMain: Boolean = false,
    /** The user said this is not a copy of anything. */
    val standsAlone: Boolean = false,
)

/** [copies] show the same paper as [main]. [older] are earlier versions of it, such as last year's insurance. */
data class Stack(val main: Long, val copies: List<Long> = emptyList(), val older: List<Long> = emptyList()) {
    val all: List<Long> get() = listOf(main) + copies + older
}

/** Groups documents that look alike, even when their files are different. Nothing is deleted or hidden for good. */
object Stacks {
    private const val SAME_WORDS = 0.6
    private const val MIN_WORDS = 15
    private val expiring = setOf(Kind.INSURANCE, Kind.PUC, Kind.PASSPORT, Kind.LICENCE, Kind.RENT_AGREEMENT, "Health Insurance")
    private val oneNumberPerPerson = setOf(Kind.AADHAAR, Kind.PAN, Kind.PASSPORT, Kind.LICENCE, Kind.VOTER)

    private class Prepared(val document: StackDocument) {
        private val tokens = document.text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        val words = tokens.filter { token -> token.length >= 3 && token.none { it.isDigit() } }.toSet()
        val numbers = tokens.filter { token -> token.any { it.isDigit() } }.toSet()

        /** Long numbers that identify a card. Spaces inside a number are ignored. */
        val ids = Regex("\\d(?:[ -]?\\d){7,15}|\\b[A-Z]{5}\\d{4}[A-Z]\\b|\\b[A-Z]\\d{7}\\b|\\b[A-Z]{3}\\d{7}\\b")
            .findAll(document.text.uppercase()).map { match -> match.value.filter { it.isLetterOrDigit() } }.toSet()
    }

    fun build(documents: List<StackDocument>): List<Stack> {
        val groups = mutableListOf<MutableList<Prepared>>()
        for (document in documents.sortedBy { it.id }) {
            val next = Prepared(document)
            val home = if (document.standsAlone) null else groups.firstOrNull { group -> group.any { related(it, next) } }
            if (home == null) groups += mutableListOf(next) else home += next
        }
        return groups.map { group -> arrange(group.map { it.document }) }
    }

    private fun related(a: Prepared, b: Prepared) = sameOwnerAndKind(a, b) && (isCopy(a, b) || isVersion(a, b))

    private fun sameOwnerAndKind(a: Prepared, b: Prepared): Boolean {
        val x = a.document; val y = b.document
        return !x.standsAlone && !y.standsAlone && x.type == y.type && x.category == y.category && x.vehicleNumber == y.vehicleNumber
    }

    private fun isCopy(a: Prepared, b: Prepared): Boolean {
        val x = a.document; val y = b.document
        if (x.expiryEpochDay != null && y.expiryEpochDay != null && x.expiryEpochDay != y.expiryEpochDay) return false
        if (x.type == Kind.RC && x.vehicleNumber != null) return true
        if (x.type in oneNumberPerPerson && a.ids.any { it in b.ids }) return true
        if (a.words.size < MIN_WORDS || b.words.size < MIN_WORDS) return false
        // Two payslips share nearly all their words. Their numbers tell them apart.
        val sameNumbers = minOf(a.numbers.size, b.numbers.size) < 3 || overlap(a.numbers, b.numbers) >= SAME_WORDS
        return sameNumbers && overlap(a.words, b.words) >= SAME_WORDS
    }

    private fun isVersion(a: Prepared, b: Prepared): Boolean {
        val x = a.document; val y = b.document
        if (x.type !in expiring || x.expiryEpochDay == null || y.expiryEpochDay == null || x.expiryEpochDay == y.expiryEpochDay) return false
        return x.vehicleNumber != null || overlap(a.words, b.words) >= SAME_WORDS
    }

    private fun overlap(a: Set<String>, b: Set<String>): Double {
        val shared = a.count { it in b }
        val total = a.size + b.size - shared
        return if (total == 0) 0.0 else shared.toDouble() / total
    }

    private fun arrange(group: List<StackDocument>): Stack {
        val newest = group.mapNotNull { it.expiryEpochDay }.maxOrNull()
        val (current, older) = group.partition { newest == null || it.expiryEpochDay == null || it.expiryEpochDay == newest || it.type !in expiring }
        val ordered = current.sortedWith(
            compareByDescending<StackDocument> { it.chosenAsMain }.thenByDescending { it.isPdf }
                .thenByDescending { it.text.length }.thenByDescending { it.addedAt },
        )
        return Stack(ordered.first().id, ordered.drop(1).map { it.id }, older.sortedByDescending { it.expiryEpochDay }.map { it.id })
    }
}
