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
import com.anurag.dastavez.core.meaning.AutoSaveLevel
import com.anurag.dastavez.core.packs.FilledSlot
import com.anurag.dastavez.core.packs.Pack
import com.anurag.dastavez.core.packs.PackDocument
import com.anurag.dastavez.core.packs.Packs
import com.anurag.dastavez.core.packs.Slot
import com.anurag.dastavez.core.search.SearchableDocument
import com.anurag.dastavez.core.stacks.Stack
import com.anurag.dastavez.core.stacks.StackDocument
import com.anurag.dastavez.core.stacks.Stacks
import com.anurag.dastavez.data.AiSettings
import com.anurag.dastavez.data.DocumentDraft
import com.anurag.dastavez.data.DocumentEntity
import com.anurag.dastavez.data.DocumentRepository
import com.anurag.dastavez.data.FileTypes
import com.anurag.dastavez.data.FoundFileEntity
import com.anurag.dastavez.data.ThemeChoice
import com.anurag.dastavez.data.name
import com.anurag.dastavez.scan.Notifications
import com.anurag.dastavez.scan.ScanProgress
import com.anurag.dastavez.scan.ScanScheduler
import com.anurag.dastavez.scan.StorageAccess
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Anything that can be shown page by page: a saved document, a found file or one being added. */
data class PageSource(val key: String, val file: File, val title: String, val text: String, val mimeType: String)

sealed interface Screen {
    data object Home : Screen
    data object Found : Screen
    data object Settings : Screen
    data class Category(val name: String) : Screen
    data class VehicleCheck(val number: String) : Screen
    data class PackDetails(val id: String) : Screen
    data object AutoSaved : Screen
    data class Preview(val path: String) : Screen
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
    var notificationsOn by mutableStateOf(Notifications.allowed(app.context)); private set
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
    var theme by mutableStateOf(app.settings.theme); private set
    var autoSaveLevel by mutableStateOf(app.settings.autoSaveLevel); private set
    var modelState by mutableStateOf(app.modelStore.state.value); private set
    var modelOn by mutableStateOf(app.meaningModel.on.value); private set
    val modelHadProblem: Boolean get() = app.meaningModel.hadProblem
    val phoneHasEnoughMemory: Boolean get() = app.modelStore.phoneHasEnoughMemory
    private var stacks by mutableStateOf(emptyMap<Long, Stack>())

    /** One entry per paper. Copies and older versions sit under it. */
    val papers: List<DocumentEntity> get() = documents.filter { document -> stacks[document.id]?.let { it.main == document.id } ?: true }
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
            return ids.mapNotNull { byId[stacks[it]?.main ?: it] }.distinctBy { it.id }
        }

    init {
        viewModelScope.launch {
            app.repository.documents.collect {
                documents = it
                autoSavedIds = app.settings.autoSaved
                stacks = try {
                    withContext(Dispatchers.Default) { stack(it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyMap() // Papers are then listed one by one, which is better than not at all.
                }
            }
        }
        viewModelScope.launch {
            app.repository.waiting.conflate().collect { items ->
                answerQuestions(items)
                waiting = items
                waitingLoaded = true
                val paths = items.map { it.path }.toSet()
                selected = selected.filter { it in paths }.toSet()
            }
        }
        if (app.guard.crashed) message = "Dastavez closed unexpectedly last time. See Settings, Problem report."
        viewModelScope.launch { app.scanner.progress.collect { scanProgress = it } }
        viewModelScope.launch { app.modelStore.state.collect { modelState = it } }
        viewModelScope.launch {
            app.meaningModel.on.collect {
                val changed = modelOn != it
                modelOn = it
                if (changed && storageGranted && lastScan > 0) ScanScheduler.scanNow(app.context) // Sorts the waiting files again.
            }
        }
    }

    // Problems

    val scansPaused: Boolean get() = app.guard.scansPaused
    suspend fun problemReport(): String = withContext(Dispatchers.IO) { app.guard.report() }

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
        work("Reading document…") {
            draft = app.repository.prepare(uri)
            releaseModel()
        }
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
        notificationsOn = Notifications.allowed(app.context)
        if (storageGranted && watching) ScanScheduler.scanNow(app.context)
    }

    fun startScan() {
        if (app.settings.lastScan == 0L) changeWatching(true)
        if (scanProgress == null) ScanScheduler.scanNow(app.context, byUser = true)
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
            answerQuestions(waiting)
            app.repository.linkVehicles()
            val saved = app.repository.autoSave()
            autoSavedIds = app.settings.autoSaved
            releaseModel()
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

    private suspend fun releaseModel() {
        if (scanProgress == null) app.meaningModel.release()
    }

    fun changeAutoSaveLevel(level: AutoSaveLevel) {
        autoSaveLevel = level
        app.settings.autoSaveLevel = level
        if (autoSave && profile.isSet) matchPapers("Nothing more to save right now.")
    }

    fun changeTheme(choice: ThemeChoice) {
        theme = choice
        app.settings.theme = choice
    }

    // The on-phone model

    fun downloadModel() = app.modelStore.startDownload()

    fun useModel(on: Boolean) {
        viewModelScope.launch { if (on) app.meaningModel.turnOn() else app.meaningModel.turnOff() }
    }

    fun deleteModel() {
        viewModelScope.launch {
            app.meaningModel.turnOff()
            app.modelStore.delete()
        }
    }

    /** Tells the user why papers are still waiting. */
    fun autoSaveStatus(): String = when {
        !autoSave -> "Automatic saving is off."
        !profile.isSet -> "Nothing is saved for you yet. Add your name and vehicle number in Settings first."
        else -> {
            val unclear = recognized.count { it.alternative.isNotBlank() }
            val reasons = recognized.filter { it.alternative.isBlank() }.groupingBy { question(it) }.eachCount()
            val notes = listOfNotNull(
                if (OwnerMatcher.needsFullName(profile.name)) "Add your first and last name in Settings. One name is not enough." else null,
                if (profile.vehicles.isEmpty()) "Add your bike or car number in Settings to save vehicle papers." else null,
                if (unclear > 0) "$unclear could be one of two things." else null,
                reasons[Ownership.MINE]?.let { "$it are yours, but the match is not certain enough." },
                reasons[Ownership.NAME_NOT_FOUND]?.let { "Your name was not found on $it." },
                reasons[Ownership.OTHER_VEHICLE]?.let { "$it have a different vehicle number." },
                reasons[Ownership.NO_VEHICLE_NUMBER]?.let { "No vehicle number was readable on $it." },
            )
            if (notes.isEmpty()) "Automatic saving is working." else notes.joinToString(" ")
        }
    }

    /** Why the app did not save this by itself. */
    fun question(file: FoundFileEntity): Ownership? = questions[file.path]?.second

    /** Worked out in the background once per file, because it reads the whole text. */
    private var questions by mutableStateOf(emptyMap<String, Pair<String, Ownership?>>())

    private suspend fun answerQuestions(items: List<FoundFileEntity>) {
        val before = questions
        questions = withContext(Dispatchers.Default) {
            items.associate { item ->
                val state = "${item.sha256}|${item.type}|${item.vehicleNumber}|${profile.hashCode()}"
                item.path to (before[item.path]?.takeIf { it.first == state } ?: (state to app.repository.ownership(item)))
            }
        }
    }

    /** False until the list was read once, so an opened notification does not look like a missing file. */
    var waitingLoaded by mutableStateOf(false); private set

    fun openFound(path: String) { screen = Screen.Preview(path) }

    fun foundFile(path: String): FoundFileEntity? = waiting.firstOrNull { it.path == path }

    /** The user settled what a file is. The app may still ask whose it is. */
    fun settle(file: FoundFileEntity, type: String) = work("Saving…") {
        val saved = app.repository.settle(file, type)
        autoSavedIds = app.settings.autoSaved
        if (saved != null) message = "Saved as ${saved.title}."
    }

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
        papers.map { PackDocument(it.id, kindOf(it), it.category, it.vehicleNumber, it.expiryEpochDay, it.addedAt) },
        LocalDate.now().toEpochDay(),
    )

    // Copies and older versions

    private fun stack(all: List<DocumentEntity>): Map<Long, Stack> = Stacks.build(
        all.map {
            StackDocument(
                it.id, kindOf(it), it.category, it.text, it.vehicleNumber, it.expiryEpochDay, it.mimeType == "application/pdf",
                it.addedAt, it.chosenAsMain, it.standsAlone,
            )
        },
    ).flatMap { stack -> stack.all.map { it to stack } }.toMap()

    fun stackOf(document: DocumentEntity): Stack? = stacks[document.id]?.takeIf { it.all.size > 1 }

    fun makeMain(document: DocumentEntity) {
        val stack = stackOf(document) ?: return
        viewModelScope.launch {
            (stack.copies + stack.main).mapNotNull(::document).forEach {
                app.repository.update(it.copy(chosenAsMain = it.id == document.id))
            }
            message = "This is now the main copy."
        }
    }

    fun separate(document: DocumentEntity) {
        viewModelScope.launch {
            app.repository.update(document.copy(standsAlone = true, chosenAsMain = false))
            message = "It is now listed on its own."
        }
    }

    fun sizeOf(document: DocumentEntity): Long = app.files.file(document.storedName).length()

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

    fun source(document: DocumentEntity) = PageSource(
        "document-${document.id}", app.files.file(document.storedName), document.title, document.text, document.mimeType,
    )
    fun source(file: FoundFileEntity) = PageSource(
        file.path, File(file.path), file.name.substringBeforeLast('.'), file.text,
        FileTypes.mimeOf(file.path.substringAfterLast('.')) ?: "application/octet-stream",
    )
    suspend fun complete(file: FoundFileEntity): FoundFileEntity = app.repository.complete(file)
    fun source(draft: DocumentDraft) = PageSource(
        draft.file.storedName, app.files.file(draft.file.storedName), draft.file.originalName.substringBeforeLast('.'), draft.text, draft.file.mimeType,
    )

    suspend fun pageCount(source: PageSource): Int = app.pages.pageCount(source.file)
    suspend fun page(source: PageSource, index: Int, width: Int = 1600): Bitmap = app.pages.page(source.file, index, width)
    suspend fun openUri(source: PageSource): Uri = withContext(Dispatchers.IO) { app.files.share(listOf(source.file to source.title)).first() }

    private val thumbnails = LruCache<String, Bitmap>(120)

    /** A small picture of the first page, or null when the file has none. */
    suspend fun thumbnail(document: DocumentEntity): Bitmap? = thumbnail(document.storedName, app.files.file(document.storedName))
    suspend fun thumbnail(draft: DocumentDraft): Bitmap? = thumbnail(draft.file.storedName, app.files.file(draft.file.storedName))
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
