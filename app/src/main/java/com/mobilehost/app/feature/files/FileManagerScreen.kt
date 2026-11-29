package com.mobilehost.app.feature.files

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.mobilehost.app.core.common.formatBytes
import com.mobilehost.app.ui.components.EmptyState
import com.mobilehost.app.ui.components.ErrorState
import com.mobilehost.app.ui.components.LoadingState
import com.mobilehost.app.ui.components.ScreenTopBar
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

@HiltViewModel
class FileManagerViewModel @Inject constructor(
    private val repository: FileRepository
) : ViewModel() {

    fun list(projectId: String, dir: String): Result<List<FileItem>> =
        repository.list(projectId, dir)

    fun readText(projectId: String, path: String): Result<String> =
        repository.readText(projectId, path)

    suspend fun writeText(projectId: String, path: String, content: String): Result<Unit> =
        withContext(Dispatchers.IO) { repository.writeText(projectId, path, content) }

    suspend fun createFolder(projectId: String, dir: String, name: String): Result<Unit> =
        withContext(Dispatchers.IO) { repository.createFolder(projectId, dir, name) }

    suspend fun createFile(projectId: String, dir: String, name: String): Result<Unit> =
        withContext(Dispatchers.IO) { repository.createFile(projectId, dir, name) }

    suspend fun rename(projectId: String, path: String, newName: String): Result<Unit> =
        withContext(Dispatchers.IO) { repository.rename(projectId, path, newName) }

    suspend fun delete(projectId: String, path: String): Result<Unit> =
        withContext(Dispatchers.IO) { repository.delete(projectId, path) }

    suspend fun importZip(projectId: String, zipFile: File, destDir: String): Result<Int> =
        withContext(Dispatchers.IO) { repository.extractZip(projectId, zipFile, destDir) }
}

private val TEXT_EXTENSIONS = setOf(
    "html", "htm", "css", "js", "json", "php", "py", "txt", "md", "xml", "yml", "yaml", "env", "ini", "svg"
)

@Composable
fun FileManagerScreen(
    projectId: String,
    onBack: () -> Unit,
    viewModel: FileManagerViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var currentDir by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<FileItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableStateOf(0) }

    var editingFile by remember { mutableStateOf<FileItem?>(null) }
    var editingText by remember { mutableStateOf("") }
    var editError by remember { mutableStateOf<String?>(null) }

    var createKind by remember { mutableStateOf<String?>(null) } // "file" or "folder"
    var createName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<FileItem?>(null) }
    var renameName by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<FileItem?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    fun refresh() { refreshTick++ }

    LaunchedEffect(projectId, currentDir, refreshTick) {
        withContext(Dispatchers.IO) { viewModel.list(projectId, currentDir) }
            .onSuccess { items = it; error = null }
            .onFailure { error = it.message ?: "Could not list files" }
    }

    val zipPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val temp = File(context.cacheDir, "import_${System.currentTimeMillis()}.zip")
                val copied = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        temp.outputStream().use { output -> input.copyTo(output) }
                    } ?: throw IllegalStateException("Could not read selected file")
                }
                copied.onFailure { notice = "Import failed: ${it.message}" }
                if (copied.isSuccess) {
                    viewModel.importZip(projectId, temp, currentDir)
                        .onSuccess { count ->
                            notice = "Imported $count files from ZIP."
                            temp.delete()
                            refresh()
                        }
                        .onFailure {
                            notice = "Import rejected: ${it.message}"
                            temp.delete()
                        }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar("Files · ${if (currentDir.isBlank()) "/" else "/$currentDir"}", onBack)
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = {
                zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*"))
            }) {
                Icon(Icons.Filled.UploadFile, contentDescription = null)
                Text(" Import ZIP")
            }
            OutlinedButton(onClick = { createName = ""; createKind = "file" }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Text(" File")
            }
            OutlinedButton(onClick = { createName = ""; createKind = "folder" }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Text(" Folder")
            }
        }
        notice?.let {
            Text(
                it,
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.primary
            )
        }

        when {
            error != null -> ErrorState(error!!)
            items == null -> LoadingState("Reading files…")
            else -> {
                LazyColumn(Modifier.fillMaxSize()) {
                    if (currentDir.isNotBlank()) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        currentDir = currentDir.substringBeforeLast('/', "")
                                    }
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.ArrowUpward, contentDescription = null)
                                Text("  .. (up)")
                            }
                        }
                    }
                    if (items!!.isEmpty() && currentDir.isBlank()) {
                        item {
                            EmptyState(
                                "This folder is empty",
                                "Import a ZIP or create files to build your website."
                            )
                        }
                    }
                    items(items!!, key = { it.relativePath }) { item ->
                        var menuOpen by remember { mutableStateOf(false) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (item.isDirectory) {
                                        currentDir = item.relativePath
                                    } else {
                                        val ext = item.name.substringAfterLast('.', "").lowercase()
                                        if (ext in TEXT_EXTENSIONS) {
                                            scope.launch {
                                                withContext(Dispatchers.IO) {
                                                    viewModel.readText(projectId, item.relativePath)
                                                }.onSuccess { text ->
                                                    editingFile = item
                                                    editingText = text
                                                    editError = null
                                                }.onFailure {
                                                    notice = "Cannot open: ${it.message}"
                                                }
                                            }
                                        } else {
                                            notice = "${item.name} — preview is not available for this file type yet."
                                        }
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (item.isDirectory) Icons.Filled.Folder else Icons.Filled.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(item.name, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    if (item.isDirectory) "Folder"
                                    else formatBytes(item.sizeBytes),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "Actions")
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("Rename") },
                                    onClick = {
                                        menuOpen = false
                                        renameTarget = item
                                        renameName = item.name
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Delete") },
                                    onClick = {
                                        menuOpen = false
                                        deleteTarget = item
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- Code/text editor ----
    editingFile?.let { file ->
        AlertDialog(
            onDismissRequest = { editingFile = null },
            title = { Text(file.name) },
            text = {
                Column {
                    OutlinedTextField(
                        value = editingText,
                        onValueChange = { editingText = it },
                        modifier = Modifier.fillMaxWidth().height(320.dp),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                        )
                    )
                    editError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        viewModel.writeText(projectId, file.relativePath, editingText)
                            .onSuccess {
                                editingFile = null
                                notice = "Saved ${file.name}"
                                refresh()
                            }
                            .onFailure { editError = it.message }
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingFile = null }) { Text("Close") }
            }
        )
    }

    // ---- Create file/folder ----
    createKind?.let { kind ->
        AlertDialog(
            onDismissRequest = { createKind = null },
            title = { Text(if (kind == "file") "New file" else "New folder") },
            text = {
                OutlinedTextField(
                    value = createName,
                    onValueChange = { createName = it },
                    singleLine = true,
                    label = { Text("Name") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = createName
                    createKind = null
                    scope.launch {
                        val result = if (kind == "file") {
                            viewModel.createFile(projectId, currentDir, name)
                        } else {
                            viewModel.createFolder(projectId, currentDir, name)
                        }
                        result.onSuccess { refresh() }
                            .onFailure { notice = it.message }
                    }
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { createKind = null }) { Text("Cancel") }
            }
        )
    }

    // ---- Rename ----
    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename") },
            text = {
                OutlinedTextField(
                    value = renameName,
                    onValueChange = { renameName = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val newName = renameName
                    renameTarget = null
                    scope.launch {
                        viewModel.rename(projectId, target.relativePath, newName)
                            .onSuccess { refresh() }
                            .onFailure { notice = it.message }
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }

    // ---- Delete (confirmation required) ----
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete “${target.name}”?") },
            text = { Text("This permanently deletes it from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    scope.launch {
                        viewModel.delete(projectId, target.relativePath)
                            .onSuccess { refresh() }
                            .onFailure { notice = it.message }
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}
