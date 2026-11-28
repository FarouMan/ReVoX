package com.farouk.sys.data.local.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.farouk.sys.core.model.BackupModuleType
import com.farouk.sys.core.model.DestinationType
import com.farouk.sys.core.model.SnapshotStatus

@Entity(tableName = "backup_runs")
data class BackupRunEntity(
    @PrimaryKey val id: String,
    val createdAtEpochMs: Long,
    val destinationType: DestinationType,
    val destinationLabel: String,
    val archiveUri: String,
    val totalBytes: Long,
    val encrypted: Boolean,
    val rootUsed: Boolean,
    val status: SnapshotStatus,
    val errorMessage: String? = null
)

@Entity(tableName = "module_snapshots")
data class ModuleSnapshotEntity(
    @PrimaryKey val moduleType: BackupModuleType,
    val lastBackupEpochMs: Long?,
    val lastSizeBytes: Long,
    val itemCount: Int,
    val status: SnapshotStatus,
    val lastError: String? = null
)

@Entity(tableName = "media_hashes")
data class MediaHashEntity(
    @PrimaryKey val mediaStoreId: Long,
    val relativePath: String,
    val displayName: String,
    val sizeBytes: Long,
    val dateModifiedSec: Long,
    val sha256: String,
    val lastBackedUpRunId: String
)

@Entity(tableName = "restore_checkpoints", primaryKeys = ["backupId", "moduleType"])
data class RestoreCheckpointEntity(
    val backupId: String,
    val moduleType: BackupModuleType,
    val lastProcessedKey: String,
    val processedCount: Int,
    val totalCount: Int,
    val updatedAtEpochMs: Long
)
