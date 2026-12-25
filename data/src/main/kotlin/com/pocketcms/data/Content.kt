package com.pocketcms.data

import com.pocketcms.core.database.ContentDraftEntity
import com.pocketcms.core.database.ProjectDao
import com.pocketcms.domain.model.Draft
import com.pocketcms.domain.model.DraftStatus
import com.pocketcms.domain.model.OpenedContent
import com.pocketcms.domain.model.Project
import com.pocketcms.domain.model.RemoteFile
import com.pocketcms.domain.model.RepoError
import com.pocketcms.domain.repository.ContentRepository
import com.pocketcms.domain.repository.DraftRepository
import com.pocketcms.domain.repository.FileRepository
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private fun ContentDraftEntity.toDomain() = Draft(
    projectId, branch, path, originalRevision, originalSource, modifiedSource, createdAt, modifiedAt,
    DraftStatus.entries.firstOrNull { it.name == status } ?: DraftStatus.EDITING,
)

/** Drafts live only in the local database. Nothing here talks to the remote. */
class RoomDraftRepository @Inject constructor(private val dao: ProjectDao) : DraftRepository {
    override fun observeDrafts(projectId: String): Flow<List<Draft>> =
        dao.observeDrafts(projectId).map { rows -> rows.map { it.toDomain() } }

    override suspend fun find(projectId: String, branch: String, path: String): Draft? =
        dao.draft(projectId, branch, path)?.toDomain()

    override suspend fun save(draft: Draft) = with(draft) {
        dao.upsertDraft(
            ContentDraftEntity(
                projectId, branch, path, originalRevision, originalSource, modifiedSource,
                createdAt, modifiedAt, status.name,
            ),
        )
    }

    override suspend fun discard(projectId: String, branch: String, path: String) {
        val draft = dao.draft(projectId, branch, path)
        if (draft?.status == DraftStatus.UPLOAD.name) File(draft.modifiedSource).delete()
        dao.deleteDraft(projectId, branch, path)
    }
}

class DraftAwareContentRepository @Inject constructor(
    private val files: FileRepository,
    private val drafts: DraftRepository,
) : ContentRepository {
    override suspend fun open(project: Project, path: String): OpenedContent {
        val draft = drafts.find(project.id, project.branch, path)
        if (draft?.status == DraftStatus.DELETED) {
            throw RepoError.Failed("Marked for deletion. Discard it in Changes to keep the file.")
        }
        if (draft?.status == DraftStatus.UPLOAD) throw RepoError.Failed("This is a pending image upload.")
        val remote: RemoteFile? = try {
            files.read(project, path)
        } catch (e: RepoError) {
            if (draft == null) throw e else null
        }
        if (draft != null) {
            return OpenedContent(
                draft.originalSource, draft.modifiedSource, draft.originalRevision, draft.createdAt,
                remoteChanged = remote != null && remote.sha != draft.originalRevision,
                // A new file has no remote copy, which does not mean we are offline.
                fromCache = draft.originalRevision != null && (remote == null || remote.fromCache),
            )
        }
        val text = remote?.text ?: throw RepoError.Failed("Binary or larger than 1 MB, so it can't be edited here.")
        return OpenedContent(text, text, remote.sha, null, remoteChanged = false, fromCache = remote.fromCache)
    }
}
