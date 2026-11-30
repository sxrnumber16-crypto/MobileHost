package com.mobilehost.app.feature.runtimes

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import com.mobilehost.app.runtime.RuntimeIds
import com.mobilehost.app.runtime.RuntimeInstaller
import com.mobilehost.app.runtime.RuntimeManager
import com.mobilehost.app.runtime.RuntimeSnapshot
import com.mobilehost.app.runtime.RuntimeVerificationStatus
import com.mobilehost.app.ui.components.InfoCard
import com.mobilehost.app.ui.components.MHDangerButton
import com.mobilehost.app.ui.components.MHPrimaryButton
import com.mobilehost.app.ui.components.MHSecondaryButton
import com.mobilehost.app.ui.components.MHStatusChip
import com.mobilehost.app.ui.components.ScreenTopBar
import com.mobilehost.app.ui.components.StatusRow
import com.mobilehost.app.ui.theme.Dimens
import com.mobilehost.app.ui.theme.MHColors
import com.mobilehost.app.ui.theme.Mono
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class RuntimesViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val runtimeManager: RuntimeManager,
    private val installer: RuntimeInstaller
) : ViewModel() {

    val snapshots: StateFlow<Map<String, RuntimeSnapshot>> = runtimeManager.snapshots

    private val _busyId = MutableStateFlow<String?>(null)
    /** Runtime id with an install/verify in flight, if any. */
    val busyId: StateFlow<String?> = _busyId.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    fun install(uri: Uri) {
        viewModelScope.launch {
            val opened = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri) }
            }
            val stream = opened.getOrNull()
            if (stream == null) {
                _notice.value = "Install failed: could not read the selected file " +
                    "(${opened.exceptionOrNull()?.message ?: "unknown error"})"
                return@launch
            }
            val result = stream.use { installer.install(it) }
            _notice.value = result.fold(
                onSuccess = { manifest ->
                    "Installed ${manifest.name} ${manifest.version}. Status: installed, " +
                        "not verified — run Verify to test whether it can execute " +
                        "on this device."
                },
                onFailure = { "Install rejected: ${it.message}" }
            )
        }
    }

    fun verify(id: String) {
        viewModelScope.launch {
            _busyId.value = id
            val snapshot = runtimeManager.verify(id)
            _busyId.value = null
            _notice.value = when (snapshot.status) {
                RuntimeVerificationStatus.VERIFIED ->
                    "${RuntimeIds.displayName(id)} verified — the binary really ran " +
                        "and exited 0."
                RuntimeVerificationStatus.FAILED ->
                    "${RuntimeIds.displayName(id)} verification failed: ${snapshot.detail}"
                else ->
                    "${RuntimeIds.displayName(id)}: ${snapshot.status}"
            }
        }
    }

    fun uninstall(id: String) {
        viewModelScope.launch {
            runtimeManager.stopProcess(id)
            installer.uninstall(id)
            _notice.value = "${RuntimeIds.displayName(id)} runtime removed."
        }
    }

    /** Stops a process running under the runtime's own key (project processes use project keys). */
    fun stopProcess(id: String) {
        runtimeManager.stopProcess(id)
    }

    fun isProcessRunning(id: String): Boolean = runtimeManager.isProcessRunning(id)

    fun logTail(id: String): String = runtimeManager.tailLog(id)

    fun dismissNotice() {
        _notice.value = null
    }
}

private fun statusLabel(status: RuntimeVerificationStatus): String = when (status) {
    RuntimeVerificationStatus.NOT_INSTALLED -> "Not installed"
    RuntimeVerificationStatus.INSTALLED_UNVERIFIED -> "Installed — not verified"
    RuntimeVerificationStatus.VERIFIED -> "Verified (real run passed)"
    RuntimeVerificationStatus.FAILED -> "Verification failed"
}

/**
 * Runtime Manager (Phase 5/6). PHP, Node.js and Python are driven by
 * the real install state: a runtime appears only after the user
 * installs a .mhpack package, and it is VERIFIED only after a real
 * verification run of its binary exits 0. There is no one-tap
 * download and no simulated status.
 */
@Composable
fun RuntimesScreen(
    onBack: () -> Unit,
    viewModel: RuntimesViewModel = hiltViewModel()
) {
    val snapshots by viewModel.snapshots.collectAsState()
    val busyId by viewModel.busyId.collectAsState()
    val notice by viewModel.notice.collectAsState()
    var logFor by remember { mutableStateOf<String?>(null) }
    var logText by remember { mutableStateOf("") }

    val packagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.install(uri)
    }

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
                "Runtimes arrive as .mhpack packages that you provide — " +
                    "MobileHost does not download runtimes and never fakes " +
                    "one. A package installs only if every file matches " +
                    "its manifest SHA-256; it is marked Verified only after " +
                    "its binary really runs here and exits 0. Android 10+ " +
                    "may still refuse to execute package binaries — when " +
                    "that happens the real error is shown, not hidden. " +
                    "See docs/RUNTIME_INSTALLATION.md in the project " +
                    "repository for the package format.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            notice?.let { message ->
                InfoCard("Result") {
                    Text(message)
                    Spacer(Modifier.height(Dimens.Space8))
                    MHSecondaryButton(
                        text = "Dismiss",
                        onClick = { viewModel.dismissNotice() }
                    )
                }
            }
            RuntimeIds.ALL.forEach { id ->
                val snapshot = snapshots[id] ?: RuntimeSnapshot(id = id)
                RuntimeCard(
                    snapshot = snapshot,
                    busy = busyId == id,
                    processRunning = viewModel.isProcessRunning(id),
                    logText = if (logFor == id) logText else null,
                    onInstall = {
                        packagePicker.launch(
                            arrayOf("application/zip", "application/octet-stream", "*/*")
                        )
                    },
                    onVerify = { viewModel.verify(id) },
                    onUninstall = {
                        if (logFor == id) logFor = null
                        viewModel.uninstall(id)
                    },
                    onStopProcess = { viewModel.stopProcess(id) },
                    onToggleLog = {
                        if (logFor == id) {
                            logFor = null
                        } else {
                            logText = viewModel.logTail(id)
                            logFor = id
                        }
                    }
                )
            }
            InfoCard("Static websites (HTML/CSS/JS)") {
                StatusRow(
                    "Status",
                    "Engine: embedded Kotlin HTTP server. Live since Phase 2 — " +
                        "serves each static project on its own port."
                )
            }
            InfoCard("SQLite") {
                Text(
                    "SQLite is built into Android and needs no installation. " +
                        "Manage databases in the Database Manager."
                )
            }
            InfoCard("MariaDB (MySQL-compatible)") {
                Text(
                    "Feasibility result (Phase 6): NOT SUPPORTED — no server " +
                        "binary can run inside the app on current Android. " +
                        "See the Database Manager for the full note."
                )
            }
        }
    }
}

@Composable
private fun RuntimeCard(
    snapshot: RuntimeSnapshot,
    busy: Boolean,
    processRunning: Boolean,
    logText: String?,
    onInstall: () -> Unit,
    onVerify: () -> Unit,
    onUninstall: () -> Unit,
    onStopProcess: () -> Unit,
    onToggleLog: () -> Unit
) {
    val displayName = RuntimeIds.displayName(snapshot.id)
    InfoCard(displayName) {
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
            MHStatusChip(statusLabel(snapshot.status))
        }
        snapshot.version?.let { StatusRow("Installed version", it, monoValue = true) }
        if (processRunning) {
            StatusRow("Process", "Running", valueColor = MHColors.Success)
        }
        snapshot.detail?.let { detail ->
            Spacer(Modifier.height(Dimens.Space4))
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = if (snapshot.status == RuntimeVerificationStatus.FAILED) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
        Spacer(Modifier.height(Dimens.Space8))
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
            MHPrimaryButton(
                text = if (snapshot.isInstalled) "Replace Package" else "Install Package",
                onClick = onInstall,
                enabled = !busy,
                modifier = Modifier.weight(1f)
            )
            if (snapshot.isInstalled) {
                MHPrimaryButton(
                    text = if (busy) "Verifying…" else "Verify",
                    onClick = onVerify,
                    enabled = !busy,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        if (snapshot.isInstalled || processRunning) {
            Spacer(Modifier.height(Dimens.Space8))
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
                if (processRunning) {
                    MHSecondaryButton(
                        text = "Stop Process",
                        onClick = onStopProcess,
                        modifier = Modifier.weight(1f)
                    )
                }
                MHSecondaryButton(
                    text = if (logText != null) "Hide Log" else "View Log",
                    onClick = onToggleLog,
                    modifier = Modifier.weight(1f)
                )
                MHDangerButton(
                    text = "Remove",
                    onClick = onUninstall,
                    enabled = !busy,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        if (!snapshot.isInstalled) {
            Spacer(Modifier.height(Dimens.Space4))
            Text(
                "No package installed. Install a $displayName .mhpack " +
                    "package to make this runtime available.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        logText?.let { text ->
            Spacer(Modifier.height(Dimens.Space8))
            Text(
                text.ifBlank { "(log is empty)" },
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono)
            )
        }
    }
}
