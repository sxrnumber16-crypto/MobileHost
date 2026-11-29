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
 * The honest runtime registry — static descriptions only. STATIC has
 * a working engine (Phase 2: the embedded Kotlin HTTP server in
 * core/server). Since Phase 5/6, the live install/verification
 * status of PHP/Node/Python comes from [RuntimeManager] (real
 * .mhpack packages, real verification runs); the notes below stay
 * deliberately non-committal and no status is claimed here.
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
            supportNote = "Provided as a user-installed .mhpack package (Phase 5). Live status — not installed / unverified / verified / failed — is reported by RuntimeManager from real runs; nothing is claimed here.",
            plannedPhase = "Phase 5"
        ),
        RuntimeInfo(
            kind = "NODE",
            displayName = "Node.js",
            supportNote = "Provided as a user-installed .mhpack package (Phase 5). Official binaries target glibc, not Android's bionic libc, so a package must be an Android-compatible build; live status comes from RuntimeManager.",
            plannedPhase = "Phase 5"
        ),
        RuntimeInfo(
            kind = "PYTHON",
            displayName = "Python",
            supportNote = "Provided as a user-installed .mhpack package on the same subsystem as PHP/Node (Phase 6). Live status comes from RuntimeManager; no execution is claimed until a verification run passes.",
            plannedPhase = "Phase 6"
        ),
        RuntimeInfo(
            kind = "MARIADB",
            displayName = "MariaDB (MySQL-compatible)",
            supportNote = "Feasibility concluded in Phase 6: NOT SUPPORTED. No bionic-compatible server build can run inside the app on current Android; SQLite is the supported local database.",
            plannedPhase = "Phase 6"
        )
    )
}
