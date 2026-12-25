package com.pocketcms.feature.content

import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import com.pocketcms.core.designsystem.HintCard
import com.pocketcms.core.designsystem.ItemCard
import com.pocketcms.core.designsystem.Tint
import com.pocketcms.domain.usecase.prettyName
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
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

    var query by remember(item, ui.folder) { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (item != null) TextButton(onClick = viewModel::back) { Text("‹ Back") }
        ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        val config = ui.config
        when {
            item == null -> {
                Text("What would you like to edit?", style = MaterialTheme.typography.headlineSmall)
                if (ui.loading) CircularProgressIndicator()
                else if (config == null && ui.error == null) {
                    HintCard(
                        Icons.AutoMirrored.Filled.Article,
                        "No content types yet",
                        "Add a .pages.yml file to describe your posts and pages. You can still edit files in the Files tab.",
                    ) {
                        Button(onClick = { viewModel.createStarterConfig() }) { Text("Set up content types") }
                    }
                }
                config?.content?.forEach { content ->
                    ItemCard(
                        title = content.label,
                        subtitle = if (content.isCollection) "Add and edit entries" else "Edit this page",
                        icon = if (content.isCollection) Icons.AutoMirrored.Filled.Article else Icons.Filled.Description,
                        tint = if (content.isCollection) Tint.PRIMARY else Tint.SECONDARY,
                        onClick = { viewModel.select(content) },
                    )
                }
                Row {
                    TextButton(onClick = { viewModel.reload() }) { Text("Reload") }
                    if (config != null) TextButton(onClick = { viewModel.open(".pages.yml") }) { Text("Content settings") }
                }
            }
            ui.creating -> {
                Text("New ${item.label}", style = MaterialTheme.typography.headlineSmall)
                EntryForm(
                    ui.listField?.let { itemFields(it) } ?: item.fields,
                    ui.references,
                    ui.loading,
                ) { viewModel.submit(it) }
            }
            else -> {
                Text(item.label, style = MaterialTheme.typography.headlineSmall)
                if (item.isCollection) {
                    if (item.canCreate && item.fields.isNotEmpty()) {
                        Button(
                            onClick = { viewModel.startCreating() },
                            enabled = !ui.loading,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("+ New entry") }
                    }
                    if (ui.entries.size > 5) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            label = { Text("Search") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (ui.loading) CircularProgressIndicator()
                    else if (ui.entries.isEmpty()) {
                        HintCard(Icons.AutoMirrored.Filled.Article, "Nothing published yet", "New entries appear here once you publish them.")
                    }
                    ui.entries.filter { it.name.replace('-', ' ').contains(query.trim().replace('-', ' '), true) }.forEach { entry ->
                        val (title, date) = prettyName(entry.name)
                        ItemCard(
                            title = title,
                            subtitle = if (entry.isDirectory) "Folder" else date,
                            icon = if (entry.isDirectory) Icons.Filled.Folder else Icons.Filled.Description,
                            onClick = { if (entry.isDirectory) viewModel.openFolder(entry.path) else viewModel.open(entry.path) },
                        )
                    }
                } else {
                    Button(onClick = { viewModel.open(item.path) }, modifier = Modifier.fillMaxWidth()) { Text("Edit") }
                    if (!item.list && !item.path.endsWith(".toml")) {
                        item.fields.filter { it.isRecord && it.list }.forEach { field ->
                            OutlinedButton(
                                onClick = { viewModel.startCreating(field) },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("+ Add to ${field.label}") }
                        }
                    }
                    if (item.list && item.fields.isNotEmpty()) {
                        OutlinedButton(onClick = { viewModel.startCreating() }, modifier = Modifier.fillMaxWidth()) {
                            Text("+ Add entry")
                        }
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
        Text("Save draft")
    }
}
