package com.anurag.dastavez.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anurag.dastavez.core.classify.OwnerMatcher
import com.anurag.dastavez.core.classify.Vehicle
import com.anurag.dastavez.core.classify.VehicleKind
import com.anurag.dastavez.data.SetupStep

/** Shown once to a new user. Each step is stored, so closing the app does not start it over. */
@Composable
fun SetupFlow(viewModel: MainViewModel) {
    val step = viewModel.setupStep
    val back = when (step) {
        SetupStep.VEHICLES -> SetupStep.NAME
        SetupStep.FIND -> SetupStep.VEHICLES
        else -> SetupStep.WELCOME
    }
    BackHandler(enabled = step != SetupStep.WELCOME) { viewModel.goToStep(back) }
    when (step) {
        SetupStep.WELCOME -> WelcomeStep(viewModel)
        SetupStep.NAME -> NameStep(viewModel) { viewModel.goToStep(back) }
        SetupStep.VEHICLES -> VehiclesStep(viewModel) { viewModel.goToStep(back) }
        SetupStep.FIND -> FindStep(viewModel) { viewModel.goToStep(back) }
        SetupStep.DONE -> Unit
    }
}

@Composable
private fun WelcomeStep(viewModel: MainViewModel) {
    val restore = rememberRestore(viewModel) { viewModel.goToStep(SetupStep.NAME) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp, 20.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Spacer(Modifier.height(20.dp))
            AppLogo(100.dp)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("All your papers,\nin one pocket", style = MaterialTheme.typography.headlineMedium.copy(fontSize = 33.sp, lineHeight = 40.sp))
                Text(
                    "RC, licence, marksheets and more, ready when someone asks.",
                    style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Promise(Icons.Outlined.DocumentScanner, "Finds your papers", "In Downloads, WhatsApp and other folders", MaterialTheme.colorScheme.primary)
            Promise(Icons.Outlined.Notifications, "Reminds you in time", "Before insurance or PUC runs out", Color(0xFFC65A11))
            Promise(Icons.Outlined.Lock, "Stays on your phone", "No account, and opens with your finger", MaterialTheme.colorScheme.tertiary)
        }
        MainButton("Get started") { viewModel.goToStep(SetupStep.NAME) }
        QuietButton("Restore a backup", restore)
    }
}

@Composable
private fun Promise(icon: ImageVector, title: String, text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IconTile(icon, color, 46.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun NameStep(viewModel: MainViewModel, onBack: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(viewModel.profile.name) }
    StepPage(
        1, "What’s your name?", "Write it the way it appears on your papers. Tuck uses it to know which papers are yours.", onBack,
        footer = {
            MainButton("Continue", enabled = name.isNotBlank()) {
                viewModel.setName(name)
                viewModel.goToStep(SetupStep.VEHICLES)
            }
        },
    ) {
        OutlinedTextField(
            name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Full name") }, singleLine = true, shape = MaterialTheme.shapes.medium,
            supportingText = {
                if (name.isNotBlank() && OwnerMatcher.needsFullName(name)) Text("Add your last name too, so Tuck can be sure a paper is yours.")
            },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false),
        )
        Note(Icons.Outlined.VerifiedUser, "Your name stays on this phone.")
    }
}

@Composable
private fun VehiclesStep(viewModel: MainViewModel, onBack: () -> Unit) {
    val vehicles = viewModel.profile.vehicles
    var kind by rememberSaveable { mutableStateOf(VehicleKind.BIKE) }
    var number by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    val typed = Vehicle.of(kind, number, name)
    val taken = typed != null && viewModel.vehicle(typed.number) != null
    fun add(): Boolean = (typed != null && viewModel.saveVehicle(typed)).also {
        if (it) {
            number = ""
            name = ""
        }
    }
    StepPage(
        2, "What do you ride or drive?", "Tuck keeps each vehicle’s papers together. You can add more later.", onBack,
        footer = {
            // A number that was typed but not added yet still counts.
            MainButton("Continue", enabled = !taken && (typed != null || (number.isBlank() && vehicles.isNotEmpty()))) {
                add()
                viewModel.goToStep(SetupStep.FIND)
            }
            if (vehicles.isEmpty()) QuietButton("I don’t have a vehicle") {
                viewModel.hasNoVehicle()
                viewModel.goToStep(SetupStep.FIND)
            }
        },
    ) {
        vehicles.forEach { vehicle ->
            SoftCard(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    CategoryIcon(vehicle.kind, 48.dp)
                    Column(Modifier.weight(1f)) {
                        Text(vehicle.label, style = MaterialTheme.typography.titleMedium)
                        Text(plateText(vehicle.number), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { viewModel.removeVehicle(vehicle) }) { Icon(Icons.Outlined.Close, "Remove ${vehicle.label}") }
                }
            }
        }
        KindPicker(kind) { kind = it }
        PlateField(number, taken) { number = it }
        VehicleNameField(kind, name) { name = it }
        OutlinedButton({ add() }, Modifier.fillMaxWidth().height(48.dp), enabled = typed != null && !taken, shape = MaterialTheme.shapes.medium) {
            Icon(Icons.Outlined.Add, null, Modifier.padding(end = 8.dp).size(20.dp))
            Text("Add, and enter another")
        }
    }
}

@Composable
private fun FindStep(viewModel: MainViewModel, onBack: () -> Unit) {
    var asked by rememberSaveable { mutableStateOf(false) }
    var smarter by rememberSaveable { mutableStateOf(false) }
    val allow = rememberFileAccess(viewModel)
    // Back from Android's settings page with the switch turned on.
    LaunchedEffect(viewModel.storageGranted, asked) { if (asked && viewModel.storageGranted) viewModel.finishSetup(scan = true, smarter) }
    StepPage(
        3, "Let Tuck find your papers", "It looks through these places and saves the papers that are yours.", onBack,
        footer = {
            MainButton(if (viewModel.storageGranted) "Find my papers" else "Allow and find my papers") {
                asked = true
                if (!viewModel.storageGranted) allow()
            }
            QuietButton("I’ll add papers myself") { viewModel.finishSetup(scan = false, smarter) }
        },
    ) {
        Panel {
            Place(Icons.Outlined.Folder, "Downloads", MaterialTheme.colorScheme.primary)
            Place(Icons.Outlined.PhoneAndroid, "WhatsApp documents", MaterialTheme.colorScheme.tertiary)
            Place(Icons.Outlined.Description, "Other folders", Color(0xFFC65A11))
        }
        if (viewModel.phoneHasEnoughMemory) SoftCard(Modifier.fillMaxWidth()) {
            Box(Modifier.toggleable(smarter, role = Role.Switch) { smarter = it }.padding(16.dp)) {
                RecognitionPitch { Switch(smarter, onCheckedChange = null) }
            }
        }
        Note(Icons.Outlined.VerifiedUser, "Your files are read on this phone and never moved or changed.")
        if (!viewModel.storageGranted) Note(Icons.Outlined.Tune, "Android asks for access to all files next. Turn it on for Tuck, then come back here.")
    }
}

@Composable
private fun Place(icon: ImageVector, name: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IconTile(icon, color, 42.dp)
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.tertiary)
    }
}

@Composable
private fun Note(icon: ImageVector, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StepPage(
    number: Int, title: String, text: String, onBack: () -> Unit, footer: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(20.dp, 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            RoundButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurface, onBack)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..STEPS).forEach {
                    val color = if (it <= number) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(color))
                }
            }
            Text("$number of $STEPS", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 22.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineMedium.copy(fontSize = 27.sp, lineHeight = 33.sp))
            Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
        footer()
    }
}

private const val STEPS = 3

@Composable
private fun MainButton(text: String, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().height(54.dp), enabled = enabled, shape = MaterialTheme.shapes.medium) { Text(text) }

@Composable
private fun QuietButton(text: String, onClick: () -> Unit) =
    TextButton(onClick, Modifier.fillMaxWidth().padding(top = 4.dp)) { Text(text) }

/** Behind the fingerprint prompt, and what stays when the prompt is closed. */
@Composable
fun LockScreen(name: String, onUnlock: () -> Unit) {
    LightStatusBarIcons()
    Column(
        Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Navy, NavyLight))).statusBarsPadding().navigationBarsPadding().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(0.7f))
        AppLogo(108.dp)
        Text(
            if (name.isBlank()) "Welcome back" else "Welcome back, $name", Modifier.padding(top = 22.dp), color = Color.White,
            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 27.sp, lineHeight = 34.sp), textAlign = TextAlign.Center,
        )
        Text("Your papers are locked", Modifier.padding(top = 6.dp), color = quietOnNavy, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.weight(1f))
        Column(
            Modifier.clip(MaterialTheme.shapes.large).clickable(onClick = onUnlock).padding(20.dp, 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(84.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Fingerprint, null, Modifier.size(46.dp), tint = Color.White)
            }
            Text("Tap to unlock", color = Color.White, style = MaterialTheme.typography.titleMedium)
        }
        Text("Fingerprint, face or phone PIN", Modifier.padding(top = 14.dp), color = quietOnNavy, style = MaterialTheme.typography.bodySmall)
    }
}

private val quietOnNavy = Color(0xFFC3CEEE)
