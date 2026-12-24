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
    @Upsert suspend fun upsertDraft(draft: ContentDraftEntity)
    @Insert suspend fun insertCommits(commits: List<CommitRecordEntity>)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun delete(id: String)

    @Transaction
    suspend fun seed(project: ProjectEntity, draft: ContentDraftEntity, commits: List<CommitRecordEntity>) {
        delete(project.id)
        upsert(project)
        upsertDraft(draft)
        insertCommits(commits)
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
}
