package com.anurag.dastavez.ui

import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.anurag.dastavez.core.ai.AiConfig
import com.anurag.dastavez.data.AiSettings
import com.anurag.dastavez.data.DocumentDraft
import com.anurag.dastavez.data.DocumentEntity
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlinx.coroutines.launch

/** Nothing is saved, and no category is created, until the user confirms here. */
@Composable
fun ReviewScreen(viewModel: MainViewModel, draft: DocumentDraft) {
    val suggestion = draft.suggestion
    var title by remember(draft) { mutableStateOf(suggestion?.title ?: draft.file.originalName.substringBeforeLast('.')) }
    var category by remember(draft) { mutableStateOf(suggestion?.category.orEmpty()) }
    var expiry by remember(draft) { mutableStateOf(suggestion?.expiry?.toString().orEmpty()) }
    val expiryDate = try { LocalDate.parse(expiry) } catch (_: DateTimeParseException) { null }
    val expiryValid = expiry.isBlank() || expiryDate != null
    val isNew = category.isNotBlank() && viewModel.categories.none { it.equals(category.trim(), ignoreCase = true) }
    BackHandler { viewModel.discardDraft() }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Check the details", style = MaterialTheme.typography.headlineSmall)
        Text(
            when {
                suggestion == null -> "This document was not recognized. Choose or type a category."
                else -> "Suggested by ${if (suggestion.source.name == "AI") "AI" else "the app"}. Change anything that looks wrong."
            },
        )
        draft.warning?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("Title") })
        OutlinedTextField(
            value = category,
            onValueChange = { category = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Category") },
            supportingText = { if (isNew) Text("New category \"${category.trim()}\" will be created.") },
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(viewModel.categories) { name ->
                FilterChip(selected = category == name, onClick = { category = name }, label = { Text(name) })
            }
        }
        OutlinedTextField(
            value = expiry,
            onValueChange = { expiry = it.trim() },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Expiry date (optional)") },
            placeholder = { Text("YYYY-MM-DD") },
            isError = !expiryValid,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    // Keep the existing spelling, so "bike" does not become a second category.
                    val name = viewModel.categories.firstOrNull { it.equals(category.trim(), ignoreCase = true) } ?: category
                    viewModel.saveDraft(title, name, expiryDate)
                },
                enabled = title.isNotBlank() && category.isNotBlank() && expiryValid && viewModel.busy == null,
            ) { Text("Save") }
            OutlinedButton(onClick = viewModel::discardDraft, enabled = viewModel.busy == null) { Text("Don't save") }
        }
    }
}

@Composable
fun ViewerScreen(viewModel: MainViewModel, document: DocumentEntity) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    val count by produceState(0, document.id) {
        value = try { viewModel.pageCount(document) } catch (e: IOException) {
            viewModel.showMessage(e.message ?: "Could not open the document.")
            0
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { viewModel.screen = Screen.Home }) { Text("Back") }
            Text(document.title, Modifier.weight(1f), maxLines = 1)
            TextButton(onClick = {
                scope.launch {
                    try {
                        val send = Intent(Intent.ACTION_SEND)
                            .setType(document.mimeType)
                            .putExtra(Intent.EXTRA_STREAM, viewModel.shareUri(document))
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        context.startActivity(Intent.createChooser(send, "Share document"))
                    } catch (e: IOException) {
                        viewModel.showMessage("Could not share the document.")
                    }
                }
            }) { Text("Share") }
            TextButton(onClick = { confirmDelete = true }) { Text("Delete") }
        }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(count) { index ->
                val bitmap by produceState<Bitmap?>(null, document.id, index) {
                    value = try { viewModel.page(document, index) } catch (_: IOException) { null }
                }
                bitmap?.let {
                    Image(it.asImageBitmap(), "Page ${index + 1}", Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                } ?: Text("Loading page ${index + 1}…", Modifier.padding(48.dp))
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete \"${document.title}\"?") },
            text = { Text("The copy in Dastavez is removed for good. The original file is not touched.") },
            confirmButton = { TextButton(onClick = { viewModel.delete(document) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    var id by remember { mutableStateOf(viewModel.activeProviderId) }
    var config by remember(id) { mutableStateOf(viewModel.config(id)) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = { viewModel.screen = Screen.Home }) { Text("Back") }
        Text("AI provider", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Optional. When on, text from documents the app does not recognize is sent to this provider. " +
                "Recognized documents and documents with ID wording or numbers stay on your phone. " +
                "Names and addresses are not hidden, so check the provider's privacy terms.",
        )
        ProviderOption("Off", id == AiSettings.OFF) { id = AiSettings.OFF }
        viewModel.providers.forEach { factory -> ProviderOption(factory.displayName, id == factory.id) { id = factory.id } }

        if (id != AiSettings.OFF) {
            OutlinedTextField(
                value = config.apiKey,
                onValueChange = { config = config.copy(apiKey = it) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
            OutlinedTextField(config.model, { config = config.copy(model = it) }, Modifier.fillMaxWidth(), label = { Text("Model") }, singleLine = true)
            OutlinedTextField(config.baseUrl, { config = config.copy(baseUrl = it) }, Modifier.fillMaxWidth(), label = { Text("Address") }, singleLine = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { viewModel.saveAi(id, config) }) { Text("Save") }
            if (id != AiSettings.OFF) {
                OutlinedButton(onClick = { viewModel.testAi(id, config.trimmed()) }, enabled = viewModel.busy == null) { Text("Test connection") }
            }
        }
    }
}

private fun AiConfig.trimmed() = AiConfig(apiKey.trim(), model.trim(), baseUrl.trim())

@Composable
private fun ProviderOption(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onSelect).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label)
    }
}
