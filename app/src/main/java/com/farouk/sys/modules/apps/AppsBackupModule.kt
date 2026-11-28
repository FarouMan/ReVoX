package com.farouk.sys.modules.apps

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import com.farouk.sys.core.contract.BackupModule
import com.farouk.sys.core.contract.ExportContext
import com.farouk.sys.core.contract.RestoreContext
import com.farouk.sys.core.model.BackupModuleType
import com.farouk.sys.core.model.ModuleCapabilityReport
import com.farouk.sys.core.model.ModuleExportResult
import com.farouk.sys.core.model.ModuleProgress
import com.farouk.sys.core.model.ModuleRestoreResult
import com.farouk.sys.core.model.PrivilegeMode
import com.farouk.sys.core.root.PrivilegeDetector
import com.farouk.sys.core.root.RootShellExecutor
import com.farouk.sys.data.crypto.ArchiveCryptoManager
import com.farouk.sys.data.local.db.RestoreCheckpointEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class AppBackupRecord(
    val packageName: String,
    val appLabel: String,
    val versionCode: Long,
    val versionName: String,
    val apkEntryPaths: List<String>,
    val appDataEntryPath: String? = null,
    val originalUid: Int? = null
)

@Singleton
class AppsBackupModule @Inject constructor(
    @ApplicationContext private val context: Context,
    private val privilegeDetector: PrivilegeDetector,
    private val rootShell: RootShellExecutor,
    private val cryptoManager: ArchiveCryptoManager,
    private val json: Json
) : BackupModule {

    override val type: BackupModuleType = BackupModuleType.APPS
    override val requiredRuntimePermissions: List<String> = emptyList()

    override suspend fun inspectCapabilities(): ModuleCapabilityReport {
        val priv = privilegeDetector.detect()
        val rootActive = priv.effectiveMode == PrivilegeMode.ROOT_SU
        val missingSpecial = buildList {
            if (!rootActive && !priv.canInstallPackages) add("REQUEST_INSTALL_PACKAGES")
        }
        return ModuleCapabilityReport(
            moduleType = type,
            privilegeMode = priv.effectiveMode,
            missingRuntimePermissions = emptyList(),
            specialAccessMissing = missingSpecial,
            canBackup = true,
            canRestore = rootActive || priv.canInstallPackages,
            rootEnhancements = listOf(
                "Sauvegarde & restauration complètes de /data/user/0/<pkg> + chown + restorecon SELinux",
                "Réinstallation silencieuse des APK + splits via `pm install-create`"
            ),
            limitations = if (rootActive) emptyList() else listOf(
                "Sans root/ADB, les DONNÉES privées des applications (/data/data) sont inaccessibles : seuls les APK (base + splits) et la liste sont sauvegardés."
            )
        )
    }

    override suspend fun estimateBackupSizeBytes(): Long = withContext(Dispatchers.IO) {
        queryUserInstalledPackages().sumOf { pkg ->
            val ai = pkg.applicationInfo ?: return@sumOf 0L
            var size = File(ai.sourceDir).length()
            ai.splitSourceDirs?.forEach { split -> size += File(split).length() }
            size
        }
    }

    override suspend fun exportToArchive(
        context: ExportContext,
        onProgress: suspend (ModuleProgress) -> Unit
    ): ModuleExportResult = withContext(Dispatchers.IO) {
        val packages = queryUserInstalledPackages()
        context.writer.resetModuleChecksum()
        val records = mutableListOf<AppBackupRecord>()
        val entryPaths = mutableListOf<String>()
        var totalBytes = 0L
        var anyRootData = false
        val stagingDir = File(context.appContext.cacheDir, "app_export_staging").apply { mkdirs() }

        for ((idx, pkgInfo) in packages.withIndex()) {
            if (context.isCancelled()) break
            val ai = pkgInfo.applicationInfo ?: continue
            val pkgName = pkgInfo.packageName
            val label = ai.loadLabel(context.appContext.packageManager).toString()
            onProgress(ModuleProgress(type, idx + 1, packages.size, totalBytes, label))

            val apkEntries = mutableListOf<String>()
            val baseFile = File(ai.sourceDir)
            if (baseFile.canRead()) {
                val baseEntry = "${type.folderName}/apks/$pkgName/base.apk"
                totalBytes += context.writer.writeStreamEntry(baseEntry) { out ->
                    baseFile.inputStream().use { it.copyTo(out, 32 * 1024) }
                }
                apkEntries += baseEntry
                entryPaths += baseEntry
            }

            ai.splitSourceDirs?.forEachIndexed { splitIdx, splitPath ->
                val splitFile = File(splitPath)
                if (splitFile.canRead()) {
                    val splitEntry = "${type.folderName}/apks/$pkgName/split_${splitIdx}_${splitFile.name}"
                    totalBytes += context.writer.writeStreamEntry(splitEntry) { out ->
                        splitFile.inputStream().use { it.copyTo(out, 32 * 1024) }
                    }
                    apkEntries += splitEntry
                    entryPaths += splitEntry
                }
            }

            var dataEntryPath: String? = null
            if (context.privilegeMode == PrivilegeMode.ROOT_SU && context.includeRootData && pkgName != context.appContext.packageName) {
                val tarFile = File(stagingDir, "$pkgName.tar.gz")
                val qPkg = context.rootShell.quote(pkgName)
                val qOut = context.rootShell.quote(tarFile.absolutePath)
                val cmd = "tar --exclude='./cache' --exclude='./code_cache' -czf $qOut -C /data/user/0 $qPkg && chmod 644 $qOut"
                val res = context.rootShell.execRoot(cmd, timeoutMs = 90_000L)
                if (res.isSuccess && tarFile.exists() && tarFile.length() > 0L) {
                    val entry = "${type.folderName}/data/$pkgName.tar.gz"
                    totalBytes += context.writer.writeStreamEntry(entry) { out ->
                        tarFile.inputStream().use { it.copyTo(out, 32 * 1024) }
                    }
                    dataEntryPath = entry
                    entryPaths += entry
                    anyRootData = true
                }
                tarFile.delete()
            }

            val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }

            records += AppBackupRecord(
                packageName = pkgName,
                appLabel = label,
                versionCode = vCode,
                versionName = pkgInfo.versionName ?: "",
                apkEntryPaths = apkEntries,
                appDataEntryPath = dataEntryPath,
                originalUid = ai.uid
            )
        }

        stagingDir.deleteRecursively()
        val indexPath = "${type.folderName}/apps_index.json"
        val indexBytes = json.encodeToString(ListSerializer(AppBackupRecord.serializer()), records)
            .toByteArray(Charsets.UTF_8)
        totalBytes += context.writer.writeEntry(indexPath, indexBytes)
        entryPaths += indexPath
        val checksum = context.writer.finishModuleChecksum()

        val warnings = if (!anyRootData && context.privilegeMode != PrivilegeMode.ROOT_SU) {
            listOf("Données privées des apps non exportées (Root requis).")
        } else emptyList()

        ModuleExportResult(
            moduleType = type,
            itemCount = records.size,
            totalBytes = totalBytes,
            entryPaths = entryPaths,
            sha256Checksum = checksum,
            includesRootData = anyRootData,
            warnings = warnings
        )
    }

    override suspend fun restoreFromArchive(
        context: RestoreContext,
        onProgress: suspend (ModuleProgress) -> Unit
    ): ModuleRestoreResult = withContext(Dispatchers.IO) {
        val key = context.manifest.encryption.let { enc ->
            if (enc.enabled && context.password != null) cryptoManager.unlockSession(context.password, enc) else null
        }

        val indexBytes = context.reader.readEntryBytes("${type.folderName}/apps_index.json", key)
        val apps = json.decodeFromString(ListSerializer(AppBackupRecord.serializer()), indexBytes.decodeToString())

        var startIdx = 0
        if (context.resumeFromKey != null) {
            val found = apps.indexOfFirst { it.packageName == context.resumeFromKey }
            if (found >= 0) startIdx = found + 1
        }

        var restored = 0
        var failed = 0
        val warnings = mutableListOf<String>()
        val stagingDir = File(context.appContext.cacheDir, "apk_restore_staging").apply { mkdirs() }

        for (i in startIdx until apps.size) {
            if (context.isCancelled()) break
            val app = apps[i]
            onProgress(ModuleProgress(type, i + 1, apps.size, 0L, app.appLabel))

            val stagedApks = app.apkEntryPaths.mapIndexed { idx, entryPath ->
                val outFile = File(stagingDir, "${app.packageName}_$idx.apk")
                context.reader.openEntryStream(entryPath, key).use { input ->
                    outFile.outputStream().use { out -> input.copyTo(out, 32 * 1024) }
                }
                outFile
            }

            val apkInstalled = if (stagedApks.isEmpty()) {
                false
            } else if (context.privilegeMode == PrivilegeMode.ROOT_SU) {
                installWithRoot(context.rootShell, stagedApks)
            } else {
                installWithPackageInstaller(context.appContext, stagedApks)
            }

            stagedApks.forEach { it.delete() }

            if (apkInstalled) {
                if (app.appDataEntryPath != null && context.restoreRootData && context.privilegeMode == PrivilegeMode.ROOT_SU) {
                    val dataTar = File(stagingDir, "${app.packageName}_data.tar.gz")
                    context.reader.openEntryStream(app.appDataEntryPath, key).use { input ->
                        dataTar.outputStream().use { out -> input.copyTo(out, 32 * 1024) }
                    }
                    val restoredUid = runCatching {
                        context.appContext.packageManager.getApplicationInfo(app.packageName, 0).uid
                    }.getOrNull()
                    val qPkg = context.rootShell.quote(app.packageName)
                    val qTar = context.rootShell.quote(dataTar.absolutePath)
                    val uidPart = if (restoredUid != null) "chown -R $restoredUid:$restoredUid /data/user/0/$qPkg && " else ""
                    val restoreCmd = "am force-stop $qPkg && tar -xzf $qTar -C /data/user/0 && ${uidPart}restorecon -R /data/user/0/$qPkg"
                    val dataRes = context.rootShell.execRoot(restoreCmd, timeoutMs = 90_000L)
                    if (!dataRes.isSuccess) {
                        warnings += "Données de ${app.appLabel} non restaurées : ${dataRes.stderr}"
                    }
                    dataTar.delete()
                } else if (app.appDataEntryPath != null && context.privilegeMode != PrivilegeMode.ROOT_SU) {
                    warnings += "Données de ${app.appLabel} ignorées (Root requis)."
                }
                restored++
            } else {
                failed++
            }

            context.dao.upsertRestoreCheckpoint(
                RestoreCheckpointEntity(
                    backupId = context.backupId,
                    moduleType = type,
                    lastProcessedKey = app.packageName,
                    processedCount = i + 1,
                    totalCount = apps.size,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
            )
        }

        stagingDir.deleteRecursively()
        if (!context.isCancelled() && failed == 0) {
            context.dao.clearRestoreCheckpoint(context.backupId, type)
        }

        ModuleRestoreResult(type, restored, skippedDuplicates = 0, failedCount = failed, warnings = warnings.distinct())
    }

    private suspend fun installWithRoot(rootShell: RootShellExecutor, apks: List<File>): Boolean {
        if (apks.size == 1) {
            val res = rootShell.execRoot("pm install -r -d ${rootShell.quote(apks.first().absolutePath)}", 120_000L)
            return res.isSuccess
        }
        val totalSize = apks.sumOf { it.length() }
        val createRes = rootShell.execRoot("pm install-create -r -d -S $totalSize")
        val sessionId = Regex("\\[(\\d+)]").find(createRes.stdout)?.groupValues?.getOrNull(1) ?: return false
        apks.forEachIndexed { idx, file ->
            val cmd = "cat ${rootShell.quote(file.absolutePath)} | pm install-write -S ${file.length()} $sessionId split_$idx.apk -"
            if (!rootShell.execRoot(cmd, 120_000L).isSuccess) return false
        }
        return rootShell.execRoot("pm install-commit $sessionId", 120_000L).isSuccess
    }

    private fun installWithPackageInstaller(appContext: Context, apks: List<File>): Boolean = runCatching {
        val installer = appContext.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            apks.forEachIndexed { idx, file ->
                val name = if (idx == 0) "base.apk" else "split_$idx.apk"
                session.openWrite(name, 0, file.length()).use { out ->
                    file.inputStream().use { it.copyTo(out, 32 * 1024) }
                    session.fsync(out)
                }
            }
            val intent = Intent(appContext, PackageInstallResultReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            val pendingIntent = PendingIntent.getBroadcast(appContext, sessionId, intent, flags)
            session.commit(pendingIntent.intentSender)
        }
        true
    }.getOrDefault(false)

    private fun queryUserInstalledPackages(): List<PackageInfo> {
        val pm = context.packageManager
        val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(0)
        }
        return list.filter { pkg ->
            val ai = pkg.applicationInfo ?: return@filter false
            (ai.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && pkg.packageName != context.packageName
        }.sortedBy { it.packageName }
    }
}
