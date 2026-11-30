package com.mobilehost.app.feature.analytics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.mobilehost.app.core.common.DeviceMetrics
import com.mobilehost.app.core.common.DeviceMetricsProvider
import com.mobilehost.app.core.common.HostingState
import com.mobilehost.app.core.common.formatBytes
import com.mobilehost.app.hosting.HostingController
import com.mobilehost.app.ui.components.InfoCard
import com.mobilehost.app.ui.components.MHStatusChip
import com.mobilehost.app.ui.components.ScreenTopBar
import com.mobilehost.app.ui.components.StatusRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import javax.inject.Inject

/**
 * Analytics: live device + service metrics. Since Phase 2 the HTTP
 * engine records every request in the Server Logs (tag HTTP/<site>);
 * aggregated per-site statistics build on that real data — nothing is
 * simulated.
 */
@HiltViewModel
class AnalyticsViewModel @Inject constructor(
    val hostingController: HostingController,
    val metricsProvider: DeviceMetricsProvider,
    logger: com.mobilehost.app.core.logging.AppLogger
) : ViewModel() {

    /**
     * The live Server Logs buffer. Per-site request counts on this
     * screen are counted from these real entries (tag HTTP/<site>) —
     * the buffer keeps the most recent 500 log entries of the
     * current session, and the screen says exactly that.
     */
    val logEntries: kotlinx.coroutines.flow.StateFlow<
        List<com.mobilehost.app.core.logging.LogEntry>
        > = logger.entries
}

@Composable
fun AnalyticsScreen(viewModel: AnalyticsViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val hostingState by viewModel.hostingController.state.collectAsState()
    val logEntries by viewModel.logEntries.collectAsState()
    var metrics by remember { mutableStateOf<DeviceMetrics?>(null) }

    LaunchedEffect(Unit) {
        val provider = DeviceMetricsProvider(context)
        while (true) {
            metrics = provider.currentMetrics()
            delay(3_000)
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar("Analytics")
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            InfoCard("Hosting") {
                val (chipText, detailText) = when (val hs = hostingState) {
                    is HostingState.Running -> {
                        val mins = (System.currentTimeMillis() - hs.sinceMillis) / 60_000
                        "Running" to "Running (${mins} min this session)"
                    }
                    is HostingState.Stopped -> "Stopped" to null
                    is HostingState.Starting -> "Starting" to null
                    is HostingState.Degraded -> "Degraded" to "Degraded — ${hs.reason}"
                    is HostingState.Error -> "Error" to "Error — ${hs.reason}"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Text(
                        "Service state",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    MHStatusChip(chipText)
                }
                if (detailText != null) {
                    Text(
                        detailText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            InfoCard("Resources (live)") {
                val m = metrics
                if (m == null) {
                    Text("Measuring…")
                } else {
                    StatusRow("CPU", m.cpuPercent?.let { String.format("%.0f%%", it) } ?: "Unavailable")
                    StatusRow("RAM available", formatBytes(m.ramAvailableBytes))
                    StatusRow("RAM total", formatBytes(m.ramTotalBytes))
                    StatusRow("Storage free", formatBytes(m.storageFreeBytes))
                    StatusRow("Storage total", formatBytes(m.storageTotalBytes))
                    StatusRow(
                        "App network in",
                        m.appNetworkInBytes?.let { formatBytes(it) } ?: "Unavailable"
                    )
                    StatusRow(
                        "App network out",
                        m.appNetworkOutBytes?.let { formatBytes(it) } ?: "Unavailable"
                    )
                }
            }
            InfoCard("Website traffic") {
                // Real counts only: one count per access-log entry the
                // HTTP engine actually wrote this session (tag
                // HTTP/<site name>). No estimates, no simulated data.
                val perSite = logEntries
                    .filter { it.tag.startsWith("HTTP/") }
                    .groupingBy { it.tag.removePrefix("HTTP/") }
                    .eachCount()
                    .toSortedMap()
                if (perSite.isEmpty()) {
                    Text(
                        "No requests recorded yet this session. When a " +
                            "hosted site is visited, its requests appear " +
                            "here and in Server Logs.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    perSite.forEach { (site, count) ->
                        StatusRow(site, "$count requests")
                    }
                    StatusRow("All sites", "${perSite.values.sum()} requests")
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Counted from the in-app Server Logs buffer, which " +
                        "keeps the most recent ${com.mobilehost.app.core.logging.AppLogger.MAX_ENTRIES} " +
                        "log entries of the current session — requests " +
                        "older than that are not included in these counts.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "MobileHost does not collect unnecessary visitor personal " +
                        "information (PRD FR-142).",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}
