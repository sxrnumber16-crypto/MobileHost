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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.mobilehost.app.core.common.InputValidation
import com.mobilehost.app.core.database.DomainDao
import com.mobilehost.app.core.database.DomainEntity
import com.mobilehost.app.core.database.ProjectEntity
import com.mobilehost.app.feature.projects.ProjectRepository
import com.mobilehost.app.ui.components.InfoCard
import com.mobilehost.app.ui.components.ScreenTopBar
import com.mobilehost.app.ui.components.StatusRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

/**
 * Domain Manager. Domains are stored with a PENDING verification state
 * and are only marked active after real routing verification succeeds
 * (Phase 4, FR-096) — adding a domain here does not fake that.
 */
@HiltViewModel
class DomainsViewModel @Inject constructor(
    private val domainDao: DomainDao,
    projectRepository: ProjectRepository
) : ViewModel() {

    data class UiState(
        val domains: List<DomainEntity> = emptyList(),
        val projects: List<ProjectEntity> = emptyList()
    )

    val uiState: StateFlow<UiState> = combine(
        domainDao.observeAll(),
        projectRepository.projects
    ) { domains, projects -> UiState(domains, projects) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    fun addDomain(hostname: String, projectId: String, onError: (String) -> Unit) {
        val host = hostname.trim().lowercase()
        if (!InputValidation.isValidHostname(host)) {
            onError("Enter a valid hostname, e.g. blog.example.com")
            return
        }
        viewModelScope.launch {
            runCatching {
                domainDao.insert(
                    DomainEntity(
                        id = "d_" + UUID.randomUUID().toString().take(12),
                        projectId = projectId,
                        hostname = host,
                        verificationStatus = "PENDING",
                        tlsStatus = "UNKNOWN"
                    )
                )
            }.onFailure { onError(it.message ?: "Could not add domain (duplicate?)") }
        }
    }

    fun removeDomain(domain: DomainEntity) {
        viewModelScope.launch { domainDao.delete(domain) }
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
                    "Add a domain and map it to a website. DNS instructions " +
                        "depend on your gateway provider (Phase 4). A domain " +
                        "shows PENDING until routing and TLS are actually " +
                        "verified — never before."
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
                        StatusRow(domain.hostname, domain.verificationStatus)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "→ $projectName · TLS: ${domain.tlsStatus}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(onClick = { removeTarget = domain }) {
                                Text("Remove")
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        hostname = ""
                        error = null
                        selectedProjectId = state.projects.firstOrNull()?.id
                        showAdd = true
                    },
                    enabled = state.projects.isNotEmpty()
                ) { Text("Add Domain") }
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
                        onValueChange = { hostname = it },
                        label = { Text("Hostname (e.g. blog.example.com)") },
                        singleLine = true,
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
                        viewModel.addDomain(hostname, pid) { err -> error = err }
                        showAdd = false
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
