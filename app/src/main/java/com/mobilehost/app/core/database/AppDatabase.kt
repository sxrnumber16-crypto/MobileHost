package com.mobilehost.app.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.mobilehost.app.core.common.ProjectStatus
import com.mobilehost.app.core.common.ProjectType

class Converters {
    @TypeConverter
    fun projectTypeToString(type: ProjectType): String = type.name

    @TypeConverter
    fun stringToProjectType(value: String): ProjectType = ProjectType.valueOf(value)

    @TypeConverter
    fun projectStatusToString(status: ProjectStatus): String = status.name

    @TypeConverter
    fun stringToProjectStatus(value: String): ProjectStatus = ProjectStatus.valueOf(value)
}

@Database(
    entities = [
        ProjectEntity::class,
        DomainEntity::class,
        RuntimeInstallEntity::class,
        ManagedProcessEntity::class,
        DatabaseRecordEntity::class,
        GatewayConnectionEntity::class,
        BackupRecordEntity::class,
        ResourceMetricEntity::class,
        AuditEventEntity::class,
        AppSettingEntity::class
    ],
    version = 1,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun domainDao(): DomainDao
    abstract fun runtimeInstallDao(): RuntimeInstallDao
    abstract fun gatewayDao(): GatewayDao
    abstract fun backupDao(): BackupDao
    abstract fun auditDao(): AuditDao
    abstract fun metricDao(): MetricDao
    abstract fun databaseRecordDao(): DatabaseRecordDao

    /** The app_settings table has existed since schema v1; this accessor is schema-neutral. */
    abstract fun settingsDao(): SettingsDao
}
