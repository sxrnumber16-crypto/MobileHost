package com.mobilehost.app.hosting

import com.mobilehost.app.core.database.ProjectEntity
import com.mobilehost.app.core.logging.AppLogger
import com.mobilehost.app.core.server.StaticFileServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the live [StaticFileServer] instances, one per running project.
 * A project is only reported as running after its socket is really
 * bound and accepting — start failures surface as [Result.failure] and
 * the caller records the project as ERROR, never RUNNING.
 */
@Singleton
class ServerManager @Inject constructor(
    private val logger: AppLogger
) {
    private val servers = ConcurrentHashMap<String, StaticFileServer>()
    private val ports = ConcurrentHashMap<String, Int>()

    private val _running = MutableStateFlow<Map<String, Int>>(emptyMap())
    /** projectId → bound port, for every server that is actually up. */
    val running: StateFlow<Map<String, Int>> = _running.asStateFlow()

    fun isRunning(projectId: String): Boolean = servers.containsKey(projectId)

    fun runningCount(): Int = servers.size

    fun start(project: ProjectEntity, documentRoot: File): Result<Int> {
        if (servers.containsKey(project.id)) {
            return Result.success(project.internalPort)
        }
        val server = StaticFileServer(
            port = project.internalPort,
            documentRoot = documentRoot,
            onAccessLog = { message -> logger.i("HTTP/${project.name}", message) }
        )
        return try {
            server.start()
            servers[project.id] = server
            ports[project.id] = project.internalPort
            publish()
            logger.i(TAG, "Serving '${project.name}' on port ${project.internalPort} from ${documentRoot.path}")
            Result.success(project.internalPort)
        } catch (e: Exception) {
            logger.e(TAG, "Failed to start '${project.name}' on port ${project.internalPort}: ${e.message}")
            Result.failure(e)
        }
    }

    fun stop(projectId: String) {
        val server = servers.remove(projectId) ?: return
        ports.remove(projectId)
        server.stop()
        publish()
        logger.i(TAG, "Stopped server for project $projectId")
    }

    fun stopAll() {
        val all = servers.values.toList()
        servers.clear()
        ports.clear()
        all.forEach { it.stop() }
        publish()
    }

    private fun publish() {
        _running.value = ports.toMap()
    }

    companion object {
        private const val TAG = "ServerManager"
    }
}
