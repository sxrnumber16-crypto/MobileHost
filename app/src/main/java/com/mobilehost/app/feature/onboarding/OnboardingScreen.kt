package com.mobilehost.app.feature.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.mobilehost.app.ui.components.MHPrimaryButton
import com.mobilehost.app.ui.components.StatusRow
import com.mobilehost.app.ui.theme.Dimens

/**
 * First-run setup: explains honestly what phone hosting means, then
 * shows this device's real compatibility report (FR-001…FR-005).
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val report = remember { DeviceMetricsProvider(context).compatibilityReport() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Dimens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(Dimens.SectionGap)
    ) {
        Text("Turn this phone into a web server", style = MaterialTheme.typography.headlineMedium)
        Text(
            "MobileHost runs your websites on this device. Files, databases " +
                "and app processes stay on your phone. A gateway is only used " +
                "to make sites reachable from the internet.",
            style = MaterialTheme.typography.bodyLarge
        )
        InfoCard("What to expect") {
            Text("• Hosting runs only while you start it — a foreground service with a visible notification.")
            Spacer(Modifier.height(Dimens.Space8))
            Text("• Force-stopping the app, shutting down, overheating or aggressive battery savers will stop hosting. No app can honestly promise 24/7 uptime on a phone.")
            Spacer(Modifier.height(Dimens.Space8))
            Text("• Most mobile networks sit behind CGNAT, so public access needs a gateway tunnel (Phase 4).")
            Spacer(Modifier.height(Dimens.Space8))
            Text("• Dynamic runtimes (PHP, Node.js, Python) are added only after they are verified on Android — never faked.")
        }
        InfoCard("This device") {
            StatusRow("Device", "${report.manufacturer} ${report.model}")
            StatusRow("Android", "${report.androidRelease} (API ${report.sdkInt})")
            StatusRow("CPU ABI", report.primaryAbi, monoValue = true)
            StatusRow("RAM", formatBytes(report.ramTotalBytes))
            StatusRow("Storage free", formatBytes(report.storageFreeBytes))
            Spacer(Modifier.height(Dimens.Space8))
            report.notes.forEach { note ->
                Text("• $note", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(Dimens.Space4))
            }
        }
        MHPrimaryButton(
            text = "Continue to Dashboard",
            onClick = onDone,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
