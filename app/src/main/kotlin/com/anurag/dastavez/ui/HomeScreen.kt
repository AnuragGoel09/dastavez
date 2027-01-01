package com.anurag.dastavez.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.anurag.dastavez.core.classify.DocumentKinds
import com.anurag.dastavez.core.classify.Vehicle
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
        ScreenHeader(if (name.isBlank()) "Tuck" else "Hi, $name") { AddButton { viewModel.wantFor(null); add() } }
        SearchBox(viewModel)
        val overview = rememberLazyListState()
        if (viewModel.isSearching) key(viewModel.query, viewModel.homeFilter) { SearchResults(viewModel) } else Overview(viewModel, overview)
    }
}

@Composable
private fun Overview(viewModel: MainViewModel, list: LazyListState) {
    val documents = viewModel.papers
    val vehicles = viewModel.profile.vehicles
    val counts = documents.groupingBy { it.category }.eachCount()
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = listPadding) {
        if (vehicles.isNotEmpty()) item(key = "vehicles") { VehicleCarousel(viewModel, vehicles) }
        else if (!viewModel.noVehicle) item(key = "vehicles") { AddVehiclePanel(viewModel) }
        if (viewModel.profile.name.isBlank()) item(key = "name") { AddNamePanel(viewModel) }
        if (viewModel.offerNotifications) item(key = "notifications") { NotificationOffer(viewModel) }
        if (viewModel.offerModel) item(key = "recognition") { RecognitionOffer(viewModel) }
        if (viewModel.recognized.isNotEmpty()) item { AnswerCard(viewModel) }
        if (viewModel.aiReady) item(key = "ask") { AskCard { viewModel.screen = Screen.Ask } }
        item { Box(Modifier.height(10.dp)) }
        items(viewModel.categories.chunked(4)) { names -> // The counts match what each category lists.
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                names.forEach { name -> CategoryButton(name, counts[name] ?: 0, Modifier.weight(1f)) { viewModel.screen = Screen.Category(name) } }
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
private fun CategoryButton(name: String, count: Int, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box {
            CategoryIcon(name, 56.dp)
            if (count > 0) CountBadge(count, categoryStyle(name).color, Modifier.align(Alignment.TopEnd).offset(9.dp, (-7).dp))
        }
        Text(name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AddVehiclePanel(viewModel: MainViewModel) = Panel(Modifier.padding(bottom = 12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
    val color = MaterialTheme.colorScheme.onPrimaryContainer
    Text("Add your bike or car", style = MaterialTheme.typography.titleLarge, color = color)
    Text("Its RC, insurance and PUC are then one tap away, with a reminder before they run out.", color = color)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { viewModel.screen = Screen.VehicleEdit(null, Screen.Home) }) { Text("Add vehicle") }
        TextButton(onClick = viewModel::hasNoVehicle) { Text("I don’t have one") }
    }
}

@Composable
private fun AddNamePanel(viewModel: MainViewModel) = Panel(Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.primaryContainer) {
    Text("Add your name, so papers that carry it can be saved for you.", color = MaterialTheme.colorScheme.onPrimaryContainer)
    Button(onClick = { viewModel.screen = Screen.SettingsPage(SettingsGroup.YOU) }) { Text("Add my name") }
}

/** For people who left it off during setup, or who used Tuck before setup offered it. */
@Composable
private fun RecognitionOffer(viewModel: MainViewModel) = Panel(Modifier.padding(top = 12.dp)) {
    RecognitionPitch()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ viewModel.answerModelOffer(download = true) }, shape = MaterialTheme.shapes.small) { Text("Download") }
        TextButton(onClick = { viewModel.answerModelOffer(download = false) }) { Text("Not now") }
    }
}

@Composable
private fun CountBadge(count: Int, color: Color, modifier: Modifier) {
    Text(
        if (count > 999) "999+" else "$count", color = color, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), textAlign = TextAlign.Center,
        modifier = modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer).border(1.5.dp, color.copy(alpha = 0.3f), CircleShape)
            .widthIn(min = 22.dp).padding(horizontal = 6.dp, vertical = 3.dp).semantics { contentDescription = paperCount(count) },
    )
}

/** One card per vehicle, side by side. It opens on the one that was used last. */
@Composable
private fun VehicleCarousel(viewModel: MainViewModel, vehicles: List<Vehicle>) = key(vehicles.map { it.number }) {
    val pager = rememberPagerState(initialPage = vehicles.indexOfFirst { it.number == viewModel.lastVehicle }.coerceAtLeast(0)) { vehicles.size }
    LaunchedEffect(pager) {
        // Another vehicle may have been opened since this row was last on screen.
        val last = vehicles.indexOfFirst { it.number == viewModel.lastVehicle }
        if (last >= 0 && last != pager.currentPage) pager.scrollToPage(last)
        snapshotFlow { pager.settledPage }.collect { page -> vehicles.getOrNull(page)?.let { viewModel.rememberVehicle(it.number) } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalPager(
            pager, Modifier.beyondEdges(20.dp), pageSpacing = 12.dp, // The next card peeks in, which shows that there is more.
            contentPadding = PaddingValues(start = 20.dp, end = if (vehicles.size > 1) 48.dp else 20.dp),
        ) { page ->
            vehicles.getOrNull(page)?.let { vehicle ->
                VehicleCard(vehicle, viewModel.fill(Packs.forVehicle(vehicle))) {
                    viewModel.rememberVehicle(vehicle.number)
                    viewModel.screen = Screen.VehicleCheck(vehicle.number)
                }
            }
        }
        if (vehicles.size > 1) Row(
            Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Vehicle ${pager.currentPage + 1} of ${vehicles.size}" },
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            vehicles.indices.forEach { index ->
                val on = index == pager.currentPage
                val color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                Box(Modifier.size(if (on) 20.dp else 6.dp, 6.dp).clip(CircleShape).background(color))
            }
        }
    }
}

/** Lets one item of a padded list reach the edges of the screen. */
private fun Modifier.beyondEdges(edge: Dp) = layout { measurable, constraints ->
    val extra = edge.roundToPx()
    val width = constraints.maxWidth + 2 * extra
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}

@Composable
private fun VehicleCard(vehicle: Vehicle, slots: List<FilledSlot>, onClick: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    val colors = vehicleColors(vehicle.kind)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(colors)).clickable(onClick = onClick).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(vehicle.label, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                NumberPlate(vehicle.number)
            }
            Icon(categoryStyle(vehicle.kind).icon, null, Modifier.size(56.dp), tint = Color(0xFFAFC2FF))
        }
        Row {
            slots.forEach { SlotStatus(it, colors.first(), Modifier.weight(1f)) }
        }
    }
}

/** Green tick: ready. Amber: renew it. Plus: missing. */
@Composable
private fun SlotStatus(slot: FilledSlot, card: Color, modifier: Modifier) {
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
            Box(Modifier.align(Alignment.TopEnd).size(20.dp).clip(CircleShape).background(card).padding(2.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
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
    var showFilters by rememberSaveable { mutableStateOf(false) }
    val active = viewModel.homeFilter.isActive
    SearchField(viewModel.query, "Search your documents", viewModel::search) {
        IconButton(onClick = { showFilters = !showFilters }) {
            Icon(Icons.Outlined.FilterList, "Filters", tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (showFilters || active) {
        val filter = viewModel.homeFilter
        val papers = viewModel.papers
        val categories = remember(papers) { choicesOf(papers.map { it.category }) }
        val types = remember(papers, filter.category) {
            choicesOf(papers.filter { filter.category == null || it.category == filter.category }.map { viewModel.kindOf(it) })
        }
        FilterRow(filter, viewModel::changeFilter, categories, types, offerState = true)
    }
}

@Composable
private fun SearchResults(viewModel: MainViewModel) {
    val results = viewModel.searchResults
    LazyColumn(Modifier.fillMaxSize(), contentPadding = listPadding) {
        if (results.isNotEmpty()) item {
            Text(paperCount(results.size), Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(results, key = { it.id }) { document ->
            DocumentRow(viewModel, document, Screen.Home)
        }
        if (results.isEmpty()) item { EmptyMessage("Nothing found", "This looks through your saved papers only. Try another word, or fewer filters.") }
        if (viewModel.query.isNotBlank()) item {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (viewModel.waiting.isNotEmpty()) TextButton(
                    onClick = {
                        viewModel.clearFoundSearch()
                        viewModel.searchFound(viewModel.query)
                        viewModel.screen = Screen.Found
                    },
                ) { Text("Look in the files you have not saved") }
                if (viewModel.aiReady) {
                    TextButton(onClick = { viewModel.ask(viewModel.query); viewModel.screen = Screen.Ask }) { Text("Not here? Ask Tuck") }
                    Text(
                        "Your AI service reads the papers it needs to answer.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** Important papers first. Old question papers, admit cards and the like sit below. */
@Composable
fun CategoryScreen(viewModel: MainViewModel, screen: Screen.Category) {
    val add = rememberAddDocument(viewModel)
    val (key, other) = viewModel.papers.filter { it.category == screen.name }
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
            if (key.isEmpty() && other.isEmpty()) item {
                EmptyMessage(
                    "No ${screen.name.lowercase()} papers yet", "Add one, or let a phone scan find them for you.",
                    icon = categoryStyle(screen.name).icon, action = "Add a paper", onAction = { viewModel.wantFor(null); add() },
                )
            }
        }
    }
}
