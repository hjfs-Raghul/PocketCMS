package com.pocketcms.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pocketcms.domain.cms.CmsField
import com.pocketcms.domain.cms.initialValues
import com.pocketcms.domain.cms.referenceKey

/** A form for any configured fields, nested to any depth. [values] mirrors the shape of [fields]. */
@Composable
fun RecordForm(
    fields: List<CmsField>,
    values: Map<String, Any?>,
    references: Map<String, List<String>>,
    onChange: (Map<String, Any?>) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        fields.forEach { field ->
            FieldInput(field, values[field.name], references) { onChange(values + (field.name to it)) }
        }
    }
}

@Suppress("UNCHECKED_CAST")
private fun asRecord(value: Any?) = (value as? Map<String, Any?>).orEmpty()

@Composable
private fun FieldInput(field: CmsField, value: Any?, references: Map<String, List<String>>, onChange: (Any?) -> Unit) {
    val label = field.label + if (field.required) " *" else ""
    val options = field.options.ifEmpty { references[field.referenceKey].orEmpty() }
    when {
        field.isRecord && field.list -> RecordList(field, label, value, references, onChange)
        field.type == "object" -> {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Column(Modifier.padding(start = 12.dp)) {
                RecordForm(field.fields, asRecord(value), references, onChange)
            }
        }
        field.type == "block" -> {
            val current = asRecord(value)
            val shape = field.blocks.firstOrNull { it.name == current[field.blockKey] }
            Text(label, style = MaterialTheme.typography.titleMedium)
            Choice(shape?.label, field.blocks.map { it.name to it.label }) { name ->
                val next = field.blocks.first { it.name == name }
                onChange(initialValues(next.fields) + (field.blockKey to name))
            }
            if (shape != null) RecordForm(shape.fields, current, references) { onChange(it) }
        }
        field.type == "boolean" -> Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label)
            Switch(checked = value == "true", onCheckedChange = { onChange(it.toString()) })
        }
        options.isNotEmpty() && field.list -> {
            val chosen = (value as? List<*>).orEmpty().map { it.toString() }
            Text(label)
            options.forEach { option ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = option in chosen,
                        onCheckedChange = { onChange(if (it) chosen + option else chosen - option) },
                    )
                    Text(field.optionLabels[option] ?: option)
                }
            }
        }
        options.isNotEmpty() -> {
            val text = value?.toString().orEmpty()
            Text(label)
            Choice(text.ifEmpty { null }?.let { field.optionLabels[it] ?: it }, options.map { it to (field.optionLabels[it] ?: it) }) {
                onChange(it)
            }
        }
        else -> {
            val long = field.list || field.type in listOf("text", "rich-text", "code")
            val typed = (value as? List<*>)?.joinToString("\n") ?: value as? String ?: ""
            OutlinedTextField(
                value = typed,
                onValueChange = { onChange(it) },
                enabled = !field.readonly,
                label = {
                    Text(
                        when {
                            field.list -> "$label (one per line)"
                            field.type == "date" -> "$label (${field.dateFormat.ifEmpty { "yyyy-MM-dd" }})"
                            field.type == "image" || field.type == "file" -> "$label (path)"
                            else -> label
                        },
                    )
                },
                singleLine = !long,
                minLines = if (long) 3 else 1,
                modifier = Modifier.fillMaxWidth(),
            )
            if (field.type == "image" && !field.readonly) {
                val label = if (field.list) "Choose images" else "Choose image"
                LocalImageSelector.current?.invoke(label, field.list) { paths ->
                    onChange(
                        if (field.list) (typed.lines().filter { it.isNotBlank() } + paths).joinToString("\n")
                        else paths.first(),
                    )
                }
            }
        }
    }
}

@Composable
private fun RecordList(
    field: CmsField,
    label: String,
    value: Any?,
    references: Map<String, List<String>>,
    onChange: (Any?) -> Unit,
) {
    val items = (value as? List<*>).orEmpty().map { asRecord(it) }
    Text(label, style = MaterialTheme.typography.titleMedium)
    items.forEachIndexed { index, item ->
        val shape = field.blocks.firstOrNull { it.name == item[field.blockKey] }
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(shape?.label ?: "${field.label} ${index + 1}")
                val inner = if (field.type == "block") shape?.fields.orEmpty() else field.fields
                RecordForm(inner, item, references) { next ->
                    onChange(items.mapIndexed { i, old -> if (i == index) next else old })
                }
                TextButton(onClick = { onChange(items.filterIndexed { i, _ -> i != index }) }) { Text("Remove") }
            }
        }
    }
    if (field.type == "block") {
        field.blocks.forEach { block ->
            TextButton(onClick = { onChange(items + (initialValues(block.fields) + (field.blockKey to block.name))) }) {
                Text("Add ${block.label}")
            }
        }
    } else {
        TextButton(onClick = { onChange(items + initialValues(field.fields)) }) { Text("Add item") }
    }
}

@Composable
private fun Choice(current: String?, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        TextButton(onClick = { open = true }) { Text((current ?: "Choose") + " ▾") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (value, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onPick(value) })
            }
        }
    }
}
