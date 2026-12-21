package com.mobile.call.tracking.presentation.navigation

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.Recording
import com.mobile.call.tracking.domain.repository.CallLogRepository
import com.mobile.call.tracking.recording.importer.RecordingImportManager
import com.mobile.call.tracking.recording.importer.SharedImportOutcome
import com.mobile.call.tracking.tracking.CallTrackingManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface ShareImportUiState {
    data object Idle : ShareImportUiState
    data object Importing : ShareImportUiState

    data class NeedsCallSelection(
        val pendingRecording: Recording,
        val originalDisplayName: String?,
        val recentCalls: List<CallLog>
    ) : ShareImportUiState

    data class Attached(
        val callEventId: String,
        val message: String
    ) : ShareImportUiState

    data class Error(val message: String) : ShareImportUiState
}

@HiltViewModel
class ShareImportViewModel @Inject constructor(
    private val callTrackingManager: CallTrackingManager,
    private val callLogRepository: CallLogRepository,
    private val recordingImportManager: RecordingImportManager
) : ViewModel() {

    private val _uiState = MutableStateFlow<ShareImportUiState>(ShareImportUiState.Idle)
    val uiState: StateFlow<ShareImportUiState> = _uiState.asStateFlow()

    fun handleSharedAudio(uri: Uri) {
        viewModelScope.launch {
            // Cancel any unconfirmed temporary copy before starting a new import
            val previous = _uiState.value
            if (previous is ShareImportUiState.NeedsCallSelection) {
                recordingImportManager.cancelPendingImport(previous.pendingRecording)
            }

            _uiState.value = ShareImportUiState.Importing

            // Ensure the latest call from the dialer is synced into Room before matching
            if (callTrackingManager.trackingStatus.value.hasCallLogPermission) {
                callTrackingManager.reconcileNow(reason = "share_import")
            }

            _uiState.value = when (val outcome = recordingImportManager.prepareSharedImport(uri)) {
                is SharedImportOutcome.Attached -> {
                    val label = outcome.originalDisplayName ?: "recording"
                    ShareImportUiState.Attached(
                        callEventId = outcome.callEventId,
                        message = "Imported \"$label\" and matched to call."
                    )
                }

                is SharedImportOutcome.NeedsCallSelection -> {
                    val answerableCalls = callLogRepository.getRecentCalls(MAX_RECENT_CALLS)
                        .filter { it.callType == CallType.INCOMING || it.callType == CallType.OUTGOING }
                    ShareImportUiState.NeedsCallSelection(
                        pendingRecording = outcome.pendingRecording,
                        originalDisplayName = outcome.originalDisplayName,
                        recentCalls = answerableCalls
                    )
                }

                is SharedImportOutcome.InvalidFile -> ShareImportUiState.Error(outcome.reason)
                SharedImportOutcome.PermissionDenied -> ShareImportUiState.Error(
                    "Permission denied reading the shared audio file."
                )

                SharedImportOutcome.FileNotFound -> ShareImportUiState.Error(
                    "The shared audio file could not be found."
                )

                is SharedImportOutcome.Error -> ShareImportUiState.Error(outcome.message)
            }
        }
    }

    fun selectCallForPendingImport(callEventId: String) {
        val current = _uiState.value
        if (current !is ShareImportUiState.NeedsCallSelection) return

        viewModelScope.launch {
            val attached = recordingImportManager.finalizePendingImport(
                pendingRecording = current.pendingRecording,
                callEventId = callEventId
            )
            _uiState.value = if (attached) {
                val label = current.originalDisplayName ?: "recording"
                ShareImportUiState.Attached(
                    callEventId = callEventId,
                    message = "Imported \"$label\" and attached to call."
                )
            } else {
                ShareImportUiState.Error("Selected call no longer exists.")
            }
        }
    }

    fun cancelPendingImport() {
        val current = _uiState.value
        if (current is ShareImportUiState.NeedsCallSelection) {
            viewModelScope.launch {
                recordingImportManager.cancelPendingImport(current.pendingRecording)
            }
        }
        _uiState.value = ShareImportUiState.Idle
    }

    fun consumeResult() {
        _uiState.value = ShareImportUiState.Idle
    }

    private companion object {
        const val MAX_RECENT_CALLS = 100
    }
}
