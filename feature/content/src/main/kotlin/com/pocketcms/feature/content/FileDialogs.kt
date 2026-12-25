package com.pocketcms.feature.content

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.pocketcms.domain.usecase.pathProblem

/** Asks for a repository path. Nothing changes on GitHub until the user publishes. */
@Composable
internal fun PathDialog(title: String, initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var path by remember { mutableStateOf(initial) }
    val problem = pathProblem(path)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(value = path, onValueChange = { path = it }, label = { Text("Path") })
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text("Saved as a pending change until you publish.")
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(path) }, enabled = problem == null && path != initial) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
