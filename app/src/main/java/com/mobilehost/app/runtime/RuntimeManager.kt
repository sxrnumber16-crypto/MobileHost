package com.mobilehost.app.runtime

import android.content.Context
import com.mobilehost.app.core.common.PathSecurity
import com.mobilehost.app.core.database.SettingsDao
import com.mobilehost.app.core.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.concurrent.thread

/**
 * Owns the real processes of installed runtimes and the one honest
 * path to VERIFIED: [verify] runs the runtime's entry binary with
 * its manifest verifyArgs, captures the real output under a timeout,
 * and records VERIFIED only when the process really exited 0. Any
 * failure — non-zero exit, timeout, or the OS refusing to exec
 * (Android 10+ forbids executing binaries from writable app storage,
 * so "Permission denied" is an expected outcome for .mhpack
 * binaries) — is recorded as FAILED with the real error kept.
 *
 * Processes are keyed: project app processes use the project id as
 * their key, so several projects can share one runtime. A process's
 * combined stdout/stderr is appended to files/logs/runtime-<id>.log.
 */
@Singleton
class RuntimeManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsDao: SettingsDao,
    private val logger: AppLogger
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val processes = ConcurrentHashMap<String, Process>()

    private val _snapshots = MutableStateFlow<Map<String, RuntimeSnapshot>>(emptyMap())
    /** Live per-runtime state, decoded from app_settings as it changes. */
    val snapshots: StateFlow<Map<String, RuntimeSnapshot>> = _snapshots.asStateFlow()

    init {
        scope.launch {
            settingsDao.observeAll().collect { rows ->
                _snapshots.value = RuntimeSettings.decode(rows)
            }
        }
    }

    fun snapshot(id: String): RuntimeSnapshot =
        _snapshots.value[id] ?: RuntimeSnapshot(id = id)

    fun installDir(id: String): File =
        File(File(context.filesDir, "runtimes"), id)

    /** The installed entry binary, or null when not installed / missing. */
    fun entryFile(id: String): File? {
        val snapshot = snapshot(id)
        if (!snapshot.isInstalled) return null
        val entry = snapshot.entry ?: return null
        val file = PathSecurity.resolveInside(installDir(id), entry) ?: return null
        return file.takeIf { it.isFile }
    }

    fun logFile(id: String): File {
        val dir = File(context.filesDir, "logs").apply { mkdirs() }
        return File(dir, "runtime-$id.log")
    }

    /** The last [maxChars] characters of the runtime's log file ("" when none). */
    fun tailLog(id: String, maxChars: Int = 4_000): String {
        val file = logFile(id)
        if (!file.isFile) return ""
        val text = file.readText()
        return if (text.length <= maxChars) text else text.takeLast(maxChars)
    }

    // ---- verification ----

    /**
     * Runs the real verification for one installed runtime and
     * records the outcome. Returns the resulting snapshot. Verifying
     * a runtime that is not installed is a no-op returning its
     * current (NOT_INSTALLED) snapshot.
     */
    suspend fun verify(id: String): RuntimeSnapshot = withContext(Dispatchers.IO) {
        val before = snapshot(id)
        if (!before.isInstalled) return@withContext before
        val entry = entryFile(id)
        if (entry == null) {
            val detail = "Installed entry file is missing: " +
                "${installDir(id).path}/${before.entry ?: "?"}"
            RuntimeSettings.saveVerification(
                settingsDao, id, RuntimeVerificationStatus.FAILED, detail
            )
            logger.e(TAG, "Verification failed for $id: $detail")
            return@withContext before.copy(
                status = RuntimeVerificationStatus.FAILED, detail = detail
            )
        }
        val command = listOf(entry.absolutePath) + before.verifyArgs
        logger.i(TAG, "Verifying $id: ${command.joinToString(" ")}")
        try {
            val process = ProcessBuilder(command)
                .directory(entry.parentFile ?: installDir(id))
                .redirectErrorStream(true)
                .start()
            val output = StringBuilder()
            val reader = thread(start = true, name = "runtime-verify-$id") {
                try {
                    process.inputStream.bufferedReader().forEachLine { line ->
                        synchronized(output) {
                            if (output.length < MAX_CAPTURE_CHARS) output.appendLine(line)
                        }
                    }
                } catch (_: Exception) {
                    // Stream closed by a forced destroy; the verdict
                    // below is computed from the exit state regardless.
                }
            }
            val finished = process.waitFor(VERIFY_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                reader.join(500)
                val detail = "Verification timed out after ${VERIFY_TIMEOUT_SECONDS}s"
                RuntimeSettings.saveVerification(
                    settingsDao, id, RuntimeVerificationStatus.FAILED, detail
                )
                logger.e(TAG, "Verification failed for $id: $detail")
                return@withContext before.copy(
                    status = RuntimeVerificationStatus.FAILED, detail = detail
                )
            }
            reader.join(1_000)
            val exitCode = process.exitValue()
            val captured = synchronized(output) { output.toString() }.trim()
            if (exitCode == 0) {
                val detail = captured.ifBlank { "Exited 0 with no output" }
                RuntimeSettings.saveVerification(
                    settingsDao, id, RuntimeVerificationStatus.VERIFIED, detail
                )
                logger.i(TAG, "Runtime $id VERIFIED: ${detail.lineSequence().firstOrNull() ?: ""}")
                before.copy(status = RuntimeVerificationStatus.VERIFIED, detail = detail)
            } else {
                val detail = "Exit code $exitCode" +
                    if (captured.isNotEmpty()) ": $captured" else ""
                RuntimeSettings.saveVerification(
                    settingsDao, id, RuntimeVerificationStatus.FAILED, detail
                )
                logger.e(TAG, "Verification failed for $id: $detail")
                before.copy(status = RuntimeVerificationStatus.FAILED, detail = detail)
            }
        } catch (e: Exception) {
            // e.g. IOException "error=13, Permission denied" when
            // Android refuses to exec from app storage. The real
            // message is the result — it is stored and shown as-is.
            val detail = e.message ?: e.javaClass.simpleName
            RuntimeSettings.saveVerification(
                settingsDao, id, RuntimeVerificationStatus.FAILED, detail
            )
            logger.e(TAG, "Verification failed for $id: $detail")
            before.copy(status = RuntimeVerificationStatus.FAILED, detail = detail)
        }
    }

    // ---- process lifecycle ----

    /**
     * Starts the runtime's entry binary as a background process under
     * [key], with [args] after the binary path, in [workingDir], with
     * extra environment [env]. Output is appended to the runtime's
     * log file. Starting an already-running key is a no-op success.
     */
    fun startProcess(
        key: String,
        runtimeId: String,
        workingDir: File,
        args: List<String>,
        env: Map<String, String> = emptyMap()
    ): Result<Unit> {
        if (isProcessRunning(key)) return Result.success(Unit)
        val entry = entryFile(runtimeId)
            ?: return Result.failure(
                IllegalStateException(
                    "${RuntimeIds.displayName(runtimeId)} runtime is not installed"
                )
            )
        return try {
            val builder = ProcessBuilder(listOf(entry.absolutePath) + args)
                .directory(workingDir)
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(logFile(runtimeId)))
            builder.environment().putAll(env)
            val process = builder.start()
            processes[key] = process
            logger.i(
                TAG,
                "Started ${RuntimeIds.displayName(runtimeId)} process (key=$key) " +
                    "in ${workingDir.path}; log: ${logFile(runtimeId).name}"
            )
            Result.success(Unit)
        } catch (e: Exception) {
            logger.e(
                TAG,
                "Failed to start ${RuntimeIds.displayName(runtimeId)} process " +
                    "(key=$key): ${e.message}"
            )
            Result.failure(e)
        }
    }

    fun stopProcess(key: String) {
        val process = processes.remove(key) ?: return
        process.destroy()
        try {
            if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly()
        } catch (_: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
        }
        logger.i(TAG, "Stopped runtime process (key=$key)")
    }

    /** True only while the real [Process] handle reports alive. */
    fun isProcessRunning(key: String): Boolean {
        val process = processes[key] ?: return false
        if (!process.isAlive) {
            processes.remove(key, process)
            return false
        }
        return true
    }

    companion object {
        private const val TAG = "RuntimeManager"
        private const val VERIFY_TIMEOUT_SECONDS = 10L
        private const val MAX_CAPTURE_CHARS = 8_192
    }
}
