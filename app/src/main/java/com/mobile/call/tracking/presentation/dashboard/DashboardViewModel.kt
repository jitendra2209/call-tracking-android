package com.mobile.call.tracking.presentation.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mobile.call.tracking.domain.model.DashboardStats
import com.mobile.call.tracking.domain.model.DashboardStatsCalculator
import com.mobile.call.tracking.domain.model.DateRangeFilter
import com.mobile.call.tracking.domain.model.SimSelection
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.domain.repository.CallLogRepository
import com.mobile.call.tracking.tracking.CallLogImportResult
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
    val isLoading: Boolean = true,
    val refreshSnackbarMessage: String? = null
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
    private val refreshSnackbarMessage = MutableStateFlow<String?>(null)

    private val uiFlagsFlow = combine(
        locationPermissionState,
        selectedDateRangeState,
        refreshSnackbarMessage
    ) { hasLocation, dateRange, refreshMsg ->
        Triple(hasLocation, dateRange, refreshMsg)
    }

    val uiState: StateFlow<DashboardUiState> = combine(
        callLogRepository.observeAllCalls(),
        appSettingsRepository.observeSettings(),
        callTrackingManager.trackingStatus,
        uiFlagsFlow
    ) { calls, settings, tracking, (hasLocation, dateRange, refreshMsg) ->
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
            isLoading = false,
            refreshSnackbarMessage = refreshMsg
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
            refreshSnackbarMessage.value = when (
                val result = callTrackingManager.reconcileNow(reason = "manual_refresh")
            ) {
                is CallLogImportResult.Success -> when {
                    result.importedCount > 0 && result.updatedCount > 0 ->
                        "Refreshed: ${result.importedCount} new, ${result.updatedCount} updated."
                    result.importedCount > 0 ->
                        "Refreshed: ${result.importedCount} new call(s) found."
                    result.updatedCount > 0 ->
                        "Refreshed: ${result.updatedCount} call(s) updated."
                    else ->
                        "Refreshed: Up to date (${result.totalReadCount} checked)."
                }

                CallLogImportResult.PermissionDenied ->
                    "Call log permission is required to refresh call history."

                is CallLogImportResult.Error ->
                    "Refresh failed: ${result.message}"
            }
        }
    }

    fun consumeRefreshSnackbar() {
        refreshSnackbarMessage.value = null
    }

    fun setDateRangeFilter(dateRange: DateRangeFilter?) {
        selectedDateRangeState.value = dateRange
    }
}
