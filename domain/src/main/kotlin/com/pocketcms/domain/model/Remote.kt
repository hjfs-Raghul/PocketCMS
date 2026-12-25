package com.pocketcms.domain.model

/** Public GitHub App identifiers. Neither is a secret. */
data class GithubAppConfig(val clientId: String, val appSlug: String)

data class Account(val id: String, val login: String, val avatarUrl: String?)

data class DeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUrl: String,
    val expiresInSeconds: Long,
    val intervalSeconds: Long,
)

data class RemoteRepo(
    val fullName: String,
    val description: String?,
    val isPrivate: Boolean,
    val defaultBranch: String,
)

data class RepoEntry(val path: String, val isDirectory: Boolean, val size: Long, val sha: String = "") {
    val name: String get() = path.substringAfterLast('/')
}

data class FileTree(val entries: List<RepoEntry>, val truncated: Boolean)

/** [text] is null when the file is binary or too large to show. */
data class RemoteFile(
    val path: String,
    val sha: String,
    val size: Long,
    val text: String?,
    val fromCache: Boolean = false,
)

sealed class RepoError(message: String) : Exception(message) {
    class Offline : RepoError("Can't reach GitHub. Check your connection.")
    class SignInRequired : RepoError("Your GitHub session has ended. Sign in again.")
    class Failed(message: String) : RepoError(message)
    class NotFound : RepoError("Not found, or the app has no access to it.")
}
