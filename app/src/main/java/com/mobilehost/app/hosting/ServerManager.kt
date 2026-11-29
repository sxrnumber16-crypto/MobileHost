package com.mobilehost.app.hosting

import com.mobilehost.app.core.database.ProjectEntity
import com.mobilehost.app.core.logging.AppLogger
import com.mobilehost.app.core.server.RestartPolicy
import com.mobilehost.app.core.server.StaticFileServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the live [StaticFileServer] instances, one per running project.
 * A project is only reported as running after its socket is really
 * bound and accepting — start failures surface as [Result.failure] and
 * the caller records the project as ERROR, never RUNNING.
 *
 * Phase 3 adds process supervision: while at least one server is up, a
 * watchdog checks every [WATCHDOG_INTERVAL_MILLIS] whether each server
 * is really alive (socket open + accept thread alive). A dead server
 * is restarted under a bounded [RestartPolicy] — at most 3 automatic
 * restarts with 2s/5s/15s backoff. When the policy is exhausted the
 * project is left stopped and [onRestartExhausted] fires so
 * HostingService can mark it ERROR, exactly like a failed manual
 * start. A manual start resets the project's restart budget; a manual
 * stop removes it from supervision entirely.
 */
@Singleton
class ServerManager @Inject constructor(
    private val logger: AppLogger
) {
    /** What a restart needs to rebuild a project's server. */
    private data class ServerContext(
        val project: ProjectEntity,
        val documentRoot: File
    )

    /** Live numbers for one running server, for the UI. */
    data class ServerStats(
        val uptimeMillis: Long,
        val requestCount: Long,
        val restartCount: Int
    )

    private val servers = ConcurrentHashMap<String, StaticFileServer>()
    private val ports = ConcurrentHashMap<String, Int>()
    private val contexts = ConcurrentHashMap<String, ServerContext>()
    private val policies = ConcurrentHashMap<String, RestartPolicy>()
    /** Projects whose last restart attempt failed; retried next tick. */
    private val pendingRetry = ConcurrentHashMap.newKeySet<String>()
    /** Projects with a backoff/restart coroutine currently in flight. */
    private val restartsInFlight = ConcurrentHashMap.newKeySet<String>()

    private val watchdogScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var watchdogJob: Job? = null

    /**
     * Set by HostingService. Invoked on a background thread when a
     * project's restart policy is exhausted, so the service can sync
     * the project's Room status to ERROR.
     */
    @Volatile var onRestartExhausted: ((String) -> Unit)? = null

    private val _running = MutableStateFlow<Map<String, Int>>(emptyMap())
    /** projectId → bound port, for every server that is actually up. */
    val running: StateFlow<Map<String, Int>> = _running.asStateFlow()

    fun isRunning(projectId: String): Boolean = servers.containsKey(projectId)

    fun runningCount(): Int = servers.size

    /** Real uptime / requests / auto-restarts for a running project. */
    fun stats(projectId: String): ServerStats? {
        val server = servers[projectId] ?: return null
        val started = server.startedAtMillis
        return ServerStats(
            uptimeMillis = if (started > 0L) {
                (System.currentTimeMillis() - started).coerceAtLeast(0L)
            } else {
                0L
            },
            requestCount = server.requestCount,
            restartCount = policies[projectId]?.restartsUsed ?: 0
        )
    }

    fun start(project: ProjectEntity, documentRoot: File): Result<Int> {
        if (servers.containsKey(project.id)) {
            return Result.success(project.internalPort)
        }
        val server = newServer(project, documentRoot)
        return try {
            server.start()
            servers[project.id] = server
            ports[project.id] = project.internalPort
            contexts[project.id] = ServerContext(project, documentRoot)
            // A manual start earns a fresh automatic-restart budget.
            policies[project.id] = RestartPolicy()
            pendingRetry.remove(project.id)
            publish()
            ensureWatchdog()
            logger.i(TAG, "Serving '${project.name}' on port ${project.internalPort} from ${documentRoot.path}")
            Result.success(project.internalPort)
        } catch (e: Exception) {
            logger.e(TAG, "Failed to start '${project.name}' on port ${project.internalPort}: ${e.message}")
            Result.failure(e)
        }
    }

    fun stop(projectId: String) {
        // Remove supervision first: a backoff already in flight must
        // not resurrect a server the user just stopped.
        contexts.remove(projectId)
        policies.remove(projectId)
        pendingRetry.remove(projectId)
        val server = servers.remove(projectId)
        ports.remove(projectId)
        if (server != null) {
            server.stop()
            publish()
            logger.i(TAG, "Stopped server for project $projectId")
        }
        stopWatchdogIfIdle()
    }

    fun stopAll() {
        val all = servers.values.toList()
        servers.clear()
        ports.clear()
        contexts.clear()
        policies.clear()
        pendingRetry.clear()
        all.forEach { it.stop() }
        publish()
        watchdogJob?.cancel()
        watchdogJob = null
    }

    private fun newServer(project: ProjectEntity, documentRoot: File): StaticFileServer =
        StaticFileServer(
            port = project.internalPort,
            documentRoot = documentRoot,
            onAccessLog = { message -> logger.i("HTTP/${project.name}", message) }
        )

    // ---- Supervision (Phase 3) ----

    @Synchronized
    private fun ensureWatchdog() {
        if (watchdogJob?.isActive == true) return
        watchdogJob = watchdogScope.launch {
            while (isActive) {
                delay(WATCHDOG_INTERVAL_MILLIS)
                supervise()
                if (servers.isEmpty() && pendingRetry.isEmpty()) break
            }
        }
    }

    @Synchronized
    private fun stopWatchdogIfIdle() {
        if (servers.isEmpty() && pendingRetry.isEmpty()) {
            watchdogJob?.cancel()
            watchdogJob = null
        }
    }

    /** One watchdog pass: retry failed restarts, detect dead servers. */
    private fun supervise() {
        for (projectId in pendingRetry.toList()) {
            pendingRetry.remove(projectId)
            scheduleRestart(projectId)
        }
        for ((projectId, server) in servers.entries.toList()) {
            if (!server.isAlive()) {
                servers.remove(projectId)
                ports.remove(projectId)
                server.stop()
                publish()
                logger.w(TAG, "Server for project $projectId died unexpectedly; supervision taking over")
                scheduleRestart(projectId)
            }
        }
    }

    /**
     * Consumes one step of the project's [RestartPolicy] and, after
     * the policy's backoff, tries to serve the project again. A failed
     * attempt is retried on the next watchdog pass (consuming the next
     * policy step); exhaustion leaves the project stopped and reports
     * through [onRestartExhausted].
     */
    private fun scheduleRestart(projectId: String) {
        val context = contexts[projectId] ?: return
        if (!restartsInFlight.add(projectId)) return
        val policy = policies.getOrPut(projectId) { RestartPolicy() }
        val delayMillis = policy.nextRestartDelayMillis()
        if (delayMillis == null) {
            restartsInFlight.remove(projectId)
            contexts.remove(projectId)
            policies.remove(projectId)
            logger.e(
                TAG,
                "Restart policy exhausted for '${context.project.name}' after " +
                    "${RestartPolicy.MAX_RESTARTS} attempts; leaving it stopped"
            )
            onRestartExhausted?.invoke(projectId)
            stopWatchdogIfIdle()
            return
        }
        val attempt = policy.restartsUsed
        logger.w(TAG, "Restart attempt $attempt for '${context.project.name}' in ${delayMillis}ms")
        watchdogScope.launch {
            try {
                delay(delayMillis)
                // Bail out if the user stopped the project — or started
                // it manually, which installs a fresh context/policy —
                // while the backoff was running.
                if (contexts[projectId] !== context || policies[projectId] !== policy) {
                    return@launch
                }
                if (servers.containsKey(projectId)) return@launch
                val fresh = newServer(context.project, context.documentRoot)
                try {
                    fresh.start()
                    servers[projectId] = fresh
                    ports[projectId] = context.project.internalPort
                    publish()
                    logger.i(
                        TAG,
                        "Restart attempt $attempt for '${context.project.name}' succeeded; " +
                            "serving again on port ${context.project.internalPort}"
                    )
                } catch (e: Exception) {
                    logger.e(TAG, "Restart attempt $attempt for '${context.project.name}' failed: ${e.message}")
                    pendingRetry.add(projectId)
                }
            } finally {
                restartsInFlight.remove(projectId)
            }
        }
    }

    private fun publish() {
        _running.value = ports.toMap()
    }

    companion object {
        private const val TAG = "ServerManager"
        private const val WATCHDOG_INTERVAL_MILLIS = 15_000L
    }
}
