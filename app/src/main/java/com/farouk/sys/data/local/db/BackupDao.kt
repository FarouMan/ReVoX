package com.farouk.sys.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.farouk.sys.core.model.BackupModuleType
import kotlinx.coroutines.flow.Flow

@Dao
interface BackupDao {
    @Query("SELECT * FROM module_snapshots")
    fun observeModuleSnapshots(): Flow<List<ModuleSnapshotEntity>>

    @Query("SELECT * FROM module_snapshots WHERE moduleType = :type")
    suspend fun getModuleSnapshot(type: BackupModuleType): ModuleSnapshotEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModuleSnapshot(snapshot: ModuleSnapshotEntity)

    @Query("SELECT * FROM backup_runs ORDER BY createdAtEpochMs DESC LIMIT 25")
    fun observeBackupRuns(): Flow<List<BackupRunEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBackupRun(run: BackupRunEntity)

    @Query("SELECT * FROM media_hashes WHERE mediaStoreId = :mediaStoreId")
    suspend fun getMediaHash(mediaStoreId: Long): MediaHashEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMediaHash(entity: MediaHashEntity)

    @Query("SELECT * FROM restore_checkpoints WHERE backupId = :backupId AND moduleType = :type")
    suspend fun getRestoreCheckpoint(backupId: String, type: BackupModuleType): RestoreCheckpointEntity?

    @Query("SELECT * FROM restore_checkpoints ORDER BY updatedAtEpochMs DESC")
    fun observeRestoreCheckpoints(): Flow<List<RestoreCheckpointEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRestoreCheckpoint(checkpoint: RestoreCheckpointEntity)

    @Query("DELETE FROM restore_checkpoints WHERE backupId = :backupId AND moduleType = :type")
    suspend fun clearRestoreCheckpoint(backupId: String, type: BackupModuleType)
}
