package com.mobilehost.app.feature.domains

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.mobilehost.app.core.common.GatewayState
import com.mobilehost.app.core.common.InputValidation
import com.mobilehost.app.core.database.DomainDao
import com.mobilehost.app.core.database.DomainEntity
import com.mobilehost.app.core.database.ProjectEntity
import com.mobilehost.app.feature.projects.ProjectRepository
import com.mobilehost.app.gateway.GatewayClient
import com.mobilehost.app.gateway.GatewaySettings
import com.mobilehost.app.ui.components.InfoCard
import com.mobilehost.app.ui.components.MHPrimaryButton
import com.mobilehost.app.ui.components.MHSecondaryButton
import com.mobilehost.app.ui.components.MHStatusChip
import com.mobilehost.app.ui.components.ScreenTopBar
import com.mobilehost.app.ui.theme.Dimens
import com.mobilehost.app.ui.theme.Mono
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

/**
 * Domain Manager. A domain maps to a project plus a gateway route
 * name. Its stored state is PENDING; the VERIFIED shown in the UI is
 * computed live from [GatewayClient] state — the gateway must be
 * connected AND that route's health check must have round-tripped
 * (Phase 4, FR-096). Nothing here fakes verification.
 */
@HiltViewModel
class DomainsViewModel @Inject constructor(
    private val domainDao: DomainDao,
    projectRepository: ProjectRepository,
    gatewayClient: GatewayClient,
    private val gatewaySettings: GatewaySettings
) : ViewModel() {

    data class UiState(
        val domains: List<DomainEntity> = emptyList(),
        val projects: List<ProjectEntity> = emptyList(),
        val gatewayState: GatewayState = GatewayState.Disconnected,
        /** domainId → gateway route name. */
        val routeNames: Map<String, String> = emptyMap(),
        /** domainId → status to display (PENDING or VERIFIED). */
        val displayStatus: Map<String, String> = emptyMap(),
        /** domainId → public URL reported by the gateway, when connected. */
        val publicUrls: Map<String, String> = emptyMap()
    )

    val uiState: StateFlow<UiState> = combine(
        domainDao.observeAll(),
        projectRepository.projects,
        gatewayClient.state,
        gatewaySettings.allSettings
    ) { domains, projects, gatewayState, settingsRows ->
        val routeNames = gatewaySettings.routeNamesFrom(settingsRows)
        val connected = gatewayState as? GatewayState.Connected
        UiState(
            domains = domains,
            projects = projects,
            gatewayState = gatewayState,
            routeNames = routeNames,
            displayStatus = domains.associate { domain ->
                val route = routeNames[domain.id]
                domain.id to if (connected != null && route != null &&
                    route in connected.verifiedRoutes
                ) {
                    "VERIFIED"
                } else {
                    domain.verificationStatus
                }
            },
            publicUrls = domains.mapNotNull { domain ->
                val route = routeNames[domain.id] ?: return@mapNotNull null
                val url = connected?.publicRoutes?.get(route) ?: return@mapNotNull null
                domain.id to url
            }.toMap()
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    fun addDomain(hostname: String, projectId: String, routeName: String, onError: (String) -> Unit) {
        val host = hostname.trim().lowercase()
        if (!InputValidation.isValidHostname(host)) {
            onError("Enter a valid hostname, e.g. blog.example.com")
            return
        }
        val route = routeName.trim().lowercase()
        if (!InputValidation.isValidRouteName(route)) {
            onError("Route name: lowercase letters, digits and hyphens, 1–32 chars (e.g. blog)")
            return
        }
        if (uiState.value.routeNames.values.any { it == route }) {
            onError("Route '$route' is already used by another domain")
            return
        }
        viewModelScope.launch {
            val id = "d_" + UUID.randomUUID().toString().take(12)
            runCatching {
                domainDao.insert(
                    DomainEntity(
                        id = id,
                        projectId = projectId,
                        hostname = host,
                        verificationStatus = "PENDING",
                        tlsStatus = "UNKNOWN"
                    )
                )
            }.onSuccess {
                gatewaySettings.setRouteName(id, route)
            }.onFailure { onError(it.message ?: "Could not add domain (duplicate?)") }
        }
    }

    fun removeDomain(domain: DomainEntity) {
        viewModelScope.launch {
            domainDao.delete(domain)
            gatewaySettings.clearRouteName(domain.id)
        }
    }
}

@Composable
fun DomainsScreen(
    onBack: () -> Unit,
    viewModel: DomainsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    var showAdd by remember { mutableStateOf(false) }
    var hostname by remember { mutableStateOf("") }
    var routeName by remember { mutableStateOf("") }
    var routeEdited by remember { mutableStateOf(false) }
    var selectedProjectId by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var removeTarget by remember { mutableStateOf<DomainEntity?>(null) }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar("Domain Manager", onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            InfoCard("How domains work here") {
                Text(
                    "Add a domain, map it to a website and give it a route " +
                        "name — the first segment of its public URL " +
                        "(gw.example.com/<route>/…). Point the domain's DNS A " +
                        "record at your gateway VPS and terminate TLS there " +
                        "(see docs/GATEWAY_SETUP.md). A domain shows PENDING " +
                        "until the gateway is connected and that route's " +
                        "health check has really round-tripped — never before. " +
                        "Routes register when you connect, so reconnect after " +
                        "adding a domain."
                )
            }
            InfoCard("Your domains") {
                if (state.domains.isEmpty()) {
                    Text(
                        "No domains added yet.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    state.domains.forEach { domain ->
                        val projectName = state.projects
                            .firstOrNull { it.id == domain.projectId }?.name ?: domain.projectId
                        val route = state.routeNames[domain.id]
                        val status = state.displayStatus[domain.id]
                            ?: domain.verificationStatus
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            Text(
                                domain.hostname,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontFamily = Mono
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            MHStatusChip(status)
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            Text(
                                "→ $projectName" +
                                    (route?.let { " · route: /$it" } ?: "") +
                                    " · TLS: ${domain.tlsStatus}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            MHSecondaryButton(
                                text = "Remove",
                                onClick = { removeTarget = domain }
                            )
                        }
                        state.publicUrls[domain.id]?.let { url ->
                            Text(
                                "Public: $url" +
                                    if (status == "VERIFIED") "" else " (health check pending)",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = Mono
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(Dimens.Space12))
                    }
                }
                Spacer(Modifier.height(Dimens.Space8))
                MHPrimaryButton(
                    text = "Add Domain",
                    onClick = {
                        hostname = ""
                        routeName = ""
                        routeEdited = false
                        error = null
                        selectedProjectId = state.projects.firstOrNull()?.id
                        showAdd = true
                    },
                    enabled = state.projects.isNotEmpty()
                )
                if (state.projects.isEmpty()) {
                    Text(
                        "Create a website first, then map a domain to it.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add domain") },
            text = {
                Column {
                    OutlinedTextField(
                        value = hostname,
                        onValueChange = { newHost ->
                            hostname = newHost
                            if (!routeEdited) {
                                // Suggest the route from the first DNS label.
                                routeName = newHost.trim().lowercase()
                                    .substringBefore('.')
                                    .filter { it.isLetterOrDigit() || it == '-' }
                            }
                        },
                        label = { Text("Hostname (e.g. blog.example.com)") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = Mono),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = routeName,
                        onValueChange = { routeName = it; routeEdited = true },
                        label = { Text("Route name (public path, e.g. blog)") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = Mono),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Map to website:", style = MaterialTheme.typography.bodyMedium)
                    state.projects.forEach { project ->
                        TextButton(onClick = { selectedProjectId = project.id }) {
                            Text(
                                (if (selectedProjectId == project.id) "● " else "○ ") + project.name
                            )
                        }
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val pid = selectedProjectId
                    if (pid == null) {
                        error = "Choose a website"
                    } else {
                        // Hostname/route validation reports back
                        // synchronously; keep the dialog open for it.
                        var failed = false
                        viewModel.addDomain(hostname, pid, routeName) { err ->
                            error = err
                            failed = true
                        }
                        if (!failed) showAdd = false
                    }
                }) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { showAdd = false }) { Text("Cancel") }
            }
        )
    }

    removeTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            title = { Text("Remove ${target.hostname}?") },
            text = { Text("The domain mapping will be removed. DNS records at your provider are yours to clean up.") },
            confirmButton = {
                TextButton(onClick = {
                    removeTarget = null
                    viewModel.removeDomain(target)
                }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { removeTarget = null }) { Text("Cancel") }
            }
        )
    }
}
