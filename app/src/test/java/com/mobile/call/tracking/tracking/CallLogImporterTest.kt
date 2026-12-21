package com.mobile.call.tracking.tracking

import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallStatus
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.CallWithRecordings
import com.mobile.call.tracking.domain.model.RecordingStatus
import com.mobile.call.tracking.domain.model.SyncStatus
import com.mobile.call.tracking.domain.repository.CallLogRepository
import com.mobile.call.tracking.recording.CallRecordingAutoImporter
import com.mobile.call.tracking.recording.RecordingDiscoveryResult
import com.mobile.call.tracking.tracking.location.CallLocationProvider
import com.mobile.call.tracking.tracking.location.CapturedLocation
import com.mobile.call.tracking.worker.CallSyncScheduler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CallLogImporterTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Test
    fun importsOnlyMissingCallsAndPreservesExistingRecordingMetadata() = runTest(dispatcher) {
        val existingCall = sampleCall(
            eventId = "evt-existing",
            systemCallLogId = "100",
            contactName = null,
            durationSeconds = 0L,
            recordingStatus = RecordingStatus.IMPORTED,
            createdAt = 999L
        )
        val repository = FakeCallLogRepository(listOf(existingCall))

        val reader = FakeCallLogReader(
            CallLogReadResult.Success(
                listOf(
                    // Same systemCallLogId with updated contact name and duration
                    sampleCall(
                        eventId = "evt-dup",
                        systemCallLogId = "100",
                        contactName = "Jordan",
                        durationSeconds = 45L
                    ),
                    sampleCall(eventId = "evt-new-1", systemCallLogId = "101"),
                    sampleCall(eventId = "evt-new-dup-in-batch", systemCallLogId = "101"),
                    sampleCall(eventId = "evt-new-2", systemCallLogId = "102")
                )
            )
        )

        val locationProvider = FakeCallLocationProvider()
        val recordingAutoImporter = FakeCallRecordingAutoImporter()
        val syncScheduler = FakeCallSyncScheduler()
        val importer = CallLogImporter(
            reader,
            repository,
            locationProvider,
            recordingAutoImporter,
            syncScheduler,
            dispatcher
        )
        val result = importer.importRecentCalls()

        assertTrue(result is CallLogImportResult.Success)
        val success = result as CallLogImportResult.Success
        assertEquals(2, success.importedCount)
        assertEquals(1, success.updatedCount)
        assertEquals(4, success.totalReadCount)
        assertEquals(1, recordingAutoImporter.callCount)
        assertEquals(1, syncScheduler.enqueueCount)

        val stored = repository.getAllCalls()
        assertEquals(3, stored.size)
        val updatedExisting = stored.first { it.systemCallLogId == "100" }
        assertEquals("evt-existing", updatedExisting.eventId)
        assertEquals("Jordan", updatedExisting.contactName)
        assertEquals(45L, updatedExisting.durationSeconds)
        assertEquals(RecordingStatus.IMPORTED, updatedExisting.recordingStatus)
        assertEquals(999L, updatedExisting.createdAt)
    }

    @Test
    fun returnsPermissionDeniedWhenReaderLacksPermission() = runTest(dispatcher) {
        val repository = FakeCallLogRepository(emptyList())
        val reader = FakeCallLogReader(CallLogReadResult.PermissionDenied)

        val locationProvider = FakeCallLocationProvider()
        val recordingAutoImporter = FakeCallRecordingAutoImporter()
        val syncScheduler = FakeCallSyncScheduler()
        val importer = CallLogImporter(
            reader,
            repository,
            locationProvider,
            recordingAutoImporter,
            syncScheduler,
            dispatcher
        )
        val result = importer.importRecentCalls()

        assertEquals(CallLogImportResult.PermissionDenied, result)
        assertTrue(repository.getAllCalls().isEmpty())
        assertEquals(0, recordingAutoImporter.callCount)
        assertEquals(0, syncScheduler.enqueueCount)
    }

    @Test
    fun capturesFreshLocationForRecentNewCallWithoutBlockingOlderCalls() = runTest(dispatcher) {
        val now = System.currentTimeMillis()
        val recentCall = sampleCall(
            eventId = "evt-recent",
            systemCallLogId = "201",
            callTimestamp = now - 5_000L
        )
        val repository = FakeCallLogRepository(emptyList())
        val reader = FakeCallLogReader(CallLogReadResult.Success(listOf(recentCall)))
        val locationProvider = FakeCallLocationProvider(
            CapturedLocation(17.385044, 78.486671, "Hyderabad, Telangana, India", now)
        )
        val recordingAutoImporter = FakeCallRecordingAutoImporter()
        val syncScheduler = FakeCallSyncScheduler()
        val importer = CallLogImporter(
            reader,
            repository,
            locationProvider,
            recordingAutoImporter,
            syncScheduler,
            dispatcher
        )

        val result = importer.importRecentCalls()
        assertTrue(result is CallLogImportResult.Success)
        val stored = repository.getCallByEventId("evt-recent")
        assertEquals(17.385044, stored?.latitude)
        assertEquals(78.486671, stored?.longitude)
        assertEquals("Hyderabad, Telangana, India", stored?.locationName)
        assertEquals(1, syncScheduler.enqueueCount)
    }

    private fun sampleCall(
        eventId: String,
        systemCallLogId: String?,
        contactName: String? = "Jordan",
        durationSeconds: Long = 25L,
        callTimestamp: Long = 1_700_000_000_000L,
        recordingStatus: RecordingStatus = RecordingStatus.NONE,
        createdAt: Long = 1_700_000_000_000L
    ) = CallLog(
        eventId = eventId,
        systemCallLogId = systemCallLogId,
        phoneNumber = "+15550199",
        contactName = contactName,
        callType = CallType.INCOMING,
        callStatus = CallStatus.COMPLETED,
        callTimestamp = callTimestamp,
        durationSeconds = durationSeconds,
        recordingStatus = recordingStatus,
        createdAt = createdAt
    )

    private class FakeCallLogReader(
        private val result: CallLogReadResult
    ) : CallLogReader {
        override suspend fun readRecentCalls(limit: Int): CallLogReadResult = result
        override suspend fun readCallsSince(sinceTimestampMillis: Long, limit: Int): CallLogReadResult = result
    }

    private class FakeCallLogRepository(initial: List<CallLog>) : CallLogRepository {
        private val calls = MutableStateFlow(initial)

        override fun observeAllCalls(): Flow<List<CallLog>> = calls
        override fun observeAllCallsWithRecordings(): Flow<List<CallWithRecordings>> =
            MutableStateFlow(emptyList())
        override fun observeRecentCalls(limit: Int): Flow<List<CallLog>> = calls
        override fun observeCallsByType(callType: CallType): Flow<List<CallLog>> = calls
        override fun observeCallsByTypes(callTypes: Set<CallType>): Flow<List<CallLog>> = calls
        override fun observeCallsByDateRange(startMillis: Long, endMillis: Long): Flow<List<CallLog>> = calls
        override fun searchCalls(query: String): Flow<List<CallLog>> = calls
        override fun observeCallByEventId(eventId: String): Flow<CallLog?> =
            MutableStateFlow(calls.value.firstOrNull { it.eventId == eventId })
        override suspend fun getAllCalls(): List<CallLog> = calls.value
        override suspend fun getRecentCalls(limit: Int): List<CallLog> = calls.value.take(limit)
        override suspend fun getCallByEventId(eventId: String): CallLog? =
            calls.value.firstOrNull { it.eventId == eventId }
        override suspend fun getCallBySystemCallLogId(systemCallLogId: String): CallLog? =
            calls.value.firstOrNull { it.systemCallLogId == systemCallLogId }
        override suspend fun existsByEventId(eventId: String): Boolean =
            calls.value.any { it.eventId == eventId }
        override suspend fun existsBySystemCallLogId(systemCallLogId: String): Boolean =
            calls.value.any { it.systemCallLogId == systemCallLogId }
        override suspend fun saveCall(callLog: CallLog): Long {
            calls.value = calls.value + callLog
            return 1L
        }
        override suspend fun saveCalls(callLogs: List<CallLog>): List<Long> {
            calls.value = calls.value + callLogs
            return callLogs.mapIndexed { idx, _ -> (idx + 1).toLong() }
        }
        override suspend fun updateCall(callLog: CallLog) {
            calls.value = calls.value.map {
                if (it.eventId == callLog.eventId) callLog else it
            }
        }
        override suspend fun deleteCall(callLog: CallLog) = Unit
        override suspend fun deleteCallByEventId(eventId: String): Boolean = false
        override suspend fun updateLocation(
            eventId: String,
            latitude: Double?,
            longitude: Double?,
            locationName: String?,
            locationCapturedAt: Long?,
            resetSyncState: Boolean
        ) {
            calls.value = calls.value.map {
                if (it.eventId == eventId) {
                    it.copy(
                        latitude = latitude,
                        longitude = longitude,
                        locationName = locationName,
                        locationCapturedAt = locationCapturedAt,
                        synced = if (resetSyncState) false else it.synced,
                        syncStatus = if (resetSyncState) SyncStatus.PENDING else it.syncStatus
                    )
                } else it
            }
        }
        override suspend fun updateRecordingAvailability(
            eventId: String,
            recordingStatus: RecordingStatus,
            recordingAvailable: Boolean,
            recordingReference: String?
        ) = Unit
    }

    private class FakeCallLocationProvider(
        private val location: CapturedLocation? = null
    ) : CallLocationProvider {
        override fun hasLocationPermission(): Boolean = location != null
        override fun hasFineLocationPermission(): Boolean = location != null
        override fun isLocationEnabled(): Boolean = location != null
        override suspend fun captureFreshLocation(callEndTimeMillis: Long): CapturedLocation? = location
    }

    private class FakeCallRecordingAutoImporter : CallRecordingAutoImporter {
        var callCount: Int = 0
        override suspend fun autoImportMatchedRecordingsAfterCall(): RecordingDiscoveryResult {
            callCount++
            return RecordingDiscoveryResult.Success(0, 0, 0, 0, 0L)
        }
    }

    private class FakeCallSyncScheduler : CallSyncScheduler {
        var enqueueCount: Int = 0
        override fun enqueuePendingSync() {
            enqueueCount++
        }
    }
}
