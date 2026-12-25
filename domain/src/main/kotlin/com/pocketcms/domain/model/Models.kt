package com.pocketcms.domain.model

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val githubClientId: String = "",
    val selectedProjectId: String? = null,
    /** Per-project values keyed "name|projectId". */
    val projectValues: Map<String, String> = emptyMap(),
)

/** Provider-independent project. [repository] is "owner/name" for GitHub. */
data class Project(
    val id: String,
    val name: String,
    val repository: String,
    val branch: String,
    val lastSyncAt: Long?,
    val isSample: Boolean,
)

data class Commit(val hash: String, val message: String, val committedAt: Long)

data class Dashboard(
    val project: Project,
    val pendingDrafts: Int,
    val recentCommits: List<Commit>,
)

enum class ContentFormat { MARKDOWN, MARKDOWN_FRONT_MATTER, JSON, YAML, TOML, PLAIN_TEXT }

enum class DraftStatus { EDITING, READY, CONFLICT, DELETED, UPLOAD }

enum class ValidationStatus { UNCHECKED, VALID, INVALID }

data class ContentDocument(
    val path: String,
    val originalSource: String,
    val format: ContentFormat,
    val fields: Map<String, Any?>,
    val body: String?,
    val revision: String?,
    val modifiedAt: Long,
    val draftStatus: DraftStatus?,
    val validation: ValidationStatus,
)

data class Draft(
    val projectId: String,
    val branch: String,
    val path: String,
    val originalRevision: String?,
    val originalSource: String,
    val modifiedSource: String,
    val createdAt: Long,
    val modifiedAt: Long,
    val status: DraftStatus,
)

/** A file ready for editing: the remote original plus any local draft. */
data class OpenedContent(
    val originalSource: String,
    val source: String,
    val revision: String?,
    val draftCreatedAt: Long?,
    val remoteChanged: Boolean,
    val fromCache: Boolean,
)
