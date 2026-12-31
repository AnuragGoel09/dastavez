package com.anurag.dastavez.core.search

enum class FileKind(val label: String, private val extensions: Set<String>) {
    PDF("PDF", setOf("pdf")),
    PHOTO("Photo", setOf("jpg", "jpeg", "png", "webp", "heic")),
    OFFICE("Word, Excel or text", setOf("doc", "docx", "xls", "xlsx", "txt"));

    companion object {
        fun of(fileName: String): FileKind? = fileName.substringAfterLast('.', "").lowercase().let { end -> entries.firstOrNull { end in it.extensions } }
    }
}

enum class Age(val label: String, private val fromDays: Int, private val toDays: Int) {
    WEEK("Last 7 days", 0, 7),
    MONTH("Last 30 days", 0, 30),
    YEAR("Last year", 0, 365),
    OLDER("Older than a year", 365, Int.MAX_VALUE);

    fun includes(time: Long, now: Long): Boolean = ((now - time).coerceAtLeast(0) / 86_400_000L).let { it >= fromDays && it < toDays }
}

enum class PaperState(val label: String) { STARRED("Starred"), EXPIRING("Expired or expiring") }

/** Null means "any". Every search in the app uses the same filters, though not every list offers all of them. */
data class SearchFilter(
    val category: String? = null,
    /** What the paper is, such as RC or Marksheet. */
    val type: String? = null,
    val kind: FileKind? = null,
    val age: Age? = null,
    val folder: String? = null,
    val state: PaperState? = null,
    /** Only papers that carry the user's name or vehicle number. */
    val onlyMine: Boolean = false,
) {
    val isActive: Boolean get() = this != SearchFilter()
}

/** A file on the phone that was found but not saved. Its text stays in the database, because there can be thousands. */
data class FoundItem(
    val path: String,
    val title: String,
    val category: String,
    val type: String,
    val alternative: String = "",
    val modified: Long = 0,
    /** Has the user's name or vehicle, so it is never offered for clearing away. */
    val isMine: Boolean = false,
) {
    val name: String get() = path.substringAfterLast('/')
    val folder: String get() = path.substringBeforeLast('/', "").substringAfterLast('/')
}

object FileSearch {
    const val NOT_SORTED = "Not sure"

    fun words(query: String): List<String> = Words.asked(query)

    /**
     * Every word must be found, because the user may act on the whole result at once.
     * [inText] holds, for each word, the paths of files that contain it.
     */
    fun find(query: String, items: List<FoundItem>, filter: SearchFilter, inText: Map<String, Set<String>>, now: Long): List<String> {
        val allowed = items.filter { fits(it, filter, now) }
        if (query.isBlank()) return allowed.sortedByDescending { it.modified }.map { it.path }
        val words = words(query)
        if (words.isEmpty()) return emptyList()
        return rank(words, allowed, inText, typos = false).ifEmpty { rank(words, allowed, inText, typos = true) }
    }

    fun fits(item: FoundItem, filter: SearchFilter, now: Long): Boolean =
        (filter.category == null || item.category.ifBlank { NOT_SORTED } == filter.category) &&
            (filter.type == null || item.type == filter.type || item.alternative == filter.type) &&
            (filter.kind == null || FileKind.of(item.name) == filter.kind) &&
            (filter.age == null || filter.age.includes(item.modified, now)) &&
            (filter.folder == null || item.folder == filter.folder) &&
            (!filter.onlyMine || item.isMine)

    private fun rank(words: List<String>, items: List<FoundItem>, inText: Map<String, Set<String>>, typos: Boolean): List<String> {
        val meanings = words.associateWith { Words.meanings(it, typos) }
        return items.mapNotNull { item ->
            val names = "${item.name} ${item.title} ${item.type} ${item.alternative}"
            val places = "${item.category} ${item.folder}"
            val scores = words.map { word ->
                when {
                    has(names, meanings.getValue(word), typos) -> 10
                    has(places, meanings.getValue(word), typos) -> 6
                    item.path in inText[word].orEmpty() -> 2
                    else -> return@mapNotNull null
                }
            }
            item to scores.sum()
        }.sortedWith(compareByDescending<Pair<FoundItem, Int>> { it.second }.thenByDescending { it.first.modified }).map { it.first.path }
    }

    private val inner = Regex("\\p{Lu}?\\p{Ll}+|\\p{Lu}+(?!\\p{Ll})|\\d+")

    /** Names are often written together, as in "BikeInvoice2030", so longer words may be anywhere. "RC" must stand alone. */
    private fun has(value: String, group: Set<String>, typos: Boolean): Boolean {
        // "BikeRC2030" also has the parts "Bike", "RC" and "2030".
        val parts = Words.split(value) + inner.findAll(value).map { it.value.lowercase() }
        return group.any { word ->
            if (word.length >= 4) value.contains(word, ignoreCase = true) || (typos && parts.any { Words.similar(it, word) })
            else parts.any { it == word || (word.length == 3 && it.startsWith(word)) }
        }
    }
}

/** Files that look alike, so that one answer can settle all of them. */
data class FileGroup(val title: String, val paths: List<String>)

object Lookalikes {
    private const val SMALLEST = 3
    private const val SMALLEST_FOLDER = 6

    // These say nothing about what a file is.
    private val plain = setOf(
        "doc", "document", "documents", "file", "files", "img", "image", "scan", "scanned", "camscanner", "adobe", "screenshot", "photo", "pdf", "wa",
        "download", "copy", "final", "new", "page", "pages", "untitled", "the", "of", "and", "for", "to", "in", "on", "by", "from", "my", "ver", "version", "rev",
        "jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec", "january", "february", "march", "april", "june",
        "july", "august", "september", "october", "november", "december", "am", "pm", "at",
    )

    /** Each file is in one group at most. Files that carry the user's name or vehicle are left out, and so are odd ones. */
    fun group(items: List<FoundItem>): List<FileGroup> {
        val left = items.filterNot { it.isMine }.toMutableList()
        val groups = mutableListOf<FileGroup>()
        fun take(smallest: Int, title: (String) -> String, key: (FoundItem) -> String?) {
            left.groupBy(key).filter { (name, same) -> !name.isNullOrBlank() && same.size >= smallest }.forEach { (name, same) ->
                groups += FileGroup(title(name!!), same.map { it.path })
                left -= same.toSet()
            }
        }
        take(SMALLEST, { "Named “$it”" }) { pattern(it.name) }
        take(SMALLEST, { it }) { item -> item.title.takeIf { it.isNotBlank() && item.type.isNotBlank() } }
        take(SMALLEST_FOLDER, { "In the folder $it" }) { item -> item.folder.takeIf { item.type.isBlank() } }
        return groups.sortedByDescending { it.paths.size }
    }

    /** "Invoice_2030-01 (2).pdf" and "invoice 2030-02.pdf" both become "invoice". Null when only numbers and plain words are left. */
    internal fun pattern(fileName: String): String? {
        val words = Regex("\\p{L}+").findAll(fileName.substringBeforeLast('.').lowercase()).map { it.value }.filter { it.length > 1 && it !in plain }.toList()
        return words.take(4).joinToString(" ").takeIf { it.length >= 3 }
    }
}
