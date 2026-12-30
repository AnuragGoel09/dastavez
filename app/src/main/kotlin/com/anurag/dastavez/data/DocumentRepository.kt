package com.anurag.dastavez.data

import android.net.Uri
import com.anurag.dastavez.core.classify.Classification
import com.anurag.dastavez.core.classify.ClassificationInput
import com.anurag.dastavez.core.classify.ClassifierChain
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/** A copied file waiting for the user to confirm its details. */
data class DocumentDraft(
    val file: StoredFile,
    val text: String,
    val suggestion: Classification?,
    val warning: String?,
)

/** REPOSITORY: the only class that combines files, the database and classification. */
class DocumentRepository(
    private val dao: DocumentDao,
    private val files: FileStore,
    private val pages: PageReader,
    private val classifier: ClassifierChain,
) {
    val documents: Flow<List<DocumentEntity>> = dao.observeAll()

    suspend fun prepare(uri: Uri): DocumentDraft = withContext(Dispatchers.IO) {
        val stored = files.import(uri)
        try {
            dao.findByHash(stored.sha256)?.let { throw IOException("Already saved as \"${it.title}\".") }
            val text = pages.readText(files.file(stored.storedName))
            val saved = dao.getAll()
            val result = classifier.classify(
                ClassificationInput(
                    text = text,
                    fileName = stored.originalName,
                    existingCategories = categories(saved),
                    vehicleCategories = saved.mapNotNull { d -> d.vehicleNumber?.let { it to d.category } }.toMap(),
                ),
            )
            DocumentDraft(stored, text, result.classification, result.warning)
        } catch (e: CancellationException) {
            files.delete(stored.storedName)
            throw e
        } catch (e: Exception) {
            files.delete(stored.storedName)
            throw e
        }
    }

    suspend fun save(draft: DocumentDraft, title: String, category: String, expiry: LocalDate?) {
        dao.insert(
            DocumentEntity(
                title = title.trim(),
                category = category.trim(),
                type = draft.suggestion?.type.orEmpty(),
                storedName = draft.file.storedName,
                mimeType = draft.file.mimeType,
                sha256 = draft.file.sha256,
                text = draft.text,
                vehicleNumber = draft.suggestion?.vehicleNumber,
                expiryEpochDay = expiry?.toEpochDay(),
            ),
        )
    }

    suspend fun discard(draft: DocumentDraft) = withContext(Dispatchers.IO) { files.delete(draft.file.storedName) }

    suspend fun toggleFavourite(document: DocumentEntity) = dao.update(document.copy(favourite = !document.favourite))

    suspend fun delete(document: DocumentEntity) = withContext(Dispatchers.IO) {
        dao.delete(document)
        files.delete(document.storedName)
    }

    companion object {
        private val defaults = listOf("Bike", "Education", "House")

        /** A category exists because it is a default or a document uses it. */
        fun categories(documents: List<DocumentEntity>): List<String> =
            (defaults + documents.map { it.category }).distinct()
    }
}
