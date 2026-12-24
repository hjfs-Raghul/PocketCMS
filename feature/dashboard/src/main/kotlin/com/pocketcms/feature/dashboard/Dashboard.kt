package com.pocketcms.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pocketcms.core.designsystem.LoadingState
import com.pocketcms.core.designsystem.SectionCard
import com.pocketcms.domain.model.Dashboard
import com.pocketcms.domain.model.RepoError
import com.pocketcms.domain.repository.AuthenticationProvider
import com.pocketcms.domain.repository.ProjectRepository
import com.pocketcms.domain.repository.SettingsRepository
import com.pocketcms.domain.usecase.relativeTime
import com.pocketcms.domain.usecase.resolveSelection
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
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
    data class Ready(val dashboard: Dashboard, val signedIn: Boolean) : DashboardState
}

data class SyncState(val running: Boolean = false, val error: String? = null)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val projects: ProjectRepository,
    settings: SettingsRepository,
    auth: AuthenticationProvider,
) : ViewModel() {
    private val selectedId = combine(projects.observeProjects(), settings.settings) { list, s ->
        resolveSelection(s.selectedProjectId, list.map { it.id })
    }.distinctUntilChanged()

    val state = combine(
        selectedId.flatMapLatest { id -> if (id == null) flowOf(null) else projects.observeDashboard(id) },
        auth.account,
    ) { dashboard, account ->
        if (dashboard == null) DashboardState.Empty else DashboardState.Ready(dashboard, account != null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardState.Loading)

    private val _sync = MutableStateFlow(SyncState())
    val sync = _sync.asStateFlow()

    init {
        // Read-only refresh when the project, its branch or the account changes.
        viewModelScope.launch {
            combine(
                selectedId.flatMapLatest { id ->
                    if (id == null) flowOf(null) else projects.observeDashboard(id).map { it?.project }
                },
                auth.account,
            ) { project, account -> if (account == null) null else project?.let { it.id to it.branch } }
                .distinctUntilChanged()
                .collectLatest { key -> if (key != null) sync(key.first) }
        }
    }

    fun refresh(projectId: String) {
        viewModelScope.launch { sync(projectId) }
    }

    private suspend fun sync(projectId: String) {
        _sync.value = SyncState(running = true)
        _sync.value = try {
            projects.refresh(projectId)
            SyncState()
        } catch (e: RepoError) {
            SyncState(error = e.message)
        }
    }
}

@Composable
fun DashboardScreen(account: @Composable () -> Unit, viewModel: DashboardViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sync by viewModel.sync.collectAsStateWithLifecycle()
    val s = state
    if (s is DashboardState.Loading) return LoadingState()
    val ready = s as? DashboardState.Ready
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (ready == null || !ready.signedIn) item { account() }
        if (ready == null) {
            item { Text("No project selected. Sign in, then add a repository in Projects.") }
        } else {
            val d = ready.dashboard
            val now = System.currentTimeMillis()
            item {
                SectionCard(d.project.name) {
                    Text("Repository: ${d.project.repository}")
                    Text("Branch: ${d.project.branch}")
                    Text("Last sync: ${relativeTime(d.project.lastSyncAt, now)}")
                    Text("Connection: ${if (ready.signedIn) "Signed in to GitHub" else "Not connected"}")
                    sync.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    TextButton(
                        onClick = { viewModel.refresh(d.project.id) },
                        enabled = ready.signedIn && !sync.running,
                    ) { Text(if (sync.running) "Refreshing…" else "Refresh") }
                }
            }
            item { SectionCard("Pending drafts") { Text("${d.pendingDrafts}") } }
            item {
                SectionCard("Recent commits") {
                    if (d.recentCommits.isEmpty()) Text("No commits loaded.")
                    d.recentCommits.forEach {
                        Text(it.message)
                        Text("${it.hash} · ${relativeTime(it.committedAt, now)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
