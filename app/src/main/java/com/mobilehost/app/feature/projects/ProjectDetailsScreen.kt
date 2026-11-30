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
import androidx.compose.material3.MaterialTheme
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
import com.mobilehost.app.core.common.InputValidation
import com.mobilehost.app.core.common.NetworkInfo
import com.mobilehost.app.core.common.ProjectStatus
import com.mobilehost.app.core.common.ProjectType
import com.mobilehost.app.core.database.ProjectEntity
import com.mobilehost.app.hosting.HostingService
import com.mobilehost.app.hosting.ServerManager
import com.mobilehost.app.runtime.RuntimeIds
import com.mobilehost.app.runtime.RuntimeSnapshot
import com.mobilehost.app.runtime.RuntimeVerificationStatus
import com.mobilehost.app.ui.components.ErrorState
import com.mobilehost.app.ui.components.InfoCard
import com.mobilehost.app.ui.components.LoadingState
import com.mobilehost.app.ui.components.MHDangerButton
import com.mobilehost.app.ui.components.MHPrimaryButton
import com.mobilehost.app.ui.components.MHSecondaryButton
import com.mobilehost.app.ui.components.MHStatusChip
import com.mobilehost.app.ui.components.ScreenTopBar
import com.mobilehost.app.ui.components.StatusRow
import com.mobilehost.app.ui.theme.Dimens
import com.mobilehost.app.ui.theme.Mono
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Human phrasing for a runtime's real verification status, used in the runtime notes. */
private fun runtimeStatusText(snapshot: RuntimeSnapshot?): String = when (snapshot?.status) {
    RuntimeVerificationStatus.VERIFIED -> "Verified"
    RuntimeVerificationStatus.INSTALLED_UNVERIFIED -> "installed but not verified"
    RuntimeVerificationStatus.FAILED -> "verification failed" +
        (snapshot.detail?.let { " ($it)" } ?: "")
    RuntimeVerificationStatus.NOT_INSTALLED, null -> "not installed"
}

/** State of the environment-variable editor; [originalName] null means "new". */
private data class EnvDialogState(
    val name: String,
    val value: String,
    val originalName: String?
)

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
    private val serverManager: ServerManager,
    private val projectEnv: ProjectEnvSettings,
    private val deployer: ArchiveDeployer,
    runtimeManager: com.mobilehost.app.runtime.RuntimeManager
) : ViewModel() {

    /** Live runtime install/verification state, for the runtime notes below. */
    val runtimeSnapshots: StateFlow<Map<String, RuntimeSnapshot>> =
        runtimeManager.snapshots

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
                flowOf<ServerManager.ServerStats?>(null)
            } else {
                kotlinx.coroutines.flow.flow<ServerManager.ServerStats?> {
                    while (true) {
                        emit(serverManager.stats(id))
                        kotlinx.coroutines.delay(1_000)
                    }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The project's environment variables (Phase 7), live from app_settings. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val envVars: StateFlow<Map<String, String>> = projectIdFlow
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyMap()) else projectEnv.observeEnv(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun load(projectId: String) {
        projectIdFlow.value = projectId
    }

    fun setEnvVar(projectId: String, name: String, value: String) {
        viewModelScope.launch { projectEnv.setVariable(projectId, name, value) }
    }

    fun removeEnvVar(projectId: String, name: String) {
        viewModelScope.launch { projectEnv.removeVariable(projectId, name) }
    }

    /** Deploy-from-URL (Phase 7): progress stages, then the real result. */
    fun deploy(
        project: ProjectEntity,
        url: String,
        onProgress: (String) -> Unit,
        onResult: (String) -> Unit
    ) {
        viewModelScope.launch {
            val result = deployer.deploy(project, url, onProgress)
            onResult(
                result.getOrElse { "Deploy failed: ${it.message}" }
            )
        }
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
    val runtimeSnapshots by viewModel.runtimeSnapshots.collectAsState()
    val envVars by viewModel.envVars.collectAsState()
    var envDialog by remember { mutableStateOf<EnvDialogState?>(null) }
    var deployUrl by remember { mutableStateOf("") }
    var deployStatus by remember { mutableStateOf<String?>(null) }
    var deployBusy by remember { mutableStateOf(false) }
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            Text(
                                "Status",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            MHStatusChip(p.status.name)
                        }
                        StatusRow("Internal port", p.internalPort.toString(), monoValue = true)
                        StatusRow("Document root", "/${p.documentRoot}", monoValue = true)
                        StatusRow("Project ID", p.id, monoValue = true)
                    }
                    val context = LocalContext.current
                    val lanIp = remember { NetworkInfo.localIpv4() }
                    val isRunning = p.status == ProjectStatus.RUNNING
                    if (p.type != ProjectType.STATIC) {
                        val runtimeId = RuntimeIds.forProjectType(p.type)
                        val snapshot = runtimeId?.let { runtimeSnapshots[it] }
                        InfoCard("Runtime") {
                            when (p.type) {
                                ProjectType.PHP -> {
                                    if (snapshot?.status == RuntimeVerificationStatus.VERIFIED) {
                                        Text(
                                            "PHP execution is active: .php files in this " +
                                                "site run through the verified PHP runtime " +
                                                "(CGI style, one process per request)."
                                        )
                                    } else {
                                        Text(
                                            "PHP execution is unavailable: the PHP runtime " +
                                                "is ${runtimeStatusText(snapshot)}. Until a " +
                                                "PHP package is installed and verified in " +
                                                "Runtime Manager, .php files are served as " +
                                                "plain text.",
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                                ProjectType.NODE, ProjectType.PYTHON -> {
                                    val name = runtimeId?.let { RuntimeIds.displayName(it) }
                                        ?: p.type.name
                                    Text(
                                        "Starting this project runs its app process " +
                                            "($name entry script) behind a reverse proxy " +
                                            "on the port below. It requires the $name " +
                                            "runtime to be Verified in Runtime Manager — " +
                                            "current status: ${runtimeStatusText(snapshot)}. " +
                                            "If it is not verified, Start fails and the " +
                                            "project is marked Error; nothing pretends " +
                                            "to run.",
                                        color = if (
                                            snapshot?.status == RuntimeVerificationStatus.VERIFIED
                                        ) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.error
                                        }
                                    )
                                }
                                ProjectType.STATIC -> Unit
                            }
                        }
                    }
                    InfoCard("Hosting") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                            ) {
                                Text(
                                    "Server",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                MHStatusChip(
                                    when (p.status) {
                                        ProjectStatus.RUNNING -> "Running"
                                        ProjectStatus.STARTING -> "Starting"
                                        ProjectStatus.ERROR -> "Error"
                                        ProjectStatus.STOPPED -> "Stopped"
                                    }
                                )
                            }
                            if (p.status == ProjectStatus.ERROR) {
                                Text(
                                    "Could not start — is the port busy?",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            StatusRow(
                                "This device",
                                "http://127.0.0.1:${p.internalPort}",
                                monoValue = true
                            )
                            StatusRow(
                                "Same Wi-Fi",
                                lanIp?.let { "http://$it:${p.internalPort}" }
                                    ?: "Not connected to a local network",
                                monoValue = true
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
                            Spacer(Modifier.height(Dimens.Space12))
                            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
                                MHPrimaryButton(
                                    text = "Start Server",
                                    onClick = {
                                        ContextCompat.startForegroundService(
                                            context,
                                            HostingService.startProjectIntent(context, p.id)
                                        )
                                    },
                                    enabled = !isRunning,
                                    modifier = Modifier.weight(1f)
                                )
                                MHSecondaryButton(
                                    text = "Stop",
                                    onClick = {
                                        context.startService(
                                            HostingService.stopProjectIntent(context, p.id)
                                        )
                                    },
                                    enabled = isRunning,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Text(
                                if (p.type == ProjectType.NODE || p.type == ProjectType.PYTHON) {
                                    "This port is a reverse proxy to the app process, " +
                                        "which listens on a private port only the proxy " +
                                        "can reach."
                                } else {
                                    "Served live from this phone's /${p.documentRoot} folder " +
                                        "while the server runs. Files outside that folder are " +
                                        "never web-accessible."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                    }
                    InfoCard("Environment variables") {
                        if (envVars.isEmpty()) {
                            Text(
                                "No variables set. Variables are passed to this " +
                                    "project's app process (Node/Python) and to " +
                                    "PHP scripts (CGI environment) when it runs.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            envVars.toSortedMap().forEach { (name, value) ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = Dimens.Space4),
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            name,
                                            style = MaterialTheme.typography.bodyLarge.copy(
                                                fontFamily = Mono
                                            )
                                        )
                                        Text(
                                            "••••••••",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(onClick = {
                                        envDialog = EnvDialogState(name, value, name)
                                    }) { Text("Edit") }
                                    TextButton(onClick = {
                                        viewModel.removeEnvVar(p.id, name)
                                    }) {
                                        Text(
                                            "Delete",
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(Dimens.Space8))
                        MHSecondaryButton(
                            text = "Add variable",
                            onClick = {
                                envDialog = EnvDialogState("", "", null)
                            }
                        )
                        Text(
                            "Values are hidden here and shown only while editing. " +
                                "Changing a variable takes effect the next time " +
                                "the project starts.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    InfoCard("Deploy from archive URL (GitHub repo or direct .zip)") {
                        OutlinedTextField(
                            value = deployUrl,
                            onValueChange = { deployUrl = it },
                            singleLine = true,
                            label = { Text("GitHub repo URL or HTTPS .zip URL") },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = Mono
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(Dimens.Space8))
                        MHPrimaryButton(
                            text = if (deployBusy) "Deploying…" else "Deploy",
                            onClick = {
                                deployBusy = true
                                deployStatus = "Starting…"
                                viewModel.deploy(
                                    p,
                                    deployUrl,
                                    onProgress = { stage -> deployStatus = stage },
                                    onResult = { msg ->
                                        deployBusy = false
                                        deployStatus = msg
                                    }
                                )
                            },
                            enabled = !deployBusy && deployUrl.isNotBlank()
                        )
                        deployStatus?.let {
                            Spacer(Modifier.height(8.dp))
                            Text(it, color = MaterialTheme.colorScheme.primary)
                        }
                        Text(
                            "A GitHub repository link deploys the archive of " +
                                "its main branch. The download is capped at " +
                                "50 MB, validated like a ZIP import, and " +
                                "extracted into this project's document root — " +
                                "an archive's single top-level folder is " +
                                "stripped. Existing files with the same name " +
                                "are replaced.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
                        MHPrimaryButton(
                            text = "File Manager",
                            onClick = { onOpenFiles(p.id) },
                            modifier = Modifier.weight(1f)
                        )
                        MHSecondaryButton(
                            text = "View Logs",
                            onClick = onOpenLogs,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
                        MHSecondaryButton(
                            text = "Rename",
                            onClick = {
                                renameText = p.name
                                showRename = true
                            },
                            modifier = Modifier.weight(1f)
                        )
                        MHDangerButton(
                            text = "Delete",
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.weight(1f)
                        )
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

    envDialog?.let { dialog ->
        var name by remember(dialog) { mutableStateOf(dialog.name) }
        var value by remember(dialog) { mutableStateOf(dialog.value) }
        var nameError by remember(dialog) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { envDialog = null },
            title = {
                Text(if (dialog.originalName == null) "Add variable" else "Edit variable")
            },
            text = {
                Column {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it; nameError = null },
                        singleLine = true,
                        label = { Text("Name") },
                        isError = nameError != null,
                        modifier = Modifier.fillMaxWidth()
                    )
                    nameError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it },
                        singleLine = true,
                        label = { Text("Value") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val trimmed = name.trim()
                    if (!InputValidation.isValidEnvName(trimmed)) {
                        nameError = "Use letters, digits and underscores, " +
                            "starting with a letter or underscore"
                    } else {
                        val p = project
                        if (p != null) {
                            if (dialog.originalName != null &&
                                dialog.originalName != trimmed
                            ) {
                                viewModel.removeEnvVar(p.id, dialog.originalName)
                            }
                            viewModel.setEnvVar(p.id, trimmed, value)
                        }
                        envDialog = null
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { envDialog = null }) { Text("Cancel") }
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
