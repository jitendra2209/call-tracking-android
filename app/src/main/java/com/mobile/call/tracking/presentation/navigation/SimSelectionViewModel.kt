package com.mobile.call.tracking.presentation.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mobile.call.tracking.domain.model.SimSelection
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.tracking.CallTrackingManager
import com.mobile.call.tracking.tracking.SimInfoProvider
import com.mobile.call.tracking.tracking.SimSlotInfo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SimSelectionUiState(
    val shouldShowDialog: Boolean = false,
    val activeSims: List<SimSlotInfo> = emptyList(),
    val currentSelection: SimSelection = SimSelection.BOTH
)

@HiltViewModel
class SimSelectionViewModel @Inject constructor(
    private val simInfoProvider: SimInfoProvider,
    private val appSettingsRepository: AppSettingsRepository,
    private val callTrackingManager: CallTrackingManager
) : ViewModel() {

    private val simRefreshTrigger = MutableStateFlow(0)

    val uiState: StateFlow<SimSelectionUiState> = combine(
        callTrackingManager.trackingStatus,
        appSettingsRepository.observeSettings(),
        simRefreshTrigger
    ) { tracking, settings, _ ->
        val sims = if (tracking.hasPhoneStatePermission) {
            simInfoProvider.getActiveSims()
        } else {
            emptyList()
        }
        val showDialog = tracking.hasPhoneStatePermission &&
            sims.size >= 2 &&
            !settings.simSelectionPrompted

        SimSelectionUiState(
            shouldShowDialog = showDialog,
            activeSims = sims,
            currentSelection = settings.selectedSim
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SimSelectionUiState()
    )

    fun refreshSims() {
        simRefreshTrigger.value += 1
    }

    fun confirmSimSelection(
        selection: SimSelection,
        sim1Number: String?,
        sim2Number: String?
    ) {
        viewModelScope.launch {
            appSettingsRepository.updateSimCustomNumbers(sim1Number, sim2Number)
            appSettingsRepository.updateSimSelection(selection, prompted = true)
            callTrackingManager.startTrackingIfPermitted()
            callTrackingManager.reconcileNow(reason = "sim_selected")
        }
    }
}
