package com.anurag.dastavez.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.anurag.dastavez.core.classify.Classification
import com.anurag.dastavez.core.classify.DocumentKinds
import com.anurag.dastavez.core.classify.RuleBasedClassifier
import com.anurag.dastavez.data.DocumentDraft
import com.anurag.dastavez.data.DocumentEntity
import com.anurag.dastavez.data.FileTypes
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlinx.coroutines.launch

/** Nothing is saved, and no category is created, until the user confirms here. */
@Composable
fun ReviewScreen(viewModel: MainViewModel, draft: DocumentDraft) {
    val suggestion = draft.suggestion
    BackHandler { viewModel.discardDraft() }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Check the details", onBack = viewModel::discardDraft)
        DetailsForm(
            formKey = draft,
            title = suggestion?.title ?: viewModel.wantedType ?: draft.file.originalName.substringBeforeLast('.'),
            category = suggestion?.category ?: viewModel.wantedCategory.orEmpty(),
            type = suggestion?.type ?: viewModel.wantedType.orEmpty(),
            expiry = suggestion?.expiry,
            vehicleNumber = suggestion?.vehicleNumber,
            viewModel = viewModel,
            onSave = viewModel::saveDraft,
        ) {
            Text(draft.file.originalName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                when {
                    suggestion == null -> "This document was not recognized. Choose where it belongs."
                    suggestion.source == Classification.Source.AI -> "Suggested by AI. Change anything that looks wrong."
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
    var expiryText by remember(formKey) { mutableStateOf(expiry?.toString().orEmpty()) }
    val expiryDate = try { LocalDate.parse(expiryText) } catch (_: DateTimeParseException) { null }
    val expiryValid = expiryText.isBlank() || expiryDate != null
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
                        label = { Text("${vehicle.kind} ${plateText(vehicle.number)}") },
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
        OutlinedTextField(
            value = expiryText,
            onValueChange = { expiryText = it.trim() },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Expiry date (optional)") },
            placeholder = { Text("YYYY-MM-DD") },
            supportingText = { Text(if (expiryValid) "You get a reminder 30, 7 and 1 days before." else "Use the form 2027-05-31.") },
            isError = !expiryValid,
            singleLine = true,
        )
        Button(
            onClick = { onSave(titleText.trim(), known ?: categoryText.trim(), typeText, expiryDate, if (isVehicle) number else null) },
            enabled = titleText.isNotBlank() && categoryText.isNotBlank() && expiryValid,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save") }
    }
}

@Composable
fun ViewerScreen(viewModel: MainViewModel, document: DocumentEntity, screen: Screen.Viewer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(document.title, onBack = { viewModel.screen = screen.from }) {
            IconButton(onClick = { scope.launch { shareDocuments(context, viewModel, listOf(document)) } }) { Icon(Icons.Outlined.Share, "Share") }
            IconButton(onClick = { viewModel.screen = Screen.Edit(document.id, screen.from) }) { Icon(Icons.Outlined.Edit, "Edit details") }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, "Delete") }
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
        DocumentPages(viewModel, document, Modifier.fillMaxSize())
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete \"${document.title}\"?") },
            text = { Text("The copy in Dastavez is removed for good. The original file is not touched.") },
            confirmButton = { TextButton(onClick = { viewModel.delete(document, screen.from) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

/** Every page of a document. Tap a page to zoom. */
@Composable
fun DocumentPages(viewModel: MainViewModel, document: DocumentEntity, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var zoomed by remember(document.id) { mutableStateOf<Int?>(null) }
    val hasPages = FileTypes.hasPages(document.storedName.substringAfterLast('.'))
    // Null while loading, 0 when the pages cannot be shown.
    val pages by produceState<Int?>(null, document.id) {
        value = if (!hasPages) 0 else try { viewModel.pageCount(document) } catch (_: IOException) { 0 }
    }
    LazyColumn(modifier, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(pages ?: 0) { index ->
            val bitmap by produceState<Bitmap?>(null, document.id, index) {
                value = try { viewModel.page(document, index) } catch (_: IOException) { null }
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
                Button(onClick = { scope.launch { openDocument(context, viewModel, document) } }) { Text("Open in another app") }
                if (document.text.isNotBlank()) SelectionContainer { Text(document.text.take(10_000)) }
            }
        }
    }
    zoomed?.let { index -> ZoomedPage(viewModel, document, index) { zoomed = null } }
}

private suspend fun openDocument(context: Context, viewModel: MainViewModel, document: DocumentEntity) {
    try {
        val uri = viewModel.shareUris(listOf(document)).first()
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, document.mimeType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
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
private fun ZoomedPage(viewModel: MainViewModel, document: DocumentEntity, index: Int, onClose: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val bitmap by produceState<Bitmap?>(null, document.id, index) {
        value = try { viewModel.page(document, index, width = 2400) } catch (_: IOException) { null }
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
