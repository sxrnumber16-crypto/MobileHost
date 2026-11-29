package com.mobilehost.app.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mobilehost.app.core.common.DeviceMetrics
import com.mobilehost.app.core.common.DeviceMetricsProvider
import com.mobilehost.app.core.common.GatewayState
import com.mobilehost.app.core.common.HostingState
import com.mobilehost.app.core.logging.AppLogger
import com.mobilehost.app.core.logging.LogEntry
import com.mobilehost.app.feature.projects.ProjectRepository
import com.mobilehost.app.gateway.GatewayClient
import com.mobilehost.app.hosting.HostingController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DashboardUiState(
    val hostingState: HostingState = HostingState.Stopped,
    val metrics: DeviceMetrics? = null,
    val totalProjects: Int = 0,
    val runningProjects: Int = 0,
    val gatewayState: GatewayState = GatewayState.NotConfigured,
    val recentLogs: List<LogEntry> = emptyList()
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val hostingController: HostingController,
    private val metricsProvider: DeviceMetricsProvider,
    projectRepository: ProjectRepository,
    gatewayClient: GatewayClient,
    logger: AppLogger
) : ViewModel() {

    private val metricsFlow = kotlinx.coroutines.flow.MutableStateFlow<DeviceMetrics?>(null)

    private val baseState = combine(
        hostingController.state,
        metricsFlow,
        projectRepository.projectCount,
        projectRepository.runningCount,
        logger.entries
    ) { hosting, metrics, total, running, logs ->
        DashboardUiState(
            hostingState = hosting,
            metrics = metrics,
            totalProjects = total,
            runningProjects = running,
            recentLogs = logs.takeLast(5).reversed()
        )
    }

    // Phase 4: the gateway line shows the real tunnel client state.
    val uiState: StateFlow<DashboardUiState> = combine(
        baseState,
        gatewayClient.state
    ) { base, gatewayState -> base.copy(gatewayState = gatewayState) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUiState())

    init {
        // Real metrics, sampled while the dashboard is subscribed.
        viewModelScope.launch {
            while (isActive) {
                metricsFlow.value = metricsProvider.currentMetrics()
                delay(3_000)
            }
        }
    }
}
