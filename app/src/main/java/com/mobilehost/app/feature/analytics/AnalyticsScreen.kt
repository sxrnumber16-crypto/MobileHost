package com.mobilehost.app.feature.analytics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
    val metricsProvider: DeviceMetricsProvider
) : ViewModel()

@Composable
fun AnalyticsScreen(viewModel: AnalyticsViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val hostingState by viewModel.hostingController.state.collectAsState()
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
                StatusRow(
                    "Service state",
                    when (val hs = hostingState) {
                        is HostingState.Running -> {
                            val mins = (System.currentTimeMillis() - hs.sinceMillis) / 60_000
                            "Running (${mins} min this session)"
                        }
                        is HostingState.Stopped -> "Stopped"
                        is HostingState.Starting -> "Starting…"
                        is HostingState.Degraded -> "Degraded — ${hs.reason}"
                        is HostingState.Error -> "Error — ${hs.reason}"
                    }
                )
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
                Text(
                    "Every request is recorded live in Server Logs " +
                        "(entries tagged HTTP/<site name>), including the " +
                        "path, status code and response size. Aggregated " +
                        "per-site charts will be built on that real data.",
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
