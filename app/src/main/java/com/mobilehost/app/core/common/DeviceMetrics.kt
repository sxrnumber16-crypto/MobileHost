package com.mobilehost.app.core.common

import android.app.ActivityManager
import android.content.Context
import android.net.TrafficStats
import android.os.Build
import android.os.StatFs
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Real device metrics, read from Android APIs at call time.
 * A metric Android does not reliably expose is returned as null and
 * rendered as "Unavailable" — never as a fabricated number.
 */
data class DeviceMetrics(
    val storageTotalBytes: Long,
    val storageFreeBytes: Long,
    val ramTotalBytes: Long,
    val ramAvailableBytes: Long,
    val appNetworkInBytes: Long?,
    val appNetworkOutBytes: Long?,
    val cpuPercent: Float? // null = not reliably measurable on this device
)

data class DeviceCompatibility(
    val androidRelease: String,
    val sdkInt: Int,
    val primaryAbi: String,
    val supportedAbis: List<String>,
    val manufacturer: String,
    val model: String,
    val ramTotalBytes: Long,
    val storageFreeBytes: Long,
    /** Plain-language notes, e.g. exec-model and battery guidance. */
    val notes: List<String>
)

@Singleton
class DeviceMetricsProvider @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun currentMetrics(): DeviceMetrics {
        val stat = StatFs(context.filesDir.absolutePath)
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val uid = android.os.Process.myUid()
        val rx = TrafficStats.getUidRxBytes(uid)
        val tx = TrafficStats.getUidTxBytes(uid)
        return DeviceMetrics(
            storageTotalBytes = stat.totalBytes,
            storageFreeBytes = stat.availableBytes,
            ramTotalBytes = mem.totalMem,
            ramAvailableBytes = mem.availMem,
            appNetworkInBytes = if (rx == TrafficStats.UNSUPPORTED.toLong()) null else rx,
            appNetworkOutBytes = if (tx == TrafficStats.UNSUPPORTED.toLong()) null else tx,
            cpuPercent = readCpuPercent()
        )
    }

    private var lastCpuTotal: Long = -1
    private var lastCpuIdle: Long = -1

    /** Delta-based CPU usage from /proc/stat; null when unreadable. */
    @Synchronized
    fun readCpuPercent(): Float? {
        return try {
            val line = File("/proc/stat").bufferedReader().use { it.readLine() } ?: return null
            val parts = line.split(Regex("\\s+")).drop(1).map { it.toLong() }
            if (parts.size < 4) return null
            val idle = parts[3] + (parts.getOrNull(4) ?: 0L)
            val total = parts.sum()
            val prevTotal = lastCpuTotal
            val prevIdle = lastCpuIdle
            lastCpuTotal = total
            lastCpuIdle = idle
            if (prevTotal < 0) return null // need two samples for a delta
            val totalDelta = (total - prevTotal).toFloat()
            val idleDelta = (idle - prevIdle).toFloat()
            if (totalDelta <= 0f) null else (1f - idleDelta / totalDelta) * 100f
        } catch (e: Exception) {
            null
        }
    }

    fun compatibilityReport(): DeviceCompatibility {
        val metrics = currentMetrics()
        val notes = buildList {
            add("Android 10+ does not allow executing binaries from writable app storage; runtimes are APK-packaged or embedded (see Runtime Compatibility doc).")
            if (Build.VERSION.SDK_INT >= 31) {
                add("This Android version restricts background starts; hosting runs only from the user-started foreground service.")
            }
            add("Manufacturer battery management may stop hosting; exclude MobileHost from battery optimisation for longer sessions.")
            if (metrics.storageFreeBytes < 500L * 1024 * 1024) {
                add("Low free storage (<500 MB): project imports and backups may fail.")
            }
        }
        return DeviceCompatibility(
            androidRelease = Build.VERSION.RELEASE ?: "Unknown",
            sdkInt = Build.VERSION.SDK_INT,
            primaryAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "Unknown",
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            manufacturer = Build.MANUFACTURER ?: "Unknown",
            model = Build.MODEL ?: "Unknown",
            ramTotalBytes = metrics.ramTotalBytes,
            storageFreeBytes = metrics.storageFreeBytes,
            notes = notes
        )
    }
}

/** Human-readable byte formatting used across the UI. */
fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "Unavailable"
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return if (unit == 0) "${bytes} B" else String.format("%.1f %s", value, units[unit])
}
