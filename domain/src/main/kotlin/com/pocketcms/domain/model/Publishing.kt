package com.pocketcms.domain.model

/** [content] null means delete. [baseRevision] null means the file is expected not to exist yet. */
class FileChange(
    val path: String,
    val content: String?,
    val baseRevision: String?,
    /** Set for binary uploads, in which case [content] is ignored. */
    val bytes: ByteArray? = null,
)

data class WorkflowRun(val name: String, val status: String, val url: String, val commit: String, val createdAt: Long)

/** The file differs on GitHub from what the draft started from. Null revision means it is gone. */
data class Conflict(val path: String, val remoteRevision: String?, val remoteText: String?)

sealed interface PublishOutcome {
    /** [commitHash] is null when GitHub already had every change. */
    data class Published(val commitHash: String?, val message: String, val paths: List<String>) : PublishOutcome
    data class Conflicts(val files: List<Conflict>) : PublishOutcome
}

data class ChangedFile(val path: String, val status: String, val additions: Int, val deletions: Int, val patch: String?)

data class CommitDetail(val commit: Commit, val author: String, val files: List<ChangedFile>)
