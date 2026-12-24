package com.pocketcms.integrations.github

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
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
data class TreeItemDto(val path: String, val type: String, val size: Long = 0)

@Serializable
data class TreeDto(val tree: List<TreeItemDto>, val truncated: Boolean = false)

@Serializable
data class CommitterDto(val date: String)

@Serializable
data class CommitBodyDto(val message: String, val committer: CommitterDto)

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

/** api.github.com, read-only in this build. Path arguments marked encoded must be pre-encoded. */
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
}
