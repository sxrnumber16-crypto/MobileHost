package com.mobilehost.app.hosting

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.mobilehost.app.MainActivity
import com.mobilehost.app.R
import com.mobilehost.app.core.logging.AppLogger
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * User-controlled hosting foreground service.
 *
 * Started only from an explicit user action in the UI. Phase 1 provides
 * the lifecycle, persistent notification and state publication; the
 * HTTP server and runtime supervision attach here in Phase 2/3.
 * Force-stop, shutdown or OS process death ends hosting — documented,
 * never bypassed.
 */
@AndroidEntryPoint
class HostingService : Service() {

    @Inject lateinit var controller: HostingController
    @Inject lateinit var logger: AppLogger

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                logger.i(TAG, "Hosting stop requested by user")
                controller.onServiceStopped()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                controller.onServiceStarting()
                startForegroundWithNotification()
                // Phase 2: the HTTP server starts under supervision here.
                controller.onServiceRunning()
                logger.i(TAG, "Hosting service running (Phase 1 lifecycle; HTTP engine arrives in Phase 2)")
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        controller.onServiceStopped()
        logger.i(TAG, "Hosting service destroyed")
        super.onDestroy()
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

        fun startIntent(context: Context): Intent =
            Intent(context, HostingService::class.java).setAction(ACTION_START)

        fun stopIntent(context: Context): Intent =
            Intent(context, HostingService::class.java).setAction(ACTION_STOP)
    }
}
