package com.pocketcms.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pocketcms.core.designsystem.EmptyState
import com.pocketcms.core.designsystem.LoadingState
import com.pocketcms.core.designsystem.SectionCard
import com.pocketcms.domain.model.Dashboard
import com.pocketcms.domain.repository.ProjectRepository
import com.pocketcms.domain.repository.SettingsRepository
import com.pocketcms.domain.usecase.relativeTime
import com.pocketcms.domain.usecase.resolveSelection
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface DashboardState {
    data object Loading : DashboardState
    data object Empty : DashboardState
    data class Ready(val dashboard: Dashboard) : DashboardState
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val projects: ProjectRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    val state = combine(projects.observeProjects(), settings.settings) { list, s ->
        resolveSelection(s.selectedProjectId, list.map { it.id })
    }.flatMapLatest { id ->
        if (id == null) flowOf(DashboardState.Empty)
        else projects.observeDashboard(id).map { d ->
            if (d == null) DashboardState.Empty else DashboardState.Ready(d)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardState.Loading)

    fun loadSample() {
        viewModelScope.launch { settings.selectProject(projects.addSampleProject()) }
    }
}

@Composable
fun DashboardScreen(viewModel: DashboardViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    when (val s = state) {
        DashboardState.Loading -> LoadingState()
        DashboardState.Empty -> EmptyState(
            "No projects yet",
            "GitHub connection arrives in BUILD 2. You can explore the layout with sample data.",
            "Load sample project",
            viewModel::loadSample,
        )
        is DashboardState.Ready -> DashboardContent(s.dashboard)
    }
}

@Composable
private fun DashboardContent(d: Dashboard) {
    val now = System.currentTimeMillis()
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (d.project.isSample) item {
            Text("Sample data. Nothing here is connected to GitHub.", color = MaterialTheme.colorScheme.primary)
        }
        item {
            SectionCard(d.project.name) {
                Text("Repository: ${d.project.repository}")
                Text("Branch: ${d.project.branch}")
                Text("Last sync: ${relativeTime(d.project.lastSyncAt, now)}")
                Text("Connection: Not connected")
            }
        }
        item { SectionCard("Pending drafts") { Text("${d.pendingDrafts}") } }
        item {
            SectionCard("Recent commits") {
                if (d.recentCommits.isEmpty()) Text("No commits recorded.")
                d.recentCommits.forEach {
                    Text(it.message)
                    Text("${it.hash} · ${relativeTime(it.committedAt, now)}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
