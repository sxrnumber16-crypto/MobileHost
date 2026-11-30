package com.mobilehost.app.feature.gateway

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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mobilehost.app.core.common.GatewayState
import com.mobilehost.app.core.database.DomainDao
import com.mobilehost.app.core.database.GatewayConnectionEntity
import com.mobilehost.app.core.database.GatewayDao
import com.mobilehost.app.core.database.ProjectDao
import com.mobilehost.app.gateway.GatewayClient
import com.mobilehost.app.gateway.GatewayConfig
import com.mobilehost.app.gateway.GatewayEndpointConfig
import com.mobilehost.app.gateway.GatewayRoute
import com.mobilehost.app.gateway.GatewaySettings
import com.mobilehost.app.ui.components.InfoCard
import com.mobilehost.app.ui.components.MHDangerButton
import com.mobilehost.app.ui.components.MHPrimaryButton
import com.mobilehost.app.ui.components.MHSecondaryButton
import com.mobilehost.app.ui.components.MHStatusChip
import com.mobilehost.app.ui.components.ScreenTopBar
import com.mobilehost.app.ui.components.StatusRow
import com.mobilehost.app.ui.theme.Dimens
import com.mobilehost.app.ui.theme.Mono
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Gateway Manager (Phase 4: real manual-gateway tunnel).
 *
 * The user runs the reference gateway (gateway-server/gateway.py) or
 * any server speaking the tunnel protocol on their own VPS, saves
 * its endpoint here and connects. The token is stored only as
 * Android Keystore-backed ciphertext. Status comes live from
 * [GatewayClient]: CONNECTED means the handshake really completed,
 * and a route is VERIFIED only after the gateway's health check for
 * it has round-tripped through the tunnel.
 */
@HiltViewModel
class GatewayViewModel @Inject constructor(
    private val gatewayDao: GatewayDao,
    private val domainDao: DomainDao,
    private val projectDao: ProjectDao,
    private val settings: GatewaySettings,
    private val gatewayClient: GatewayClient
) : ViewModel() {

    val clientState: StateFlow<GatewayState> = gatewayClient.state

    private val _savedConfig = MutableStateFlow<GatewayEndpointConfig?>(null)
    val savedConfig: StateFlow<GatewayEndpointConfig?> = _savedConfig

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    init {
        viewModelScope.launch { _savedConfig.value = settings.loadEndpoint() }
        // Keep the saved gateway record in step with the live client,
        // so other screens never have to guess which one is true.
        viewModelScope.launch {
            gatewayClient.state.collect { state ->
                val endpoint = _savedConfig.value?.let { "${it.host}:${it.port}" }
                gatewayDao.upsert(
                    GatewayConnectionEntity(
                        id = "manual",
                        providerType = "MANUAL",
                        state = when (state) {
                            is GatewayState.Connected -> "CONNECTED"
                            GatewayState.Connecting -> "CONNECTING"
                            is GatewayState.Reconnecting -> "RECONNECTING"
                            is GatewayState.Error -> "ERROR"
                            else -> "DISCONNECTED"
                        },
                        endpoint = endpoint,
                        lastConnectedAtMillis = if (state is GatewayState.Connected) {
                            System.currentTimeMillis()
                        } else {
                            null
                        }
                    )
                )
            }
        }
    }

    fun save(host: String, portText: String, clientName: String, token: String) {
        val parsed = parseEndpoint(host, portText) ?: return
        viewModelScope.launch {
            settings.saveEndpoint(parsed.first, parsed.second, clientName, token)
            _savedConfig.value = settings.loadEndpoint()
            _message.value = "Gateway settings saved — not connected yet."
        }
    }

    fun connect(host: String, portText: String, clientName: String, token: String) {
        val parsed = parseEndpoint(host, portText) ?: return
        viewModelScope.launch {
            settings.saveEndpoint(parsed.first, parsed.second, clientName, token)
            _savedConfig.value = settings.loadEndpoint()
            val storedToken = settings.loadToken()
            if (storedToken.isNullOrBlank()) {
                _message.value = "Enter the gateway token first — the gateway " +
                    "rejects connections without it."
                return@launch
            }
            val routes = buildRoutes()
            gatewayClient.connect(
                GatewayConfig(
                    host = parsed.first,
                    port = parsed.second,
                    token = storedToken,
                    clientName = clientName.ifBlank { GatewaySettings.DEFAULT_CLIENT_NAME },
                    routes = routes
                )
            )
            _message.value = if (routes.isEmpty()) {
                "Connecting… (no domain routes yet — add domains in Domain " +
                    "Manager, then reconnect to register them)"
            } else {
                "Connecting…"
            }
        }
    }

    fun disconnect() {
        gatewayClient.disconnect()
    }

    /** Routes come from the domain mappings: domain → route name → project port. */
    private suspend fun buildRoutes(): List<GatewayRoute> {
        val domains = domainDao.observeAll().first()
        return domains.mapNotNull { domain ->
            val routeName = settings.routeNameFor(domain.id) ?: return@mapNotNull null
            val project = projectDao.getById(domain.projectId) ?: return@mapNotNull null
            GatewayRoute(
                name = routeName,
                projectId = domain.projectId,
                localPort = project.internalPort
            )
        }
    }

    private fun parseEndpoint(host: String, portText: String): Pair<String, Int>? {
        val cleanHost = host.trim()
        val port = portText.trim().toIntOrNull()
        if (cleanHost.isBlank() || port == null || port !in 1..65535) {
            _message.value = "Enter a valid gateway host and port (1–65535)."
            return null
        }
        return cleanHost to port
    }
}

@Composable
fun GatewayScreen(
    onBack: () -> Unit,
    viewModel: GatewayViewModel = hiltViewModel()
) {
    val clientState by viewModel.clientState.collectAsState()
    val savedConfig by viewModel.savedConfig.collectAsState()
    val message by viewModel.message.collectAsState()

    var host by remember { mutableStateOf("") }
    var portText by remember { mutableStateOf(GatewaySettings.DEFAULT_TUNNEL_PORT.toString()) }
    var clientName by remember { mutableStateOf(GatewaySettings.DEFAULT_CLIENT_NAME) }
    var token by remember { mutableStateOf("") }
    var fieldsInitialised by remember { mutableStateOf(false) }

    LaunchedEffect(savedConfig) {
        val config = savedConfig
        if (config != null && !fieldsInitialised) {
            host = config.host
            portText = config.port.toString()
            clientName = config.clientName
            fieldsInitialised = true
        }
    }

    val connected = clientState as? GatewayState.Connected
    val busy = clientState is GatewayState.Connecting ||
        clientState is GatewayState.Reconnecting || connected != null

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
                when (val state = clientState) {
                    GatewayState.NotConfigured, GatewayState.Disconnected ->
                        StatusRow(
                            "Gateway",
                            if (savedConfig == null) "Not configured"
                            else "Manual gateway saved — not connected"
                        )
                    GatewayState.Connecting -> StatusRow("Gateway", "Connecting…")
                    is GatewayState.Connected -> {
                        StatusRow("Gateway", "Connected — ${state.endpoint}", monoValue = true)
                        if (state.publicRoutes.isEmpty()) {
                            Text(
                                "No routes registered. Add a domain in Domain " +
                                    "Manager, then reconnect.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            state.publicRoutes.forEach { (route, url) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                ) {
                                    Text(
                                        "/$route",
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontFamily = Mono
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    MHStatusChip(
                                        if (route in state.verifiedRoutes) "VERIFIED"
                                        else "PENDING"
                                    )
                                }
                                Text(
                                    url + if (route in state.verifiedRoutes) {
                                        ""
                                    } else {
                                        " · health check pending"
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = Mono
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (state.healthConfirmed) {
                            Text(
                                "Gateway health check round-tripped through the tunnel.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    is GatewayState.Reconnecting ->
                        StatusRow("Gateway", "Reconnecting (attempt ${state.attempt})…")
                    is GatewayState.Error -> StatusRow("Gateway", "Error — ${state.reason}")
                }
                Text(
                    "Local hosting and gateway health are always reported " +
                        "separately. A saved configuration is not a connection, " +
                        "and a route is verified only by a real health-check " +
                        "round-trip — never by a timer.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            InfoCard("Manual mode — your own gateway") {
                Text(
                    "Run the reference gateway (gateway-server/gateway.py in " +
                        "the project repository) on a VPS you control, then " +
                        "connect to it here. The app opens one outbound tunnel " +
                        "to it — that is what makes your sites reachable behind " +
                        "carrier CGNAT. TLS terminates at the VPS (Caddy or " +
                        "nginx + Let's Encrypt); see docs/GATEWAY_SETUP.md."
                )
                Spacer(Modifier.height(Dimens.Space12))
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("Gateway host (e.g. gw.example.com)") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = Mono),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(Dimens.Space8))
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter { c -> c.isDigit() } },
                    label = { Text("Tunnel port") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = Mono),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = {
                        Text(
                            if (savedConfig?.hasToken == true) {
                                "Token (saved — leave blank to keep it)"
                            } else {
                                "Token (shared secret from your gateway)"
                            }
                        )
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = clientName,
                    onValueChange = { clientName = it },
                    label = { Text("Client name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(Dimens.Space12))
                Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
                    MHSecondaryButton(
                        text = "Save",
                        onClick = { viewModel.save(host, portText, clientName, token) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f)
                    )
                    if (busy) {
                        MHDangerButton(
                            text = "Disconnect",
                            onClick = { viewModel.disconnect() },
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        MHPrimaryButton(
                            text = "Connect",
                            onClick = { viewModel.connect(host, portText, clientName, token) },
                            enabled = host.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                message?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
            }
            InfoCard("Automatic mode") {
                Text(
                    "Guided tunnel providers are not bundled: official tunnel " +
                        "binaries target glibc Linux and cannot simply be dropped " +
                        "into Android. The manual gateway above is the supported " +
                        "Phase 4 route — a native client speaking an open " +
                        "protocol to a server you run yourself."
                )
            }
        }
    }
}
