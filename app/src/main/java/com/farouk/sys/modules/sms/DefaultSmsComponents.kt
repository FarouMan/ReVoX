package com.farouk.sys.modules.sms

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder

class DefaultSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Requis uniquement pour l'éligibilité RoleManager.ROLE_SMS lors de la restauration sans root
    }
}

class DefaultMmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Requis uniquement pour l'éligibilité RoleManager.ROLE_SMS lors de la restauration sans root
    }
}

class HeadlessSmsSendService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
