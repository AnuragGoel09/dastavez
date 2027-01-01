package com.anurag.dastavez.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anurag.dastavez.core.classify.Ownership
import com.anurag.dastavez.core.search.FileSearch
import com.anurag.dastavez.data.FoundFileEntity
import com.anurag.dastavez.data.name

@Composable
fun FoundScreen(viewModel: MainViewModel) {
    BackHandler(enabled = viewModel.isSearchingFound) { viewModel.clearFoundSearch() }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Phone scan")
        if (viewModel.waiting.isNotEmpty()) {
            val categories = remember(viewModel.waiting) { choicesOf(viewModel.waiting.map { it.category.ifBlank { FileSearch.NOT_SORTED } }) }
            val folders = remember(viewModel.waiting) { choicesOf(viewModel.waiting.map { folderOf(it) }).take(20) }
            val category = viewModel.foundFilter.category
            val types = remember(viewModel.waiting, category) {
                choicesOf(viewModel.waiting.filter { category == null || it.category == category }.map { it.type })
            }
            SearchField(viewModel.foundQuery, "File name, category or words inside", viewModel::searchFound)
            FilterRow(viewModel.foundFilter, viewModel::changeFoundFilter, categories, types, folders, offerMine = viewModel.profile.name.isNotBlank())
        }
        val overview = rememberLazyListState() // Kept here, so that a search in between does not lose the place.
        Box(Modifier.weight(1f)) {
            // Every new search starts at the top.
            if (viewModel.isSearchingFound) key(viewModel.foundQuery, viewModel.foundFilter, viewModel.foundGroup?.title) { FoundResults(viewModel) }
            else FoundOverview(viewModel, overview)
        }
        if (viewModel.selected.isNotEmpty()) SelectionBar(viewModel)
    }
}

private fun folderOf(file: FoundFileEntity) = file.path.substringBeforeLast('/').substringAfterLast('/')

@Composable
private fun FoundResults(viewModel: MainViewModel) {
    val results = viewModel.foundResults
    val paths = results.map { it.path }
    val group = viewModel.foundGroup
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        if (group != null) item(key = "group") {
            Panel(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                val color = MaterialTheme.colorScheme.onPrimaryContainer
                Text(group.title, style = MaterialTheme.typography.titleMedium, color = color)
                Text("All are selected. Untick the ones you want to keep, then tap Not needed.", style = MaterialTheme.typography.bodySmall, color = color)
            }
        }
        if (results.isNotEmpty()) item(key = "count") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (results.size == 1) "1 file" else "${results.size} files", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { viewModel.toggle(paths) }) { Text(if (viewModel.selected.containsAll(paths)) "Select none" else "Select all") }
            }
        }
        items(results, key = { it.path }) { file -> ResultRow(viewModel, file) }
        if (results.isEmpty()) item(key = "empty") {
            EmptyMessage("Nothing found", "This looks through files that are not saved yet. Try another word, or fewer filters.")
        }
    }
}

@Composable
private fun ResultRow(viewModel: MainViewModel, file: FoundFileEntity) {
    val known = file.category.isNotBlank()
    Row(
        Modifier.fillMaxWidth().clickable { viewModel.screen = Screen.Preview(file.path) }.padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Checkbox(file.path in viewModel.selected, { viewModel.toggle(listOf(file.path)) })
        CategoryIcon(file.category, 40.dp)
        Column(Modifier.weight(1f)) {
            Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${if (known) file.title else FileSearch.NOT_SORTED} · ${folderOf(file)}",
                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CleanUpCard(viewModel: MainViewModel) {
    val count = viewModel.lookalikes.sumOf { it.paths.size }
    SoftCard(Modifier.fillMaxWidth().padding(top = 14.dp), onClick = { viewModel.screen = Screen.CleanUp }) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconTile(Icons.Outlined.CleaningServices, MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text("Quick clean-up", style = MaterialTheme.typography.titleMedium)
                Text(
                    "$count files look alike. Answer them together.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
        }
    }
}

/** Groups of similar files. One answer settles a whole group, and it can be undone. */
@Composable
fun CleanUpScreen(viewModel: MainViewModel) {
    val groups = viewModel.lookalikes
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Quick clean-up", onBack = { viewModel.screen = Screen.Found })
        LazyColumn(
            Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (groups.isEmpty()) item { EmptyMessage("Nothing to clean up", "No groups of similar files are left.") }
            else item {
                Text(
                    "This only clears them from Tuck. The files stay on your phone. Papers with your name or vehicle number are never listed here.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(groups, key = { it.title }) { group ->
                Panel {
                    Text(group.title, style = MaterialTheme.typography.titleMedium)
                    Column {
                        group.paths.take(3).forEach { path ->
                            Text(
                                path.substringAfterLast('/'), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (group.paths.size > 3) Text(
                            "and ${group.paths.size - 3} more", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ viewModel.ignore(group.paths) }, shape = MaterialTheme.shapes.small) { Text("None needed (${group.paths.size})") }
                        FilledTonalButton({ viewModel.openGroup(group) }, shape = MaterialTheme.shapes.small) { Text("Look through") }
                    }
                }
            }
        }
    }
}

@Composable
private fun FoundOverview(viewModel: MainViewModel, list: LazyListState) {
    var showUnsure by rememberSaveable { mutableStateOf(false) }
    val groups = viewModel.recognized.groupBy { it.category }.toSortedMap()
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        item { if (viewModel.storageGranted) ScanPanel(viewModel) else AccessPanel(viewModel) }
        if (viewModel.autoSaved.isNotEmpty()) item { AutoSavedPanel(viewModel) }
        if (viewModel.offerNotifications) item { NotificationOffer(viewModel) }
        if (viewModel.lookalikes.isNotEmpty()) item { CleanUpCard(viewModel) }
        if (groups.isNotEmpty()) item {
            Text(
                if (viewModel.profile.isSet) "These still need your answer."
                else "Add your name in Settings, and clear matches will be saved for you.",
                Modifier.padding(top = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        groups.forEach { (category, files) ->
            item(key = "group-$category") { GroupHeader(viewModel, category, files) }
            items(files, key = { it.path }) { file ->
                val question = viewModel.question(file)
                if (viewModel.profile.isSet || file.alternative.isNotBlank()) QuestionCard(viewModel, file, question)
                else FoundRow(viewModel, file, selectable = true)
            }
        }
        if (viewModel.unsure.isNotEmpty()) {
            item(key = "unsure") {
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Not sure (${viewModel.unsure.size})", style = MaterialTheme.typography.titleMedium)
                        Text("Tap one to open it and choose where it goes.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { showUnsure = !showUnsure }) { Text(if (showUnsure) "Hide" else "Show") }
                }
            }
            if (showUnsure) {
                items(viewModel.unsure, key = { it.path }) { file -> FoundRow(viewModel, file, selectable = false) }
                item { TextButton(onClick = { viewModel.ignore(viewModel.unsure.map { it.path }) }) { Text("Ignore all of these") } }
            }
        }
        if (viewModel.storageGranted && viewModel.waiting.isEmpty() && viewModel.scanProgress == null && viewModel.lastScan > 0) {
            item { EmptyMessage("All caught up", "New documents will appear here when they arrive.") }
        }
    }
}

/** Opens Android's own page for access to all files. The app notices the answer when it is back on screen. */
@Composable
fun rememberFileAccess(viewModel: MainViewModel): () -> Unit {
    val context = LocalContext.current
    val oldPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.refreshAccess() }
    return {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")),
                )
            } catch (_: ActivityNotFoundException) {
                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            oldPermission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
}

/** Asked once, after a scan, when it is clear what the notifications would be about. */
@Composable
fun NotificationOffer(viewModel: MainViewModel) {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.notificationsAnswered() }
    Panel(Modifier.padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconTile(Icons.Outlined.Notifications, MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text("Get told in time?", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Before insurance or PUC runs out, and when a new paper arrives.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(shape = MaterialTheme.shapes.small, onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    viewModel.notificationsAnswered()
                }
            }) { Text("Yes, tell me") }
            TextButton(onClick = viewModel::notificationsAnswered) { Text("Not now") }
        }
    }
}

@Composable
private fun AccessPanel(viewModel: MainViewModel) {
    val allow = rememberFileAccess(viewModel)
    Panel {
        Text("Find the documents already on your phone", style = MaterialTheme.typography.titleMedium)
        Text(
            "Tuck can look through Downloads, WhatsApp and your other folders for papers such as your RC, marksheets and rent agreement. " +
                "It needs Android's access to all files for this.",
        )
        Text(
            if (viewModel.sortsWithAi) "Your files are only read, never moved or deleted. The start of their text goes to your AI service, with your name and ID numbers hidden."
            else "Your files are only read, never moved or deleted, and a scan sends nothing to AI.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = allow) { Text("Allow file access") }
    }
}

@Composable
private fun ScanPanel(viewModel: MainViewModel) {
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun allowNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    val progress = viewModel.scanProgress
    Panel {
        if (progress != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconTile(Icons.Outlined.PhoneAndroid, MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(if (progress.sorting) "Sorting what was found" else "Checking your files", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (progress.total == 0) "Looking for files…" else "${progress.done} of ${progress.total} done",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (progress.total > 0) {
                    Text("${progress.done * 100 / progress.total}%", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
            if (progress.total == 0) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress = { progress.done.toFloat() / progress.total }, modifier = Modifier.fillMaxWidth())
            Text("You can leave this screen. The scan continues where it stopped.", style = MaterialTheme.typography.bodySmall)
        } else {
            Text(
                if (viewModel.lastScan == 0L) "Ready to scan"
                else "Last checked ${DateUtils.getRelativeTimeSpanString(viewModel.lastScan, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)}",
                style = MaterialTheme.typography.titleMedium,
            )
            if (viewModel.scansPaused) {
                Text("Automatic scans are paused because the app closed several times. Tap below to try again.", color = MaterialTheme.colorScheme.error)
            }
            Button(onClick = viewModel::startScan) {
                Text(if (viewModel.lastScan == 0L) "Scan my phone" else "Scan again")
            }
        }
        SwitchRow("Save my papers for me", "Only when your name or vehicle number is on them.", viewModel.autoSave, viewModel::changeAutoSave)
        Text(viewModel.autoSaveStatus(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        SwitchRow("Watch for new files", "Tells you when a new document arrives.", viewModel.watching) {
            if (it) allowNotifications()
            viewModel.changeWatching(it)
        }
        SwitchRow("Include photos", "Slower. Finds photos of documents in your gallery.", viewModel.includePhotos, viewModel::changePhotos)
    }
}

@Composable
fun SwitchRow(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange)
    }
}

@Composable
private fun AutoSavedPanel(viewModel: MainViewModel) {
    val count = viewModel.autoSaved.size
    Panel(Modifier.padding(top = 14.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconTile(Icons.Outlined.Check, MaterialTheme.colorScheme.tertiary, 48.dp)
            Column(Modifier.weight(1f)) {
                val color = MaterialTheme.colorScheme.onTertiaryContainer
                Text(if (count == 1) "1 paper saved for you" else "$count papers saved for you", style = MaterialTheme.typography.titleMedium, color = color)
                Text("Your name or vehicle number was on them.", style = MaterialTheme.typography.bodySmall, color = color)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ viewModel.screen = Screen.AutoSaved }, shape = MaterialTheme.shapes.small) { Text("See them") }
            TextButton(onClick = viewModel::undoAutoSave) { Text("Undo") }
        }
    }
}

/** One doubtful paper, one question. Tap it to look at the file before deciding. */
@Composable
private fun QuestionCard(viewModel: MainViewModel, file: FoundFileEntity, question: Ownership?) {
    Panel(Modifier.padding(vertical = 5.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { viewModel.screen = Screen.Preview(file.path) }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PageThumbnail(file.path, file.category) { viewModel.thumbnail(file) }
            Column(Modifier.weight(1f)) {
                Text(if (isVehicleQuestion(question)) file.type else file.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    file.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(questionText(file, question), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
                NewCategory(viewModel, file)
            }
            Icon(Icons.Outlined.Visibility, "Open the file", tint = MaterialTheme.colorScheme.primary)
        }
        DecisionButtons(viewModel, file, question)
    }
}

/** A category is only added when the user saves the paper, so they should see it coming. */
@Composable
private fun NewCategory(viewModel: MainViewModel, file: FoundFileEntity) {
    val name = viewModel.newCategory(file) ?: return
    Text("New category: $name", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
}

private fun isVehicleQuestion(question: Ownership?) = question == Ownership.OTHER_VEHICLE || question == Ownership.NO_VEHICLE_NUMBER || question == Ownership.ONLY_VEHICLE_NAME

private fun questionText(file: FoundFileEntity, question: Ownership?): String = when {
    file.status == FoundFileEntity.UNSURE -> "The app does not know what this is."
    file.alternative.isNotBlank() -> "Is this ${file.type} or ${file.alternative}?"
    question == Ownership.OTHER_VEHICLE -> "Its vehicle number (${file.vehicleNumber?.let(::plateText)}) is not one of yours."
    question == Ownership.ONLY_VEHICLE_NAME -> "It names your ${file.category.lowercase()}, but has no number and not your name. Is it yours?"
    question == Ownership.NO_VEHICLE_NUMBER -> "No vehicle number was found on it. Which one is it for?"
    question == Ownership.MINE -> "It is yours, but the app is not certain what it is."
    else -> "Your name was not found on it."
}

/** The same answers in the list and under the opened file. */
@Composable
private fun DecisionButtons(viewModel: MainViewModel, file: FoundFileEntity, question: Ownership?) {
    val vehicles = viewModel.profile.vehicles
    val shape = MaterialTheme.shapes.small
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            file.status == FoundFileEntity.UNSURE -> Button({ viewModel.review(file) }, shape = shape) { Text("Choose category") }
            file.alternative.isNotBlank() -> listOf(file.type, file.alternative).forEach { type ->
                Button({ viewModel.settle(file, type) }, shape = shape) {
                    Icon(typeIcon(type), null, Modifier.padding(end = 8.dp).size(19.dp))
                    Text(type)
                }
            }
            isVehicleQuestion(question) && vehicles.isNotEmpty() -> vehicles.sortedByDescending { it.number == file.vehicleNumber }.forEach { vehicle ->
                Button({ viewModel.saveFor(file, vehicle) }, shape = shape) {
                    Icon(categoryStyle(vehicle.kind).icon, null, Modifier.padding(end = 8.dp).size(19.dp))
                    Text(shortName(vehicle, vehicles))
                }
            }
            else -> Button({ viewModel.saveFor(file, null) }, shape = shape) { Text(if (question == Ownership.MINE) "Save" else "It's mine") }
        }
        if (file.status != FoundFileEntity.UNSURE) FilledTonalButton({ viewModel.review(file) }, shape = shape) { Text("Change") }
        FilledTonalButton({ viewModel.ignore(listOf(file.path)) }, shape = shape) {
            Text(if (file.status == FoundFileEntity.UNSURE) "Not needed" else "Not mine")
        }
    }
}

/** The whole file, with the question right below it. Closes by itself once the question is settled. */
@Composable
fun PreviewScreen(viewModel: MainViewModel, screen: Screen.Preview) {
    val file = viewModel.foundFile(screen.path)
    LaunchedEffect(file == null, viewModel.waitingLoaded) { if (file == null && viewModel.waitingLoaded) viewModel.screen = Screen.Found }
    if (file == null) return
    val question = viewModel.question(file)
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(file.name, onBack = { viewModel.screen = Screen.Found })
        val full by produceState(file, file.path) { value = viewModel.complete(file) }
        DocumentPages(viewModel, viewModel.source(full), Modifier.weight(1f))
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 12.dp) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(20.dp, 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(questionText(file, question), style = MaterialTheme.typography.titleMedium)
                NewCategory(viewModel, file)
                DecisionButtons(viewModel, file, question)
            }
        }
    }
}

@Composable
private fun GroupHeader(viewModel: MainViewModel, category: String, files: List<FoundFileEntity>) {
    val paths = files.map { it.path }
    Row(
        Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CategoryIcon(category, 36.dp)
        Column(Modifier.weight(1f)) {
            Text("$category (${files.size})", style = MaterialTheme.typography.titleMedium)
            files.firstOrNull()?.let { NewCategory(viewModel, it) }
        }
        if (!viewModel.profile.isSet) TextButton(onClick = { viewModel.toggle(paths) }) { Text(if (viewModel.selected.containsAll(paths)) "Clear" else "Select all") }
    }
}

@Composable
private fun FoundRow(viewModel: MainViewModel, file: FoundFileEntity, selectable: Boolean) {
    Row(
        Modifier.fillMaxWidth().clickable { viewModel.screen = Screen.Preview(file.path) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selectable) Checkbox(file.path in viewModel.selected, { viewModel.toggle(listOf(file.path)) })
        Column(Modifier.weight(1f)) {
            Text(if (selectable) file.title else file.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (selectable) file.name else file.path.substringBeforeLast('/').substringAfterLast('/'),
                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = { viewModel.ignore(listOf(file.path)) }) { Text("Ignore") }
    }
}

@Composable
private fun SelectionBar(viewModel: MainViewModel) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val count = viewModel.selected.size
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(16.dp, 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton({ viewModel.ignore(viewModel.selected.toList()) }, Modifier.weight(1f)) { Text("Not needed ($count)", maxLines = 1) }
            Button({ if (viewModel.selectionNeedsCategory) choosing = true else viewModel.saveSelected() }, Modifier.weight(1f)) { Text("Save ($count)", maxLines = 1) }
        }
    }
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text("Where should they go?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("For files that Tuck did not recognize. The others keep their own category.", Modifier.padding(bottom = 8.dp))
                viewModel.categories.forEach { category ->
                    Row(
                        Modifier.fillMaxWidth().clickable { choosing = false; viewModel.saveSelected(category) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        CategoryIcon(category, 36.dp)
                        Text(category, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { choosing = false }) { Text("Cancel") } },
    )
}
