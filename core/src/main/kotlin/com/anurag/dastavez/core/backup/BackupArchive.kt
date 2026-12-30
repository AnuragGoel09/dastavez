package com.anurag.dastavez.core.backup

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

data class BackupDocument(
    val fileName: String,
    val title: String,
    val category: String,
    val type: String,
    val mimeType: String,
    val sha256: String,
    val text: String,
    val vehicleNumber: String?,
    val expiryEpochDay: Long?,
    val favourite: Boolean,
    val addedAt: Long,
    val chosenAsMain: Boolean = false,
    val standsAlone: Boolean = false,
)

/** One password-protected file holding every document and its details. */
object BackupArchive {
    private const val MANIFEST = "manifest.json"

    fun write(out: OutputStream, password: CharArray, documents: List<BackupDocument>, open: (BackupDocument) -> InputStream) {
        ZipOutputStream(ChunkedCrypto.encrypt(out, password)).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST))
            zip.write(JsonArray(documents.map(::toJson)).toString().toByteArray())
            zip.closeEntry()
            documents.forEach { document ->
                zip.putNextEntry(ZipEntry(document.fileName))
                open(document).use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /**
     * [create] returns where to store a document's file, or null to skip it.
     * The caller should only trust the files once this returns, because damage may be found at the end.
     */
    fun read(input: InputStream, password: CharArray, create: (BackupDocument) -> OutputStream?) {
        ChunkedCrypto.decrypt(input, password).use { plain ->
            val zip = ZipInputStream(plain)
            if (zip.nextEntry?.name != MANIFEST) throw IOException("The backup is damaged.")
            val waiting = try {
                Json.parseToJsonElement(zip.readBytes().toString(Charsets.UTF_8)).jsonArray
                    .map { fromJson(it.jsonObject) }.associateBy { it.fileName }.toMutableMap()
            } catch (e: RuntimeException) {
                throw IOException("The backup is damaged.", e)
            }
            while (true) {
                val entry = zip.nextEntry ?: break
                // Only names listed in the manifest are used, and never as a path.
                val document = waiting.remove(entry.name) ?: throw IOException("The backup is damaged.")
                create(document)?.use { zip.copyTo(it) }
            }
            if (waiting.isNotEmpty()) throw IOException("The backup is incomplete.")
            val rest = ByteArray(8192)
            while (plain.read(rest) >= 0) Unit // Reading to the end checks the final chunk.
        }
    }

    private fun toJson(d: BackupDocument) = buildJsonObject {
        put("fileName", d.fileName); put("title", d.title); put("category", d.category); put("type", d.type)
        put("mimeType", d.mimeType); put("sha256", d.sha256); put("text", d.text)
        put("vehicleNumber", d.vehicleNumber); put("expiryEpochDay", d.expiryEpochDay)
        put("favourite", d.favourite); put("addedAt", d.addedAt)
        put("chosenAsMain", d.chosenAsMain); put("standsAlone", d.standsAlone)
    }

    private fun fromJson(o: JsonObject): BackupDocument {
        fun text(name: String) = o.getValue(name).jsonPrimitive.content
        return BackupDocument(
            fileName = text("fileName"), title = text("title"), category = text("category"), type = text("type"),
            mimeType = text("mimeType"), sha256 = text("sha256"), text = text("text"),
            vehicleNumber = o["vehicleNumber"]?.jsonPrimitive?.contentOrNull,
            expiryEpochDay = o["expiryEpochDay"]?.jsonPrimitive?.longOrNull,
            favourite = o.getValue("favourite").jsonPrimitive.boolean,
            addedAt = o.getValue("addedAt").jsonPrimitive.long,
            chosenAsMain = o["chosenAsMain"]?.jsonPrimitive?.boolean ?: false, // Missing in backups from older versions.
            standsAlone = o["standsAlone"]?.jsonPrimitive?.boolean ?: false,
        )
    }
}
