package com.mobile.call.tracking.presentation.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mobile.call.tracking.data.remote.api.EndpointReachabilityChecker
import com.mobile.call.tracking.data.remote.api.WebhookEndpointConfig
import com.mobile.call.tracking.domain.model.SyncSummary
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.domain.repository.CallSyncRepository
import com.mobile.call.tracking.domain.repository.SyncExecutionState
import com.mobile.call.tracking.tracking.CallTrackingManager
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
    val syncButtonPhase: SyncButtonPhase = SyncButtonPhase.IDLE,
    val errorSnackbarMessage: String? = null,
    val infoSnackbarMessage: String? = null
)

@HiltViewModel
class CallSyncViewModel @Inject constructor(
    private val callSyncRepository: CallSyncRepository,
    private val callTrackingManager: CallTrackingManager,
    private val appSettingsRepository: AppSettingsRepository,
    private val endpointReachabilityChecker: EndpointReachabilityChecker,
    syncStatusStore: SyncStatusStore
) : ViewModel() {

    private val _syncButtonPhase = MutableStateFlow(SyncButtonPhase.IDLE)
    private val _errorSnackbarMessage = MutableStateFlow<String?>(null)
    private val _infoSnackbarMessage = MutableStateFlow<String?>(null)
    private var resetJob: Job? = null

    private val feedbackFlow = combine(
        _syncButtonPhase,
        _errorSnackbarMessage,
        _infoSnackbarMessage
    ) { phase, errorMsg, infoMsg ->
        Triple(phase, errorMsg, infoMsg)
    }

    val uiState: StateFlow<CallSyncUiState> = combine(
        callSyncRepository.observeSyncSummary(),
        callSyncRepository.syncExecutionState,
        syncStatusStore.lastWebhookSyncMillis,
        feedbackFlow
    ) { summary, execution, lastWebhookSync, (buttonPhase, errorMessage, infoMessage) ->
        CallSyncUiState(
            summary = summary,
            executionState = execution,
            lastWebhookSyncMillis = lastWebhookSync,
            syncButtonPhase = if (execution.isSyncing) SyncButtonPhase.SYNCING else buttonPhase,
            errorSnackbarMessage = errorMessage,
            infoSnackbarMessage = infoMessage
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
            _errorSnackbarMessage.value = null
            _infoSnackbarMessage.value = null
            val outcomePhase = try {
                if (callTrackingManager.trackingStatus.value.hasCallLogPermission &&
                    !callTrackingManager.isSimSelectionPending()
                ) {
                    callTrackingManager.reconcileNow(reason = "sync_now")
                }
                val result = callSyncRepository.syncAllPending()
                val hadFailure = (result.metadataFailed + result.recordingsFailed) > 0
                val didSyncItems = (result.metadataSynced + result.recordingsSynced) > 0
                when {
                    hadFailure -> {
                        val detail = result.lastErrorMessage?.takeIf { it.isNotBlank() }
                            ?: result.summaryMessage
                        _errorSnackbarMessage.value = "Sync failed: $detail"
                        SyncButtonPhase.FAILED
                    }

                    didSyncItems -> {
                        _infoSnackbarMessage.value = result.summaryMessage
                        SyncButtonPhase.SUCCESS
                    }

                    else -> {
                        val settings = appSettingsRepository.getSettings()
                        val webhookUrl = WebhookEndpointConfig.buildWebhookUrl(
                            baseUrl = settings.apiBaseUrl,
                            endpoint = settings.apiEndpoint
                        )
                        val audioUrl = WebhookEndpointConfig.buildAudioUploadUrl(
                            baseUrl = settings.apiBaseUrl,
                            audioEndpoint = settings.audioUploadEndpoint
                        )
                        val probeError = endpointReachabilityChecker.checkEndpoints(
                            webhookUrl = webhookUrl,
                            audioUploadUrl = audioUrl
                        )
                        if (probeError != null) {
                            _errorSnackbarMessage.value = "Sync failed: $probeError"
                            SyncButtonPhase.FAILED
                        } else {
                            _infoSnackbarMessage.value = "Up to date — no pending calls to sync."
                            SyncButtonPhase.IDLE
                        }
                    }
                }
            } catch (e: Exception) {
                _errorSnackbarMessage.value = "Sync failed: ${e.message ?: "Unexpected error."}"
                SyncButtonPhase.FAILED
            }

            _syncButtonPhase.value = outcomePhase
            if (outcomePhase != SyncButtonPhase.IDLE) {
                resetJob = launch {
                    delay(FEEDBACK_RESET_DELAY_MS)
                    _syncButtonPhase.value = SyncButtonPhase.IDLE
                }
            }
        }
    }

    fun consumeErrorSnackbar() {
        _errorSnackbarMessage.value = null
    }

    fun consumeInfoSnackbar() {
        _infoSnackbarMessage.value = null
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
