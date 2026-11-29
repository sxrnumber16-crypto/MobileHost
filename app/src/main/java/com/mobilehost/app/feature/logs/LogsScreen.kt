package com.mobilehost.app.feature.logs

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.mobilehost.app.core.logging.AppLogger
import com.mobilehost.app.core.logging.LogEntry
import com.mobilehost.app.core.logging.LogLevel
import com.mobilehost.app.ui.components.EmptyState
import com.mobilehost.app.ui.components.ScreenTopBar
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/** Server Logs: the app's real structured log buffer (secrets redacted at write time). */
@HiltViewModel
class LogsViewModel @Inject constructor(
    private val logger: AppLogger
) : ViewModel() {
    val entries: StateFlow<List<LogEntry>> = logger.entries
    fun clear() = logger.clear()
}

@Composable
fun LogsScreen(
    onBack: () -> Unit,
    viewModel: LogsViewModel = hiltViewModel()
) {
    val entries by viewModel.entries.collectAsState()
    val timeFormat = rememberTimeFormat()

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar("Server Logs", onBack)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            OutlinedButton(onClick = { viewModel.clear() }) { Text("Clear logs") }
        }
        if (entries.isEmpty()) {
            EmptyState("No log entries", "Hosting and app events will appear here.")
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(16.dp)) {
                items(entries.reversed()) { entry ->
                    val color = when (entry.level) {
                        LogLevel.ERROR -> MaterialTheme.colorScheme.error
                        LogLevel.WARN -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                    Text(
                        "${timeFormat.format(Date(entry.timestampMillis))} " +
                            "[${entry.level}] ${entry.tag}: ${entry.message}",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                        ),
                        color = color,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberTimeFormat(): SimpleDateFormat =
    androidx.compose.runtime.remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
