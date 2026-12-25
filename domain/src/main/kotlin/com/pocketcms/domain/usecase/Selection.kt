package com.pocketcms.domain.usecase

import com.pocketcms.domain.model.Project
import com.pocketcms.domain.repository.ProjectRepository
import com.pocketcms.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** Emits when the selected project or its branch changes. */
fun selectedProject(projects: ProjectRepository, settings: SettingsRepository): Flow<Project?> =
    combine(projects.observeProjects(), settings.settings) { list, s ->
        val id = resolveSelection(s.selectedProjectId, list.map { it.id })
        list.firstOrNull { it.id == id }
    }.distinctUntilChanged { old, new -> old?.id == new?.id && old?.branch == new?.branch }
