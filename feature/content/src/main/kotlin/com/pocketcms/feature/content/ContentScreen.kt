package com.pocketcms.feature.content

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketcms.core.designsystem.LoadingState
import com.pocketcms.domain.cms.CmsField
import com.pocketcms.domain.model.Project
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ContentScreen(
    editor: @Composable (Project, String, () -> Unit) -> Unit,
    viewModel: ContentViewModel = hiltViewModel(),
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val project = ui.project
    if (project == null) {
        if (ui.loading) LoadingState() else Text("Add a repository in Projects first.", Modifier.padding(16.dp))
        return
    }
    BackHandler(enabled = ui.openPath != null || ui.selected != null) { viewModel.back() }
    val openPath = ui.openPath
    if (openPath != null) {
        editor(project, openPath, viewModel::back)
        return
    }
    val item = ui.selected

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (item != null) TextButton(onClick = viewModel::back) { Text("‹ Back") }
        ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        val config = ui.config
        when {
            item == null -> {
                TextButton(onClick = { viewModel.reload() }) { Text("Reload") }
                if (ui.loading) Text("Loading…")
                else if (config == null && ui.error == null) {
                    Text("This repository has no .pages.yml, so there are no content types yet.")
                    Text("Edit files in the Files tab, or start a configuration and adjust its folders.")
                    Button(onClick = { viewModel.createStarterConfig() }) { Text("Create starter .pages.yml") }
                }
                config?.content?.forEach { content ->
                    ListItem(
                        headlineContent = { Text(content.label) },
                        supportingContent = { Text("${if (content.isCollection) "Collection" else "File"} · ${content.path}") },
                        modifier = Modifier.clickable { viewModel.select(content) },
                    )
                }
                if (config != null) TextButton(onClick = { viewModel.open(".pages.yml") }) { Text("Edit .pages.yml") }
            }
            ui.creating -> EntryForm(item.fields, ui.loading) { viewModel.submit(it) }
            else -> {
                Text(item.label, style = MaterialTheme.typography.titleLarge)
                if (item.isCollection) {
                    Text(ui.folder, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { viewModel.startCreating() }, enabled = !ui.loading && item.fields.isNotEmpty()) {
                        Text("New entry")
                    }
                    if (item.fields.isEmpty()) Text("No fields are defined, so use Files to add entries.")
                    if (ui.loading) Text("Loading…") else if (ui.entries.isEmpty()) Text("No published entries yet.")
                    ui.entries.forEach { entry ->
                        ListItem(
                            headlineContent = { Text(entry.name) },
                            supportingContent = { if (entry.isDirectory) Text("Folder") },
                            modifier = Modifier.clickable {
                                if (entry.isDirectory) viewModel.openFolder(entry.path) else viewModel.open(entry.path)
                            },
                        )
                    }
                    Text("New entries appear here after publishing. Find drafts in Changes.")
                } else {
                    Button(onClick = { viewModel.open(item.path) }) { Text("Edit") }
                    if (item.list && item.fields.isNotEmpty()) {
                        TextButton(onClick = { viewModel.startCreating() }) { Text("Add entry") }
                    }
                }
            }
        }
    }
}

@Composable
private fun EntryForm(fields: List<CmsField>, busy: Boolean, onSubmit: (Map<String, String>) -> Unit) {
    val values = remember(fields) {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        mutableStateMapOf<String, String>().apply {
            fun fill(list: List<CmsField>, prefix: String) {
                list.forEach {
                    if (it.type == "object" && !it.list) fill(it.fields, "$prefix${it.name}.")
                    else put(prefix + it.name, it.default.ifEmpty { if (it.type == "date") today else "" })
                }
            }
            fill(fields, "")
        }
    }
    FormFields(fields, "", values)
    Button(onClick = { onSubmit(values.toMap()) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
        Text("Create draft")
    }
}

@Composable
private fun FormFields(fields: List<CmsField>, prefix: String, values: MutableMap<String, String>) {
    fields.forEach { field ->
        val key = prefix + field.name
        val label = field.label + if (field.required) " *" else ""
        val value = values[key].orEmpty()
        when {
            field.type == "object" && !field.list -> {
                Text(label, style = MaterialTheme.typography.titleMedium)
                FormFields(field.fields, "$key.", values)
            }
            field.type == "object" || field.type == "block" ->
                Text("$label: add in Source mode after creating.", style = MaterialTheme.typography.bodySmall)
            field.type == "boolean" -> Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label)
                Switch(checked = value == "true", onCheckedChange = { values[key] = it.toString() })
            }
            field.options.isNotEmpty() && !field.list -> {
                Text(label)
                Row(Modifier.fillMaxWidth()) {
                    Column {
                        field.options.forEach { option ->
                            TextButton(onClick = { values[key] = option }) {
                                Text(if (option == value) "● $option" else "○ $option")
                            }
                        }
                    }
                }
            }
            else -> {
                val long = field.list || field.name == "body" || field.type in listOf("text", "rich-text", "code")
                OutlinedTextField(
                    value = value,
                    onValueChange = { values[key] = it },
                    label = {
                        Text(
                            when {
                                field.list -> "$label (one per line)"
                                field.type == "date" -> "$label (yyyy-mm-dd)"
                                field.type == "image" -> "$label (image path)"
                                else -> label
                            },
                        )
                    },
                    singleLine = !long,
                    minLines = if (long) 3 else 1,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
