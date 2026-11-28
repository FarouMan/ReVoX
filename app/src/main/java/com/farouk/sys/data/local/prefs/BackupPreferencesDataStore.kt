package com.farouk.sys.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.farouk.sys.core.model.AppLanguage
import com.farouk.sys.core.model.DestinationType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.backupDataStore: DataStore<Preferences> by preferencesDataStore(name = "backup6_prefs")

data class BackupPreferences(
    val scheduleEnabled: Boolean = false,
    val scheduleIntervalHours: Long = 24L,
    val requireWifi: Boolean = true,
    val requireCharging: Boolean = true,
    val destinationType: DestinationType = DestinationType.LOCAL_SAF,
    val safTreeUri: String? = null,
    val safTreeLabel: String = "Interne / Downloads",
    val usbTreeUri: String? = null,
    val usbTreeLabel: String = "Carte SD / USB OTG",
    val driveAccountEmail: String? = null,
    val driveAccessToken: String? = null,
    val encryptByDefault: Boolean = true,
    val preferRootWhenAvailable: Boolean = true,
    val includeRootAppData: Boolean = true,
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val wrappedKeystorePassphraseBase64: String? = null,
    val wrappedKeystoreIvBase64: String? = null
)

@Singleton
class BackupPreferencesDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        val SCHEDULE_ENABLED = booleanPreferencesKey("schedule_enabled")
        val SCHEDULE_INTERVAL_HOURS = longPreferencesKey("schedule_interval_hours")
        val REQUIRE_WIFI = booleanPreferencesKey("require_wifi")
        val REQUIRE_CHARGING = booleanPreferencesKey("require_charging")
        val DESTINATION_TYPE = stringPreferencesKey("destination_type")
        val SAF_TREE_URI = stringPreferencesKey("saf_tree_uri")
        val SAF_TREE_LABEL = stringPreferencesKey("saf_tree_label")
        val USB_TREE_URI = stringPreferencesKey("usb_tree_uri")
        val USB_TREE_LABEL = stringPreferencesKey("usb_tree_label")
        val DRIVE_EMAIL = stringPreferencesKey("drive_email")
        val DRIVE_TOKEN = stringPreferencesKey("drive_token")
        val ENCRYPT_BY_DEFAULT = booleanPreferencesKey("encrypt_by_default")
        val PREFER_ROOT = booleanPreferencesKey("prefer_root")
        val INCLUDE_ROOT_APP_DATA = booleanPreferencesKey("include_root_app_data")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val WRAPPED_PASS = stringPreferencesKey("wrapped_pass")
        val WRAPPED_PASS_IV = stringPreferencesKey("wrapped_pass_iv")
    }

    val preferences: Flow<BackupPreferences> = context.backupDataStore.data.map { p ->
        BackupPreferences(
            scheduleEnabled = p[Keys.SCHEDULE_ENABLED] ?: false,
            scheduleIntervalHours = p[Keys.SCHEDULE_INTERVAL_HOURS] ?: 24L,
            requireWifi = p[Keys.REQUIRE_WIFI] ?: true,
            requireCharging = p[Keys.REQUIRE_CHARGING] ?: true,
            destinationType = p[Keys.DESTINATION_TYPE]?.let { runCatching { DestinationType.valueOf(it) }.getOrNull() }
                ?: DestinationType.LOCAL_SAF,
            safTreeUri = p[Keys.SAF_TREE_URI],
            safTreeLabel = p[Keys.SAF_TREE_LABEL] ?: "SAF Local",
            usbTreeUri = p[Keys.USB_TREE_URI],
            usbTreeLabel = p[Keys.USB_TREE_LABEL] ?: "Carte SD / USB",
            driveAccountEmail = p[Keys.DRIVE_EMAIL],
            driveAccessToken = p[Keys.DRIVE_TOKEN],
            encryptByDefault = p[Keys.ENCRYPT_BY_DEFAULT] ?: true,
            preferRootWhenAvailable = p[Keys.PREFER_ROOT] ?: true,
            includeRootAppData = p[Keys.INCLUDE_ROOT_APP_DATA] ?: true,
            appLanguage = p[Keys.APP_LANGUAGE]?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() }
                ?: AppLanguage.SYSTEM,
            wrappedKeystorePassphraseBase64 = p[Keys.WRAPPED_PASS],
            wrappedKeystoreIvBase64 = p[Keys.WRAPPED_PASS_IV]
        )
    }

    suspend fun updateSchedule(enabled: Boolean, intervalHours: Long, wifi: Boolean, charging: Boolean) {
        context.backupDataStore.edit { p ->
            p[Keys.SCHEDULE_ENABLED] = enabled
            p[Keys.SCHEDULE_INTERVAL_HOURS] = intervalHours
            p[Keys.REQUIRE_WIFI] = wifi
            p[Keys.REQUIRE_CHARGING] = charging
        }
    }

    suspend fun setDestinationType(type: DestinationType) {
        context.backupDataStore.edit { it[Keys.DESTINATION_TYPE] = type.name }
    }

    suspend fun setSafLocalUri(uri: String, label: String) {
        context.backupDataStore.edit {
            it[Keys.SAF_TREE_URI] = uri
            it[Keys.SAF_TREE_LABEL] = label
        }
    }

    suspend fun setUsbSdUri(uri: String, label: String) {
        context.backupDataStore.edit {
            it[Keys.USB_TREE_URI] = uri
            it[Keys.USB_TREE_LABEL] = label
        }
    }

    suspend fun setDriveCredentials(email: String?, token: String?) {
        context.backupDataStore.edit {
            if (email != null) it[Keys.DRIVE_EMAIL] = email else it.remove(Keys.DRIVE_EMAIL)
            if (token != null) it[Keys.DRIVE_TOKEN] = token else it.remove(Keys.DRIVE_TOKEN)
        }
    }

    suspend fun setSecurityPrefs(encryptByDefault: Boolean, preferRoot: Boolean, includeRootAppData: Boolean) {
        context.backupDataStore.edit {
            it[Keys.ENCRYPT_BY_DEFAULT] = encryptByDefault
            it[Keys.PREFER_ROOT] = preferRoot
            it[Keys.INCLUDE_ROOT_APP_DATA] = includeRootAppData
        }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.backupDataStore.edit { it[Keys.APP_LANGUAGE] = language.name }
    }

    suspend fun setWrappedPassphrase(cipherBase64: String?, ivBase64: String?) {
        context.backupDataStore.edit {
            if (cipherBase64 != null && ivBase64 != null) {
                it[Keys.WRAPPED_PASS] = cipherBase64
                it[Keys.WRAPPED_PASS_IV] = ivBase64
            } else {
                it.remove(Keys.WRAPPED_PASS)
                it.remove(Keys.WRAPPED_PASS_IV)
            }
        }
    }
}
