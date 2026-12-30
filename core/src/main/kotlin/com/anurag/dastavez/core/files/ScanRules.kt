package com.anurag.dastavez.core.files

data class FileStamp(val path: String, val size: Long, val modified: Long)

data class ScanDiff(val toRead: List<FileStamp>, val gone: List<String>)

/** Decides which phone files matter. Kept free of Android code so it can be tested. */
object ScanRules {
    val documents = setOf("pdf", "docx", "xlsx", "doc")
    val photos = setOf("jpg", "jpeg", "png", "webp", "heic")
    private const val MAX_SIZE = 50L * 1024 * 1024
    private val privateFolders = setOf("Android/data", "Android/obb")

    // Files with telling names are read first, so the important ones show up early.
    private val likely = Regex(
        "(^|[^a-z])(rc|dl|puc|pan|cv)([^a-z]|$)|insur|policy|licen[cs]e|aadha|mark ?sheet|degree|passport|resume|rent|certificate|10th|12th",
        RegexOption.IGNORE_CASE,
    )

    /** [relativePath] uses "/" and starts below the phone's storage root. */
    fun shouldEnter(relativePath: String): Boolean =
        relativePath !in privateFolders && !relativePath.substringAfterLast('/').startsWith(".")

    fun accepts(name: String, size: Long, includePhotos: Boolean): Boolean {
        val extension = name.substringAfterLast('.', "").lowercase()
        return !name.startsWith(".") && size in 1..MAX_SIZE &&
            (extension in documents || (includePhotos && extension in photos))
    }

    /** Only new or changed files are read again, which keeps repeat scans fast. */
    fun diff(known: List<FileStamp>, current: List<FileStamp>): ScanDiff {
        val before = known.associateBy { it.path }
        val now = current.map { it.path }.toSet()
        return ScanDiff(
            toRead = current.filter { before[it.path] != it }.sortedWith(
                compareByDescending<FileStamp> { likely.containsMatchIn(it.path.substringAfterLast('/')) }.thenByDescending { it.modified },
            ),
            gone = known.map { it.path }.filter { it !in now },
        )
    }
}
