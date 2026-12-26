package com.pocketcms.feature.media

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pocketcms.domain.cms.CmsMedia
import com.pocketcms.domain.cms.ConfigError
import com.pocketcms.domain.cms.publicPath
import com.pocketcms.domain.model.DraftStatus
import com.pocketcms.domain.model.Project
import com.pocketcms.domain.model.RepoError
import com.pocketcms.domain.repository.CmsProvider
import com.pocketcms.domain.repository.DraftRepository
import com.pocketcms.domain.repository.FileRepository
import com.pocketcms.domain.repository.MediaRepository
import com.pocketcms.domain.repository.ProjectRepository
import com.pocketcms.domain.repository.SettingsRepository
import com.pocketcms.domain.usecase.fileKind
import com.pocketcms.domain.usecase.pathProblem
import com.pocketcms.domain.usecase.selectedProject
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_PICKED = 5 * 1024 * 1024

data class ImagePickerUi(
    /** Site paths of images already there; null while loading. */
    val images: List<String>? = null,
    val busy: Boolean = false,
    val notice: String? = null,
)

@HiltViewModel
class ImagePickerViewModel @Inject constructor(
    private val projects: ProjectRepository,
    private val settings: SettingsRepository,
    private val cms: CmsProvider,
    private val files: FileRepository,
    private val uploads: MediaRepository,
    private val drafts: DraftRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(ImagePickerUi())
    val state = _state.asStateFlow()

    private suspend fun libraries(project: Project): List<CmsMedia> = try {
        cms.config(project)?.media.orEmpty()
    } catch (e: ConfigError) {
        emptyList()
    }

    private suspend fun folders(project: Project, libraries: List<CmsMedia>): List<String> =
        libraries.map { it.input }.ifEmpty {
            listOfNotNull(settings.settings.first().projectValues["media|${project.id}"])
        }

    private suspend fun pending(project: Project): List<String> =
        drafts.observeDrafts(project.id).first()
            .filter { it.branch == project.branch && it.status == DraftStatus.UPLOAD }
            .map { it.path }

    fun load() {
        _state.value = ImagePickerUi()
        viewModelScope.launch {
            try {
                val project = selectedProject(projects, settings).first() ?: return@launch
                val libraries = libraries(project)
                val folders = folders(project, libraries)
                val published = folders.flatMap { files.list(project, it) }
                    .filter { !it.isDirectory && fileKind(it.name) == "Image" }
                    .map { it.path }
                // Images added but not yet published can be picked too.
                val waiting = pending(project).filter { path -> folders.any { path.startsWith("$it/") } }
                val images = (published + waiting).distinct().map { publicPath(it, libraries) }
                _state.update { it.copy(images = images) }
            } catch (e: RepoError) {
                _state.update { it.copy(images = emptyList(), notice = e.message) }
            }
        }
    }

    /** Stages files from the phone as pending uploads. Nothing is sent until publishing. */
    fun add(context: Context, uris: List<Uri>, onDone: (List<String>) -> Unit) {
        val app = context.applicationContext
        _state.update { it.copy(busy = true, notice = null) }
        viewModelScope.launch {
            val added = mutableListOf<String>()
            var problem: String? = null
            try {
                val project = selectedProject(projects, settings).first() ?: return@launch
                val libraries = libraries(project)
                val folder = folders(project, libraries).firstOrNull()
                if (folder == null) {
                    problem = "Choose an image folder on the Media tab first."
                } else {
                    val prefix = if (folder.isEmpty()) "" else "$folder/"
                    val taken = (files.list(project, folder).map { it.path } + pending(project))
                        .map { it.lowercase() }.toMutableSet()
                    for (uri in uris) {
                        val picked = withContext(Dispatchers.IO) { read(app, uri) }
                        if (picked == null || fileKind(picked.first) != "Image") {
                            problem = "A file was skipped: it isn't a readable image of 5 MB or less."
                            continue
                        }
                        val (name, bytes) = picked
                        // Never replace an existing image by accident.
                        var path = prefix + name
                        var number = 2
                        while (path.lowercase() in taken) {
                            path = prefix + name.substringBeforeLast('.') + "-$number." + name.substringAfterLast('.')
                            number++
                        }
                        val invalid = pathProblem(path)
                        if (invalid != null) {
                            problem = invalid
                            continue
                        }
                        uploads.stageUpload(project, path, bytes, null)
                        taken += path.lowercase()
                        added += publicPath(path, libraries)
                    }
                }
            } catch (e: RepoError) {
                problem = e.message
            }
            _state.update { it.copy(busy = false, notice = problem) }
            onDone(added)
        }
    }

    private fun read(context: Context, uri: Uri): Pair<String, ByteArray>? = try {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }?.substringAfterLast('/')?.replace(Regex("[^\\p{L}\\p{M}\\p{N}._-]+"), "-")
        resolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16_384)
            while (out.size() <= MAX_PICKED) {
                val count = input.read(buffer)
                if (count < 0) break
                out.write(buffer, 0, count)
            }
            if (name == null || out.size() > MAX_PICKED) null else name to out.toByteArray()
        }
    } catch (e: IOException) {
        null
    } catch (e: SecurityException) {
        null
    }
}

/** A button that opens the phone's file selector or the images already on the site. */
@Composable
fun ImageSelectButton(
    label: String,
    multiple: Boolean,
    onPicked: (List<String>) -> Unit,
    viewModel: ImagePickerViewModel = hiltViewModel(),
) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { viewModel.load(); open = true }) { Text(label) }
    if (!open) return
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val latest by rememberUpdatedState(onPicked)
    var selected by remember { mutableStateOf(listOf<String>()) }
    fun finish(paths: List<String>) {
        if (paths.isEmpty()) return
        latest(paths)
        open = false
    }
    fun add(uris: List<Uri>) {
        if (uris.isNotEmpty()) viewModel.add(context, uris, ::finish)
    }
    val one = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { add(listOfNotNull(it)) }
    val many = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { add(it) }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Button(
                    onClick = { if (multiple) many.launch("image/*") else one.launch("image/*") },
                    enabled = !ui.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (ui.busy) "Adding…" else "Browse phone") }
                ui.notice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Text("Already on the site", style = MaterialTheme.typography.titleMedium)
                val images = ui.images
                when {
                    images == null -> Text("Loading…")
                    images.isEmpty() -> Text("No images yet.")
                    else -> images.forEach { path ->
                        if (multiple) Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = path in selected,
                                onCheckedChange = { selected = if (it) selected + path else selected - path },
                            )
                            Text(path)
                        } else TextButton(onClick = { finish(listOf(path)) }) { Text(path) }
                    }
                }
            }
        },
        confirmButton = {
            if (multiple) TextButton(onClick = { finish(selected) }, enabled = selected.isNotEmpty()) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
    )
}
