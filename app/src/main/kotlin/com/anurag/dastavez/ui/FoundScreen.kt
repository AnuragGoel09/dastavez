package com.anurag.dastavez.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.PhoneAndroid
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anurag.dastavez.core.classify.Ownership
import com.anurag.dastavez.data.FoundFileEntity
import com.anurag.dastavez.data.name

@Composable
fun FoundScreen(viewModel: MainViewModel) {
    var showUnsure by rememberSaveable { mutableStateOf(false) }
    val groups = viewModel.recognized.groupBy { it.category }.toSortedMap()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Phone scan")
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            item { if (viewModel.storageGranted) ScanPanel(viewModel) else AccessPanel(viewModel) }
            if (viewModel.autoSaved.isNotEmpty()) item { AutoSavedPanel(viewModel) }
            if (groups.isNotEmpty()) item {
                Text(
                    if (viewModel.profile.isSet) "These still need your answer."
                    else "Add your name and vehicle number in Settings, and clear matches will be saved for you.",
                    Modifier.padding(top = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            groups.forEach { (category, files) ->
                item(key = "group-$category") { GroupHeader(viewModel, category, files) }
                items(files, key = { it.path }) { file ->
                    val question = viewModel.question(file)
                    val askVehicle = question == Ownership.OTHER_VEHICLE || question == Ownership.NO_VEHICLE_NUMBER
                    if (viewModel.profile.isSet && question != Ownership.MINE) QuestionCard(viewModel, file, question, askVehicle)
                    else FoundRow(viewModel, file, selectable = true)
                }
            }
            if (viewModel.unsure.isNotEmpty()) {
                item(key = "unsure") {
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Not sure (${viewModel.unsure.size})", style = MaterialTheme.typography.titleMedium)
                            Text("Tap one to choose where it goes.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        if (viewModel.selected.isNotEmpty()) SelectionBar(viewModel)
    }
}

@Composable
private fun AccessPanel(viewModel: MainViewModel) {
    val context = LocalContext.current
    val oldPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.refreshAccess() }
    Panel {
        Text("Find the documents already on your phone", style = MaterialTheme.typography.titleMedium)
        Text(
            "Dastavez can look through Downloads, WhatsApp and your other folders for papers such as your RC, marksheets and rent agreement. " +
                "It needs Android's access to all files for this.",
        )
        Text(
            "Your files are only read, never moved or deleted, and a scan sends nothing to AI.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = {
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
        }) { Text("Allow file access") }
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
                    Text("Checking your files", style = MaterialTheme.typography.titleMedium)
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
            Button(onClick = { allowNotifications(); viewModel.startScan() }) {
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

/** One doubtful paper, one question. */
@Composable
private fun QuestionCard(viewModel: MainViewModel, file: FoundFileEntity, question: Ownership?, askVehicle: Boolean) {
    val vehicles = viewModel.profile.vehicles
    Panel(Modifier.padding(vertical = 5.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { viewModel.review(file) }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PageThumbnail(file.path, file.category) { viewModel.thumbnail(file) }
            Column(Modifier.weight(1f)) {
                Text(if (askVehicle) file.type else file.title, style = MaterialTheme.typography.titleMedium)
                Text(file.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    when (question) {
                        Ownership.OTHER_VEHICLE -> "Its vehicle number (${file.vehicleNumber?.let(::plateText)}) is not one of yours."
                        Ownership.NO_VEHICLE_NUMBER -> "No vehicle number was found on it. Which one is it for?"
                        else -> "Your name was not found on it."
                    },
                    Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (askVehicle && vehicles.isNotEmpty()) {
                vehicles.forEach { vehicle ->
                    val twins = vehicles.count { it.kind == vehicle.kind } > 1
                    Button({ viewModel.saveFor(file, vehicle) }, shape = MaterialTheme.shapes.small) {
                        Icon(categoryStyle(vehicle.kind).icon, null, Modifier.padding(end = 8.dp).size(19.dp))
                        Text(if (twins) "${vehicle.kind} ${vehicle.number.takeLast(4)}" else vehicle.kind)
                    }
                }
            } else {
                Button({ viewModel.saveFor(file, null) }, shape = MaterialTheme.shapes.small) { Text("It's mine") }
            }
            FilledTonalButton({ viewModel.ignore(listOf(file.path)) }, shape = MaterialTheme.shapes.small) { Text("Not mine") }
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
        Text("$category (${files.size})", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        if (!viewModel.profile.isSet) TextButton(onClick = { viewModel.toggle(paths) }) { Text(if (viewModel.selected.containsAll(paths)) "Clear" else "Select all") }
    }
}

@Composable
private fun FoundRow(viewModel: MainViewModel, file: FoundFileEntity, selectable: Boolean) {
    Row(
        Modifier.fillMaxWidth().clickable { viewModel.review(file) }.padding(vertical = 6.dp),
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
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(16.dp, 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton({ viewModel.ignore(viewModel.selected.toList()) }, Modifier.weight(1f)) { Text("Ignore") }
            Button({ viewModel.saveSelected() }, Modifier.weight(1f)) { Text("Save ${viewModel.selected.size}") }
        }
    }
}
