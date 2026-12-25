package com.pocketcms.feature.publishing

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import com.pocketcms.core.designsystem.HintCard
import com.pocketcms.domain.usecase.prettyName
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketcms.core.designsystem.SectionCard
import com.pocketcms.domain.model.Conflict
import com.pocketcms.domain.model.Draft
import com.pocketcms.domain.model.DraftStatus
import com.pocketcms.domain.usecase.DiffLine
import com.pocketcms.domain.usecase.LineKind
import com.pocketcms.domain.usecase.defaultCommitMessage
import com.pocketcms.domain.usecase.diffLines

@Composable
fun ChangesScreen(viewModel: ChangesViewModel = hiltViewModel()) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    var history by rememberSaveable { mutableStateOf(false) }
    val project = ui.project
    if (project == null) {
        Text("Add a repository in Projects first.", Modifier.padding(16.dp))
        return
    }
    BackHandler(enabled = history && ui.detail != null) { viewModel.closeCommit() }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !history, onClick = { history = false }, label = { Text("Ready to publish") })
            FilterChip(
                selected = history,
                onClick = { history = true; if (ui.historyPage == 0) viewModel.loadHistory() },
                label = { Text("History") },
            )
        }
        ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (history) History(ui, viewModel) else Pending(ui, viewModel)
    }
}

@Composable
private fun Pending(ui: ChangesUi, viewModel: ChangesViewModel) {
    var open by remember { mutableStateOf<String?>(null) }
    var confirming by remember { mutableStateOf(false) }
    var discarding by remember { mutableStateOf<Draft?>(null) }
    val project = ui.project ?: return
    val selected = ui.selected

    ui.result?.let { result ->
        SectionCard(if (result.commitHash == null) "Already on GitHub" else "Published") {
            result.commitHash?.let { Text("Commit $it") }
            Text(result.message)
            result.paths.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            Text("${ui.drafts.size} unpublished draft(s) remaining.")
        }
    }
    if (ui.conflicts.isNotEmpty()) {
        Text("Nothing was published. These files changed on GitHub:", color = MaterialTheme.colorScheme.error)
        ui.conflicts.forEach { conflict ->
            ConflictCard(conflict, ui.drafts.firstOrNull { it.path == conflict.path }, viewModel)
        }
    }
    if (ui.drafts.isEmpty()) {
        HintCard(Icons.Filled.CheckCircle, "All caught up", "Edits you save appear here, ready to publish.")
        return
    }

    Text(
        if (ui.drafts.size == 1) "1 change ready to publish" else "${ui.drafts.size} changes ready to publish",
        style = MaterialTheme.typography.headlineSmall,
    )
    ui.drafts.forEach { draft ->
        SectionCard(prettyName(draft.path).first) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = draft.path !in ui.excluded,
                    onCheckedChange = { viewModel.toggle(draft.path) },
                    enabled = !ui.busy,
                )
                Column(Modifier.weight(1f).clickable { open = if (open == draft.path) null else draft.path }) {
                    Text("${kindOf(draft)} · tap to see what changed")
                    Text(draft.path, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (open == draft.path) {
                if (draft.status == DraftStatus.DELETED) Text("This file will be deleted.")
                else if (draft.status == DraftStatus.UPLOAD) Text("Image upload.")
                else {
                    val diff = remember(draft) { diffLines(clean(draft.originalSource), clean(draft.modifiedSource)) }
                    if (diff.isEmpty()) Text("No line changes (empty file or line endings only).")
                    else DiffView(diff)
                }
                TextButton(onClick = { discarding = draft }, enabled = !ui.busy) { Text("Discard this change") }
            }
        }
    }

    val suggestion = defaultCommitMessage(selected.map { it.path })
    OutlinedTextField(
        value = ui.message,
        onValueChange = viewModel::setMessage,
        label = { Text("Describe your change (optional)") },
        placeholder = { Text(suggestion) },
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = { confirming = true },
        enabled = !ui.busy && selected.isNotEmpty(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text(if (ui.busy) "Publishing…" else "Publish to website") }

    val message = ui.message.ifBlank { suggestion }
    if (confirming) AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text("Publish now?") },
        text = { Text("${selected.size} item(s) go to ${project.repository} (${project.branch}).\n\n$message") },
        confirmButton = { TextButton(onClick = { confirming = false; viewModel.publish(message) }) { Text("Publish") } },
        dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
    )
    discarding?.let { draft ->
        AlertDialog(
            onDismissRequest = { discarding = null },
            title = { Text("Discard change?") },
            text = { Text(draft.path) },
            confirmButton = { TextButton(onClick = { viewModel.discard(draft); discarding = null }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { discarding = null }) { Text("Cancel") } },
        )
    }
}

private fun kindOf(draft: Draft) = when {
    draft.status == DraftStatus.DELETED -> "Delete"
    draft.status == DraftStatus.UPLOAD -> "Upload"
    draft.originalRevision == null -> "New file"
    else -> "Edited"
}

private fun clean(source: String) = source.removePrefix("\uFEFF").replace("\r\n", "\n")

@Composable
private fun ConflictCard(conflict: Conflict, draft: Draft?, viewModel: ChangesViewModel) {
    if (draft == null) return
    SectionCard(conflict.path) {
        val theirs = conflict.remoteText
        when {
            conflict.remoteRevision == null -> Text("Deleted or missing on GitHub.")
            draft.status == DraftStatus.UPLOAD -> Text("A different image is at this path on GitHub.")
            theirs == null -> Text("The GitHub version is binary or too large to show.")
            draft.status == DraftStatus.DELETED -> {
                Text("You are deleting it, but it changed. Current version:")
                DiffView(remember(theirs) { diffLines("", clean(theirs)) })
            }
            else -> {
                Text("Red is GitHub's version, green is yours.")
                DiffView(remember(theirs, draft) { diffLines(clean(theirs), clean(draft.modifiedSource)) })
            }
        }
        TextButton(onClick = { viewModel.keepMine(conflict) }) { Text("Keep mine (then review and publish)") }
        TextButton(onClick = { viewModel.useTheirs(conflict) }) { Text("Use GitHub version (discard mine)") }
    }
}

@Composable
private fun DiffView(lines: List<DiffLine>) {
    Column(Modifier.fillMaxWidth()) {
        lines.take(400).forEach { line ->
            val (mark, background) = when (line.kind) {
                LineKind.ADDED -> "+ " to MaterialTheme.colorScheme.primaryContainer
                LineKind.REMOVED -> "- " to MaterialTheme.colorScheme.errorContainer
                else -> "  " to MaterialTheme.colorScheme.surface
            }
            Text(
                mark + line.text,
                Modifier.fillMaxWidth().background(background),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (lines.size > 400) Text("Showing the first 400 lines of the difference.")
    }
}

@Composable
private fun History(ui: ChangesUi, viewModel: ChangesViewModel) {
    val detail = ui.detail
    if (detail != null) {
        TextButton(onClick = viewModel::closeCommit) { Text("‹ All commits") }
        SectionCard(detail.commit.message) { Text("${detail.commit.hash} · ${detail.author}") }
        detail.files.forEach { file ->
            SectionCard(file.path) {
                Text("${file.status} · +${file.additions} −${file.deletions}")
                file.patch?.let { patch ->
                    Text(
                        patch.lines().take(100).joinToString("\n"),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        return
    }
    ui.history.forEach { commit ->
        Column(Modifier.fillMaxWidth().clickable { viewModel.openCommit(commit.hash) }) {
            Text(commit.message)
            Text(commit.hash, style = MaterialTheme.typography.bodySmall)
        }
    }
    if (ui.historyLoading) Text("Loading…")
    else if (!ui.historyEnded) TextButton(onClick = viewModel::loadHistory) { Text("Load more") }
}
