package com.pocketcms.feature.publishing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketcms.domain.model.Commit
import com.pocketcms.domain.model.CommitDetail
import com.pocketcms.domain.model.Conflict
import com.pocketcms.domain.model.Draft
import com.pocketcms.domain.model.Project
import com.pocketcms.domain.model.PublishOutcome
import com.pocketcms.domain.model.RepoError
import com.pocketcms.domain.repository.DraftRepository
import com.pocketcms.domain.repository.ProjectRepository
import com.pocketcms.domain.repository.PublishingRepository
import com.pocketcms.domain.repository.RepositoryProvider
import com.pocketcms.domain.repository.SettingsRepository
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

data class ChangesUi(
    val project: Project? = null,
    val drafts: List<Draft> = emptyList(),
    val excluded: Set<String> = emptySet(),
    val message: String = "",
    val busy: Boolean = false,
    val error: String? = null,
    val result: PublishOutcome.Published? = null,
    val conflicts: List<Conflict> = emptyList(),
    val history: List<Commit> = emptyList(),
    val historyPage: Int = 0,
    val historyEnded: Boolean = false,
    val historyLoading: Boolean = false,
    val detail: CommitDetail? = null,
) {
    val selected: List<Draft> get() = drafts.filter { it.path !in excluded }
}

@HiltViewModel
class ChangesViewModel @Inject constructor(
    projects: ProjectRepository,
    settings: SettingsRepository,
    private val draftStore: DraftRepository,
    private val publishing: PublishingRepository,
    private val remote: RepositoryProvider,
) : ViewModel() {
    private val _state = MutableStateFlow(ChangesUi())
    val state = _state.asStateFlow()
    private var draftJob: Job? = null
    private var historyJob: Job? = null

    init {
        viewModelScope.launch {
            combine(projects.observeProjects(), settings.settings) { list, s ->
                val id = resolveSelection(s.selectedProjectId, list.map { it.id })
                list.firstOrNull { it.id == id }
            }
                .distinctUntilChanged { old, new -> old?.id == new?.id && old?.branch == new?.branch }
                .collect { project ->
                    draftJob?.cancel()
                    historyJob?.cancel()
                    _state.value = ChangesUi(project = project)
                    if (project != null) {
                        draftJob = launch {
                            draftStore.observeDrafts(project.id).collect { list ->
                                _state.update { it.copy(drafts = list.filter { d -> d.branch == project.branch }) }
                            }
                        }
                    }
                }
        }
    }

    fun toggle(path: String) = _state.update {
        it.copy(excluded = if (path in it.excluded) it.excluded - path else it.excluded + path)
    }

    fun setMessage(message: String) = _state.update { it.copy(message = message) }

    fun discard(draft: Draft) {
        viewModelScope.launch {
            draftStore.discard(draft.projectId, draft.branch, draft.path)
            _state.update { it.copy(conflicts = it.conflicts.filter { c -> c.path != draft.path }) }
        }
    }

    /** Called only from the confirmation dialog. */
    fun publish(message: String) {
        val ui = _state.value
        val project = ui.project ?: return
        val selected = ui.selected
        if (ui.busy || selected.isEmpty() || message.isBlank()) return
        _state.update { it.copy(busy = true, error = null, result = null, conflicts = emptyList()) }
        viewModelScope.launch {
            try {
                val outcome = publishing.publish(project, selected, message.trim())
                _state.update {
                    when (outcome) {
                        is PublishOutcome.Published ->
                            it.copy(result = outcome, message = "", history = emptyList(), historyPage = 0, historyEnded = false)
                        is PublishOutcome.Conflicts -> it.copy(conflicts = outcome.files)
                    }
                }
            } catch (e: RepoError) {
                _state.update { it.copy(error = e.message) }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    fun keepMine(conflict: Conflict) {
        val draft = _state.value.drafts.firstOrNull { it.path == conflict.path } ?: return
        viewModelScope.launch {
            try {
                publishing.keepMine(draft, conflict)
                _state.update { it.copy(conflicts = it.conflicts - conflict, error = null) }
            } catch (e: RepoError) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun useTheirs(conflict: Conflict) {
        _state.value.drafts.firstOrNull { it.path == conflict.path }?.let(::discard)
    }

    fun loadHistory() {
        val ui = _state.value
        val project = ui.project ?: return
        if (ui.historyLoading || ui.historyEnded) return
        val page = ui.historyPage + 1
        _state.update { it.copy(historyLoading = true, error = null) }
        historyJob = viewModelScope.launch {
            try {
                val commits = remote.history(project.repository, project.branch, page)
                _state.update {
                    it.copy(history = it.history + commits, historyPage = page, historyEnded = commits.size < 20)
                }
            } catch (e: RepoError) {
                _state.update { it.copy(error = e.message) }
            } finally {
                _state.update { it.copy(historyLoading = false) }
            }
        }
    }

    fun openCommit(hash: String) {
        val project = _state.value.project ?: return
        viewModelScope.launch {
            try {
                val detail = remote.commitDetail(project.repository, hash)
                _state.update { it.copy(detail = detail, error = null) }
            } catch (e: RepoError) {
                _state.update { it.copy(error = e.message) }
            }
        }
    }

    fun closeCommit() = _state.update { it.copy(detail = null) }
}
