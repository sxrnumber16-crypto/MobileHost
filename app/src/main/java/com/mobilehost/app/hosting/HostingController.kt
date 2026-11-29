package com.mobilehost.app.hosting

import com.mobilehost.app.core.common.HostingState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Process-wide hosting state, owned by HostingService and observed by
 * the UI. The service lifecycle is published here; the per-project HTTP
 * servers themselves are supervised by [ServerManager] (Phase 2).
 */
@Singleton
class HostingController @Inject constructor() {

    private val _state = MutableStateFlow<HostingState>(HostingState.Stopped)
    val state: StateFlow<HostingState> = _state.asStateFlow()

    fun onServiceStarting() {
        _state.value = HostingState.Starting
    }

    fun onServiceRunning() {
        _state.value = HostingState.Running(System.currentTimeMillis())
    }

    fun onServiceStopped() {
        _state.value = HostingState.Stopped
    }

    fun onServiceError(reason: String) {
        _state.value = HostingState.Error(reason)
    }
}
