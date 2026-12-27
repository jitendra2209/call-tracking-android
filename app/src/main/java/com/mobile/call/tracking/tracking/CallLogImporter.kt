package com.mobile.call.tracking.tracking

import com.mobile.call.tracking.core.di.IoDispatcher
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.SimSelection
import com.mobile.call.tracking.domain.model.SyncStatus
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.domain.repository.CallLogRepository
import com.mobile.call.tracking.recording.CallRecordingAutoImporter
import com.mobile.call.tracking.tracking.location.CallLocationProvider
import com.mobile.call.tracking.worker.CallSyncScheduler
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Result of reading system call logs and reconciling them into Room.
 */
sealed interface CallLogImportResult {
    data class Success(
        val importedCount: Int,
        val updatedCount: Int,
        val totalReadCount: Int,
        val syncedAtMillis: Long
    ) : CallLogImportResult

    data object PermissionDenied : CallLogImportResult
    data class Error(val message: String) : CallLogImportResult
}

/**
 * Coordinates reading call metadata via [CallLogReader], deduplicating against
 * [CallLogRepository], capturing fresh location for recent call events without
 * blocking call detection, and triggering deferred webhook synchronization.
 */
@Singleton
class CallLogImporter @Inject constructor(
    private val callLogReader: CallLogReader,
    private val callLogRepository: CallLogRepository,
    private val appSettingsRepository: AppSettingsRepository,
    private val simInfoProvider: SimInfoProvider,
    private val callLocationProvider: CallLocationProvider,
    private val callRecordingAutoImporter: CallRecordingAutoImporter,
    private val callSyncScheduler: CallSyncScheduler,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    private val importMutex = Mutex()

    suspend fun importRecentCalls(
        limit: Int = CallLogReader.DEFAULT_READ_LIMIT
    ): CallLogImportResult = importMutex.withLock {
        when (val readResult = callLogReader.readRecentCalls(limit)) {
            is CallLogReadResult.Success -> reconcileCalls(readResult.calls)
            CallLogReadResult.PermissionDenied -> CallLogImportResult.PermissionDenied
            is CallLogReadResult.Error -> CallLogImportResult.Error(readResult.message)
        }
    }

    suspend fun importCallsSince(
        sinceTimestampMillis: Long,
        limit: Int = CallLogReader.DEFAULT_READ_LIMIT
    ): CallLogImportResult = importMutex.withLock {
        when (val readResult = callLogReader.readCallsSince(sinceTimestampMillis, limit)) {
            is CallLogReadResult.Success -> reconcileCalls(readResult.calls)
            CallLogReadResult.PermissionDenied -> CallLogImportResult.PermissionDenied
            is CallLogReadResult.Error -> CallLogImportResult.Error(readResult.message)
        }
    }

    private suspend fun reconcileCalls(readCalls: List<CallLog>): CallLogImportResult =
        withContext(ioDispatcher) {
            val settings = appSettingsRepository.getSettings()
            val activeSims = simInfoProvider.getActiveSims()
            val enforceSimFilter = activeSims.size >= 2 && settings.selectedSim != SimSelection.BOTH
            val allowUnknownSlot = !readCalls.any { it.simSlot != null }
            val filteredCalls = if (enforceSimFilter) {
                readCalls.filter { settings.selectedSim.matchesSimSlot(it.simSlot, allowUnknownSlot) }
            } else {
                readCalls
            }

            val seenSystemIds = HashSet<String>(filteredCalls.size)
            val newCalls = mutableListOf<CallLog>()
            val changedCallCandidates = mutableListOf<CallLog>()
            var updatedCount = 0

            for (incoming in filteredCalls) {
                val sysId = incoming.systemCallLogId
                if (sysId != null) {
                    if (!seenSystemIds.add(sysId)) continue
                    val existing = callLogRepository.getCallBySystemCallLogId(sysId)
                    if (existing != null) {
                        val merged = mergeCallMetadataPreservingState(existing, incoming)
                        if (merged != null) {
                            callLogRepository.updateCall(merged)
                            changedCallCandidates.add(merged)
                            updatedCount++
                        } else if (existing.latitude == null) {
                            changedCallCandidates.add(existing)
                        }
                        continue
                    }
                } else if (callLogRepository.existsByEventId(incoming.eventId)) {
                    continue
                }
                newCalls.add(incoming)
            }

            if (newCalls.isNotEmpty()) {
                callLogRepository.saveCalls(newCalls)
            }

            // Capture fresh location only for the most recent call if it ended recently and lacks location
            val recentLocationTarget = (newCalls + changedCallCandidates)
                .filter { it.latitude == null }
                .maxByOrNull { it.callTimestamp }

            if (recentLocationTarget != null) {
                val callEndMillis = recentLocationTarget.callTimestamp +
                    (recentLocationTarget.durationSeconds.coerceAtLeast(0L) * 1_000L)
                val captured = callLocationProvider.captureFreshLocation(callEndMillis)
                if (captured != null) {
                    callLogRepository.updateLocation(
                        eventId = recentLocationTarget.eventId,
                        latitude = captured.latitude,
                        longitude = captured.longitude,
                        locationName = captured.locationName,
                        locationCapturedAt = captured.capturedAtMillis,
                        resetSyncState = true
                    )
                }
            }

            // Discover and strictly match any OEM-saved call recording to recent answered calls.
            try {
                callRecordingAutoImporter.autoImportMatchedRecordingsAfterCall()
            } catch (_: Exception) {
                // Recording discovery must never block or fail call-log tracking.
            }

            if (newCalls.isNotEmpty() || updatedCount > 0) {
                callSyncScheduler.enqueuePendingSync()
            }

            CallLogImportResult.Success(
                importedCount = newCalls.size,
                updatedCount = updatedCount,
                totalReadCount = filteredCalls.size,
                syncedAtMillis = System.currentTimeMillis()
            )
        }

    private fun mergeCallMetadataPreservingState(
        existing: CallLog,
        incoming: CallLog
    ): CallLog? {
        val hasMetadataChanged =
            existing.phoneNumber != incoming.phoneNumber ||
                existing.contactName != incoming.contactName ||
                existing.callType != incoming.callType ||
                existing.callStatus != incoming.callStatus ||
                existing.callTimestamp != incoming.callTimestamp ||
                existing.durationSeconds != incoming.durationSeconds ||
                existing.countryCode != incoming.countryCode ||
                existing.userNumber != incoming.userNumber ||
                existing.simSlot != incoming.simSlot

        if (!hasMetadataChanged) return null

        // Preserve local primary key, stable eventId, recording fields, location, and mark metadata pending re-sync.
        return existing.copy(
            phoneNumber = incoming.phoneNumber,
            contactName = incoming.contactName,
            callType = incoming.callType,
            callStatus = incoming.callStatus,
            callTimestamp = incoming.callTimestamp,
            durationSeconds = incoming.durationSeconds,
            countryCode = incoming.countryCode,
            userNumber = incoming.userNumber,
            simSlot = incoming.simSlot,
            synced = false,
            syncStatus = SyncStatus.PENDING,
            syncError = null
        )
    }
}
