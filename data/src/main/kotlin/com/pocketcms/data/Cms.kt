package com.pocketcms.data

import android.content.Context
import com.pocketcms.domain.cms.CmsConfig
import com.pocketcms.domain.cms.parsePagesConfig
import com.pocketcms.domain.content.TextFormat
import com.pocketcms.domain.model.Draft
import com.pocketcms.domain.model.DraftStatus
import com.pocketcms.domain.model.Project
import com.pocketcms.domain.model.RepoError
import com.pocketcms.domain.repository.CmsProvider
import com.pocketcms.domain.repository.ContentRepository
import com.pocketcms.domain.repository.DraftRepository
import com.pocketcms.domain.repository.MediaRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Configuration-aware editing from the repository's own .pages.yml. No Pages CMS account is used. */
class RepositoryCmsProvider @Inject constructor(private val content: ContentRepository) : CmsProvider {
    override suspend fun config(project: Project): CmsConfig? {
        val source = try {
            content.open(project, ".pages.yml").source
        } catch (e: RepoError.NotFound) {
            return null
        }
        return parsePagesConfig(TextFormat.of(source).normalize(source))
    }
}

class LocalMediaRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val drafts: DraftRepository,
) : MediaRepository {
    override suspend fun stageUpload(project: Project, path: String, bytes: ByteArray, baseRevision: String?) {
        val previous = drafts.find(project.id, project.branch, path)
        val revision = previous?.originalRevision ?: baseRevision
        if (previous != null) drafts.discard(project.id, project.branch, path)
        val file = withContext(Dispatchers.IO) {
            val folder = File(context.filesDir, "uploads").apply { mkdirs() }
            File(folder, UUID.randomUUID().toString()).apply { writeBytes(bytes) }
        }
        val now = System.currentTimeMillis()
        drafts.save(
            Draft(project.id, project.branch, path, revision, "", file.absolutePath, now, now, DraftStatus.UPLOAD),
        )
    }
}
