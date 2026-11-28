package com.farouk.sys.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.farouk.sys.core.model.BackupModuleType
import com.farouk.sys.data.crypto.ArchiveCryptoManager
import com.farouk.sys.data.local.prefs.BackupPreferencesDataStore
import com.farouk.sys.domain.BackupOrchestrator
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@HiltWorker
class ScheduledBackupWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val orchestrator: BackupOrchestrator,
    private val prefs: BackupPreferencesDataStore,
    private val cryptoManager: ArchiveCryptoManager
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val p = prefs.preferences.first()
        val password: CharArray? = if (p.encryptByDefault &&
            p.wrappedKeystorePassphraseBase64 != null &&
            p.wrappedKeystoreIvBase64 != null
        ) {
            runCatching {
                cryptoManager.unsealPassphraseWithKeystore(
                    p.wrappedKeystorePassphraseBase64,
                    p.wrappedKeystoreIvBase64
                ).toCharArray()
            }.getOrNull()
        } else null

        val res = orchestrator.executeBackup(
            selectedModules = BackupModuleType.entries.toSet(),
            destinationType = p.destinationType,
            password = password,
            includeRootData = p.includeRootAppData
        )
        return if (res.isSuccess) Result.success() else Result.retry()
    }
}

@Singleton
class ScheduleBackupManager @Inject constructor(
    private val workManager: WorkManager
) {
    companion object {
        private const val UNIQUE_WORK_NAME = "backup6_periodic_backup"
    }

    fun applySchedule(
        enabled: Boolean,
        intervalHours: Long,
        requireWifi: Boolean,
        requireCharging: Boolean
    ) {
        if (!enabled) {
            workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (requireWifi) NetworkType.UNMETERED else NetworkType.NOT_REQUIRED)
            .setRequiresCharging(requireCharging)
            .setRequiresBatteryNotLow(true)
            .build()

        val request = PeriodicWorkRequestBuilder<ScheduledBackupWorker>(
            intervalHours.coerceAtLeast(12L),
            TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }
}
