package com.pocketcms.integrations.github

import com.pocketcms.core.database.AccountDao
import com.pocketcms.core.database.ConnectedAccountEntity
import com.pocketcms.core.security.TokenStore
import com.pocketcms.core.security.Tokens
import com.pocketcms.domain.model.Account
import com.pocketcms.domain.model.ChangedFile
import com.pocketcms.domain.model.Commit
import com.pocketcms.domain.model.CommitDetail
import com.pocketcms.domain.model.FileChange
import com.pocketcms.domain.model.PublishOutcome
import com.pocketcms.domain.model.DeviceCode
import com.pocketcms.domain.model.FileTree
import com.pocketcms.domain.model.RemoteFile
import com.pocketcms.domain.model.RemoteRepo
import com.pocketcms.domain.model.RepoEntry
import com.pocketcms.domain.model.RepoError
import com.pocketcms.domain.model.WorkflowRun
import com.pocketcms.domain.repository.AuthenticationProvider
import com.pocketcms.domain.repository.RepositoryProvider
import com.pocketcms.domain.usecase.MAX_VIEW_BYTES
import com.pocketcms.domain.usecase.PollStep
import com.pocketcms.domain.usecase.decodeText
import com.pocketcms.domain.usecase.encodePath
import com.pocketcms.domain.usecase.encodeSegment
import com.pocketcms.domain.usecase.pollStep
import com.pocketcms.domain.usecase.sortEntries
import java.io.IOException
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import retrofit2.HttpException

internal val GithubJson = Json { ignoreUnknownKeys = true; coerceInputValues = true }

/** Turns transport failures into domain errors. Cancellation passes through untouched. */
private suspend fun <T> guarded(block: suspend () -> T): T = try {
    block()
} catch (e: IOException) {
    throw RepoError.Offline()
} catch (e: SerializationException) {
    throw RepoError.Failed("GitHub sent a response this version can't read.")
} catch (e: HttpException) {
    val limited = e.code() == 429 || e.response()?.headers()?.get("x-ratelimit-remaining") == "0"
    throw when {
        e.code() == 401 -> RepoError.SignInRequired()
        limited -> RepoError.Failed("GitHub rate limit reached. Try again later.")
        e.code() == 403 -> RepoError.Failed("The GitHub App doesn't have permission for this.")
        e.code() == 404 -> RepoError.NotFound()
        else -> RepoError.Failed("GitHub request failed (HTTP ${e.code()}).")
    }
}

@Singleton
class GithubSession @Inject constructor(
    private val auth: GithubAuthApi,
    private val tokens: TokenStore,
    private val accounts: AccountDao,
) {
    private val lock = Mutex()

    fun save(clientId: String, dto: TokenDto) {
        val expiresAt = dto.expiresIn?.let { System.currentTimeMillis() + it * 1000 } ?: 0L
        tokens.save(Tokens(clientId, checkNotNull(dto.accessToken), expiresAt, dto.refreshToken))
    }

    suspend fun signOut() {
        tokens.clear()
        accounts.signOut()
    }

    /** Runs an API call with a valid token, refreshing it first when it is about to expire. */
    suspend fun <T> call(block: suspend (String) -> T): T = withContext(Dispatchers.IO) {
        try {
            val header = "Bearer " + validToken()
            guarded { block(header) }
        } catch (e: RepoError.SignInRequired) {
            signOut()
            throw e
        }
    }

    private suspend fun validToken(): String = lock.withLock {
        val current = tokens.read() ?: throw RepoError.SignInRequired()
        if (current.expiresAt == 0L || current.expiresAt - System.currentTimeMillis() > 60_000) {
            return@withLock current.accessToken
        }
        val refresh = current.refreshToken ?: throw RepoError.SignInRequired()
        val dto = guarded { auth.refresh(current.clientId, refresh) }
        val access = dto.accessToken ?: throw RepoError.SignInRequired()
        save(current.clientId, dto)
        access
    }
}

class GithubAuthenticationProvider @Inject constructor(
    private val auth: GithubAuthApi,
    private val api: GithubApi,
    private val session: GithubSession,
    private val accounts: AccountDao,
) : AuthenticationProvider {
    override val account: Flow<Account?> =
        accounts.observe().map { it?.let { a -> Account(a.id, a.login, a.avatarUrl) } }

    override suspend fun requestDeviceCode(clientId: String): DeviceCode = withContext(Dispatchers.IO) {
        try {
            val dto = auth.deviceCode(clientId)
            DeviceCode(dto.deviceCode, dto.userCode, dto.verificationUri, dto.expiresIn, dto.interval)
        } catch (e: IOException) {
            throw RepoError.Offline()
        } catch (e: Exception) {
            if (e !is HttpException && e !is SerializationException) throw e
            throw RepoError.Failed("GitHub didn't issue a code. Check the client ID and that Device Flow is enabled.")
        }
    }

    override suspend fun awaitAuthorization(clientId: String, code: DeviceCode): Unit = withContext(Dispatchers.IO) {
        var interval = code.intervalSeconds
        val deadline = System.currentTimeMillis() + code.expiresInSeconds * 1000
        while (System.currentTimeMillis() < deadline) {
            delay(interval * 1000)
            // Network drops are common while the user is in the browser, so keep polling.
            val dto = try {
                guarded { auth.deviceToken(clientId, code.deviceCode) }
            } catch (e: RepoError.Offline) {
                continue
            }
            if (dto.accessToken != null) {
                session.save(clientId, dto)
                val user = session.call { api.user(it) }
                accounts.signIn(ConnectedAccountEntity(user.id.toString(), "github", user.login, user.avatarUrl))
                return@withContext
            }
            when (val step = pollStep(dto.error ?: "unknown", interval)) {
                is PollStep.Wait -> interval = maxOf(step.intervalSeconds, dto.interval ?: 0)
                is PollStep.Stop -> throw RepoError.Failed(step.reason)
            }
        }
        throw RepoError.Failed("The code expired. Start sign-in again.")
    }

    override suspend fun disconnect() = session.signOut()
}

class GitHubRepositoryProvider @Inject constructor(
    private val api: GithubApi,
    private val session: GithubSession,
) : RepositoryProvider {
    private fun repoPath(repository: String) = encodePath(repository)

    override suspend fun listRepositories(): List<RemoteRepo> = session.call { auth ->
        val result = mutableListOf<RepoDto>()
        for (installation in api.installations(auth).installations) {
            var page = 1
            do {
                val batch = api.installationRepos(auth, installation.id, page++).repositories
                result += batch
            } while (batch.size == 100)
        }
        result.distinctBy { it.fullName }
            .sortedBy { it.fullName.lowercase() }
            .map { RemoteRepo(it.fullName, it.description, it.isPrivate, it.defaultBranch) }
    }

    override suspend fun listBranches(repository: String): List<String> = session.call { auth ->
        val names = mutableListOf<String>()
        var page = 1
        do {
            val batch = api.branches(auth, repoPath(repository), page++)
            names += batch.map { it.name }
        } while (batch.size == 100)
        names
    }

    private suspend fun contents(auth: String, repository: String, branch: String, path: String): JsonElement =
        if (path.isEmpty()) api.rootContents(auth, repoPath(repository), branch)
        else api.contents(auth, repoPath(repository), encodePath(path), branch)

    override suspend fun listDirectory(repository: String, branch: String, path: String): List<RepoEntry> =
        session.call { auth ->
            val json = contents(auth, repository, branch, path) as? JsonArray
                ?: throw RepoError.Failed("That path is not a folder.")
            val items = GithubJson.decodeFromJsonElement(ListSerializer(ContentDto.serializer()), json)
            sortEntries(items.map { RepoEntry(it.path, it.type == "dir", it.size, it.sha) })
        }

    override suspend fun listAllFiles(repository: String, branch: String): FileTree = session.call { auth ->
        val dto = api.tree(auth, repoPath(repository), encodeSegment(branch))
        FileTree(
            dto.tree.filter { it.type == "blob" }.map { RepoEntry(it.path, false, it.size, it.sha) },
            dto.truncated,
        )
    }

    override suspend fun readFile(repository: String, branch: String, path: String): RemoteFile =
        session.call { auth ->
            val json = contents(auth, repository, branch, path)
            if (json is JsonArray) throw RepoError.Failed("That path is a folder.")
            val dto = GithubJson.decodeFromJsonElement(ContentDto.serializer(), json)
            val text = when {
                dto.type != "file" || dto.size > MAX_VIEW_BYTES -> null
                dto.encoding == "base64" && dto.content != null -> decodeText(dto.content)
                else -> decodeText(api.blob(auth, repoPath(repository), dto.sha).content)
            }
            RemoteFile(dto.path, dto.sha, dto.size, text)
        }

    override suspend fun recentCommits(repository: String, branch: String): List<Commit> = session.call { auth ->
        try {
            api.commits(auth, repoPath(repository), branch).map {
                Commit(
                    it.sha.take(7),
                    it.commit.message.lineSequence().first(),
                    Instant.parse(it.commit.committer.date).toEpochMilli(),
                )
            }
        } catch (e: HttpException) {
            // GitHub answers 409 for a repository with no commits.
            if (e.code() == 409) emptyList() else throw e
        }
    }

    override suspend fun history(repository: String, branch: String, page: Int): List<Commit> = session.call { auth ->
        api.history(auth, repoPath(repository), branch, page).map { toCommit(it.sha, it.commit) }
    }

    override suspend fun commitDetail(repository: String, sha: String): CommitDetail = session.call { auth ->
        val dto = api.commitDetail(auth, repoPath(repository), sha)
        CommitDetail(
            toCommit(dto.sha, dto.commit),
            dto.commit.author?.name.orEmpty(),
            dto.files.map { ChangedFile(it.filename, it.status, it.additions, it.deletions, it.patch) },
        )
    }

    override suspend fun publish(
        repository: String,
        branch: String,
        changes: List<FileChange>,
        message: String,
    ): PublishOutcome = session.call { auth -> Publisher(api, auth, repository, branch).publish(changes, message) }

    private fun toCommit(sha: String, body: CommitBodyDto) = Commit(
        sha.take(7),
        body.message.lineSequence().first(),
        Instant.parse(body.committer.date).toEpochMilli(),
    )

    override suspend fun readBytes(repository: String, sha: String): ByteArray = session.call { auth ->
        java.util.Base64.getMimeDecoder().decode(api.blob(auth, repoPath(repository), sha).content)
    }

    override suspend fun workflowRuns(repository: String, branch: String): List<WorkflowRun> = session.call { auth ->
        api.runs(auth, repoPath(repository), branch).runs.map {
            WorkflowRun(
                it.name ?: "Workflow",
                it.conclusion ?: it.status,
                it.url,
                it.headSha.take(7),
                Instant.parse(it.createdAt).toEpochMilli(),
            )
        }
    }
}
