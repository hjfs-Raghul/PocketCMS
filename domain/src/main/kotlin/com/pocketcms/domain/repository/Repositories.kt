package com.pocketcms.domain.repository

import com.pocketcms.domain.cms.CmsConfig
import com.pocketcms.domain.model.Account
import com.pocketcms.domain.model.WorkflowRun
import com.pocketcms.domain.model.AppSettings
import com.pocketcms.domain.model.Commit
import com.pocketcms.domain.model.CommitDetail
import com.pocketcms.domain.model.Conflict
import com.pocketcms.domain.model.FileChange
import com.pocketcms.domain.model.PublishOutcome
import com.pocketcms.domain.model.ContentDocument
import com.pocketcms.domain.model.Dashboard
import com.pocketcms.domain.model.DeviceCode
import com.pocketcms.domain.model.Draft
import com.pocketcms.domain.model.FileTree
import com.pocketcms.domain.model.OpenedContent
import com.pocketcms.domain.model.Project
import com.pocketcms.domain.model.RemoteFile
import com.pocketcms.domain.model.RemoteRepo
import com.pocketcms.domain.model.RepoEntry
import com.pocketcms.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow

interface ProjectRepository {
    fun observeProjects(): Flow<List<Project>>
    fun observeDashboard(projectId: String): Flow<Dashboard?>
    suspend fun addProject(repo: RemoteRepo): String
    suspend fun setBranch(projectId: String, branch: String)
    /** Reads recent commits from the remote. Never writes to the repository. */
    suspend fun refresh(projectId: String)
    suspend fun removeProject(projectId: String)
}

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setGithubClientId(clientId: String)
    suspend fun selectProject(projectId: String?)
    suspend fun setProjectValue(key: String, value: String)
}

interface AuthenticationProvider {
    /** null when signed out. */
    val account: Flow<Account?>
    suspend fun requestDeviceCode(clientId: String): DeviceCode
    /** Suspends until the user approves, the code expires, or the caller is cancelled. */
    suspend fun awaitAuthorization(clientId: String, code: DeviceCode)
    suspend fun disconnect()
}

interface RepositoryProvider {
    suspend fun listRepositories(): List<RemoteRepo>
    suspend fun listBranches(repository: String): List<String>
    suspend fun listDirectory(repository: String, branch: String, path: String): List<RepoEntry>
    suspend fun listAllFiles(repository: String, branch: String): FileTree
    suspend fun readFile(repository: String, branch: String, path: String): RemoteFile
    suspend fun recentCommits(repository: String, branch: String): List<Commit>
    /** 20 commits per page, newest first. */
    suspend fun history(repository: String, branch: String, page: Int): List<Commit>
    suspend fun commitDetail(repository: String, sha: String): CommitDetail
    suspend fun readBytes(repository: String, sha: String): ByteArray
    suspend fun workflowRuns(repository: String, branch: String): List<WorkflowRun>
    /** Commits all changes at once, or nothing if any file conflicts. Only for explicit user actions. */
    suspend fun publish(repository: String, branch: String, changes: List<FileChange>, message: String): PublishOutcome
}

interface FileRepository {
    /** Falls back to the last downloaded copy when offline. */
    suspend fun read(project: Project, path: String): RemoteFile
    /** A missing folder is an empty list. */
    suspend fun list(project: Project, path: String): List<RepoEntry>
}

/* Contracts for later builds. No implementations yet; signatures may grow. */

interface CmsProvider {
    /** null when the repository has no .pages.yml. A local draft of it wins. */
    suspend fun config(project: Project): CmsConfig?
}

interface ContentRepository {
    /** An existing draft wins over the remote text, and can be opened offline. */
    suspend fun open(project: Project, path: String): OpenedContent
}

interface DraftRepository {
    fun observeDrafts(projectId: String): Flow<List<Draft>>
    suspend fun find(projectId: String, branch: String, path: String): Draft?
    suspend fun save(draft: Draft)
    suspend fun discard(projectId: String, branch: String, path: String)
}

interface PublishingRepository {
    /** Must only be called from an explicit user action. */
    suspend fun publish(project: Project, selected: List<Draft>, message: String): PublishOutcome
    /** Re-bases a draft onto the current GitHub version so the user's text replaces it on next publish. */
    suspend fun keepMine(draft: Draft, conflict: Conflict)
}

interface MediaRepository {
    /** Keeps the image on the device as a pending change. Nothing is sent until publishing. */
    suspend fun stageUpload(project: Project, path: String, bytes: ByteArray, baseRevision: String?)
}
