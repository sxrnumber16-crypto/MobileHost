package com.mobilehost.app.runtime

import com.mobilehost.app.core.common.RuntimeState
import kotlinx.coroutines.flow.StateFlow

/**
 * Every runtime (static, PHP, Node, Python, database engines) is an
 * adapter behind this interface. An adapter must report its real state;
 * claiming a runtime works before its acceptance test passes on a real
 * device is a project-rule violation (PRD Part 8).
 */
interface RuntimeAdapter {
    /** STATIC, PHP, NODE, PYTHON, MARIADB */
    val kind: String

    /** Human-readable support verdict, shown verbatim in Runtime Manager. */
    val supportNote: String

    val state: StateFlow<RuntimeState>

    suspend fun install(): Result<Unit>
    suspend fun remove(): Result<Unit>
    suspend fun start(projectId: String): Result<Unit>
    suspend fun stop(projectId: String): Result<Unit>
    suspend fun restart(projectId: String): Result<Unit> {
        stop(projectId)
        return start(projectId)
    }
}

/**
 * The honest runtime registry. STATIC has a working engine (Phase 2:
 * the embedded Kotlin HTTP server in core/server). PHP/Node/Python
 * adapters exist as interfaces with an explicit unverified status
 * until their packaged/embedded builds pass AT-012/013/014 on a real
 * device.
 */
object RuntimeRegistry {
    data class RuntimeInfo(
        val kind: String,
        val displayName: String,
        val supportNote: String,
        val plannedPhase: String
    )

    val runtimes: List<RuntimeInfo> = listOf(
        RuntimeInfo(
            kind = "STATIC",
            displayName = "Static websites (HTML/CSS/JS)",
            supportNote = "Engine: embedded Kotlin HTTP server. Live since Phase 2 — serves each static project on its own port.",
            plannedPhase = "Phase 2"
        ),
        RuntimeInfo(
            kind = "PHP",
            displayName = "PHP",
            supportNote = "Not verified. Requires an APK-packaged ARM64 build run from nativeLibraryDir (Android 10+ exec rules). No PHP execution is claimed yet.",
            plannedPhase = "Phase 5"
        ),
        RuntimeInfo(
            kind = "NODE",
            displayName = "Node.js",
            supportNote = "Not verified. Official binaries target glibc, not Android's bionic libc; an Android build must be packaged and tested first.",
            plannedPhase = "Phase 5"
        ),
        RuntimeInfo(
            kind = "PYTHON",
            displayName = "Python",
            supportNote = "Not verified. Planned as an embedded in-process interpreter (Chaquopy-style), which avoids the exec restriction.",
            plannedPhase = "Phase 6"
        ),
        RuntimeInfo(
            kind = "MARIADB",
            displayName = "MariaDB (MySQL-compatible)",
            supportNote = "Evaluation only. A full MariaDB server on unrooted Android is unproven; no MySQL compatibility is claimed.",
            plannedPhase = "Phase 6"
        )
    )
}
