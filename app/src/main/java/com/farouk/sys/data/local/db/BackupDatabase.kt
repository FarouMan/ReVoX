package com.farouk.sys.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.farouk.sys.core.model.BackupModuleType
import com.farouk.sys.core.model.DestinationType
import com.farouk.sys.core.model.SnapshotStatus

class BackupTypeConverters {
    @TypeConverter fun fromModuleType(value: BackupModuleType): String = value.name
    @TypeConverter fun toModuleType(value: String): BackupModuleType = BackupModuleType.valueOf(value)

    @TypeConverter fun fromDestinationType(value: DestinationType): String = value.name
    @TypeConverter fun toDestinationType(value: String): DestinationType = DestinationType.valueOf(value)

    @TypeConverter fun fromSnapshotStatus(value: SnapshotStatus): String = value.name
    @TypeConverter fun toSnapshotStatus(value: String): SnapshotStatus = SnapshotStatus.valueOf(value)
}

@Database(
    entities = [
        BackupRunEntity::class,
        ModuleSnapshotEntity::class,
        MediaHashEntity::class,
        RestoreCheckpointEntity::class
    ],
    version = 1,
    exportSchema = false
)
@TypeConverters(BackupTypeConverters::class)
abstract class BackupDatabase : RoomDatabase() {
    abstract fun backupDao(): BackupDao
}
