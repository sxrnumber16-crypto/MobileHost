package com.mobilehost.app.core.server

/**
 * Bounded automatic-restart policy for one hosted project (Phase 3).
 *
 * Pure logic, deliberately free of Android imports and of any
 * wall-clock reads: the policy only counts attempts and hands out the
 * backoff delay for each one, so it is deterministically unit-testable.
 * The caller (ServerManager's watchdog) owns the actual waiting.
 *
 * Rules: at most [MAX_RESTARTS] automatic restarts, with backoff
 * delays of 2s, 5s and 15s before restarts 1, 2 and 3. Once the third
 * restart has been handed out, the policy is exhausted and
 * [nextRestartDelayMillis] returns null — the project is left stopped
 * and marked ERROR rather than being restarted forever. A manual start
 * by the user calls [reset] and earns a fresh budget.
 */
class RestartPolicy {

    /** Automatic restarts handed out since the last [reset]. */
    var restartsUsed: Int = 0
        private set

    /** True once every automatic restart has been used. */
    val isExhausted: Boolean get() = restartsUsed >= MAX_RESTARTS

    /**
     * Consumes one restart and returns the backoff delay (ms) to wait
     * before attempting it, or null when the policy is exhausted.
     */
    fun nextRestartDelayMillis(): Long? {
        if (isExhausted) return null
        val delay = BACKOFF_DELAYS_MILLIS[restartsUsed]
        restartsUsed++
        return delay
    }

    /** Manual start: forget every automatic restart used so far. */
    fun reset() {
        restartsUsed = 0
    }

    companion object {
        const val MAX_RESTARTS = 3

        /** Backoff before restart 1, 2 and 3 respectively. */
        val BACKOFF_DELAYS_MILLIS = listOf(2_000L, 5_000L, 15_000L)
    }
}
