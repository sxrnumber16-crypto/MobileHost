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
import com.mobilehost.app.ui.components.MHPrimaryButton
import com.mobilehost.app.ui.components.MHSecondaryButton
import com.mobilehost.app.ui.components.MHStatusChip
import com.mobilehost.app.ui.components.ScreenTopBar
import com.mobilehost.app.ui.theme.Dimens
import com.mobilehost.app.ui.theme.Mono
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
 * Backup Manager. A backup is a ZIP of the project's public/ folder
 * (the document root — hosted database files are not part of the
 * archive) with a SHA-256 checksum recorded only after the archive
 * is written and re-read for verification (FR-155). Stored under the
 * project's config/backups/; the record shows the on-device path
 * honestly. Phase 7 adds restore: checksum re-verified first, then
 * extracted as a NEW project — the original is never overwritten.
 */
@HiltViewModel
class BackupsViewModel @Inject constructor(
    private val backupDao: BackupDao,
    private val fileRepository: FileRepository,
    private val projectRepository: ProjectRepository,
    private val logger: com.mobilehost.app.core.logging.AppLogger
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
                    val hex = sha256Hex(finalFile)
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

    /**
     * Phase 7 restore. The backup's SHA-256 is re-verified before
     * anything is written; a mismatch aborts with the real hashes.
     * The restore always creates a NEW project named
     * "<original> (restored)" — the original is never overwritten.
     * A backup contains the project's public/ files only (no hosted
     * database file is part of the archive), so files are what gets
     * restored, into the new project's document root.
     */
    fun restoreBackup(backup: BackupRecordEntity, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val projectId = backup.projectId
                        ?: throw IllegalStateException(
                            "This backup is not linked to a project"
                        )
                    val original = projectRepository.getProject(projectId)
                        ?: throw IllegalStateException(
                            "The original project no longer exists on this device"
                        )
                    val path = backup.destinationDescription
                        .removePrefix("On device: ").trim()
                    val file = File(path)
                    if (!file.isFile) {
                        throw IllegalStateException("Backup file not found: $path")
                    }
                    val expected = backup.sha256
                        ?: throw IllegalStateException(
                            "This backup has no recorded SHA-256 checksum, " +
                                "so it cannot be verified for restore"
                        )
                    val actual = sha256Hex(file)
                    if (!actual.equals(expected, ignoreCase = true)) {
                        throw IllegalStateException(
                            "Checksum mismatch — the backup file is corrupt or " +
                                "was changed (expected ${expected.take(16)}…, " +
                                "got ${actual.take(16)}…)"
                        )
                    }
                    // Same port when free; otherwise the next free one.
                    val usedPorts = projectRepository.allProjects()
                        .map { it.internalPort }.toSet()
                    var port = original.internalPort
                    while (port in usedPorts) port++
                    if (port > 65535) {
                        throw IllegalStateException(
                            "No free port available for the restored project"
                        )
                    }
                    val suffix = " (restored)"
                    val baseName = if (original.name.length + suffix.length > 60) {
                        original.name.take(60 - suffix.length).trimEnd()
                    } else {
                        original.name
                    }
                    val created = projectRepository
                        .createProject(baseName + suffix, original.type, port)
                        .getOrThrow()
                    val count = try {
                        fileRepository.extractZip(created.id, file, original.documentRoot)
                            .getOrThrow()
                    } catch (e: Exception) {
                        // Do not leave a half-restored project behind.
                        projectRepository.deleteProject(created)
                        throw e
                    }
                    logger.i(
                        "BACKUP",
                        "Restored backup of '${original.name}' as '${created.name}' " +
                            "($count files, port $port)"
                    )
                    buildString {
                        append("Restored as new project “${created.name}” — $count files")
                        if (port != original.internalPort) {
                            append(
                                ". Port ${original.internalPort} was in use, " +
                                    "so it uses port $port"
                            )
                        }
                        append(". The original project was not changed.")
                    }
                }
            }
            onResult(result.getOrElse { "Restore failed: ${it.message}" })
        }
    }

    private fun sha256Hex(file: File): String {
        val sha = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                sha.update(buffer, 0, read)
            }
        }
        return sha.digest().joinToString("") { "%02x".format(it) }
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
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = Dimens.Space4),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            Text(
                                project.name,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f)
                            )
                            MHPrimaryButton(
                                text = "Back up",
                                onClick = {
                                    notice = "Creating backup…"
                                    viewModel.createBackup(project) { msg -> notice = msg }
                                }
                            )
                        }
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
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            Text(
                                format.format(Date(backup.createdAtMillis)),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = Mono
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            MHStatusChip(backup.status)
                        }
                        Text(
                            backup.destinationDescription,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = Mono
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            MHSecondaryButton(
                                text = "Restore",
                                onClick = {
                                    notice = "Restoring…"
                                    viewModel.restoreBackup(backup) { msg -> notice = msg }
                                }
                            )
                        }
                        Spacer(Modifier.height(Dimens.Space12))
                    }
                }
            }
            InfoCard("Restore") {
                Text(
                    "Restore (in Backup history above) first re-checks the " +
                        "backup's SHA-256, then creates a NEW project named " +
                        "“<name> (restored)” with the backup's files — the " +
                        "original project is never overwritten. A backup " +
                        "holds the public/ files only, so that is what a " +
                        "restore brings back."
                )
            }
        }
    }
}
