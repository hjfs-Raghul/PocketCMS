package com.pocketcms.feature.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import com.pocketcms.domain.usecase.prettyName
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
        val (title, date) = prettyName(path)
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
            Column {
                Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(date ?: path, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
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
                label = { Text("Edit") },
            )
            FilterChip(
                selected = ui.mode == EditorMode.SOURCE,
                onClick = { viewModel.setMode(EditorMode.SOURCE) },
                label = { Text("Code") },
            )
            if (document.format == ContentFormat.MARKDOWN || document.format == ContentFormat.MARKDOWN_FRONT_MATTER) {
                FilterChip(
                    selected = ui.mode == EditorMode.PREVIEW,
                    onClick = { viewModel.setMode(EditorMode.PREVIEW) },
                    label = { Text("Preview") },
                )
            }
        }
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

        Box(Modifier.weight(1f)) {
            if (ui.mode == EditorMode.PREVIEW) {
                PreviewPane(document, ui.website)
            } else if (ui.mode == EditorMode.VISUAL && document.visualBlocked == null) {
                VisualEditor(ui, viewModel)
            } else {
                SourceEditor(ui, viewModel)
            }
        }
        Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val status = if (ui.changed) "Draft saved" else "No changes"
                Text(
                    if (ui.fromCache) "$status · offline copy" else status,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = { confirmDiscard = true }, enabled = ui.changed) { Text("Discard") }
                Button(onClick = onClose) { Text("Done") }
            }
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
