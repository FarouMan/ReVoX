package com.farouk.sys.worker

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.R
import com.farouk.sys.MainActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class BackupForegroundService : Service() {

    @Inject lateinit var progressBus: BackupProgressBus

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    companion object {
        const val CHANNEL_ID = "backup6_progress_channel"
        const val NOTIFICATION_ID = 6001
        const val ACTION_CANCEL = "com.farouk.sys.ACTION_CANCEL_JOB"

        fun start(context: Context) {
            val intent = Intent(context, BackupForegroundService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BackupForegroundService::class.java))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            progressBus.requestCancel()
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification("Backup6", "Préparation...", 0, 0, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        scope.launch {
            progressBus.progress.collectLatest { state ->
                if (!state.isRunning && state.statusMessage.isNotBlank()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else if (state.isRunning) {
                    val modProg = state.moduleProgress
                    val max = modProg?.totalItems ?: state.totalModules.coerceAtLeast(1)
                    val cur = modProg?.processedItems ?: state.completedModules
                    val title = if (state.isRestore) "Backup6 • Restauration" else "Backup6 • Sauvegarde"
                    val updated = buildNotification(title, state.statusMessage, cur, max, max == 0)
                    val nm = getSystemService(android.app.NotificationManager::class.java)
                    nm.notify(NOTIFICATION_ID, updated)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(
        title: String,
        content: String,
        progress: Int,
        max: Int,
        indeterminate: Boolean
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val cancelIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, BackupForegroundService::class.java).apply { action = ACTION_CANCEL },
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .setProgress(max, progress, indeterminate)
            .addAction(0, getString(R.string.action_cancel), cancelIntent)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
