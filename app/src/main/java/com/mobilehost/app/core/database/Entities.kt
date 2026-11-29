package com.mobilehost.app.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.mobilehost.app.core.common.ProjectStatus
import com.mobilehost.app.core.common.ProjectType

/** MobileHost's own metadata. Hosted application databases are separate files. */

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: ProjectType,
    /** Path relative to the app-private projects root. */
    val rootRelativePath: String,
    val documentRoot: String = "public",
    val runtimeId: String? = null,
    val internalPort: Int,
    val status: ProjectStatus = ProjectStatus.STOPPED,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

@Entity(
    tableName = "domains",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId"), Index(value = ["hostname"], unique = true)]
)
data class DomainEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val hostname: String,
    val providerId: String? = null,
    /** PENDING, VERIFIED, FAILED — never VERIFIED before a real check passes. */
    val verificationStatus: String = "PENDING",
    val tlsStatus: String = "UNKNOWN"
)

@Entity(tableName = "runtime_installs")
data class RuntimeInstallEntity(
    @PrimaryKey val id: String,
    /** STATIC, PHP, NODE, PYTHON, MARIADB */
    val type: String,
    val version: String? = null,
    val abi: String,
    val installRelativePath: String? = null,
    /** UNVERIFIED until the runtime's acceptance test passes on-device. */
    val integrityStatus: String = "UNVERIFIED"
)

@Entity(
    tableName = "managed_processes",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("projectId")]
)
data class ManagedProcessEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val runtimeId: String? = null,
    val pid: Int? = null,
    val state: String,
    val startedAtMillis: Long? = null,
    val exitCode: Int? = null
)

@Entity(tableName = "database_records")
data class DatabaseRecordEntity(
    @PrimaryKey val id: String,
    val projectId: String? = null,
    /** SQLITE or MARIADB (evaluation only). */
    val engine: String,
    val relativePath: String,
    val createdAtMillis: Long
)

@Entity(tableName = "gateway_connections")
data class GatewayConnectionEntity(
    @PrimaryKey val id: String,
    /** AUTOMATIC or MANUAL */
    val providerType: String,
    val state: String,
    val endpoint: String? = null,
    val lastConnectedAtMillis: Long? = null
)

@Entity(tableName = "backup_records")
data class BackupRecordEntity(
    @PrimaryKey val id: String,
    val projectId: String? = null,
    val destinationDescription: String,
    val sha256: String? = null,
    /** CREATED only after the archive passes integrity verification. */
    val status: String,
    val createdAtMillis: Long
)

@Entity(tableName = "resource_metrics", indices = [Index("timestampMillis")])
data class ResourceMetricEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMillis: Long,
    val cpuPercent: Float? = null,
    val memoryUsedBytes: Long? = null,
    val storageFreeBytes: Long? = null,
    val networkInBytes: Long? = null,
    val networkOutBytes: Long? = null
)

@Entity(tableName = "audit_events", indices = [Index("timestampMillis")])
data class AuditEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val action: String,
    val targetId: String? = null,
    val timestampMillis: Long,
    val result: String
)

@Entity(tableName = "app_settings")
data class AppSettingEntity(
    @PrimaryKey val key: String,
    val value: String
)
