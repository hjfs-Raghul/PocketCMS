package com.pocketcms.feature.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketcms.core.designsystem.LoadingState
import com.pocketcms.domain.model.ContentFormat
import com.pocketcms.domain.model.Project

@Composable
fun EditorScreen(project: Project, path: String, onClose: () -> Unit, viewModel: EditorViewModel = hiltViewModel()) {
    LaunchedEffect(project.id, project.branch, path) { viewModel.open(project, path) }
    val ui by viewModel.state.collectAsStateWithLifecycle()
    var confirmDiscard by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row { TextButton(onClick = onClose) { Text("‹ Back") } }
        Text(
            path,
            Modifier.padding(horizontal = 16.dp),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // The view model may still hold the previously opened file for one frame.
        if (ui.path != path || ui.loading) {
            LoadingState()
            return@Column
        }
        ui.error?.let {
            Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = viewModel::reload) { Text("Retry") }
            return@Column
        }
        val document = ui.document ?: return@Column

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = ui.mode == EditorMode.VISUAL,
                enabled = document.visualBlocked == null,
                onClick = { viewModel.setMode(EditorMode.VISUAL) },
                label = { Text("Visual") },
            )
            FilterChip(
                selected = ui.mode == EditorMode.SOURCE,
                onClick = { viewModel.setMode(EditorMode.SOURCE) },
                label = { Text("Source") },
            )
            if (document.format == ContentFormat.MARKDOWN || document.format == ContentFormat.MARKDOWN_FRONT_MATTER) {
                FilterChip(
                    selected = ui.mode == EditorMode.PREVIEW,
                    onClick = { viewModel.setMode(EditorMode.PREVIEW) },
                    label = { Text("Preview") },
                )
            }
            TextButton(onClick = { confirmDiscard = true }, enabled = ui.changed) { Text("Discard") }
        }
        val status = buildString {
            append(if (ui.changed) "Draft saved on this device · not published" else "No changes")
            if (ui.fromCache) append(" · offline copy")
        }
        Text(status, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
        listOfNotNull(
            "The file changed on GitHub after this draft was started.".takeIf { ui.remoteChanged },
            document.visualBlocked,
            ui.notice,
        ).forEach {
            Text(
                it,
                Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        if (ui.mode == EditorMode.PREVIEW) {
            PreviewPane(document, ui.website)
        } else if (ui.mode == EditorMode.VISUAL && document.visualBlocked == null) {
            VisualEditor(ui, viewModel)
        } else {
            SourceEditor(ui, viewModel)
        }
    }

    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { Text("Discard draft?") },
        text = { Text("Your unpublished changes to this file will be lost.") },
        confirmButton = {
            TextButton(onClick = { confirmDiscard = false; viewModel.discard() }) { Text("Discard") }
        },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Cancel") } },
    )
}
