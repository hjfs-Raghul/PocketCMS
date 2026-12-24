package com.pocketcms

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.hilt.navigation.compose.hiltViewModel
import com.pocketcms.core.designsystem.PocketTheme
import com.pocketcms.domain.model.ThemeMode
import com.pocketcms.domain.repository.ProjectRepository
import com.pocketcms.domain.repository.SettingsRepository
import com.pocketcms.domain.usecase.resolveSelection
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltAndroidApp
class PocketApp : Application()

data class ShellState(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val projectNames: List<Pair<String, String>> = emptyList(),
    val selectedId: String? = null,
)

@HiltViewModel
class ShellViewModel @Inject constructor(
    projects: ProjectRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    val state = combine(projects.observeProjects(), settings.settings) { list, s ->
        ShellState(
            s.themeMode,
            list.map { it.id to it.name },
            resolveSelection(s.selectedProjectId, list.map { it.id }),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ShellState())

    fun select(id: String) { viewModelScope.launch { settings.selectProject(id) } }
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val viewModel: ShellViewModel = hiltViewModel()
            val state by viewModel.state.collectAsStateWithLifecycle()
            val dark = when (state.theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            // Keeps status bar icons readable when the app theme differs from the system theme.
            DisposableEffect(dark) {
                val style = SystemBarStyle.auto(
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT,
                ) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            PocketTheme(dark) { PocketNavigation(state, viewModel::select) }
        }
    }
}
