package com.pocketcms.integrations.github

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.PATCH
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

@Serializable
data class DeviceCodeDto(
    @SerialName("device_code") val deviceCode: String,
    @SerialName("user_code") val userCode: String,
    @SerialName("verification_uri") val verificationUri: String,
    @SerialName("expires_in") val expiresIn: Long,
    val interval: Long = 5,
)

@Serializable
data class TokenDto(
    @SerialName("access_token") val accessToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    val error: String? = null,
    val interval: Long? = null,
)

@Serializable
data class UserDto(val id: Long, val login: String, @SerialName("avatar_url") val avatarUrl: String? = null)

@Serializable
data class InstallationDto(val id: Long)

@Serializable
data class InstallationsDto(val installations: List<InstallationDto>)

@Serializable
data class RepoDto(
    @SerialName("full_name") val fullName: String,
    val description: String? = null,
    @SerialName("private") val isPrivate: Boolean,
    @SerialName("default_branch") val defaultBranch: String = "main",
)

@Serializable
data class ReposDto(val repositories: List<RepoDto>)

@Serializable
data class BranchDto(val name: String)

@Serializable
data class ContentDto(
    val type: String,
    val path: String,
    val sha: String,
    val size: Long = 0,
    val content: String? = null,
    val encoding: String? = null,
)

@Serializable
data class BlobDto(val content: String)

@Serializable
data class TreeItemDto(
    val path: String,
    val type: String,
    val size: Long = 0,
    val sha: String = "",
    val mode: String = "100644",
)

@Serializable
data class TreeDto(val tree: List<TreeItemDto>, val truncated: Boolean = false)

@Serializable
data class AuthorDto(val name: String = "")

@Serializable
data class ShaDto(val sha: String)

@Serializable
data class RefDto(@SerialName("object") val target: ShaDto)

@Serializable
data class GitCommitDto(val tree: ShaDto)

@Serializable
data class CommitFileDto(
    val filename: String,
    val status: String,
    val additions: Int = 0,
    val deletions: Int = 0,
    val patch: String? = null,
)

@Serializable
data class CommitDetailDto(val sha: String, val commit: CommitBodyDto, val files: List<CommitFileDto> = emptyList())

@Serializable
data class RunDto(
    val name: String? = null,
    val status: String = "",
    val conclusion: String? = null,
    @SerialName("html_url") val url: String,
    @SerialName("head_sha") val headSha: String,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class RunsDto(@SerialName("workflow_runs") val runs: List<RunDto>)

@Serializable
data class CommitterDto(val date: String)

@Serializable
data class CommitBodyDto(val message: String, val committer: CommitterDto, val author: AuthorDto? = null)

@Serializable
data class CommitDto(val sha: String, val commit: CommitBodyDto)

/** github.com sign-in endpoints. No client secret is used anywhere. */
interface GithubAuthApi {
    @Headers("Accept: application/json")
    @FormUrlEncoded
    @POST("login/device/code")
    suspend fun deviceCode(@Field("client_id") clientId: String): DeviceCodeDto

    @Headers("Accept: application/json")
    @FormUrlEncoded
    @POST("login/oauth/access_token")
    suspend fun deviceToken(
        @Field("client_id") clientId: String,
        @Field("device_code") deviceCode: String,
        @Field("grant_type") grantType: String = "urn:ietf:params:oauth:grant-type:device_code",
    ): TokenDto

    @Headers("Accept: application/json")
    @FormUrlEncoded
    @POST("login/oauth/access_token")
    suspend fun refresh(
        @Field("client_id") clientId: String,
        @Field("refresh_token") refreshToken: String,
        @Field("grant_type") grantType: String = "refresh_token",
    ): TokenDto
}

/** api.github.com. Path arguments marked encoded must be pre-encoded. */
interface GithubApi {
    @GET("user")
    suspend fun user(@Header("Authorization") auth: String): UserDto

    @GET("user/installations?per_page=100")
    suspend fun installations(@Header("Authorization") auth: String): InstallationsDto

    @GET("user/installations/{id}/repositories?per_page=100")
    suspend fun installationRepos(
        @Header("Authorization") auth: String,
        @Path("id") id: Long,
        @Query("page") page: Int,
    ): ReposDto

    @GET("repos/{repo}/branches?per_page=100")
    suspend fun branches(
        @Header("Authorization") auth: String,
        @Path("repo", encoded = true) repo: String,
        @Query("page") page: Int,
    ): List<BranchDto>

    @GET("repos/{repo}/contents")
    suspend fun rootContents(
        @Header("Authorization") auth: String,
        @Path("repo", encoded = true) repo: String,
        @Query("ref") ref: String,
    ): JsonElement

    @GET("repos/{repo}/contents/{path}")
    suspend fun contents(
        @Header("Authorization") auth: String,
        @Path("repo", encoded = true) repo: String,
        @Path("path", encoded = true) path: String,
        @Query("ref") ref: String,
    ): JsonElement

    @GET("repos/{repo}/git/blobs/{sha}")
    suspend fun blob(
        @Header("Authorization") auth: String,
        @Path("repo", encoded = true) repo: String,
        @Path("sha") sha: String,
    ): BlobDto

    @GET("repos/{repo}/git/trees/{branch}?recursive=1")
    suspend fun tree(
        @Header("Authorization") auth: String,
        @Path("repo", encoded = true) repo: String,
        @Path("branch", encoded = true) branch: String,
    ): TreeDto

    @GET("repos/{repo}/commits?per_page=5")
    suspend fun commits(
        @Header("Authorization") auth: String,
        @Path("repo", encoded = true) repo: String,
        @Query("sha") branch: String,
    ): List<CommitDto>

    @GET("repos/{repo}/commits?per_page=20")
    suspend fun history(
        @Header("Authorization") auth: String,
        @Path("repo", encoded = true) repo: String,
        @Query("sha") branch: String,
        @Query("page") page: Int,
    ): List<CommitDto>

    @GET("repos/{repo}/commits/{sha}")
    suspend fun commitDetail(
        @Header("Authorization") auth: String,
        @Path("repo", encoded = true) repo: String,
        @Path("sha") sha: String,
    ): CommitDetailDto

    @GET("repos/{repo}/git/ref/heads/{branch}")
    suspend fun ref(
        @Header("Authorization") auth: String,
        @Path("repo", encoded = true) repo: String,
        @Path("branch", encoded = true) branch: String,
    ): RefDto

    @GET("repos/{repo}/git/commits/{sha}")
    suspend fun gitCommit(
        @Header("Authorization") auth: String,
        @Path("repo", encoded = true) repo: String,
        @Path("sha") sha: String,
    ): GitCommitDto

    @GET("repos/{repo}/git/trees/{sha}")
    suspend fun treeLevel(
        @Header("Authorization") auth: String,
        @Path("repo", encoded = true) repo: String,
        @Path("sha") sha: String,
    ): TreeDto

    @POST("repos/{repo}/git/trees")
    suspend fun createTree(
        @Header("Authorization") auth: String,
        @Path("repo", encoded = true) repo: String,
        @Body body: JsonObject,
    ): ShaDto

    @POST("repos/{repo}/git/commits")
    suspend fun createCommit(
        @Header("Authorization") auth: String,
        @Path("repo", encoded = true) repo: String,
        @Body body: JsonObject,
    ): ShaDto

    @PATCH("repos/{repo}/git/refs/heads/{branch}")
    suspend fun updateRef(
        @Header("Authorization") auth: String,
        @Path("repo", encoded = true) repo: String,
        @Path("branch", encoded = true) branch: String,
        @Body body: JsonObject,
    ): RefDto

    @GET("repos/{repo}/actions/runs?per_page=5")
    suspend fun runs(
        @Header("Authorization") auth: String,
        @Path("repo", encoded = true) repo: String,
        @Query("branch") branch: String,
    ): RunsDto

    @POST("repos/{repo}/git/blobs")
    suspend fun createBlob(
        @Header("Authorization") auth: String,
        @Path("repo", encoded = true) repo: String,
        @Body body: JsonObject,
    ): ShaDto
}
