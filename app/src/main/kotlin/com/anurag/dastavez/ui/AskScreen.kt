package com.anurag.dastavez.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anurag.dastavez.core.agent.AgentStep

private val examples = listOf("When does my bike insurance end?", "Which papers expire this year?", "Which papers do I have for a new job?")

/** The way in from Home. Only shown when an AI service is set up. */
@Composable
fun AskCard(onClick: () -> Unit) = SoftCard(Modifier.fillMaxWidth().padding(top = 12.dp), onClick = onClick) {
    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IconTile(Icons.Outlined.AutoAwesome, MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text("Ask Tuck", style = MaterialTheme.typography.titleMedium)
            Text("Questions about your papers", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
    }
}

@Composable
fun AskScreen(viewModel: MainViewModel) {
    val questions = viewModel.asked
    val list = rememberLazyListState()
    val last = questions.lastOrNull()
    LaunchedEffect(questions.size, last?.steps?.size, last?.isOpen) { if (questions.isNotEmpty()) list.animateScrollToItem(questions.lastIndex) }
    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenHeader("Ask Tuck", onBack = { viewModel.screen = Screen.Home }) {
            if (questions.isNotEmpty()) TextButton(onClick = viewModel::clearQuestions) { Text("Clear") }
        }
        if (!viewModel.aiReady) {
            EmptyMessage(
                "Needs an AI service", "Add your own key in Settings, and Tuck can answer questions about your papers.",
                icon = Icons.Outlined.AutoAwesome, action = "Open settings", onAction = { viewModel.screen = Screen.SettingsPage(SettingsGroup.ADVANCED) },
            )
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, contentPadding = PaddingValues(20.dp, 4.dp, 20.dp, 16.dp)) {
                if (questions.isEmpty()) item { Start(viewModel) }
                items(questions) { Exchange(viewModel, it) }
            }
            QuestionField(viewModel)
        }
    }
}

@Composable
private fun Start(viewModel: MainViewModel) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    EmptyMessage(
        "What do you want to know?",
        "Your AI service gets the list of your papers and reads the ones it needs. ID cards stay on this phone.",
        icon = Icons.Outlined.AutoAwesome,
    )
    examples.forEach { example ->
        SoftCard(Modifier.fillMaxWidth(), onClick = { viewModel.ask(example) }) {
            Text(example, Modifier.padding(16.dp, 14.dp), color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** The question on the right, then what was done for it, the answer and the papers it comes from. */
@Composable
private fun Exchange(viewModel: MainViewModel, asked: AskedQuestion) = Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
    Surface(
        Modifier.align(Alignment.End).padding(start = 48.dp), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primary,
    ) { Text(asked.question, Modifier.padding(14.dp, 10.dp), color = MaterialTheme.colorScheme.onPrimary) }
    Column(Modifier.padding(top = 10.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        asked.steps.forEach { Step(it) }
        if (asked.isOpen) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Text("Thinking…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    asked.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    asked.answer?.let { answer ->
        SoftCard(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
            SelectionContainer { Text(answer, Modifier.padding(16.dp, 14.dp)) }
        }
        asked.papers.mapNotNull { id -> viewModel.documents.firstOrNull { it.id == id } }.forEach { DocumentRow(viewModel, it, Screen.Ask) }
    }
}

@Composable
private fun Step(step: AgentStep) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Icon(if (step is AgentStep.Searching) Icons.Outlined.Search else Icons.Outlined.Description, null, Modifier.size(16.dp), tint = color)
    Text(
        when (step) {
            is AgentStep.Searching -> "Searched for “${step.words}”"
            is AgentStep.Reading -> "Opened ${step.title}"
        },
        style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun QuestionField(viewModel: MainViewModel) {
    var text by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val ready = text.isNotBlank() && !viewModel.isAsking
    fun send() {
        if (!ready) return
        viewModel.ask(text)
        text = ""
        focus.clearFocus() // Closes the keyboard, which would cover half of the answer.
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 12.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Ask about your papers") },
                maxLines = 4, shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
                trailingIcon = {
                    IconButton(onClick = { send() }, enabled = ready) {
                        Icon(Icons.AutoMirrored.Outlined.Send, "Ask", tint = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                    }
                },
            )
            Text(
                "AI can be wrong. Open the paper to be sure.", Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
