package com.mobilehost.app.feature.databases

import android.content.Context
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mobilehost.app.core.database.DatabaseRecordDao
import com.mobilehost.app.core.database.DatabaseRecordEntity
import com.mobilehost.app.ui.components.InfoCard
import com.mobilehost.app.ui.components.ScreenTopBar
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject

/**
 * SQLite database management (PRD FR-060). Databases are real SQLite
 * files in filesDir/databases/, created through Android's SQLite
 * framework. MariaDB stays an evaluation item — no fake server.
 */
@HiltViewModel
class DatabasesViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: DatabaseRecordDao
) : ViewModel() {

    val databases: StateFlow<List<DatabaseRecordEntity>> = dao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun databasesDir(): File = File(context.filesDir, "databases").apply { mkdirs() }

    fun createDatabase(name: String, onResult: (String?) -> Unit) {
        val clean = name.trim().lowercase()
        if (clean.isBlank() || clean.any { it in "/\\." }) {
            onResult("Name may only contain letters, numbers, _ and -")
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(databasesDir(), "$clean.db")
                    if (file.exists()) throw IllegalStateException("Database already exists")
                    // Create a real SQLite database file with a marker table.
                    val db = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null)
                    db.execSQL("CREATE TABLE IF NOT EXISTS _mobilehost_meta (key TEXT PRIMARY KEY, value TEXT)")
                    db.execSQL("INSERT OR REPLACE INTO _mobilehost_meta VALUES ('created_by','MobileHost')")
                    db.close()
                    dao.insert(
                        DatabaseRecordEntity(
                            id = "db_" + UUID.randomUUID().toString().take(12),
                            engine = "SQLITE",
                            relativePath = "databases/$clean.db",
                            createdAtMillis = System.currentTimeMillis()
                        )
                    )
                }
            }
            onResult(result.exceptionOrNull()?.message)
        }
    }

    fun deleteDatabase(record: DatabaseRecordEntity) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                File(context.filesDir, record.relativePath).delete()
                dao.delete(record)
            }
        }
    }

    fun fileSize(record: DatabaseRecordEntity): Long =
        File(context.filesDir, record.relativePath).length()
}

@Composable
fun DatabasesScreen(
    onBack: () -> Unit,
    viewModel: DatabasesViewModel = hiltViewModel()
) {
    val databases by viewModel.databases.collectAsState()
    var showCreate by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<DatabaseRecordEntity?>(null) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar("Database Manager", onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            InfoCard("SQLite databases") {
                if (databases.isEmpty()) {
                    Text(
                        "No databases yet. Create one — it is a real SQLite file stored on this device.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    databases.forEach { db ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(db.relativePath.substringAfterLast('/'),
                                    style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "${db.engine} · ${viewModel.fileSize(db)} bytes",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(onClick = { deleteTarget = db }) { Text("Delete") }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Button(onClick = { newName = ""; error = null; showCreate = true }) {
                    Text("Create SQLite Database")
                }
            }
            InfoCard("MySQL-compatible (MariaDB)") {
                Text(
                    "Evaluation only (Phase 6). A MariaDB server on unrooted " +
                        "Android is unproven — MobileHost does not claim MySQL " +
                        "support until a packaged build demonstrably runs. " +
                        "Database ports are never exposed publicly by default."
                )
            }
        }
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Create SQLite database") },
            text = {
                Column {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Database name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.createDatabase(newName) { err ->
                        if (err == null) showCreate = false else error = err
                    }
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreate = false }) { Text("Cancel") }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete database?") },
            text = { Text("The SQLite file will be permanently deleted from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    scope.launch { viewModel.deleteDatabase(target) }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}
