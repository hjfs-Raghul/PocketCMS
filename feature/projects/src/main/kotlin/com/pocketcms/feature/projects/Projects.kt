package com.pocketcms.feature.projects

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Public
import com.pocketcms.core.designsystem.ItemCard
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pocketcms.core.designsystem.LoadingState
import com.pocketcms.domain.model.GithubAppConfig
import com.pocketcms.domain.model.Project
import com.pocketcms.domain.model.RemoteRepo
import com.pocketcms.domain.model.RepoError
import com.pocketcms.domain.repository.AuthenticationProvider
import com.pocketcms.domain.repository.ProjectRepository
import com.pocketcms.domain.repository.RepositoryProvider
import com.pocketcms.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class Picker(val loading: Boolean = false, val repos: List<RemoteRepo> = emptyList(), val error: String? = null)

@HiltViewModel
class ProjectsViewModel @Inject constructor(
    private val projects: ProjectRepository,
    private val settings: SettingsRepository,
    private val repositories: RepositoryProvider,
    auth: AuthenticationProvider,
    config: GithubAppConfig,
) : ViewModel() {
    /** null while loading. */
    val state = projects.observeProjects()
        .stateIn<List<Project>?>(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val signedIn = auth.account.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val accessUrl = if (config.appSlug.isEmpty()) "https://github.com/settings/installations"
    else "https://github.com/apps/${config.appSlug}/installations/new"

    private val _picker = MutableStateFlow(Picker())
    val picker = _picker.asStateFlow()
    private var loadJob: Job? = null

    fun loadRepositories() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _picker.value = Picker(loading = true)
            _picker.value = try {
                Picker(repos = repositories.listRepositories())
            } catch (e: RepoError) {
                Picker(error = e.message)
            }
        }
    }

    fun add(repo: RemoteRepo, onAdded: () -> Unit) {
        viewModelScope.launch {
            settings.selectProject(projects.addProject(repo))
            onAdded()
        }
    }

    fun select(id: String) { viewModelScope.launch { settings.selectProject(id) } }
    fun remove(id: String) { viewModelScope.launch { projects.removeProject(id) } }
}

@Composable
fun ProjectsScreen(onOpen: () -> Unit, viewModel: ProjectsViewModel = hiltViewModel()) {
    var adding by rememberSaveable { mutableStateOf(false) }
    if (adding) {
        BackHandler { adding = false }
        RepositoryPicker(viewModel, onBack = { adding = false }, onAdded = { adding = false; onOpen() })
        return
    }

    val state by viewModel.state.collectAsStateWithLifecycle()
    val account by viewModel.signedIn.collectAsStateWithLifecycle()
    var removing by remember { mutableStateOf<Project?>(null) }
    val list = state ?: return LoadingState()

    Column(Modifier.fillMaxSize()) {
        Button(
            onClick = { adding = true },
            enabled = account != null,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) { Text("+ Add a website") }
        if (account == null) Text("Sign in on Home to add repositories.", Modifier.padding(horizontal = 16.dp))
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list, key = { it.id }) { project ->
                ItemCard(
                    title = project.name,
                    subtitle = project.repository,
                    icon = Icons.Filled.Public,
                    trailing = { TextButton(onClick = { removing = project }) { Text("Remove") } },
                    onClick = { viewModel.select(project.id); onOpen() },
                )
            }
        }
    }
    removing?.let { project ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${project.name}?") },
            text = { Text("This deletes its local data, including unpublished drafts. The GitHub repository is not changed.") },
            confirmButton = {
                TextButton(onClick = { viewModel.remove(project.id); removing = null }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun RepositoryPicker(viewModel: ProjectsViewModel, onBack: () -> Unit, onAdded: () -> Unit) {
    val picker by viewModel.picker.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) { viewModel.loadRepositories() }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onBack) { Text("Back") }
            TextButton(onClick = viewModel::loadRepositories) { Text("Reload") }
            TextButton(onClick = {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(viewModel.accessUrl)))
            }) { Text("Repo access") }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search repositories") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        val shown = picker.repos.filter { it.fullName.contains(query.trim(), ignoreCase = true) }
        when {
            picker.loading -> LoadingState()
            picker.error != null ->
                Text(picker.error.orEmpty(), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
            shown.isEmpty() -> Text(
                if (picker.repos.isEmpty()) "No repositories yet. Tap Repo access to install the app on some, then Reload."
                else "No match.",
                Modifier.padding(16.dp),
            )
            else -> LazyColumn {
                items(shown, key = { it.fullName }) { repo ->
                    ListItem(
                        headlineContent = { Text(repo.fullName) },
                        supportingContent = { repo.description?.let { Text(it) } },
                        trailingContent = { Text(if (repo.isPrivate) "Private" else "Public") },
                        modifier = Modifier.clickable { viewModel.add(repo, onAdded) },
                    )
                }
            }
        }
    }
}
