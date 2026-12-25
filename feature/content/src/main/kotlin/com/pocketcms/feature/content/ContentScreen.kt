package com.pocketcms.feature.content

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketcms.core.designsystem.LoadingState
import com.pocketcms.core.designsystem.RecordForm
import com.pocketcms.domain.cms.CmsField
import com.pocketcms.domain.cms.initialValues
import com.pocketcms.domain.cms.itemFields
import com.pocketcms.domain.model.Project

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
            ui.creating -> EntryForm(
                ui.listField?.let { itemFields(it) } ?: item.fields,
                ui.references,
                ui.loading,
            ) { viewModel.submit(it) }
            else -> {
                Text(item.label, style = MaterialTheme.typography.titleLarge)
                if (item.isCollection) {
                    Text(ui.folder, style = MaterialTheme.typography.bodySmall)
                    if (item.canCreate) {
                        Button(onClick = { viewModel.startCreating() }, enabled = !ui.loading && item.fields.isNotEmpty()) {
                            Text("New entry")
                        }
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
                    if (!item.list && !item.path.endsWith(".toml")) {
                        item.fields.filter { it.isRecord && it.list }.forEach { field ->
                            TextButton(onClick = { viewModel.startCreating(field) }) { Text("Add to ${field.label}") }
                        }
                    }
                    if (item.list && item.fields.isNotEmpty()) {
                        TextButton(onClick = { viewModel.startCreating() }) { Text("Add entry") }
                    }
                }
            }
        }
    }
}

@Composable
private fun EntryForm(
    fields: List<CmsField>,
    references: Map<String, List<String>>,
    busy: Boolean,
    onSubmit: (Map<String, Any?>) -> Unit,
) {
    var values by remember(fields) { mutableStateOf(initialValues(fields)) }
    RecordForm(fields, values, references) { values = it }
    Button(onClick = { onSubmit(values) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
        Text("Create draft")
    }
}
