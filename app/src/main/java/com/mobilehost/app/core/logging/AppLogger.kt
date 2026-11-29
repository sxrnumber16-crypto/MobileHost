package com.mobilehost.app.core.logging

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class LogLevel { DEBUG, INFO, WARN, ERROR }

data class LogEntry(
    val timestampMillis: Long,
    val level: LogLevel,
    val tag: String,
    val message: String
)

/**
 * Structured in-app logging with a bounded ring buffer and secret
 * redaction. Nothing here writes to a public location; the buffer is
 * what the Server Logs screen renders.
 */
@Singleton
class AppLogger @Inject constructor() {

    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    fun log(level: LogLevel, tag: String, message: String) {
        val safe = redact(message)
        val entry = LogEntry(System.currentTimeMillis(), level, tag, safe)
        _entries.value = (_entries.value + entry).takeLast(MAX_ENTRIES)
        when (level) {
            LogLevel.DEBUG -> Log.d(tag, safe)
            LogLevel.INFO -> Log.i(tag, safe)
            LogLevel.WARN -> Log.w(tag, safe)
            LogLevel.ERROR -> Log.e(tag, safe)
        }
    }

    fun d(tag: String, message: String) = log(LogLevel.DEBUG, tag, message)
    fun i(tag: String, message: String) = log(LogLevel.INFO, tag, message)
    fun w(tag: String, message: String) = log(LogLevel.WARN, tag, message)
    fun e(tag: String, message: String) = log(LogLevel.ERROR, tag, message)

    fun clear() {
        _entries.value = emptyList()
    }

    companion object {
        const val MAX_ENTRIES = 500

        private val secretPatterns = listOf(
            Regex("(?i)(token|api[_-]?key|password|secret|authorization)\\s*[:=]\\s*\\S+"),
            Regex("(?i)bearer\\s+\\S+")
        )

        /** Redacts secret-shaped values before a line is stored or shown. */
        fun redact(message: String): String {
            var out = message
            for (pattern in secretPatterns) {
                out = pattern.replace(out) { m ->
                    val head = m.value.substringBefore('=').substringBefore(':')
                    "$head=•••"
                }
            }
            return out
        }
    }
}
