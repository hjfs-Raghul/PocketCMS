package com.pocketcms.feature.dashboard

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Public
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Surface
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import com.pocketcms.core.designsystem.ActionTile
import com.pocketcms.core.designsystem.HintCard
import com.pocketcms.core.designsystem.ItemCard
import com.pocketcms.core.designsystem.Tint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.pocketcms.domain.model.WorkflowRun
import com.pocketcms.domain.repository.RepositoryProvider
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
    private val settings: SettingsRepository,
    auth: AuthenticationProvider,
    private val remote: RepositoryProvider,
) : ViewModel() {
    private val _runs = MutableStateFlow<List<WorkflowRun>>(emptyList())
    val runs = _runs.asStateFlow()
    val websites = settings.settings.map { it.projectValues }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun setWebsite(projectId: String, url: String) {
        viewModelScope.launch { settings.setProjectValue("site|$projectId", url.trim()) }
    }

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
        _runs.value = emptyList()
        _sync.value = try {
            projects.refresh(projectId)
            projects.observeDashboard(projectId).first()?.project?.let {
                _runs.value = remote.workflowRuns(it.repository, it.branch)
            }
            SyncState()
        } catch (e: RepoError) {
            SyncState(error = e.message)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    account: @Composable () -> Unit,
    onContent: () -> Unit,
    onMedia: () -> Unit,
    onPublish: () -> Unit,
    onProjects: () -> Unit,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sync by viewModel.sync.collectAsStateWithLifecycle()
    val runs by viewModel.runs.collectAsStateWithLifecycle()
    val values by viewModel.websites.collectAsStateWithLifecycle()
    var editingProject by rememberSaveable { mutableStateOf<String?>(null) }
    val s = state
    if (s is DashboardState.Loading) return LoadingState()
    val ready = s as? DashboardState.Ready
    val context = LocalContext.current
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (ready == null) {
            item {
                HintCard(Icons.Filled.Public, "Your website, in your pocket", "Sign in, then pick the repository behind your site.") {
                    Button(onClick = onProjects) { Text("Choose a website") }
                }
            }
            item { account() }
        } else {
            val d = ready.dashboard
            val now = System.currentTimeMillis()
            val site = values["site|${d.project.id}"].orEmpty()
            if (!ready.signedIn) item { account() }
            item {
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(d.project.name, style = MaterialTheme.typography.headlineSmall)
                        Text(if (sync.running) "Updating…" else "Updated ${relativeTime(d.project.lastSyncAt, now)}")
                        if (editingProject == d.project.id) {
                            WebsiteControl(
                                d.project.id,
                                site,
                                onCancel = { editingProject = null },
                            ) { id, url ->
                                viewModel.setWebsite(id, url)
                                editingProject = null
                            }
                        } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { if (site.isEmpty()) editingProject = d.project.id else openUrl(context, site) }) {
                                Text(if (site.isEmpty()) "Add site address" else "View site")
                            }
                            if (site.isNotEmpty()) {
                                FilledTonalButton(onClick = { editingProject = d.project.id }) { Text("Edit Site URL") }
                            }
                            FilledTonalButton(
                                onClick = { viewModel.refresh(d.project.id) },
                                enabled = ready.signedIn && !sync.running,
                            ) { Text("Refresh") }
                        }
                    }
                }
            }
            sync.error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ActionTile("Write", "Posts and pages", Icons.Filled.Edit, Tint.PRIMARY, onContent, Modifier.weight(1f))
                    ActionTile("Images", "Upload and manage", Icons.Filled.PhotoLibrary, Tint.SECONDARY, onMedia, Modifier.weight(1f))
                }
            }
            item {
                ItemCard(
                    title = if (d.pendingDrafts == 0) "Everything is published" else "${d.pendingDrafts} waiting to publish",
                    subtitle = if (d.pendingDrafts == 0) "Your edits will show up here" else "Tap to review and publish",
                    icon = if (d.pendingDrafts == 0) Icons.Filled.CheckCircle else Icons.Filled.CloudUpload,
                    tint = if (d.pendingDrafts == 0) Tint.SECONDARY else Tint.TERTIARY,
                    onClick = onPublish,
                )
            }
            if (runs.isNotEmpty()) item {
                SectionCard("Site builds") {
                    runs.take(3).forEach { run ->
                        TextButton(onClick = { openUrl(context, run.url) }) {
                            Text("${run.name}: ${run.status.replace('_', ' ')} · ${relativeTime(run.createdAt, now)}")
                        }
                    }
                }
            }
            item {
                SectionCard("Recent activity") {
                    if (d.recentCommits.isEmpty()) Text("Nothing loaded yet.")
                    d.recentCommits.take(5).forEach {
                        Text(it.message, maxLines = 2)
                        Text(relativeTime(it.committedAt, now), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

private fun openUrl(context: Context, url: String) {
    if (!url.startsWith("https://")) return
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        // No browser installed.
    }
}

@Composable
private fun WebsiteControl(projectId: String, saved: String, onCancel: () -> Unit, onSave: (String, String) -> Unit) {
    var url by rememberSaveable(projectId, saved) { mutableStateOf(saved) }
    // A surface keeps the field readable on the coloured card.
    Surface(shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(12.dp)) {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it.trim() },
                label = { Text("https:// address") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onSave(projectId, url) }, enabled = url != saved && url.startsWith("https://")) {
                    Text("Save")
                }
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
        }
    }
}
