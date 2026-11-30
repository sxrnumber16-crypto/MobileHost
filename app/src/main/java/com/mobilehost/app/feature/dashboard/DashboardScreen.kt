package com.mobilehost.app.feature.dashboard

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import com.mobilehost.app.core.common.GatewayState
import com.mobilehost.app.core.common.HostingState
import com.mobilehost.app.core.common.formatBytes
import com.mobilehost.app.hosting.HostingService
import com.mobilehost.app.ui.components.InfoCard
import com.mobilehost.app.ui.components.MHPrimaryButton
import com.mobilehost.app.ui.components.MHSecondaryButton
import com.mobilehost.app.ui.components.MHStatusChip
import com.mobilehost.app.ui.components.ScreenTopBar
import com.mobilehost.app.ui.components.StatusRow
import com.mobilehost.app.ui.theme.Dimens
import com.mobilehost.app.ui.theme.Mono

@Composable
fun DashboardScreen(
    onAddWebsite: () -> Unit,
    onOpenWebsites: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenGateway: () -> Unit,
    onOpenFiles: () -> Unit,
    viewModel: DashboardViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* result reflected by whether the service notification appears */ }

    fun startHosting() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        ContextCompat.startForegroundService(context, HostingService.startIntent(context))
    }

    fun stopHosting() {
        context.startService(HostingService.stopIntent(context))
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar("MobileHost")
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ---- Server status (real service state) ----
            val (statusText, statusReason) = when (val hs = state.hostingState) {
                is HostingState.Stopped -> "Stopped" to null
                is HostingState.Starting -> "Starting" to null
                is HostingState.Running -> "Running" to null
                is HostingState.Degraded -> "Degraded" to hs.reason
                is HostingState.Error -> "Error" to hs.reason
            }
            InfoCard("Server status") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Text(
                        "Hosting service",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    MHStatusChip(statusText)
                }
                if (statusReason != null) {
                    Text(
                        statusReason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                StatusRow(
                    "Gateway",
                    when (val gs = state.gatewayState) {
                        is GatewayState.NotConfigured -> "Not configured"
                        is GatewayState.Disconnected -> "Not connected"
                        is GatewayState.Connecting -> "Connecting…"
                        is GatewayState.Connected -> "Connected — ${gs.endpoint}"
                        is GatewayState.Reconnecting -> "Reconnecting (attempt ${gs.attempt})"
                        is GatewayState.Error -> "Error — ${gs.reason}"
                    },
                    monoValue = true
                )
                Spacer(Modifier.height(Dimens.Space12))
                Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
                    MHPrimaryButton(
                        text = "Start Hosting",
                        onClick = { startHosting() },
                        enabled = state.hostingState is HostingState.Stopped ||
                            state.hostingState is HostingState.Error,
                        modifier = Modifier.weight(1f)
                    )
                    MHSecondaryButton(
                        text = "Stop",
                        onClick = { stopHosting() },
                        enabled = state.hostingState is HostingState.Running,
                        modifier = Modifier.weight(1f)
                    )
                    MHSecondaryButton(
                        text = "Restart",
                        onClick = { stopHosting(); startHosting() },
                        enabled = state.hostingState is HostingState.Running,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    "Start Hosting serves every static website on its own port. " +
                        "Each website can also be started or stopped on its own " +
                        "page. Status above is the real service state.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // ---- Websites ----
            InfoCard("Websites") {
                StatusRow("Total websites", state.totalProjects.toString())
                StatusRow("Running", state.runningProjects.toString())
                Spacer(Modifier.height(Dimens.Space12))
                Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
                    MHPrimaryButton(
                        text = "Add Website",
                        onClick = onAddWebsite,
                        modifier = Modifier.weight(1f)
                    )
                    MHSecondaryButton(
                        text = "All Websites",
                        onClick = onOpenWebsites,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(Dimens.Space8))
                MHSecondaryButton(
                    text = "File Manager",
                    onClick = onOpenFiles,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // ---- Real device metrics ----
            InfoCard("Device resources (live)") {
                val m = state.metrics
                if (m == null) {
                    Text("Measuring…")
                } else {
                    StatusRow(
                        "CPU",
                        m.cpuPercent?.let { String.format("%.0f%%", it) } ?: "Unavailable"
                    )
                    StatusRow(
                        "RAM available",
                        "${formatBytes(m.ramAvailableBytes)} of ${formatBytes(m.ramTotalBytes)}"
                    )
                    StatusRow(
                        "Storage free",
                        "${formatBytes(m.storageFreeBytes)} of ${formatBytes(m.storageTotalBytes)}"
                    )
                    StatusRow(
                        "App network (this session)",
                        "↓ ${m.appNetworkInBytes?.let { formatBytes(it) } ?: "Unavailable"} · " +
                            "↑ ${m.appNetworkOutBytes?.let { formatBytes(it) } ?: "Unavailable"}"
                    )
                }
            }

            // ---- Recent log lines ----
            InfoCard("Recent activity") {
                if (state.recentLogs.isEmpty()) {
                    Text(
                        "No log entries yet.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    state.recentLogs.forEach { entry ->
                        Text(
                            "${entry.tag}: ${entry.message}",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = Mono
                            ),
                            modifier = Modifier.padding(vertical = Dimens.Space4 / 2)
                        )
                    }
                }
                Spacer(Modifier.height(Dimens.Space8))
                MHSecondaryButton(
                    text = "Open Server Logs",
                    onClick = onOpenLogs,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(Dimens.Space8))
                MHSecondaryButton(
                    text = "Connect Domain / Gateway",
                    onClick = onOpenGateway,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
