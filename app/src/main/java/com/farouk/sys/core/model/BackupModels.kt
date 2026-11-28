package com.farouk.sys.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class BackupModuleType(val id: String, val folderName: String) {
    MEDIA("media", "media"),
    APPS("apps", "apps"),
    CALL_LOG("call_log", "call_log"),
    CONTACTS("contacts", "contacts"),
    SETTINGS("settings", "settings"),
    SMS("sms", "sms")
}

@Serializable
enum class PrivilegeMode {
    STANDARD,
    ADB_ELEVATED,
    ROOT_SU
}

@Serializable
enum class SnapshotStatus {
    IDLE,
    OK,
    PARTIAL,
    ERROR
}

@Serializable
enum class DestinationType {
    LOCAL_SAF,
    USB_SD_SAF,
    GOOGLE_DRIVE
}

@Serializable
enum class RestoreConflictStrategy {
    SKIP_DUPLICATES,
    MERGE,
    OVERWRITE
}

@Serializable
enum class AppLanguage(val tag: String) {
    SYSTEM(""),
    FR("fr"),
    EN("en")
}

data class ModuleCapabilityReport(
    val moduleType: BackupModuleType,
    val privilegeMode: PrivilegeMode,
    val missingRuntimePermissions: List<String>,
    val specialAccessMissing: List<String>,
    val canBackup: Boolean,
    val canRestore: Boolean,
    val rootEnhancements: List<String>,
    val limitations: List<String>
)

data class ModuleProgress(
    val moduleType: BackupModuleType,
    val processedItems: Int,
    val totalItems: Int,
    val processedBytes: Long,
    val currentItemLabel: String
)

data class ModuleExportResult(
    val moduleType: BackupModuleType,
    val itemCount: Int,
    val totalBytes: Long,
    val entryPaths: List<String>,
    val sha256Checksum: String,
    val includesRootData: Boolean = false,
    val warnings: List<String> = emptyList()
)

data class ModuleRestoreResult(
    val moduleType: BackupModuleType,
    val restoredCount: Int,
    val skippedDuplicates: Int,
    val failedCount: Int,
    val warnings: List<String> = emptyList()
)

@Serializable
data class BackupManifest(
    val schemaVersion: Int = 1,
    val appId: String = "com.farouk.sys",
    val backupId: String,
    val createdAtEpochMs: Long,
    val device: DeviceMetadata,
    val privilegeModeUsed: PrivilegeMode,
    val encryption: EncryptionMetadata,
    val modules: List<ModuleManifestEntry>
)

@Serializable
data class DeviceMetadata(
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val sdkInt: Int,
    val rooted: Boolean
)

@Serializable
data class EncryptionMetadata(
    val enabled: Boolean,
    val algorithm: String = "AES/GCM/NoPadding",
    val kdf: String = "PBKDF2WithHmacSHA256",
    val iterations: Int = 120_000,
    val saltBase64: String? = null,
    val verifierCipherBase64: String? = null,
    val verifierIvBase64: String? = null
)

@Serializable
data class ModuleManifestEntry(
    val type: BackupModuleType,
    val itemCount: Int,
    val totalBytes: Long,
    val entryPaths: List<String>,
    val sha256Checksum: String,
    val includesRootData: Boolean = false
)

data class ModuleDashboardState(
    val type: BackupModuleType,
    val status: SnapshotStatus,
    val lastBackupEpochMs: Long?,
    val lastSizeBytes: Long,
    val itemCount: Int,
    val lastError: String?,
    val capability: ModuleCapabilityReport
)

data class BackupJobProgress(
    val isRunning: Boolean = false,
    val isRestore: Boolean = false,
    val currentModule: BackupModuleType? = null,
    val completedModules: Int = 0,
    val totalModules: Int = 0,
    val moduleProgress: ModuleProgress? = null,
    val statusMessage: String = "",
    val lastError: String? = null
)
