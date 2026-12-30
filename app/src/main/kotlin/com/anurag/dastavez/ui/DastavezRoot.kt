package com.anurag.dastavez.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.anurag.dastavez.data.FileTypes

@Composable
fun DastavezRoot(viewModel: MainViewModel, unlocked: Boolean, onUnlock: () -> Unit) {
    DastavezTheme {
        Surface(Modifier.fillMaxSize()) {
            if (unlocked) Content(viewModel) else LockedScreen(onUnlock)
        }
    }
}

@Composable
private fun LockedScreen(onUnlock: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Icon(Icons.Outlined.Lock, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Text("Dastavez is locked", style = MaterialTheme.typography.titleLarge)
        Button(onClick = onUnlock) { Text("Unlock") }
    }
}

private fun parentOf(screen: Screen): Screen = when (screen) {
    is Screen.Viewer -> screen.from
    is Screen.Edit -> Screen.Viewer(screen.id, screen.from)
    else -> Screen.Home
}

@Composable
private fun Content(viewModel: MainViewModel) {
    val snackbar = remember { SnackbarHostState() }
    val message = viewModel.message
    LaunchedEffect(message) {
        if (message != null) {
            snackbar.showSnackbar(message)
            viewModel.messageShown()
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { viewModel.import(it) }
    val draft = viewModel.draft
    val screen = viewModel.screen
    val isTab = screen == Screen.Home || screen == Screen.Found || screen == Screen.Settings
    BackHandler(enabled = draft == null && screen != Screen.Home) { viewModel.screen = parentOf(screen) }
    BackHandler(enabled = draft == null && screen == Screen.Home && viewModel.query.isNotEmpty()) { viewModel.search("") }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0), // Each part below handles its own edges.
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { if (draft == null && isTab) Tabs(viewModel, screen) },
        floatingActionButton = {
            if (draft == null && (screen == Screen.Home || screen is Screen.Category)) {
                ExtendedFloatingActionButton(
                    onClick = { picker.launch(FileTypes.pickerTypes) },
                    icon = { Icon(Icons.Outlined.Add, null) },
                    text = { Text("Add") },
                    modifier = if (screen is Screen.Category) Modifier.navigationBarsPadding() else Modifier,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (draft != null) {
                ReviewScreen(viewModel, draft)
            } else {
                when (screen) {
                    Screen.Home -> HomeScreen(viewModel)
                    Screen.Found -> FoundScreen(viewModel)
                    Screen.Settings -> SettingsScreen(viewModel)
                    is Screen.Category -> CategoryScreen(viewModel, screen)
                    is Screen.Viewer -> viewModel.documents.firstOrNull { it.id == screen.id }?.let { ViewerScreen(viewModel, it, screen) }
                    is Screen.Edit -> viewModel.documents.firstOrNull { it.id == screen.id }?.let { EditScreen(viewModel, it, screen) }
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
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        NavigationBarItem(
            selected = screen == Screen.Home, onClick = { viewModel.screen = Screen.Home },
            icon = { Icon(Icons.Outlined.Home, null) }, label = { Text("Home") },
        )
        val count = viewModel.recognized.size
        NavigationBarItem(
            selected = screen == Screen.Found, onClick = { viewModel.screen = Screen.Found },
            icon = {
                BadgedBox(badge = { if (count > 0) Badge { Text(if (count > 99) "99+" else "$count") } }) { Icon(Icons.Outlined.Search, null) }
            },
            label = { Text("Phone scan") },
        )
        NavigationBarItem(
            selected = screen == Screen.Settings, onClick = { viewModel.screen = Screen.Settings },
            icon = { Icon(Icons.Outlined.Settings, null) }, label = { Text("Settings") },
        )
    }
}
