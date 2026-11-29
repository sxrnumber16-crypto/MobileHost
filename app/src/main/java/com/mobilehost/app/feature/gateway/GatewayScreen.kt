package com.mobilehost.app.feature.gateway

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mobilehost.app.core.database.GatewayConnectionEntity
import com.mobilehost.app.core.database.GatewayDao
import com.mobilehost.app.ui.components.InfoCard
import com.mobilehost.app.ui.components.ScreenTopBar
import com.mobilehost.app.ui.components.StatusRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Gateway Manager (Phase 1: configuration storage + honest status).
 * Manual gateway settings are saved to Room; secrets are NOT stored
 * here — credential fields belong to Keystore-backed storage when the
 * Phase 4 providers land. Nothing reports "Connected" in Phase 1.
 */
@HiltViewModel
class GatewayViewModel @Inject constructor(
    private val dao: GatewayDao
) : ViewModel() {

    val connections: StateFlow<List<GatewayConnectionEntity>> = dao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun saveManual(endpoint: String) {
        viewModelScope.launch {
            dao.upsert(
                GatewayConnectionEntity(
                    id = "manual",
                    providerType = "MANUAL",
                    state = "SAVED_NOT_CONNECTED",
                    endpoint = endpoint.trim(),
                    lastConnectedAtMillis = null
                )
            )
        }
    }
}

@Composable
fun GatewayScreen(
    onBack: () -> Unit,
    viewModel: GatewayViewModel = hiltViewModel()
) {
    val connections by viewModel.connections.collectAsState()
    var endpoint by remember { mutableStateOf("") }
    val manual = connections.firstOrNull { it.id == "manual" }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar("Gateway Manager", onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            InfoCard("Status") {
                StatusRow(
                    "Gateway",
                    if (manual == null) "Not configured"
                    else "Manual gateway saved — not connected (Phase 4)"
                )
                if (manual != null) {
                    StatusRow("Endpoint", manual.endpoint ?: "—")
                }
                Text(
                    "Local hosting and gateway health are always reported " +
                        "separately. A saved configuration is not a connection.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            InfoCard("Automatic mode") {
                Text(
                    "Guided tunnel providers arrive in Phase 4. Official " +
                        "tunnel binaries target glibc Linux and cannot simply " +
                        "be dropped into Android, so MobileHost integrates " +
                        "providers whose protocol a native client can speak — " +
                        "verified before anything is labelled connected."
                )
            }
            InfoCard("Manual mode — your own gateway") {
                Text(
                    "If you run a reverse gateway on a VPS or router, save its " +
                        "endpoint here. The connection itself is established in " +
                        "Phase 4; credentials will be stored in Android Keystore, " +
                        "never in plain text."
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = endpoint,
                    onValueChange = { endpoint = it },
                    label = { Text("Gateway endpoint (e.g. wss://gw.example.com:8443)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { if (endpoint.isNotBlank()) viewModel.saveManual(endpoint) },
                    enabled = endpoint.isNotBlank()
                ) { Text("Save Manual Gateway") }
            }
        }
    }
}
