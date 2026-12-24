package com.pocketcms.feature.content

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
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
import com.pocketcms.domain.model.FileTree
import com.pocketcms.domain.model.Project
import com.pocketcms.domain.model.RepoEntry
import com.pocketcms.domain.model.RepoError
import com.pocketcms.domain.repository.DraftRepository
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
)

@HiltViewModel
class FilesViewModel @Inject constructor(
    private val projects: ProjectRepository,
    private val repositories: RepositoryProvider,
    private val draftStore: DraftRepository,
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
            val entries = repositories.listDirectory(project.repository, project.branch, path)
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

    Column(Modifier.fillMaxSize()) {
        BranchSelector(project.branch, ui.branches, viewModel::switchBranch)
        OutlinedTextField(
            value = ui.query,
            onValueChange = viewModel::search,
            label = { Text("Search file names") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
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
            LazyColumn {
                if (!searching && ui.path.isEmpty() && ui.drafts.isNotEmpty()) {
                    items(ui.drafts, key = { "draft:" + it.path }) { draft ->
                        ListItem(
                            headlineContent = { Text(draft.path) },
                            supportingContent = { Text("Draft · not published") },
                            modifier = Modifier.clickable { viewModel.openFile(draft.path) },
                        )
                    }
                    item { HorizontalDivider() }
                }
                items(shown, key = { it.path }) { entry ->
                    ListItem(
                        headlineContent = { Text(if (searching) entry.path else entry.name) },
                        supportingContent = {
                            Text(if (entry.isDirectory) "Folder" else "${fileKind(entry.name)} · ${entry.size} bytes")
                        },
                        trailingContent = { if (entry.isDirectory) Text("›") },
                        modifier = Modifier.clickable {
                            if (entry.isDirectory) viewModel.openFolder(entry.path) else viewModel.openFile(entry.path)
                        },
                    )
                }
            }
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
