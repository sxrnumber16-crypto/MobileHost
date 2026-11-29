package com.mobilehost.app.feature.projects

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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mobilehost.app.core.common.NetworkInfo
import com.mobilehost.app.core.common.ProjectStatus
import com.mobilehost.app.core.common.ProjectType
import com.mobilehost.app.core.database.ProjectEntity
import com.mobilehost.app.hosting.HostingService
import com.mobilehost.app.hosting.ServerManager
import com.mobilehost.app.ui.components.ErrorState
import com.mobilehost.app.ui.components.InfoCard
import com.mobilehost.app.ui.components.LoadingState
import com.mobilehost.app.ui.components.ScreenTopBar
import com.mobilehost.app.ui.components.StatusRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private fun formatUptime(millis: Long): String {
    val totalSeconds = millis / 1_000
    val hours = totalSeconds / 3_600
    val minutes = (totalSeconds % 3_600) / 60
    val seconds = totalSeconds % 60
    return when {
        hours > 0 -> "${hours}h ${minutes}m"
        minutes > 0 -> "${minutes}m ${seconds}s"
        else -> "${seconds}s"
    }
}

@HiltViewModel
class ProjectDetailsViewModel @Inject constructor(
    private val repository: ProjectRepository,
    private val serverManager: ServerManager
) : ViewModel() {

    private val projectIdFlow = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val project: StateFlow<ProjectEntity?> = projectIdFlow
        .flatMapLatest { id ->
            if (id == null) flowOf(null) else repository.observeProject(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Live stats of the project's server (uptime, requests served,
     * auto-restarts), re-read from [ServerManager] once a second
     * while this screen is subscribed; null while no server is up.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val serverStats: StateFlow<ServerManager.ServerStats?> = projectIdFlow
        .flatMapLatest { id ->
            if (id == null) {
                flowOf(null)
            } else {
                kotlinx.coroutines.flow.flow {
                    while (true) {
                        emit(serverManager.stats(id))
                        kotlinx.coroutines.delay(1_000)
                    }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun load(projectId: String) {
        projectIdFlow.value = projectId
    }

    fun rename(project: ProjectEntity, newName: String) {
        viewModelScope.launch { repository.renameProject(project, newName) }
    }

    fun delete(project: ProjectEntity, onDone: () -> Unit) {
        viewModelScope.launch {
            repository.deleteProject(project)
            onDone()
        }
    }
}

@Composable
fun ProjectDetailsScreen(
    projectId: String,
    onBack: () -> Unit,
    onOpenFiles: (String) -> Unit,
    onOpenLogs: () -> Unit,
    viewModel: ProjectDetailsViewModel = hiltViewModel()
) {
    androidx.compose.runtime.LaunchedEffect(projectId) { viewModel.load(projectId) }
    val project by viewModel.project.collectAsState()
    val serverStats by viewModel.serverStats.collectAsState()
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(project?.name ?: "Website", onBack)
        val p = project
        when {
            projectId.isBlank() -> ErrorState("No project selected.")
            p == null -> LoadingState("Loading project…")
            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    InfoCard("Details") {
                        StatusRow("Type", p.type.name)
                        StatusRow("Status", p.status.name)
                        StatusRow("Internal port", p.internalPort.toString())
                        StatusRow("Document root", "/${p.documentRoot}")
                        StatusRow("Project ID", p.id)
                    }
                    if (p.type != ProjectType.STATIC) {
                        InfoCard("Runtime") {
                            Text(
                                "This project's runtime is not verified on Android " +
                                    "yet, so it cannot be started. MobileHost reports " +
                                    "this honestly instead of simulating a running app.",
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    } else {
                        val context = LocalContext.current
                        val lanIp = remember { NetworkInfo.localIpv4() }
                        val isRunning = p.status == ProjectStatus.RUNNING
                        InfoCard("Hosting") {
                            StatusRow(
                                "Server",
                                when (p.status) {
                                    ProjectStatus.RUNNING -> "Running"
                                    ProjectStatus.STARTING -> "Starting…"
                                    ProjectStatus.ERROR -> "Error — could not start (is the port busy?)"
                                    ProjectStatus.STOPPED -> "Stopped"
                                }
                            )
                            StatusRow("This device", "http://127.0.0.1:${p.internalPort}")
                            StatusRow(
                                "Same Wi-Fi",
                                lanIp?.let { "http://$it:${p.internalPort}" }
                                    ?: "Not connected to a local network"
                            )
                            if (isRunning) {
                                serverStats?.let { stats ->
                                    StatusRow("Uptime", formatUptime(stats.uptimeMillis))
                                    StatusRow("Requests served", stats.requestCount.toString())
                                    if (stats.restartCount > 0) {
                                        StatusRow("Auto-restarts", stats.restartCount.toString())
                                    }
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        ContextCompat.startForegroundService(
                                            context,
                                            HostingService.startProjectIntent(context, p.id)
                                        )
                                    },
                                    enabled = !isRunning
                                ) { Text("Start Server") }
                                OutlinedButton(
                                    onClick = {
                                        context.startService(
                                            HostingService.stopProjectIntent(context, p.id)
                                        )
                                    },
                                    enabled = isRunning
                                ) { Text("Stop") }
                            }
                            Text(
                                "Served live from this phone's /${p.documentRoot} folder " +
                                    "while the server runs. Files outside that folder are " +
                                    "never web-accessible.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onOpenFiles(p.id) }) { Text("File Manager") }
                        OutlinedButton(onClick = onOpenLogs) { Text("View Logs") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            renameText = p.name
                            showRename = true
                        }) { Text("Rename") }
                        OutlinedButton(onClick = { showDeleteConfirm = true }) {
                            Text("Delete", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Backups for this project are managed in Backup Manager " +
                            "(More tab).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showDeleteConfirm && project != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete this website?") },
            text = {
                Text(
                    "“${project!!.name}” and all of its files on this device will " +
                        "be permanently deleted. This cannot be undone."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    viewModel.delete(project!!) { onBack() }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showRename && project != null) {
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text("Rename website") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showRename = false
                    scope.launch { viewModel.rename(project!!, renameText) }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showRename = false }) { Text("Cancel") }
            }
        )
    }
}
