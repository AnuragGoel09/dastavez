package com.anurag.dastavez

import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.anurag.dastavez.core.classify.OwnerProfile
import com.anurag.dastavez.core.classify.Vehicle
import com.anurag.dastavez.core.packs.Packs
import com.anurag.dastavez.data.AiSettings
import com.anurag.dastavez.data.DocumentEntity
import com.anurag.dastavez.data.FoundFileEntity
import com.anurag.dastavez.data.SetupStep
import com.anurag.dastavez.data.ThemeChoice
import com.anurag.dastavez.model.ModelState
import com.anurag.dastavez.ui.DastavezRoot
import com.anurag.dastavez.ui.MainViewModel
import com.anurag.dastavez.ui.Screen
import com.anurag.dastavez.ui.SettingsGroup
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opens the app's screens on a virtual phone with made-up papers. A crash while drawing any of them fails the build. */
@RunWith(AndroidJUnit4::class)
class EveryScreenTest {
    @get:Rule val phone = createAndroidComposeRule<ComponentActivity>()

    private val app = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as DastavezApp).container
    private val bike = Vehicle("Bike", "XX00AB0000", "Test bike")
    private val today = LocalDate.now().toEpochDay()
    private lateinit var viewModel: MainViewModel

    @Before
    fun emptyApp() {
        app.database.clearAllTables()
        app.settings.profile = OwnerProfile("", emptyList())
        app.settings.setupStep = SetupStep.DONE
        app.settings.noVehicle = false
        app.settings.modelOffered = false
        app.modelStore.delete()
        app.context.getSharedPreferences("ai", 0).edit().clear().commit() // No test inherits the address or account of another.
        app.aiSettings.providerId = AiSettings.OFF
        app.aiSettings.sortsPapers = false
        app.settings.theme = ThemeChoice.LIGHT
    }

    private fun open() {
        phone.runOnUiThread { viewModel = MainViewModel(app) }
        phone.setContent { DastavezRoot(viewModel, unlocked = true, onUnlock = {}) }
        phone.waitForIdle()
    }

    private fun waitFor(text: String) =
        phone.waitUntil(15_000) { phone.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun waitUntilVisible(text: String) {
        fun visible() = try { phone.onNodeWithText(text).assertIsDisplayed(); true } catch (_: AssertionError) { false }
        try {
            phone.waitUntil(15_000) { visible() }
        } catch (e: ComposeTimeoutException) {
            val places = phone.onAllNodesWithText(text).fetchSemanticsNodes().map { "${it.boundsInRoot}, in the window ${it.boundsInWindow}" }
            throw AssertionError("\"$text\" is not visible. It is at $places of ${phone.onRoot().fetchSemanticsNode().boundsInRoot}", e)
        }
    }

    private fun show(screen: Screen) {
        phone.runOnUiThread { viewModel.screen = screen }
        phone.waitForIdle()
        assertTrue("$screen is empty", phone.onAllNodes(isRoot()).fetchSemanticsNodes().isNotEmpty())
    }

    private fun paper(title: String, type: String, category: String, text: String = "", expiry: Long? = null, vehicle: String? = null): DocumentEntity {
        val name = "test-${title.hashCode()}.pdf"
        val pdf = PdfDocument()
        val page = pdf.startPage(PdfDocument.PageInfo.Builder(300, 400, 1).create())
        page.canvas.drawText(title, 20f, 40f, Paint())
        pdf.finishPage(page)
        app.files.file(name).outputStream().use { pdf.writeTo(it) }
        pdf.close()
        val paper = DocumentEntity(
            title = title, category = category, type = type, storedName = name, mimeType = "application/pdf",
            sha256 = title, text = text, vehicleNumber = vehicle, expiryEpochDay = expiry,
        )
        return paper.copy(id = runBlocking { app.database.documents().insert(paper) })
    }

    private fun found(name: String, status: String, title: String = "", category: String = "", type: String = "", text: String = "", alternative: String = "") =
        runBlocking {
            app.database.foundFiles().put(
                FoundFileEntity(
                    "/sdcard/Download/$name", 10, System.currentTimeMillis(), name, status, title, category, type, text, alternative = alternative,
                ),
            )
        }

    private fun fillApp(): List<DocumentEntity> {
        app.settings.profile = OwnerProfile("Test Person", listOf(bike, Vehicle("Car", "XX00CD0000")))
        val papers = listOf(
            // One insurance with and one without a date once closed the app at every start.
            paper("Old insurance", "Insurance", "Bike", "policy", today - 10, bike.number),
            paper("Bike Insurance", "Insurance", "Bike", "another policy", null, bike.number),
            paper("Bike RC", "RC", "Bike", "PUC Certificate Valid upto : 16-Dec-2044", today + 5000, bike.number),
            paper("Driving Licence", "Driving Licence", "Identity", "", today + 20),
            paper("Degree", "Degree Certificate", "Education"),
            paper("Something else", "", "More"),
        )
        found("resume.pdf", FoundFileEntity.SUGGESTED, "Resume", "Work", "Resume", "Test Person")
        found("either.pdf", FoundFileEntity.SUGGESTED, "Bike Insurance", "Bike", "Insurance", alternative = "RC")
        (1..4).forEach { found("invoice 2030-0$it.pdf", FoundFileEntity.UNSURE, text = "total amount") }
        return papers
    }

    private fun showEverything(papers: List<DocumentEntity>) {
        val vehicle = Screen.VehicleDetails(bike.number)
        val screens = listOf(
            Screen.Home, Screen.Vehicles, vehicle, Screen.VehicleEdit(null, Screen.Vehicles), Screen.VehicleEdit(bike.number, vehicle),
            Screen.VehicleCheck(bike.number), Screen.VehicleCheck("XX00CD0000"), Screen.VehicleCheck("removed"), Screen.Found, Screen.CleanUp,
            Screen.AutoSaved, Screen.Settings, Screen.Ask,
        ) + SettingsGroup.entries.map { Screen.SettingsPage(it) } + Packs.everyday.map { Screen.PackDetails(it.id) } +
            viewModel.categories.map { Screen.Category(it) } + papers.flatMap { listOf(Screen.Viewer(it.id, Screen.Home), Screen.Edit(it.id, Screen.Home)) }
        screens.forEach(::show)
    }

    @Test
    fun everyScreenOpensWithPapers() {
        val papers = fillApp()
        open()
        phone.waitUntil(15_000) { viewModel.documents.size == papers.size && viewModel.waiting.size == 6 }
        showEverything(papers)
        phone.runOnUiThread { viewModel.changeTheme(ThemeChoice.DARK) }
        showEverything(papers)
    }

    @Test
    fun everyScreenOpensWhenTheAppIsEmpty() {
        open()
        showEverything(emptyList())
    }

    @Test
    fun aNewUserCanFinishTheFirstSteps() {
        app.settings.setupStep = SetupStep.WELCOME
        open()
        phone.onNodeWithText("Get started").performClick()
        waitFor("your name?")
        phone.onNode(hasSetTextAction()).performTextInput("Test Person")
        phone.onNodeWithText("Continue").performClick()
        waitFor("ride or drive")
        phone.onNodeWithText("have a vehicle", substring = true).performClick()
        waitFor("find your papers")
        phone.onNodeWithText("add papers myself", substring = true).performClick()
        waitFor("Hi, Test")
        assertEquals(SetupStep.DONE, app.settings.setupStep)
        assertEquals("Test Person", app.settings.profile.name)
    }

    @Test
    fun smarterRecognitionIsOfferedDuringSetup() {
        app.settings.setupStep = SetupStep.FIND
        open()
        waitFor("find your papers")
        phone.onNodeWithText("Smarter recognition").performScrollTo().assertIsDisplayed()
        phone.onNode(isToggleable()).assertIsOff().performClick().assertIsOn()
        phone.onNodeWithText("add papers myself", substring = true).assertIsDisplayed().performClick()
        phone.waitUntil(15_000) { viewModel.modelState !is ModelState.NotDownloaded }
        assertTrue(app.settings.modelOffered)
        show(Screen.SettingsPage(SettingsGroup.ADVANCED)) // Waiting or downloading.
        phone.runOnUiThread { viewModel.deleteModel() }
        phone.waitUntil(15_000) { viewModel.modelState is ModelState.NotDownloaded }
    }

    @Test
    fun homeOffersSmarterRecognitionOnlyOnce() {
        val papers = fillApp()
        open()
        phone.waitUntil(15_000) { viewModel.documents.size == papers.size }
        waitFor("Smarter recognition")
        phone.onNodeWithText("Not now").performScrollTo().performClick()
        phone.waitForIdle()
        phone.onNodeWithText("Smarter recognition").assertDoesNotExist()
        assertTrue(viewModel.modelState is ModelState.NotDownloaded)
        assertTrue(app.settings.modelOffered)
    }

    @Test
    fun anAiServiceTakesOverFromTheModelOnThePhone() {
        val papers = fillApp()
        open()
        phone.waitUntil(15_000) { viewModel.documents.size == papers.size }
        val defaults = viewModel.config("cloudflare")
        phone.runOnUiThread { viewModel.saveAi("cloudflare", defaults.copy(apiKey = "<API_KEY>"), sort = true) }
        assertFalse("It needs an account too", viewModel.sortsWithAi)
        phone.runOnUiThread { viewModel.saveAi("cloudflare", defaults.copy(apiKey = "<API_KEY>", account = "test"), sort = true) }
        assertTrue(viewModel.sortsWithAi)
        assertFalse(viewModel.offerModel)
        assertEquals("ai2/cloudflare/${defaults.model}", app.recognition.id)
        show(Screen.SettingsPage(SettingsGroup.ADVANCED))
        phone.onNodeWithText("Account ID").performScrollTo().assertIsDisplayed()
        show(Screen.Found)
        phone.runOnUiThread { viewModel.saveAi(AiSettings.OFF, defaults, sort = true) }
        assertFalse(viewModel.sortsWithAi)
    }

    @Test
    fun askTuckShowsUpOnceAnAiServiceIsSetUp() {
        app.settings.profile = OwnerProfile("Test Person", emptyList()) // A short Home screen, so the card is in view.
        app.settings.noVehicle = true
        app.settings.modelOffered = true
        paper("Degree", "Degree Certificate", "Education")
        phone.runOnUiThread { // The same window as in the real app, so the keyboard moves the page in the same way.
            phone.activity.enableEdgeToEdge()
            phone.activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        open()
        phone.waitUntil(15_000) { viewModel.documents.size == 1 }
        phone.onNodeWithText("Ask Tuck").assertDoesNotExist()
        // Nothing listens at this address, so the question fails at once and the reason is shown.
        val config = viewModel.config("cloudflare").copy(apiKey = "<API_KEY>", account = "test", baseUrl = "https://localhost:1/{account}")
        phone.runOnUiThread { viewModel.saveAi("cloudflare", config, sort = false) }
        waitFor("Ask Tuck")
        phone.onNodeWithText("Ask Tuck").performScrollTo().performClick()
        waitFor("Which papers expire this year?")
        phone.onNode(hasSetTextAction()).performTextInput("Where is my degree?")
        phone.onNodeWithContentDescription("Ask").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        phone.waitForIdle()
        assertEquals("The button did not send the question", 1, viewModel.asked.size)
        try {
            phone.waitUntil(60_000) { !viewModel.isAsking }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("The question never ended: ${viewModel.asked}", e)
        }
        assertTrue("It should fail without a service: ${viewModel.asked}", viewModel.asked.single().problem != null)
        waitUntilVisible("Where is my degree?") // The keyboard needs a moment to close.
        phone.runOnUiThread { viewModel.clearQuestions() }
        waitFor("Which papers expire this year?")
    }

    @Test
    fun aNewCategoryIsPointedOut() {
        app.settings.profile = OwnerProfile("Test Person", emptyList())
        found("permit.pdf", FoundFileEntity.SUGGESTED, "Hill permit", "Outdoors", "Trekking Permit", "nobody")
        open()
        phone.waitUntil(15_000) { viewModel.waiting.size == 1 }
        show(Screen.Found)
        show(Screen.Preview("/sdcard/Download/permit.pdf"))
        waitFor("New category: Outdoors")
    }

    @Test
    fun theLockScreenHidesEverything() {
        fillApp()
        phone.runOnUiThread { viewModel = MainViewModel(app) }
        phone.setContent { DastavezRoot(viewModel, unlocked = false, onUnlock = {}) }
        phone.onNodeWithText("Tap to unlock", substring = true).assertIsDisplayed()
        phone.onNodeWithText("Hi, Test").assertDoesNotExist()
    }

    @Test
    fun scannedFilesCanBeSearchedAndCleared() {
        fillApp()
        open()
        phone.waitUntil(15_000) { viewModel.waiting.size == 6 }
        phone.runOnUiThread { viewModel.searchFound("amount") } // Only inside the files, not in a name.
        phone.waitUntil(15_000) { viewModel.foundResults.size == 4 }
        phone.runOnUiThread { viewModel.clearFoundSearch() }
        phone.waitUntil(15_000) { viewModel.lookalikes.any { it.paths.size == 4 } }
        phone.runOnUiThread { viewModel.ignore(viewModel.lookalikes.first { it.paths.size == 4 }.paths) }
        phone.waitUntil(15_000) { viewModel.waiting.size == 2 }
        phone.waitUntil(15_000) { phone.onAllNodes(hasText("Undo")).fetchSemanticsNodes().isNotEmpty() }
        phone.runOnUiThread { viewModel.notice?.let(viewModel::undo) }
        phone.waitUntil(15_000) { viewModel.waiting.size == 6 }
    }

    @Test
    fun aListKeepsItsPlaceWhileAFileIsOpen() {
        app.settings.profile = OwnerProfile("Test Person", emptyList())
        (10..49).forEach { found("file $it.pdf", FoundFileEntity.SUGGESTED, "Paper $it", "Work", "Resume") }
        open()
        phone.waitUntil(15_000) { viewModel.waiting.size == 40 }
        show(Screen.Found)
        phone.onNode(hasScrollToIndexAction()).performScrollToIndex(25)
        phone.waitForIdle()
        val seen = (10..49).map { "Paper $it" }.filter { phone.onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("Nothing to compare", seen.isNotEmpty() && seen.size < 40)
        show(Screen.Preview("/sdcard/Download/file 30.pdf"))
        show(Screen.Found)
        assertEquals(seen, (10..49).map { "Paper $it" }.filter { phone.onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty() })
    }

    @Test
    fun aFormStartsEmptyTheNextTime() {
        open()
        show(Screen.VehicleEdit(null, Screen.Vehicles))
        phone.onAllNodes(hasSetTextAction())[0].performTextInput("XX00")
        show(Screen.Vehicles)
        show(Screen.VehicleEdit(null, Screen.Vehicles))
        phone.onNodeWithText("XX00").assertDoesNotExist()
    }

    @Test
    fun aDeletedPaperComesBackWithUndo() {
        val papers = fillApp()
        open()
        phone.waitUntil(15_000) { viewModel.documents.size == papers.size }
        phone.runOnUiThread { viewModel.delete(papers.last(), Screen.Home) }
        phone.waitUntil(15_000) { viewModel.documents.size == papers.size - 1 }
        phone.runOnUiThread { viewModel.notice?.let(viewModel::undo) }
        phone.waitUntil(15_000) { viewModel.documents.size == papers.size }
    }
}
