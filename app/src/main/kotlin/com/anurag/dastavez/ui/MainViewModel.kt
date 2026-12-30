package com.anurag.dastavez.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.anurag.dastavez.AppContainer
import com.anurag.dastavez.DastavezApp
import com.anurag.dastavez.core.ai.AiConfig
import com.anurag.dastavez.core.ai.AiException
import com.anurag.dastavez.core.ai.AiProviderFactory
import com.anurag.dastavez.core.ai.AiRequest
import com.anurag.dastavez.core.search.SearchableDocument
import com.anurag.dastavez.data.AiSettings
import com.anurag.dastavez.data.DocumentDraft
import com.anurag.dastavez.data.DocumentEntity
import com.anurag.dastavez.data.DocumentRepository
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object Home : Screen
    data object Settings : Screen
    data class Viewer(val id: Long) : Screen
}

class MainViewModel(private val app: AppContainer) : ViewModel() {
    var screen by mutableStateOf<Screen>(Screen.Home)
    var documents by mutableStateOf(emptyList<DocumentEntity>()); private set
    var query by mutableStateOf(""); private set
    var selectedCategory by mutableStateOf<String?>(null)
    var draft by mutableStateOf<DocumentDraft?>(null); private set
    var busy by mutableStateOf<String?>(null); private set
    var message by mutableStateOf<String?>(null); private set
    private var aiMatches by mutableStateOf<List<Long>?>(null)

    private val pending = ArrayDeque<Uri>()

    val categories: List<String> get() = DocumentRepository.categories(documents)

    val visibleDocuments: List<DocumentEntity>
        get() {
            if (query.isBlank()) return documents.filter { selectedCategory == null || it.category == selectedCategory }
            val ids = aiMatches ?: app.localSearch.rank(query, searchable())
            val byId = documents.associateBy { it.id }
            return ids.mapNotNull { byId[it] }
        }

    init {
        viewModelScope.launch { app.repository.documents.collect { documents = it } }
    }

    fun showMessage(text: String) { message = text }
    fun messageShown() { message = null }

    fun search(text: String) {
        query = text
        aiMatches = null
    }

    fun askAi() = work("Asking AI…") {
        if (app.aiSettings.activeProvider() == null) {
            message = "Set up an AI provider in Settings first."
        } else {
            val asked = query
            val found = app.aiSearch.search(asked, searchable())
            if (asked == query) {
                aiMatches = found
                if (found.isEmpty()) message = "AI found no matching document."
            }
        }
    }

    private fun searchable() = documents.map { SearchableDocument(it.id, it.title, it.category, it.type, it.text) }

    // Files are reviewed one at a time.
    fun import(uris: List<Uri>) {
        pending.addAll(uris)
        next()
    }

    private fun next() {
        if (draft != null || busy != null) return
        val uri = pending.removeFirstOrNull() ?: return
        work("Reading document…") { draft = app.repository.prepare(uri) }
    }

    fun saveDraft(title: String, category: String, expiry: LocalDate?) {
        val current = draft ?: return
        work("Saving…") {
            app.repository.save(current, title, category, expiry)
            draft = null
        }
    }

    fun discardDraft() {
        val current = draft ?: return
        draft = null
        work("Discarding…") { app.repository.discard(current) }
    }

    fun toggleFavourite(document: DocumentEntity) {
        viewModelScope.launch { app.repository.toggleFavourite(document) }
    }

    fun delete(document: DocumentEntity) {
        screen = Screen.Home
        viewModelScope.launch { app.repository.delete(document) }
    }

    suspend fun pageCount(document: DocumentEntity): Int = app.pages.pageCount(app.files.file(document.storedName))
    suspend fun page(document: DocumentEntity, index: Int): Bitmap = app.pages.page(app.files.file(document.storedName), index)
    suspend fun shareUri(document: DocumentEntity): Uri = withContext(Dispatchers.IO) { app.files.shareUri(document) }

    val providers: List<AiProviderFactory> get() = app.providers.factories
    val activeProviderId: String get() = app.aiSettings.providerId
    fun config(id: String): AiConfig = app.aiSettings.config(id)

    fun saveAi(id: String, config: AiConfig) {
        app.aiSettings.providerId = id
        if (id != AiSettings.OFF) app.aiSettings.save(id, config)
        message = "Settings saved."
    }

    fun testAi(id: String, config: AiConfig) = work("Testing…") {
        val provider = app.providers.create(id, config)
            ?: throw AiException("Enter a key, a model and an https address.")
        provider.generate(AiRequest("Reply with OK.", "Connection test"))
        message = "Connection works."
    }

    private fun work(label: String, block: suspend () -> Unit) {
        if (busy != null) return
        busy = label
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message ?: "Something went wrong."
            } finally {
                busy = null
            }
            next() // Continue with files that arrived in the meantime.
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { MainViewModel((this[APPLICATION_KEY] as DastavezApp).container) }
        }
    }
}
