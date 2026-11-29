package com.mobilehost.app

import com.mobilehost.app.core.server.RestartPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for the Phase 3 bounded automatic-restart policy. */
class RestartPolicyTest {

    @Test
    fun `backoff delays are 2s then 5s then 15s`() {
        val policy = RestartPolicy()
        assertEquals(2_000L, policy.nextRestartDelayMillis())
        assertEquals(5_000L, policy.nextRestartDelayMillis())
        assertEquals(15_000L, policy.nextRestartDelayMillis())
        assertEquals(3, policy.restartsUsed)
    }

    @Test
    fun `policy is exhausted after three restarts`() {
        val policy = RestartPolicy()
        repeat(RestartPolicy.MAX_RESTARTS) { policy.nextRestartDelayMillis() }
        assertTrue(policy.isExhausted)
        assertNull(policy.nextRestartDelayMillis())
        // Asking again must not resurrect the budget.
        assertNull(policy.nextRestartDelayMillis())
        assertEquals(RestartPolicy.MAX_RESTARTS, policy.restartsUsed)
    }

    @Test
    fun `not exhausted before the third restart`() {
        val policy = RestartPolicy()
        assertFalse(policy.isExhausted)
        policy.nextRestartDelayMillis()
        policy.nextRestartDelayMillis()
        assertFalse(policy.isExhausted)
    }

    @Test
    fun `manual start reset restores the full budget`() {
        val policy = RestartPolicy()
        repeat(RestartPolicy.MAX_RESTARTS) { policy.nextRestartDelayMillis() }
        assertTrue(policy.isExhausted)

        policy.reset()

        assertFalse(policy.isExhausted)
        assertEquals(0, policy.restartsUsed)
        assertEquals(2_000L, policy.nextRestartDelayMillis())
    }
}
