package com.pocketcms.feature.content

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketcms.domain.cms.CmsConfig
import com.pocketcms.domain.cms.CmsContent
import com.pocketcms.domain.cms.CmsField
import com.pocketcms.domain.cms.ConfigError
import com.pocketcms.domain.cms.STARTER_CONFIG
import com.pocketcms.domain.cms.appendEntry
import com.pocketcms.domain.cms.flatten
import com.pocketcms.domain.cms.itemData
import com.pocketcms.domain.cms.referenceOptions
import com.pocketcms.domain.content.ContentEngine
import com.pocketcms.domain.cms.entryData
import com.pocketcms.domain.cms.entryPath
import com.pocketcms.domain.cms.newEntrySource
import com.pocketcms.domain.content.TextFormat
import com.pocketcms.domain.model.Draft
import com.pocketcms.domain.model.DraftStatus
import com.pocketcms.domain.model.Project
import com.pocketcms.domain.model.RepoEntry
import com.pocketcms.domain.model.RepoError
import com.pocketcms.domain.repository.CmsProvider
import com.pocketcms.domain.repository.ContentRepository
import com.pocketcms.domain.repository.DraftRepository
import com.pocketcms.domain.repository.FileRepository
import com.pocketcms.domain.repository.ProjectRepository
import com.pocketcms.domain.repository.SettingsRepository
import com.pocketcms.domain.usecase.parentPath
import com.pocketcms.domain.usecase.pathProblem
import com.pocketcms.domain.usecase.selectedProject
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ContentUi(
    val project: Project? = null,
    val config: CmsConfig? = null,
    val loading: Boolean = false,
    val selected: CmsContent? = null,
    val folder: String = "",
    val entries: List<RepoEntry> = emptyList(),
    val creating: Boolean = false,
    /** The list field being added to, or null when creating a whole entry. */
    val listField: CmsField? = null,
    val references: Map<String, List<String>> = emptyMap(),
    val openPath: String? = null,
    val error: String? = null,
)

@HiltViewModel
class ContentViewModel @Inject constructor(
    projects: ProjectRepository,
    settings: SettingsRepository,
    private val cms: CmsProvider,
    private val files: FileRepository,
    private val content: ContentRepository,
    private val drafts: DraftRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(ContentUi(loading = true))
    val state = _state.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch {
            selectedProject(projects, settings).collect { project ->
                job?.cancel()
                _state.value = ContentUi(project = project)
                reload()
            }
        }
    }

    private fun run(block: suspend (Project) -> Unit) {
        val project = _state.value.project ?: return
        job?.cancel()
        job = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                block(project)
            } catch (e: RepoError) {
                _state.update { it.copy(error = e.message) }
            } catch (e: ConfigError) {
                _state.update { it.copy(error = e.message) }
            } finally {
                _state.update { it.copy(loading = false) }
            }
        }
    }

    fun reload() = run { project ->
        val config = cms.config(project)
        _state.update { it.copy(config = config, selected = null, creating = false) }
    }

    fun select(item: CmsContent) {
        _state.update { it.copy(selected = item, entries = emptyList(), creating = false, error = null) }
        if (item.isCollection) openFolder(item.path)
    }

    fun openFolder(folder: String) {
        _state.update { it.copy(folder = folder, entries = emptyList()) }
        run { project ->
            val item = _state.value.selected
            val entries = files.list(project, folder).filter {
                if (it.isDirectory) item?.subfolders != false else it.name !in item?.exclude.orEmpty()
            }
            _state.update { it.copy(entries = entries) }
        }
    }

    /** Steps back one level. */
    fun back() {
        val ui = _state.value
        val selected = ui.selected
        when {
            ui.openPath != null -> {
                _state.update { it.copy(openPath = null) }
                when {
                    selected == null -> reload()
                    selected.isCollection -> openFolder(ui.folder)
                }
            }
            ui.creating -> _state.update { it.copy(creating = false, error = null) }
            selected?.isCollection == true && ui.folder != selected.path -> openFolder(parentPath(ui.folder))
            else -> _state.update { it.copy(selected = null, error = null) }
        }
    }

    fun open(path: String) = _state.update { it.copy(openPath = path, error = null) }

    fun startCreating(listField: CmsField? = null) {
        val ui = _state.value
        val config = ui.config ?: return
        val item = ui.selected ?: return
        _state.update { it.copy(creating = true, listField = listField, error = null) }
        run { project ->
            val references = referenceOptions(config, item.fields, project, files)
            _state.update { it.copy(references = references) }
        }
    }

    private suspend fun saveNew(project: Project, path: String, source: String) {
        val now = System.currentTimeMillis()
        drafts.save(Draft(project.id, project.branch, path, null, "", source, now, now, DraftStatus.EDITING))
    }

    fun createStarterConfig() = run { project ->
        saveNew(project, ".pages.yml", STARTER_CONFIG)
        _state.update { it.copy(openPath = ".pages.yml") }
    }

    /** Creates a local draft from the form. Nothing is sent to GitHub. */
    fun submit(values: Map<String, Any?>) {
        val ui = _state.value
        val item = ui.selected ?: return
        val listField = ui.listField
        run { project ->
            val path = when {
                listField != null -> {
                    addToList(project, item.path) { path, source ->
                        val record = itemData(listField, values)
                        ContentEngine.appendRecord(path, source, listOf(listField.name), record)
                            ?: ContentEngine.addKey(path, source, emptyList(), listField.name, listOf(record))
                            ?: throw ConfigError("Couldn't add this safely. Use Source mode.")
                    }
                    item.path
                }
                item.isCollection -> {
                    val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                    val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
                    val data = entryData(item.fields, values)
                    // A new entry goes into the folder being viewed.
                    val path = entryPath(item.copy(path = ui.folder), flatten(values), date, time)
                    pathProblem(path)?.let { throw ConfigError(it) }
                    val exists = drafts.find(project.id, project.branch, path) != null ||
                        files.list(project, parentPath(path)).any { it.path == path }
                    if (exists) throw ConfigError("$path already exists. Change the title.")
                    saveNew(project, path, newEntrySource(path, data))
                    path
                }
                else -> {
                    val data = entryData(item.fields, values)
                    addToList(project, item.path) { path, source -> appendEntry(path, source, data) }
                    item.path
                }
            }
            _state.update { it.copy(creating = false, openPath = path) }
        }
    }

    private suspend fun addToList(project: Project, path: String, change: (String, String) -> String) {
        val opened = content.open(project, path)
        val format = TextFormat.of(opened.source)
        val updated = change(path, format.normalize(opened.source))
        val now = System.currentTimeMillis()
        drafts.save(
            Draft(
                project.id, project.branch, path, opened.revision, opened.originalSource, format.restore(updated),
                opened.draftCreatedAt ?: now, now, DraftStatus.EDITING,
            ),
        )
    }
}
