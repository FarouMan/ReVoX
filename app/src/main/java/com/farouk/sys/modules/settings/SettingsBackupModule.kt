package com.farouk.sys.modules.settings

import android.content.Context
import android.os.Build
import android.provider.Settings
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
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class SettingsSnapshot(
    val system: Map<String, String>,
    val global: Map<String, String>,
    val secure: Map<String, String>,
    val wifiStoreSourcePath: String? = null
)

@Singleton
class SettingsBackupModule @Inject constructor(
    @ApplicationContext private val context: Context,
    private val privilegeDetector: PrivilegeDetector,
    private val rootShell: RootShellExecutor,
    private val cryptoManager: ArchiveCryptoManager,
    private val json: Json
) : BackupModule {

    override val type: BackupModuleType = BackupModuleType.SETTINGS
    override val requiredRuntimePermissions: List<String> = emptyList()

    private val systemKeys = listOf(
        Settings.System.SCREEN_BRIGHTNESS,
        Settings.System.SCREEN_BRIGHTNESS_MODE,
        Settings.System.SCREEN_OFF_TIMEOUT,
        Settings.System.ACCELEROMETER_ROTATION,
        Settings.System.FONT_SCALE,
        Settings.System.HAPTIC_FEEDBACK_ENABLED,
        Settings.System.SOUND_EFFECTS_ENABLED,
        Settings.System.RINGTONE,
        Settings.System.NOTIFICATION_SOUND,
        Settings.System.ALARM_ALERT,
        Settings.System.TIME_12_24
    )

    private val globalKeys = listOf(
        Settings.Global.ANIMATOR_DURATION_SCALE,
        Settings.Global.TRANSITION_ANIMATION_SCALE,
        Settings.Global.WINDOW_ANIMATION_SCALE,
        Settings.Global.AUTO_TIME,
        Settings.Global.AUTO_TIME_ZONE,
        Settings.Global.STAY_ON_WHILE_PLUGGED_IN,
        Settings.Global.USB_MASS_STORAGE_ENABLED
    )

    private val secureKeys = listOf(
        Settings.Secure.DEFAULT_INPUT_METHOD,
        Settings.Secure.ENABLED_INPUT_METHODS,
        Settings.Secure.TOUCH_EXPLORATION_ENABLED,
        "ui_night_mode",
        "location_mode"
    )

    override suspend fun inspectCapabilities(): ModuleCapabilityReport {
        val priv = privilegeDetector.detect()
        val rootActive = priv.effectiveMode == PrivilegeMode.ROOT_SU
        val missingSpecial = buildList {
            if (!rootActive && !priv.hasWriteSettings) add("WRITE_SETTINGS")
            if (!rootActive && !priv.hasWriteSecureSettings) add("WRITE_SECURE_SETTINGS (ADB)")
        }
        return ModuleCapabilityReport(
            moduleType = type,
            privilegeMode = priv.effectiveMode,
            missingRuntimePermissions = emptyList(),
            specialAccessMissing = missingSpecial,
            canBackup = true,
            canRestore = rootActive || priv.hasWriteSettings || priv.hasWriteSecureSettings,
            rootEnhancements = listOf(
                "Écriture directe de Settings.System / Global / Secure via `settings put`",
                "Sauvegarde et restauration de WifiConfigStore.xml (réseaux Wi-Fi enregistrés)"
            ),
            limitations = if (rootActive) emptyList() else listOf(
                "WRITE_SETTINGS requis pour Settings.System ; WRITE_SECURE_SETTINGS (via `adb shell pm grant com.farouk.sys android.permission.WRITE_SECURE_SETTINGS`) requis pour Global/Secure. Wi-Fi enregistrés inaccessibles sans root."
            )
        )
    }

    override suspend fun estimateBackupSizeBytes(): Long = 32_768L

    override suspend fun exportToArchive(
        context: ExportContext,
        onProgress: suspend (ModuleProgress) -> Unit
    ): ModuleExportResult = withContext(Dispatchers.IO) {
        onProgress(ModuleProgress(type, 1, 3, 0L, "Settings.System / Global / Secure"))
        val resolver = context.appContext.contentResolver

        val sysMap = linkedMapOf<String, String>()
        systemKeys.forEach { k -> Settings.System.getString(resolver, k)?.let { sysMap[k] = it } }

        val globalMap = linkedMapOf<String, String>()
        globalKeys.forEach { k -> Settings.Global.getString(resolver, k)?.let { globalMap[k] = it } }

        val secureMap = linkedMapOf<String, String>()
        secureKeys.forEach { k -> Settings.Secure.getString(resolver, k)?.let { secureMap[k] = it } }

        context.writer.resetModuleChecksum()
        val entryPaths = mutableListOf<String>()
        var totalBytes = 0L
        var wifiPathUsed: String? = null
        var includesRoot = false

        if (context.privilegeMode == PrivilegeMode.ROOT_SU) {
            onProgress(ModuleProgress(type, 2, 3, 0L, "WifiConfigStore.xml (Root)"))
            val candidatePaths = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                listOf(
                    "/data/misc/apexdata/com.android.wifi/WifiConfigStore.xml",
                    "/data/misc/wifi/WifiConfigStore.xml"
                )
            } else {
                listOf("/data/misc/wifi/WifiConfigStore.xml")
            }
            for (path in candidatePaths) {
                val res = context.rootShell.execRoot("cat ${context.rootShell.quote(path)}")
                if (res.isSuccess && res.stdout.isNotBlank()) {
                    val wifiEntry = "${type.folderName}/wifi_config_store.xml"
                    totalBytes += context.writer.writeEntry(wifiEntry, res.stdout.toByteArray(Charsets.UTF_8))
                    entryPaths += wifiEntry
                    wifiPathUsed = path
                    includesRoot = true
                    break
                }
            }
        }

        onProgress(ModuleProgress(type, 3, 3, totalBytes, "settings.json"))
        val snapshot = SettingsSnapshot(sysMap, globalMap, secureMap, wifiPathUsed)
        val jsonPath = "${type.folderName}/settings.json"
        val jsonBytes = json.encodeToString(SettingsSnapshot.serializer(), snapshot).toByteArray(Charsets.UTF_8)
        totalBytes += context.writer.writeEntry(jsonPath, jsonBytes)
        entryPaths += jsonPath

        val checksum = context.writer.finishModuleChecksum()
        val warnings = if (!includesRoot && context.privilegeMode != PrivilegeMode.ROOT_SU) {
            listOf("Réseaux Wi-Fi enregistrés non sauvegardés (Root requis).")
        } else emptyList()

        ModuleExportResult(
            moduleType = type,
            itemCount = sysMap.size + globalMap.size + secureMap.size + (if (includesRoot) 1 else 0),
            totalBytes = totalBytes,
            entryPaths = entryPaths,
            sha256Checksum = checksum,
            includesRootData = includesRoot,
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

        val raw = context.reader.readEntryBytes("${type.folderName}/settings.json", key)
        val snapshot = json.decodeFromString(SettingsSnapshot.serializer(), raw.decodeToString())
        val total = snapshot.system.size + snapshot.global.size + snapshot.secure.size
        var current = 0
        var restored = 0
        var failed = 0
        val warnings = mutableListOf<String>()
        val resolver = context.appContext.contentResolver
        val isRoot = context.privilegeMode == PrivilegeMode.ROOT_SU

        if (isRoot) {
            context.rootShell.grantPermission(context.appContext.packageName, "android.permission.WRITE_SECURE_SETTINGS")
        }

        val canWriteSystem = isRoot || Settings.System.canWrite(context.appContext)
        val canWriteSecure = isRoot || context.privilegeMode == PrivilegeMode.ADB_ELEVATED

        for ((k, v) in snapshot.system) {
            current++
            onProgress(ModuleProgress(type, current, total, 0L, "system:$k"))
            val ok = if (isRoot) {
                context.rootShell.execRoot("settings put system ${context.rootShell.quote(k)} ${context.rootShell.quote(v)}").isSuccess
            } else if (canWriteSystem) {
                runCatching { Settings.System.putString(resolver, k, v) }.getOrDefault(false)
            } else false
            if (ok) restored++ else failed++
        }

        for ((k, v) in snapshot.global) {
            current++
            onProgress(ModuleProgress(type, current, total, 0L, "global:$k"))
            val ok = if (isRoot) {
                context.rootShell.execRoot("settings put global ${context.rootShell.quote(k)} ${context.rootShell.quote(v)}").isSuccess
            } else if (canWriteSecure) {
                runCatching { Settings.Global.putString(resolver, k, v) }.getOrDefault(false)
            } else false
            if (ok) restored++ else failed++
        }

        for ((k, v) in snapshot.secure) {
            current++
            onProgress(ModuleProgress(type, current, total, 0L, "secure:$k"))
            val ok = if (isRoot) {
                context.rootShell.execRoot("settings put secure ${context.rootShell.quote(k)} ${context.rootShell.quote(v)}").isSuccess
            } else if (canWriteSecure) {
                runCatching { Settings.Secure.putString(resolver, k, v) }.getOrDefault(false)
            } else false
            if (ok) restored++ else failed++
        }

        if (snapshot.wifiStoreSourcePath != null && isRoot && context.restoreRootData) {
            val wifiBytes = runCatching {
                context.reader.readEntryBytes("${type.folderName}/wifi_config_store.xml", key)
            }.getOrNull()
            if (wifiBytes != null) {
                val tmp = java.io.File(context.appContext.cacheDir, "wifi_restore.xml")
                tmp.writeBytes(wifiBytes)
                val qSrc = context.rootShell.quote(tmp.absolutePath)
                val qDst = context.rootShell.quote(snapshot.wifiStoreSourcePath)
                val res = context.rootShell.execRoot(
                    "cp $qSrc $qDst && chmod 600 $qDst && restorecon $qDst"
                )
                tmp.delete()
                if (res.isSuccess) restored++ else warnings += "WifiConfigStore.xml: ${res.stderr}"
            }
        } else if (snapshot.wifiStoreSourcePath != null && !isRoot) {
            warnings += "WifiConfigStore.xml ignoré (Root requis)."
        }

        if (!canWriteSystem) warnings += "WRITE_SETTINGS requis pour Settings.System."
        if (!canWriteSecure) warnings += "WRITE_SECURE_SETTINGS (ADB ou Root) requis pour Global/Secure."

        ModuleRestoreResult(type, restored, skippedDuplicates = 0, failedCount = failed, warnings = warnings)
    }
}
