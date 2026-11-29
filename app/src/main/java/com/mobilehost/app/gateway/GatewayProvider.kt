package com.mobilehost.app.gateway

import com.mobilehost.app.core.common.GatewayState
import kotlinx.coroutines.flow.StateFlow

/**
 * Provider-independent gateway contract (PRD FR-070…FR-080).
 * A gateway only routes public traffic to this device; it never hosts
 * the site itself. Implementations must verify a connection before
 * reporting Connected, and must never embed provider secrets in code —
 * credentials live in Keystore-backed storage.
 */
interface GatewayProvider {
    /** AUTOMATIC or MANUAL */
    val kind: String
    val state: StateFlow<GatewayState>

    suspend fun configure(values: Map<String, String>): Result<Unit>
    suspend fun connect(): Result<Unit>
    suspend fun disconnect(): Result<Unit>
    suspend fun reconnect(): Result<Unit>
    suspend fun registerRoute(hostname: String, projectId: String, internalPort: Int): Result<Unit>
    suspend fun removeRoute(hostname: String): Result<Unit>
    suspend fun verifyRoute(hostname: String): Result<Boolean>
}

/**
 * Honest placeholder for the provider abstraction: no automatic
 * provider is configured, so every operation fails with a clear
 * reason instead of faking a connection. The supported Phase 4
 * gateway is the manual tunnel in [GatewayClient], which the Gateway
 * and Domain screens drive directly.
 */
class UnconfiguredGatewayProvider : GatewayProvider {
    override val kind: String = "NONE"
    override val state: StateFlow<GatewayState> =
        kotlinx.coroutines.flow.MutableStateFlow(GatewayState.NotConfigured)

    private fun notConfigured(): Result<Nothing> =
        Result.failure(
            IllegalStateException(
                "No automatic gateway provider configured — use the manual gateway in Gateway Manager"
            )
        )

    override suspend fun configure(values: Map<String, String>): Result<Unit> = notConfigured()
    override suspend fun connect(): Result<Unit> = notConfigured()
    override suspend fun disconnect(): Result<Unit> = Result.success(Unit)
    override suspend fun reconnect(): Result<Unit> = notConfigured()
    override suspend fun registerRoute(hostname: String, projectId: String, internalPort: Int): Result<Unit> =
        notConfigured()
    override suspend fun removeRoute(hostname: String): Result<Unit> = notConfigured()
    override suspend fun verifyRoute(hostname: String): Result<Boolean> =
        Result.success(false)
}
