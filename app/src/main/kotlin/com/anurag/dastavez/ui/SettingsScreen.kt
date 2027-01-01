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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Tune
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anurag.dastavez.core.ai.AiConfig
import com.anurag.dastavez.core.meaning.AutoSaveLevel
import com.anurag.dastavez.data.AiSettings
import com.anurag.dastavez.data.ThemeChoice
import com.anurag.dastavez.model.ModelState
import kotlinx.coroutines.launch
import com.anurag.dastavez.BuildConfig

@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Settings")
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsGroup.entries.forEach { group ->
                SoftCard(Modifier.fillMaxWidth(), onClick = { viewModel.screen = Screen.SettingsPage(group) }) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        IconTile(iconOf(group), MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text(titleOf(group), style = MaterialTheme.typography.titleMedium)
                            Text(
                                summaryOf(group, viewModel), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
                    }
                }
            }
        }
    }
}

private fun titleOf(group: SettingsGroup) = when (group) {
    SettingsGroup.YOU -> "You"
    SettingsGroup.SECURITY -> "Security"
    SettingsGroup.NOTIFICATIONS -> "Notifications"
    SettingsGroup.BACKUP -> "Backup"
    SettingsGroup.APPEARANCE -> "Appearance"
    SettingsGroup.ADVANCED -> "Advanced"
    SettingsGroup.ABOUT -> "About and privacy"
}

private fun iconOf(group: SettingsGroup) = when (group) {
    SettingsGroup.YOU -> Icons.Outlined.Person
    SettingsGroup.SECURITY -> Icons.Outlined.Lock
    SettingsGroup.NOTIFICATIONS -> Icons.Outlined.Notifications
    SettingsGroup.BACKUP -> Icons.Outlined.Backup
    SettingsGroup.APPEARANCE -> Icons.Outlined.DarkMode
    SettingsGroup.ADVANCED -> Icons.Outlined.Tune
    SettingsGroup.ABOUT -> Icons.Outlined.Info
}

private fun summaryOf(group: SettingsGroup, viewModel: MainViewModel): String = when (group) {
    SettingsGroup.YOU -> viewModel.profile.name.ifBlank { "Add your name" }
    SettingsGroup.SECURITY -> "App lock and privacy"
    SettingsGroup.NOTIFICATIONS -> if (viewModel.notificationsOn) "On" else "Off"
    SettingsGroup.BACKUP -> if (viewModel.lastBackup == 0L) "No backup yet" else "Last backup ${DateUtils.getRelativeTimeSpanString(viewModel.lastBackup)}"
    SettingsGroup.APPEARANCE -> "Light, dark or like the phone"
    SettingsGroup.ADVANCED -> "Recognition, AI and problem report"
    SettingsGroup.ABOUT -> "Version ${BuildConfig.VERSION_NAME}"
}

@Composable
fun SettingsPageScreen(viewModel: MainViewModel, group: SettingsGroup) {
    Column(Modifier.fillMaxSize()) {
        ScreenHeader(titleOf(group), onBack = { viewModel.screen = Screen.Settings })
        Column(
            Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp, 4.dp, 20.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (group) {
                SettingsGroup.YOU -> NamePanel(viewModel)
                SettingsGroup.SECURITY -> SecurityPanels(viewModel)
                SettingsGroup.NOTIFICATIONS -> NotificationPanel(viewModel)
                SettingsGroup.BACKUP -> BackupPanel(viewModel)
                SettingsGroup.APPEARANCE -> AppearancePanel(viewModel)
                SettingsGroup.ABOUT -> AboutPanels()
                SettingsGroup.ADVANCED -> {
                    RecognitionPanel(viewModel)
                    AiPanel(viewModel)
                    Panel {
                        Text("Hidden files", style = MaterialTheme.typography.titleMedium)
                        Text("Bring back the files you marked as not yours or not needed.")
                        OutlinedButton(onClick = viewModel::showIgnoredAgain) { Text("Check them again") }
                    }
                    ProblemPanel(viewModel)
                }
            }
        }
    }
}

@Composable
private fun AboutPanels() {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AppLogo(64.dp)
            Column {
                Text("Tuck", style = MaterialTheme.typography.titleLarge)
                Text("Version ${BuildConfig.VERSION_NAME}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    InfoPanel(
        "Your papers stay here",
        "They are kept in this app’s private storage on this phone. There is no Tuck account and no Tuck server, and nobody else can see them, the maker of Tuck included. " +
            "Uninstalling the app deletes its copies, so make a backup first.",
    )
    InfoPanel(
        "What uses the internet",
        "• Reading text: Google’s ML Kit reads your papers on this phone and does not send them anywhere. It does send Google technical data about its own use, " +
            "such as the phone model, app version, speed and errors.\n" +
            "• Smarter recognition: only if you download it. The model comes from Hugging Face once and then works offline.\n" +
            "• AI: off until you turn it on with your own key. The start of each paper’s text then goes to the service you chose, also during a scan " +
            "unless you turn that off. When you use Ask Tuck, your question, the list of your papers and the text of the papers it opens go there too. Your name and ID numbers are hidden, and papers recognized as ID cards are not sent.",
    )
    InfoPanel(
        "Please check important papers yourself",
        "Tuck can misread a date or a paper. It is a helper and does not replace the original. DigiLocker and mParivahan show the official copies of an RC and a licence.",
    )
    InfoPanel(
        "Made with",
        "AndroidX and Jetpack Compose, Kotlin, LiteRT-LM and the EmbeddingGemma model (Apache License 2.0), Google ML Kit (ML Kit terms), " +
            "and the Inter typeface (SIL Open Font License 1.1).",
    )
}

@Composable
private fun InfoPanel(title: String, text: String) = Panel {
    Text(title, style = MaterialTheme.typography.titleMedium)
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun NamePanel(viewModel: MainViewModel) {
    var name by rememberSaveable { mutableStateOf(viewModel.profile.name) }
    Panel {
        OutlinedTextField(
            name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Your full name") }, singleLine = true, shape = MaterialTheme.shapes.medium,
            supportingText = { Text("First and last name, as printed on your papers. It stays on this phone.") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false),
        )
        Button(onClick = { viewModel.saveName(name) }, enabled = name.isNotBlank() && name.trim() != viewModel.profile.name) { Text("Save") }
    }
    Panel {
        Text("Your bike and car", style = MaterialTheme.typography.titleMedium)
        Text("They have their own tab, with their papers.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = { viewModel.screen = Screen.Vehicles }) { Text("Open Vehicles") }
    }
}

@Composable
private fun SecurityPanels(viewModel: MainViewModel) {
    Panel {
        Text("App lock", style = MaterialTheme.typography.titleMedium)
        Text("Tuck opens with your fingerprint, face or phone PIN.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Lock after leaving the app for", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(15 to "15 seconds", 60 to "1 minute", 300 to "5 minutes").forEach { (seconds, label) ->
                FilterChip(viewModel.lockAfterSeconds == seconds, { viewModel.changeLockAfter(seconds) }, { Text(label) })
            }
        }
    }
    Panel {
        Text("Where your papers are", style = MaterialTheme.typography.titleMedium)
        Text(
            "In this app’s private storage on this phone. Other apps cannot open them, screenshots are blocked, and nothing is uploaded unless you turn on AI or share it.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Tuck report", text))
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
            if (viewModel.sortsWithAi) "AI gives a second opinion on what each paper is."
            else "A small model on this phone gives a second opinion on what each paper is. It works offline and sends nothing anywhere.",
            style = MaterialTheme.typography.bodyMedium, color = quiet,
        )
        if (viewModel.sortsWithAi) {
            Text("Your AI service does this now, so the model on this phone is not used.")
            if (viewModel.modelState is ModelState.Ready) TextButton(onClick = viewModel::deleteModel) { Text("Delete the model (165 MB)") }
        } else when (val state = viewModel.modelState) {
            is ModelState.NotDownloaded -> Button(onClick = { viewModel.downloadModel() }) { Text("Download (165 MB)") }
            is ModelState.Waiting -> {
                Text(if (state.forWifi) "Waiting for Wi-Fi. It starts by itself." else "Waiting for the internet. It starts by itself.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.forWifi) OutlinedButton(onClick = { viewModel.downloadModel(anyNetwork = true) }) { Text("Use mobile data") }
                    TextButton(onClick = viewModel::deleteModel) { Text("Cancel") }
                }
            }
            is ModelState.Downloading -> {
                Text(if (state.percent == 0) "Starting the download…" else "Downloading: ${state.percent}%")
                LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = viewModel::deleteModel) { Text("Cancel") }
            }
            is ModelState.Failed -> {
                Text(state.reason, color = MaterialTheme.colorScheme.error)
                Button(onClick = { viewModel.downloadModel() }) { Text("Try again") }
            }
            is ModelState.Ready -> {
                SwitchRow("Use the model", "Papers waiting in Scan are sorted again when you change this.", viewModel.modelOn, viewModel::useModel)
                TextButton(onClick = viewModel::deleteModel) { Text("Delete the model") }
            }
        }
        if (viewModel.sortsWithAi) Unit
        else if (viewModel.modelHadProblem && !viewModel.modelOn) {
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
    val restore = rememberRestore(viewModel)
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { target = it }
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
            Button(onClick = { create.launch("Tuck backup.tuck") }, enabled = viewModel.documents.isNotEmpty()) { Text("Back up") }
            OutlinedButton(onClick = restore) { Text("Restore") }
        }
    }
    target?.let { uri ->
        PasswordDialog("Choose a backup password", "Without this password the backup cannot be opened, by you or anyone else.", isNew = true, { target = null }) {
            viewModel.backup(uri, it)
            target = null
        }
    }
}

/** Chooses a backup file and asks for its password. [onStart] runs just before the papers come in. */
@Composable
fun rememberRestore(viewModel: MainViewModel, onStart: () -> Unit = {}): () -> Unit {
    var source by remember { mutableStateOf<Uri?>(null) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { source = it }
    source?.let { uri ->
        PasswordDialog("Enter the backup password", "Documents that are already here are kept as they are.", isNew = false, { source = null }) {
            source = null
            onStart()
            viewModel.restore(uri, it)
        }
    }
    return { open.launch(arrayOf("*/*")) }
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
    var sort by remember { mutableStateOf(viewModel.sortChoice) }
    val factory = viewModel.providers.firstOrNull { it.id == id }
    val hint = factory?.modelHint.orEmpty()
    Panel {
        Text("AI (optional)", style = MaterialTheme.typography.titleMedium)
        Text(
            "Uses your own account at an AI service to recognize papers, suggest titles and categories, and answer your questions in Ask Tuck. " +
                "Only text is sent, never the file. ID cards stay on this phone, and your name, ID numbers and phone numbers are hidden. Addresses and other people’s names are not.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ProviderOption("Off", id == AiSettings.OFF) { id = AiSettings.OFF }
        viewModel.providers.forEach { factory -> ProviderOption(factory.displayName, id == factory.id) { id = factory.id } }
        if (id != AiSettings.OFF) {
            OutlinedTextField(
                value = config.apiKey, onValueChange = { config = config.copy(apiKey = it) }, modifier = Modifier.fillMaxWidth(),
                label = { Text("API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
            )
            if (factory?.needsAccount == true) {
                OutlinedTextField(config.account, { config = config.copy(account = it) }, Modifier.fillMaxWidth(), label = { Text("Account ID") }, singleLine = true)
            }
            OutlinedTextField(
                config.model, { config = config.copy(model = it) }, Modifier.fillMaxWidth(), label = { Text("Model") }, singleLine = true,
                supportingText = if (hint.isBlank()) null else ({ Text(hint) }),
            )
            OutlinedTextField(config.baseUrl, { config = config.copy(baseUrl = it) }, Modifier.fillMaxWidth(), label = { Text("Address") }, singleLine = true)
            SwitchRow("Sort scanned papers with it", "Sends the start of each paper’s text, a few papers at a time.", sort) { sort = it }
            viewModel.aiProblem?.let {
                Text("$it Tuck uses its own rules until then, and asks again later. Save to try now.", color = MaterialTheme.colorScheme.error)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { viewModel.saveAi(id, config.trimmed(), sort) }) { Text("Save") }
            if (id != AiSettings.OFF) OutlinedButton(onClick = { viewModel.testAi(id, config.trimmed()) }) { Text("Test") }
        }
    }
}

private fun AiConfig.trimmed() = AiConfig(apiKey.trim(), model.trim(), baseUrl.trim(), account.trim())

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
