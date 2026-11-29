package com.mobilehost.app.runtime

import com.mobilehost.app.core.common.ProjectType
import com.mobilehost.app.core.database.AppSettingEntity
import com.mobilehost.app.core.database.SettingsDao
import com.mobilehost.app.core.gateway.MiniJson

/** Runtime identifiers, exactly as used in .mhpack manifests. */
object RuntimeIds {
    const val PHP = "php"
    const val NODE = "node"
    const val PYTHON = "python"

    val ALL: List<String> = listOf(PHP, NODE, PYTHON)

    fun displayName(id: String): String = when (id) {
        PHP -> "PHP"
        NODE -> "Node.js"
        PYTHON -> "Python"
        else -> id
    }

    /** The runtime a project type needs, or null for static projects. */
    fun forProjectType(type: ProjectType): String? = when (type) {
        ProjectType.STATIC -> null
        ProjectType.PHP -> PHP
        ProjectType.NODE -> NODE
        ProjectType.PYTHON -> PYTHON
    }
}

/**
 * The honest lifecycle of one runtime. VERIFIED is reachable only
 * from a real verification run whose process exited 0 — nothing in
 * the app sets it any other way.
 */
enum class RuntimeVerificationStatus {
    NOT_INSTALLED,
    INSTALLED_UNVERIFIED,
    VERIFIED,
    FAILED
}

/** Everything the app knows about one runtime, decoded from app_settings. */
data class RuntimeSnapshot(
    val id: String,
    val status: RuntimeVerificationStatus = RuntimeVerificationStatus.NOT_INSTALLED,
    val version: String? = null,
    val entry: String? = null,
    val verifyArgs: List<String> = listOf("--version"),
    /** Last verification output (success) or the real error (failure). */
    val detail: String? = null
) {
    val isInstalled: Boolean get() = status != RuntimeVerificationStatus.NOT_INSTALLED
}

/**
 * Persists runtime install state in the app_settings key-value table
 * (the GatewaySettings pattern — schema v1, no migration). Keys are
 * `runtime.<id>.<field>`; no secrets are involved, so values are
 * plain settings.
 */
object RuntimeSettings {

    private const val PREFIX = "runtime."
    private const val FIELD_VERSION = "version"
    private const val FIELD_STATUS = "status"
    private const val FIELD_ENTRY = "entry"
    private const val FIELD_VERIFY_ARGS = "verify_args"
    private const val FIELD_DETAIL = "detail"
    private const val MAX_DETAIL_CHARS = 2048

    private fun key(id: String, field: String) = "$PREFIX$id.$field"

    suspend fun saveInstall(dao: SettingsDao, manifest: RuntimeManifest) {
        dao.put(AppSettingEntity(key(manifest.id, FIELD_VERSION), manifest.version))
        dao.put(AppSettingEntity(key(manifest.id, FIELD_ENTRY), manifest.entry))
        dao.put(
            AppSettingEntity(
                key(manifest.id, FIELD_VERIFY_ARGS),
                MiniJson.stringify(manifest.verifyArgs)
            )
        )
        dao.put(
            AppSettingEntity(
                key(manifest.id, FIELD_STATUS),
                RuntimeVerificationStatus.INSTALLED_UNVERIFIED.name
            )
        )
        dao.delete(key(manifest.id, FIELD_DETAIL))
    }

    suspend fun saveVerification(
        dao: SettingsDao,
        id: String,
        status: RuntimeVerificationStatus,
        detail: String?
    ) {
        require(
            status == RuntimeVerificationStatus.VERIFIED ||
                status == RuntimeVerificationStatus.FAILED
        ) { "saveVerification only records a real run's outcome" }
        dao.put(AppSettingEntity(key(id, FIELD_STATUS), status.name))
        if (detail.isNullOrBlank()) {
            dao.delete(key(id, FIELD_DETAIL))
        } else {
            dao.put(AppSettingEntity(key(id, FIELD_DETAIL), detail.take(MAX_DETAIL_CHARS)))
        }
    }

    suspend fun clear(dao: SettingsDao, id: String) {
        listOf(FIELD_VERSION, FIELD_STATUS, FIELD_ENTRY, FIELD_VERIFY_ARGS, FIELD_DETAIL)
            .forEach { dao.delete(key(id, it)) }
    }

    /** Decodes runtime snapshots from a full app_settings snapshot. */
    fun decode(rows: List<AppSettingEntity>): Map<String, RuntimeSnapshot> {
        val byId = mutableMapOf<String, MutableMap<String, String>>()
        for (row in rows) {
            if (!row.key.startsWith(PREFIX)) continue
            val rest = row.key.removePrefix(PREFIX)
            val id = rest.substringBefore('.')
            val field = rest.substringAfter('.', "")
            if (id !in RuntimeIds.ALL || field.isEmpty()) continue
            byId.getOrPut(id) { mutableMapOf() }[field] = row.value
        }
        return RuntimeIds.ALL.associateWith { id ->
            val fields = byId[id].orEmpty()
            RuntimeSnapshot(
                id = id,
                status = fields[FIELD_STATUS]
                    ?.let { raw ->
                        RuntimeVerificationStatus.entries.firstOrNull { it.name == raw }
                    }
                    ?: RuntimeVerificationStatus.NOT_INSTALLED,
                version = fields[FIELD_VERSION]?.takeIf { it.isNotBlank() },
                entry = fields[FIELD_ENTRY]?.takeIf { it.isNotBlank() },
                verifyArgs = fields[FIELD_VERIFY_ARGS]
                    ?.let { raw ->
                        runCatching {
                            (MiniJson.parse(raw) as? List<*>)?.filterIsInstance<String>()
                        }.getOrNull()
                    }
                    ?.takeIf { it.isNotEmpty() }
                    ?: listOf("--version"),
                detail = fields[FIELD_DETAIL]?.takeIf { it.isNotBlank() }
            )
        }
    }
}
