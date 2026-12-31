package com.anurag.dastavez.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.anurag.dastavez.core.classify.Vehicle
import com.anurag.dastavez.core.packs.FilledSlot
import com.anurag.dastavez.core.packs.Packs
import kotlinx.coroutines.launch

/** For a traffic stop: one vehicle, four papers, swipe between them. */
@Composable
fun VehicleCheckScreen(viewModel: MainViewModel, screen: Screen.VehicleCheck) {
    val vehicles = viewModel.profile.vehicles
    val vehicle = vehicles.firstOrNull { it.number == screen.number }
    if (vehicle == null) {
        MissingVehicle(viewModel)
        return
    }
    // A fresh pager per vehicle, so one vehicle's paper never lingers under another's plate.
    key(vehicle.number) { VehicleCheck(viewModel, vehicle, vehicles, screen.from) }
}

@Composable
private fun VehicleCheck(viewModel: MainViewModel, vehicle: Vehicle, vehicles: List<Vehicle>, from: Screen) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LightStatusBarIcons()
    val slots = viewModel.fill(Packs.forVehicle(vehicle))
    val pager = rememberPagerState { slots.size }
    Column(
        Modifier.fillMaxSize().background(Brush.linearGradient(vehicleColors(vehicle.kind))).statusBarsPadding().navigationBarsPadding().padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", glass, Color.White) { viewModel.screen = from }
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                vehicles.forEach { other ->
                    val selected = other.number == vehicle.number
                    val color = if (selected) Ink else Color.White
                    Row(
                        Modifier.clip(MaterialTheme.shapes.small).background(if (selected) Color.White else glass)
                            .clickable { viewModel.rememberVehicle(other.number); viewModel.screen = Screen.VehicleCheck(other.number, from) }.padding(16.dp, 11.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(categoryStyle(other.kind).icon, null, Modifier.size(20.dp), tint = color)
                        Text(shortName(other, vehicles), color = color, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { NumberPlate(vehicle.number, 50.dp) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                slots.forEachIndexed { index, slot ->
                    SlotTab(slot, pager.currentPage == index, Modifier.weight(1f)) { scope.launch { pager.animateScrollToPage(index) } }
                }
            }
        }
        HorizontalPager(pager, Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 20.dp), pageSpacing = 10.dp) { index ->
            slots.getOrNull(index)?.let { VehiclePaper(viewModel, it, vehicle) }
        }
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Police may ask for the official copy.", color = Color(0xFFC9D3F0), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    { openApp(context, "com.digilocker.android") }, Modifier.weight(1f).height(54.dp), shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF1C3DA8)),
                ) { Text("DigiLocker", maxLines = 1) }
                Button(
                    { openApp(context, "com.nic.mparivahan") }, Modifier.weight(1f).height(54.dp), shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(containerColor = glass, contentColor = Color.White),
                ) { Text("mParivahan", maxLines = 1) }
            }
        }
    }
}

private val glass = Color.White.copy(alpha = 0.12f)

@Composable
private fun SlotTab(slot: FilledSlot, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val color = if (selected) Ink else Color.White
    val dot = when {
        slot.document == null -> Color(0xFFC9D3F0)
        slot.expired || slot.expiresSoon -> Signal
        else -> Ready
    }
    Box(modifier.clip(MaterialTheme.shapes.medium).background(if (selected) Color.White else glass).clickable(onClick = onClick)) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(typeIcon(slot.slot.name), null, Modifier.size(21.dp), tint = color)
            Text(slot.slot.name, color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
        Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(8.dp).clip(CircleShape).background(dot))
    }
}

/** This screen is dark in both themes, so the clock and battery icons must be light. */
@Composable
fun LightStatusBarIcons() {
    val view = LocalView.current
    val usual = !LocalDark.current
    DisposableEffect(view, usual) {
        val controller = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = false
        onDispose { controller?.isAppearanceLightStatusBars = usual }
    }
}

@Composable
private fun VehiclePaper(viewModel: MainViewModel, filled: FilledSlot, vehicle: Vehicle) {
    val add = rememberAddDocument(viewModel)
    val document = viewModel.document(filled.document?.id)
    Card(Modifier.fillMaxSize(), shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        if (document == null) {
            Column(
                Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                Text("No ${filled.slot.name} for this vehicle yet", style = MaterialTheme.typography.titleMedium)
                Text("A paper appears here only when its number matches the plate above.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = { viewModel.wantFor(filled.slot, vehicle.number); add() }) { Text("Add ${filled.slot.name}") }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(16.dp, 14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconTile(typeIcon(if (filled.fromRc) filled.slot.name else viewModel.kindOf(document)), MaterialTheme.colorScheme.primary, 40.dp)
                Column(Modifier.weight(1f)) {
                    Text(if (filled.fromRc) "${filled.slot.name}, as listed on the RC" else viewModel.kindOf(document), style = MaterialTheme.typography.titleMedium)
                    if (filled.fromRc) Text(
                        "No certificate saved yet", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (filled.fromRc) TextButton(onClick = { viewModel.wantFor(filled.slot, vehicle.number); add() }) { Text("Add") }
                filled.document?.expiryEpochDay?.let {
                    Text(
                        expiryLabel(it), style = MaterialTheme.typography.labelLarge,
                        color = if (filled.expired || filled.expiresSoon) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            DocumentPages(viewModel, viewModel.source(document), Modifier.weight(1f))
        }
    }
}

@Composable
fun PackScreen(viewModel: MainViewModel, screen: Screen.PackDetails) {
    val pack = Packs.everyday.firstOrNull { it.id == screen.id } ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val add = rememberAddDocument(viewModel)
    var confirm by remember { mutableStateOf(false) }
    val slots = viewModel.fill(pack)
    val ready = slots.mapNotNull { viewModel.document(it.document?.id) }.distinctBy { it.id }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(pack.name, onBack = { viewModel.screen = Screen.Home })
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(20.dp, 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(slots, key = { it.slot.name }) { filled ->
                val document = viewModel.document(filled.document?.id)
                if (document != null) {
                    DocumentRow(viewModel, document, screen, facts = viewModel.factsOf(document))
                } else {
                    MissingRow(filled) { viewModel.wantFor(filled.slot); add() }
                }
            }
        }
        Button(
            onClick = { confirm = true }, enabled = ready.isNotEmpty(), shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(20.dp, 12.dp).height(54.dp),
        ) { Text(if (ready.size == 1) "Share 1 document" else "Share ${ready.size} documents") }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Share these documents?") },
            text = { Text(ready.joinToString("\n") { it.title }) },
            confirmButton = { TextButton(onClick = { confirm = false; scope.launch { shareDocuments(context, viewModel, ready) } }) { Text("Share") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun MissingRow(filled: FilledSlot, onAdd: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onAdd).padding(14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconTile(Icons.Outlined.Add, MaterialTheme.colorScheme.primary)
            Column {
                Text(filled.slot.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    if (filled.slot.optional) "Optional. Tap to add." else "Not added yet. Tap to add.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Lets the user look over what was saved without asking. */
@Composable
fun AutoSavedScreen(viewModel: MainViewModel) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Saved for you", onBack = { viewModel.screen = Screen.Found })
        LazyColumn(contentPadding = PaddingValues(20.dp, 4.dp, 20.dp, 40.dp)) {
            items(viewModel.autoSaved, key = { it.id }) { document ->
                DocumentRow(viewModel, document, Screen.AutoSaved)
            }
            item {
                TextButton(onClick = { viewModel.dismissAutoSaved(); viewModel.screen = Screen.Found }) { Text("Looks good") }
            }
        }
    }
}

/** Opens the app, or its Play Store page when it is not installed. */
private fun openApp(context: Context, packageName: String) {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName)
        ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$packageName"))
    context.startActivity(intent)
}
