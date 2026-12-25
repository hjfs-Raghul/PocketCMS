package com.pocketcms.feature.media

import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import com.pocketcms.core.designsystem.HintCard
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pocketcms.domain.cms.CmsMedia
import com.pocketcms.domain.cms.ConfigError
import com.pocketcms.domain.cms.publicPath
import com.pocketcms.domain.model.Draft
import com.pocketcms.domain.model.DraftStatus
import com.pocketcms.domain.model.Project
import com.pocketcms.domain.model.RepoEntry
import com.pocketcms.domain.model.RepoError
import com.pocketcms.domain.repository.CmsProvider
import com.pocketcms.domain.repository.DraftRepository
import com.pocketcms.domain.repository.FileRepository
import com.pocketcms.domain.repository.MediaRepository
import com.pocketcms.domain.repository.ProjectRepository
import com.pocketcms.domain.repository.RepositoryProvider
import com.pocketcms.domain.repository.SettingsRepository
import com.pocketcms.domain.usecase.fileKind
import com.pocketcms.domain.usecase.pathProblem
import com.pocketcms.domain.usecase.selectedProject
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private const val MAX_UPLOAD = 5 * 1024 * 1024
private const val MAX_THUMBNAIL = 3L * 1024 * 1024

data class MediaUi(
    val project: Project? = null,
    val libraries: List<CmsMedia> = emptyList(),
    val folder: String = "",
    val entries: List<RepoEntry> = emptyList(),
    val drafts: List<Draft> = emptyList(),
    val loading: Boolean = false,
    val notice: String? = null,
)

@HiltViewModel
class MediaViewModel @Inject constructor(
    projects: ProjectRepository,
    private val settings: SettingsRepository,
    private val cms: CmsProvider,
    private val files: FileRepository,
    private val media: MediaRepository,
    private val draftStore: DraftRepository,
    private val remote: RepositoryProvider,
) : ViewModel() {
    private val _state = MutableStateFlow(MediaUi())
    val state = _state.asStateFlow()
    private var job: Job? = null
    private var draftJob: Job? = null
    private val thumbnails = mutableMapOf<String, ImageBitmap?>()
    private val loads = Semaphore(4)

    init {
        viewModelScope.launch {
            selectedProject(projects, settings).collect { project ->
                job?.cancel()
                draftJob?.cancel()
                thumbnails.clear()
                _state.value = MediaUi(project = project)
                if (project != null) {
                    draftJob = launch {
                        draftStore.observeDrafts(project.id).collect { list ->
                            _state.update { it.copy(drafts = list.filter { d -> d.branch == project.branch }) }
                        }
                    }
                    start(project)
                }
            }
        }
    }

    private fun start(project: Project) {
        job = viewModelScope.launch {
            val libraries = try {
                cms.config(project)?.media.orEmpty()
            } catch (e: RepoError) {
                emptyList()
            } catch (e: ConfigError) {
                _state.update { it.copy(notice = e.message) }
                emptyList()
            }
            _state.update { it.copy(libraries = libraries) }
            val saved = settings.settings.first().projectValues["media|${project.id}"]
            open(libraries.firstOrNull()?.input ?: saved ?: "")
        }
    }

    fun open(folder: String) {
        val project = _state.value.project ?: return
        _state.update { it.copy(folder = folder, entries = emptyList(), loading = true) }
        viewModelScope.launch {
            try {
                val entries = files.list(project, folder)
                    .filter { it.isDirectory || fileKind(it.name) == "Image" }
                _state.update { if (it.folder == folder) it.copy(entries = entries, loading = false) else it }
            } catch (e: RepoError) {
                _state.update { it.copy(loading = false, notice = e.message) }
            }
        }
    }

    fun chooseFolder(folder: String) {
        val project = _state.value.project ?: return
        val clean = folder.trim().trim('/')
        viewModelScope.launch { settings.setProjectValue("media|${project.id}", clean) }
        open(clean)
    }

    suspend fun thumbnail(entry: RepoEntry): ImageBitmap? {
        val project = _state.value.project ?: return null
        if (entry.sha in thumbnails) return thumbnails[entry.sha]
        if (entry.size > MAX_THUMBNAIL) return null
        return try {
            val bytes = loads.withPermit { remote.readBytes(project.repository, entry.sha) }
            // SVG is not decoded here, so untrusted markup is never executed.
            val bitmap = withContext(Dispatchers.Default) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val options = BitmapFactory.Options()
                options.inSampleSize = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight) / 400)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
            }
            thumbnails[entry.sha] = bitmap
            bitmap
        } catch (e: RepoError) {
            null
        }
    }

    /** [replace] is the image being replaced, or null for a new upload. */
    fun upload(context: Context, uri: Uri, replace: RepoEntry?) {
        val project = _state.value.project ?: return
        val folder = _state.value.folder
        viewModelScope.launch {
            val picked = withContext(Dispatchers.IO) { read(context, uri) }
            if (picked == null) {
                _state.update { it.copy(notice = "Couldn't read that image, or it is over 5 MB.") }
                return@launch
            }
            val (name, bytes) = picked
            val path = replace?.path ?: if (folder.isEmpty()) name else "$folder/$name"
            val extension = { value: String -> value.substringAfterLast('.').lowercase() }
            val problem = when {
                replace != null && extension(name) != extension(replace.path) ->
                    "Choose a .${extension(replace.path)} file to replace this one."
                replace == null && fileKind(name) != "Image" -> "That isn't a supported image type."
                replace == null && _state.value.entries.any { it.path == path } ->
                    "$name already exists. Use Replace instead."
                else -> pathProblem(path)
            }
            if (problem == null) media.stageUpload(project, path, bytes, replace?.sha)
            _state.update { it.copy(notice = problem ?: "$path is ready. Publish it from Changes.") }
        }
    }

    private fun read(context: Context, uri: Uri): Pair<String, ByteArray>? = try {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }?.substringAfterLast('/')?.replace(' ', '-')
        resolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16_384)
            while (out.size() <= MAX_UPLOAD) {
                val count = input.read(buffer)
                if (count < 0) break
                out.write(buffer, 0, count)
            }
            if (name == null || out.size() > MAX_UPLOAD) null else name to out.toByteArray()
        }
    } catch (e: java.io.IOException) {
        null
    } catch (e: SecurityException) {
        null
    }

    fun delete(entry: RepoEntry) {
        val project = _state.value.project ?: return
        if (_state.value.drafts.any { it.path == entry.path }) {
            _state.update { it.copy(notice = "Publish or discard the pending change first.") }
            return
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            draftStore.save(
                Draft(project.id, project.branch, entry.path, entry.sha, "", "", now, now, DraftStatus.DELETED),
            )
            _state.update { it.copy(notice = "Marked for deletion. Publish it from Changes.") }
        }
    }
}

@Composable
private fun Thumbnail(entry: RepoEntry, viewModel: MediaViewModel, modifier: Modifier = Modifier) {
    var image by remember(entry.sha) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(entry.sha) { image = viewModel.thumbnail(entry) }
    Box(
        modifier.fillMaxWidth().aspectRatio(1f).clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        val shown = image
        if (shown != null) Image(shown, entry.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(entry.name.substringAfterLast('.').uppercase())
    }
}

@Composable
fun MediaScreen(viewModel: MediaViewModel = hiltViewModel()) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    if (ui.project == null) {
        Text("Add a repository in Projects first.", Modifier.padding(16.dp))
        return
    }
    var selected by remember { mutableStateOf<RepoEntry?>(null) }
    var replacing by remember { mutableStateOf<RepoEntry?>(null) }
    var folderText by remember(ui.folder) { mutableStateOf(ui.folder) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) viewModel.upload(context, uri, replacing)
        replacing = null
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (ui.libraries.isEmpty()) {
            OutlinedTextField(
                value = folderText,
                onValueChange = { folderText = it },
                label = { Text("Media folder (empty = root)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = { viewModel.chooseFolder(folderText) }) { Text("Use folder") }
        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ui.libraries.forEach {
                FilterChip(selected = ui.folder == it.input, onClick = { viewModel.open(it.input) }, label = { Text(it.name) })
            }
        }
        Button(onClick = { replacing = null; picker.launch("image/*") }, modifier = Modifier.fillMaxWidth()) {
            Text("+ Upload image")
        }
        ui.notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        val pending = ui.drafts.filter { it.status == DraftStatus.UPLOAD }
        if (pending.isNotEmpty()) Text("${pending.size} upload(s) waiting in Changes.")
        if (ui.loading) CircularProgressIndicator()
        else if (ui.entries.isEmpty()) HintCard(Icons.Filled.PhotoLibrary, "No images here", "Upload one to use it in your posts.")
        LazyVerticalGrid(
            columns = GridCells.Adaptive(104.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(ui.entries, key = { it.path }) { entry ->
                Column(Modifier.clickable { if (entry.isDirectory) viewModel.open(entry.path) else selected = entry }) {
                    if (entry.isDirectory) Text("${entry.name} ›", Modifier.padding(vertical = 24.dp))
                    else Thumbnail(entry, viewModel)
                    Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    selected?.let { entry ->
        val address = publicPath(entry.path, ui.libraries)
        fun copy(value: String) {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("path", value))
        }
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(entry.name) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Thumbnail(entry, viewModel)
                    Text("${entry.size} bytes")
                    Text("Repository path: ${entry.path}")
                    Text("Site path: $address")
                    TextButton(onClick = { copy(entry.path) }) { Text("Copy repository path") }
                    TextButton(onClick = { copy(address) }) { Text("Copy site path") }
                    TextButton(onClick = { copy("![${entry.name}]($address)") }) { Text("Copy Markdown") }
                    TextButton(onClick = { replacing = entry; selected = null; picker.launch("image/*") }) {
                        Text("Replace")
                    }
                    TextButton(onClick = { viewModel.delete(entry); selected = null }) { Text("Delete") }
                }
            },
            confirmButton = { TextButton(onClick = { selected = null }) { Text("Close") } },
        )
    }
}
