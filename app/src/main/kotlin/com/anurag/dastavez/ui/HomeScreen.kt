package com.anurag.dastavez.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anurag.dastavez.core.classify.DocumentKinds
import com.anurag.dastavez.core.packs.FilledSlot
import com.anurag.dastavez.core.packs.Pack
import com.anurag.dastavez.core.packs.Packs
import com.anurag.dastavez.data.DocumentEntity
import com.anurag.dastavez.data.FileTypes

private val listPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp)

/** Opens the file picker. The chosen files go through the review screen. */
@Composable
fun rememberAddDocument(viewModel: MainViewModel): () -> Unit {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { viewModel.import(it) }
    return { picker.launch(FileTypes.pickerTypes) }
}

@Composable
private fun AddButton(onClick: () -> Unit) =
    RoundButton(Icons.Outlined.Add, "Add document", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary, onClick)

@Composable
fun HomeScreen(viewModel: MainViewModel) {
    val add = rememberAddDocument(viewModel)
    Column(Modifier.fillMaxSize()) {
        val name = viewModel.profile.name.substringBefore(' ')
        ScreenHeader(if (name.isBlank()) "Dastavez" else "Hi, $name") { AddButton { viewModel.wantFor(null); add() } }
        SearchBox(viewModel)
        if (viewModel.query.isNotBlank()) SearchResults(viewModel) else Overview(viewModel)
    }
}

@Composable
private fun Overview(viewModel: MainViewModel) {
    val documents = viewModel.documents
    val vehicles = viewModel.profile.vehicles
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
        if (vehicles.isEmpty()) item { SetupPanel(viewModel) }
        items(vehicles, key = { it.number }) { vehicle ->
            val pack = Packs.forVehicle(vehicle)
            VehicleCard(pack, viewModel.fill(pack)) { viewModel.screen = Screen.VehicleCheck(vehicle.number) }
        }
        if (viewModel.recognized.isNotEmpty()) item { AnswerCard(viewModel) }
        item { Box(Modifier.height(10.dp)) }
        items(viewModel.categories.chunked(4)) { names ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                names.forEach { name -> CategoryButton(name, Modifier.weight(1f)) { viewModel.screen = Screen.Category(name) } }
                repeat(4 - names.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        item { SectionTitle("Ready packs") }
        items(Packs.everyday.chunked(2)) { pair ->
            Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { pack -> PackTile(pack, viewModel.fill(pack), Modifier.weight(1f)) { viewModel.screen = Screen.PackDetails(pack.id) } }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        documentSection(viewModel, "Expired or expiring", documents.filter(::expiresSoon).sortedBy { it.expiryEpochDay }, "expiring")
        documentSection(viewModel, "Starred", documents.filter { it.favourite }, "starred")
        documentSection(viewModel, "Recently added", documents.sortedByDescending { it.addedAt }.take(5), "recent")
    }
}

@Composable
private fun AnswerCard(viewModel: MainViewModel) {
    val count = viewModel.recognized.size
    SoftCard(Modifier.fillMaxWidth().padding(top = 12.dp), onClick = { viewModel.screen = Screen.Found }) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconTile(Icons.Outlined.DocumentScanner, MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(if (count == 1) "1 paper to check" else "$count papers to check", style = MaterialTheme.typography.titleMedium)
                Text("Found on your phone", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
private fun CategoryButton(name: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CategoryIcon(name, 56.dp)
        Text(name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SetupPanel(viewModel: MainViewModel) {
    Panel(color = MaterialTheme.colorScheme.primaryContainer) {
        Text("Tell Dastavez what is yours", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
        Text(
            "Add your name and your bike or car number. Your papers are then saved for you, and bike and car papers stay apart.",
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Button(onClick = { viewModel.screen = Screen.Settings }) { Text("Add my details") }
    }
}

@Composable
private fun VehicleCard(pack: Pack, slots: List<FilledSlot>, onClick: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier.fillMaxWidth().padding(bottom = 12.dp).shadow(10.dp, shape, ambientColor = Navy, spotColor = Navy).clip(shape)
            .background(Brush.linearGradient(listOf(Navy, NavyLight))).clickable(onClick = onClick).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(pack.name, style = MaterialTheme.typography.titleLarge, color = Color.White)
                pack.vehicle?.let { NumberPlate(it.number) }
            }
            Icon(categoryStyle(pack.vehicle?.kind.orEmpty()).icon, null, Modifier.size(56.dp), tint = Color(0xFFAFC2FF))
        }
        Row {
            slots.forEach { SlotStatus(it, Modifier.weight(1f)) }
        }
    }
}

/** Green tick: ready. Amber: renew it. Plus: missing. */
@Composable
private fun SlotStatus(slot: FilledSlot, modifier: Modifier) {
    val renew = slot.expired || slot.expiresSoon
    val (color, mark, meaning) = when {
        slot.document == null -> Triple(Color(0xFFC9D3F0), Icons.Outlined.Add, "missing")
        renew -> Triple(Signal, Icons.Outlined.PriorityHigh, "needs renewal")
        else -> Triple(Ready, Icons.Outlined.Check, "ready")
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
                Icon(typeIcon(slot.slot.name), null, Modifier.size(23.dp), tint = Color.White)
            }
            Box(Modifier.align(Alignment.TopEnd).size(20.dp).clip(CircleShape).background(Navy).padding(2.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
                Icon(mark, "${slot.slot.name} $meaning", Modifier.size(12.dp), tint = Navy)
            }
        }
        Text(slot.slot.name, style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 1)
    }
}

@Composable
private fun PackTile(pack: Pack, slots: List<FilledSlot>, modifier: Modifier, onClick: () -> Unit) {
    val needed = slots.filter { !it.slot.optional }
    val ready = needed.count { it.document != null }
    val style = categoryStyle(when (pack.id) { "job" -> "Work"; "admission" -> "Education"; else -> "House" })
    SoftCard(modifier, onClick) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconTile(style.icon, style.color, 40.dp)
                ProgressRing(ready.toFloat() / needed.size, style.color)
            }
            Column {
                Text(pack.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (ready == needed.size) "All ready" else "$ready of ${needed.size} ready",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun LazyListScope.documentSection(viewModel: MainViewModel, title: String, documents: List<DocumentEntity>, key: String) {
    if (documents.isEmpty()) return
    item { SectionTitle(title) }
    items(documents, key = { "$key-${it.id}" }) { document ->
        DocumentRow(viewModel, document, Screen.Home)
    }
}

@Composable
private fun SearchBox(viewModel: MainViewModel) {
    OutlinedTextField(
        value = viewModel.query,
        onValueChange = viewModel::search,
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 14.dp),
        placeholder = { Text("Search your documents") },
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = {
            if (viewModel.query.isNotEmpty()) IconButton(onClick = { viewModel.search("") }) { Icon(Icons.Outlined.Close, "Clear search") }
        },
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedBorderColor = Color.Transparent,
        ),
    )
}

@Composable
private fun SearchResults(viewModel: MainViewModel) {
    val results = viewModel.searchResults
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
        items(results, key = { it.id }) { document ->
            DocumentRow(viewModel, document, Screen.Home)
        }
        if (results.isEmpty()) item { EmptyMessage("Nothing found", "Search covers saved documents only. Try another word, such as the document type.") }
        if (viewModel.aiReady) item {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(onClick = { viewModel.askAi() }) { Text("Not here? Ask AI") }
                Text(
                    "Sends your question and document titles, not their contents.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Important papers first. Old question papers, admit cards and the like sit below. */
@Composable
fun CategoryScreen(viewModel: MainViewModel, screen: Screen.Category) {
    val add = rememberAddDocument(viewModel)
    val (key, other) = viewModel.documents.filter { it.category == screen.name }
        .partition { it.favourite || viewModel.kindOf(it) in DocumentKinds.key }
    val order = DocumentKinds.choices
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(screen.name, onBack = { viewModel.screen = Screen.Home }) { AddButton { viewModel.wantFor(null); add() } }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
            if (key.isNotEmpty()) item { SectionTitle("Key documents") }
            items(key.sortedBy { order.indexOf(viewModel.kindOf(it)).let { at -> if (at < 0) Int.MAX_VALUE else at } }, key = { it.id }) { document ->
                DocumentRow(viewModel, document, screen, facts = viewModel.factsOf(document))
            }
            other.groupBy { viewModel.kindOf(it).ifBlank { "Other papers" } }.toSortedMap().forEach { (kind, documents) ->
                item(key = "kind-$kind") { SectionTitle("$kind (${documents.size})") }
                items(documents, key = { it.id }) { document ->
                    DocumentRow(viewModel, document, screen)
                }
            }
            if (key.isEmpty() && other.isEmpty()) item { EmptyMessage("Nothing in ${screen.name} yet", "Tap + to put a document here.") }
        }
    }
}
