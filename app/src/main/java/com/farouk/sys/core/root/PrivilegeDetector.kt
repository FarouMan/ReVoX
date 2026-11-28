package com.farouk.sys.core.root

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.farouk.sys.core.model.PrivilegeMode
import com.farouk.sys.data.local.prefs.BackupPreferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

data class DevicePrivilegeSnapshot(
    val suBinaryFound: Boolean,
    val rootGranted: Boolean,
    val hasWriteSettings: Boolean,
    val hasWriteSecureSettings: Boolean,
    val isDefaultSmsApp: Boolean,
    val canInstallPackages: Boolean,
    val effectiveMode: PrivilegeMode
)

@Singleton
class PrivilegeDetector @Inject constructor(
    @ApplicationContext private val context: Context,
    private val rootShell: RootShellExecutor,
    private val prefs: BackupPreferencesDataStore
) {
    suspend fun detect(forceRefreshRoot: Boolean = false): DevicePrivilegeSnapshot {
        val suBinary = rootShell.hasSuBinary()
        val preferRoot = prefs.preferences.first().preferRootWhenAvailable
        val rootGranted = if (preferRoot && (suBinary || forceRefreshRoot)) {
            rootShell.isRootGranted()
        } else {
            false
        }

        val writeSettings = Settings.System.canWrite(context)
        val writeSecure = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_SECURE_SETTINGS
        ) == PackageManager.PERMISSION_GRANTED

        val isDefaultSms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = context.getSystemService(RoleManager::class.java)
            rm?.isRoleHeld(RoleManager.ROLE_SMS) == true
        } else {
            Telephony.Sms.getDefaultSmsPackage(context) == context.packageName
        }

        val canInstall = context.packageManager.canRequestPackageInstalls()

        val mode = when {
            rootGranted -> PrivilegeMode.ROOT_SU
            writeSecure -> PrivilegeMode.ADB_ELEVATED
            else -> PrivilegeMode.STANDARD
        }

        return DevicePrivilegeSnapshot(
            suBinaryFound = suBinary,
            rootGranted = rootGranted,
            hasWriteSettings = writeSettings,
            hasWriteSecureSettings = writeSecure,
            isDefaultSmsApp = isDefaultSms,
            canInstallPackages = canInstall,
            effectiveMode = mode
        )
    }

    fun hasPermissions(permissions: List<String>): List<String> =
        permissions.filter { perm ->
            ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
        }
}
