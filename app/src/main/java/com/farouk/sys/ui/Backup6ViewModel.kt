package com.farouk.sys.ui

import android.content.Context
import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.farouk.sys.core.contract.BackupModule
import com.farouk.sys.core.model.AppLanguage
import com.farouk.sys.core.model.BackupJobProgress
import com.farouk.sys.core.model.BackupManifest
import com.farouk.sys.core.model.BackupModuleType
import com.farouk.sys.core.model.DestinationType
import com.farouk.sys.core.model.ModuleCapabilityReport
import com.farouk.sys.core.model.ModuleDashboardState
import com.farouk.sys.core.model.ModuleRestoreResult
import com.farouk.sys.core.model.PrivilegeMode
import com.farouk.sys.core.model.RestoreConflictStrategy
import com.farouk.sys.core.model.SnapshotStatus
import com.farouk.sys.core.root.DevicePrivilegeSnapshot
import com.farouk.sys.core.root.PrivilegeDetector
import com.farouk.sys.core.root.RootShellExecutor
import com.farouk.sys.data.archive.ZipArchiveReader
import com.farouk.sys.data.crypto.ArchiveCryptoManager
import com.farouk.sys.data.destination.RemoteArchiveFile
import com.farouk.sys.data.local.db.BackupDao
import com.farouk.sys.data.local.db.BackupRunEntity
import com.farouk.sys.data.local.db.RestoreCheckpointEntity
import com.farouk.sys.data.local.prefs.BackupPreferences
import com.farouk.sys.data.local.prefs.BackupPreferencesDataStore
import com.farouk.sys.domain.BackupOrchestrator
import com.farouk.sys.worker.BackupForegroundService
import com.farouk.sys.worker.BackupProgressBus
import com.farouk.sys.worker.ScheduleBackupManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject

data class InspectedArchiveState(
    val file: File,
    val manifest: BackupManifest,
    val displayName: String
)

@HiltViewModel
class Backup6ViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val modules: Map<BackupModuleType, @JvmSuppressWildcards BackupModule>,
    private val dao: BackupDao,
    private val prefsStore: BackupPreferencesDataStore,
    private val privilegeDetector: PrivilegeDetector,
    private val rootShell: RootShellExecutor,
    private val orchestrator: BackupOrchestrator,
    private val progressBus: BackupProgressBus,
    private val scheduleManager: ScheduleBackupManager,
    private val cryptoManager: ArchiveCryptoManager,
    private val json: Json
) : ViewModel() {

    private val _privilegeState = MutableStateFlow(
        DevicePrivilegeSnapshot(
            suBinaryFound = false,
            rootGranted = false,
            hasWriteSettings = false,
            hasWriteSecureSettings = false,
            isDefaultSmsApp = false,
            canInstallPackages = false,
            effectiveMode = PrivilegeMode.STANDARD
        )
    )
    val privilegeState: StateFlow<DevicePrivilegeSnapshot> = _privilegeState.asStateFlow()

    private val _capabilities = MutableStateFlow<Map<BackupModuleType, ModuleCapabilityReport>>(emptyMap())
    val capabilities: StateFlow<Map<BackupModuleType, ModuleCapabilityReport>> = _capabilities.asStateFlow()

    val jobProgress: StateFlow<BackupJobProgress> = progressBus.progress

    val preferences: StateFlow<BackupPreferences> = prefsStore.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BackupPreferences())

    val backupRuns: StateFlow<List<BackupRunEntity>> = dao.observeBackupRuns()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val restoreCheckpoints: StateFlow<List<RestoreCheckpointEntity>> = dao.observeRestoreCheckpoints()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dashboardCards: StateFlow<List<ModuleDashboardState>> = combine(
        dao.observeModuleSnapshots(),
        _capabilities
    ) { snapshots, caps ->
        val byType = snapshots.associateBy { it.moduleType }
        BackupModuleType.entries.map { type ->
            val snap = byType[type]
            val cap = caps[type] ?: ModuleCapabilityReport(
                moduleType = type,
                privilegeMode = _privilegeState.value.effectiveMode,
                missingRuntimePermissions = emptyList(),
                specialAccessMissing = emptyList(),
                canBackup = true,
                canRestore = true,
                rootEnhancements = emptyList(),
                limitations = emptyList()
            )
            ModuleDashboardState(
                type = type,
                status = snap?.status ?: SnapshotStatus.IDLE,
                lastBackupEpochMs = snap?.lastBackupEpochMs,
                lastSizeBytes = snap?.lastSizeBytes ?: 0L,
                itemCount = snap?.itemCount ?: 0,
                lastError = snap?.lastError,
                capability = cap
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _archives = MutableStateFlow<List<RemoteArchiveFile>>(emptyList())
    val archives: StateFlow<List<RemoteArchiveFile>> = _archives.asStateFlow()

    private val _inspectedArchive = MutableStateFlow<InspectedArchiveState?>(null)
    val inspectedArchive: StateFlow<InspectedArchiveState?> = _inspectedArchive.asStateFlow()

    private val _restoreResults = MutableStateFlow<List<ModuleRestoreResult>>(emptyList())
    val restoreResults: StateFlow<List<ModuleRestoreResult>> = _restoreResults.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    init {
        refreshPrivilegesAndCapabilities()
    }

    fun clearBanner() {
        _bannerMessage.value = null
    }

    fun refreshPrivilegesAndCapabilities(forceRootPrompt: Boolean = false) {
        viewModelScope.launch {
            val priv = privilegeDetector.detect(forceRefreshRoot = forceRootPrompt)
            _privilegeState.value = priv
            val capMap = linkedMapOf<BackupModuleType, ModuleCapabilityReport>()
            for (type in BackupModuleType.entries) {
                capMap[type] = modules.getValue(type).inspectCapabilities()
            }
            _capabilities.value = capMap
        }
    }

    fun grantAllRuntimePermissionsViaRoot() {
        viewModelScope.launch {
            val rootOk = rootShell.isRootGranted()
            if (!rootOk) {
                _bannerMessage.value = "Accès Root (su) refusé ou indisponible."
                return@launch
            }
            val allPerms = modules.values.flatMap { it.requiredRuntimePermissions }.distinct() +
                listOf("android.permission.WRITE_SECURE_SETTINGS", "android.permission.POST_NOTIFICATIONS")
            rootShell.grantAllModulePermissions(appContext.packageName, allPerms)
            refreshPrivilegesAndCapabilities(forceRootPrompt = true)
            _bannerMessage.value = "Permissions accordées automatiquement via Root (su)."
        }
    }

    fun startBackup(
        selectedModules: Set<BackupModuleType>,
        destinationType: DestinationType,
        password: String,
        savePasswordInKeystore: Boolean,
        includeRootData: Boolean
    ) {
        if (selectedModules.isEmpty()) {
            _bannerMessage.value = "Sélectionnez au moins un module."
            return
        }
        viewModelScope.launch {
            if (savePasswordInKeystore && password.isNotBlank()) {
                runCatching { cryptoManager.sealPassphraseWithKeystore(password) }
                    .onSuccess { (cipher, iv) -> prefsStore.setWrappedPassphrase(cipher, iv) }
            }
            BackupForegroundService.start(appContext)
            val res = orchestrator.executeBackup(
                selectedModules = selectedModules,
                destinationType = destinationType,
                password = password.takeIf { it.isNotBlank() }?.toCharArray(),
                includeRootData = includeRootData
            )
            BackupForegroundService.stop(appContext)
            res.onSuccess { run ->
                _bannerMessage.value = "Sauvegarde réussie : ${run.destinationLabel}"
            }.onFailure { err ->
                _bannerMessage.value = "Erreur sauvegarde : ${err.message}"
            }
        }
    }

    fun cancelActiveJob() {
        progressBus.requestCancel()
    }

    fun loadArchives(destinationType: DestinationType) {
        viewModelScope.launch {
            orchestrator.listArchives(destinationType)
                .onSuccess { _archives.value = it }
                .onFailure { _bannerMessage.value = it.message }
        }
    }

    fun inspectRemoteArchive(archive: RemoteArchiveFile) {
        viewModelScope.launch {
            orchestrator.inspectArchive(archive)
                .onSuccess { (file, manifest) ->
                    _inspectedArchive.value = InspectedArchiveState(file, manifest, archive.name)
                    _restoreResults.value = emptyList()
                }
                .onFailure { _bannerMessage.value = "Lecture archive impossible : ${it.message}" }
        }
    }

    fun inspectLocalUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val staging = File(appContext.cacheDir, "picked_restore.zip")
                appContext.contentResolver.openInputStream(uri)?.use { input ->
                    staging.outputStream().use { out -> input.copyTo(out) }
                } ?: error("Impossible de lire le fichier sélectionné")
                val manifest = ZipArchiveReader(staging, cryptoManager, json).use { it.readManifest() }
                InspectedArchiveState(staging, manifest, uri.lastPathSegment ?: "archive.zip")
            }.onSuccess { state ->
                _inspectedArchive.value = state
                _restoreResults.value = emptyList()
            }.onFailure { err ->
                _bannerMessage.value = "Archive invalide : ${err.message}"
            }
        }
    }

    fun startRestore(
        selectedModules: Set<BackupModuleType>,
        strategy: RestoreConflictStrategy,
        password: String,
        restoreRootData: Boolean,
        resumeFromCheckpoints: Boolean
    ) {
        val inspected = _inspectedArchive.value ?: return
        viewModelScope.launch {
            BackupForegroundService.start(appContext)
            val res = orchestrator.executeRestore(
                localArchiveFile = inspected.file,
                manifest = inspected.manifest,
                selectedModules = selectedModules,
                strategy = strategy,
                password = password.takeIf { it.isNotBlank() }?.toCharArray(),
                restoreRootData = restoreRootData,
                resumeFromCheckpoints = resumeFromCheckpoints
            )
            BackupForegroundService.stop(appContext)
            res.onSuccess { list ->
                _restoreResults.value = list
                _bannerMessage.value = "Restauration terminée (${list.sumOf { it.restoredCount }} éléments restaurés)."
            }.onFailure { err ->
                _bannerMessage.value = "Erreur restauration : ${err.message}"
            }
        }
    }

    fun updateSchedule(enabled: Boolean, intervalHours: Long, wifi: Boolean, charging: Boolean) {
        viewModelScope.launch {
            prefsStore.updateSchedule(enabled, intervalHours, wifi, charging)
            scheduleManager.applySchedule(enabled, intervalHours, wifi, charging)
            _bannerMessage.value = if (enabled) "Planification WorkManager activée" else "Planification désactivée"
        }
    }

    fun setDestinationType(type: DestinationType) {
        viewModelScope.launch { prefsStore.setDestinationType(type) }
    }

    fun saveSafTreeUri(uri: Uri, isUsb: Boolean) {
        viewModelScope.launch {
            val label = uri.lastPathSegment ?: if (isUsb) "Carte SD / USB" else "Dossier SAF"
            if (isUsb) prefsStore.setUsbSdUri(uri.toString(), label)
            else prefsStore.setSafLocalUri(uri.toString(), label)
        }
    }

    fun saveDriveToken(email: String, token: String) {
        viewModelScope.launch {
            prefsStore.setDriveCredentials(email.ifBlank { null }, token.ifBlank { null })
            _bannerMessage.value = "Configuration Google Drive enregistrée."
        }
    }

    fun updateSecurityPrefs(encryptByDefault: Boolean, preferRoot: Boolean, includeRootAppData: Boolean) {
        viewModelScope.launch {
            prefsStore.setSecurityPrefs(encryptByDefault, preferRoot, includeRootAppData)
            refreshPrivilegesAndCapabilities()
        }
    }

    fun updateLanguage(language: AppLanguage) {
        viewModelScope.launch {
            prefsStore.setLanguage(language)
            val locales = if (language.tag.isBlank()) {
                LocaleListCompat.getEmptyLocaleList()
            } else {
                LocaleListCompat.forLanguageTags(language.tag)
            }
            AppCompatDelegate.setApplicationLocales(locales)
        }
    }
}
