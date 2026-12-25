package com.pocketcms

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.pocketcms.feature.content.FilesScreen
import com.pocketcms.feature.dashboard.DashboardScreen
import com.pocketcms.feature.editor.EditorScreen
import com.pocketcms.feature.onboarding.AccountCard
import com.pocketcms.feature.projects.ProjectsScreen
import com.pocketcms.feature.publishing.ChangesScreen
import com.pocketcms.feature.settings.SettingsScreen

/* The Media tab is added when that screen works (BUILD 6). */
private enum class Destination(val route: String, val label: String, val icon: ImageVector) {
    HOME("home", "Home", Icons.Filled.Home),
    PROJECTS("projects", "Projects", Icons.AutoMirrored.Filled.List),
    FILES("files", "Files", Icons.Filled.Menu),
    CHANGES("changes", "Changes", Icons.Filled.Check),
    SETTINGS("settings", "Settings", Icons.Filled.Settings),
}

private fun NavHostController.switchTo(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PocketNavigation(state: ShellState, onSelectProject: (String) -> Unit) {
    val navController = rememberNavController()
    val entry by navController.currentBackStackEntryAsState()
    val current = entry?.destination?.route

    BoxWithConstraints {
        val wide = maxWidth >= 600.dp
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("PocketCMS") },
                    actions = { ProjectSelector(state, onSelectProject) },
                )
            },
            bottomBar = {
                if (!wide) NavigationBar {
                    Destination.entries.forEach {
                        NavigationBarItem(
                            selected = current == it.route,
                            onClick = { navController.switchTo(it.route) },
                            icon = { Icon(it.icon, contentDescription = null) },
                            label = { Text(it.label) },
                        )
                    }
                }
            },
        ) { padding ->
            Row(Modifier.padding(padding).consumeWindowInsets(padding)) {
                if (wide) NavigationRail {
                    Destination.entries.forEach {
                        NavigationRailItem(
                            selected = current == it.route,
                            onClick = { navController.switchTo(it.route) },
                            icon = { Icon(it.icon, contentDescription = null) },
                            label = { Text(it.label) },
                        )
                    }
                }
                NavHost(navController, startDestination = Destination.HOME.route, Modifier.weight(1f)) {
                    composable(Destination.HOME.route) { DashboardScreen(account = { AccountCard() }) }
                    composable(Destination.FILES.route) {
                        FilesScreen(editor = { project, path, onClose -> EditorScreen(project, path, onClose) })
                    }
                    composable(Destination.PROJECTS.route) {
                        ProjectsScreen(onOpen = { navController.switchTo(Destination.HOME.route) })
                    }
                    composable(Destination.CHANGES.route) { ChangesScreen() }
                    composable(Destination.SETTINGS.route) { SettingsScreen(account = { AccountCard() }) }
                }
            }
        }
    }
}

@Composable
private fun ProjectSelector(state: ShellState, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val name = state.projectNames.firstOrNull { it.first == state.selectedId }?.second ?: return
    TextButton(onClick = { open = true }) { Text("$name ▾") }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        state.projectNames.forEach { (id, label) ->
            DropdownMenuItem(text = { Text(label) }, onClick = { onSelect(id); open = false })
        }
    }
}
