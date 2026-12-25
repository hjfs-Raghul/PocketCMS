package com.pocketcms.feature.editor

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.HorizontalDivider
import com.pocketcms.domain.usecase.prettyName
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import com.pocketcms.core.designsystem.RecordForm
import com.pocketcms.domain.cms.EditAction
import com.pocketcms.domain.cms.editActions
import com.pocketcms.domain.cms.fieldFor
import com.pocketcms.domain.cms.initialValues
import com.pocketcms.domain.cms.itemFields
import com.pocketcms.domain.cms.referenceKey
import com.pocketcms.domain.content.ContentEngine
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
        val actions = remember(ui.schema, ui.source) {
            ui.schema?.let { editActions(it, ContentEngine.tree(ui.path, ui.source), bodyBelow = document.body != null) }.orEmpty()
        }
        val lists = actions.filterIsInstance<EditAction.AddItem>().map { it.path }.toSet()
        key(ui.version) {
            document.fields.forEach { field ->
                key(field.path) {
                    val indent = (12 * (field.path.size - 1).coerceAtLeast(0)).dp
                    val config = ui.schema?.let { fieldFor(it, field.path) }
                    val shown = field.copy(
                        label = if (config != null && field.path.last() is String) {
                            // An unlabelled field falls back to its key; make that readable.
                            if (config.label == config.name) prettyName(config.name + ".x").first else config.label
                        } else field.label,
                        type = if (config?.type == "image" && field.type in listOf(FieldType.TEXT, FieldType.LONG_TEXT)) {
                            FieldType.IMAGE
                        } else field.type,
                    )
                    Column(Modifier.fillMaxWidth().padding(start = indent)) {
                        val options = config?.let { it.options.ifEmpty { ui.references[it.referenceKey].orEmpty() } }.orEmpty()
                        if (config != null && !config.list && options.isNotEmpty()) {
                            SelectControl(shown, options, config.optionLabels, viewModel)
                        } else FieldControl(shown, config?.type == "image", ui.media, ui.notice, viewModel)
                        val position = field.path.lastOrNull() as? Int
                        if (position != null && field.path.dropLast(1) in lists) {
                            TextButton(onClick = { viewModel.removeRecord(field.path.dropLast(1), position) }) {
                                Text("Remove ${field.label.lowercase()}")
                            }
                        }
                    }
                }
            }
            actions.forEach { action -> ActionControl(action, ui.references, ui.notice, viewModel) }
            val markdown = document.format != ContentFormat.PLAIN_TEXT
            document.body?.let { BodyEditor(it, markdown, ui.media, ui.notice, viewModel) }
        }
    }
}

@Composable
private fun FieldControl(
    field: Field,
    isImage: Boolean,
    media: List<String>?,
    notice: String?,
    viewModel: EditorViewModel,
) {
    when (field.type) {
        FieldType.GROUP -> Column(Modifier.padding(top = 8.dp)) {
            HorizontalDivider()
            Text(
                field.label,
                Modifier.padding(top = 12.dp),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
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
        FieldType.LIST -> ListControl(field, isImage, media, notice, viewModel)
        FieldType.DATE -> DateControl(field, viewModel)
        FieldType.IMAGE -> {
            var picking by rememberSaveable { mutableStateOf(false) }
            // Keyed on the value so a picked image shows in the text field.
            key(field.value) {
                TextControl(field.label, field.value, field.type) { viewModel.setField(field.path, it) }
            }
            TextButton(onClick = { picking = true; viewModel.loadMedia() }) { Text("Choose image") }
            if (picking) MediaPicker(media, notice, false, viewModel, {
                viewModel.setField(field.path, it.first())
                picking = false
            }) { picking = false }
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
private fun ListControl(
    field: Field,
    isImage: Boolean,
    media: List<String>?,
    notice: String?,
    viewModel: EditorViewModel,
) {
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
    if (field.listEditable && isImage) {
        var picking by rememberSaveable { mutableStateOf(false) }
        TextButton(onClick = { picking = true; viewModel.loadMedia() }) { Text("Choose images") }
        if (picking) MediaPicker(media, notice, true, viewModel, { paths ->
            paths.forEach { viewModel.addItem(field.path, it) }
            picking = false
        }) { picking = false }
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
    notice: String?,
    viewModel: EditorViewModel,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    var value by remember { mutableStateOf(TextFieldValue(body)) }
    fun push(next: TextFieldValue) {
        val changed = next.text != value.text
        value = next
        if (changed) viewModel.setBody(next.text)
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
        TextButton(onClick = { picking = true; viewModel.loadMedia() }) { Text("Image") }
    }
    if (picking) MediaPicker(media, notice, false, viewModel, {
        wrap("![", "](${it.first()})")
        picking = false
    }) { picking = false }
    OutlinedTextField(
        value = value,
        onValueChange = ::push,
        minLines = 10,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Files come from the phone's file selector, or from images already on the site. */
@Composable
private fun MediaPicker(
    media: List<String>?,
    notice: String?,
    multiple: Boolean,
    viewModel: EditorViewModel,
    onPick: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var adding by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(listOf<String>()) }
    fun upload(uris: List<Uri>) {
        if (uris.isEmpty()) return
        adding = true
        viewModel.uploadImages(context, uris) { paths ->
            adding = false
            if (paths.isNotEmpty()) onPick(paths)
        }
    }
    val one = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { upload(listOfNotNull(it)) }
    val many = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { upload(it) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (multiple) "Choose images" else "Choose image") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Button(
                    onClick = { if (multiple) many.launch("image/*") else one.launch("image/*") },
                    enabled = !adding,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (adding) "Adding…" else "Browse phone") }
                notice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text("Already on the site", style = MaterialTheme.typography.titleMedium)
                when {
                    media == null -> Text("Loading…")
                    media.isEmpty() -> Text("No images yet.")
                    else -> media.forEach { path ->
                        if (multiple) Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = path in selected,
                                onCheckedChange = { selected = if (it) selected + path else selected - path },
                            )
                            Text(path)
                        } else TextButton(onClick = { onPick(listOf(path)) }) { Text(path) }
                    }
                }
            }
        },
        confirmButton = {
            if (multiple) TextButton(onClick = { onPick(selected) }, enabled = selected.isNotEmpty()) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SelectControl(field: Field, options: List<String>, labels: Map<String, String>, viewModel: EditorViewModel) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(field.label, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { open = true }) { Text((labels[field.value] ?: field.value).ifEmpty { "Choose" } + " ▾") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(labels[option] ?: option) },
                    onClick = { viewModel.setField(field.path, option); open = false },
                )
            }
        }
    }
}

@Composable
private fun ActionControl(
    action: EditAction,
    references: Map<String, List<String>>,
    notice: String?,
    viewModel: EditorViewModel,
) {
    val where = action.path.joinToString(" › ") { if (it is Int) "${it + 1}" else it.toString() }
    val suffix = if (where.isEmpty()) "" else " ($where)"
    when (action) {
        is EditAction.AddField ->
            TextButton(onClick = { viewModel.addField(action) }) { Text("Add field: ${action.field.label}$suffix") }
        is EditAction.AddItem -> {
            var adding by remember { mutableStateOf(false) }
            TextButton(onClick = { adding = true }) { Text("Add item$suffix") }
            if (!adding) return
            val fields = action.field?.let { itemFields(it) } ?: action.fields
            var values by remember { mutableStateOf(initialValues(fields)) }
            AlertDialog(
                onDismissRequest = { adding = false },
                title = { Text(action.field?.label ?: "New item") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        notice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        RecordForm(fields, values, references) { values = it }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { if (viewModel.addRecord(action, values)) adding = false }) { Text("Add") }
                },
                dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } },
            )
        }
    }
}
