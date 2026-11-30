package com.mobilehost.app.feature.diagnostics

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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mobilehost.app.core.common.DeviceMetricsProvider
import com.mobilehost.app.core.common.formatBytes
import com.mobilehost.app.ui.components.InfoCard
import com.mobilehost.app.ui.components.ScreenTopBar
import com.mobilehost.app.ui.components.StatusRow

/** About / Diagnostics: this device's real compatibility report (FR-003, FR-004). */
@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val report = remember { DeviceMetricsProvider(context).compatibilityReport() }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar("About / Diagnostics", onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            InfoCard("MobileHost") {
                Text(
                    "Turn your Android phone into a manageable web hosting " +
                        "server. Local-first and open-source: your sites, data " +
                        "and processes stay on this device."
                )
                Spacer(Modifier.height(8.dp))
                StatusRow("Version", "1.1.0")
                StatusRow("Build type", "Phase 1 foundation")
            }
            InfoCard("Device compatibility") {
                StatusRow("Device", "${report.manufacturer} ${report.model}")
                StatusRow("Android", "${report.androidRelease} (API ${report.sdkInt})")
                StatusRow("Primary ABI", report.primaryAbi, monoValue = true)
                StatusRow("All ABIs", report.supportedAbis.joinToString(", "), monoValue = true)
                StatusRow("RAM total", formatBytes(report.ramTotalBytes))
                StatusRow("Storage free", formatBytes(report.storageFreeBytes))
            }
            InfoCard("Notes for this device") {
                report.notes.forEach { note ->
                    Text("• $note", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(4.dp))
                }
            }
            InfoCard("Known limitations") {
                Text("• Hosting stops on force-stop, shutdown, or aggressive battery management — by Android design.")
                Text("• PHP / Node.js / Python are not verified yet; the app never claims otherwise.")
                Text("• Public access needs a gateway (most mobile networks use CGNAT).")
                Text("• Full list: KNOWN_LIMITATIONS.md in the project repository.")
            }
        }
    }
}
