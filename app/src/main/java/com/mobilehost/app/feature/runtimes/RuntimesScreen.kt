package com.mobilehost.app.feature.runtimes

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
import com.mobilehost.app.runtime.RuntimeRegistry
import com.mobilehost.app.ui.components.InfoCard
import com.mobilehost.app.ui.components.ScreenTopBar
import com.mobilehost.app.ui.components.StatusRow

/**
 * Runtime Manager. Lists every runtime with its honest support status.
 * Install buttons appear only when a verified package exists — in
 * Phase 1 none do, and the screen says exactly that.
 */
@Composable
fun RuntimesScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ScreenTopBar("Runtime Manager", onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                "Android 10+ cannot execute binaries downloaded into app " +
                    "storage. Runtimes must be packaged inside the app or " +
                    "embedded — each one below is labelled with its real status.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            RuntimeRegistry.runtimes.forEach { runtime ->
                InfoCard(runtime.displayName) {
                    StatusRow("Status", runtime.supportNote)
                    Spacer(Modifier.height(4.dp))
                    StatusRow("Planned", runtime.plannedPhase)
                }
            }
            InfoCard("SQLite") {
                Text(
                    "SQLite is built into Android and needs no installation. " +
                        "Database management arrives in Phase 6 (see Database Manager)."
                )
            }
        }
    }
}
