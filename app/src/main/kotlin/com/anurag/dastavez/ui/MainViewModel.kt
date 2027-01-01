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
import com.anurag.dastavez.core.agent.AgentPaper
import com.anurag.dastavez.core.agent.AgentStep
import com.anurag.dastavez.core.agent.PastQuestion
import com.anurag.dastavez.core.ai.AiConfig
import com.anurag.dastavez.core.ai.AiException
import com.anurag.dastavez.core.ai.AiProviderFactory
import com.anurag.dastavez.core.ai.AiRequest
import com.anurag.dastavez.core.ai.PrivacyPolicy
import com.anurag.dastavez.core.classify.DocumentKinds
import com.anurag.dastavez.core.classify.ExpiryExtractor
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
import com.anurag.dastavez.core.search.FileGroup
import com.anurag.dastavez.core.search.FileKind
import com.anurag.dastavez.core.search.FileSearch
import com.anurag.dastavez.core.search.FoundItem
import com.anurag.dastavez.core.search.Lookalikes
import com.anurag.dastavez.core.search.PaperState
import com.anurag.dastavez.core.search.SearchFilter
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
import com.anurag.dastavez.data.SetupStep
import com.anurag.dastavez.data.ThemeChoice
import com.anurag.dastavez.data.name
import com.anurag.dastavez.model.ModelState
import com.anurag.dastavez.scan.Notifications
import com.anurag.dastavez.scan.ScanProgress
import com.anurag.dastavez.scan.ScanScheduler
import com.anurag.dastavez.scan.StorageAccess
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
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
    data object Vehicles : Screen
    data class VehicleDetails(val number: String) : Screen
    /** Adds a vehicle when [number] is null. */
    data class VehicleEdit(val number: String?, val from: Screen) : Screen
    data class VehicleCheck(val number: String, val from: Screen = Home) : Screen
    data class SettingsPage(val group: SettingsGroup) : Screen
    data class PackDetails(val id: String) : Screen
    data object AutoSaved : Screen
    data object CleanUp : Screen
    data object Ask : Screen
    data class Preview(val path: String) : Screen
    data class Viewer(val id: Long, val from: Screen) : Screen
    data class Edit(val id: Long, val from: Screen) : Screen
}

enum class SettingsGroup { YOU, SECURITY, NOTIFICATIONS, BACKUP, APPEARANCE, ADVANCED, ABOUT }

/** A short message at the bottom of the screen. With [undo] it offers to take the last step back. */
class Notice(val text: String, val undo: (() -> Unit)? = null)

/** One question to Ask Tuck. It is open until there is an [answer] or a [problem]. */
data class AskedQuestion(
    val question: String,
    val steps: List<AgentStep> = emptyList(),
    val answer: String? = null,
    val papers: List<Long> = emptyList(),
    val problem: String? = null,
) {
    val isOpen: Boolean get() = answer == null && problem == null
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
    var notice by mutableStateOf<Notice?>(null); private set
    private var message: String?
        get() = notice?.text
        set(value) = post(value?.let { Notice(it) })
    var setupStep by mutableStateOf(app.settings.setupStep); private set
    var noVehicle by mutableStateOf(app.settings.noVehicle); private set
    var lockAfterSeconds by mutableStateOf(app.settings.lockAfterSeconds); private set
    private var modelOffered by mutableStateOf(app.settings.modelOffered)
    private var notificationsOffered by mutableStateOf(app.settings.notificationsOffered)
    var storageGranted by mutableStateOf(StorageAccess.granted(app.context)); private set
    var notificationsOn by mutableStateOf(Notifications.allowed(app.context)); private set
    var watching by mutableStateOf(app.settings.watchFiles); private set
    var includePhotos by mutableStateOf(app.settings.includePhotos); private set
    var lastBackup by mutableStateOf(app.settings.lastBackup); private set
    var aiReady by mutableStateOf(app.aiSettings.activeProvider() != null); private set
    /** The AI service also sorts scanned papers. */
    var sortsWithAi by mutableStateOf(app.recognition.usesService); private set
    val aiProblem: String? get() = app.recognition.problem

    private val pending = ArrayDeque<Uri>()

    /** Deleted papers leave the screen at once, but their files only go when Undo is no longer offered. */
    private val hidden = MutableStateFlow(emptySet<Long>())
    private var deleting: DocumentEntity? = null

    val categories: List<String> get() = DocumentRepository.categories(documents)
    val recognized: List<FoundFileEntity> get() = waiting.filter { it.status == FoundFileEntity.SUGGESTED }
    /** The category a found paper would add when it is saved. Null when it exists already. */
    fun newCategory(file: FoundFileEntity): String? = file.category.takeIf { it.isNotBlank() && it !in categories && question(file) !in vehicleQuestions }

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
    var wantedVehicle: String? = null; private set
    val wantedType: String? get() = wanted?.types?.first()
    val wantedCategory: String? get() = wanted?.category

    var homeFilter by mutableStateOf(SearchFilter()); private set
    val isSearching: Boolean get() = query.isNotBlank() || homeFilter.isActive

    val searchResults: List<DocumentEntity>
        get() {
            if (query.isBlank()) return papers.filter(::fitsFilter).sortedByDescending { it.addedAt }
            val ids = app.localSearch.rank(query, searchable())
            val byId = documents.associateBy { it.id }
            return ids.mapNotNull { byId[stacks[it]?.main ?: it] }.distinctBy { it.id }.filter(::fitsFilter)
        }

    private fun fitsFilter(document: DocumentEntity): Boolean {
        val wanted: SearchFilter = homeFilter
        return (wanted.category == null || document.category == wanted.category) &&
            (wanted.type == null || kindOf(document) == wanted.type) &&
            (wanted.kind == null || FileKind.of(document.storedName) == wanted.kind) &&
            (wanted.age == null || wanted.age?.includes(document.addedAt, System.currentTimeMillis()) == true) &&
            when (wanted.state) {
                PaperState.STARRED -> document.favourite
                PaperState.EXPIRING -> expiresSoon(document)
                null -> true
            }
    }

    // Search in the files that were found on the phone

    var foundQuery by mutableStateOf(""); private set
    var foundFilter by mutableStateOf(SearchFilter()); private set

    /** One group of lookalikes that the user is looking through. */
    var foundGroup by mutableStateOf<FileGroup?>(null); private set
    val isSearchingFound: Boolean get() = foundQuery.isNotBlank() || foundFilter.isActive || foundGroup != null
    var foundResults by mutableStateOf(emptyList<FoundFileEntity>()); private set
    var lookalikes by mutableStateOf(emptyList<FileGroup>()); private set
    private var withMyName = emptySet<String>()
    private var foundSearch: Job? = null

    // Problems

    val scansPaused: Boolean get() = app.guard.scansPaused
    suspend fun problemReport(): String = withContext(Dispatchers.IO) { app.guard.report() }

    fun showMessage(text: String) { message = text }

    /** Every new message ends the chance to undo the step before it. */
    private fun post(next: Notice?) {
        finishDeleting()
        notice = next
    }

    fun noticeShown(shown: Notice) {
        if (notice === shown) post(null)
    }

    fun undo(shown: Notice) {
        if (notice !== shown) return
        notice = null
        shown.undo?.invoke()
    }

    // First steps

    /** Before the first paper there is nothing to protect, so a new user is not asked for a fingerprint yet. */
    val needsLock: Boolean get() = setupStep == SetupStep.DONE || documents.isNotEmpty()

    fun goToStep(step: SetupStep) {
        setupStep = step
        app.settings.setupStep = step
    }

    fun setName(name: String) = applyProfile(profile.copy(name = name.trim()))

    fun finishSetup(scan: Boolean, smarter: Boolean) {
        goToStep(SetupStep.DONE)
        if (smarter) answerModelOffer(download = true)
        screen = if (scan) Screen.Found else Screen.Home
        if (documents.isNotEmpty()) matchPapers(null) // From a restored backup.
        if (scan) startScan()
    }

    fun hasNoVehicle() {
        noVehicle = true
        app.settings.noVehicle = true
    }

    fun changeLockAfter(seconds: Int) {
        lockAfterSeconds = seconds
        app.settings.lockAfterSeconds = seconds
    }

    /** Asked after the first scan, when the reason is easy to see. */
    val offerNotifications: Boolean
        get() = !notificationsOn && !notificationsOffered && lastScan > 0 && scanProgress == null

    fun notificationsAnswered() {
        notificationsOffered = true
        app.settings.notificationsOffered = true
        notificationsOn = Notifications.allowed(app.context)
    }

    // Search

    fun search(text: String) {
        query = text
    }

    fun changeFilter(changed: SearchFilter) { homeFilter = changed }

    fun clearSearch() {
        search("")
        homeFilter = SearchFilter()
    }

    fun searchFound(text: String) {
        foundQuery = text
        updateFound(newSearch = true, wait = 200)
    }

    fun changeFoundFilter(changed: SearchFilter) {
        foundFilter = changed
        updateFound(newSearch = true)
    }

    /** Everything in the group is selected at first, because most of it can usually go. */
    fun openGroup(group: FileGroup) {
        foundQuery = ""
        foundFilter = SearchFilter()
        foundGroup = group
        updateFound(newSearch = true)
        selected = group.paths.toSet()
        screen = Screen.Found
    }

    fun clearFoundSearch() {
        foundQuery = ""
        foundFilter = SearchFilter()
        foundGroup = null
        updateFound(newSearch = true)
    }

    /** A new search also clears the selection, so an answer never reaches files that are no longer in sight. */
    private fun updateFound(newSearch: Boolean = false, wait: Long = 0) {
        if (newSearch) selected = emptySet()
        foundSearch?.cancel()
        if (foundGroup?.paths?.none { foundFile(it) != null } == true) foundGroup = null // All of it was answered.
        if (!isSearchingFound) {
            foundResults = emptyList()
            return
        }
        foundSearch = viewModelScope.launch {
            delay(wait)
            val text = foundQuery
            val chosen = foundFilter
            val inside = foundGroup?.paths?.toSet()
            val files = waiting.filter { inside == null || it.path in inside }
            val inText = app.repository.waitingWithWords(FileSearch.words(text))
            foundResults = withContext(Dispatchers.Default) {
                val byPath = files.associateBy { it.path }
                FileSearch.find(text, files.map(::toItem), chosen, inText, System.currentTimeMillis()).mapNotNull { byPath[it] }
            }
        }
    }

    private fun toItem(file: FoundFileEntity) = FoundItem(
        file.path, file.title, file.category, file.type, file.alternative, file.modified,
        isMine = file.path in withMyName || question(file) == Ownership.MINE || vehicle(file.vehicleNumber) != null,
    )

    // Questions about the saved papers. They are forgotten when the app closes.

    var asked by mutableStateOf(emptyList<AskedQuestion>()); private set
    private var asking: Job? = null
    val isAsking: Boolean get() = asked.lastOrNull()?.isOpen == true

    fun ask(text: String) {
        val question = text.trim().take(MAX_QUESTION)
        if (question.isBlank() || isAsking) return
        val before = asked.mapNotNull { past -> past.answer?.let { PastQuestion(past.question, it) } }
        asked = asked + AskedQuestion(question)
        fun update(change: (AskedQuestion) -> AskedQuestion) { if (asked.isNotEmpty()) asked = asked.dropLast(1) + change(asked.last()) }
        asking = viewModelScope.launch {
            try {
                val own = profile.vehicles.associateBy { it.number }
                val papers = documents.map {
                    AgentPaper(searchable(it), it.expiryEpochDay?.let(LocalDate::ofEpochDay), own[it.vehicleNumber]?.label.orEmpty())
                }
                val answer = withContext(Dispatchers.Default) {
                    app.agent.ask(question, papers, before) { step -> launch(Dispatchers.Main) { update { it.copy(steps = it.steps + step) } } }
                }
                update { it.copy(answer = answer.text, papers = answer.papers) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                update { it.copy(problem = e.message ?: "Something went wrong.") }
            }
        }
    }

    fun clearQuestions() {
        asking?.cancel()
        asked = emptyList()
    }

    private fun searchable() = documents.map { searchable(it) }
    private fun searchable(document: DocumentEntity) = with(document) { SearchableDocument(id, title, category, kindOf(this), text) }

    // Adding documents, reviewed one at a time

    fun wantFor(slot: Slot?, vehicle: String? = null) {
        wanted = slot
        wantedVehicle = vehicle
    }

    fun import(uris: List<Uri>) {
        finishDeleting() // The same file may be added again.
        if (uris.isEmpty()) wantFor(null)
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
            wantFor(null)
            message = "Saved to $category."
        }
    }

    fun discardDraft() {
        val current = draft ?: return
        if (busy != null) return
        draft = null
        wantFor(null)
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

    val selectionNeedsCategory: Boolean get() = unsure.any { it.path in selected }

    /** [category] is for files of an unknown kind. The others keep their own. */
    fun saveSelected(category: String? = null) {
        val items = waiting.filter { it.path in selected }.mapNotNull { file ->
            when {
                file.status == FoundFileEntity.SUGGESTED -> file
                category != null -> file.copy(title = file.name.substringBeforeLast('.'), category = category)
                else -> null
            }
        }
        work("Saving ${items.size} documents…") {
            val failed = app.repository.saveFound(items) { busy = "Saving $it of ${items.size}…" }
            selected = emptySet()
            message = if (failed == 0) "Saved ${items.size} documents." else "Saved ${items.size - failed}. $failed could not be saved."
        }
    }

    fun ignore(paths: List<String>) {
        val before = waiting.filter { it.path in paths }
        viewModelScope.launch {
            app.repository.ignore(paths)
            post(
                Notice(if (before.size == 1) "Removed from the list." else "${before.size} files removed from the list.") {
                    viewModelScope.launch { app.repository.putBack(before) }
                },
            )
        }
    }

    fun showIgnoredAgain() {
        viewModelScope.launch {
            app.repository.forgetIgnored()
            if (storageGranted) ScanScheduler.scanNow(app.context)
            message = "Ignored files will be checked again."
        }
    }

    // The user, and saving without asking

    private fun applyProfile(changed: OwnerProfile) {
        profile = changed
        app.settings.profile = changed
    }

    fun saveName(name: String) {
        setName(name)
        matchPapers("Name saved.")
    }

    fun vehicle(number: String?): Vehicle? = profile.vehicles.firstOrNull { it.number == number }
    fun papersOf(vehicle: Vehicle): List<DocumentEntity> = papers.filter { it.vehicleNumber == vehicle.number }

    /** Returns false when another vehicle already has this number. */
    fun saveVehicle(vehicle: Vehicle, replacing: Vehicle? = null): Boolean {
        applyProfile(profile.with(vehicle, replacing?.number) ?: return false)
        app.settings.lastVehicle = vehicle.number
        if (setupStep == SetupStep.DONE) work("Matching your papers…") {
            if (replacing != null) app.repository.changeVehicle(replacing, vehicle)
            match("${vehicle.label} saved.")
        }
        return true
    }

    fun removeVehicle(vehicle: Vehicle) {
        val before = profile
        applyProfile(profile.without(vehicle.number))
        viewModelScope.launch { answerQuestions(waiting) }
        if (setupStep == SetupStep.DONE) post(Notice("${vehicle.label} removed. Its papers are kept.") { applyProfile(before); viewModelScope.launch { answerQuestions(waiting) } })
    }

    val lastVehicle: String get() = app.settings.lastVehicle
    fun rememberVehicle(number: String) { app.settings.lastVehicle = number }

    private fun matchPapers(nothingFound: String?) = work("Matching your papers…") { match(nothingFound) }

    private suspend fun match(nothingFound: String?) {
        app.repository.matchWaitingToVehicles()
        app.repository.linkVehicles()
        val saved = app.repository.autoSave()
        autoSavedIds = app.settings.autoSaved
        answerQuestions(waiting)
        releaseModel()
        val text = if (saved.isEmpty()) nothingFound else "Saved ${saved.size} papers that are clearly yours."
        if (text != null) message = text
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

    /** Only once there are papers to sort, and never together with the question about notifications. */
    val offerModel: Boolean
        get() = !sortsWithAi && modelState is ModelState.NotDownloaded && !modelOffered && !offerNotifications && scanProgress == null &&
            (lastScan > 0 || documents.isNotEmpty()) && phoneHasEnoughMemory

    fun answerModelOffer(download: Boolean) {
        modelOffered = true
        app.settings.modelOffered = true
        if (download) {
            downloadModel()
            message = "Smarter recognition downloads on Wi-Fi. You can keep using Tuck."
        }
    }

    fun downloadModel(anyNetwork: Boolean = false) = app.modelStore.startDownload(anyNetwork)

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
        !profile.isSet -> "Nothing is saved for you yet. Add your name in Settings and your vehicle in Vehicles first."
        else -> {
            val unclear = recognized.count { it.alternative.isNotBlank() }
            val reasons = recognized.filter { it.alternative.isBlank() }.groupingBy { question(it) }.eachCount()
            val notes = listOfNotNull(
                if (OwnerMatcher.needsFullName(profile.name)) "Add your first and last name in Settings. One name is not enough." else null,
                if (profile.vehicles.isEmpty() && !noVehicle) "Add your bike or car in Vehicles to save its papers." else null,
                if (unclear > 0) "$unclear could be one of two things." else null,
                reasons[Ownership.MINE]?.let { "$it are yours, but the match is not certain enough." },
                reasons[Ownership.NAME_NOT_FOUND]?.let { "Your name was not found on $it." },
                reasons[Ownership.OTHER_VEHICLE]?.let { "$it have a different vehicle number." },
                reasons[Ownership.ONLY_VEHICLE_NAME]?.let { "$it name your bike or car, but not you." },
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
        withMyName = app.repository.waitingWithName()
        lookalikes = withContext(Dispatchers.Default) { Lookalikes.group(items.map(::toItem)) }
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

    private val pucDates = HashMap<String, Long?>()
    private fun pucUntil(document: DocumentEntity): Long? =
        if (document.type != DocumentKinds.RC) null else pucDates.getOrPut(document.sha256) { ExpiryExtractor.pucOnRc(document.text)?.toEpochDay() }

    fun fill(pack: Pack): List<FilledSlot> = Packs.fill(
        pack,
        papers.map { PackDocument(it.id, kindOf(it), it.category, it.vehicleNumber, it.expiryEpochDay, it.addedAt, pucUntil(it)) },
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
        finishDeleting()
        hidden.value += document.id
        post(
            Notice("${document.title} deleted.") {
                deleting = null
                hidden.value -= document.id
            },
        )
        deleting = document
    }

    /** Also called when the app leaves the screen, so a deleted paper does not stay behind. */
    fun finishDeleting() {
        val document = deleting ?: return
        deleting = null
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

    /** A new user of AI starts with sorting turned on. An earlier choice is kept. */
    val sortChoice: Boolean get() = app.aiSettings.isNew || app.aiSettings.sortsPapers

    fun saveAi(id: String, config: AiConfig, sort: Boolean) {
        val before = app.recognition.id
        app.aiSettings.sortsPapers = sort
        app.aiSettings.providerId = id
        if (id != AiSettings.OFF) app.aiSettings.save(id, config)
        aiReady = app.aiSettings.activeProvider() != null
        sortsWithAi = app.recognition.usesService
        app.recognition.tryAgain()
        val waits = app.settings.unjudged.isNotEmpty()
        if ((before != app.recognition.id || waits) && storageGranted && lastScan > 0) ScanScheduler.scanNow(app.context) // Sorts the waiting files again.
        message = if (id == AiSettings.OFF || aiReady) "AI settings saved." else "Saved, but something is missing. Fill in every field. The address starts with https."
    }

    fun testAi(id: String, config: AiConfig) = work("Testing…") {
        val provider = app.providers.create(id, config)
            ?: throw AiException("Fill in every field. The address starts with https.")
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

    // Must stay below every property. These start at once, and a fast answer would otherwise find a later property still empty.
    init {
        viewModelScope.launch {
            app.repository.documents.combine(hidden) { all, gone -> all.filter { it.id !in gone } }.collect {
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
                updateFound()
                val paths = items.map { it.path }.toSet()
                selected = selected.filter { it in paths }.toSet()
                if (scanProgress != null) delay(500) // A scan changes the list all the time. Not every step needs a new picture.
            }
        }
        if (app.guard.crashed) message = "Tuck closed unexpectedly last time. See Settings, Advanced."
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

    companion object {
        private const val MAX_QUESTION = 400
        private val vehicleQuestions = setOf(Ownership.OTHER_VEHICLE, Ownership.NO_VEHICLE_NUMBER, Ownership.ONLY_VEHICLE_NAME)

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { MainViewModel((this[APPLICATION_KEY] as DastavezApp).container) }
        }
    }
}
