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
        val words = tokenize(query).filterNot { it in stopWords }
        if (words.isEmpty()) return emptyList()
        val groups = words.map { word -> synonyms.filter { word in it }.flatten().toSet() + word }
        return documents.map { it.id to score(it, groups) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    private fun score(document: SearchableDocument, groups: List<Set<String>>): Int {
        val title = tokenize("${document.title} ${document.type}")
        val category = tokenize(document.category)
        val text = tokenize(document.text).toSet()
        val scores = groups.map { group ->
            when {
                title.any { matches(it, group) } -> 10
                category.any { matches(it, group) } -> 6
                text.any { matches(it, group) } -> 2
                else -> 0
            }
        }
        // Matching more of the query always beats matching one word strongly.
        return if (scores.all { it == 0 }) 0 else scores.count { it > 0 } * 100 + scores.sum()
    }

    // Prefix matching from three letters, so results appear while typing.
    private fun matches(token: String, group: Set<String>) =
        group.any { token == it || (it.length >= 3 && token.startsWith(it)) }

    private fun tokenize(value: String) = value.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    private companion object {
        val stopWords = setOf("my", "the", "a", "an", "of", "for", "show", "find", "me", "get", "where", "is", "document", "documents", "paper", "papers", "please", "to", "in")
        val synonyms = listOf(
            setOf("rc", "registration"),
            setOf("dl", "licence", "license", "driving"),
            setOf("bike", "motorcycle", "scooter"),
            setOf("puc", "pollution"),
            setOf("rent", "house", "flat", "lease", "home", "apartment"),
            setOf("marksheet", "marks", "grade", "result"),
            setOf("education", "degree", "college", "school"),
            setOf("insurance", "policy"),
        )
    }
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
