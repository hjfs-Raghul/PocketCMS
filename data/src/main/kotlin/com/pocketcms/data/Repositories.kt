package com.pocketcms.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pocketcms.core.database.CommitRecordEntity
import com.pocketcms.core.database.CachedFileEntity
import com.pocketcms.core.database.ProjectDao
import com.pocketcms.core.database.ProjectEntity
import com.pocketcms.domain.model.AppSettings
import com.pocketcms.domain.model.Commit
import com.pocketcms.domain.model.Dashboard
import com.pocketcms.domain.model.RemoteFile
import com.pocketcms.domain.model.RemoteRepo
import com.pocketcms.domain.model.RepoEntry
import com.pocketcms.domain.model.RepoError
import com.pocketcms.domain.model.Project
import com.pocketcms.domain.model.ThemeMode
import com.pocketcms.domain.repository.CmsProvider
import com.pocketcms.domain.repository.ContentRepository
import com.pocketcms.domain.repository.MediaRepository
import com.pocketcms.domain.repository.DraftRepository
import com.pocketcms.domain.repository.FileRepository
import com.pocketcms.domain.repository.ProjectRepository
import com.pocketcms.domain.repository.PublishingRepository
import com.pocketcms.domain.repository.RepositoryProvider
import com.pocketcms.domain.repository.SettingsRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

private fun ProjectEntity.toDomain() =
    Project(id, name, repository, activeBranch, lastSyncAt, isSample)

class RoomProjectRepository @Inject constructor(
    private val dao: ProjectDao,
    private val remote: RepositoryProvider,
) : ProjectRepository {
    override fun observeProjects(): Flow<List<Project>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override fun observeDashboard(projectId: String): Flow<Dashboard?> =
        combine(
            dao.observe(projectId),
            dao.observeDraftCount(projectId),
            dao.observeCommits(projectId),
        ) { project, drafts, commits ->
            project?.let {
                Dashboard(it.toDomain(), drafts, commits.map { c -> Commit(c.hash, c.message, c.committedAt) })
            }
        }

    override suspend fun addProject(repo: RemoteRepo): String {
        val id = "github:" + repo.fullName
        val existing = dao.find(id)
        dao.upsert(
            existing?.copy(lastOpenedAt = System.currentTimeMillis())
                ?: ProjectEntity(
                    id, repo.fullName.substringAfter('/'), repo.fullName, repo.defaultBranch,
                    null, System.currentTimeMillis(), false,
                ),
        )
        return id
    }

    override suspend fun setBranch(projectId: String, branch: String) {
        dao.clearCommits(projectId)
        dao.setBranch(projectId, branch)
    }

    override suspend fun refresh(projectId: String) {
        val project = dao.find(projectId) ?: return
        val commits = remote.recentCommits(project.repository, project.activeBranch)
        // The branch may have been switched while the request was running.
        if (dao.find(projectId)?.activeBranch != project.activeBranch) return
        dao.replaceCommits(projectId, commits.map { CommitRecordEntity(projectId, it.hash, it.message, it.committedAt) })
        dao.setSynced(projectId, System.currentTimeMillis())
    }

    override suspend fun removeProject(projectId: String) = dao.delete(projectId)
}

class CachingFileRepository @Inject constructor(
    private val dao: ProjectDao,
    private val remote: RepositoryProvider,
) : FileRepository {
    override suspend fun read(project: Project, path: String): RemoteFile = try {
        remote.readFile(project.repository, project.branch, path).also {
            dao.cacheFile(
                CachedFileEntity(project.id, project.branch, it.path, it.sha, it.text, System.currentTimeMillis()),
            )
        }
    } catch (e: RepoError.Offline) {
        val cached = dao.cachedFile(project.id, project.branch, path)
        val text = cached?.content ?: throw e
        RemoteFile(path, cached.sha, text.toByteArray().size.toLong(), text, fromCache = true)
    }

    override suspend fun list(project: Project, path: String): List<RepoEntry> {
        val key = "dir:$path"
        return try {
            val entries = remote.listDirectory(project.repository, project.branch, path)
            val saved = entries.joinToString("\n") { "${it.isDirectory}\t${it.size}\t${it.sha}\t${it.path}" }
            dao.cacheFile(CachedFileEntity(project.id, project.branch, key, "", saved, System.currentTimeMillis()))
            entries
        } catch (e: RepoError.NotFound) {
            emptyList()
        } catch (e: RepoError.Offline) {
            val saved = dao.cachedFile(project.id, project.branch, key)?.content ?: throw e
            saved.lines().filter { it.isNotEmpty() }.map {
                val (folder, size, sha, name) = it.split('\t', limit = 4)
                RepoEntry(name, folder.toBoolean(), size.toLong(), sha)
            }
        }
    }
}

private val Context.settingsStore by preferencesDataStore("settings")
private val THEME = stringPreferencesKey("theme")
private val CLIENT_ID = stringPreferencesKey("github_client_id")
private val SELECTED = stringPreferencesKey("selected_project")

class DataStoreSettingsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) : SettingsRepository {
    override val settings: Flow<AppSettings> = context.settingsStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { p ->
            AppSettings(
                themeMode = ThemeMode.entries.firstOrNull { it.name == p[THEME] } ?: ThemeMode.SYSTEM,
                githubClientId = p[CLIENT_ID].orEmpty(),
                selectedProjectId = p[SELECTED],
                projectValues = p.asMap().entries
                    .filter { "|" in it.key.name }
                    .associate { it.key.name to it.value.toString() },
            )
        }

    override suspend fun setThemeMode(mode: ThemeMode) = put(THEME, mode.name)
    override suspend fun setGithubClientId(clientId: String) = put(CLIENT_ID, clientId)
    override suspend fun selectProject(projectId: String?) = put(SELECTED, projectId)
    override suspend fun setProjectValue(key: String, value: String) = put(stringPreferencesKey(key), value)

    private suspend fun put(key: Preferences.Key<String>, value: String?) {
        context.settingsStore.edit { if (value == null) it.remove(key) else it[key] = value }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DataModule {
    @Binds @Singleton
    abstract fun projects(impl: RoomProjectRepository): ProjectRepository

    @Binds @Singleton
    abstract fun settings(impl: DataStoreSettingsRepository): SettingsRepository

    @Binds
    abstract fun files(impl: CachingFileRepository): FileRepository

    @Binds
    abstract fun drafts(impl: RoomDraftRepository): DraftRepository

    @Binds
    abstract fun content(impl: DraftAwareContentRepository): ContentRepository

    @Binds
    abstract fun publishing(impl: GitPublishingRepository): PublishingRepository

    @Binds
    abstract fun cms(impl: RepositoryCmsProvider): CmsProvider

    @Binds
    abstract fun media(impl: LocalMediaRepository): MediaRepository
}
