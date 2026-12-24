package com.pocketcms.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

/* No entity holds a token or secret. Tokens will live in Keystore-encrypted storage. */

@Entity(tableName = "connected_accounts")
data class ConnectedAccountEntity(
    @PrimaryKey val id: String,
    val provider: String,
    val login: String,
    val avatarUrl: String?,
)

@Entity(tableName = "connected_cms_accounts")
data class ConnectedCmsAccountEntity(
    @PrimaryKey val id: String,
    val provider: String,
    val scopes: String,
    val status: String,
)

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val repository: String,
    val activeBranch: String,
    val lastSyncAt: Long?,
    val lastOpenedAt: Long,
    val isSample: Boolean,
)

@Entity(
    tableName = "branches",
    primaryKeys = ["projectId", "name"],
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = ForeignKey.CASCADE)],
)
data class BranchEntity(val projectId: String, val name: String, val headSha: String?)

@Entity(
    tableName = "cached_files",
    primaryKeys = ["projectId", "branch", "path"],
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = ForeignKey.CASCADE)],
)
data class CachedFileEntity(
    val projectId: String,
    val branch: String,
    val path: String,
    val sha: String,
    val content: String?,
    val cachedAt: Long,
)

@Entity(
    tableName = "content_drafts",
    primaryKeys = ["projectId", "branch", "path"],
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = ForeignKey.CASCADE)],
)
data class ContentDraftEntity(
    val projectId: String,
    val branch: String,
    val path: String,
    val originalRevision: String?,
    val originalSource: String,
    val modifiedSource: String,
    val createdAt: Long,
    val modifiedAt: Long,
    val status: String,
)

@Entity(
    tableName = "pending_changes",
    primaryKeys = ["projectId", "branch", "path"],
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = ForeignKey.CASCADE)],
)
data class PendingChangeEntity(
    val projectId: String,
    val branch: String,
    val path: String,
    val type: String,
    val previousPath: String?,
)

@Entity(
    tableName = "commit_records",
    primaryKeys = ["projectId", "hash"],
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = ForeignKey.CASCADE)],
)
data class CommitRecordEntity(
    val projectId: String,
    val hash: String,
    val message: String,
    val committedAt: Long,
)

@Entity(
    tableName = "media_items",
    primaryKeys = ["projectId", "branch", "path"],
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = ForeignKey.CASCADE)],
)
data class MediaItemEntity(
    val projectId: String,
    val branch: String,
    val path: String,
    val publicUrl: String?,
    val sizeBytes: Long,
)

@Entity(
    tableName = "sync_records",
    primaryKeys = ["projectId", "startedAt"],
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = ForeignKey.CASCADE)],
)
data class SyncRecordEntity(
    val projectId: String,
    val startedAt: Long,
    val finishedAt: Long?,
    val error: String?,
)

/** Per-project preferences. App-wide preferences are in DataStore. */
@Entity(tableName = "app_preferences")
data class AppPreferenceEntity(@PrimaryKey val key: String, val value: String)
