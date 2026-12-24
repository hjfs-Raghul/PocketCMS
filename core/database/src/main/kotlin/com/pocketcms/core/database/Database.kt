package com.pocketcms.core.database

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.Migration
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY lastOpenedAt DESC")
    fun observeAll(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :id")
    fun observe(id: String): Flow<ProjectEntity?>

    @Query("SELECT COUNT(*) FROM content_drafts WHERE projectId = :id")
    fun observeDraftCount(id: String): Flow<Int>

    @Query("SELECT * FROM commit_records WHERE projectId = :id ORDER BY committedAt DESC LIMIT 5")
    fun observeCommits(id: String): Flow<List<CommitRecordEntity>>

    @Upsert suspend fun upsert(project: ProjectEntity)

    @Query("SELECT * FROM content_drafts WHERE projectId = :id ORDER BY modifiedAt DESC")
    fun observeDrafts(id: String): Flow<List<ContentDraftEntity>>

    @Query("SELECT * FROM content_drafts WHERE projectId = :id AND branch = :branch AND path = :path")
    suspend fun draft(id: String, branch: String, path: String): ContentDraftEntity?

    @Upsert suspend fun upsertDraft(draft: ContentDraftEntity)

    @Query("DELETE FROM content_drafts WHERE projectId = :id AND branch = :branch AND path = :path")
    suspend fun deleteDraft(id: String, branch: String, path: String)

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun find(id: String): ProjectEntity?

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE projects SET activeBranch = :branch, lastSyncAt = NULL WHERE id = :id")
    suspend fun setBranch(id: String, branch: String)

    @Query("UPDATE projects SET lastSyncAt = :at WHERE id = :id")
    suspend fun setSynced(id: String, at: Long)

    @Query("DELETE FROM commit_records WHERE projectId = :id")
    suspend fun clearCommits(id: String)

    @Insert suspend fun insertCommits(commits: List<CommitRecordEntity>)

    @Transaction
    suspend fun replaceCommits(id: String, commits: List<CommitRecordEntity>) {
        clearCommits(id)
        insertCommits(commits)
    }

    @Upsert suspend fun cacheFile(file: CachedFileEntity)

    @Query("SELECT * FROM cached_files WHERE projectId = :id AND branch = :branch AND path = :path")
    suspend fun cachedFile(id: String, branch: String, path: String): CachedFileEntity?
}

@Dao
interface AccountDao {
    @Query("SELECT * FROM connected_accounts LIMIT 1")
    fun observe(): Flow<ConnectedAccountEntity?>

    @Upsert suspend fun upsert(account: ConnectedAccountEntity)

    @Query("DELETE FROM connected_accounts")
    suspend fun clearAccounts()

    @Query("DELETE FROM cached_files")
    suspend fun clearCache()

    @Transaction
    suspend fun signIn(account: ConnectedAccountEntity) {
        clearAccounts()
        upsert(account)
    }

    @Transaction
    suspend fun signOut() {
        clearAccounts()
        clearCache()
    }
}

@Database(
    version = 1,
    exportSchema = true,
    entities = [
        ConnectedAccountEntity::class, ConnectedCmsAccountEntity::class, ProjectEntity::class,
        BranchEntity::class, CachedFileEntity::class, ContentDraftEntity::class,
        PendingChangeEntity::class, CommitRecordEntity::class, MediaItemEntity::class,
        SyncRecordEntity::class, AppPreferenceEntity::class,
    ],
)
abstract class PocketDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun accountDao(): AccountDao
}

/** Add a Migration here for every version bump. Destructive fallback is deliberately not enabled. */
val ALL_MIGRATIONS: Array<Migration> = emptyArray()

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): PocketDatabase =
        Room.databaseBuilder(context, PocketDatabase::class.java, "pocketcms.db")
            .addMigrations(*ALL_MIGRATIONS)
            .build()

    @Provides
    fun projectDao(database: PocketDatabase): ProjectDao = database.projectDao()

    @Provides
    fun accountDao(database: PocketDatabase): AccountDao = database.accountDao()
}
