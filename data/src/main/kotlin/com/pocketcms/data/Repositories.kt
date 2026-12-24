package com.pocketcms.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pocketcms.core.database.CommitRecordEntity
import com.pocketcms.core.database.ContentDraftEntity
import com.pocketcms.core.database.ProjectDao
import com.pocketcms.core.database.ProjectEntity
import com.pocketcms.domain.model.AppSettings
import com.pocketcms.domain.model.Commit
import com.pocketcms.domain.model.Dashboard
import com.pocketcms.domain.model.DraftStatus
import com.pocketcms.domain.model.Project
import com.pocketcms.domain.model.ThemeMode
import com.pocketcms.domain.repository.ProjectRepository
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

private const val SAMPLE_ID = "sample"

private fun ProjectEntity.toDomain() =
    Project(id, name, repository, activeBranch, lastSyncAt, isSample)

class RoomProjectRepository @Inject constructor(private val dao: ProjectDao) : ProjectRepository {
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

    /** User-initiated demo data, always flagged isSample so the UI can label it. */
    override suspend fun addSampleProject(): String {
        val now = System.currentTimeMillis()
        dao.seed(
            ProjectEntity(SAMPLE_ID, "Sample website", "example/sample-site", "main", null, now, true),
            ContentDraftEntity(
                SAMPLE_ID, "main", "content/about.md", null, "# About\n", "# About us\n",
                now, now, DraftStatus.EDITING.name,
            ),
            listOf(
                CommitRecordEntity(SAMPLE_ID, "0000001", "Sample: update home page", now - 3_600_000),
                CommitRecordEntity(SAMPLE_ID, "0000002", "Sample: initial content", now - 86_400_000),
            ),
        )
        return SAMPLE_ID
    }

    override suspend fun removeProject(projectId: String) = dao.delete(projectId)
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
            )
        }

    override suspend fun setThemeMode(mode: ThemeMode) = put(THEME, mode.name)
    override suspend fun setGithubClientId(clientId: String) = put(CLIENT_ID, clientId)
    override suspend fun selectProject(projectId: String?) = put(SELECTED, projectId)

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
}
