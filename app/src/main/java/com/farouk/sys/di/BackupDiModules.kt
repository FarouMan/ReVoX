package com.farouk.sys.di

import android.content.Context
import androidx.room.Room
import com.farouk.sys.core.contract.BackupModule
import com.farouk.sys.core.model.BackupModuleType
import com.farouk.sys.core.model.DestinationType
import com.farouk.sys.data.destination.BackupDestination
import com.farouk.sys.data.destination.GoogleDriveDestination
import com.farouk.sys.data.destination.SafStorageDestination
import com.farouk.sys.data.local.db.BackupDao
import com.farouk.sys.data.local.db.BackupDatabase
import com.farouk.sys.data.local.prefs.BackupPreferencesDataStore
import com.farouk.sys.modules.apps.AppsBackupModule
import com.farouk.sys.modules.calllog.CallLogBackupModule
import com.farouk.sys.modules.contacts.ContactsBackupModule
import com.farouk.sys.modules.media.MediaBackupModule
import com.farouk.sys.modules.settings.SettingsBackupModule
import com.farouk.sys.modules.sms.SmsBackupModule
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object BackupDiModules {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): BackupDatabase =
        Room.databaseBuilder(context, BackupDatabase::class.java, "backup6.db")
            .fallbackToDestructiveMigration(dropAllTables = false)
            .build()

    @Provides
    fun provideBackupDao(db: BackupDatabase): BackupDao = db.backupDao()

    @Provides
    @Singleton
    fun provideModuleMap(
        media: MediaBackupModule,
        apps: AppsBackupModule,
        callLog: CallLogBackupModule,
        contacts: ContactsBackupModule,
        settings: SettingsBackupModule,
        sms: SmsBackupModule
    ): Map<BackupModuleType, BackupModule> = linkedMapOf(
        BackupModuleType.MEDIA to media,
        BackupModuleType.APPS to apps,
        BackupModuleType.CALL_LOG to callLog,
        BackupModuleType.CONTACTS to contacts,
        BackupModuleType.SETTINGS to settings,
        BackupModuleType.SMS to sms
    )

    @Provides
    @Singleton
    fun provideDestinations(
        @ApplicationContext context: Context,
        prefs: BackupPreferencesDataStore,
        googleDrive: GoogleDriveDestination
    ): Map<DestinationType, BackupDestination> = linkedMapOf(
        DestinationType.LOCAL_SAF to SafStorageDestination(context, prefs, DestinationType.LOCAL_SAF),
        DestinationType.USB_SD_SAF to SafStorageDestination(context, prefs, DestinationType.USB_SD_SAF),
        DestinationType.GOOGLE_DRIVE to googleDrive
    )
}
