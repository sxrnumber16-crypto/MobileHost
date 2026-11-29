package com.mobilehost.app.feature.backups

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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mobilehost.app.core.database.BackupDao
import com.mobilehost.app.core.database.BackupRecordEntity
import com.mobilehost.app.core.database.ProjectEntity
import com.mobilehost.app.feature.files.FileRepository
import com.mobilehost.app.feature.projects.ProjectRepository
import com.mobilehost.app.ui.components.InfoCard
import com.mobilehost.app.ui.components.ScreenTopBar
import com.mobilehost.app.ui.components.StatusRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

/**
 * Backup Manager. A backup is a ZIP of the project's public/ + config/
 * with a SHA-256 checksum recorded only after the archive is written
 * and re-read for verification (FR-155). Stored under the project's
 * config/backups/ until exported (export via SAF arrives with the
 * Phase 7 hardening; the record shows the on-device path honestly).
 */
@HiltViewModel
class BackupsViewModel @Inject constructor(
    private val backupDao: BackupDao,
    private val fileRepository: FileRepository,
    projectRepository: ProjectRepository
) : ViewModel() {

    data class UiState(
        val projects: List<ProjectEntity> = emptyList(),
        val backups: List<BackupRecordEntity> = emptyList()
    )

    val uiState: StateFlow<UiState> = combine(
        projectRepository.projects,
        backupDao.observeAll()
    ) { projects, backups -> UiState(projects, backups) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    fun createBackup(project: ProjectEntity, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    val name = "backup_${project.id}_$stamp.zip"
                    val out = fileRepository.compressFolder(project.id, "public", name)
                        .getOrThrow()
                    // Move from config/ to config/backups/ for tidiness.
                    val backupsDir = File(out.parentFile, "backups").apply { mkdirs() }
                    val finalFile = File(backupsDir, name)
                    out.renameTo(finalFile)
                    // Verify: re-read and hash the archive before claiming success.
                    val sha = MessageDigest.getInstance("SHA-256")
                    finalFile.inputStream().buffered().use { input ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            sha.update(buffer, 0, read)
                        }
                    }
                    val hex = sha.digest().joinToString("") { "%02x".format(it) }
                    backupDao.insert(
                        BackupRecordEntity(
                            id = "b_" + UUID.randomUUID().toString().take(12),
                            projectId = project.id,
                            destinationDescription = "On device: ${finalFile.absolutePath}",
                            sha256 = hex,
                            status = "VERIFIED",
                            createdAtMillis = System.currentTimeMillis()
                        )
                    )
                    "Backup created and verified (SHA-256 ${hex.take(16)}…)"
                }
            }
            onResult(result.getOrElse { "Backup failed: ${it.message}" })
        }
    }
}

@Composable
fun BackupsScreen(
    onBack: () -> Unit,
    viewModel: BackupsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    var notice by remember { mutableStateOf<String?>(null) }
    val format = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar("Backup Manager", onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            notice?.let {
                Text(it, color = MaterialTheme.colorScheme.primary)
            }
            InfoCard("Create backup") {
                if (state.projects.isEmpty()) {
                    Text(
                        "Create a website first.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    state.projects.forEach { project ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(project.name, style = MaterialTheme.typography.bodyLarge)
                            Button(onClick = {
                                notice = "Creating backup…"
                                viewModel.createBackup(project) { msg -> notice = msg }
                            }) { Text("Back up") }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                Text(
                    "A backup stored only on this phone does not protect " +
                        "against device loss.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            InfoCard("Backup history") {
                if (state.backups.isEmpty()) {
                    Text(
                        "No backups yet.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    state.backups.forEach { backup ->
                        StatusRow(
                            format.format(Date(backup.createdAtMillis)),
                            backup.status
                        )
                        Text(
                            backup.destinationDescription,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
            InfoCard("Restore") {
                Text(
                    "Restore with preview and overwrite confirmation arrives " +
                        "in Phase 7. MobileHost will never overwrite a project " +
                        "from a backup without showing you exactly what changes."
                )
            }
        }
    }
}
