package com.mobile.call.tracking.presentation.settings

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mobile.call.tracking.core.di.IoDispatcher
import com.mobile.call.tracking.data.remote.api.WebhookEndpointConfig
import com.mobile.call.tracking.domain.model.AppSettings
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.Recording
import com.mobile.call.tracking.domain.model.RecordingMode
import com.mobile.call.tracking.domain.model.SimSelection
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.domain.repository.CallLogRepository
import com.mobile.call.tracking.domain.repository.RecordingRepository
import com.mobile.call.tracking.recording.RecordingCapability
import com.mobile.call.tracking.recording.RecordingDiscoveryManager
import com.mobile.call.tracking.recording.RecordingDiscoveryResult
import com.mobile.call.tracking.recording.RecordingFileValidator
import com.mobile.call.tracking.recording.RecordingManager
import com.mobile.call.tracking.recording.RecordingPlaybackManager
import com.mobile.call.tracking.recording.RecordingPlaybackState
import com.mobile.call.tracking.recording.RecordingStorageStats
import com.mobile.call.tracking.recording.importer.RecordingImportManager
import com.mobile.call.tracking.recording.importer.RecordingImportResult
import com.mobile.call.tracking.tracking.CallTrackingManager
import com.mobile.call.tracking.tracking.SimInfoProvider
import com.mobile.call.tracking.tracking.SimSlotInfo
import com.mobile.call.tracking.tracking.SyncStatusStore
import com.mobile.call.tracking.tracking.TrackingStatus
import com.mobile.call.tracking.tracking.location.CallLocationProvider
import com.mobile.call.tracking.worker.CallSyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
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

data class UnassignedRecordingUi(
    val recording: Recording,
    val hasValidFile: Boolean
)

data class SettingsUiState(
    val trackingStatus: TrackingStatus = TrackingStatus(),
    val appSettings: AppSettings = AppSettings(),
    val recordingCapability: RecordingCapability? = null,
    val hasMediaAudioPermission: Boolean = false,
    val hasLocationPermission: Boolean = false,
    val hasFineLocationPermission: Boolean = false,
    val hasAuthorizedFolder: Boolean = false,
    val authorizedFolderLabel: String? = null,
    val lastRecordingScanMillis: Long? = null,
    val storageStats: RecordingStorageStats = RecordingStorageStats(0, 0L, ""),
    val unassignedRecordings: List<UnassignedRecordingUi> = emptyList(),
    val playbackState: RecordingPlaybackState = RecordingPlaybackState(),
    val recentCallsForImport: List<CallLog> = emptyList(),
    val isScanningOrImporting: Boolean = false,
    val recordingStatusMessage: String? = null,
    val appVersionName: String = "1.0",
    val activeSims: List<SimSlotInfo> = emptyList()
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val appSettingsRepository: AppSettingsRepository,
    callLogRepository: CallLogRepository,
    recordingRepository: RecordingRepository,
    private val callTrackingManager: CallTrackingManager,
    private val simInfoProvider: SimInfoProvider,
    private val recordingManager: RecordingManager,
    private val recordingDiscoveryManager: RecordingDiscoveryManager,
    private val recordingImportManager: RecordingImportManager,
    private val recordingFileValidator: RecordingFileValidator,
    private val playbackManager: RecordingPlaybackManager,
    private val callLocationProvider: CallLocationProvider,
    private val callSyncScheduler: CallSyncScheduler,
    private val syncStatusStore: SyncStatusStore,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : ViewModel() {

    private val appVersionName: String = resolveAppVersionName()
    private val isScanningOrImporting = MutableStateFlow(false)
    private val recordingStatusMessage = MutableStateFlow<String?>(null)
    private val mediaPermissionGranted = MutableStateFlow(recordingDiscoveryManager.hasMediaAudioPermission())
    private val locationPermissionState = MutableStateFlow(
        callLocationProvider.hasLocationPermission() to callLocationProvider.hasFineLocationPermission()
    )

    private val capabilityFlow = flow {
        emit(recordingManager.getCapability())
    }.flowOn(ioDispatcher)

    private val storageStatsFlow = recordingManager.observeAllRecordings()
        .combine(isScanningOrImporting) { _, _ ->
            recordingManager.getStorageStats()
        }
        .flowOn(ioDispatcher)

    private val unassignedFlow = recordingRepository.observeUnassignedRecordings()
        .map { list ->
            list.map { recording ->
                UnassignedRecordingUi(
                    recording = recording,
                    hasValidFile = recordingFileValidator.hasValidPlayableFile(recording)
                )
            }
        }
        .flowOn(ioDispatcher)

    private val recordingAccessFlow = combine(
        mediaPermissionGranted,
        locationPermissionState,
        syncStatusStore.authorizedRecordingTreeUri,
        syncStatusStore.lastRecordingScanMillis,
        storageStatsFlow
    ) { hasMediaPerm, (hasLoc, hasFine), treeUri, lastScan, storage ->
        RecordingAccessSnapshot(
            hasMediaAudioPermission = hasMediaPerm,
            hasLocationPermission = hasLoc,
            hasFineLocationPermission = hasFine,
            authorizedFolderUri = treeUri,
            lastRecordingScanMillis = lastScan,
            storageStats = storage
        )
    }

    private val baseStateFlow = combine(
        callTrackingManager.trackingStatus,
        appSettingsRepository.observeSettings(),
        capabilityFlow,
        recordingAccessFlow
    ) { tracking, settings, capability, access ->
        BaseSettingsSnapshot(
            trackingStatus = tracking,
            appSettings = settings,
            recordingCapability = capability,
            access = access
        )
    }

    private val statusFlagsFlow = combine(
        isScanningOrImporting,
        recordingStatusMessage
    ) { busy, message -> busy to message }

    val uiState: StateFlow<SettingsUiState> = combine(
        baseStateFlow,
        unassignedFlow,
        playbackManager.playbackState,
        callLogRepository.observeRecentCalls(MAX_CALL_LINK_CHOICES),
        statusFlagsFlow
    ) { base, unassigned, playback, recentCalls, (busy, message) ->
        SettingsUiState(
            trackingStatus = base.trackingStatus,
            appSettings = base.appSettings,
            recordingCapability = base.recordingCapability,
            hasMediaAudioPermission = base.access.hasMediaAudioPermission,
            hasLocationPermission = base.access.hasLocationPermission,
            hasFineLocationPermission = base.access.hasFineLocationPermission,
            hasAuthorizedFolder = recordingDiscoveryManager.hasAuthorizedFolder(),
            authorizedFolderLabel = base.access.authorizedFolderUri?.let { formatTreeUriLabel(it) },
            lastRecordingScanMillis = base.access.lastRecordingScanMillis,
            storageStats = base.access.storageStats,
            unassignedRecordings = unassigned,
            playbackState = playback,
            recentCallsForImport = recentCalls.filter {
                it.callType == CallType.INCOMING || it.callType == CallType.OUTGOING
            },
            isScanningOrImporting = busy,
            recordingStatusMessage = message,
            appVersionName = appVersionName,
            activeSims = if (base.trackingStatus.hasPhoneStatePermission) {
                simInfoProvider.getActiveSims()
            } else {
                emptyList()
            }
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SettingsUiState(appVersionName = appVersionName)
    )

    fun setSimSelection(selection: SimSelection) {
        viewModelScope.launch {
            appSettingsRepository.updateSimSelection(selection, prompted = true)
            callTrackingManager.reconcileNow(reason = "sim_changed")
            callSyncScheduler.enqueuePendingSync()
        }
    }

    fun saveSimCustomNumbers(sim1Number: String?, sim2Number: String?) {
        viewModelScope.launch {
            appSettingsRepository.updateSimCustomNumbers(sim1Number, sim2Number)
            recordingStatusMessage.value = "Updated user mobile number(s)."
            callTrackingManager.reconcileNow(reason = "user_number_updated")
        }
    }

    fun saveApiConfig(
        baseUrl: String,
        webhookEndpoint: String,
        audioUploadEndpoint: String
    ): Boolean {
        if (!WebhookEndpointConfig.isValidConfig(baseUrl, webhookEndpoint, audioUploadEndpoint)) {
            recordingStatusMessage.value = "Enter a valid http:// or https:// base URL and endpoints."
            return false
        }
        viewModelScope.launch {
            appSettingsRepository.updateApiEndpoint(
                baseUrl = baseUrl,
                webhookEndpoint = webhookEndpoint,
                audioUploadEndpoint = audioUploadEndpoint
            )
            recordingStatusMessage.value = "API configuration saved."
        }
        return true
    }

    fun resetApiConfig() {
        viewModelScope.launch {
            appSettingsRepository.updateApiEndpoint(
                baseUrl = WebhookEndpointConfig.DEFAULT_BASE_URL,
                webhookEndpoint = WebhookEndpointConfig.DEFAULT_WEBHOOK_ENDPOINT,
                audioUploadEndpoint = WebhookEndpointConfig.DEFAULT_AUDIO_UPLOAD_ENDPOINT
            )
            recordingStatusMessage.value = "API configuration reset to default."
        }
    }

    fun refreshPermissions() {
        callTrackingManager.onPermissionChanged()
        mediaPermissionGranted.value = recordingDiscoveryManager.hasMediaAudioPermission()
        locationPermissionState.value =
            callLocationProvider.hasLocationPermission() to callLocationProvider.hasFineLocationPermission()
    }

    fun onRecordingFolderSelected(treeUri: Uri) {
        val persisted = recordingDiscoveryManager.authorizeRecordingFolder(treeUri)
        recordingStatusMessage.value = if (persisted) {
            "Recording folder authorized. Tap Scan Recordings to check for audio files."
        } else {
            "Could not persist folder permission."
        }
    }

    fun clearAuthorizedFolder() {
        recordingDiscoveryManager.clearAuthorizedRecordingFolder()
        recordingStatusMessage.value = "Cleared authorized recording folder."
    }

    fun setAutoTrackingEnabled(enabled: Boolean) {
        viewModelScope.launch {
            callTrackingManager.setAutoTrackingEnabled(enabled)
        }
    }

    fun setLocationTrackingEnabled(enabled: Boolean) {
        viewModelScope.launch {
            appSettingsRepository.updateLocationTrackingEnabled(enabled)
        }
    }

    fun setRecordingUploadEnabled(enabled: Boolean) {
        viewModelScope.launch {
            appSettingsRepository.updateRecordingUploadEnabled(enabled)
            if (enabled) {
                callSyncScheduler.enqueuePendingSync()
            }
        }
    }

    fun setRecordingMode(mode: RecordingMode) {
        viewModelScope.launch {
            val capability = uiState.value.recordingCapability ?: recordingManager.getCapability()
            if (mode == RecordingMode.AUTOMATIC && !capability.isAutomaticRecordingSupported) {
                recordingStatusMessage.value =
                    "Automatic native recording is unavailable or cannot be verified on this device."
                return@launch
            }
            appSettingsRepository.updateRecordingMode(mode)
            recordingStatusMessage.value = when (mode) {
                RecordingMode.OFF ->
                    "Recording discovery turned off. Existing recordings remain saved."
                RecordingMode.MANUAL ->
                    "Manual mode active. Scan or import saved dialer recordings."
                RecordingMode.AUTOMATIC ->
                    "Automatic mode enabled."
            }
        }
    }

    fun scanDeviceRecordings() {
        if (isScanningOrImporting.value) return
        if (uiState.value.appSettings.recordingMode == RecordingMode.OFF) {
            recordingStatusMessage.value =
                "Recording Mode is Off. Switch to Manual to scan for recordings."
            return
        }
        viewModelScope.launch {
            isScanningOrImporting.value = true
            recordingStatusMessage.value = null
            try {
                recordingStatusMessage.value = when (
                    val result = recordingDiscoveryManager.scanAndImportRecordings()
                ) {
                    is RecordingDiscoveryResult.Success -> {
                        val totalNew = result.importedMatchedCount + result.importedUnassignedCount
                        when {
                            totalNew > 0 ->
                                "Found $totalNew new recording(s): ${result.importedMatchedCount} matched to calls, " +
                                    "${result.importedUnassignedCount} unassigned (${result.skippedDuplicateCount} skipped)."
                            result.totalScannedCount == 0 ->
                                "No accessible call recordings were found."
                            else ->
                                "Up to date (${result.skippedDuplicateCount} already imported)."
                        }
                    }

                    is RecordingDiscoveryResult.AccessUnavailable -> result.reason
                    is RecordingDiscoveryResult.Error -> result.message
                }
            } finally {
                isScanningOrImporting.value = false
            }
        }
    }

    fun importRecordingForCall(documentUri: Uri, callEventId: String) {
        if (isScanningOrImporting.value) return
        viewModelScope.launch {
            isScanningOrImporting.value = true
            recordingStatusMessage.value = null
            try {
                recordingStatusMessage.value = when (
                    val result = recordingImportManager.importFromDocumentUri(documentUri, callEventId)
                ) {
                    is RecordingImportResult.Success -> {
                        val name = result.originalDisplayName ?: "audio file"
                        "Imported \"$name\" and linked to selected call."
                    }

                    is RecordingImportResult.InvalidFile -> result.reason
                    is RecordingImportResult.CallNotFound -> "Selected call no longer exists."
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

    fun assignUnassignedRecording(recordingId: String, callEventId: String) {
        viewModelScope.launch {
            val assigned = recordingManager.assignRecordingToCall(recordingId, callEventId)
            recordingStatusMessage.value = if (assigned) {
                "Recording linked to the selected call."
            } else {
                "Unable to link recording to the selected call."
            }
        }
    }

    fun togglePlayPause(item: UnassignedRecordingUi) {
        if (!item.hasValidFile) {
            recordingStatusMessage.value = "Recording file is missing or inaccessible."
            return
        }
        playbackManager.togglePlayPause(item.recording)
    }

    fun seekTo(positionMs: Long) {
        playbackManager.seekTo(positionMs)
    }

    fun deleteRecording(recordingId: String) {
        viewModelScope.launch {
            playbackManager.stopIfPlaying(recordingId)
            val deleted = recordingManager.deleteRecording(recordingId)
            recordingStatusMessage.value = if (deleted) {
                "Removed app-owned recording copy. Any original dialer file was preserved."
            } else {
                "Could not delete recording."
            }
        }
    }

    override fun onCleared() {
        playbackManager.release()
        super.onCleared()
    }

    private fun formatTreeUriLabel(uriString: String): String =
        Uri.decode(uriString).substringAfterLast(':').ifBlank { uriString }

    private fun resolveAppVersionName(): String =
        try {
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            packageInfo.versionName ?: "1.0"
        } catch (_: Exception) {
            "1.0"
        }

    private data class RecordingAccessSnapshot(
        val hasMediaAudioPermission: Boolean,
        val hasLocationPermission: Boolean,
        val hasFineLocationPermission: Boolean,
        val authorizedFolderUri: String?,
        val lastRecordingScanMillis: Long?,
        val storageStats: RecordingStorageStats
    )

    private data class BaseSettingsSnapshot(
        val trackingStatus: TrackingStatus,
        val appSettings: AppSettings,
        val recordingCapability: RecordingCapability,
        val access: RecordingAccessSnapshot
    )

    private companion object {
        const val MAX_CALL_LINK_CHOICES = 100
    }
}
