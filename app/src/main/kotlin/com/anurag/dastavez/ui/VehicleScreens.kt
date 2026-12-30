package com.anurag.dastavez.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.TwoWheeler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anurag.dastavez.core.classify.Vehicle
import com.anurag.dastavez.core.classify.VehicleIds
import com.anurag.dastavez.core.classify.VehicleKind
import com.anurag.dastavez.core.packs.FilledSlot
import com.anurag.dastavez.core.packs.Packs
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Bikes are navy and cars are green, so the two are told apart at a glance. */
fun vehicleColors(kind: String): List<Color> =
    if (kind == VehicleKind.CAR) listOf(Color(0xFF0B4A46), Color(0xFF14746A)) else listOf(Navy, NavyLight)

/** Short enough for a button, and different for two bikes without a name. */
fun shortName(vehicle: Vehicle, all: List<Vehicle>): String =
    if (all.count { it.label == vehicle.label } > 1) "${vehicle.label} ${vehicle.number.takeLast(4)}" else vehicle.label

@Composable
fun VehiclesScreen(viewModel: MainViewModel) {
    val vehicles = viewModel.profile.vehicles
    val add = { viewModel.screen = Screen.VehicleEdit(null, Screen.Vehicles) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("My vehicles") {
            RoundButton(Icons.Outlined.Add, "Add vehicle", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary, add)
        }
        if (vehicles.isEmpty()) {
            EmptyMessage(
                "No vehicles yet", "Add your bike or car, and its RC, insurance and PUC stay together here.",
                icon = Icons.Outlined.TwoWheeler, action = "Add a vehicle", onAction = add,
            )
        } else {
            LazyColumn(
                Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(vehicles, key = { it.number }) { vehicle ->
                    VehicleSummary(viewModel, vehicle) { viewModel.screen = Screen.VehicleDetails(vehicle.number) }
                }
            }
        }
    }
}

@Composable
private fun VehicleSummary(viewModel: MainViewModel, vehicle: Vehicle, onClick: () -> Unit) {
    val slots = viewModel.fill(Packs.forVehicle(vehicle)).filter { it.slot.category == vehicle.kind } // Without the licence.
    SoftCard(Modifier.fillMaxWidth(), onClick) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CategoryIcon(vehicle.kind, 54.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(vehicle.label, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        paperCount(viewModel.papersOf(vehicle).size), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
            }
            BorderedPlate(vehicle.number)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                slots.forEach { slot ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(slot.slot.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        Text(shortStatus(slot), style = MaterialTheme.typography.titleSmall, color = statusColor(slot), maxLines = 1)
                    }
                }
            }
        }
    }
}

/** The plate is white, so on a white card it needs an edge. */
@Composable
private fun BorderedPlate(number: String) {
    Box(Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.extraSmall)) { NumberPlate(number, 32.dp) }
}

fun paperCount(count: Int): String = when (count) {
    0 -> "No papers yet"
    1 -> "1 paper"
    else -> "$count papers"
}

private fun shortStatus(slot: FilledSlot): String {
    val day = slot.document?.expiryEpochDay
    return when {
        slot.document == null -> "Missing"
        slot.expired -> "Expired"
        day == null -> "Saved"
        slot.expiresSoon -> (day - LocalDate.now().toEpochDay()).let { if (it == 1L) "1 day left" else "$it days left" }
        else -> LocalDate.ofEpochDay(day).format(DateTimeFormatter.ofPattern("MMM yyyy"))
    }
}

@Composable
private fun statusColor(slot: FilledSlot): Color = when {
    slot.document == null -> MaterialTheme.colorScheme.onSurfaceVariant
    slot.expired || slot.expiresSoon -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.tertiary
}

@Composable
fun VehicleDetailsScreen(viewModel: MainViewModel, screen: Screen.VehicleDetails) {
    val vehicle = viewModel.vehicle(screen.number)
    if (vehicle == null) {
        MissingVehicle(viewModel)
        return
    }
    val add = rememberAddDocument(viewModel)
    val papers = viewModel.papersOf(vehicle)
    val missing = viewModel.fill(Packs.forVehicle(vehicle)).filter { it.document == null }
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(vehicle.label, onBack = { viewModel.screen = Screen.Vehicles }) {
            RoundButton(Icons.Outlined.Edit, "Edit vehicle", MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurface) {
                viewModel.screen = Screen.VehicleEdit(vehicle.number, screen)
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 48.dp)) {
            item {
                Column(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(Brush.linearGradient(vehicleColors(vehicle.kind))).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { NumberPlate(vehicle.number, 40.dp) }
                        Icon(categoryStyle(vehicle.kind).icon, null, Modifier.size(52.dp), tint = Color(0xFFD3DDFF))
                    }
                    Button(
                        { viewModel.screen = Screen.VehicleCheck(vehicle.number, screen) }, Modifier.fillMaxWidth().height(54.dp), shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF1C3DA8)),
                    ) { Text("Show papers") }
                }
            }
            item { SectionTitle("Details") }
            item {
                val rows = listOf(
                    "Name" to vehicle.name, "Type" to vehicle.kind, (if (VehicleIds.isChassis(vehicle.number)) "Chassis" else "Number") to plateText(vehicle.number), "Owner" to viewModel.profile.name,
                ).filter { it.second.isNotBlank() }
                SoftCard(Modifier.fillMaxWidth()) {
                    rows.forEachIndexed { index, (name, value) ->
                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(Modifier.fillMaxWidth().padding(16.dp, 13.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text(name, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(value, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End)
                        }
                    }
                }
            }
            if (vehicle.name.isBlank()) item {
                TextButton(onClick = { viewModel.screen = Screen.VehicleEdit(vehicle.number, screen) }) { Text("Add its name to match invoices") }
            }
            item { SectionTitle("Papers (${papers.size})") }
            items(papers.sortedBy { it.expiryEpochDay ?: Long.MAX_VALUE }, key = { it.id }) { document ->
                DocumentRow(viewModel, document, screen, facts = viewModel.kindOf(document))
            }
            items(missing, key = { "missing-${it.slot.name}" }) { slot ->
                MissingRow(slot) { viewModel.wantFor(slot.slot, vehicle.number); add() }
            }
        }
    }
}

@Composable
fun MissingVehicle(viewModel: MainViewModel) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Vehicle", onBack = { viewModel.screen = Screen.Vehicles })
        EmptyMessage("This vehicle was removed", "You can add it again in Vehicles.")
    }
}

@Composable
fun VehicleEditScreen(viewModel: MainViewModel, screen: Screen.VehicleEdit) {
    val old = viewModel.vehicle(screen.number)
    var kind by rememberSaveable { mutableStateOf(old?.kind ?: VehicleKind.BIKE) }
    var number by rememberSaveable { mutableStateOf(old?.number?.let(::plateText).orEmpty()) }
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val vehicle = Vehicle.of(kind, number, name)
    val taken = vehicle != null && vehicle.number != old?.number && viewModel.vehicle(vehicle.number) != null
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(if (old == null) "Add a vehicle" else "Edit vehicle", onBack = { viewModel.screen = screen.from })
        Column(
            Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp, 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            KindPicker(kind) { kind = it }
            PlateField(number, taken) { number = it }
            VehicleNameField(kind, name) { name = it }
            Button(
                onClick = {
                    if (vehicle != null && viewModel.saveVehicle(vehicle, old)) {
                        viewModel.screen = if (screen.from is Screen.VehicleDetails) Screen.VehicleDetails(vehicle.number) else screen.from
                    }
                },
                enabled = vehicle != null && !taken, modifier = Modifier.fillMaxWidth().height(54.dp), shape = MaterialTheme.shapes.medium,
            ) { Text("Save") }
            if (old != null) TextButton({ confirm = true }, Modifier.fillMaxWidth()) { Text("Remove this vehicle", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (confirm && old != null) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Remove ${old.label}?") },
        text = { Text("Its papers stay in ${old.kind}. New papers for it are no longer saved for you.") },
        confirmButton = {
            TextButton(onClick = {
                confirm = false
                viewModel.screen = Screen.Vehicles
                viewModel.removeVehicle(old)
            }) { Text("Remove") }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
}

@Composable
fun KindPicker(selected: String, onSelect: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(VehicleKind.BIKE, VehicleKind.CAR).forEach { kind ->
            val on = kind == selected
            val shape = MaterialTheme.shapes.medium
            val color = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            Column(
                Modifier.weight(1f).clip(shape)
                    .background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                    .border(if (on) 2.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
                    .selectable(selected = on, onClick = { onSelect(kind) }).padding(vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(categoryStyle(kind).icon, null, Modifier.size(30.dp), tint = color)
                Text(kind, style = MaterialTheme.typography.titleMedium, color = color)
            }
        }
    }
}

/** The name doubles as a clue for papers that have no number. */
@Composable
fun VehicleNameField(kind: String, name: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        name, { onChange(it.take(40)) }, Modifier.fillMaxWidth(), label = { Text("$kind name (optional)") }, singleLine = true,
        placeholder = { Text(if (kind == VehicleKind.CAR) "Honda City" else "Classic 350") }, shape = MaterialTheme.shapes.medium,
        supportingText = { Text("Write it as on the invoice. It helps find papers without a number.") },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false),
    )
}

@Composable
fun PlateField(number: String, taken: Boolean, onChange: (String) -> Unit) {
    // Complains only once the number is long enough to be finished.
    val wrong = number.count { it.isLetterOrDigit() } in 9..11 && Vehicle.of(VehicleKind.BIKE, number) == null
    OutlinedTextField(
        number, { onChange(it.take(20)) }, Modifier.fillMaxWidth(), label = { Text("Number on the plate") }, singleLine = true,
        placeholder = { Text("XX 00 AB 0000") }, isError = wrong || taken, shape = MaterialTheme.shapes.medium,
        supportingText = {
            Text(if (taken) "You already added this number." else if (wrong) "Check the number. It should match the plate." else "New and no plate yet? Enter the 17-character chassis number.")
        },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
    )
}
