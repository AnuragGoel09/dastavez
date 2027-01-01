package com.anurag.dastavez.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.anurag.dastavez.core.classify.Classification
import com.anurag.dastavez.core.classify.DocumentKinds
import com.anurag.dastavez.core.classify.RuleBasedClassifier
import com.anurag.dastavez.core.stacks.Stack
import com.anurag.dastavez.data.DocumentDraft
import com.anurag.dastavez.data.DocumentEntity
import com.anurag.dastavez.data.FileTypes
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

/** Nothing is saved, and no category is created, until the user confirms here. */
@Composable
fun ReviewScreen(viewModel: MainViewModel, draft: DocumentDraft) {
    val suggestion = draft.suggestion
    var showFile by remember(draft.file.storedName) { mutableStateOf(false) }
    BackHandler { if (showFile) showFile = false else viewModel.discardDraft() }
    Box(Modifier.fillMaxSize()) {
        ReviewForm(viewModel, draft, suggestion) { showFile = true }
        // Drawn on top of the form, so what the user typed is kept.
        if (showFile) Surface(Modifier.fillMaxSize()) {
            Column {
                ScreenHeader(draft.file.originalName, onBack = { showFile = false })
                DocumentPages(viewModel, viewModel.source(draft), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ReviewForm(viewModel: MainViewModel, draft: DocumentDraft, suggestion: Classification?, onOpenFile: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Check the details", onBack = viewModel::discardDraft)
        DetailsForm(
            formKey = draft,
            title = suggestion?.title ?: viewModel.wantedType ?: draft.file.originalName.substringBeforeLast('.'),
            category = suggestion?.category ?: viewModel.wantedCategory.orEmpty(),
            type = suggestion?.type ?: viewModel.wantedType.orEmpty(),
            expiry = suggestion?.expiry,
            vehicleNumber = suggestion?.vehicleNumber ?: viewModel.wantedVehicle,
            viewModel = viewModel,
            onSave = viewModel::saveDraft,
        ) {
            SoftCard(Modifier.fillMaxWidth(), onClick = onOpenFile) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    PageThumbnail(draft.file.storedName, suggestion?.category.orEmpty()) { viewModel.thumbnail(draft) }
                    Column(Modifier.weight(1f)) {
                        Text("Open the file", style = MaterialTheme.typography.titleMedium)
                        Text(
                            draft.file.originalName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.Outlined.Visibility, null, tint = MaterialTheme.colorScheme.primary)
                }
            }
            Text(
                when {
                    suggestion == null -> "This document was not recognized. Choose where it belongs."
                    draft.alternative != null -> "This could also be: ${draft.alternative.title}. Please check."
                    suggestion.source == Classification.Source.AI || (suggestion.source == Classification.Source.MODEL && viewModel.sortsWithAi) -> "Suggested by AI. Change anything that looks wrong."
                    else -> "Recognized on your phone. Change anything that looks wrong."
                },
            )
            draft.warning?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (viewModel.canAskAi(draft)) {
                OutlinedButton(onClick = viewModel::suggestWithAi) { Text("Suggest with AI") }
                Text(
                    "This sends the document's text to your AI provider.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun EditScreen(viewModel: MainViewModel, document: DocumentEntity, screen: Screen.Edit) {
    val back = Screen.Viewer(document.id, screen.from)
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Edit details", onBack = { viewModel.screen = back })
        DetailsForm(
            formKey = document.id,
            title = document.title,
            category = document.category,
            type = viewModel.kindOf(document),
            expiry = document.expiryEpochDay?.let(LocalDate::ofEpochDay),
            vehicleNumber = document.vehicleNumber,
            viewModel = viewModel,
            onSave = { title, category, type, expiry, number ->
                val changed = document.copy(
                    title = title, category = category, type = type, expiryEpochDay = expiry?.toEpochDay(), vehicleNumber = number,
                )
                viewModel.update(changed) { viewModel.screen = back }
            },
        )
    }
}

@Composable
private fun DetailsForm(
    formKey: Any,
    title: String,
    category: String,
    type: String,
    expiry: LocalDate?,
    vehicleNumber: String?,
    viewModel: MainViewModel,
    onSave: (String, String, String, LocalDate?, String?) -> Unit,
    intro: @Composable () -> Unit = {},
) {
    val categories = viewModel.categories
    var typeText by remember(formKey) { mutableStateOf(type) }
    var number by remember(formKey) { mutableStateOf(vehicleNumber) }
    val vehicles = viewModel.profile.vehicles
    val isVehicle = typeText in RuleBasedClassifier.vehicleTypes
    var titleText by remember(formKey) { mutableStateOf(title) }
    var categoryText by remember(formKey) { mutableStateOf(category) }
    var expiryDate by remember(formKey) { mutableStateOf(expiry) }
    // Keep the existing spelling, so "bike" does not become a second category.
    val known = categories.firstOrNull { it.equals(categoryText.trim(), ignoreCase = true) }

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        intro()
        OutlinedTextField(titleText, { titleText = it }, Modifier.fillMaxWidth(), label = { Text("Title") }, singleLine = true)
        Text("What is it?", style = MaterialTheme.typography.titleMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val choices = if (typeText.isBlank()) DocumentKinds.choices else (listOf(typeText) + DocumentKinds.choices).distinct()
            items(choices) { name -> FilterChip(typeText == name, { typeText = if (typeText == name) "" else name }, { Text(name) }) }
        }
        if (isVehicle && vehicles.isNotEmpty()) {
            Text("Which vehicle?", style = MaterialTheme.typography.titleMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(vehicles) { vehicle ->
                    FilterChip(
                        selected = number == vehicle.number,
                        onClick = { number = vehicle.number; categoryText = vehicle.kind },
                        label = { Text("${vehicle.label} ${plateText(vehicle.number)}") },
                    )
                }
            }
            if (vehicles.none { it.number == number }) {
                Text("Choose one, or it will not appear in a bike or car check.", color = MaterialTheme.colorScheme.error)
            }
        }
        OutlinedTextField(
            value = categoryText,
            onValueChange = { categoryText = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Category") },
            singleLine = true,
            supportingText = { if (categoryText.isNotBlank() && known == null) Text("Creates a new category: ${categoryText.trim()}") },
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(categories) { name -> FilterChip(known == name, { categoryText = name }, { Text(name) }) }
        }
        ExpiryField(expiryDate) { expiryDate = it }
        Button(
            onClick = { onSave(titleText.trim(), known ?: categoryText.trim(), typeText, expiryDate, if (isVehicle) number else null) },
            enabled = titleText.isNotBlank() && categoryText.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExpiryField(date: LocalDate?, onChange: (LocalDate?) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    SoftCard(Modifier.fillMaxWidth(), onClick = { choosing = true }) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconTile(Icons.Outlined.CalendarMonth, MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(date?.format(DateTimeFormatter.ofPattern("d MMMM yyyy")) ?: "Add an expiry date", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (date == null) "Optional" else "Reminders come 30, 7 and 1 days before",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (date != null) IconButton(onClick = { onChange(null) }) { Icon(Icons.Outlined.Close, "Remove the date") }
        }
    }
    if (choosing) {
        // The calendar counts in milliseconds from the start of 1970, in UTC.
        val state = rememberDatePickerState(initialSelectedDateMillis = (date ?: LocalDate.now()).toEpochDay() * DAY)
        DatePickerDialog(
            onDismissRequest = { choosing = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onChange(LocalDate.ofEpochDay(Math.floorDiv(it, DAY))) }
                    choosing = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { choosing = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}

private const val DAY = 86_400_000L

@Composable
fun ViewerScreen(viewModel: MainViewModel, document: DocumentEntity, screen: Screen.Viewer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(document.title, onBack = { viewModel.screen = screen.from }) {
            IconButton(onClick = { scope.launch { shareDocuments(context, viewModel, listOf(document)) } }) { Icon(Icons.Outlined.Share, "Share") }
            IconButton(onClick = { viewModel.screen = Screen.Edit(document.id, screen.from) }) { Icon(Icons.Outlined.Edit, "Edit details") }
            IconButton(onClick = { viewModel.delete(document, screen.from) }) { Icon(Icons.Outlined.Delete, "Delete") }
        }
        Row(
            Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CategoryIcon(document.category, 32.dp)
            Text(
                listOfNotNull(
                    document.category, viewModel.factsOf(document).ifBlank { null }, document.expiryEpochDay?.let(::expiryLabel),
                ).joinToString(" · "),
                color = if (expiresSoon(document)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val stack = viewModel.stackOf(document)
        DocumentPages(viewModel, viewModel.source(document), Modifier.fillMaxSize()) {
            if (stack != null) CopiesPanel(viewModel, document, stack, screen)
        }
    }
}

/** The same paper in other files, and earlier versions of it. */
@Composable
private fun CopiesPanel(viewModel: MainViewModel, document: DocumentEntity, stack: Stack, screen: Screen.Viewer) {
    var open by remember(document.id) { mutableStateOf(false) }
    Panel {
        Row(Modifier.fillMaxWidth().clickable { open = !open }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(Icons.Outlined.ContentCopy, MaterialTheme.colorScheme.primary, 40.dp)
            Column(Modifier.weight(1f)) {
                Text(stackLabel(stack).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleMedium)
                Text("Packs and sharing use the main copy.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (open) "Hide" else "Show")
        }
        if (open) stack.all.mapNotNull(viewModel::document).forEach { copy ->
            val role = when (copy.id) {
                stack.main -> "Main copy"
                in stack.older -> "Older version"
                else -> "Copy"
            }
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { viewModel.screen = Screen.Viewer(copy.id, screen.from) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PageThumbnail(copy.id, copy.category) { viewModel.thumbnail(copy) }
                Column(Modifier.weight(1f)) {
                    Text(if (copy.id == document.id) "$role (open now)" else role, style = MaterialTheme.typography.titleSmall)
                    val details = listOfNotNull(
                        copy.storedName.substringAfterLast('.').uppercase(), Formatter.formatShortFileSize(LocalContext.current, viewModel.sizeOf(copy)),
                        copy.expiryEpochDay?.let(::expiryLabel),
                    )
                    Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (open) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (document.id in stack.copies) Button(onClick = { viewModel.makeMain(document) }) { Text("Use as main") }
            OutlinedButton(onClick = { viewModel.separate(document) }) { Text("Not a copy") }
        }
    }
}

/** Every page of a file. Tap a page to zoom. */
@Composable
fun DocumentPages(viewModel: MainViewModel, source: PageSource, modifier: Modifier = Modifier, header: (@Composable () -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var zoomed by remember(source.key) { mutableStateOf<Int?>(null) }
    val hasPages = FileTypes.hasPages(source.file.extension)
    // Null while loading, 0 when the pages cannot be shown.
    val pages by produceState<Int?>(null, source.key) {
        value = if (!hasPages) 0 else try { viewModel.pageCount(source) } catch (_: IOException) { 0 }
    }
    LazyColumn(modifier, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (header != null) item { header() }
        items(pages ?: 0) { index ->
            val bitmap by produceState<Bitmap?>(null, source.key, index) {
                value = try { viewModel.page(source, index) } catch (_: IOException) { null }
            }
            bitmap?.let {
                Image(
                    it.asImageBitmap(), "Page ${index + 1}. Tap to zoom.",
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { zoomed = index },
                    contentScale = ContentScale.FillWidth,
                )
            } ?: Text("Loading page ${index + 1}…", Modifier.padding(48.dp))
        }
        if (pages == 0) item {
            Panel {
                Text(if (hasPages) "This file cannot be shown here. It may be password protected." else "Text in this file", style = MaterialTheme.typography.titleMedium)
                Button(onClick = { scope.launch { openFile(context, viewModel, source) } }) { Text("Open in another app") }
                if (source.text.isNotBlank()) SelectionContainer { Text(source.text.take(10_000)) }
            }
        }
    }
    zoomed?.let { index -> ZoomedPage(viewModel, source, index) { zoomed = null } }
}

private suspend fun openFile(context: Context, viewModel: MainViewModel, source: PageSource) {
    try {
        val uri = viewModel.openUri(source)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, source.mimeType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    } catch (_: ActivityNotFoundException) {
        viewModel.showMessage("No app on this phone can open this file.")
    } catch (_: IOException) {
        viewModel.showMessage("Could not open the document.")
    }
}

suspend fun shareDocuments(context: Context, viewModel: MainViewModel, documents: List<DocumentEntity>) {
    try {
        val uris = viewModel.shareUris(documents)
        val type = documents.map { it.mimeType }.distinct().singleOrNull() ?: "*/*"
        val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        // The clip gives the receiving app access to every file.
        intent.clipData = ClipData.newRawUri("", uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        intent.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, "Share"))
    } catch (_: IOException) {
        viewModel.showMessage("Could not share the documents.")
    }
}

@Composable
private fun ZoomedPage(viewModel: MainViewModel, source: PageSource, index: Int, onClose: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val bitmap by produceState<Bitmap?>(null, source.key, index) {
        value = try { viewModel.page(source, index, width = 2400) } catch (_: IOException) { null }
    }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            bitmap?.let {
                Image(
                    it.asImageBitmap(), "Page ${index + 1}",
                    Modifier.fillMaxSize()
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                scale = (scale * zoom).coerceIn(1f, 6f)
                                val limitX = size.width * (scale - 1) / 2
                                val limitY = size.height * (scale - 1) / 2
                                offset = Offset((offset.x + pan.x).coerceIn(-limitX, limitX), (offset.y + pan.y).coerceIn(-limitY, limitY))
                            }
                        }
                        .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
                    contentScale = ContentScale.Fit,
                )
            }
            IconButton(onClose, Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp)) {
                Icon(Icons.Outlined.Close, "Close", tint = Color.White)
            }
        }
    }
}
