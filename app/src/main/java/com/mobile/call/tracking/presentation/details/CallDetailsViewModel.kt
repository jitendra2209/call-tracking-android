package com.mobile.call.tracking.presentation.details

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mobile.call.tracking.core.di.IoDispatcher
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.Recording
import com.mobile.call.tracking.domain.repository.CallLogRepository
import com.mobile.call.tracking.domain.repository.CallSyncRepository
import com.mobile.call.tracking.recording.RecordingCapability
import com.mobile.call.tracking.recording.RecordingDiscoveryManager
import com.mobile.call.tracking.recording.RecordingDiscoveryResult
import com.mobile.call.tracking.recording.RecordingFileValidator
import com.mobile.call.tracking.recording.RecordingManager
import com.mobile.call.tracking.recording.RecordingPlaybackManager
import com.mobile.call.tracking.recording.RecordingPlaybackState
import com.mobile.call.tracking.recording.importer.RecordingImportManager
import com.mobile.call.tracking.recording.importer.RecordingImportResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RecordingItemUi(
    val recording: Recording,
    val hasValidFile: Boolean
)

data class CallDetailsUiState(
    val isLoading: Boolean = true,
    val call: CallLog? = null,
    val recordings: List<RecordingItemUi> = emptyList(),
    val capability: RecordingCapability? = null,
    val playbackState: RecordingPlaybackState = RecordingPlaybackState(),
    val isScanningOrImporting: Boolean = false,
    val isDeleting: Boolean = false,
    val isRetryingSync: Boolean = false,
    val actionMessage: String? = null,
    val errorSnackbarMessage: String? = null
)

@HiltViewModel
class CallDetailsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    callLogRepository: CallLogRepository,
    private val callSyncRepository: CallSyncRepository,
    private val recordingManager: RecordingManager,
    private val recordingDiscoveryManager: RecordingDiscoveryManager,
    private val recordingImportManager: RecordingImportManager,
    private val recordingFileValidator: RecordingFileValidator,
    private val playbackManager: RecordingPlaybackManager,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : ViewModel() {

    private val eventId: String = Uri.decode(savedStateHandle.get<String>(ARG_EVENT_ID).orEmpty())
    private val isScanningOrImporting = MutableStateFlow(false)
    private val isDeleting = MutableStateFlow(false)
    private val isRetryingSync = MutableStateFlow(false)
    private val actionMessage = MutableStateFlow<String?>(null)
    private val errorSnackbarMessage = MutableStateFlow<String?>(null)

    private val capabilityFlow = flow {
        emit(recordingManager.getCapability())
    }.flowOn(ioDispatcher)

    private val validatedRecordings = recordingManager.observeRecordingsForCall(eventId)
        .map { list ->
            list.map { recording ->
                RecordingItemUi(
                    recording = recording,
                    hasValidFile = recordingFileValidator.hasValidPlayableFile(recording)
                )
            }
        }
        .flowOn(ioDispatcher)

    private val operationFlags = combine(
        isScanningOrImporting,
        isDeleting,
        isRetryingSync,
        actionMessage,
        errorSnackbarMessage
    ) { busy, deleting, retrying, message, errorMessage ->
        OperationFlags(busy, deleting, retrying, message, errorMessage)
    }

    val uiState: StateFlow<CallDetailsUiState> = combine(
        callLogRepository.observeCallByEventId(eventId),
        validatedRecordings,
        capabilityFlow,
        playbackManager.playbackState,
        operationFlags
    ) { call, recordings, capability, playback, flags ->
        CallDetailsUiState(
            isLoading = false,
            call = call,
            recordings = recordings,
            capability = capability,
            playbackState = playback,
            isScanningOrImporting = flags.busy,
            isDeleting = flags.deleting,
            isRetryingSync = flags.retryingSync,
            actionMessage = flags.message,
            errorSnackbarMessage = flags.errorMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CallDetailsUiState()
    )

    fun scanDeviceRecordings() {
        if (isScanningOrImporting.value) return
        viewModelScope.launch {
            isScanningOrImporting.value = true
            actionMessage.value = null
            try {
                actionMessage.value = when (
                    val result = recordingDiscoveryManager.scanAndImportRecordings()
                ) {
                    is RecordingDiscoveryResult.Success -> {
                        "Scan complete: ${result.importedMatchedCount} matched, " +
                            "${result.importedUnassignedCount} unassigned, " +
                            "${result.skippedDuplicateCount} already saved."
                    }

                    is RecordingDiscoveryResult.AccessUnavailable -> result.reason
                    is RecordingDiscoveryResult.Error -> result.message
                }
            } finally {
                isScanningOrImporting.value = false
            }
        }
    }

    fun importRecording(documentUri: Uri) {
        if (isScanningOrImporting.value) return
        viewModelScope.launch {
            isScanningOrImporting.value = true
            actionMessage.value = null
            try {
                actionMessage.value = when (
                    val result = recordingImportManager.importFromDocumentUri(documentUri, eventId)
                ) {
                    is RecordingImportResult.Success -> {
                        val name = result.originalDisplayName ?: "audio file"
                        "Imported \"$name\" into private storage."
                    }

                    is RecordingImportResult.InvalidFile -> result.reason
                    is RecordingImportResult.CallNotFound -> "Could not find this call record."
                    RecordingImportResult.PermissionDenied ->
                        "Permission/access unavailable for the selected file."
                    RecordingImportResult.FileNotFound ->
                        "Selected recording file could not be found."
                    is RecordingImportResult.Error -> result.message
                }
            } finally {
                isScanningOrImporting.value = false
            }
        }
    }

    fun retrySync() {
        if (isRetryingSync.value) return
        viewModelScope.launch {
            isRetryingSync.value = true
            actionMessage.value = null
            errorSnackbarMessage.value = null
            try {
                val result = callSyncRepository.retryCallSync(eventId)
                actionMessage.value = result.summaryMessage
                if ((result.metadataFailed + result.recordingsFailed) > 0) {
                    val detail = result.lastErrorMessage?.takeIf { it.isNotBlank() }
                        ?: result.summaryMessage
                    errorSnackbarMessage.value = "Sync failed: $detail"
                }
            } catch (e: Exception) {
                val message = e.message ?: "Unexpected error during sync."
                actionMessage.value = message
                errorSnackbarMessage.value = "Sync failed: $message"
            } finally {
                isRetryingSync.value = false
            }
        }
    }

    fun consumeErrorSnackbar() {
        errorSnackbarMessage.value = null
    }

    fun togglePlayPause(item: RecordingItemUi) {
        if (!item.hasValidFile) {
            actionMessage.value = "Recording file is missing or cannot be accessed."
            return
        }
        playbackManager.togglePlayPause(item.recording)
    }

    fun seekTo(positionMs: Long) {
        playbackManager.seekTo(positionMs)
    }

    fun deleteRecording(recordingId: String) {
        if (isDeleting.value) return
        viewModelScope.launch {
            isDeleting.value = true
            actionMessage.value = null
            try {
                playbackManager.stopIfPlaying(recordingId)
                val deleted = recordingManager.deleteRecording(recordingId)
                actionMessage.value = if (deleted) {
                    "App-owned recording copy removed. Any original dialer file on device storage was left untouched."
                } else {
                    "Recording could not be deleted."
                }
            } finally {
                isDeleting.value = false
            }
        }
    }

    override fun onCleared() {
        playbackManager.release()
        super.onCleared()
    }

    private data class OperationFlags(
        val busy: Boolean,
        val deleting: Boolean,
        val retryingSync: Boolean,
        val message: String?,
        val errorMessage: String?
    )

    companion object {
        const val ARG_EVENT_ID = "eventId"
    }
}
