package com.mobilehost.app.feature.projects

import com.mobilehost.app.core.database.AppSettingEntity
import com.mobilehost.app.core.database.SettingsDao
import com.mobilehost.app.core.gateway.MiniJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Per-project environment variables (Phase 7), persisted in the
 * app_settings key-value table — the GatewaySettings/RuntimeSettings
 * pattern, so no Room schema change. Each project's variables live
 * under one key, `project.env.<projectId>`, as a JSON object encoded
 * with [MiniJson].
 *
 * Values are configuration, not credentials of MobileHost itself;
 * the UI masks them in lists and reveals a value only while its row
 * is being edited. [envFor] serves the synchronous readers
 * (ServerManager's start path) from an in-memory cache kept current
 * by observing the settings table, exactly like RuntimeManager's
 * snapshot cache.
 */
@Singleton
class ProjectEnvSettings @Inject constructor(
    private val settingsDao: SettingsDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cache = ConcurrentHashMap<String, Map<String, String>>()

    init {
        scope.launch {
            settingsDao.observeAll().collect { rows ->
                val decoded = decodeAll(rows)
                cache.clear()
                cache.putAll(decoded)
            }
        }
    }

    /** The project's variables as last decoded from the settings table. */
    fun envFor(projectId: String): Map<String, String> = cache[projectId] ?: emptyMap()

    /** Live stream of one project's variables, for the details screen. */
    fun observeEnv(projectId: String): Flow<Map<String, String>> =
        settingsDao.observeAll().map { rows -> decode(rows, projectId) }

    suspend fun setVariable(projectId: String, name: String, value: String) {
        val updated = currentStored(projectId) + (name to value)
        settingsDao.put(AppSettingEntity(key(projectId), MiniJson.stringify(updated)))
    }

    suspend fun removeVariable(projectId: String, name: String) {
        val updated = currentStored(projectId) - name
        if (updated.isEmpty()) {
            settingsDao.delete(key(projectId))
        } else {
            settingsDao.put(AppSettingEntity(key(projectId), MiniJson.stringify(updated)))
        }
    }

    /** Reads the stored map straight from the DAO (never the lagging cache). */
    private suspend fun currentStored(projectId: String): Map<String, String> {
        val raw = settingsDao.get(key(projectId)) ?: return emptyMap()
        return decodeValue(raw)
    }

    companion object {
        const val KEY_PREFIX = "project.env."
        fun key(projectId: String) = KEY_PREFIX + projectId

        fun decodeValue(raw: String): Map<String, String> {
            val parsed = runCatching { MiniJson.parse(raw) }.getOrNull() as? Map<*, *>
                ?: return emptyMap()
            return parsed.entries.mapNotNull { (k, v) ->
                val name = k as? String ?: return@mapNotNull null
                val value = v as? String ?: return@mapNotNull null
                name to value
            }.toMap()
        }

        fun decode(rows: List<AppSettingEntity>, projectId: String): Map<String, String> =
            rows.firstOrNull { it.key == key(projectId) }
                ?.let { decodeValue(it.value) }
                ?: emptyMap()

        fun decodeAll(rows: List<AppSettingEntity>): Map<String, Map<String, String>> =
            rows.mapNotNull { row ->
                if (!row.key.startsWith(KEY_PREFIX)) return@mapNotNull null
                row.key.removePrefix(KEY_PREFIX) to decodeValue(row.value)
            }.toMap()
    }
}
