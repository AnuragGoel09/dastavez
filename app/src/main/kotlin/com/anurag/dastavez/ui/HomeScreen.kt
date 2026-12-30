package com.anurag.dastavez.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.anurag.dastavez.data.DocumentEntity
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun DastavezRoot(viewModel: MainViewModel, unlocked: Boolean, onUnlock: () -> Unit) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme(primary = Color(0xFFA9D5C4))
    else lightColorScheme(primary = Color(0xFF1F5E4B))
    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize()) {
            if (!unlocked) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Button(onClick = onUnlock) { Text("Unlock Dastavez") }
                }
            } else {
                Content(viewModel)
            }
        }
    }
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
    BackHandler(enabled = draft == null && screen != Screen.Home) { viewModel.screen = Screen.Home }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (draft == null && screen == Screen.Home) {
                ExtendedFloatingActionButton(onClick = { picker.launch(arrayOf("application/pdf", "image/*")) }) {
                    Text("Add document")
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            viewModel.busy?.let {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(it, Modifier.padding(16.dp, 4.dp))
            }
            when {
                draft != null -> ReviewScreen(viewModel, draft)
                screen is Screen.Viewer -> viewModel.documents.firstOrNull { it.id == screen.id }
                    ?.let { ViewerScreen(viewModel, it) }
                screen == Screen.Settings -> SettingsScreen(viewModel)
                else -> HomeScreen(viewModel)
            }
        }
    }
}

@Composable
private fun HomeScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Dastavez", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
            TextButton(onClick = { viewModel.screen = Screen.Settings }) { Text("Settings") }
        }
        // Officially accepted for traffic checks, unlike a saved PDF.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { openApp(context, "com.digilocker.android") },
                modifier = Modifier.weight(1f).height(56.dp),
            ) { Text("DigiLocker") }
            OutlinedButton(
                onClick = { openApp(context, "com.nic.mparivahan") },
                modifier = Modifier.weight(1f).height(56.dp),
            ) { Text("mParivahan") }
        }
        OutlinedTextField(
            value = viewModel.query,
            onValueChange = viewModel::search,
            label = { Text("Search documents") },
            singleLine = true,
            trailingIcon = {
                if (viewModel.query.isNotBlank()) TextButton(onClick = { viewModel.askAi() }) { Text("Ask AI") }
            },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(viewModel.selectedCategory == null, { viewModel.selectedCategory = null }, { Text("All") })
            }
            items(viewModel.categories) { category ->
                FilterChip(
                    selected = viewModel.selectedCategory == category,
                    onClick = { viewModel.selectedCategory = category },
                    label = { Text(category) },
                )
            }
        }
        val documents = viewModel.visibleDocuments
        if (documents.isEmpty()) {
            Text(
                if (viewModel.query.isBlank()) "No documents here yet. Add one, or share a file to Dastavez from another app."
                else "Nothing found.",
                Modifier.padding(vertical = 24.dp),
            )
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
            items(documents, key = { it.id }) { document -> DocumentRow(viewModel, document) }
        }
    }
}

@Composable
private fun DocumentRow(viewModel: MainViewModel, document: DocumentEntity) {
    ListItem(
        headlineContent = { Text(document.title) },
        supportingContent = {
            Text(listOfNotNull(document.category, document.expiryEpochDay?.let(::expiryLabel)).joinToString(" · "))
        },
        trailingContent = {
            TextButton(onClick = { viewModel.toggleFavourite(document) }) { Text(if (document.favourite) "★" else "☆") }
        },
        modifier = Modifier.clickable { viewModel.screen = Screen.Viewer(document.id) },
    )
    HorizontalDivider()
}

private fun expiryLabel(epochDay: Long): String {
    val days = epochDay - LocalDate.now().toEpochDay()
    return when {
        days < 0 -> "Expired"
        days == 0L -> "Expires today"
        days <= 30 -> "Expires in $days days"
        else -> "Valid till " + LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofPattern("d MMM yyyy"))
    }
}

/** Opens the app, or its Play Store page when it is not installed. */
private fun openApp(context: Context, packageName: String) {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName)
        ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$packageName"))
    context.startActivity(intent)
}
