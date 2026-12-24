package com.pocketcms.feature.projects

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pocketcms.core.designsystem.EmptyState
import com.pocketcms.core.designsystem.LoadingState
import com.pocketcms.domain.model.Project
import com.pocketcms.domain.repository.ProjectRepository
import com.pocketcms.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class ProjectsViewModel @Inject constructor(
    private val projects: ProjectRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    /** null while loading. */
    val state = projects.observeProjects()
        .stateIn<List<Project>?>(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun select(id: String) { viewModelScope.launch { settings.selectProject(id) } }
    fun remove(id: String) { viewModelScope.launch { projects.removeProject(id) } }
    fun loadSample() {
        viewModelScope.launch { settings.selectProject(projects.addSampleProject()) }
    }
}

@Composable
fun ProjectsScreen(onOpen: () -> Unit, viewModel: ProjectsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var removing by remember { mutableStateOf<Project?>(null) }
    val list = state
    when {
        list == null -> LoadingState()
        list.isEmpty() -> EmptyState(
            "No projects", "Repository selection arrives in BUILD 2.",
            "Load sample project", viewModel::loadSample,
        )
        else -> LazyColumn(Modifier.fillMaxSize()) {
            items(list, key = { it.id }) { project ->
                ListItem(
                    headlineContent = { Text(project.name) },
                    supportingContent = { Text("${project.repository} · ${project.branch}") },
                    trailingContent = { TextButton(onClick = { removing = project }) { Text("Remove") } },
                    modifier = Modifier.clickable { viewModel.select(project.id); onOpen() },
                )
            }
        }
    }
    removing?.let { project ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${project.name}?") },
            text = { Text("This deletes its local drafts and cache from this device. The repository is not changed.") },
            confirmButton = {
                TextButton(onClick = { viewModel.remove(project.id); removing = null }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}
