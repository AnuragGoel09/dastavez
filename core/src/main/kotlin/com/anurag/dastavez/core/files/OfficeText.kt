package com.anurag.dastavez.core.files

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Reads text from Word, Excel and plain text files. No OCR is needed for these. */
object OfficeText {
    private const val MAX_BYTES = 8 * 1024 * 1024 // Protects against files that unpack to a huge size.
    private val piece = Regex("<(?:w:)?t(?: [^>]*)?>([^<]*)</(?:w:)?t>|</(?:w:p|si)>|<w:(?:tab|br)/>")

    fun read(input: InputStream, extension: String): String = when (extension) {
        "txt" -> input.readLimited().toString(Charsets.UTF_8)
        "docx" -> readXml(input, "word/document.xml")
        "xlsx" -> readXml(input, "xl/sharedStrings.xml")
        else -> ""
    }.trim()

    private fun readXml(input: InputStream, part: String): String {
        val zip = ZipInputStream(input)
        while (true) {
            val entry = zip.nextEntry ?: return ""
            if (entry.name == part) return extract(zip.readLimited().toString(Charsets.UTF_8))
        }
    }

    private fun extract(xml: String) = buildString {
        piece.findAll(xml).forEach { match ->
            when {
                match.value.startsWith("</") -> append('\n')
                match.value.endsWith("/>") -> append(' ')
                else -> append(unescape(match.groupValues[1]))
            }
        }
    }

    private fun unescape(value: String) = value.replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    private fun InputStream.readLimited(): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (out.size() < MAX_BYTES) {
            val count = read(buffer)
            if (count < 0) break
            out.write(buffer, 0, count)
        }
        return out.toByteArray()
    }
}
