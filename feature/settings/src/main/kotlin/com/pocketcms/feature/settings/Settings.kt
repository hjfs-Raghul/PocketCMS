package com.pocketcms.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pocketcms.core.designsystem.LoadingState
import com.pocketcms.core.designsystem.SectionCard
import com.pocketcms.domain.model.AppSettings
import com.pocketcms.domain.model.GithubAppConfig
import com.pocketcms.domain.model.ThemeMode
import com.pocketcms.domain.repository.SettingsRepository
import com.pocketcms.domain.usecase.isPlausibleClientId
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: SettingsRepository,
    config: GithubAppConfig,
) : ViewModel() {
    val needsClientId = config.clientId.isEmpty()

    val state = repository.settings
        .stateIn<AppSettings?>(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setTheme(mode: ThemeMode) { viewModelScope.launch { repository.setThemeMode(mode) } }
    fun setClientId(id: String) { viewModelScope.launch { repository.setGithubClientId(id) } }
}

@Composable
fun SettingsScreen(account: @Composable () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings = state ?: return LoadingState()
    var clientId by rememberSaveable { mutableStateOf(settings.githubClientId) }
    val trimmed = clientId.trim()
    val invalid = trimmed.isNotEmpty() && !isPlausibleClientId(trimmed)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        account()
        SectionCard("Theme") {
            ThemeMode.entries.forEach { mode ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(
                        selected = mode == settings.themeMode,
                        role = Role.RadioButton,
                        onClick = { viewModel.setTheme(mode) },
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RadioButton(selected = mode == settings.themeMode, onClick = null)
                    Text(mode.name.lowercase().replaceFirstChar { it.uppercase() })
                }
            }
        }
        if (viewModel.needsClientId) SectionCard("GitHub App") {
            Text("Client ID only. Never enter a client secret or token here. Needed because this build has no client ID built in.")
            OutlinedTextField(
                value = clientId,
                onValueChange = { clientId = it },
                label = { Text("Client ID") },
                singleLine = true,
                isError = invalid,
                supportingText = {
                    if (invalid) Text("This doesn't look like a GitHub App client ID.")
                    else if (trimmed == settings.githubClientId && trimmed.isNotEmpty()) Text("Saved")
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = { viewModel.setClientId(trimmed) },
                enabled = !invalid && trimmed != settings.githubClientId,
            ) { Text("Save") }
        }
    }
}
