package com.anurag.dastavez.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anurag.dastavez.data.DocumentEntity

private val listPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 96.dp)

@Composable
fun HomeScreen(viewModel: MainViewModel) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Dastavez")
        SearchBox(viewModel)
        if (viewModel.query.isNotBlank()) SearchResults(viewModel) else Overview(viewModel)
    }
}

@Composable
private fun Overview(viewModel: MainViewModel) {
    val context = LocalContext.current
    val documents = viewModel.documents
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
        item { TrafficPanel(context) }
        if (viewModel.recognized.isNotEmpty()) item { FoundPanel(viewModel) }
        documentSection(viewModel, "Needs attention", documents.filter(::expiresSoon).sortedBy { it.expiryEpochDay }, "expiring")
        documentSection(viewModel, "Starred", documents.filter { it.favourite }, "starred")
        item { SectionTitle("Categories") }
        items(viewModel.categories.chunked(2)) { pair ->
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { name ->
                    CategoryTile(name, documents.count { it.category == name }, Modifier.weight(1f)) {
                        viewModel.screen = Screen.Category(name)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        documentSection(viewModel, "Recently added", documents.sortedByDescending { it.addedAt }.take(5), "recent")
        if (documents.isEmpty()) item {
            EmptyMessage("No documents yet", "Tap Add, share a file to Dastavez, or let Phone scan find what you already have.")
        }
    }
}

private fun LazyListScope.documentSection(
    viewModel: MainViewModel, title: String, documents: List<DocumentEntity>, key: String,
) {
    if (documents.isEmpty()) return
    item { SectionTitle(title) }
    items(documents, key = { "$key-${it.id}" }) { document ->
        DocumentRow(document, { viewModel.screen = Screen.Viewer(document.id, Screen.Home) }, { viewModel.toggleFavourite(document) })
    }
}

@Composable
private fun SearchBox(viewModel: MainViewModel) {
    OutlinedTextField(
        value = viewModel.query,
        onValueChange = viewModel::search,
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
        placeholder = { Text("Search RC, rent, marksheet…") },
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = {
            if (viewModel.query.isNotEmpty()) IconButton(onClick = { viewModel.search("") }) { Icon(Icons.Outlined.Close, "Clear search") }
        },
        singleLine = true,
        shape = CircleShape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        ),
    )
}

@Composable
private fun SearchResults(viewModel: MainViewModel) {
    val results = viewModel.searchResults
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
        items(results, key = { it.id }) { document ->
            DocumentRow(document, { viewModel.screen = Screen.Viewer(document.id, Screen.Home) }, { viewModel.toggleFavourite(document) })
        }
        if (results.isEmpty()) item { EmptyMessage("Nothing found", "Try another word, such as the document type or category.") }
        if (viewModel.aiReady) item {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(onClick = { viewModel.askAi() }) { Text("Not here? Ask AI") }
                Text(
                    "Sends your question and document titles, not their contents.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Officially accepted for traffic checks, unlike a saved PDF. */
@Composable
private fun TrafficPanel(context: Context) {
    Panel(color = MaterialTheme.colorScheme.primaryContainer) {
        Text("At a traffic check", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
        Text(
            "Show your RC and licence in an official app. A saved PDF may not be accepted.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button({ openApp(context, "com.digilocker.android") }, Modifier.weight(1f).height(52.dp)) { Text("DigiLocker", maxLines = 1) }
            Button({ openApp(context, "com.nic.mparivahan") }, Modifier.weight(1f).height(52.dp)) { Text("mParivahan", maxLines = 1) }
        }
    }
}

@Composable
private fun FoundPanel(viewModel: MainViewModel) {
    val count = viewModel.recognized.size
    Panel(Modifier.padding(top = 12.dp)) {
        Text(if (count == 1) "1 document found on your phone" else "$count documents found on your phone", style = MaterialTheme.typography.titleMedium)
        FilledTonalButton(onClick = { viewModel.screen = Screen.Found }) { Text("Check and save") }
    }
}

@Composable
private fun CategoryTile(name: String, count: Int, modifier: Modifier, onClick: () -> Unit) {
    Card(modifier, shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CategoryIcon(name)
            Column {
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when (count) { 0 -> "Empty"; 1 -> "1 document"; else -> "$count documents" },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun CategoryScreen(viewModel: MainViewModel, screen: Screen.Category) {
    val documents = viewModel.documents.filter { it.category == screen.name }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(screen.name, onBack = { viewModel.screen = Screen.Home })
        LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
            items(documents, key = { it.id }) { document ->
                DocumentRow(document, { viewModel.screen = Screen.Viewer(document.id, screen) }, { viewModel.toggleFavourite(document) })
            }
            if (documents.isEmpty()) item { EmptyMessage("Nothing in ${screen.name} yet", "Tap Add to put a document here.") }
        }
    }
}

/** Opens the app, or its Play Store page when it is not installed. */
private fun openApp(context: Context, packageName: String) {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName)
        ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$packageName"))
    context.startActivity(intent)
}
