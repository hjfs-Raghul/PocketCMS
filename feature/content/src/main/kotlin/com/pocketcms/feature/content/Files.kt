package com.pocketcms.feature.content

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import com.pocketcms.core.designsystem.ItemCard
import com.pocketcms.core.designsystem.Tint
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pocketcms.core.designsystem.LoadingState
import com.pocketcms.domain.model.Draft
import com.pocketcms.domain.model.DraftStatus
import com.pocketcms.domain.model.FileTree
import com.pocketcms.domain.model.Project
import com.pocketcms.domain.model.RepoEntry
import com.pocketcms.domain.model.RepoError
import com.pocketcms.domain.repository.DraftRepository
import com.pocketcms.domain.repository.FileRepository
import com.pocketcms.domain.repository.ProjectRepository
import com.pocketcms.domain.repository.RepositoryProvider
import com.pocketcms.domain.repository.SettingsRepository
import com.pocketcms.domain.usecase.fileKind
import com.pocketcms.domain.usecase.parentPath
import com.pocketcms.domain.usecase.resolveSelection
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FilesUi(
    val project: Project? = null,
    val branches: List<String> = emptyList(),
    val path: String = "",
    val entries: List<RepoEntry> = emptyList(),
    val query: String = "",
    val tree: FileTree? = null,
    val openPath: String? = null,
    val drafts: List<Draft> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
)

@HiltViewModel
class FilesViewModel @Inject constructor(
    private val projects: ProjectRepository,
    private val repositories: RepositoryProvider,
    private val draftStore: DraftRepository,
    private val files: FileRepository,
    settings: SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(FilesUi(loading = true))
    val state = _state.asStateFlow()
    private var job: Job? = null
    private var treeJob: Job? = null
    private var branchJob: Job? = null
    private var draftJob: Job? = null

    init {
        viewModelScope.launch {
            combine(projects.observeProjects(), settings.settings) { list, s ->
                val id = resolveSelection(s.selectedProjectId, list.map { it.id })
                list.firstOrNull { it.id == id }
            }
                .distinctUntilChanged { old, new -> old?.id == new?.id && old?.branch == new?.branch }
                .collect { project ->
                    treeJob?.cancel()
                    branchJob?.cancel()
                    draftJob?.cancel()
                    _state.value = FilesUi(project = project)
                    if (project != null) {
                        openFolder("")
                        loadBranches(project)
                        watchDrafts(project)
                    }
                }
        }
    }

    private fun loadBranches(project: Project) {
        branchJob = viewModelScope.launch {
            try {
                val names = repositories.listBranches(project.repository)
                _state.update { it.copy(branches = names) }
            } catch (e: RepoError) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    private fun watchDrafts(project: Project) {
        draftJob = viewModelScope.launch {
            draftStore.observeDrafts(project.id).collect { list ->
                _state.update { it.copy(drafts = list.filter { d -> d.branch == project.branch }) }
            }
        }
    }

    private fun load(block: suspend (Project) -> Unit) {
        val project = _state.value.project ?: return
        job?.cancel()
        job = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                block(project)
                _state.update { it.copy(loading = false) }
            } catch (e: RepoError) {
                _state.update { it.copy(loading = false, error = e.message) }
            }
        }
    }

    fun openFolder(path: String) {
        _state.update { it.copy(path = path, entries = emptyList(), openPath = null, query = "") }
        load { project ->
            val entries = files.list(project, path)
            _state.update { it.copy(entries = entries) }
        }
    }

    fun openFile(path: String) = _state.update { it.copy(openPath = path) }

    fun closeFile() = _state.update { it.copy(openPath = null) }

    fun search(query: String) {
        _state.update { it.copy(query = query) }
        val project = _state.value.project ?: return
        if (query.isBlank() || _state.value.tree != null || treeJob?.isActive == true) return
        treeJob = viewModelScope.launch {
            try {
                val tree = repositories.listAllFiles(project.repository, project.branch)
                _state.update { it.copy(tree = tree) }
            } catch (e: RepoError) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    private fun draft(project: Project, path: String, revision: String?, original: String, text: String, status: DraftStatus) =
        System.currentTimeMillis().let { now ->
            Draft(project.id, project.branch, path, revision, original, text, now, now, status)
        }

    /** True when the path is already used by a listed file or a draft. */
    private fun taken(path: String): Boolean {
        val ui = _state.value
        return ui.drafts.any { it.path == path } ||
            ui.entries.any { it.path == path } ||
            ui.tree?.entries.orEmpty().any { it.path == path }
    }

    fun create(path: String) {
        val project = _state.value.project ?: return
        if (taken(path)) {
            _state.update { it.copy(notice = "$path already exists.") }
            return
        }
        viewModelScope.launch {
            draftStore.save(draft(project, path, null, "", "", DraftStatus.EDITING))
            _state.update { it.copy(openPath = path, notice = null) }
        }
    }

    fun delete(entry: RepoEntry) {
        val project = _state.value.project ?: return
        if (_state.value.drafts.any { it.path == entry.path }) {
            _state.update { it.copy(notice = "Publish or discard the draft for ${entry.path} first.") }
            return
        }
        viewModelScope.launch {
            draftStore.save(draft(project, entry.path, entry.sha, "", "", DraftStatus.DELETED))
            _state.update { it.copy(notice = "Marked for deletion. Publish it from Changes.") }
        }
    }

    /** A move is a new file plus a deletion, both published from Changes. Text files only. */
    fun move(entry: RepoEntry, target: String) {
        val project = _state.value.project ?: return
        val problem = when {
            _state.value.drafts.any { it.path == entry.path } -> "Publish or discard the draft for ${entry.path} first."
            taken(target) -> "$target already exists."
            else -> null
        }
        if (problem != null) {
            _state.update { it.copy(notice = problem) }
            return
        }
        viewModelScope.launch {
            try {
                val file = files.read(project, entry.path)
                val text = file.text ?: throw RepoError.Failed("Only text files under 1 MB can be moved here.")
                draftStore.save(draft(project, target, null, "", text, DraftStatus.EDITING))
                draftStore.save(draft(project, entry.path, file.sha, text, "", DraftStatus.DELETED))
                _state.update { it.copy(notice = "Move prepared. Publish both changes together from Changes.") }
            } catch (e: RepoError) {
                _state.update { it.copy(notice = e.message) }
            }
        }
    }

    fun duplicate(entry: RepoEntry, target: String) {
        val project = _state.value.project ?: return
        if (taken(target)) {
            _state.update { it.copy(notice = "$target already exists.") }
            return
        }
        viewModelScope.launch {
            try {
                val text = files.read(project, entry.path).text
                    ?: throw RepoError.Failed("Only text files under 1 MB can be duplicated.")
                draftStore.save(draft(project, target, null, "", text, DraftStatus.EDITING))
                _state.update { it.copy(openPath = target, notice = null) }
            } catch (e: RepoError) {
                _state.update { it.copy(notice = e.message) }
            }
        }
    }

    fun switchBranch(branch: String) {
        val id = _state.value.project?.id ?: return
        viewModelScope.launch { projects.setBranch(id, branch) }
    }
}

@Composable
fun FilesScreen(
    editor: @Composable (Project, String, () -> Unit) -> Unit,
    viewModel: FilesViewModel = hiltViewModel(),
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val project = ui.project
    if (project == null) {
        if (ui.loading) LoadingState() else Text("Add a repository in Projects first.", Modifier.padding(16.dp))
        return
    }
    val openPath = ui.openPath
    BackHandler(enabled = openPath != null || ui.path.isNotEmpty()) {
        if (openPath != null) viewModel.closeFile() else viewModel.openFolder(parentPath(ui.path))
    }
    if (openPath != null) {
        editor(project, openPath, viewModel::closeFile)
        return
    }

    var creating by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<RepoEntry?>(null) }
    var deleting by remember { mutableStateOf<RepoEntry?>(null) }
    var copying by remember { mutableStateOf<RepoEntry?>(null) }
    copying?.let { entry ->
        PathDialog("Duplicate as new file", entry.path, { copying = null; viewModel.duplicate(entry, it) }, { copying = null })
    }
    if (creating) {
        val folder = if (ui.path.isEmpty()) "" else ui.path + "/"
        PathDialog("New file", folder, { creating = false; viewModel.create(it) }, { creating = false })
    }
    moving?.let { entry ->
        PathDialog("Rename or move", entry.path, { moving = null; viewModel.move(entry, it) }, { moving = null })
    }
    deleting?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${entry.name}?") },
            text = { Text("It is removed from GitHub only when you publish this change.") },
            confirmButton = { TextButton(onClick = { deleting = null; viewModel.delete(entry) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            BranchSelector(project.branch, ui.branches, viewModel::switchBranch)
            TextButton(onClick = { creating = true }, enabled = !ui.loading) { Text("New file") }
        }
        OutlinedTextField(
            value = ui.query,
            onValueChange = viewModel::search,
            label = { Text("Search file names") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        ui.notice?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.primary) }
        ui.error?.let {
            Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { viewModel.openFolder(ui.path) }) { Text("Retry") }
        }
        val searching = ui.query.isNotBlank()
        val shown = if (!searching) ui.entries
        else ui.tree?.entries.orEmpty().filter { it.path.contains(ui.query.trim(), ignoreCase = true) }.take(200)

        if (!searching && ui.path.isNotEmpty()) {
            TextButton(onClick = { viewModel.openFolder(parentPath(ui.path)) }) { Text("‹ Up from ${ui.path}") }
        }
        if (searching && ui.tree?.truncated == true) {
            Text("Large repository: search results are incomplete.", Modifier.padding(16.dp))
        }
        if ((!searching && ui.loading) || (searching && ui.tree == null && ui.error == null)) {
            LoadingState()
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!searching && ui.path.isEmpty() && ui.drafts.isNotEmpty()) {
                    items(ui.drafts, key = { "draft:" + it.path }) { draft ->
                        ItemCard(
                            title = draft.path,
                            subtitle = "Not published yet",
                            icon = Icons.Filled.Edit,
                            tint = Tint.TERTIARY,
                            onClick = { viewModel.openFile(draft.path) },
                        )
                    }
                    item { HorizontalDivider() }
                }
                items(shown, key = { it.path }) { entry ->
                    ItemCard(
                        title = if (searching) entry.path else entry.name,
                        subtitle = if (entry.isDirectory) "Folder" else "${fileKind(entry.name)} · ${entry.size / 1024 + 1} KB",
                        icon = when {
                            entry.isDirectory -> Icons.Filled.Folder
                            fileKind(entry.name) == "Image" -> Icons.Filled.Image
                            else -> Icons.Filled.Description
                        },
                        tint = if (entry.isDirectory) Tint.SECONDARY else Tint.PRIMARY,
                        trailing = { if (!entry.isDirectory) FileMenu({ copying = entry }, { moving = entry }, { deleting = entry }) },
                        onClick = { if (entry.isDirectory) viewModel.openFolder(entry.path) else viewModel.openFile(entry.path) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FileMenu(onCopy: () -> Unit, onMove: () -> Unit, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text("⋮") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Duplicate") }, onClick = { open = false; onCopy() })
            DropdownMenuItem(text = { Text("Rename or move") }, onClick = { open = false; onMove() })
            DropdownMenuItem(text = { Text("Delete") }, onClick = { open = false; onDelete() })
        }
    }
}

@Composable
private fun BranchSelector(current: String, branches: List<String>, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, enabled = branches.isNotEmpty()) { Text("Branch: $current ▾") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            branches.forEach { name ->
                DropdownMenuItem(text = { Text(name) }, onClick = { open = false; onSelect(name) })
            }
        }
    }
}
