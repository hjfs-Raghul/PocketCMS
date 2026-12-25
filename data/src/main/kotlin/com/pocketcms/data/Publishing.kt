package com.pocketcms.data

import com.pocketcms.domain.model.Conflict
import com.pocketcms.domain.model.Draft
import com.pocketcms.domain.model.DraftStatus
import com.pocketcms.domain.model.FileChange
import com.pocketcms.domain.model.Project
import com.pocketcms.domain.model.PublishOutcome
import com.pocketcms.domain.model.RepoError
import com.pocketcms.domain.repository.DraftRepository
import com.pocketcms.domain.repository.ProjectRepository
import com.pocketcms.domain.repository.PublishingRepository
import com.pocketcms.domain.repository.RepositoryProvider
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Singleton
class GitPublishingRepository @Inject constructor(
    private val remote: RepositoryProvider,
    private val drafts: DraftRepository,
    private val projects: ProjectRepository,
) : PublishingRepository {
    private val lock = Mutex()

    override suspend fun publish(project: Project, selected: List<Draft>, message: String): PublishOutcome =
        lock.withLock {
            val changes = selected.map {
                when (it.status) {
                    DraftStatus.DELETED -> FileChange(it.path, null, it.originalRevision)
                    DraftStatus.UPLOAD -> {
                        val file = File(it.modifiedSource)
                        if (!file.exists()) throw RepoError.Failed("The upload for ${it.path} is gone. Discard and add it again.")
                        FileChange(it.path, null, it.originalRevision, file.readBytes())
                    }
                    else -> FileChange(it.path, it.modifiedSource, it.originalRevision)
                }
            }
            val outcome = remote.publish(project.repository, project.branch, changes, message)
            if (outcome is PublishOutcome.Published) {
                selected.forEach { published ->
                    // Keep a draft that was edited again while publishing was running.
                    val now = drafts.find(published.projectId, published.branch, published.path)
                    if (now?.modifiedAt == published.modifiedAt) {
                        drafts.discard(published.projectId, published.branch, published.path)
                    }
                }
                try {
                    projects.refresh(project.id)
                } catch (e: RepoError) {
                    // The commit succeeded; only the dashboard refresh failed.
                }
            }
            outcome
        }

    override suspend fun keepMine(draft: Draft, conflict: Conflict) {
        val isText = draft.status != DraftStatus.UPLOAD && draft.status != DraftStatus.DELETED
        if (isText && conflict.remoteRevision != null && conflict.remoteText == null) {
            throw RepoError.Failed("The GitHub version is binary or too large, so it can't be replaced here.")
        }
        // Deleting something already deleted needs no draft.
        if (draft.status == DraftStatus.DELETED && conflict.remoteRevision == null) {
            drafts.discard(draft.projectId, draft.branch, draft.path)
            return
        }
        drafts.save(
            draft.copy(
                originalRevision = conflict.remoteRevision,
                originalSource = conflict.remoteText.orEmpty(),
                modifiedAt = System.currentTimeMillis(),
            ),
        )
    }
}
