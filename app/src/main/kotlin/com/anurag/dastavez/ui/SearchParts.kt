package com.anurag.dastavez.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anurag.dastavez.core.search.Age
import com.anurag.dastavez.core.search.FileKind
import com.anurag.dastavez.core.search.PaperState
import com.anurag.dastavez.core.search.SearchFilter

@Composable
fun SearchField(value: String, hint: String, onChange: (String) -> Unit, extra: @Composable () -> Unit = {}) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Outlined.Search, null) },
        trailingIcon = {
            Row {
                if (value.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Outlined.Close, "Clear search") }
                extra()
            }
        },
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedBorderColor = Color.Transparent,
        ),
    )
}

/** What a filter can be set to, each with the text to show, such as "Bike" to "Bike (12)". */
typealias Choices<T> = List<Pair<T, String>>

/** Every value with its count, the most frequent first. */
fun choicesOf(values: List<String>): Choices<String> =
    values.filter { it.isNotBlank() }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key to "${it.key} (${it.value})" }

/** One line of filters. A list only shows the ones it can use. */
@Composable
fun FilterRow(
    filter: SearchFilter,
    onChange: (SearchFilter) -> Unit,
    categories: Choices<String>,
    types: Choices<String>,
    folders: Choices<String> = emptyList(),
    offerMine: Boolean = false,
    offerState: Boolean = false,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (offerMine) FilterChip(filter.onlyMine, { onChange(filter.copy(onlyMine = !filter.onlyMine)) }, { Text("Has my name") })
        FilterMenu("Category", categories, filter.category) { onChange(filter.copy(category = it, type = null)) }
        if (types.isNotEmpty()) FilterMenu("Paper", types, filter.type) { onChange(filter.copy(type = it)) }
        FilterMenu("File type", FileKind.entries.map { it to it.label }, filter.kind) { onChange(filter.copy(kind = it)) }
        FilterMenu("Date", Age.entries.map { it to it.label }, filter.age) { onChange(filter.copy(age = it)) }
        if (folders.isNotEmpty()) FilterMenu("Folder", folders, filter.folder) { onChange(filter.copy(folder = it)) }
        if (offerState) FilterMenu("Status", PaperState.entries.map { it to it.label }, filter.state) { onChange(filter.copy(state = it)) }
        if (filter.isActive) TextButton(onClick = { onChange(SearchFilter()) }) { Text("Clear") }
    }
}

@Composable
private fun <T> FilterMenu(name: String, choices: Choices<T>, selected: T?, onSelect: (T?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = selected != null,
            onClick = { open = true },
            label = { Text(choices.firstOrNull { it.first == selected }?.second ?: name, maxLines = 1) },
            trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, null, Modifier.size(20.dp)) },
        )
        DropdownMenu(open, onDismissRequest = { open = false }) {
            if (selected != null) DropdownMenuItem(text = { Text("Any") }, onClick = { open = false; onSelect(null) })
            choices.forEach { (choice, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onSelect(choice) })
            }
        }
    }
}
