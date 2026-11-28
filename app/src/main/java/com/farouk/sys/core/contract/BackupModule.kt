package com.farouk.sys.core.contract

import android.content.Context
import com.farouk.sys.core.model.BackupManifest
import com.farouk.sys.core.model.BackupModuleType
import com.farouk.sys.core.model.ModuleCapabilityReport
import com.farouk.sys.core.model.ModuleExportResult
import com.farouk.sys.core.model.ModuleProgress
import com.farouk.sys.core.model.ModuleRestoreResult
import com.farouk.sys.core.model.PrivilegeMode
import com.farouk.sys.core.model.RestoreConflictStrategy
import com.farouk.sys.core.root.RootShellExecutor
import com.farouk.sys.data.archive.ArchiveEntryWriter
import com.farouk.sys.data.archive.ZipArchiveReader
import com.farouk.sys.data.local.db.BackupDao

data class ExportContext(
    val appContext: Context,
    val backupId: String,
    val privilegeMode: PrivilegeMode,
    val includeRootData: Boolean,
    val rootShell: RootShellExecutor,
    val dao: BackupDao,
    val writer: ArchiveEntryWriter,
    val isCancelled: () -> Boolean
)

data class RestoreContext(
    val appContext: Context,
    val backupId: String,
    val manifest: BackupManifest,
    val privilegeMode: PrivilegeMode,
    val restoreRootData: Boolean,
    val strategy: RestoreConflictStrategy,
    val rootShell: RootShellExecutor,
    val dao: BackupDao,
    val reader: ZipArchiveReader,
    val password: CharArray?,
    val resumeFromKey: String?,
    val isCancelled: () -> Boolean
)

interface BackupModule {
    val type: BackupModuleType
    val requiredRuntimePermissions: List<String>

    suspend fun inspectCapabilities(): ModuleCapabilityReport
    suspend fun estimateBackupSizeBytes(): Long

    suspend fun exportToArchive(
        context: ExportContext,
        onProgress: suspend (ModuleProgress) -> Unit
    ): ModuleExportResult

    suspend fun restoreFromArchive(
        context: RestoreContext,
        onProgress: suspend (ModuleProgress) -> Unit
    ): ModuleRestoreResult
}
