package com.mobile.call.tracking.data.repository

import android.util.Log
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.stream.MalformedJsonException
import com.mobile.call.tracking.core.di.IoDispatcher
import com.mobile.call.tracking.data.local.dao.CallLogDao
import com.mobile.call.tracking.data.local.dao.RecordingDao
import com.mobile.call.tracking.data.local.mapper.toDomain
import com.mobile.call.tracking.data.remote.api.CallWebhookApi
import com.mobile.call.tracking.data.remote.dto.CallWebhookResponseDto
import com.mobile.call.tracking.data.remote.dto.WebhookRecordingDto
import com.mobile.call.tracking.data.remote.dto.WebhookRequestMapper
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.Recording
import com.mobile.call.tracking.domain.model.SyncStatus
import com.mobile.call.tracking.domain.model.SyncSummary
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.domain.repository.CallSyncRepository
import com.mobile.call.tracking.domain.repository.SyncBatchResult
import com.mobile.call.tracking.domain.repository.SyncExecutionState
import com.mobile.call.tracking.recording.RecordingEncodeResult
import com.mobile.call.tracking.recording.RecordingFileNaming
import com.mobile.call.tracking.recording.RecordingPayloadEncoder
import com.mobile.call.tracking.tracking.WebhookSyncRecorder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.Response
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CallSyncRepositoryImpl @Inject constructor(
    private val callLogDao: CallLogDao,
    private val recordingDao: RecordingDao,
    private val appSettingsRepository: AppSettingsRepository,
    private val webhookApi: CallWebhookApi,
    private val payloadEncoder: RecordingPayloadEncoder,
    private val webhookSyncRecorder: WebhookSyncRecorder,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : CallSyncRepository {

    private val syncMutex = Mutex()
    private val _syncExecutionState = MutableStateFlow(SyncExecutionState())
    override val syncExecutionState: StateFlow<SyncExecutionState> = _syncExecutionState.asStateFlow()

    override fun observeSyncSummary(): Flow<SyncSummary> =
        combine(
            callLogDao.observeTotalCount(),
            callLogDao.observeSyncedCount(),
            callLogDao.observePendingCount(),
            callLogDao.observeFailedCount(),
            recordingDao.observePendingSyncCount(),
            recordingDao.observeSyncedCount()
        ) { values ->
            SyncSummary(
                totalCalls = values[0],
                syncedCalls = values[1],
                pendingCalls = values[2],
                failedCalls = values[3],
                pendingRecordings = values[4],
                syncedRecordings = values[5]
            )
        }.flowOn(ioDispatcher)

    override suspend fun syncAllPending(): SyncBatchResult = syncMutex.withLock {
        withContext(ioDispatcher) {
            val pendingCalls = callLogDao.getPendingMetadataSyncCalls().map { it.toDomain() }
            val pendingRecordings = recordingDao.getPendingRecordingSync().map { it.toDomain() }
            executeSyncBatch(pendingCalls = pendingCalls, pendingRecordings = pendingRecordings)
        }
    }

    override suspend fun retryCallSync(eventId: String): SyncBatchResult = syncMutex.withLock {
        withContext(ioDispatcher) {
            val call = callLogDao.getByEventId(eventId)?.toDomain()
            val pendingCalls = if (call != null && !call.synced) listOf(call) else emptyList()
            val pendingRecordings = recordingDao.getPendingRecordingSyncForCall(eventId)
                .map { it.toDomain() }
            executeSyncBatch(pendingCalls = pendingCalls, pendingRecordings = pendingRecordings)
        }
    }

    private suspend fun executeSyncBatch(
        pendingCalls: List<CallLog>,
        pendingRecordings: List<Recording>
    ): SyncBatchResult {
        val settings = appSettingsRepository.getSettings()
        val uploadRecordings = settings.recordingUploadEnabled
        val totalWorkItems = pendingCalls.size + if (uploadRecordings) pendingRecordings.size else 0

        if (pendingCalls.isEmpty() && pendingRecordings.isEmpty()) {
            val result = SyncBatchResult(summaryMessage = "Everything is already synced.")
            _syncExecutionState.value = SyncExecutionState(
                isSyncing = false,
                totalItems = 0,
                processedItems = 0,
                lastResultMessage = result.summaryMessage,
                lastSyncHadError = false
            )
            return result
        }

        _syncExecutionState.value = SyncExecutionState(
            isSyncing = true,
            totalItems = totalWorkItems,
            processedItems = 0,
            lastResultMessage = null,
            lastSyncHadError = false
        )

        var processed = 0
        var metadataSynced = 0
        var metadataFailed = 0
        var recordingsSynced = 0
        var recordingsFailed = 0
        var skippedConsent = 0
        var retryableFailures = 0

        // Phase 1: Sync pending call metadata independently
        for (call in pendingCalls) {
            val outcome = syncCallMetadataOnly(call)
            if (outcome.succeeded) {
                metadataSynced++
            } else {
                metadataFailed++
                if (outcome.isRetryable) retryableFailures++
            }
            processed++
            _syncExecutionState.value = _syncExecutionState.value.copy(
                processedItems = processed
            )
        }

        // Phase 2: Sync pending audio recordings independently (only with explicit consent)
        if (!uploadRecordings) {
            skippedConsent = pendingRecordings.size
        } else {
            for (recording in pendingRecordings) {
                val parentEventId = recording.callEventId ?: continue
                val parentCall = callLogDao.getByEventId(parentEventId)?.toDomain()
                if (parentCall == null) {
                    recordingDao.updateRecordingSyncState(
                        recordingId = recording.recordingId,
                        recordingSynced = false,
                        syncStatus = SyncStatus.FAILED.name,
                        syncError = "Parent call record was not found.",
                        recordingFileName = recording.recordingFileName
                    )
                    recordingsFailed++
                    processed++
                    _syncExecutionState.value = _syncExecutionState.value.copy(processedItems = processed)
                    continue
                }

                val outcome = syncRecordingForCall(parentCall, recording)
                if (outcome.succeeded) {
                    recordingsSynced++
                } else {
                    recordingsFailed++
                    if (outcome.isRetryable) retryableFailures++
                }
                processed++
                _syncExecutionState.value = _syncExecutionState.value.copy(
                    processedItems = processed
                )
            }
        }

        val now = System.currentTimeMillis()
        if (metadataSynced > 0 || recordingsSynced > 0) {
            webhookSyncRecorder.recordSuccessfulWebhookSync(now)
        }

        val summaryMessage = buildSummaryMessage(
            metadataSynced = metadataSynced,
            metadataFailed = metadataFailed,
            recordingsSynced = recordingsSynced,
            recordingsFailed = recordingsFailed,
            skippedConsent = skippedConsent
        )

        val result = SyncBatchResult(
            metadataSynced = metadataSynced,
            metadataFailed = metadataFailed,
            recordingsSynced = recordingsSynced,
            recordingsFailed = recordingsFailed,
            recordingsSkippedConsent = skippedConsent,
            retryableFailures = retryableFailures,
            summaryMessage = summaryMessage
        )

        _syncExecutionState.value = SyncExecutionState(
            isSyncing = false,
            totalItems = totalWorkItems,
            processedItems = processed,
            lastResultMessage = summaryMessage,
            lastSyncHadError = (metadataFailed + recordingsFailed) > 0
        )

        return result
    }

    private suspend fun syncCallMetadataOnly(call: CallLog): ItemSyncOutcome {
        val attemptAt = System.currentTimeMillis()
        callLogDao.updateMetadataSyncState(
            eventId = call.eventId,
            synced = false,
            syncStatus = SyncStatus.SYNCING.name,
            lastSyncAttempt = attemptAt,
            syncError = null
        )

        return try {
            val dto = WebhookRequestMapper.toDto(call = call, recording = null)
            val response = webhookApi.sendCallEvent(dto)
            val body = response.body()

            if (response.isSuccessful && body?.isCallAccepted == true) {
                callLogDao.updateMetadataSyncState(
                    eventId = call.eventId,
                    synced = true,
                    syncStatus = SyncStatus.SYNCED.name,
                    lastSyncAttempt = attemptAt,
                    syncError = null
                )
                ItemSyncOutcome(succeeded = true, isRetryable = false)
            } else {
                val errorMsg = extractErrorMessage(
                    response = response,
                    fallback = "HTTP ${response.code()}: Webhook did not confirm call save."
                )
                val retryable = response.code() >= 500 || response.code() == 408 || response.code() == 429
                callLogDao.updateMetadataSyncState(
                    eventId = call.eventId,
                    synced = false,
                    syncStatus = SyncStatus.FAILED.name,
                    lastSyncAttempt = attemptAt,
                    syncError = errorMsg
                )
                Log.w(TAG, "Metadata sync rejected for eventId=${call.eventId}: code=${response.code()}")
                ItemSyncOutcome(succeeded = false, isRetryable = retryable)
            }
        } catch (e: MalformedJsonException) {
            callLogDao.updateMetadataSyncState(
                eventId = call.eventId,
                synced = false,
                syncStatus = SyncStatus.FAILED.name,
                lastSyncAttempt = attemptAt,
                syncError = "Invalid JSON response from webhook."
            )
            Log.w(TAG, "Invalid JSON webhook response for eventId=${call.eventId}", e)
            ItemSyncOutcome(succeeded = false, isRetryable = false)
        } catch (e: JsonParseException) {
            callLogDao.updateMetadataSyncState(
                eventId = call.eventId,
                synced = false,
                syncStatus = SyncStatus.FAILED.name,
                lastSyncAttempt = attemptAt,
                syncError = "Invalid JSON response from webhook."
            )
            Log.w(TAG, "Invalid JSON webhook response for eventId=${call.eventId}", e)
            ItemSyncOutcome(succeeded = false, isRetryable = false)
        } catch (e: IOException) {
            val errorMsg = e.message ?: "Network error while sending call metadata."
            callLogDao.updateMetadataSyncState(
                eventId = call.eventId,
                synced = false,
                syncStatus = SyncStatus.FAILED.name,
                lastSyncAttempt = attemptAt,
                syncError = errorMsg
            )
            Log.w(TAG, "Network failure syncing metadata for eventId=${call.eventId}", e)
            ItemSyncOutcome(succeeded = false, isRetryable = true)
        } catch (e: Exception) {
            val errorMsg = e.message ?: "Unexpected error syncing call metadata."
            callLogDao.updateMetadataSyncState(
                eventId = call.eventId,
                synced = false,
                syncStatus = SyncStatus.FAILED.name,
                lastSyncAttempt = attemptAt,
                syncError = errorMsg
            )
            Log.e(TAG, "Unexpected error syncing metadata for eventId=${call.eventId}", e)
            ItemSyncOutcome(succeeded = false, isRetryable = false)
        }
    }

    private suspend fun syncRecordingForCall(
        call: CallLog,
        recording: Recording
    ): ItemSyncOutcome {
        val fileName = recording.recordingFileName?.takeIf { it.isNotBlank() }
            ?: RecordingFileNaming.generateFileName(
                phoneNumber = call.phoneNumber,
                timestampMillis = call.callTimestamp,
                mimeType = recording.mimeType,
                filePath = recording.filePath
            )

        recordingDao.updateRecordingSyncState(
            recordingId = recording.recordingId,
            recordingSynced = false,
            syncStatus = SyncStatus.SYNCING.name,
            syncError = null,
            recordingFileName = fileName
        )

        val encoded = payloadEncoder.validateAndEncode(recording)
        if (encoded !is RecordingEncodeResult.Success) {
            val errorReason = when (encoded) {
                is RecordingEncodeResult.MissingOrInaccessible -> encoded.reason
                is RecordingEncodeResult.UnsupportedFormat -> encoded.reason
                is RecordingEncodeResult.Oversized -> encoded.reason
                is RecordingEncodeResult.Error -> encoded.reason
                is RecordingEncodeResult.Success -> ""
            }
            recordingDao.updateRecordingSyncState(
                recordingId = recording.recordingId,
                recordingSynced = false,
                syncStatus = SyncStatus.FAILED.name,
                syncError = errorReason,
                recordingFileName = fileName
            )
            return ItemSyncOutcome(succeeded = false, isRetryable = false)
        }

        val finalFileName = replaceExtensionIfNeeded(fileName, encoded.canonicalMimeType)
        val attemptAt = System.currentTimeMillis()
        return try {
            val dto = WebhookRequestMapper.toDto(
                call = call,
                recording = WebhookRecordingDto(
                    fileName = finalFileName,
                    mimeType = encoded.canonicalMimeType,
                    fileData = encoded.base64Data
                )
            )

            val response = webhookApi.sendCallEvent(dto)
            val body = response.body()

            if (response.isSuccessful && body?.isRecordingAccepted == true) {
                recordingDao.updateRecordingSyncState(
                    recordingId = recording.recordingId,
                    recordingSynced = true,
                    syncStatus = SyncStatus.SYNCED.name,
                    syncError = null,
                    recordingFileName = finalFileName
                )
                if (!call.synced && body.isCallAccepted) {
                    callLogDao.updateMetadataSyncState(
                        eventId = call.eventId,
                        synced = true,
                        syncStatus = SyncStatus.SYNCED.name,
                        lastSyncAttempt = attemptAt,
                        syncError = null
                    )
                }
                ItemSyncOutcome(succeeded = true, isRetryable = false)
            } else {
                val errorMsg = extractErrorMessage(
                    response = response,
                    fallback = "HTTP ${response.code()}: Server did not confirm recording save."
                )
                val retryable = response.code() >= 500 || response.code() == 408 || response.code() == 429
                recordingDao.updateRecordingSyncState(
                    recordingId = recording.recordingId,
                    recordingSynced = false,
                    syncStatus = SyncStatus.FAILED.name,
                    syncError = errorMsg,
                    recordingFileName = finalFileName
                )
                Log.w(TAG, "Recording sync rejected for recordingId=${recording.recordingId}: code=${response.code()}")
                ItemSyncOutcome(succeeded = false, isRetryable = retryable)
            }
        } catch (e: MalformedJsonException) {
            recordingDao.updateRecordingSyncState(
                recordingId = recording.recordingId,
                recordingSynced = false,
                syncStatus = SyncStatus.FAILED.name,
                syncError = "Invalid JSON response from webhook.",
                recordingFileName = finalFileName
            )
            Log.w(TAG, "Invalid JSON webhook response for recordingId=${recording.recordingId}", e)
            ItemSyncOutcome(succeeded = false, isRetryable = false)
        } catch (e: JsonParseException) {
            recordingDao.updateRecordingSyncState(
                recordingId = recording.recordingId,
                recordingSynced = false,
                syncStatus = SyncStatus.FAILED.name,
                syncError = "Invalid JSON response from webhook.",
                recordingFileName = finalFileName
            )
            Log.w(TAG, "Invalid JSON webhook response for recordingId=${recording.recordingId}", e)
            ItemSyncOutcome(succeeded = false, isRetryable = false)
        } catch (e: IOException) {
            val errorMsg = e.message ?: "Network error while uploading recording."
            recordingDao.updateRecordingSyncState(
                recordingId = recording.recordingId,
                recordingSynced = false,
                syncStatus = SyncStatus.FAILED.name,
                syncError = errorMsg,
                recordingFileName = finalFileName
            )
            Log.w(TAG, "Network failure syncing recordingId=${recording.recordingId}", e)
            ItemSyncOutcome(succeeded = false, isRetryable = true)
        } catch (e: Exception) {
            val errorMsg = e.message ?: "Unexpected error uploading recording."
            recordingDao.updateRecordingSyncState(
                recordingId = recording.recordingId,
                recordingSynced = false,
                syncStatus = SyncStatus.FAILED.name,
                syncError = errorMsg,
                recordingFileName = finalFileName
            )
            Log.e(TAG, "Unexpected error syncing recordingId=${recording.recordingId}", e)
            ItemSyncOutcome(succeeded = false, isRetryable = false)
        }
    }

    private fun extractErrorMessage(
        response: Response<CallWebhookResponseDto>,
        fallback: String
    ): String {
        val bodyMessage = response.body()?.message?.takeIf { it.isNotBlank() }
        if (bodyMessage != null) return bodyMessage

        val rawError = try {
            response.errorBody()?.string()?.trim()
        } catch (_: Exception) {
            null
        }
        if (rawError.isNullOrEmpty()) return fallback

        return try {
            val obj = JsonParser.parseString(rawError).asJsonObject
            obj.get("message")?.asString?.takeIf { it.isNotBlank() } ?: fallback
        } catch (_: Exception) {
            fallback
        }
    }

    private fun replaceExtensionIfNeeded(fileName: String, canonicalMime: String): String {
        val targetExt = RecordingFileNaming.resolveExtension(canonicalMime)
        val base = fileName.substringBeforeLast('.', fileName)
        return "$base.$targetExt"
    }

    private fun buildSummaryMessage(
        metadataSynced: Int,
        metadataFailed: Int,
        recordingsSynced: Int,
        recordingsFailed: Int,
        skippedConsent: Int
    ): String {
        val parts = mutableListOf<String>()
        if (metadataSynced > 0) parts.add("$metadataSynced call(s) synced")
        if (recordingsSynced > 0) parts.add("$recordingsSynced recording(s) uploaded")
        if (metadataFailed > 0) parts.add("$metadataFailed call(s) failed")
        if (recordingsFailed > 0) parts.add("$recordingsFailed recording(s) failed")
        if (skippedConsent > 0) parts.add("$skippedConsent recording(s) kept local (upload off)")
        return if (parts.isEmpty()) "No pending items to sync." else parts.joinToString(" • ")
    }

    private data class ItemSyncOutcome(
        val succeeded: Boolean,
        val isRetryable: Boolean
    )

    private companion object {
        const val TAG = "CallSyncRepository"
    }
}
