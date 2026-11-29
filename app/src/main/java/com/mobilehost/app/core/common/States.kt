package com.mobilehost.app.core.common

/** Typed hosting lifecycle state. The UI renders exactly this — never a guess. */
sealed interface HostingState {
    data object Stopped : HostingState
    data object Starting : HostingState
    data class Running(val sinceMillis: Long) : HostingState
    data class Degraded(val reason: String) : HostingState
    data class Error(val reason: String) : HostingState
}

/** Typed runtime state. "Installed" is only reported after real verification. */
sealed interface RuntimeState {
    data object NotInstalled : RuntimeState
    data class Installing(val progressPercent: Int?) : RuntimeState
    data class Installed(val version: String) : RuntimeState
    data class Incompatible(val reason: String) : RuntimeState
    data class Running(val pid: Int) : RuntimeState
    data object Stopped : RuntimeState
    data class Crashed(val exitCode: Int?) : RuntimeState
}

/** Typed gateway state, always reported separately from local hosting state. */
sealed interface GatewayState {
    data object NotConfigured : GatewayState
    data object Disconnected : GatewayState
    data object Connecting : GatewayState

    /**
     * A real tunnel handshake completed. [publicRoutes] maps route
     * name → public URL exactly as the gateway reported it in
     * register_ack. A route appears in [verifiedRoutes] only after the
     * gateway's health-check request for it has round-tripped through
     * the tunnel and been answered; [healthConfirmed] is true once at
     * least one such round-trip has completed. Nothing here is set by
     * a timer or assumed — every field comes from a real frame.
     */
    data class Connected(
        val endpoint: String,
        val publicRoutes: Map<String, String> = emptyMap(),
        val verifiedRoutes: Set<String> = emptySet(),
        val healthConfirmed: Boolean = false
    ) : GatewayState

    data class Reconnecting(val attempt: Int) : GatewayState
    data class Error(val reason: String) : GatewayState
}

/** Project runtime kinds MobileHost knows about. Support level lives in the runtime registry. */
enum class ProjectType { STATIC, PHP, NODE, PYTHON }

enum class ProjectStatus { STOPPED, STARTING, RUNNING, ERROR }
