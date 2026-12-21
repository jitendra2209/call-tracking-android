package com.mobile.call.tracking.presentation.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mobile.call.tracking.domain.model.SyncSummary
import com.mobile.call.tracking.domain.repository.CallSyncRepository
import com.mobile.call.tracking.domain.repository.SyncExecutionState
import com.mobile.call.tracking.tracking.SyncStatusStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SyncButtonPhase {
    IDLE,
    SYNCING,
    SUCCESS,
    FAILED
}

data class CallSyncUiState(
    val summary: SyncSummary = SyncSummary(),
    val executionState: SyncExecutionState = SyncExecutionState(),
    val lastWebhookSyncMillis: Long? = null,
    val syncButtonPhase: SyncButtonPhase = SyncButtonPhase.IDLE
)

@HiltViewModel
class CallSyncViewModel @Inject constructor(
    private val callSyncRepository: CallSyncRepository,
    syncStatusStore: SyncStatusStore
) : ViewModel() {

    private val _syncButtonPhase = MutableStateFlow(SyncButtonPhase.IDLE)
    private var resetJob: Job? = null

    val uiState: StateFlow<CallSyncUiState> = combine(
        callSyncRepository.observeSyncSummary(),
        callSyncRepository.syncExecutionState,
        syncStatusStore.lastWebhookSyncMillis,
        _syncButtonPhase
    ) { summary, execution, lastWebhookSync, buttonPhase ->
        CallSyncUiState(
            summary = summary,
            executionState = execution,
            lastWebhookSyncMillis = lastWebhookSync,
            syncButtonPhase = if (execution.isSyncing) SyncButtonPhase.SYNCING else buttonPhase
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CallSyncUiState()
    )

    fun syncNow() {
        if (uiState.value.executionState.isSyncing || _syncButtonPhase.value == SyncButtonPhase.SYNCING) {
            return
        }
        resetJob?.cancel()
        viewModelScope.launch {
            _syncButtonPhase.value = SyncButtonPhase.SYNCING
            val outcomePhase = try {
                val result = callSyncRepository.syncAllPending()
                val hadFailure = (result.metadataFailed + result.recordingsFailed) > 0
                if (hadFailure) SyncButtonPhase.FAILED else SyncButtonPhase.SUCCESS
            } catch (_: Exception) {
                SyncButtonPhase.FAILED
            }

            _syncButtonPhase.value = outcomePhase
            resetJob = launch {
                delay(FEEDBACK_RESET_DELAY_MS)
                _syncButtonPhase.value = SyncButtonPhase.IDLE
            }
        }
    }

    fun retryCallSync(eventId: String) {
        if (uiState.value.executionState.isSyncing) return
        viewModelScope.launch {
            callSyncRepository.retryCallSync(eventId)
        }
    }

    companion object {
        const val FEEDBACK_RESET_DELAY_MS = 3_000L
    }
}
