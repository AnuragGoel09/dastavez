package com.anurag.dastavez.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.TwoWheeler
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.anurag.dastavez.data.SetupStep

@Composable
fun DastavezRoot(viewModel: MainViewModel, unlocked: Boolean, onUnlock: () -> Unit) {
    // Outside the lock, so that a list also keeps its place when the app was locked in between.
    val holder = rememberSaveableStateHolder()
    val places = remember(holder) { Places(holder) }
    DastavezTheme(viewModel.theme) {
        Surface(Modifier.fillMaxSize()) {
            if (unlocked) Content(viewModel, places) else LockScreen(viewModel.profile.name.substringBefore(' '), onUnlock)
        }
    }
}

/**
 * Remembers where each screen was scrolled to while another one covers it. A screen that was left for good starts fresh,
 * or a form would show again what was typed into it last time.
 */
private class Places(private val holder: SaveableStateHolder) {
    private val visited = mutableSetOf<String>()

    @Composable
    fun Keep(screen: Screen, content: @Composable () -> Unit) {
        holder.SaveableStateProvider(screen.toString(), content)
        LaunchedEffect(screen) {
            val behind = generateSequence(screen) { if (isTab(it)) null else parentOf(it) }.take(10).map { it.toString() }.toSet()
            visited.filter { it !in behind && it !in tabs }.forEach { holder.removeState(it); visited -= it }
            visited += screen.toString()
        }
    }

    private companion object {
        val tabs = listOf(Screen.Home, Screen.Vehicles, Screen.Found, Screen.Settings).map { it.toString() }
    }
}

private fun isTab(screen: Screen) = screen == Screen.Home || screen == Screen.Vehicles || screen == Screen.Found || screen == Screen.Settings

private fun parentOf(screen: Screen): Screen = when (screen) {
    is Screen.Viewer -> screen.from
    is Screen.Edit -> Screen.Viewer(screen.id, screen.from)
    Screen.AutoSaved, Screen.CleanUp, is Screen.Preview -> Screen.Found
    is Screen.VehicleDetails -> Screen.Vehicles
    is Screen.VehicleEdit -> screen.from
    is Screen.VehicleCheck -> screen.from
    is Screen.SettingsPage -> Screen.Settings
    else -> Screen.Home
}

@Composable
private fun Content(viewModel: MainViewModel, places: Places) {
    val snackbar = remember { SnackbarHostState() }
    val notice = viewModel.notice
    LaunchedEffect(notice) {
        if (notice != null) {
            val canUndo = notice.undo != null
            val result = snackbar.showSnackbar(
                notice.text, if (canUndo) "Undo" else null, duration = if (canUndo) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) viewModel.undo(notice) else viewModel.noticeShown(notice)
        }
    }
    val draft = viewModel.draft
    val screen = viewModel.screen
    val settingUp = viewModel.setupStep != SetupStep.DONE // The first steps have their own Back.
    BackHandler(enabled = draft == null && !settingUp && screen != Screen.Home) { viewModel.screen = parentOf(screen) }
    BackHandler(enabled = draft == null && screen == Screen.Home && viewModel.isSearching) { viewModel.clearSearch() }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0), // Each part below handles its own edges.
        snackbarHost = {
            // On Ask Tuck it stays clear of the question field and its button.
            SnackbarHost(snackbar, if (screen == Screen.Ask) Modifier.navigationBarsPadding().imePadding().padding(bottom = 96.dp) else Modifier)
        },
        bottomBar = { if (draft == null && !settingUp && isTab(screen)) Tabs(viewModel, screen) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (draft != null) {
                ReviewScreen(viewModel, draft)
            } else if (settingUp) {
                SetupFlow(viewModel)
            } else {
                places.Keep(screen) {
                    when (screen) {
                        Screen.Home -> HomeScreen(viewModel)
                        Screen.Vehicles -> VehiclesScreen(viewModel)
                        is Screen.VehicleDetails -> VehicleDetailsScreen(viewModel, screen)
                        is Screen.VehicleEdit -> VehicleEditScreen(viewModel, screen)
                        is Screen.SettingsPage -> SettingsPageScreen(viewModel, screen.group)
                        Screen.Found -> FoundScreen(viewModel)
                        Screen.Settings -> SettingsScreen(viewModel)
                        Screen.AutoSaved -> AutoSavedScreen(viewModel)
                        Screen.CleanUp -> CleanUpScreen(viewModel)
                        Screen.Ask -> AskScreen(viewModel)
                        is Screen.Preview -> PreviewScreen(viewModel, screen)
                        is Screen.Category -> CategoryScreen(viewModel, screen)
                        is Screen.VehicleCheck -> VehicleCheckScreen(viewModel, screen)
                        is Screen.PackDetails -> PackScreen(viewModel, screen)
                        is Screen.Viewer -> viewModel.documents.firstOrNull { it.id == screen.id }?.let { ViewerScreen(viewModel, it, screen) }
                        is Screen.Edit -> viewModel.documents.firstOrNull { it.id == screen.id }?.let { EditScreen(viewModel, it, screen) }
                    }
                }
            }
        }
    }
    viewModel.busy?.let { label ->
        Dialog(onDismissRequest = {}) {
            Card(shape = MaterialTheme.shapes.large) {
                Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    CircularProgressIndicator(Modifier.size(32.dp))
                    Text(label)
                }
            }
        }
    }
}

@Composable
private fun Tabs(viewModel: MainViewModel, screen: Screen) {
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp) {
        NavigationBarItem(
            selected = screen == Screen.Home, onClick = { viewModel.screen = Screen.Home },
            icon = { Icon(Icons.Outlined.Home, null) }, label = { Text("Home") },
        )
        NavigationBarItem(
            selected = screen == Screen.Vehicles, onClick = { viewModel.screen = Screen.Vehicles },
            icon = { Icon(Icons.Outlined.TwoWheeler, null) }, label = { Text("Vehicles") },
        )
        val count = viewModel.recognized.size + viewModel.autoSaved.size
        NavigationBarItem(
            selected = screen == Screen.Found, onClick = { viewModel.screen = Screen.Found },
            icon = {
                BadgedBox(badge = { if (count > 0) Badge { Text(if (count > 99) "99+" else "$count") } }) { Icon(Icons.Outlined.DocumentScanner, null) }
            },
            label = { Text("Scan") },
        )
        NavigationBarItem(
            selected = screen == Screen.Settings, onClick = { viewModel.screen = Screen.Settings },
            icon = { Icon(Icons.Outlined.Tune, null) }, label = { Text("Settings") },
        )
    }
}
