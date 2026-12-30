package com.anurag.dastavez.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.UUID

data class StoredFile(
    val storedName: String,
    val originalName: String,
    val mimeType: String,
    val sha256: String,
)

/** Keeps document copies in the app's private storage, which other apps cannot read. */
class FileStore(private val context: Context) {
    private val directory = File(context.filesDir, "documents").apply { mkdirs() }
    private val sharedDirectory = File(context.cacheDir, "shared")

    fun file(storedName: String) = File(directory, storedName)

    /** Copies the file in. The original is left untouched. */
    fun import(uri: Uri): StoredFile {
        val mimeType = context.contentResolver.getType(uri).orEmpty()
        val extension = when {
            mimeType == "application/pdf" -> "pdf"
            mimeType == "image/png" -> "png"
            mimeType.startsWith("image/") -> "jpg"
            else -> throw IOException("Only PDFs and images are supported.")
        }
        val target = file("${UUID.randomUUID()}.$extension")
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Could not open the file.")
            input.use { source ->
                DigestOutputStream(target.outputStream(), digest).use { source.copyTo(it) }
            }
        } catch (e: Exception) {
            target.delete()
            throw e
        }
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        return StoredFile(target.name, displayName(uri), mimeType, hash)
    }

    fun delete(storedName: String) {
        file(storedName).delete()
    }

    /** Shares a temporary copy with a readable name, never the private file itself. */
    fun shareUri(document: DocumentEntity): Uri {
        sharedDirectory.deleteRecursively()
        sharedDirectory.mkdirs()
        val source = file(document.storedName)
        val name = document.title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "Document" }
        val copy = source.copyTo(File(sharedDirectory, "$name.${source.extension}"), overwrite = true)
        return FileProvider.getUriForFile(context, "${context.packageName}.files", copy)
    }

    private fun displayName(uri: Uri): String =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "Document"
}
