package com.anurag.dastavez.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.anurag.dastavez.core.ai.AiConfig
import com.anurag.dastavez.core.classify.OwnerProfile
import com.anurag.dastavez.core.classify.Vehicle
import com.anurag.dastavez.core.classify.VehicleKind
import com.anurag.dastavez.core.meaning.AutoSaveLevel
import com.anurag.dastavez.data.AiSettings
import com.anurag.dastavez.data.ThemeChoice
import com.anurag.dastavez.model.ModelState
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Settings")
        Column(
            Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ProfilePanel(viewModel)
            AppearancePanel(viewModel)
            RecognitionPanel(viewModel)
            NotificationPanel(viewModel)
            BackupPanel(viewModel)
            AiPanel(viewModel)
            Panel {
                Text("Ignored files", style = MaterialTheme.typography.titleMedium)
                Text("Bring back files you ignored in Phone scan.")
                OutlinedButton(onClick = viewModel::showIgnoredAgain) { Text("Check them again") }
            }
            ProblemPanel(viewModel)
        }
    }
}

@Composable
private fun ProfilePanel(viewModel: MainViewModel) {
    var name by remember { mutableStateOf(viewModel.profile.name) }
    var vehicles by remember { mutableStateOf(viewModel.profile.vehicles) }
    var kind by remember { mutableStateOf(VehicleKind.BIKE) }
    var number by remember { mutableStateOf("") }
    val typed = Vehicle.of(kind, number)
    // A number that was typed but not added yet is still saved.
    val all = if (typed == null || vehicles.any { it.number == typed.number }) vehicles else vehicles + typed
    Panel {
        Text("You and your vehicles", style = MaterialTheme.typography.titleMedium)
        Text(
            "Used to recognize your own papers. These details stay on this phone.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Your full name") }, singleLine = true,
            supportingText = { Text("First and last name, as printed on your documents") },
        )
        vehicles.forEach { vehicle ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${vehicle.kind}  ${plateText(vehicle.number)}", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                TextButton(onClick = { vehicles = vehicles - vehicle }) { Text("Remove") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(VehicleKind.BIKE, VehicleKind.CAR).forEach { option -> FilterChip(kind == option, { kind = option }, { Text(option) }) }
        }
        OutlinedTextField(
            number, { number = it }, Modifier.fillMaxWidth(), label = { Text("$kind number") }, singleLine = true,
            placeholder = { Text("XX 00 AB 0000") },
            isError = number.isNotBlank() && typed == null,
            supportingText = { if (number.isNotBlank() && typed == null) Text("Enter the full number from the plate.") },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    vehicles = all
                    number = ""
                    viewModel.saveProfile(OwnerProfile(name.trim(), all))
                },
                enabled = number.isBlank() || typed != null,
            ) { Text("Save") }
            OutlinedButton(onClick = { vehicles = all; number = "" }, enabled = typed != null) { Text("Add another") }
        }
    }
}

@Composable
private fun AppearancePanel(viewModel: MainViewModel) {
    Panel {
        Text("Appearance", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                Triple(ThemeChoice.LIGHT, "Light", Icons.Outlined.LightMode), Triple(ThemeChoice.DARK, "Dark", Icons.Outlined.DarkMode),
                Triple(ThemeChoice.SYSTEM, "Phone", Icons.Outlined.PhoneAndroid),
            ).forEach { (choice, label, icon) ->
                FilterChip(
                    selected = viewModel.theme == choice, onClick = { viewModel.changeTheme(choice) }, label = { Text(label) },
                    leadingIcon = { Icon(icon, null, Modifier.size(18.dp)) },
                )
            }
        }
        if (viewModel.theme == ThemeChoice.SYSTEM) {
            Text("Follows your phone's setting.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ProblemPanel(viewModel: MainViewModel) {
    var report by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    Panel {
        Text("Problem report", style = MaterialTheme.typography.titleMedium)
        Text(
            "Shows why the app closed. It holds no text from your documents, but may name a file. Nothing is sent by itself.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = { scope.launch { report = viewModel.problemReport() } }) { Text("Show report") }
    }
    report?.let { text ->
        AlertDialog(
            onDismissRequest = { report = null },
            title = { Text("Problem report") },
            text = { Text(text, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall) },
            confirmButton = {
                TextButton(onClick = {
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Dastavez report", text))
                    viewModel.showMessage("Report copied.")
                    report = null
                }) { Text("Copy") }
            },
            dismissButton = { TextButton(onClick = { report = null }) { Text("Close") } },
        )
    }
}

@Composable
private fun NotificationPanel(viewModel: MainViewModel) {
    val context = LocalContext.current
    Panel {
        Text("Notifications", style = MaterialTheme.typography.titleMedium)
        Text(
            if (viewModel.notificationsOn) "You hear about expiring papers, papers saved for you and papers that need your answer."
            else "Notifications are off, so you will not hear about expiring or new papers.",
            style = MaterialTheme.typography.bodyMedium,
            color = if (viewModel.notificationsOn) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
        )
        OutlinedButton(onClick = {
            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }) { Text(if (viewModel.notificationsOn) "Choose which ones" else "Turn on") }
    }
}

@Composable
private fun RecognitionPanel(viewModel: MainViewModel) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Panel {
        Text("Smarter recognition", style = MaterialTheme.typography.titleMedium)
        Text(
            "A small model on this phone gives a second opinion on what each paper is. It works offline and sends nothing anywhere.",
            style = MaterialTheme.typography.bodyMedium, color = quiet,
        )
        when (val state = viewModel.modelState) {
            is ModelState.NotDownloaded -> Button(onClick = viewModel::downloadModel) { Text("Download (165 MB)") }
            is ModelState.Downloading -> {
                Text(if (state.percent == 0) "Starting the download…" else "Downloading: ${state.percent}%")
                LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = viewModel::deleteModel) { Text("Cancel") }
            }
            is ModelState.Failed -> {
                Text(state.reason, color = MaterialTheme.colorScheme.error)
                Button(onClick = viewModel::downloadModel) { Text("Try again") }
            }
            is ModelState.Ready -> {
                SwitchRow("Use the model", "Papers waiting in Scan are sorted again when you change this.", viewModel.modelOn, viewModel::useModel)
                TextButton(onClick = viewModel::deleteModel) { Text("Delete the model") }
            }
        }
        if (viewModel.modelHadProblem && !viewModel.modelOn) {
            Text("The model stopped working on this phone, so it was turned off. The app works without it.", color = MaterialTheme.colorScheme.error)
        } else if (!viewModel.phoneHasEnoughMemory) {
            Text("This phone has little memory, so the model may be slow or stop.", color = MaterialTheme.colorScheme.error)
        }
        Text("Save without asking when", style = MaterialTheme.typography.titleSmall)
        listOf(
            Triple(AutoSaveLevel.CAREFUL, "Careful", "The rules and the model agree"),
            Triple(AutoSaveLevel.BALANCED, "Balanced", "One is sure and the other does not disagree"),
            Triple(AutoSaveLevel.RELAXED, "Relaxed", "It is probably right"),
        ).forEach { (level, label, text) ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = viewModel.autoSaveLevel == level, onClick = { viewModel.changeAutoSaveLevel(level) }).padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RadioButton(selected = viewModel.autoSaveLevel == level, onClick = null)
                Column {
                    Text(label)
                    Text(text, style = MaterialTheme.typography.bodySmall, color = quiet)
                }
            }
        }
        Text("Your name or vehicle number must always be on the paper too.", style = MaterialTheme.typography.bodySmall, color = quiet)
    }
}

@Composable
private fun BackupPanel(viewModel: MainViewModel) {
    var target by remember { mutableStateOf<Uri?>(null) }
    var source by remember { mutableStateOf<Uri?>(null) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { target = it }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { source = it }
    Panel {
        Text("Backup", style = MaterialTheme.typography.titleMedium)
        Text(
            if (viewModel.lastBackup == 0L) "No backup yet. Uninstalling the app deletes its copies of your documents."
            else "Last backup ${DateUtils.getRelativeTimeSpanString(viewModel.lastBackup)}.",
        )
        Text(
            "Makes one encrypted file. Save it somewhere off this phone, such as Google Drive.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { create.launch("Dastavez backup.dastavez") }, enabled = viewModel.documents.isNotEmpty()) { Text("Back up") }
            OutlinedButton(onClick = { open.launch(arrayOf("*/*")) }) { Text("Restore") }
        }
    }
    target?.let { uri ->
        PasswordDialog("Choose a backup password", "Without this password the backup cannot be opened, by you or anyone else.", isNew = true, { target = null }) {
            viewModel.backup(uri, it)
            target = null
        }
    }
    source?.let { uri ->
        PasswordDialog("Enter the backup password", "Documents that are already here are kept as they are.", isNew = false, { source = null }) {
            viewModel.restore(uri, it)
            source = null
        }
    }
}

@Composable
private fun PasswordDialog(title: String, text: String, isNew: Boolean, onCancel: () -> Unit, onDone: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    val hidden = remember { PasswordVisualTransformation() }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(text)
                OutlinedTextField(
                    password, { password = it }, label = { Text("Password") }, singleLine = true, visualTransformation = hidden,
                    supportingText = { if (isNew) Text("At least 10 characters") },
                )
                if (isNew) OutlinedTextField(repeated, { repeated = it }, label = { Text("Repeat password") }, singleLine = true, visualTransformation = hidden)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onDone(password) },
                enabled = if (isNew) password.length >= 10 && password == repeated else password.isNotEmpty(),
            ) { Text(if (isNew) "Back up" else "Restore") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@Composable
private fun AiPanel(viewModel: MainViewModel) {
    var id by remember { mutableStateOf(viewModel.activeProviderId) }
    var config by remember(id) { mutableStateOf(viewModel.config(id)) }
    Panel {
        Text("AI (optional)", style = MaterialTheme.typography.titleMedium)
        Text(
            "When on, a document you add that the app does not recognize is sent to this provider for a suggestion. " +
                "Recognized documents, and text with ID wording or numbers, stay on your phone. Phone scans never use AI unless you tap Suggest with AI. " +
                "Names and addresses are not hidden.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ProviderOption("Off", id == AiSettings.OFF) { id = AiSettings.OFF }
        viewModel.providers.forEach { factory -> ProviderOption(factory.displayName, id == factory.id) { id = factory.id } }
        if (id != AiSettings.OFF) {
            OutlinedTextField(
                value = config.apiKey, onValueChange = { config = config.copy(apiKey = it) }, modifier = Modifier.fillMaxWidth(),
                label = { Text("API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
            )
            OutlinedTextField(config.model, { config = config.copy(model = it) }, Modifier.fillMaxWidth(), label = { Text("Model") }, singleLine = true)
            OutlinedTextField(config.baseUrl, { config = config.copy(baseUrl = it) }, Modifier.fillMaxWidth(), label = { Text("Address") }, singleLine = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { viewModel.saveAi(id, config.trimmed()) }) { Text("Save") }
            if (id != AiSettings.OFF) OutlinedButton(onClick = { viewModel.testAi(id, config.trimmed()) }) { Text("Test") }
        }
    }
}

private fun AiConfig.trimmed() = AiConfig(apiKey.trim(), model.trim(), baseUrl.trim())

@Composable
private fun ProviderOption(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onSelect).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label)
    }
}
