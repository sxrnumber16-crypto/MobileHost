package com.mobilehost.app.feature.databases

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mobilehost.app.core.database.DatabaseRecordDao
import com.mobilehost.app.core.database.DatabaseRecordEntity
import com.mobilehost.app.core.database.ReadOnlyQuery
import com.mobilehost.app.ui.components.InfoCard
import com.mobilehost.app.ui.components.MHDangerButton
import com.mobilehost.app.ui.components.MHPrimaryButton
import com.mobilehost.app.ui.components.MHSecondaryButton
import com.mobilehost.app.ui.components.ScreenTopBar
import com.mobilehost.app.ui.theme.Dimens
import com.mobilehost.app.ui.theme.Mono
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

/** One table of a managed database, with its real row count. */
data class TableInfo(val name: String, val rowCount: Long)

/** One column of a table, from PRAGMA table_info. */
data class ColumnInfo(
    val name: String,
    val type: String,
    val notNull: Boolean,
    val primaryKey: Boolean
)

/** A finished read-only query: column names and up to 100 rows. */
data class QueryGrid(
    val columns: List<String>,
    val rows: List<List<String>>,
    val truncated: Boolean
)

sealed interface QueryOutcome {
    data class Ok(val grid: QueryGrid) : QueryOutcome
    data class Rejected(val reason: String) : QueryOutcome
    data class Failed(val error: String) : QueryOutcome
}

/**
 * SQLite database management (PRD FR-060). Databases are real SQLite
 * files in filesDir/databases/, created through Android's SQLite
 * framework. The Phase 6 manager adds table browsing (names, row
 * counts, schema) and a guarded read-only query box; databases are
 * opened read-only for both. MariaDB/MySQL is NOT SUPPORTED — see
 * the feasibility note on the screen; no fake server.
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

    // ---- Phase 6 manager: tables, schema, read-only queries ----

    private fun openReadOnly(record: DatabaseRecordEntity) =
        android.database.sqlite.SQLiteDatabase.openDatabase(
            File(context.filesDir, record.relativePath).path,
            null,
            android.database.sqlite.SQLiteDatabase.OPEN_READONLY
        )

    /** Quotes an identifier for the few places a name cannot be a bind argument. */
    private fun quoteIdentifier(name: String): String =
        "\"" + name.replace("\"", "\"\"") + "\""

    fun listTables(record: DatabaseRecordEntity, onResult: (Result<List<TableInfo>>) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    openReadOnly(record).use { db ->
                        val tables = mutableListOf<String>()
                        db.rawQuery(
                            "SELECT name FROM sqlite_master WHERE type = 'table' " +
                                "AND name NOT LIKE 'sqlite_%' ORDER BY name",
                            null
                        ).use { cursor ->
                            while (cursor.moveToNext()) tables += cursor.getString(0)
                        }
                        tables.map { name ->
                            val count = db.rawQuery(
                                "SELECT COUNT(*) FROM ${quoteIdentifier(name)}", null
                            ).use { cursor ->
                                if (cursor.moveToFirst()) cursor.getLong(0) else 0L
                            }
                            TableInfo(name, count)
                        }
                    }
                }
            }
            onResult(result)
        }
    }

    fun tableSchema(
        record: DatabaseRecordEntity,
        table: String,
        onResult: (Result<List<ColumnInfo>>) -> Unit
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    openReadOnly(record).use { db ->
                        db.rawQuery("PRAGMA table_info(${quoteIdentifier(table)})", null)
                            .use { cursor ->
                                val columns = mutableListOf<ColumnInfo>()
                                while (cursor.moveToNext()) {
                                    columns += ColumnInfo(
                                        name = cursor.getString(1),
                                        type = cursor.getString(2) ?: "",
                                        notNull = cursor.getInt(3) != 0,
                                        primaryKey = cursor.getInt(5) != 0
                                    )
                                }
                                columns
                            }
                    }
                }
            }
            onResult(result)
        }
    }

    /**
     * Runs one guarded read-only query. Guard rejections and real
     * SQLite errors are reported distinctly — neither is hidden.
     */
    fun runQuery(record: DatabaseRecordEntity, sql: String, onResult: (QueryOutcome) -> Unit) {
        when (val verdict = ReadOnlyQuery.check(sql)) {
            is ReadOnlyQuery.Verdict.Rejected -> {
                onResult(QueryOutcome.Rejected(verdict.reason))
                return
            }
            ReadOnlyQuery.Verdict.Allowed -> Unit
        }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    openReadOnly(record).use { db ->
                        db.rawQuery(sql.trim(), null).use { cursor ->
                            val columns = cursor.columnNames.toList()
                            val rows = mutableListOf<List<String>>()
                            while (rows.size < MAX_QUERY_ROWS && cursor.moveToNext()) {
                                rows += columns.indices.map { index ->
                                    when (cursor.getType(index)) {
                                        android.database.Cursor.FIELD_TYPE_NULL -> "NULL"
                                        android.database.Cursor.FIELD_TYPE_INTEGER ->
                                            cursor.getLong(index).toString()
                                        android.database.Cursor.FIELD_TYPE_FLOAT ->
                                            cursor.getDouble(index).toString()
                                        android.database.Cursor.FIELD_TYPE_BLOB ->
                                            "<blob ${cursor.getBlob(index)?.size ?: 0} bytes>"
                                        else -> cursor.getString(index) ?: "NULL"
                                    }
                                }
                            }
                            QueryOutcome.Ok(
                                QueryGrid(
                                    columns = columns,
                                    rows = rows,
                                    truncated = cursor.count > rows.size
                                )
                            )
                        }
                    }
                } catch (e: Exception) {
                    QueryOutcome.Failed(e.message ?: "Query failed")
                }
            }
            onResult(outcome)
        }
    }

    companion object {
        const val MAX_QUERY_ROWS = 100
    }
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

    // Phase 6 manager state.
    var managerTarget by remember { mutableStateOf<DatabaseRecordEntity?>(null) }
    var tables by remember { mutableStateOf<List<TableInfo>>(emptyList()) }
    var managerError by remember { mutableStateOf<String?>(null) }
    var schemaTable by remember { mutableStateOf<String?>(null) }
    var schema by remember { mutableStateOf<List<ColumnInfo>>(emptyList()) }
    var queryText by remember { mutableStateOf("") }
    var queryOutcome by remember { mutableStateOf<QueryOutcome?>(null) }

    fun openManager(record: DatabaseRecordEntity) {
        managerTarget = record
        tables = emptyList()
        managerError = null
        schemaTable = null
        schema = emptyList()
        queryOutcome = null
        viewModel.listTables(record) { result ->
            result.onSuccess { tables = it }
                .onFailure { managerError = it.message ?: "Could not read database" }
        }
    }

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
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = Dimens.Space4),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(db.relativePath.substringAfterLast('/'),
                                    style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "${db.engine} · ${viewModel.fileSize(db)} bytes",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = Mono
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
                                MHSecondaryButton(
                                    text = if (managerTarget?.id == db.id) "Close" else "Manage",
                                    onClick = {
                                        if (managerTarget?.id == db.id) {
                                            managerTarget = null
                                        } else {
                                            openManager(db)
                                        }
                                    }
                                )
                                MHDangerButton(
                                    text = "Delete",
                                    onClick = { deleteTarget = db }
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(Dimens.Space8))
                MHPrimaryButton(
                    text = "Create SQLite Database",
                    onClick = { newName = ""; error = null; showCreate = true }
                )
            }
            managerTarget?.let { target ->
                InfoCard("Manage · ${target.relativePath.substringAfterLast('/')}") {
                    managerError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error)
                    }
                    if (managerError == null) {
                        if (tables.isEmpty()) {
                            Text(
                                "No tables in this database yet.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text("Tables", style = MaterialTheme.typography.titleSmall)
                            tables.forEach { table ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = Dimens.Space4),
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${table.name} · ${table.rowCount} rows",
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontFamily = Mono
                                        ),
                                        modifier = Modifier.weight(1f)
                                    )
                                    MHSecondaryButton(
                                        text = "Schema",
                                        onClick = {
                                            schemaTable = table.name
                                            schema = emptyList()
                                            viewModel.tableSchema(target, table.name) { result ->
                                                result.onSuccess { schema = it }
                                                    .onFailure {
                                                        managerError =
                                                            it.message ?: "Could not read schema"
                                                    }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                        if (schemaTable != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Schema · $schemaTable",
                                style = MaterialTheme.typography.titleSmall
                            )
                            schema.forEach { column ->
                                Text(
                                    "${column.name}  ${column.type}" +
                                        (if (column.primaryKey) "  PRIMARY KEY" else "") +
                                        (if (column.notNull) "  NOT NULL" else ""),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = Mono
                                    )
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text("Read-only query", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "One SELECT, WITH, PRAGMA or EXPLAIN statement. " +
                                "Anything that writes is rejected before it runs.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(
                            value = queryText,
                            onValueChange = { queryText = it },
                            label = { Text("SQL") },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = Mono
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(Dimens.Space8))
                        MHPrimaryButton(
                            text = "Run Query",
                            onClick = {
                                viewModel.runQuery(target, queryText) { queryOutcome = it }
                            }
                        )
                        when (val outcome = queryOutcome) {
                            is QueryOutcome.Rejected -> {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "Rejected: ${outcome.reason}",
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            is QueryOutcome.Failed -> {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "SQLite error: ${outcome.error}",
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            is QueryOutcome.Ok -> {
                                val grid = outcome.grid
                                Spacer(Modifier.height(8.dp))
                                if (grid.rows.isEmpty()) {
                                    Text(
                                        "No rows.",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    Column(
                                        Modifier.horizontalScroll(rememberScrollState())
                                    ) {
                                        Row {
                                            grid.columns.forEach { column ->
                                                Text(
                                                    column,
                                                    style = MaterialTheme.typography.titleSmall.copy(
                                                        fontFamily = Mono
                                                    ),
                                                    modifier = Modifier
                                                        .widthIn(min = 88.dp)
                                                        .padding(4.dp)
                                                )
                                            }
                                        }
                                        grid.rows.forEach { row ->
                                            Row {
                                                row.forEach { cell ->
                                                    Text(
                                                        cell,
                                                        style = MaterialTheme.typography.bodyMedium.copy(
                                                            fontFamily = Mono
                                                        ),
                                                        modifier = Modifier
                                                            .widthIn(min = 88.dp)
                                                            .padding(4.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (grid.truncated) {
                                        Text(
                                            "Showing the first ${DatabasesViewModel.MAX_QUERY_ROWS} rows.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            null -> Unit
                        }
                    }
                }
            }
            InfoCard("MySQL / MariaDB — feasibility") {
                Text(
                    "Feasibility result (Phase 6): NOT SUPPORTED. No " +
                        "MySQL/MariaDB server binary can run inside the app " +
                        "on current Android — there is no bionic-compatible " +
                        "server build for the app sandbox, and Android 10+ " +
                        "forbids executing binaries from app storage. " +
                        "SQLite is the supported local database; hosted " +
                        "apps use SQLite files directly, and no database " +
                        "port is exposed on any network interface."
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
                    if (managerTarget?.id == target.id) managerTarget = null
                    scope.launch { viewModel.deleteDatabase(target) }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}
