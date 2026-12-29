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
import com.mobile.call.tracking.data.remote.api.WebhookEndpointConfig
import com.mobile.call.tracking.data.remote.dto.WebhookRequestMapper
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.Recording
import com.mobile.call.tracking.domain.model.SimSelection
import com.mobile.call.tracking.domain.model.SyncStatus
import com.mobile.call.tracking.domain.model.SyncSummary
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.domain.repository.CallSyncRepository
import com.mobile.call.tracking.domain.repository.SyncBatchResult
import com.mobile.call.tracking.domain.repository.SyncExecutionState
import com.mobile.call.tracking.recording.AudioUploadPreparer
import com.mobile.call.tracking.recording.CountryCodeResolver
import com.mobile.call.tracking.recording.RecordingFileNaming
import com.mobile.call.tracking.recording.RecordingUploadValidationResult
import com.mobile.call.tracking.recording.RecordingUploadValidator
import com.mobile.call.tracking.tracking.SimInfoProvider
import com.mobile.call.tracking.tracking.SimSlotInfo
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
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CallSyncRepositoryImpl @Inject constructor(
    private val callLogDao: CallLogDao,
    private val recordingDao: RecordingDao,
    private val appSettingsRepository: AppSettingsRepository,
    private val webhookApi: CallWebhookApi,
    private val uploadValidator: RecordingUploadValidator,
    private val audioUploadPreparer: AudioUploadPreparer,
    private val simInfoProvider: SimInfoProvider,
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
        val activeSims = simInfoProvider.getActiveSims()
        val enforceSimFilter = settings.selectedSim != SimSelection.BOTH
        val eligibleCalls = if (enforceSimFilter) {
            pendingCalls.filter { settings.selectedSim.matchesSimSlot(it.simSlot) }
        } else {
            pendingCalls
        }
        val parentCallsByEventId = mutableMapOf<String, CallLog?>()
        val eligibleRecordings = mutableListOf<Recording>()
        for (recording in pendingRecordings) {
            val parentEventId = recording.callEventId ?: continue
            val parentCall = if (parentCallsByEventId.containsKey(parentEventId)) {
                parentCallsByEventId[parentEventId]
            } else {
                callLogDao.getByEventId(parentEventId)?.toDomain().also {
                    parentCallsByEventId[parentEventId] = it
                }
            }
            if (parentCall == null || !enforceSimFilter || settings.selectedSim.matchesSimSlot(parentCall.simSlot)) {
                eligibleRecordings.add(recording)
            }
        }
        val defaultCountryIso = simInfoProvider.defaultCountryIso(activeSims)

        val uploadRecordings = settings.recordingUploadEnabled
        val totalWorkItems = eligibleCalls.size + if (uploadRecordings) eligibleRecordings.size else 0

        if (eligibleCalls.isEmpty() && eligibleRecordings.isEmpty()) {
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
        var lastErrorMessage: String? = null

        val pendingCallEventIds = eligibleCalls.mapTo(HashSet(eligibleCalls.size)) { it.eventId }
        val uploadedRefNamesByCall = mutableMapOf<String, String>()

        // Phase 1: Upload pending audio files via multipart API (only with explicit consent)
        // so that the resulting ref_name can be sent with the call webhook in Phase 2.
        if (!uploadRecordings) {
            skippedConsent = eligibleRecordings.size
        } else {
            for (recording in eligibleRecordings) {
                val parentEventId = recording.callEventId ?: continue
                val parentCall = parentCallsByEventId[parentEventId]
                if (parentCall == null) {
                    recordingDao.updateRecordingSyncState(
                        recordingId = recording.recordingId,
                        recordingSynced = false,
                        syncStatus = SyncStatus.FAILED.name,
                        syncError = "Parent call record was not found.",
                        recordingFileName = recording.recordingFileName
                    )
                    recordingsFailed++
                    lastErrorMessage = "Parent call record was not found."
                    processed++
                    _syncExecutionState.value = _syncExecutionState.value.copy(processedItems = processed)
                    continue
                }

                val uploadOutcome = uploadRecordingToAudioApi(
                    call = parentCall,
                    recording = recording,
                    defaultCountryIso = defaultCountryIso,
                    audioUploadUrl = WebhookEndpointConfig.buildAudioUploadUrl(
                        baseUrl = settings.apiBaseUrl,
                        audioEndpoint = settings.audioUploadEndpoint
                    )
                )
                if (uploadOutcome.succeeded && uploadOutcome.refName != null) {
                    recordingsSynced++
                    uploadedRefNamesByCall[parentEventId] = uploadOutcome.refName

                    // If the parent call was already synced earlier (late-attached recording),
                    // notify the call webhook with the uploaded ref_name under the same event_id.
                    if (parentEventId !in pendingCallEventIds) {
                        val webhookOutcome = syncCallMetadata(
                            call = parentCall,
                            refName = uploadOutcome.refName,
                            activeSims = activeSims,
                            defaultCountryIso = defaultCountryIso
                        )
                        if (!webhookOutcome.succeeded) {
                            metadataFailed++
                            if (webhookOutcome.isRetryable) retryableFailures++
                            lastErrorMessage = webhookOutcome.errorMessage ?: lastErrorMessage
                        }
                    }
                } else {
                    recordingsFailed++
                    if (uploadOutcome.isRetryable) retryableFailures++
                    lastErrorMessage = uploadOutcome.errorMessage ?: lastErrorMessage
                }
                processed++
                _syncExecutionState.value = _syncExecutionState.value.copy(
                    processedItems = processed
                )
            }
        }

        // Phase 2: Sync pending call metadata to the call webhook with ref_name when available
        for (call in eligibleCalls) {
            val refName = uploadedRefNamesByCall[call.eventId] ?: resolveSyncedRefName(call.eventId)
            val outcome = syncCallMetadata(
                call = call,
                refName = refName,
                activeSims = activeSims,
                defaultCountryIso = defaultCountryIso
            )
            if (outcome.succeeded) {
                metadataSynced++
            } else {
                metadataFailed++
                if (outcome.isRetryable) retryableFailures++
                lastErrorMessage = outcome.errorMessage ?: lastErrorMessage
            }
            processed++
            _syncExecutionState.value = _syncExecutionState.value.copy(
                processedItems = processed
            )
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
            summaryMessage = summaryMessage,
            lastErrorMessage = lastErrorMessage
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

    private suspend fun resolveSyncedRefName(eventId: String): String? =
        recordingDao.getByCallEventId(eventId)
            .firstOrNull { it.recordingSynced && !it.recordingFileName.isNullOrBlank() }
            ?.recordingFileName

    private suspend fun syncCallMetadata(
        call: CallLog,
        refName: String?,
        activeSims: List<SimSlotInfo>,
        defaultCountryIso: String
    ): ItemSyncOutcome {
        val attemptAt = System.currentTimeMillis()
        callLogDao.updateMetadataSyncState(
            eventId = call.eventId,
            synced = false,
            syncStatus = SyncStatus.SYNCING.name,
            lastSyncAttempt = attemptAt,
            syncError = null
        )

        return try {
            val settings = appSettingsRepository.getSettings()
            val fallbackUserNumber = simInfoProvider.resolveUserNumber(call.simSlot, activeSims, settings)
            val fallbackCountryCode = CountryCodeResolver.resolve(call.phoneNumber, defaultCountryIso)?.countryCode
                ?: CountryCodeResolver.resolveDefaultCountryCode(defaultCountryIso)
            val dto = WebhookRequestMapper.toDto(
                call = call,
                refName = refName,
                fallbackCountryCode = fallbackCountryCode,
                fallbackUserNumber = fallbackUserNumber
            )
            val webhookUrl = WebhookEndpointConfig.buildWebhookUrl(
                baseUrl = settings.apiBaseUrl,
                endpoint = settings.apiEndpoint
            )
            val response = webhookApi.sendCallEvent(url = webhookUrl, request = dto)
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
                    bodyMessage = body?.message,
                    errorBody = response.errorBody(),
                    fallback = "HTTP ${response.code()}: Webhook did not confirm call save."
                )
                val retryable = isRetryableHttpCode(response.code())
                callLogDao.updateMetadataSyncState(
                    eventId = call.eventId,
                    synced = false,
                    syncStatus = SyncStatus.FAILED.name,
                    lastSyncAttempt = attemptAt,
                    syncError = errorMsg
                )
                Log.w(TAG, "Metadata sync rejected for eventId=${call.eventId}: code=${response.code()}")
                ItemSyncOutcome(succeeded = false, isRetryable = retryable, errorMessage = errorMsg)
            }
        } catch (e: MalformedJsonException) {
            markMetadataInvalidJson(call.eventId, attemptAt, e)
        } catch (e: JsonParseException) {
            markMetadataInvalidJson(call.eventId, attemptAt, e)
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
            ItemSyncOutcome(succeeded = false, isRetryable = true, errorMessage = errorMsg)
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
            ItemSyncOutcome(succeeded = false, isRetryable = false, errorMessage = errorMsg)
        }
    }

    private suspend fun markMetadataInvalidJson(
        eventId: String,
        attemptAt: Long,
        error: Throwable
    ): ItemSyncOutcome {
        val errorMsg = "Invalid JSON response from webhook."
        callLogDao.updateMetadataSyncState(
            eventId = eventId,
            synced = false,
            syncStatus = SyncStatus.FAILED.name,
            lastSyncAttempt = attemptAt,
            syncError = errorMsg
        )
        Log.w(TAG, "Invalid JSON webhook response for eventId=$eventId", error)
        return ItemSyncOutcome(succeeded = false, isRetryable = false, errorMessage = errorMsg)
    }

    private suspend fun uploadRecordingToAudioApi(
        call: CallLog,
        recording: Recording,
        defaultCountryIso: String,
        audioUploadUrl: String
    ): RecordingUploadOutcome {
        val effectiveCountryCode = call.countryCode?.trim()?.takeIf { it.isNotEmpty() }
            ?: CountryCodeResolver.resolve(call.phoneNumber, defaultCountryIso)?.countryCode
            ?: CountryCodeResolver.resolveDefaultCountryCode(defaultCountryIso)
        val expectedPrefix = RecordingFileNaming.normalizePhoneForFileName(
            phoneNumber = call.phoneNumber,
            countryCode = effectiveCountryCode,
            countryIso = defaultCountryIso
        )
        val existingName = recording.recordingFileName?.takeIf { it.isNotBlank() }
        val fileName = if (existingName != null && existingName.startsWith("${expectedPrefix}_")) {
            existingName
        } else {
            RecordingFileNaming.generateFileName(
                phoneNumber = call.phoneNumber,
                timestampMillis = call.callTimestamp,
                mimeType = recording.mimeType,
                filePath = recording.filePath,
                countryCode = effectiveCountryCode,
                countryIso = defaultCountryIso
            )
        }

        recordingDao.updateRecordingSyncState(
            recordingId = recording.recordingId,
            recordingSynced = false,
            syncStatus = SyncStatus.SYNCING.name,
            syncError = null,
            recordingFileName = fileName
        )

        val validation = uploadValidator.validate(recording)
        if (validation !is RecordingUploadValidationResult.Valid) {
            val errorReason = when (validation) {
                is RecordingUploadValidationResult.MissingOrInaccessible -> validation.reason
                is RecordingUploadValidationResult.UnsupportedFormat -> validation.reason
                is RecordingUploadValidationResult.Oversized -> validation.reason
                is RecordingUploadValidationResult.Valid -> ""
            }
            recordingDao.updateRecordingSyncState(
                recordingId = recording.recordingId,
                recordingSynced = false,
                syncStatus = SyncStatus.FAILED.name,
                syncError = errorReason,
                recordingFileName = fileName
            )
            return RecordingUploadOutcome(succeeded = false, isRetryable = false, errorMessage = errorReason)
        }

        val prepared = audioUploadPreparer.prepareForUpload(
            sourceFile = validation.file,
            canonicalMimeType = validation.canonicalMimeType
        )
        val finalFileName = replaceExtensionIfNeeded(
            fileName = fileName,
            canonicalMime = prepared.mimeType,
            filePath = prepared.file.absolutePath
        )
        return try {
            val refNamePart = finalFileName.toRequestBody(null)
            val fileBody = prepared.file.asRequestBody(prepared.mimeType.toMediaTypeOrNull())
            val audioPart = MultipartBody.Part.createFormData("audio", finalFileName, fileBody)

            val response = webhookApi.uploadAudio(
                url = audioUploadUrl,
                refName = refNamePart,
                audio = audioPart
            )
            val body = response.body()

            if (response.isSuccessful && body?.isUploadAccepted == true) {
                recordingDao.updateRecordingSyncState(
                    recordingId = recording.recordingId,
                    recordingSynced = true,
                    syncStatus = SyncStatus.SYNCED.name,
                    syncError = null,
                    recordingFileName = finalFileName
                )
                RecordingUploadOutcome(
                    succeeded = true,
                    isRetryable = false,
                    refName = finalFileName
                )
            } else {
                val errorMsg = extractErrorMessage(
                    bodyMessage = body?.message,
                    errorBody = response.errorBody(),
                    fallback = "HTTP ${response.code()}: Server did not confirm audio upload."
                )
                val retryable = isRetryableHttpCode(response.code())
                recordingDao.updateRecordingSyncState(
                    recordingId = recording.recordingId,
                    recordingSynced = false,
                    syncStatus = SyncStatus.FAILED.name,
                    syncError = errorMsg,
                    recordingFileName = finalFileName
                )
                Log.w(TAG, "Audio upload rejected for recordingId=${recording.recordingId}: code=${response.code()}")
                RecordingUploadOutcome(succeeded = false, isRetryable = retryable, errorMessage = errorMsg)
            }
        } catch (e: MalformedJsonException) {
            markRecordingInvalidJson(recording.recordingId, finalFileName, e)
        } catch (e: JsonParseException) {
            markRecordingInvalidJson(recording.recordingId, finalFileName, e)
        } catch (e: IOException) {
            val errorMsg = e.message ?: "Network error while uploading recording."
            recordingDao.updateRecordingSyncState(
                recordingId = recording.recordingId,
                recordingSynced = false,
                syncStatus = SyncStatus.FAILED.name,
                syncError = errorMsg,
                recordingFileName = finalFileName
            )
            Log.w(TAG, "Network failure uploading recordingId=${recording.recordingId}", e)
            RecordingUploadOutcome(succeeded = false, isRetryable = true, errorMessage = errorMsg)
        } catch (e: Exception) {
            val errorMsg = e.message ?: "Unexpected error uploading recording."
            recordingDao.updateRecordingSyncState(
                recordingId = recording.recordingId,
                recordingSynced = false,
                syncStatus = SyncStatus.FAILED.name,
                syncError = errorMsg,
                recordingFileName = finalFileName
            )
            Log.e(TAG, "Unexpected error uploading recordingId=${recording.recordingId}", e)
            RecordingUploadOutcome(succeeded = false, isRetryable = false, errorMessage = errorMsg)
        } finally {
            if (prepared.isTemporary) {
                prepared.file.delete()
            }
        }
    }

    private suspend fun markRecordingInvalidJson(
        recordingId: String,
        finalFileName: String,
        error: Throwable
    ): RecordingUploadOutcome {
        val errorMsg = "Invalid JSON response from audio upload API."
        recordingDao.updateRecordingSyncState(
            recordingId = recordingId,
            recordingSynced = false,
            syncStatus = SyncStatus.FAILED.name,
            syncError = errorMsg,
            recordingFileName = finalFileName
        )
        Log.w(TAG, "Invalid JSON audio upload response for recordingId=$recordingId", error)
        return RecordingUploadOutcome(succeeded = false, isRetryable = false, errorMessage = errorMsg)
    }

    private fun extractErrorMessage(
        bodyMessage: String?,
        errorBody: ResponseBody?,
        fallback: String
    ): String {
        if (!bodyMessage.isNullOrBlank()) return bodyMessage

        val rawError = try {
            errorBody?.string()?.trim()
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

    private fun isRetryableHttpCode(code: Int): Boolean =
        code >= 500 || code == 408 || code == 429

    private fun replaceExtensionIfNeeded(
        fileName: String,
        canonicalMime: String,
        filePath: String
    ): String {
        val targetExt = RecordingFileNaming.resolveExtension(canonicalMime, filePath)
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
        val isRetryable: Boolean,
        val errorMessage: String? = null
    )

    private data class RecordingUploadOutcome(
        val succeeded: Boolean,
        val isRetryable: Boolean,
        val refName: String? = null,
        val errorMessage: String? = null
    )

    private companion object {
        const val TAG = "CallSyncRepository"
    }
}
