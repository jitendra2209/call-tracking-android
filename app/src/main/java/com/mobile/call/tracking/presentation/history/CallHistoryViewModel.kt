package com.mobile.call.tracking.presentation.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.DateRangeFilter
import com.mobile.call.tracking.domain.model.SimSelection
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.domain.repository.CallLogRepository
import com.mobile.call.tracking.tracking.CallTrackingManager
import com.mobile.call.tracking.tracking.TrackingStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class CallHistoryFilter(val label: String) {
    ALL("All"),
    INCOMING("Incoming"),
    OUTGOING("Outgoing"),
    MISSED("Missed"),
    REJECTED("Rejected");

    fun matches(callType: CallType): Boolean = when (this) {
        ALL -> true
        INCOMING -> callType == CallType.INCOMING
        OUTGOING -> callType == CallType.OUTGOING
        MISSED -> callType == CallType.MISSED
        REJECTED -> callType == CallType.REJECTED
    }
}

data class CallHistoryUiState(
    val calls: List<CallLog> = emptyList(),
    val searchQuery: String = "",
    val selectedFilter: CallHistoryFilter = CallHistoryFilter.ALL,
    val selectedDateRange: DateRangeFilter? = null,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val hasCallLogPermission: Boolean = false,
    val errorMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class CallHistoryViewModel @Inject constructor(
    private val callLogRepository: CallLogRepository,
    private val appSettingsRepository: AppSettingsRepository,
    private val callTrackingManager: CallTrackingManager
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val selectedFilter = MutableStateFlow(CallHistoryFilter.ALL)
    private val selectedDateRange = MutableStateFlow<DateRangeFilter?>(null)

    private val callsStream = combine(
        searchQuery,
        selectedFilter,
        selectedDateRange
    ) { query, filter, dateRange ->
        Triple(query, filter, dateRange)
    }.flatMapLatest { (query, filter, dateRange) ->
        combine(
            callLogRepository.searchCalls(query),
            appSettingsRepository.observeSettings()
        ) { list, settings ->
            val enforceSimFilter = settings.selectedSim != SimSelection.BOTH
            val filtered = list
                .filter { call ->
                    filter.matches(call.callType) &&
                        (dateRange == null || dateRange.containsTimestamp(call.callTimestamp)) &&
                        (!enforceSimFilter || settings.selectedSim.matchesSimSlot(call.simSlot))
                }
                .sortedByDescending { it.callTimestamp }
            CallsLoadResult.Success(filtered) as CallsLoadResult
        }.catch { throwable ->
            emit(CallsLoadResult.Error(throwable.message ?: "Unable to load call history."))
        }
    }

    val uiState: StateFlow<CallHistoryUiState> = combine(
        callsStream,
        searchQuery,
        selectedFilter,
        selectedDateRange,
        callTrackingManager.trackingStatus
    ) { loadResult, query, filter, dateRange, tracking: TrackingStatus ->
        when (loadResult) {
            is CallsLoadResult.Success -> CallHistoryUiState(
                calls = loadResult.calls,
                searchQuery = query,
                selectedFilter = filter,
                selectedDateRange = dateRange,
                isLoading = false,
                isRefreshing = tracking.isReconciling,
                hasCallLogPermission = tracking.hasCallLogPermission,
                errorMessage = null
            )

            is CallsLoadResult.Error -> CallHistoryUiState(
                calls = emptyList(),
                searchQuery = query,
                selectedFilter = filter,
                selectedDateRange = dateRange,
                isLoading = false,
                isRefreshing = tracking.isReconciling,
                hasCallLogPermission = tracking.hasCallLogPermission,
                errorMessage = loadResult.message
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CallHistoryUiState()
    )

    fun onSearchQueryChanged(query: String) {
        searchQuery.value = query
    }

    fun onFilterSelected(filter: CallHistoryFilter) {
        selectedFilter.value = filter
    }

    fun setDateRangeFilter(dateRange: DateRangeFilter?) {
        selectedDateRange.value = dateRange
    }

    fun refresh() {
        viewModelScope.launch {
            callTrackingManager.reconcileNow(reason = "manual_refresh")
        }
    }

    private sealed interface CallsLoadResult {
        data class Success(val calls: List<CallLog>) : CallsLoadResult
        data class Error(val message: String) : CallsLoadResult
    }
}
