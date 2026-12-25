package com.pocketcms.integrations.github

import com.pocketcms.domain.model.Conflict
import com.pocketcms.domain.model.FileChange
import com.pocketcms.domain.model.PublishOutcome
import com.pocketcms.domain.model.RepoError
import com.pocketcms.domain.usecase.MAX_VIEW_BYTES
import com.pocketcms.domain.usecase.blobSha
import com.pocketcms.domain.usecase.decodeText
import com.pocketcms.domain.usecase.encodePath
import java.io.IOException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import retrofit2.HttpException

/**
 * Writes all changes as one commit through the Git Data API. The branch is only ever fast-forwarded,
 * and nothing is written if any file differs from the revision its draft started from.
 */
internal class Publisher(private val api: GithubApi, private val auth: String, repository: String, branch: String) {
    private val repo = encodePath(repository)
    private val ref = encodePath(branch)
    private val trees = mutableMapOf<String, List<TreeItemDto>>()

    suspend fun publish(changes: List<FileChange>, message: String): PublishOutcome {
        val head = api.ref(auth, repo, ref).target.sha
        val rootTree = api.gitCommit(auth, repo, head).tree.sha

        val pending = mutableListOf<Pair<FileChange, String>>()
        val conflicts = mutableListOf<Conflict>()
        for (change in changes) {
            val current = lookup(rootTree, change.path)
            val wanted = change.bytes?.let { blobSha(it) } ?: change.content?.let { blobSha(it) }
            if (current != null && current.type != "blob") {
                throw RepoError.Failed("${change.path} is a folder or submodule on GitHub.")
            }
            if (current?.mode == "120000") throw RepoError.Failed("${change.path} is a symbolic link.")
            when {
                // Already there, for example after a publish whose response never arrived.
                current?.sha == wanted -> Unit
                current?.sha != change.baseRevision -> conflicts += conflict(change.path, current)
                else -> pending += change to (current?.mode ?: "100644")
            }
        }
        if (conflicts.isNotEmpty()) return PublishOutcome.Conflicts(conflicts)
        val paths = changes.map { it.path }
        if (pending.isEmpty()) return PublishOutcome.Published(null, message, paths)

        // Binary files are uploaded as blobs first; an unreferenced blob changes nothing.
        val blobs = mutableMapOf<String, String>()
        for ((change, _) in pending) {
            val bytes = change.bytes ?: continue
            val body = buildJsonObject {
                put("content", java.util.Base64.getEncoder().encodeToString(bytes))
                put("encoding", "base64")
            }
            blobs[change.path] = api.createBlob(auth, repo, body).sha
        }

        val tree = api.createTree(
            auth, repo,
            buildJsonObject {
                put("base_tree", rootTree)
                putJsonArray("tree") {
                    pending.forEach { (change, mode) ->
                        addJsonObject {
                            put("path", change.path)
                            put("mode", mode)
                            put("type", "blob")
                            val content = change.content
                            // An explicit null sha is how GitHub is told to delete a path.
                            val blob = blobs[change.path]
                            when {
                                blob != null -> put("sha", blob)
                                content == null -> put("sha", JsonNull)
                                else -> put("content", content)
                            }
                        }
                    }
                }
            },
        )
        val commit = api.createCommit(
            auth, repo,
            buildJsonObject {
                put("message", message)
                put("tree", tree.sha)
                putJsonArray("parents") { add(kotlinx.serialization.json.JsonPrimitive(head)) }
            },
        )
        move(commit.sha)
        return PublishOutcome.Published(commit.sha.take(7), message, paths)
    }

    private suspend fun move(commit: String) {
        try {
            val updated = api.updateRef(auth, repo, ref, buildJsonObject { put("sha", commit); put("force", false) })
            if (updated.target.sha != commit) throw RepoError.Failed("GitHub didn't confirm the commit. Check History.")
        } catch (e: HttpException) {
            if (e.code() != 422) throw e
            throw RepoError.Failed("GitHub refused the update: the branch moved or is protected. Nothing was published.")
        } catch (e: IOException) {
            // The request may have reached GitHub. Ask before reporting failure.
            if (api.ref(auth, repo, ref).target.sha != commit) throw e
        }
    }

    private suspend fun lookup(rootTree: String, path: String): TreeItemDto? {
        var sha = rootTree
        val parts = path.split('/')
        parts.forEachIndexed { index, name ->
            val items = trees.getOrPut(sha) {
                val dto = api.treeLevel(auth, repo, sha)
                if (dto.truncated) throw RepoError.Failed("A folder is too large to check safely.")
                dto.tree
            }
            val item = items.firstOrNull { it.path == name } ?: return null
            if (index == parts.lastIndex) return item
            if (item.type != "tree") throw RepoError.Failed("$path can't be created: a parent is a file.")
            sha = item.sha
        }
        return null
    }

    private suspend fun conflict(path: String, current: TreeItemDto?): Conflict {
        val text = current?.takeIf { it.size <= MAX_VIEW_BYTES }?.let { decodeText(api.blob(auth, repo, it.sha).content) }
        return Conflict(path, current?.sha, text)
    }
}
