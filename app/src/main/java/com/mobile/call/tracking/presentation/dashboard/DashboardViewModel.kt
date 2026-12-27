package com.mobile.call.tracking.presentation.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mobile.call.tracking.domain.model.DashboardStats
import com.mobile.call.tracking.domain.model.DashboardStatsCalculator
import com.mobile.call.tracking.domain.model.DateRangeFilter
import com.mobile.call.tracking.domain.model.SimSelection
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.domain.repository.CallLogRepository
import com.mobile.call.tracking.tracking.CallTrackingManager
import com.mobile.call.tracking.tracking.TrackingStatus
import com.mobile.call.tracking.tracking.location.CallLocationProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DashboardUiState(
    val stats: DashboardStats = DashboardStats(),
    val selectedDateRange: DateRangeFilter? = null,
    val trackingStatus: TrackingStatus = TrackingStatus(),
    val hasLocationPermission: Boolean = false,
    val isLoading: Boolean = true
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    callLogRepository: CallLogRepository,
    appSettingsRepository: AppSettingsRepository,
    private val callTrackingManager: CallTrackingManager,
    private val callLocationProvider: CallLocationProvider
) : ViewModel() {

    private val locationPermissionState = MutableStateFlow(callLocationProvider.hasLocationPermission())
    private val selectedDateRangeState = MutableStateFlow<DateRangeFilter?>(null)

    val uiState: StateFlow<DashboardUiState> = combine(
        callLogRepository.observeAllCalls(),
        appSettingsRepository.observeSettings(),
        callTrackingManager.trackingStatus,
        locationPermissionState,
        selectedDateRangeState
    ) { calls, settings, tracking, hasLocation, dateRange ->
        val visibleCalls = if (settings.selectedSim != SimSelection.BOTH) {
            calls.filter { settings.selectedSim.matchesSimSlot(it.simSlot) }
        } else {
            calls
        }
        DashboardUiState(
            stats = DashboardStatsCalculator.calculate(
                calls = visibleCalls,
                dateRange = dateRange
            ),
            selectedDateRange = dateRange,
            trackingStatus = tracking,
            hasLocationPermission = hasLocation,
            isLoading = false
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = DashboardUiState(
            hasLocationPermission = callLocationProvider.hasLocationPermission()
        )
    )

    fun refreshPermissionStatus() {
        callTrackingManager.onPermissionChanged()
        locationPermissionState.value = callLocationProvider.hasLocationPermission()
    }

    fun refreshCallHistory() {
        viewModelScope.launch {
            callTrackingManager.reconcileNow(reason = "manual_refresh")
        }
    }

    fun setDateRangeFilter(dateRange: DateRangeFilter?) {
        selectedDateRangeState.value = dateRange
    }
}
