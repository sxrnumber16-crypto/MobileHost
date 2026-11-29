package com.mobilehost.app.core.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :id")
    fun observeById(id: String): Flow<ProjectEntity?>

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun getById(id: String): ProjectEntity?

    @Query("SELECT * FROM projects ORDER BY createdAtMillis DESC")
    suspend fun getAll(): List<ProjectEntity>

    @Query("SELECT COUNT(*) FROM projects")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM projects WHERE status = 'RUNNING'")
    fun observeRunningCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(project: ProjectEntity)

    @Update
    suspend fun update(project: ProjectEntity)

    @Delete
    suspend fun delete(project: ProjectEntity)
}

@Dao
interface DomainDao {
    @Query("SELECT * FROM domains ORDER BY hostname ASC")
    fun observeAll(): Flow<List<DomainEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(domain: DomainEntity)

    @Delete
    suspend fun delete(domain: DomainEntity)
}

@Dao
interface RuntimeInstallDao {
    @Query("SELECT * FROM runtime_installs ORDER BY type ASC")
    fun observeAll(): Flow<List<RuntimeInstallEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(install: RuntimeInstallEntity)
}

@Dao
interface GatewayDao {
    @Query("SELECT * FROM gateway_connections ORDER BY id ASC")
    fun observeAll(): Flow<List<GatewayConnectionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(connection: GatewayConnectionEntity)

    @Delete
    suspend fun delete(connection: GatewayConnectionEntity)
}

@Dao
interface BackupDao {
    @Query("SELECT * FROM backup_records ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<BackupRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(record: BackupRecordEntity)
}

@Dao
interface AuditDao {
    @Query("SELECT * FROM audit_events ORDER BY timestampMillis DESC LIMIT :limit")
    fun observeRecent(limit: Int = 100): Flow<List<AuditEventEntity>>

    @Insert
    suspend fun insert(event: AuditEventEntity)
}

@Dao
interface MetricDao {
    @Insert
    suspend fun insert(metric: ResourceMetricEntity)

    @Query("SELECT * FROM resource_metrics ORDER BY timestampMillis DESC LIMIT :limit")
    fun observeRecent(limit: Int = 120): Flow<List<ResourceMetricEntity>>

    @Query("DELETE FROM resource_metrics WHERE timestampMillis < :cutoffMillis")
    suspend fun pruneOlderThan(cutoffMillis: Long)
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM app_settings ORDER BY key ASC")
    fun observeAll(): Flow<List<AppSettingEntity>>

    @Query("SELECT value FROM app_settings WHERE key = :key")
    suspend fun get(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(setting: AppSettingEntity)

    @Query("DELETE FROM app_settings WHERE key = :key")
    suspend fun delete(key: String)
}

@Dao
interface DatabaseRecordDao {
    @Query("SELECT * FROM database_records ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<DatabaseRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(record: DatabaseRecordEntity)

    @Delete
    suspend fun delete(record: DatabaseRecordEntity)
}
