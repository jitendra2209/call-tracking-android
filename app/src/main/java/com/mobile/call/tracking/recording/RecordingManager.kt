package com.mobile.call.tracking.recording

import android.util.Log
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.Recording
import com.mobile.call.tracking.domain.model.RecordingSource
import com.mobile.call.tracking.domain.model.RecordingStatus
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.domain.repository.CallLogRepository
import com.mobile.call.tracking.domain.repository.RecordingRepository
import com.mobile.call.tracking.worker.CallSyncScheduler
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates call-recording capability detection, provider operations,
 * Room metadata persistence, recording availability/status synchronization,
 * consented sync scheduling, and deletion.
 */
@Singleton
class RecordingManager @Inject constructor(
    private val recordingProvider: CallRecordingProvider,
    private val recordingRepository: RecordingRepository,
    private val callLogRepository: CallLogRepository,
    private val appSettingsRepository: AppSettingsRepository,
    private val fileManager: RecordingFileStorage,
    private val callSyncScheduler: CallSyncScheduler
) {
    suspend fun getCapability(): RecordingCapability =
        recordingProvider.getCapability()

    fun observeRecordingsForCall(callEventId: String): Flow<List<Recording>> =
        recordingRepository.observeRecordingsForCall(callEventId)

    fun observeUnassignedRecordings(): Flow<List<Recording>> =
        recordingRepository.observeUnassignedRecordings()

    fun observeAllRecordings(): Flow<List<Recording>> =
        recordingRepository.observeAllRecordings()

    suspend fun getStorageStats(): RecordingStorageStats =
        fileManager.getStorageStats()

    suspend fun startRecording(
        callEventId: String,
        direction: CallType
    ): RecordingActionResult {
        val capability = recordingProvider.getCapability()
        if (!capability.isCellularRecordingSupported) {
            return RecordingActionResult.Unsupported(capability.limitationExplanation)
        }
        return recordingProvider.startRecording(callEventId, direction)
    }

    suspend fun stopRecording(callEventId: String): RecordingActionResult {
        val result = recordingProvider.stopRecording(callEventId)
        if (result is RecordingActionResult.Stopped) {
            persistRecordingAndSyncCallStatus(
                recording = result.recording,
                status = RecordingStatus.RECORDED
            )
        } else if (result is RecordingActionResult.Failure) {
            val existingCall = callLogRepository.getCallByEventId(callEventId)
            if (existingCall != null) {
                callLogRepository.updateRecordingAvailability(
                    eventId = callEventId,
                    recordingStatus = RecordingStatus.FAILED,
                    recordingAvailable = existingCall.recordingAvailable,
                    recordingReference = existingCall.recordingReference
                )
            }
        }
        return result
    }

    /**
     * Associates a manually imported [Recording] with an explicit existing call in Room.
     */
    suspend fun attachImportedRecording(recording: Recording): Boolean =
        persistRecordingAndSyncCallStatus(
            recording = recording,
            status = RecordingStatus.IMPORTED
        )

    /**
     * Saves a discovered dialer recording. If [Recording.callEventId] is non-null,
     * verifies the call exists and marks its status as [RecordingStatus.RECORDED];
     * otherwise stores it safely as an unassigned recording.
     */
    suspend fun saveDiscoveredRecording(recording: Recording): Boolean {
        val targetCallEventId = recording.callEventId
        if (targetCallEventId == null) {
            recordingRepository.saveRecording(recording)
            return true
        }
        return persistRecordingAndSyncCallStatus(
            recording = recording,
            status = RecordingStatus.RECORDED
        )
    }

    /**
     * Explicitly links an unassigned recording to a call record chosen by the user.
     */
    suspend fun assignRecordingToCall(recordingId: String, callEventId: String): Boolean {
        val recording = recordingRepository.getRecordingById(recordingId) ?: return false
        val targetCall = callLogRepository.getCallByEventId(callEventId) ?: return false

        val generatedFileName = recording.recordingFileName ?: RecordingFileNaming.generateFileName(
            phoneNumber = targetCall.phoneNumber,
            timestampMillis = targetCall.callTimestamp,
            mimeType = recording.mimeType,
            filePath = recording.filePath,
            countryCode = targetCall.countryCode
        )

        recordingRepository.updateRecording(
            recording.copy(
                callEventId = callEventId,
                recordingFileName = generatedFileName
            )
        )
        val status = if (recording.recordingSource == RecordingSource.DEVICE_OEM) {
            RecordingStatus.RECORDED
        } else {
            RecordingStatus.IMPORTED
        }
        callLogRepository.updateRecordingAvailability(
            eventId = targetCall.eventId,
            recordingStatus = status,
            recordingAvailable = true,
            recordingReference = recording.recordingId
        )

        enqueueSyncIfConsented()
        return true
    }

    /**
     * Deletes an app-owned recording copy and its Room metadata without deleting
     * the user's original dialer file, updating any parent call's status consistently.
     */
    suspend fun deleteRecording(recordingId: String): Boolean {
        val existing = recordingRepository.getRecordingById(recordingId) ?: return false
        val deletedFromDb = recordingRepository.deleteRecordingById(recordingId)
        if (!deletedFromDb) return false

        val fileDeleted = fileManager.deleteRecordingFile(existing.filePath)
        if (!fileDeleted) {
            Log.w(TAG, "Recording metadata deleted, but app-owned file was missing: ${existing.filePath}")
        }

        val parentCallEventId = existing.callEventId ?: return true
        val remaining = recordingRepository.getRecordingsForCall(parentCallEventId)
        val nextStatus = when {
            remaining.isEmpty() -> RecordingStatus.NONE
            remaining.any { it.recordingSource == RecordingSource.DEVICE_OEM } ->
                RecordingStatus.RECORDED
            else -> RecordingStatus.IMPORTED
        }

        callLogRepository.updateRecordingAvailability(
            eventId = parentCallEventId,
            recordingStatus = nextStatus,
            recordingAvailable = remaining.isNotEmpty(),
            recordingReference = remaining.firstOrNull()?.recordingId
        )
        return true
    }

    private suspend fun persistRecordingAndSyncCallStatus(
        recording: Recording,
        status: RecordingStatus
    ): Boolean {
        val callId = recording.callEventId ?: return false
        val parentCall = callLogRepository.getCallByEventId(callId) ?: return false
        val fileName = recording.recordingFileName ?: RecordingFileNaming.generateFileName(
            phoneNumber = parentCall.phoneNumber,
            timestampMillis = parentCall.callTimestamp,
            mimeType = recording.mimeType,
            filePath = recording.filePath,
            countryCode = parentCall.countryCode
        )
        val normalizedRecording = recording.copy(recordingFileName = fileName)
        recordingRepository.saveRecording(normalizedRecording)
        callLogRepository.updateRecordingAvailability(
            eventId = parentCall.eventId,
            recordingStatus = status,
            recordingAvailable = true,
            recordingReference = normalizedRecording.recordingId
        )
        enqueueSyncIfConsented()
        return true
    }

    private suspend fun enqueueSyncIfConsented() {
        if (appSettingsRepository.getSettings().recordingUploadEnabled) {
            callSyncScheduler.enqueuePendingSync()
        }
    }

    private companion object {
        const val TAG = "RecordingManager"
    }
}
