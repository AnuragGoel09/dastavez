package com.anurag.dastavez.core.search

import com.anurag.dastavez.core.ai.AiProvider
import com.anurag.dastavez.core.ai.AiRequest

data class SearchableDocument(
    val id: Long,
    val title: String,
    val category: String,
    val type: String,
    val text: String,
)

/** STRATEGY: returns matching document ids, best match first. */
interface DocumentSearch {
    suspend fun search(query: String, documents: List<SearchableDocument>): List<Long>
}

/** Instant and offline. Understands common synonyms. */
class LocalSearch : DocumentSearch {
    override suspend fun search(query: String, documents: List<SearchableDocument>): List<Long> =
        rank(query, documents)

    fun rank(query: String, documents: List<SearchableDocument>): List<Long> {
        val words = Words.asked(query)
        if (words.isEmpty()) return emptyList()
        val exact = rank(words, documents, typos = false)
        return exact.ifEmpty { rank(words, documents, typos = true) }
    }

    private fun rank(words: List<String>, documents: List<SearchableDocument>, typos: Boolean): List<Long> {
        val groups = words.map { Words.meanings(it, typos) }
        return documents.map { it.id to score(it, groups, typos) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    private fun score(document: SearchableDocument, groups: List<Set<String>>, typos: Boolean): Int {
        val title = Words.split("${document.title} ${document.type}")
        val category = Words.split(document.category)
        val text = Words.split(document.text).toSet()
        val scores = groups.map { group ->
            when {
                title.any { matches(it, group, typos) } -> 10
                category.any { matches(it, group, typos) } -> 6
                text.any { matches(it, group) } -> 2
                else -> 0
            }
        }
        // Matching more of the query always beats matching one word strongly.
        return if (scores.all { it == 0 }) 0 else scores.count { it > 0 } * 100 + scores.sum()
    }

    // Prefix matching from three letters, so results appear while typing.
    private fun matches(token: String, group: Set<String>, typos: Boolean = false) =
        group.any { token == it || (it.length >= 3 && token.startsWith(it)) || (typos && Words.similar(token, it)) }
}

/** What the user's words can mean. Shared by every search in the app. */
internal object Words {
    /** The words that matter. */
    fun asked(query: String): List<String> = split(query).filterNot { it in stopWords }

    fun meanings(word: String, typos: Boolean): Set<String> =
        synonyms.filter { group -> group.any { it == word || (typos && similar(it, word)) } }.flatten().toSet() + word

    /** True when the words differ by one or two letters. Short words and numbers must match exactly. */
    fun similar(a: String, b: String): Boolean {
        val shortest = minOf(a.length, b.length)
        if (shortest < 5 || a.any { it.isDigit() } || b.any { it.isDigit() }) return false
        val allowed = if (shortest >= 8) 2 else 1
        if (kotlin.math.abs(a.length - b.length) > allowed) return false
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val next = IntArray(b.length + 1)
            next[0] = i
            for (j in 1..b.length) {
                next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            row = next
        }
        return row[b.length] <= allowed
    }

    fun split(value: String) = value.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    private val stopWords = setOf("my", "the", "a", "an", "of", "for", "show", "find", "me", "get", "where", "is", "document", "documents", "paper", "papers", "please", "to", "in")
    private val synonyms = listOf(
        setOf("rc", "registration"),
        setOf("dl", "licence", "license", "driving"),
        setOf("bike", "motorcycle", "scooter"),
        setOf("puc", "pollution"),
        setOf("rent", "house", "flat", "lease", "home", "apartment"),
        setOf("marksheet", "marks", "grade", "result"),
        setOf("education", "degree", "college", "school"),
        setOf("insurance", "policy"),
        setOf("10", "10th", "tenth", "matric"),
        setOf("12", "12th", "twelfth", "intermediate"),
        setOf("resume", "cv", "biodata"),
        setOf("aadhaar", "aadhar", "adhar", "adhaar"),
        setOf("payslip", "salary"),
    )
}

/** For questions in the user's own words. Sends only titles and categories, never document text. */
class AiSearch(private val provider: () -> AiProvider?) : DocumentSearch {
    override suspend fun search(query: String, documents: List<SearchableDocument>): List<Long> {
        val ai = provider() ?: return emptyList()
        if (documents.isEmpty()) return emptyList()
        val list = documents.joinToString("\n") { "${it.id} | ${it.title} | ${it.category} | ${it.type}" }
        val answer = ai.generate(AiRequest(SYSTEM, "Question: $query\nDocuments:\n$list"))
        val known = documents.map { it.id }.toSet()
        return Regex("\\d+").findAll(answer).mapNotNull { it.value.toLongOrNull() }
            .filter { it in known }.distinct().toList()
    }

    private companion object {
        val SYSTEM = """
            Pick the documents that answer the question. Each line is: id | title | category | type.
            Reply with only the matching ids, best first, separated by commas. Reply NONE if nothing fits.
        """.trimIndent()
    }
}
