package com.mobilehost.app.hosting

import com.mobilehost.app.core.common.HostingState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Process-wide hosting state, owned by HostingService and observed by
 * the UI. Phase 1 covers the service lifecycle and state publication;
 * the HTTP server itself starts in Phase 2 and will be supervised here.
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
