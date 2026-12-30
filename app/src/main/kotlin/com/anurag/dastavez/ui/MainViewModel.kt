package com.anurag.dastavez.ui

import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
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
import com.anurag.dastavez.core.ai.PrivacyPolicy
import com.anurag.dastavez.core.classify.DocumentKinds
import com.anurag.dastavez.core.classify.OwnerMatcher
import com.anurag.dastavez.core.classify.OwnerProfile
import com.anurag.dastavez.core.classify.Ownership
import com.anurag.dastavez.core.classify.Vehicle
import com.anurag.dastavez.core.packs.FilledSlot
import com.anurag.dastavez.core.packs.Pack
import com.anurag.dastavez.core.packs.PackDocument
import com.anurag.dastavez.core.packs.Packs
import com.anurag.dastavez.core.packs.Slot
import com.anurag.dastavez.core.search.SearchableDocument
import com.anurag.dastavez.data.AiSettings
import com.anurag.dastavez.data.DocumentDraft
import com.anurag.dastavez.data.DocumentEntity
import com.anurag.dastavez.data.DocumentRepository
import com.anurag.dastavez.data.FileTypes
import com.anurag.dastavez.data.FoundFileEntity
import com.anurag.dastavez.data.suggestion
import com.anurag.dastavez.scan.ScanProgress
import com.anurag.dastavez.scan.ScanScheduler
import com.anurag.dastavez.scan.StorageAccess
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object Home : Screen
    data object Found : Screen
    data object Settings : Screen
    data class Category(val name: String) : Screen
    data class VehicleCheck(val number: String) : Screen
    data class PackDetails(val id: String) : Screen
    data object AutoSaved : Screen
    data class Viewer(val id: Long, val from: Screen) : Screen
    data class Edit(val id: Long, val from: Screen) : Screen
}

class MainViewModel(private val app: AppContainer) : ViewModel() {
    var screen by mutableStateOf<Screen>(Screen.Home)
    var documents by mutableStateOf(emptyList<DocumentEntity>()); private set
    var waiting by mutableStateOf(emptyList<FoundFileEntity>()); private set
    var scanProgress by mutableStateOf<ScanProgress?>(null); private set
    var selected by mutableStateOf(emptySet<String>()); private set
    var query by mutableStateOf(""); private set
    var draft by mutableStateOf<DocumentDraft?>(null); private set
    var busy by mutableStateOf<String?>(null); private set
    var message by mutableStateOf<String?>(null); private set
    var storageGranted by mutableStateOf(StorageAccess.granted(app.context)); private set
    var watching by mutableStateOf(app.settings.watchFiles); private set
    var includePhotos by mutableStateOf(app.settings.includePhotos); private set
    var lastBackup by mutableStateOf(app.settings.lastBackup); private set
    var aiReady by mutableStateOf(app.aiSettings.activeProvider() != null); private set
    private var aiMatches by mutableStateOf<List<Long>?>(null)

    private val pending = ArrayDeque<Uri>()

    val categories: List<String> get() = DocumentRepository.categories(documents)
    val recognized: List<FoundFileEntity> get() = waiting.filter { it.status == FoundFileEntity.SUGGESTED }
    val unsure: List<FoundFileEntity> get() = waiting.filter { it.status == FoundFileEntity.UNSURE }
    val lastScan: Long get() = app.settings.lastScan
    var profile by mutableStateOf(app.settings.profile); private set
    var autoSave by mutableStateOf(app.settings.autoSave); private set
    private var autoSavedIds by mutableStateOf(app.settings.autoSaved)
    val autoSaved: List<DocumentEntity> get() = documents.filter { it.id in autoSavedIds }

    /** Set when the user adds a document for an empty place in a pack. */
    private var wanted: Slot? = null
    val wantedType: String? get() = wanted?.types?.first()
    val wantedCategory: String? get() = wanted?.category

    val searchResults: List<DocumentEntity>
        get() {
            val ids = aiMatches ?: app.localSearch.rank(query, searchable())
            val byId = documents.associateBy { it.id }
            return ids.mapNotNull { byId[it] }
        }

    init {
        viewModelScope.launch {
            app.repository.documents.collect {
                documents = it
                autoSavedIds = app.settings.autoSaved
            }
        }
        viewModelScope.launch {
            app.repository.waiting.collect { items ->
                waiting = items
                val paths = items.map { it.path }.toSet()
                selected = selected.filter { it in paths }.toSet()
            }
        }
        viewModelScope.launch { app.scanner.progress.collect { scanProgress = it } }
    }

    fun showMessage(text: String) { message = text }
    fun messageShown() { message = null }

    // Search

    fun search(text: String) {
        query = text
        aiMatches = null
    }

    fun askAi() = work("Asking AI…") {
        val asked = query
        val found = app.aiSearch.search(asked, searchable())
        if (asked == query) {
            aiMatches = found
            if (found.isEmpty()) message = "AI found no matching document."
        }
    }

    private fun searchable() = documents.map { SearchableDocument(it.id, it.title, it.category, kindOf(it), it.text) }

    // Adding documents, reviewed one at a time

    fun wantFor(slot: Slot?) { wanted = slot }

    fun import(uris: List<Uri>) {
        if (uris.isEmpty()) wanted = null
        pending.addAll(uris)
        next()
    }

    private fun next() {
        if (draft != null || busy != null) return
        val uri = pending.removeFirstOrNull() ?: return
        work("Reading document…") { draft = app.repository.prepare(uri) }
    }

    fun review(file: FoundFileEntity) = work("Opening…") { draft = app.repository.prepare(file) }

    fun canAskAi(draft: DocumentDraft) = aiReady && draft.suggestion == null && PrivacyPolicy.mayLeavePhone(draft.text)

    fun suggestWithAi() {
        val current = draft ?: return
        work("Asking AI…") {
            val better = app.repository.suggestWithAi(current)
            if (better == null) message = "AI could not tell what this is." else if (draft == current) draft = better
        }
    }

    fun saveDraft(title: String, category: String, type: String, expiry: LocalDate?, vehicleNumber: String?) {
        val current = draft ?: return
        work("Saving…") {
            app.repository.save(current, title, category, type, expiry, vehicleNumber)
            draft = null
            wanted = null
            message = "Saved to $category."
        }
    }

    fun discardDraft() {
        val current = draft ?: return
        if (busy != null) return
        draft = null
        wanted = null
        work("Closing…") { app.repository.discard(current) }
    }

    // Phone scan

    /** Called whenever the app comes to the front, for example after the permission screen. */
    fun refreshAccess() {
        storageGranted = StorageAccess.granted(app.context)
        if (storageGranted && watching) ScanScheduler.scanNow(app.context)
    }

    fun startScan() {
        if (app.settings.lastScan == 0L) changeWatching(true)
        ScanScheduler.scanNow(app.context)
    }

    fun changeWatching(on: Boolean) {
        watching = on
        app.settings.watchFiles = on
        if (on) ScanScheduler.watch(app.context) else ScanScheduler.stopWatching(app.context)
    }

    fun changePhotos(on: Boolean) {
        includePhotos = on
        app.settings.includePhotos = on
        if (on && storageGranted) ScanScheduler.scanNow(app.context)
    }

    fun toggle(paths: List<String>) {
        selected = if (selected.containsAll(paths)) selected - paths.toSet() else selected + paths
    }

    fun saveSelected() {
        val items = recognized.filter { it.path in selected }
        work("Saving ${items.size} documents…") {
            val failed = app.repository.saveFound(items) { busy = "Saving $it of ${items.size}…" }
            selected = emptySet()
            message = if (failed == 0) "Saved ${items.size} documents." else "Saved ${items.size - failed}. $failed could not be saved."
        }
    }

    fun ignore(paths: List<String>) {
        viewModelScope.launch { app.repository.ignore(paths) }
    }

    fun showIgnoredAgain() {
        viewModelScope.launch {
            app.repository.forgetIgnored()
            if (storageGranted) ScanScheduler.scanNow(app.context)
            message = "Ignored files will be checked again."
        }
    }

    // The user, and saving without asking

    fun saveProfile(changed: OwnerProfile) {
        profile = changed
        app.settings.profile = changed
        matchPapers("Details saved.")
    }

    private fun matchPapers(nothingFound: String) {
        work("Matching your papers…") {
            app.repository.linkVehicles()
            val saved = app.repository.autoSave()
            autoSavedIds = app.settings.autoSaved
            message = if (saved.isEmpty()) nothingFound else "Saved ${saved.size} papers that are clearly yours."
        }
    }

    fun changeAutoSave(on: Boolean) {
        autoSave = on
        app.settings.autoSave = on
        if (on && profile.isSet) matchPapers("Nothing more to save right now.")
    }

    fun undoAutoSave() = work("Undoing…") {
        app.repository.undoAutoSave()
        // Otherwise the next scan would save the same papers again.
        changeAutoSave(false)
        autoSavedIds = emptySet()
        message = "Undone. Automatic saving is now off. You can turn it on again below."
    }

    fun dismissAutoSaved() {
        app.settings.autoSaved = emptySet()
        autoSavedIds = emptySet()
    }

    /** Tells the user why papers are still waiting. */
    fun autoSaveStatus(): String = when {
        !autoSave -> "Automatic saving is off."
        !profile.isSet -> "Nothing is saved for you yet. Add your name and vehicle number in Settings first."
        else -> {
            val reasons = recognized.groupingBy { question(it) }.eachCount()
            val notes = listOfNotNull(
                if (OwnerMatcher.needsFullName(profile.name)) "Add your first and last name in Settings. One name is not enough." else null,
                if (profile.vehicles.isEmpty()) "Add your bike or car number in Settings to save vehicle papers." else null,
                reasons[Ownership.NAME_NOT_FOUND]?.let { "Your name was not found on $it." },
                reasons[Ownership.OTHER_VEHICLE]?.let { "$it have a different vehicle number." },
                reasons[Ownership.NO_VEHICLE_NUMBER]?.let { "No vehicle number was readable on $it." },
            )
            if (notes.isEmpty()) "Automatic saving is working." else notes.joinToString(" ")
        }
    }

    /** Why the app did not save this by itself. */
    fun question(file: FoundFileEntity): Ownership? = file.suggestion()?.let { OwnerMatcher.check(it, file.text, profile) }

    /** The user's answer for a vehicle paper. Choosing a vehicle links the paper to its number. */
    fun saveFor(file: FoundFileEntity, vehicle: Vehicle?) = work("Saving…") {
        val current = app.repository.prepare(file)
        val title = if (vehicle == null) file.title else "${vehicle.kind} ${file.type}"
        app.repository.save(
            current, title, vehicle?.kind ?: file.category, file.type,
            file.expiryEpochDay?.let(LocalDate::ofEpochDay), vehicle?.number ?: file.vehicleNumber,
        )
        message = "Saved as $title."
    }

    // Packs

    fun kindOf(document: DocumentEntity) = DocumentKinds.refine(document.type, document.text)
    fun factsOf(document: DocumentEntity) = DocumentKinds.facts(kindOf(document), document.text)

    fun fill(pack: Pack): List<FilledSlot> = Packs.fill(
        pack,
        documents.map { PackDocument(it.id, kindOf(it), it.category, it.vehicleNumber, it.expiryEpochDay, it.addedAt) },
        LocalDate.now().toEpochDay(),
    )

    fun document(id: Long?): DocumentEntity? = documents.firstOrNull { it.id == id }

    // Saved documents

    fun update(document: DocumentEntity, done: () -> Unit) = work("Saving…") {
        app.repository.update(document)
        done()
    }

    fun toggleFavourite(document: DocumentEntity) {
        viewModelScope.launch { app.repository.update(document.copy(favourite = !document.favourite)) }
    }

    fun delete(document: DocumentEntity, returnTo: Screen) {
        screen = returnTo
        viewModelScope.launch { app.repository.delete(document) }
    }

    suspend fun pageCount(document: DocumentEntity): Int = app.pages.pageCount(app.files.file(document.storedName))
    suspend fun page(document: DocumentEntity, index: Int, width: Int = 1600): Bitmap =
        app.pages.page(app.files.file(document.storedName), index, width)
    private val thumbnails = LruCache<String, Bitmap>(120)

    /** A small picture of the first page, or null when the file has none. */
    suspend fun thumbnail(document: DocumentEntity): Bitmap? = thumbnail(document.storedName, app.files.file(document.storedName))
    suspend fun thumbnail(file: FoundFileEntity): Bitmap? = thumbnail(file.path, File(file.path))

    private suspend fun thumbnail(key: String, file: File): Bitmap? {
        thumbnails.get(key)?.let { return it }
        if (!FileTypes.hasPages(file.extension)) return null
        return try {
            app.pages.page(file, 0, width = 200).also { thumbnails.put(key, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null // Password protected, damaged or removed.
        }
    }

    suspend fun shareUris(documents: List<DocumentEntity>): List<Uri> = withContext(Dispatchers.IO) { app.files.shareUris(documents) }

    // Backup

    fun backup(target: Uri, password: String) = work("Making backup…") {
        val count = app.repository.backup(target, password.toCharArray())
        app.settings.lastBackup = System.currentTimeMillis()
        lastBackup = app.settings.lastBackup
        message = "Backed up $count documents."
    }

    fun restore(source: Uri, password: String) = work("Restoring…") {
        val result = app.repository.restore(source, password.toCharArray())
        message = "Restored ${result.added} documents. ${result.skipped} were skipped, usually because they are already here."
    }

    // AI settings

    val providers: List<AiProviderFactory> get() = app.providers.factories
    val activeProviderId: String get() = app.aiSettings.providerId
    fun config(id: String): AiConfig = app.aiSettings.config(id)

    fun saveAi(id: String, config: AiConfig) {
        app.aiSettings.providerId = id
        if (id != AiSettings.OFF) app.aiSettings.save(id, config)
        aiReady = app.aiSettings.activeProvider() != null
        message = if (id == AiSettings.OFF || aiReady) "AI settings saved." else "Saved, but AI needs a key, a model and an https address."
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
