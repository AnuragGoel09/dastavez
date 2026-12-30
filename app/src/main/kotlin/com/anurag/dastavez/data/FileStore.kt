package com.anurag.dastavez.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.UUID

data class StoredFile(
    val storedName: String,
    val originalName: String,
    val mimeType: String,
    val sha256: String,
)

/** The file types the app accepts. */
object FileTypes {
    private val mimeByExtension = linkedMapOf(
        "pdf" to "application/pdf",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "png" to "image/png",
        "webp" to "image/webp",
        "heic" to "image/heic",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "doc" to "application/msword",
        "txt" to "text/plain",
    )
    private val images = setOf("jpg", "jpeg", "png", "webp", "heic")

    val pickerTypes: Array<String> =
        (mimeByExtension.values.filterNot { it.startsWith("image/") } + "image/*").distinct().toTypedArray()

    fun mimeOf(extension: String): String? = mimeByExtension[extension.lowercase()]
    fun extensionOf(mimeType: String): String? =
        mimeByExtension.entries.firstOrNull { it.value == mimeType }?.key ?: if (mimeType.startsWith("image/")) "jpg" else null
    fun isImage(extension: String) = extension.lowercase() in images
    fun hasPages(extension: String) = extension.equals("pdf", ignoreCase = true) || isImage(extension)
}

/** Keeps document copies in the app's private storage, which other apps cannot read. */
class FileStore(private val context: Context) {
    private val directory = File(context.filesDir, "documents").apply { mkdirs() }
    private val sharedDirectory = File(context.cacheDir, "shared")

    fun file(storedName: String) = File(directory, storedName)

    fun newName(extension: String) = "${UUID.randomUUID()}.$extension"

    /** Copies the file in. The original is left untouched. */
    fun import(uri: Uri): StoredFile {
        val name = displayName(uri)
        val extension = context.contentResolver.getType(uri)?.let(FileTypes::extensionOf)
            ?: name.substringAfterLast('.', "").lowercase().takeIf { FileTypes.mimeOf(it) != null }
            ?: throw IOException("This file type is not supported.")
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Could not open the file.")
        return store(input, name, extension)
    }

    fun import(source: File): StoredFile = store(source.inputStream(), source.name, source.extension.lowercase())

    private fun store(input: InputStream, name: String, extension: String): StoredFile {
        val target = file(newName(extension))
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            DigestInputStream(input, digest).use { source -> target.outputStream().use { source.copyTo(it) } }
        } catch (e: Exception) {
            target.delete()
            throw e
        }
        return StoredFile(target.name, name, FileTypes.mimeOf(extension) ?: "application/octet-stream", hex(digest))
    }

    fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return hex(digest)
    }

    private fun hex(digest: MessageDigest) = digest.digest().joinToString("") { "%02x".format(it) }

    fun delete(storedName: String) {
        file(storedName).delete()
    }

    /** Shares temporary copies with readable names, never the private files themselves. */
    fun shareUris(documents: List<DocumentEntity>): List<Uri> = share(documents.map { file(it.storedName) to it.title })

    fun share(items: List<Pair<File, String>>): List<Uri> {
        sharedDirectory.deleteRecursively()
        sharedDirectory.mkdirs()
        val used = mutableSetOf<String>()
        return items.map { (source, title) ->
            val base = title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "Document" }
            val name = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base $it" }.first { used.add(it) }
            val copy = source.copyTo(File(sharedDirectory, "$name.${source.extension}"), overwrite = true)
            FileProvider.getUriForFile(context, "${context.packageName}.files", copy)
        }
    }

    private fun displayName(uri: Uri): String =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "Document"
}
