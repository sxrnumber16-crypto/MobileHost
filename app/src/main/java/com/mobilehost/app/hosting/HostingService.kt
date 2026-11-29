package com.mobilehost.app.hosting

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.mobilehost.app.MainActivity
import com.mobilehost.app.R
import com.mobilehost.app.core.common.ProjectStatus
import com.mobilehost.app.core.common.ProjectType
import com.mobilehost.app.core.database.ProjectEntity
import com.mobilehost.app.core.logging.AppLogger
import com.mobilehost.app.feature.projects.ProjectRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * User-controlled hosting foreground service.
 *
 * Started only from an explicit user action in the UI. Owns the
 * lifecycle of every project's server through [ServerManager], and
 * keeps each project's recorded status in sync with reality: RUNNING
 * only after a real bind, ERROR when a start fails, STOPPED when its
 * server is down.
 *
 * Phase 3: [ServerManager] supervises the servers (bounded automatic
 * restarts; exhaustion lands here and marks the project ERROR), and
 * this service logs default-network changes while it runs — the
 * servers bind the wildcard address, so they survive network changes
 * without a restart.
 *
 * Phase 5/6: projects start according to their type — STATIC and PHP
 * on the static engine (PHP dispatch only with a verified runtime),
 * NODE and PYTHON as a runtime process behind a reverse proxy. A
 * project whose runtime is not verified fails its start honestly:
 * status ERROR and the reason in the log.
 *
 * Actions:
 * - ACTION_START: start the service and every project.
 * - ACTION_START_PROJECT (EXTRA_PROJECT_ID): start the service (if
 *   needed) and just that project.
 * - ACTION_STOP_PROJECT (EXTRA_PROJECT_ID): stop just that project;
 *   the service itself stops when nothing remains running.
 * - ACTION_STOP: stop everything and the service.
 *
 * Force-stop, shutdown or OS process death ends hosting — documented,
 * never bypassed.
 */
@AndroidEntryPoint
class HostingService : Service() {

    @Inject lateinit var controller: HostingController
    @Inject lateinit var logger: AppLogger
    @Inject lateinit var serverManager: ServerManager
    @Inject lateinit var projectRepository: ProjectRepository

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate() {
        super.onCreate()
        registerNetworkCallback()
        // Phase 3 supervision: when ServerManager's bounded restart
        // policy gives up on a project, mirror a failed manual start —
        // the project is marked ERROR, and if nothing is left serving
        // the service stops itself, exactly as for a manual stop of
        // the last project.
        serverManager.onRestartExhausted = { projectId ->
            serviceScope.launch {
                projectRepository.getProject(projectId)?.let {
                    projectRepository.setStatus(it, ProjectStatus.ERROR)
                }
                if (serverManager.runningCount() == 0) {
                    controller.onServiceStopped()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                logger.i(TAG, "Hosting stop requested by user")
                serviceScope.launch {
                    stopAllServers()
                    controller.onServiceStopped()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_STOP_PROJECT -> {
                val projectId = intent.getStringExtra(EXTRA_PROJECT_ID)
                if (projectId != null) {
                    serviceScope.launch {
                        stopProjectServer(projectId)
                        if (serverManager.runningCount() == 0) {
                            controller.onServiceStopped()
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    }
                }
                return START_STICKY
            }
            ACTION_START_PROJECT -> {
                controller.onServiceStarting()
                startForegroundWithNotification()
                val projectId = intent.getStringExtra(EXTRA_PROJECT_ID)
                serviceScope.launch {
                    if (projectId != null) {
                        projectRepository.getProject(projectId)?.let { startProjectServer(it) }
                    }
                    controller.onServiceRunning()
                }
                return START_STICKY
            }
            else -> {
                controller.onServiceStarting()
                startForegroundWithNotification()
                serviceScope.launch {
                    startAllProjectServers()
                    controller.onServiceRunning()
                }
                return START_STICKY
            }
        }
    }

    override fun onDestroy() {
        unregisterNetworkCallback()
        serverManager.onRestartExhausted = null
        serverManager.stopAll()
        serviceScope.cancel()
        controller.onServiceStopped()
        logger.i(TAG, "Hosting service destroyed")
        super.onDestroy()
    }

    /**
     * Watches the default network while hosting runs. The static
     * servers bind the wildcard address (0.0.0.0), so a network change
     * does not unbind them: the same socket keeps accepting on the new
     * network, and only the same-Wi-Fi URL (the phone's LAN address)
     * can change. These events are therefore logged for visibility —
     * no restart is needed, and none is faked.
     */
    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        val manager = getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                logger.i(
                    TAG,
                    "Network available ($network); servers keep serving " +
                        "on the wildcard bind, LAN address may have changed"
                )
            }

            override fun onLost(network: Network) {
                logger.w(
                    TAG,
                    "Network lost ($network); same-Wi-Fi access is down until " +
                        "a network returns, this-device access is unaffected"
                )
            }
        }
        try {
            manager.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        } catch (e: Exception) {
            logger.w(TAG, "Could not register network callback: ${e.message}")
        }
    }

    private fun unregisterNetworkCallback() {
        val callback = networkCallback ?: return
        networkCallback = null
        try {
            getSystemService(ConnectivityManager::class.java)
                ?.unregisterNetworkCallback(callback)
        } catch (_: Exception) {
            // Already unregistered by the system; nothing to clean up.
        }
    }

    private suspend fun startAllProjectServers() {
        val projects = projectRepository.allProjects()
        if (projects.isEmpty()) {
            logger.i(TAG, "Hosting service running; no websites to serve yet")
            return
        }
        projects.forEach { startProjectServer(it) }
    }

    private suspend fun startProjectServer(project: ProjectEntity) {
        projectRepository.setStatus(project, ProjectStatus.STARTING)
        val documentRoot = projectRepository.documentRoot(project)
        val result = when (project.type) {
            ProjectType.STATIC, ProjectType.PHP ->
                serverManager.start(project, documentRoot)
            ProjectType.NODE, ProjectType.PYTHON ->
                serverManager.startProcessProject(project, documentRoot)
        }
        if (result.isSuccess) {
            projectRepository.setStatus(project, ProjectStatus.RUNNING)
        } else {
            projectRepository.setStatus(project, ProjectStatus.ERROR)
            logger.e(
                TAG,
                "Failed to start '${project.name}': " +
                    (result.exceptionOrNull()?.message ?: "unknown error")
            )
        }
    }

    private suspend fun stopProjectServer(projectId: String) {
        serverManager.stop(projectId)
        projectRepository.getProject(projectId)?.let {
            projectRepository.setStatus(it, ProjectStatus.STOPPED)
        }
    }

    private suspend fun stopAllServers() {
        serverManager.stopAll()
        projectRepository.allProjects()
            .filter { it.status == ProjectStatus.RUNNING || it.status == ProjectStatus.STARTING }
            .forEach { projectRepository.setStatus(it, ProjectStatus.STOPPED) }
    }

    private fun startForegroundWithNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Hosting service",
                    NotificationManager.IMPORTANCE_LOW
                ).apply { description = "Shown while MobileHost is hosting" }
            )
        }
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopAction = PendingIntent.getService(
            this, 1,
            Intent(this, HostingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_hosting)
            .setContentTitle("MobileHost is hosting")
            .setContentText("Your sites are served by this device. Tap to manage.")
            .setContentIntent(openApp)
            .setOngoing(true)
            .addAction(0, "Stop hosting", stopAction)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val TAG = "HostingService"
        private const val CHANNEL_ID = "hosting"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_START = "com.mobilehost.app.action.START_HOSTING"
        const val ACTION_STOP = "com.mobilehost.app.action.STOP_HOSTING"
        const val ACTION_START_PROJECT = "com.mobilehost.app.action.START_PROJECT"
        const val ACTION_STOP_PROJECT = "com.mobilehost.app.action.STOP_PROJECT"
        const val EXTRA_PROJECT_ID = "com.mobilehost.app.extra.PROJECT_ID"

        fun startIntent(context: Context): Intent =
            Intent(context, HostingService::class.java).setAction(ACTION_START)

        fun stopIntent(context: Context): Intent =
            Intent(context, HostingService::class.java).setAction(ACTION_STOP)

        fun startProjectIntent(context: Context, projectId: String): Intent =
            Intent(context, HostingService::class.java)
                .setAction(ACTION_START_PROJECT)
                .putExtra(EXTRA_PROJECT_ID, projectId)

        fun stopProjectIntent(context: Context, projectId: String): Intent =
            Intent(context, HostingService::class.java)
                .setAction(ACTION_STOP_PROJECT)
                .putExtra(EXTRA_PROJECT_ID, projectId)
    }
}
