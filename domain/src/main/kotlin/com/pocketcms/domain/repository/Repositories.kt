package com.pocketcms.domain.repository

import com.pocketcms.domain.model.AppSettings
import com.pocketcms.domain.model.ContentDocument
import com.pocketcms.domain.model.Dashboard
import com.pocketcms.domain.model.Draft
import com.pocketcms.domain.model.Project
import com.pocketcms.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow

/* Implemented in BUILD 1. */

interface ProjectRepository {
    fun observeProjects(): Flow<List<Project>>
    fun observeDashboard(projectId: String): Flow<Dashboard?>
    suspend fun addSampleProject(): String
    suspend fun removeProject(projectId: String)
}

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setGithubClientId(clientId: String)
    suspend fun selectProject(projectId: String?)
}

/* Contracts for later builds. No implementations yet; signatures may grow. */

interface AuthenticationProvider {
    suspend fun isConnected(): Boolean
    suspend fun disconnect()
}

interface RepositoryProvider {
    suspend fun listBranches(repository: String): List<String>
    suspend fun readFile(repository: String, branch: String, path: String): ContentDocument
}

interface CmsProvider {
    suspend fun supports(repository: String, branch: String): Boolean
}

interface ContentRepository {
    suspend fun load(projectId: String, path: String): ContentDocument
}

interface DraftRepository {
    fun observeDrafts(projectId: String): Flow<List<Draft>>
    suspend fun save(draft: Draft)
    suspend fun discard(projectId: String, branch: String, path: String)
}

interface PublishingRepository {
    /** Must only be called from an explicit user action. */
    suspend fun publish(drafts: List<Draft>, message: String): String
}

interface MediaRepository {
    suspend fun list(projectId: String, directory: String): List<String>
}
