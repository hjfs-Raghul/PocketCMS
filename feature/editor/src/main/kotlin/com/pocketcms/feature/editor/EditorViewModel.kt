package com.pocketcms.feature.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pocketcms.domain.cms.CmsContent
import com.pocketcms.domain.cms.ConfigError
import com.pocketcms.domain.cms.contentFor
import com.pocketcms.domain.cms.EditAction
import com.pocketcms.domain.cms.emptyValue
import com.pocketcms.domain.cms.entryData
import com.pocketcms.domain.cms.itemData
import com.pocketcms.domain.cms.referenceOptions
import com.pocketcms.domain.cms.publicPath
import com.pocketcms.domain.content.ContentEngine
import com.pocketcms.domain.content.ParsedDocument
import com.pocketcms.domain.content.TextFormat
import com.pocketcms.domain.content.formatJson
import com.pocketcms.domain.model.Draft
import com.pocketcms.domain.model.DraftStatus
import com.pocketcms.domain.model.Project
import com.pocketcms.domain.model.RepoError
import com.pocketcms.domain.repository.ContentRepository
import com.pocketcms.domain.repository.CmsProvider
import com.pocketcms.domain.repository.DraftRepository
import com.pocketcms.domain.repository.FileRepository
import com.pocketcms.domain.repository.SettingsRepository
import com.pocketcms.domain.usecase.fileKind
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class EditorMode { VISUAL, SOURCE, PREVIEW }

data class EditorUi(
    val key: String = "",
    val path: String = "",
    val loading: Boolean = true,
    val error: String? = null,
    val source: String = "",
    val original: String = "",
    val document: ParsedDocument? = null,
    val mode: EditorMode = EditorMode.VISUAL,
    /** Bumped when text changes from outside the active widget, so it reloads. */
    val version: Int = 0,
    val notice: String? = null,
    val remoteChanged: Boolean = false,
    val fromCache: Boolean = false,
    val isNew: Boolean = false,
    val website: String = "",
    val schema: CmsContent? = null,
    val references: Map<String, List<String>> = emptyMap(),
    /** Public paths of library images; null until requested. */
    val media: List<String>? = null,
) {
    val changed: Boolean get() = isNew || source != original
}

/** A null [draft] means the stored draft should be removed. */
private class SaveOp(val projectId: String, val branch: String, val path: String, val draft: Draft?)

@HiltViewModel
class EditorViewModel @Inject constructor(
    private val content: ContentRepository,
    private val drafts: DraftRepository,
    private val cms: CmsProvider,
    private val files: FileRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(EditorUi())
    val state = _state.asStateFlow()

    private val saves = MutableStateFlow<SaveOp?>(null)
    private val writing = Mutex()
    private var loadJob: Job? = null
    private var project: Project? = null
    private var format = TextFormat(bom = false, crlf = false)
    private var rawOriginal = ""
    private var revision: String? = null
    private var createdAt = 0L

    init {
        // StateFlow conflates, so fast typing writes only the latest text.
        viewModelScope.launch {
            saves.filterNotNull().collect { op ->
                writing.withLock {
                    if (op === saves.value) {
                        if (op.draft == null) drafts.discard(op.projectId, op.branch, op.path)
                        else drafts.save(op.draft)
                    }
                }
            }
        }
    }

    private fun keyOf(project: Project, path: String) = "${project.id}|${project.branch}|$path"

    fun open(target: Project, path: String) {
        // Always re-read: the draft may have been published or discarded since it was last open.
        load(target, path)
    }

    fun reload() {
        project?.let { load(it, _state.value.path) }
    }

    private fun load(target: Project, path: String) {
        loadJob?.cancel()
        project = target
        val key = keyOf(target, path)
        val version = _state.value.version + 1
        _state.value = EditorUi(key = key, path = path, version = version)
        loadJob = viewModelScope.launch {
            try {
                // Let a save for this file finish before reading the draft back.
                val opened = writing.withLock { content.open(target, path) }
                format = TextFormat.of(opened.originalSource)
                rawOriginal = opened.originalSource
                revision = opened.revision
                createdAt = opened.draftCreatedAt ?: 0L
                val source = format.normalize(opened.source)
                val document = ContentEngine.parse(path, source)
                var references = emptyMap<String, List<String>>()
                val schema = try {
                    cms.config(target)?.let { config ->
                        contentFor(config, path)?.also { references = referenceOptions(config, it.fields, target, files) }
                    }
                } catch (e: RepoError) {
                    null
                } catch (e: ConfigError) {
                    null
                }
                _state.value = EditorUi(
                    key = key,
                    path = path,
                    loading = false,
                    source = source,
                    original = format.normalize(opened.originalSource),
                    document = document,
                    mode = if (document.visualBlocked == null) EditorMode.VISUAL else EditorMode.SOURCE,
                    version = version,
                    remoteChanged = opened.remoteChanged,
                    fromCache = opened.fromCache,
                    schema = schema,
                    references = references,
                    isNew = opened.revision == null,
                    website = settings.settings.first().projectValues["site|${target.id}"].orEmpty(),
                )
            } catch (e: RepoError) {
                _state.update { it.copy(loading = false, error = e.message) }
            }
        }
    }

    fun update(source: String) {
        val current = _state.value
        val owner = project ?: return
        if (current.loading || source == current.source) return
        _state.value = current.copy(source = source, document = ContentEngine.parse(current.path, source), notice = null)
        // A new file stays a draft even while empty.
        val draft = if (source == current.original && !current.isNew) null else {
            val now = System.currentTimeMillis()
            if (createdAt == 0L) createdAt = now
            Draft(
                owner.id, owner.branch, current.path, revision, rawOriginal, format.restore(source),
                createdAt, now, DraftStatus.EDITING,
            )
        }
        saves.value = SaveOp(owner.id, owner.branch, current.path, draft)
    }

    fun setMode(mode: EditorMode) {
        _state.update {
            if (mode == EditorMode.VISUAL && it.document?.visualBlocked != null) it
            else it.copy(mode = mode, version = it.version + 1, notice = null)
        }
    }

    private fun apply(result: String?, structural: Boolean): Boolean {
        if (result == null) {
            _state.update { it.copy(notice = "That change can't be applied safely. Use Source mode.") }
            return false
        }
        update(result)
        if (structural) _state.update { it.copy(version = it.version + 1) }
        return true
    }

    fun setField(field: List<Any>, value: String): Boolean =
        ContentEngine.setValue(_state.value.path, _state.value.source, field, value).let { result ->
            if (result != null) apply(result, false) else false
        }

    fun addItem(field: List<Any>, value: String) =
        apply(ContentEngine.addItem(_state.value.path, _state.value.source, field, value), true)

    fun removeItem(field: List<Any>, index: Int) =
        apply(ContentEngine.removeItem(_state.value.path, _state.value.source, field, index), true)

    fun moveItem(field: List<Any>, from: Int, to: Int) =
        apply(ContentEngine.moveItem(_state.value.path, _state.value.source, field, from, to), true)

    fun addRecord(action: EditAction.AddItem, values: Map<String, Any?>): Boolean {
        val record = try {
            action.field?.let { itemData(it, values) } ?: entryData(action.fields, values)
        } catch (e: ConfigError) {
            _state.update { it.copy(notice = e.message) }
            return false
        }
        return apply(ContentEngine.appendRecord(_state.value.path, _state.value.source, action.path, record), true)
    }

    fun removeRecord(list: List<Any>, index: Int) =
        apply(ContentEngine.removeRecord(_state.value.path, _state.value.source, list, index), true)

    fun addField(action: EditAction.AddField) = apply(
        ContentEngine.addKey(
            _state.value.path, _state.value.source, action.path, action.field.name, emptyValue(action.field),
        ),
        true,
    )

    fun setBody(body: String) = update(ContentEngine.setBody(_state.value.path, _state.value.source, body))

    fun formatSource() {
        if (_state.value.document?.error == null) apply(formatJson(_state.value.source), true)
    }

    /** Images from the configured media folders, or the folder chosen on the Media tab. */
    fun loadMedia() {
        val owner = project ?: return
        viewModelScope.launch {
            try {
                val libraries = try {
                    cms.config(owner)?.media.orEmpty()
                } catch (e: ConfigError) {
                    emptyList()
                }
                val folders = libraries.map { it.input }.ifEmpty {
                    listOfNotNull(settings.settings.first().projectValues["media|${owner.id}"])
                }
                val paths = folders.flatMap { files.list(owner, it) }
                    .filter { !it.isDirectory && fileKind(it.name) == "Image" }
                    .map { publicPath(it.path, libraries) }
                _state.update { it.copy(media = paths) }
            } catch (e: RepoError) {
                _state.update { it.copy(media = emptyList(), notice = e.message) }
            }
        }
    }

    fun discard() {
        val owner = project ?: return
        val path = _state.value.path
        val wasNew = _state.value.isNew
        saves.value = null
        createdAt = 0L
        viewModelScope.launch {
            writing.withLock { drafts.discard(owner.id, owner.branch, path) }
            if (wasNew) _state.update { it.copy(error = "New file discarded. Go back.") }
            else load(owner, path)
        }
    }
}
