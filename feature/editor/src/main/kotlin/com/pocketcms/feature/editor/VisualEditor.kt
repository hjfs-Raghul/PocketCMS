package com.pocketcms.feature.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.pocketcms.domain.content.Field
import com.pocketcms.domain.content.FieldType
import com.pocketcms.domain.model.ContentFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@Composable
internal fun VisualEditor(ui: EditorUi, viewModel: EditorViewModel) {
    val document = ui.document ?: return
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        key(ui.version) {
            document.fields.forEach { field ->
                key(field.path) {
                    val indent = (12 * (field.path.size - 1).coerceAtLeast(0)).dp
                    Column(Modifier.fillMaxWidth().padding(start = indent)) { FieldControl(field, ui.media, viewModel) }
                }
            }
            val markdown = document.format != ContentFormat.PLAIN_TEXT
            document.body?.let { BodyEditor(it, markdown, ui.media, viewModel::loadMedia, viewModel::setBody) }
        }
    }
}

@Composable
private fun FieldControl(field: Field, media: List<String>?, viewModel: EditorViewModel) {
    when (field.type) {
        FieldType.GROUP -> Text(field.label, style = MaterialTheme.typography.titleMedium)
        FieldType.LOCKED -> Text("${field.label}: edit in Source mode", style = MaterialTheme.typography.bodySmall)
        FieldType.BOOLEAN -> Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val on = field.value.lowercase() in listOf("true", "yes", "on")
            Text(field.label)
            Switch(checked = on, onCheckedChange = { viewModel.setField(field.path, it.toString()) })
        }
        FieldType.LIST -> ListControl(field, viewModel)
        FieldType.DATE -> DateControl(field, viewModel)
        FieldType.IMAGE -> {
            var picking by remember { mutableStateOf(false) }
            // Keyed on the value so a picked image shows in the text field.
            key(field.value) {
                TextControl(field.label, field.value, field.type) { viewModel.setField(field.path, it) }
            }
            TextButton(onClick = { picking = true; viewModel.loadMedia() }) { Text("Choose from media") }
            if (picking) MediaPicker(media, { viewModel.setField(field.path, it); picking = false }) { picking = false }
        }
        else -> TextControl(field.label, field.value, field.type) { viewModel.setField(field.path, it) }
    }
}

/** Keeps what was typed even while it is not yet a valid value, for example "-" in a number. */
@Composable
private fun TextControl(label: String, value: String, type: FieldType, onChange: (String) -> Boolean) {
    var text by remember { mutableStateOf(value) }
    var rejected by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            rejected = !onChange(it)
        },
        label = { Text(if (type == FieldType.IMAGE) "$label (image path)" else label) },
        isError = rejected,
        supportingText = if (rejected) ({ Text("Not saved: not a valid value for this field.") }) else null,
        singleLine = type != FieldType.LONG_TEXT,
        minLines = if (type == FieldType.LONG_TEXT) 3 else 1,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (type == FieldType.NUMBER) KeyboardType.Ascii else KeyboardType.Text,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateControl(field: Field, viewModel: EditorViewModel) {
    var picking by remember { mutableStateOf(false) }
    Column {
        Text(field.label, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { picking = true }) { Text(field.value) }
    }
    if (!picking) return
    val initial = runCatching {
        LocalDate.parse(field.value).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }.getOrNull()
    val picker = rememberDatePickerState(initialSelectedDateMillis = initial)
    DatePickerDialog(
        onDismissRequest = { picking = false },
        confirmButton = {
            TextButton(onClick = {
                picker.selectedDateMillis?.let {
                    val date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                    viewModel.setField(field.path, date.toString())
                }
                picking = false
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } },
    ) { DatePicker(picker) }
}

@Composable
private fun ListControl(field: Field, viewModel: EditorViewModel) {
    Text(field.label, style = MaterialTheme.typography.titleMedium)
    field.items.forEachIndexed { index, item ->
        TextControl("${field.label} ${index + 1}", item, FieldType.TEXT) { viewModel.setField(field.path + index, it) }
        if (field.listEditable) Row {
            TextButton(onClick = { viewModel.moveItem(field.path, index, index - 1) }, enabled = index > 0) {
                Text("Up")
            }
            TextButton(
                onClick = { viewModel.moveItem(field.path, index, index + 1) },
                enabled = index < field.items.lastIndex,
            ) { Text("Down") }
            TextButton(onClick = { viewModel.removeItem(field.path, index) }) { Text("Remove") }
        }
    }
    if (field.listEditable) {
        var added by remember { mutableStateOf("") }
        OutlinedTextField(
            value = added,
            onValueChange = { added = it },
            label = { Text("New item") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(
            onClick = { if (viewModel.addItem(field.path, added)) added = "" },
            enabled = added.isNotBlank(),
        ) { Text("Add item") }
    } else {
        Text("Add, remove and reorder in Source mode.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun BodyEditor(
    body: String,
    markdown: Boolean,
    media: List<String>?,
    loadMedia: () -> Unit,
    onChange: (String) -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    var value by remember { mutableStateOf(TextFieldValue(body)) }
    fun push(next: TextFieldValue) {
        val changed = next.text != value.text
        value = next
        if (changed) onChange(next.text)
    }
    /** Wraps the selection, or places the cursor between the markers. */
    fun wrap(before: String, after: String) {
        val range = value.selection
        val selected = value.text.substring(range.min, range.max)
        val text = value.text.replaceRange(range.min, range.max, before + selected + after)
        push(TextFieldValue(text, TextRange(range.min + before.length, range.min + before.length + selected.length)))
    }
    fun prefixLine(prefix: String) {
        val cursor = value.selection.min
        val start = value.text.lastIndexOf('\n', cursor - 1).let { if (cursor == 0) 0 else it + 1 }
        val text = value.text.substring(0, start) + prefix + value.text.substring(start)
        push(TextFieldValue(text, TextRange(cursor + prefix.length)))
    }
    Text("Body", style = MaterialTheme.typography.titleMedium)
    if (markdown) Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton(onClick = { wrap("**", "**") }) { Text("Bold") }
        TextButton(onClick = { wrap("_", "_") }) { Text("Italic") }
        TextButton(onClick = { prefixLine("## ") }) { Text("Heading") }
        TextButton(onClick = { prefixLine("- ") }) { Text("List") }
        TextButton(onClick = { wrap("[", "](url)") }) { Text("Link") }
        TextButton(onClick = { picking = true; loadMedia() }) { Text("Image") }
    }
    if (picking) MediaPicker(media, { wrap("![", "]($it)"); picking = false }) { picking = false }
    OutlinedTextField(
        value = value,
        onValueChange = ::push,
        minLines = 10,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun MediaPicker(media: List<String>?, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose image") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when {
                    media == null -> Text("Loading…")
                    media.isEmpty() -> Text("No images found. Set a folder on the Media tab.")
                    else -> media.forEach { path -> TextButton(onClick = { onPick(path) }) { Text(path) } }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
