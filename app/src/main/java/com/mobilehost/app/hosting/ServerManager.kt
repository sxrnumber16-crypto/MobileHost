package com.mobilehost.app.hosting

import com.mobilehost.app.core.common.ProjectType
import com.mobilehost.app.core.common.PathSecurity
import com.mobilehost.app.core.database.ProjectEntity
import com.mobilehost.app.core.gateway.MiniJson
import com.mobilehost.app.core.logging.AppLogger
import com.mobilehost.app.core.server.DynamicHandler
import com.mobilehost.app.core.server.PhpCgiHandler
import com.mobilehost.app.core.server.ProxyHandler
import com.mobilehost.app.core.server.RestartPolicy
import com.mobilehost.app.core.server.StaticFileServer
import com.mobilehost.app.runtime.RuntimeIds
import com.mobilehost.app.runtime.RuntimeManager
import com.mobilehost.app.runtime.RuntimeVerificationStatus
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
 *
 * Phase 5/6 serving shapes, all built by [buildServer]:
 * - STATIC / PHP projects: the static engine; when the PHP runtime
 *   is VERIFIED and the site contains .php files, .php requests are
 *   dispatched to a real PHP process (CGI style). Without a verified
 *   PHP runtime, .php files are served as plain text, as before.
 * - NODE / PYTHON projects: the runtime starts the project's app
 *   process on a private offset port and the project's own port is a
 *   reverse proxy to it. Starting one without a VERIFIED runtime
 *   fails honestly — nothing pretends to serve.
 */
@Singleton
class ServerManager @Inject constructor(
    private val logger: AppLogger,
    private val runtimeManager: RuntimeManager,
    private val projectEnv: com.mobilehost.app.feature.projects.ProjectEnvSettings
) {
    /** What a restart needs to rebuild a project's server. */
    private data class ServerContext(
        val project: ProjectEntity,
        val documentRoot: File,
        /** Non-null for NODE/PYTHON process projects. */
        val runtimeId: String? = null,
        val processScript: File? = null,
        val processAppPort: Int? = null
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

    /** Starts a STATIC or PHP project on the static engine. */
    fun start(project: ProjectEntity, documentRoot: File): Result<Int> {
        if (servers.containsKey(project.id)) {
            return Result.success(project.internalPort)
        }
        return launch(ServerContext(project, documentRoot))
    }

    /**
     * Starts a NODE or PYTHON project: the runtime runs the app
     * process on a private offset port and a reverse proxy serves
     * the project's own port. Fails — with the reason in the result
     * and the log — when the runtime is not VERIFIED, when no entry
     * script exists, or when the process cannot be started.
     */
    fun startProcessProject(project: ProjectEntity, documentRoot: File): Result<Int> {
        if (servers.containsKey(project.id)) {
            return Result.success(project.internalPort)
        }
        val runtimeId = RuntimeIds.forProjectType(project.type)
            ?: return Result.failure(
                IllegalArgumentException("Project type ${project.type} has no process runtime")
            )
        val snapshot = runtimeManager.snapshot(runtimeId)
        if (snapshot.status != RuntimeVerificationStatus.VERIFIED) {
            val reason = "${RuntimeIds.displayName(runtimeId)} runtime is not VERIFIED " +
                "(current status: ${snapshot.status}); install a runtime package and " +
                "run verification in Runtime Manager first"
            logger.e(TAG, "Not starting '${project.name}': $reason")
            return Result.failure(IllegalStateException(reason))
        }
        val script = resolveEntryScript(runtimeId, documentRoot)
            ?: return Result.failure(
                IllegalStateException(
                    when (runtimeId) {
                        RuntimeIds.NODE ->
                            "No Node.js entry script: package.json 'main' (or index.js) " +
                                "not found in the project files"
                        else ->
                            "No Python entry script: neither main.py nor app.py " +
                                "found in the project files"
                    }
                )
            )
        val appPort = project.internalPort + APP_PORT_OFFSET
        if (appPort > 65535) {
            return Result.failure(
                IllegalStateException(
                    "Project port ${project.internalPort} leaves no room for the " +
                        "app-process port offset"
                )
            )
        }
        return launch(
            ServerContext(
                project = project,
                documentRoot = documentRoot,
                runtimeId = runtimeId,
                processScript = script,
                processAppPort = appPort
            )
        )
    }

    /** Builds the project's server (starting its app process when it has one) and binds it. */
    private fun launch(context: ServerContext): Result<Int> {
        val project = context.project
        val server = try {
            buildServer(context)
        } catch (e: Exception) {
            logger.e(TAG, "Failed to start '${project.name}' on port ${project.internalPort}: ${e.message}")
            return Result.failure(e)
        }
        return try {
            server.start()
            servers[project.id] = server
            ports[project.id] = project.internalPort
            contexts[project.id] = context
            // A manual start earns a fresh automatic-restart budget.
            policies[project.id] = RestartPolicy()
            pendingRetry.remove(project.id)
            publish()
            ensureWatchdog()
            logger.i(TAG, "Serving '${project.name}' on port ${project.internalPort} from ${context.documentRoot.path}")
            Result.success(project.internalPort)
        } catch (e: Exception) {
            // The socket failed after the app process started: do not
            // leave an orphaned process serving nothing.
            if (context.runtimeId != null) runtimeManager.stopProcess(project.id)
            logger.e(TAG, "Failed to start '${project.name}' on port ${project.internalPort}: ${e.message}")
            Result.failure(e)
        }
    }

    fun stop(projectId: String) {
        // Remove supervision first: a backoff already in flight must
        // not resurrect a server the user just stopped.
        val context = contexts.remove(projectId)
        policies.remove(projectId)
        pendingRetry.remove(projectId)
        val server = servers.remove(projectId)
        ports.remove(projectId)
        if (server != null) {
            server.stop()
            publish()
            logger.i(TAG, "Stopped server for project $projectId")
        }
        if (context?.runtimeId != null) {
            runtimeManager.stopProcess(projectId)
        }
        stopWatchdogIfIdle()
    }

    fun stopAll() {
        val all = servers.values.toList()
        val processProjects = contexts.values
            .filter { it.runtimeId != null }
            .map { it.project.id }
        servers.clear()
        ports.clear()
        contexts.clear()
        policies.clear()
        pendingRetry.clear()
        all.forEach { it.stop() }
        processProjects.forEach { runtimeManager.stopProcess(it) }
        publish()
        watchdogJob?.cancel()
        watchdogJob = null
    }

    /**
     * Builds the serving stack for one project context. For process
     * projects this (re)starts the app process first — throwing when
     * the process cannot start — then returns the proxy server.
     */
    private fun buildServer(context: ServerContext): StaticFileServer {
        val project = context.project
        val runtimeId = context.runtimeId
        if (runtimeId != null) {
            val appPort = context.processAppPort
                ?: throw IllegalStateException("Process project without an app port")
            val script = context.processScript
                ?: throw IllegalStateException("Process project without an entry script")
            if (!runtimeManager.isProcessRunning(project.id)) {
                runtimeManager.startProcess(
                    key = project.id,
                    runtimeId = runtimeId,
                    workingDir = context.documentRoot,
                    args = listOf(script.absolutePath),
                    // The project's own variables (Phase 7) plus the
                    // assigned PORT/HOST — ours win, because the app
                    // must listen where the proxy expects it.
                    env = projectEnv.envFor(project.id) + mapOf(
                        "PORT" to appPort.toString(),
                        "HOST" to "127.0.0.1"
                    )
                ).getOrThrow()
            }
            val proxy = ProxyHandler(targetPort = appPort) { message ->
                logger.d("PROXY/${project.name}", message)
            }
            return StaticFileServer(
                port = project.internalPort,
                documentRoot = context.documentRoot,
                onAccessLog = { message -> logger.i("HTTP/${project.name}", message) },
                requestHandler = DynamicHandler { request -> proxy.handle(request) }
            )
        }
        return StaticFileServer(
            port = project.internalPort,
            documentRoot = context.documentRoot,
            onAccessLog = { message -> logger.i("HTTP/${project.name}", message) },
            dynamicHandler = phpDynamicHandler(project, context.documentRoot)
        )
    }

    /**
     * The PHP dispatch hook for static-engine projects: present only
     * when the PHP runtime is VERIFIED, its binary exists, and the
     * site actually contains .php files. Otherwise .php files keep
     * the Phase 2 behaviour — served as plain text.
     */
    private fun phpDynamicHandler(project: ProjectEntity, documentRoot: File): DynamicHandler? {
        if (project.type != ProjectType.STATIC && project.type != ProjectType.PHP) return null
        if (runtimeManager.snapshot(RuntimeIds.PHP).status != RuntimeVerificationStatus.VERIFIED) {
            return null
        }
        val binary = runtimeManager.entryFile(RuntimeIds.PHP) ?: return null
        if (!containsPhpFiles(documentRoot)) return null
        val cgi = PhpCgiHandler(
            binary,
            documentRoot,
            extraEnv = projectEnv.envFor(project.id)
        ) { message ->
            logger.d("PHP/${project.name}", message)
        }
        return DynamicHandler { request ->
            if (request.file.extension.equals("php", ignoreCase = true)) {
                cgi.handle(request)
            } else {
                null
            }
        }
    }

    private fun containsPhpFiles(documentRoot: File): Boolean =
        documentRoot.walkTopDown().maxDepth(4)
            .any { it.isFile && it.extension.equals("php", ignoreCase = true) }

    /** Finds the app entry script for a process project inside its document root. */
    private fun resolveEntryScript(runtimeId: String, documentRoot: File): File? =
        when (runtimeId) {
            RuntimeIds.NODE -> {
                var main = "index.js"
                val pkg = File(documentRoot, "package.json")
                if (pkg.isFile) {
                    val parsed = runCatching { MiniJson.parse(pkg.readText()) }
                        .getOrNull() as? Map<*, *>
                    (parsed?.get("main") as? String)
                        ?.takeIf { it.isNotBlank() }
                        ?.let { main = it }
                }
                PathSecurity.resolveInside(documentRoot, main)?.takeIf { it.isFile }
            }
            RuntimeIds.PYTHON ->
                listOf("main.py", "app.py").firstNotNullOfOrNull { name ->
                    File(documentRoot, name).takeIf { it.isFile }
                }
            else -> null
        }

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
            // A process project is dead when its proxy socket dies OR
            // when the app process behind the proxy exits — the proxy
            // alone would keep answering 502s forever otherwise.
            val context = contexts[projectId]
            val processDied = context?.runtimeId != null &&
                !runtimeManager.isProcessRunning(projectId)
            val socketAlive = server.isAlive()
            if (!socketAlive || processDied) {
                servers.remove(projectId)
                ports.remove(projectId)
                server.stop()
                publish()
                logger.w(
                    TAG,
                    if (processDied && socketAlive) {
                        "App process for project $projectId exited; supervision taking over"
                    } else {
                        "Server for project $projectId died unexpectedly; supervision taking over"
                    }
                )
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
            if (context.runtimeId != null) runtimeManager.stopProcess(projectId)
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
                try {
                    // buildServer also restarts a process project's
                    // app process; a failure here consumes this
                    // attempt exactly like a bind failure.
                    val fresh = buildServer(context)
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
                    if (context.runtimeId != null) runtimeManager.stopProcess(projectId)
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

        /**
         * A process project's app listens on its project port plus
         * this offset; only the reverse proxy on the project port
         * itself is reachable from the network.
         */
        private const val APP_PORT_OFFSET = 10_000
    }
}
