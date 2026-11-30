package com.mobilehost.app.feature.settings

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mobilehost.app.ui.components.InfoCard
import com.mobilehost.app.ui.components.ScreenTopBar
import com.mobilehost.app.ui.components.StatusRow

/**
 * Settings (Phase 1): shows the effective configuration honestly.
 * Editable preferences (theme, sampling interval) are wired with the
 * Phase 7 pass; nothing here pretends to save a value it does not.
 */
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar("Settings", onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            InfoCard("Appearance") {
                StatusRow("Theme", "Follows system (dark / light)")
            }
            InfoCard("Hosting defaults") {
                StatusRow("Default internal port", "8080", monoValue = true)
                StatusRow("Metrics sampling", "3 s while dashboard is open")
                StatusRow("Log retention", "Last 500 entries (in memory)")
                Spacer(Modifier.height(4.dp))
                Text(
                    "These become editable in Phase 7. Values shown are the " +
                        "ones the app actually uses today.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            InfoCard("Battery") {
                Text(
                    "For longer hosting sessions, exclude MobileHost from " +
                        "battery optimisation in Android Settings → Apps → " +
                        "MobileHost → Battery → Unrestricted. The app never " +
                        "bypasses power management on its own."
                )
            }
            InfoCard("About") {
                StatusRow("App", "MobileHost")
                StatusRow("Version", "1.1.0")
                StatusRow("Model", "Local-first, open-source")
            }
        }
    }
}
