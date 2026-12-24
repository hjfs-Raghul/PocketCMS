package com.pocketcms.feature.editor

import android.graphics.Typeface
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.pocketcms.domain.model.ContentFormat
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.EditorSearcher
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import io.github.rosemoe.sora.widget.schemes.SchemeDarcula

/** Line numbers, undo/redo and search come from sora-editor. There is no syntax highlighting yet. */
@Composable
internal fun SourceEditor(ui: EditorUi, viewModel: EditorViewModel) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val onChange by rememberUpdatedState<(String) -> Unit> { viewModel.update(it) }
    var editor by remember { mutableStateOf<CodeEditor?>(null) }
    var finding by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    fun search(text: String) {
        query = text
        val target = editor ?: return
        if (text.isEmpty()) target.searcher.stopSearch()
        else target.searcher.search(text, EditorSearcher.SearchOptions(true, false))
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(onClick = { editor?.undo() }) { Text("Undo") }
            TextButton(onClick = { editor?.redo() }) { Text("Redo") }
            TextButton(onClick = { finding = !finding; if (!finding) search("") }) { Text("Find") }
            if (ui.document?.format == ContentFormat.JSON) {
                TextButton(onClick = viewModel::formatSource, enabled = ui.document.error == null) { Text("Format") }
            }
        }
        if (finding) Row(Modifier.padding(horizontal = 16.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = ::search,
                label = { Text("Find") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            // Search runs in the background, so a very early tap can find nothing yet.
            TextButton(onClick = { runCatching { editor?.searcher?.gotoPrevious() } }) { Text("Prev") }
            TextButton(onClick = { runCatching { editor?.searcher?.gotoNext() } }) { Text("Next") }
        }
        ui.document?.error?.let {
            Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
        }
        key(ui.version, dark) {
            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                factory = { context ->
                    CodeEditor(context).apply {
                        setColorScheme(if (dark) SchemeDarcula() else EditorColorScheme())
                        setTypefaceText(Typeface.MONOSPACE)
                        setTypefaceLineNumber(Typeface.MONOSPACE)
                        setTextSize(14f)
                        setText(ui.source)
                        subscribeEvent(ContentChangeEvent::class.java) { _, _ -> onChange(text.toString()) }
                        editor = this
                    }
                },
                onRelease = { it.release() },
            )
        }
    }
}
