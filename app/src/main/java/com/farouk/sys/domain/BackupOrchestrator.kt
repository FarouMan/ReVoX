package com.farouk.sys.domain

import android.content.Context
import android.os.Build
import com.farouk.sys.core.contract.BackupModule
import com.farouk.sys.core.contract.ExportContext
import com.farouk.sys.core.contract.RestoreContext
import com.farouk.sys.core.model.BackupJobProgress
import com.farouk.sys.core.model.BackupManifest
import com.farouk.sys.core.model.BackupModuleType
import com.farouk.sys.core.model.DestinationType
import com.farouk.sys.core.model.DeviceMetadata
import com.farouk.sys.core.model.EncryptionMetadata
import com.farouk.sys.core.model.ModuleManifestEntry
import com.farouk.sys.core.model.ModuleRestoreResult
import com.farouk.sys.core.model.PrivilegeMode
import com.farouk.sys.core.model.RestoreConflictStrategy
import com.farouk.sys.core.model.SnapshotStatus
import com.farouk.sys.core.root.PrivilegeDetector
import com.farouk.sys.core.root.RootShellExecutor
import com.farouk.sys.data.archive.ZipArchiveReader
import com.farouk.sys.data.archive.ZipArchiveWriter
import com.farouk.sys.data.crypto.ArchiveCryptoManager
import com.farouk.sys.data.destination.BackupDestination
import com.farouk.sys.data.destination.RemoteArchiveFile
import com.farouk.sys.data.local.db.BackupDao
import com.farouk.sys.data.local.db.BackupRunEntity
import com.farouk.sys.data.local.db.ModuleSnapshotEntity
import com.farouk.sys.worker.BackupProgressBus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackupOrchestrator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val modules: Map<BackupModuleType, @JvmSuppressWildcards BackupModule>,
    private val destinations: Map<DestinationType, @JvmSuppressWildcards BackupDestination>,
    private val privilegeDetector: PrivilegeDetector,
    private val rootShell: RootShellExecutor,
    private val cryptoManager: ArchiveCryptoManager,
    private val dao: BackupDao,
    private val progressBus: BackupProgressBus,
    private val json: Json
) {
    suspend fun executeBackup(
        selectedModules: Set<BackupModuleType>,
        destinationType: DestinationType,
        password: CharArray?,
        includeRootData: Boolean
    ): Result<BackupRunEntity> = withContext(Dispatchers.IO) {
        progressBus.resetCancellation()
        val backupId = UUID.randomUUID().toString()
        val ordered = BackupModuleType.entries.filter { it in selectedModules }
        val tempZip = File(context.cacheDir, "backup6_${backupId}.zip")

        runCatching {
            val privSnapshot = privilegeDetector.detect()
            val keySession = password?.takeIf { it.isNotEmpty() }?.let { cryptoManager.createSession(it) }
            val encryptionMeta = keySession?.metadata ?: EncryptionMetadata(enabled = false)
            val manifestEntries = mutableListOf<ModuleManifestEntry>()
            var totalBytes = 0L
            var anyPartial = false

            ZipArchiveWriter(tempZip, cryptoManager, keySession?.secretKey).use { writer ->
                ordered.forEachIndexed { index, moduleType ->
                    if (progressBus.isCancelled()) error("Sauvegarde annulée par l'utilisateur")
                    val module = modules.getValue(moduleType)
                    progressBus.update(
                        BackupJobProgress(
                            isRunning = true,
                            isRestore = false,
                            currentModule = moduleType,
                            completedModules = index,
                            totalModules = ordered.size,
                            statusMessage = "Export ${moduleType.name}..."
                        )
                    )

                    val exportCtx = ExportContext(
                        appContext = context,
                        backupId = backupId,
                        privilegeMode = privSnapshot.effectiveMode,
                        includeRootData = includeRootData,
                        rootShell = rootShell,
                        dao = dao,
                        writer = writer,
                        isCancelled = progressBus::isCancelled
                    )

                    val result = runCatching {
                        module.exportToArchive(exportCtx) { modProg ->
                            progressBus.update(
                                BackupJobProgress(
                                    isRunning = true,
                                    isRestore = false,
                                    currentModule = moduleType,
                                    completedModules = index,
                                    totalModules = ordered.size,
                                    moduleProgress = modProg,
                                    statusMessage = "${moduleType.name}: ${modProg.currentItemLabel}"
                                )
                            )
                        }
                    }

                    result.onSuccess { res ->
                        totalBytes += res.totalBytes
                        manifestEntries += ModuleManifestEntry(
                            type = res.moduleType,
                            itemCount = res.itemCount,
                            totalBytes = res.totalBytes,
                            entryPaths = res.entryPaths,
                            sha256Checksum = res.sha256Checksum,
                            includesRootData = res.includesRootData
                        )
                        dao.upsertModuleSnapshot(
                            ModuleSnapshotEntity(
                                moduleType = moduleType,
                                lastBackupEpochMs = System.currentTimeMillis(),
                                lastSizeBytes = res.totalBytes,
                                itemCount = res.itemCount,
                                status = if (res.warnings.isEmpty()) SnapshotStatus.OK else SnapshotStatus.PARTIAL,
                                lastError = res.warnings.firstOrNull()
                            )
                        )
                    }.onFailure { err ->
                        anyPartial = true
                        dao.upsertModuleSnapshot(
                            ModuleSnapshotEntity(
                                moduleType = moduleType,
                                lastBackupEpochMs = dao.getModuleSnapshot(moduleType)?.lastBackupEpochMs,
                                lastSizeBytes = dao.getModuleSnapshot(moduleType)?.lastSizeBytes ?: 0L,
                                itemCount = dao.getModuleSnapshot(moduleType)?.itemCount ?: 0,
                                status = SnapshotStatus.ERROR,
                                lastError = err.message
                            )
                        )
                    }
                }

                val manifest = BackupManifest(
                    backupId = backupId,
                    createdAtEpochMs = System.currentTimeMillis(),
                    device = DeviceMetadata(
                        manufacturer = Build.MANUFACTURER,
                        model = Build.MODEL,
                        androidVersion = Build.VERSION.RELEASE ?: "",
                        sdkInt = Build.VERSION.SDK_INT,
                        rooted = privSnapshot.effectiveMode == PrivilegeMode.ROOT_SU
                    ),
                    privilegeModeUsed = privSnapshot.effectiveMode,
                    encryption = encryptionMeta,
                    modules = manifestEntries
                )
                writer.writeManifest(manifest, json)
            }

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val archiveName = "backup6_${Build.MODEL.replace(" ", "_")}_$stamp.zip"
            val destination = destinations.getValue(destinationType)
            progressBus.update(
                BackupJobProgress(
                    isRunning = true,
                    isRestore = false,
                    completedModules = ordered.size,
                    totalModules = ordered.size,
                    statusMessage = "Envoi vers ${destinationType.name}..."
                )
            )
            val uploaded = destination.uploadArchive(tempZip, archiveName).getOrThrow()

            val run = BackupRunEntity(
                id = backupId,
                createdAtEpochMs = System.currentTimeMillis(),
                destinationType = destinationType,
                destinationLabel = uploaded.name,
                archiveUri = uploaded.id,
                totalBytes = uploaded.sizeBytes,
                encrypted = encryptionMeta.enabled,
                rootUsed = privSnapshot.effectiveMode == PrivilegeMode.ROOT_SU,
                status = if (anyPartial) SnapshotStatus.PARTIAL else SnapshotStatus.OK
            )
            dao.insertBackupRun(run)
            progressBus.update(BackupJobProgress(isRunning = false, statusMessage = "Sauvegarde terminée (${uploaded.name})"))
            run
        }.onFailure { err ->
            progressBus.update(BackupJobProgress(isRunning = false, lastError = err.message, statusMessage = "Échec sauvegarde"))
        }.also {
            tempZip.delete()
        }
    }

    suspend fun listArchives(destinationType: DestinationType): Result<List<RemoteArchiveFile>> =
        destinations.getValue(destinationType).listArchives()

    suspend fun inspectArchive(archive: RemoteArchiveFile): Result<Pair<File, BackupManifest>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val staging = File(context.cacheDir, "inspect_${archive.name.hashCode()}.zip")
                destinations.getValue(archive.destinationType).downloadArchive(archive.id, staging).getOrThrow()
                val manifest = ZipArchiveReader(staging, cryptoManager, json).use { it.readManifest() }
                staging to manifest
            }
        }

    suspend fun executeRestore(
        localArchiveFile: File,
        manifest: BackupManifest,
        selectedModules: Set<BackupModuleType>,
        strategy: RestoreConflictStrategy,
        password: CharArray?,
        restoreRootData: Boolean,
        resumeFromCheckpoints: Boolean
    ): Result<List<ModuleRestoreResult>> = withContext(Dispatchers.IO) {
        progressBus.resetCancellation()
        runCatching {
            if (manifest.encryption.enabled) {
                val pwd = password ?: error("Mot de passe requis pour cette archive chiffrée")
                cryptoManager.unlockSession(pwd, manifest.encryption)
            }
            val privSnapshot = privilegeDetector.detect()
            val ordered = BackupModuleType.entries.filter { it in selectedModules }
            val results = mutableListOf<ModuleRestoreResult>()

            ZipArchiveReader(localArchiveFile, cryptoManager, json).use { reader ->
                ordered.forEachIndexed { index, moduleType ->
                    if (progressBus.isCancelled()) error("Restauration annulée")
                    val module = modules.getValue(moduleType)
                    val checkpoint = if (resumeFromCheckpoints) {
                        dao.getRestoreCheckpoint(manifest.backupId, moduleType)?.lastProcessedKey
                    } else null

                    progressBus.update(
                        BackupJobProgress(
                            isRunning = true,
                            isRestore = true,
                            currentModule = moduleType,
                            completedModules = index,
                            totalModules = ordered.size,
                            statusMessage = "Restauration ${moduleType.name}..."
                        )
                    )

                    val restoreCtx = RestoreContext(
                        appContext = context,
                        backupId = manifest.backupId,
                        manifest = manifest,
                        privilegeMode = privSnapshot.effectiveMode,
                        restoreRootData = restoreRootData,
                        strategy = strategy,
                        rootShell = rootShell,
                        dao = dao,
                        reader = reader,
                        password = password,
                        resumeFromKey = checkpoint,
                        isCancelled = progressBus::isCancelled
                    )

                    val modRes = module.restoreFromArchive(restoreCtx) { prog ->
                        progressBus.update(
                            BackupJobProgress(
                                isRunning = true,
                                isRestore = true,
                                currentModule = moduleType,
                                completedModules = index,
                                totalModules = ordered.size,
                                moduleProgress = prog,
                                statusMessage = "${moduleType.name}: ${prog.currentItemLabel}"
                            )
                        )
                    }
                    results += modRes
                }
            }
            progressBus.update(BackupJobProgress(isRunning = false, isRestore = true, statusMessage = "Restauration terminée"))
            results
        }.onFailure { err ->
            progressBus.update(BackupJobProgress(isRunning = false, isRestore = true, lastError = err.message))
        }
    }
}
