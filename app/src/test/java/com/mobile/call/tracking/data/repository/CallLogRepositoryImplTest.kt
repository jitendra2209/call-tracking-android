package com.mobile.call.tracking.data.repository

import com.mobile.call.tracking.data.local.dao.CallLogDao
import com.mobile.call.tracking.data.local.entity.CallLogEntity
import com.mobile.call.tracking.data.local.entity.CallLogWithRecordings
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallStatus
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.RecordingStatus
import com.mobile.call.tracking.domain.model.SyncStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CallLogRepositoryImplTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Test
    fun saveCallObserveSearchFilterAndDeleteWork() = runTest(dispatcher) {
        val fakeDao = FakeCallLogDao()
        val repository = CallLogRepositoryImpl(fakeDao, dispatcher)

        val incoming = sampleCall("evt-1", "sys-1", "+15551111", "Alice", CallType.INCOMING, 1_000L)
        val outgoing = sampleCall("evt-2", "sys-2", "+15552222", "Bob", CallType.OUTGOING, 2_000L)
        val missed = sampleCall("evt-3", null, "+15553333", "Charlie", CallType.MISSED, 3_000L)

        repository.saveCalls(listOf(incoming, outgoing, missed))

        assertEquals(listOf("evt-3", "evt-2", "evt-1"), repository.observeAllCalls().first().map { it.eventId })
        assertEquals(listOf("evt-3", "evt-2"), repository.observeRecentCalls(2).first().map { it.eventId })
        assertEquals(listOf("evt-2"), repository.observeCallsByType(CallType.OUTGOING).first().map { it.eventId })
        assertEquals(listOf("evt-2", "evt-1"), repository.observeCallsByDateRange(1_000L, 2_000L).first().map { it.eventId })
        assertEquals(listOf("evt-2"), repository.searchCalls("bob").first().map { it.eventId })
        assertEquals(3, repository.searchCalls("   ").first().size)

        assertTrue(repository.existsByEventId("evt-1"))
        assertTrue(repository.existsBySystemCallLogId("sys-2"))
        assertFalse(repository.existsBySystemCallLogId("   "))

        assertTrue(repository.deleteCallByEventId("evt-2"))
        assertFalse(repository.existsByEventId("evt-2"))
    }

    @Test
    fun emptyCallTypesSetEmitsEmptyList() = runTest(dispatcher) {
        val fakeDao = FakeCallLogDao()
        val repository = CallLogRepositoryImpl(fakeDao, dispatcher)
        repository.saveCall(sampleCall("evt-1", "sys-1", "+15551111", "Alice", CallType.INCOMING, 1_000L))

        assertTrue(repository.observeCallsByTypes(emptySet()).first().isEmpty())
    }

    private fun sampleCall(
        eventId: String,
        systemCallLogId: String?,
        phone: String?,
        name: String?,
        type: CallType,
        timestamp: Long
    ) = CallLog(
        eventId = eventId,
        systemCallLogId = systemCallLogId,
        phoneNumber = phone,
        contactName = name,
        callType = type,
        callStatus = CallStatus.COMPLETED,
        callTimestamp = timestamp,
        durationSeconds = 30L,
        recordingStatus = RecordingStatus.NONE,
        createdAt = timestamp
    )

    private class FakeCallLogDao : CallLogDao {
        private val state = MutableStateFlow<List<CallLogEntity>>(emptyList())
        private var nextId = 1L

        override suspend fun insert(callLog: CallLogEntity): Long {
            val row = callLog.copy(id = nextId++)
            state.value = state.value + row
            return row.id
        }

        override suspend fun insertAll(callLogs: List<CallLogEntity>): List<Long> =
            callLogs.map { item ->
                if (state.value.any { it.eventId == item.eventId }) -1L else insert(item)
            }

        override suspend fun update(callLog: CallLogEntity) {
            state.value = state.value.map { if (it.eventId == callLog.eventId) callLog else it }
        }

        override suspend fun upsert(callLog: CallLogEntity): Long {
            val existing = state.value.firstOrNull { it.eventId == callLog.eventId }
            return if (existing == null) {
                insert(callLog)
            } else {
                update(callLog.copy(id = existing.id))
                -1L
            }
        }

        override suspend fun delete(callLog: CallLogEntity) {
            state.value = state.value.filterNot { it.eventId == callLog.eventId }
        }

        override suspend fun deleteById(id: Long): Int {
            val before = state.value.size
            state.value = state.value.filterNot { it.id == id }
            return before - state.value.size
        }

        override suspend fun deleteByEventId(eventId: String): Int {
            val before = state.value.size
            state.value = state.value.filterNot { it.eventId == eventId }
            return before - state.value.size
        }

        override suspend fun getAll(): List<CallLogEntity> =
            state.value.sortedByDescending { it.callTimestamp }

        override fun observeAll(): Flow<List<CallLogEntity>> =
            state.map { list -> list.sortedByDescending { it.callTimestamp } }

        override fun observeAllWithRecordings(): Flow<List<CallLogWithRecordings>> =
            observeAll().map { list -> list.map { CallLogWithRecordings(it, emptyList()) } }

        override fun observeSearch(query: String): Flow<List<CallLogEntity>> =
            observeAll().map { list ->
                list.filter {
                    (it.phoneNumber?.contains(query, ignoreCase = true) == true) ||
                        (it.contactName?.contains(query, ignoreCase = true) == true)
                }
            }

        override suspend fun search(query: String): List<CallLogEntity> =
            observeSearch(query).first()

        override fun observeByCallType(callType: String): Flow<List<CallLogEntity>> =
            observeAll().map { list -> list.filter { it.callType == callType } }

        override fun observeByCallTypes(callTypes: List<String>): Flow<List<CallLogEntity>> =
            observeAll().map { list -> list.filter { it.callType in callTypes } }

        override fun observeByDateRange(startMillis: Long, endMillis: Long): Flow<List<CallLogEntity>> =
            observeAll().map { list -> list.filter { it.callTimestamp in startMillis..endMillis } }

        override fun observeRecent(limit: Int): Flow<List<CallLogEntity>> =
            observeAll().map { list -> list.take(limit) }

        override suspend fun getRecent(limit: Int): List<CallLogEntity> =
            getAll().take(limit)

        override suspend fun existsByEventId(eventId: String): Boolean =
            state.value.any { it.eventId == eventId }

        override suspend fun existsBySystemCallLogId(systemCallLogId: String): Boolean =
            state.value.any { it.systemCallLogId == systemCallLogId }

        override suspend fun getByEventId(eventId: String): CallLogEntity? =
            state.value.firstOrNull { it.eventId == eventId }

        override fun observeByEventId(eventId: String): Flow<CallLogEntity?> =
            state.map { list -> list.firstOrNull { it.eventId == eventId } }

        override suspend fun getBySystemCallLogId(systemCallLogId: String): CallLogEntity? =
            state.value.firstOrNull { it.systemCallLogId == systemCallLogId }

        override suspend fun getPendingMetadataSyncCalls(): List<CallLogEntity> =
            state.value.filter { !it.synced }.sortedBy { it.callTimestamp }

        override fun observeTotalCount(): Flow<Int> =
            state.map { it.size }

        override fun observeSyncedCount(): Flow<Int> =
            state.map { list -> list.count { it.synced } }

        override fun observePendingCount(): Flow<Int> =
            state.map { list -> list.count { !it.synced && it.syncStatus != SyncStatus.FAILED.name } }

        override fun observeFailedCount(): Flow<Int> =
            state.map { list -> list.count { !it.synced && it.syncStatus == SyncStatus.FAILED.name } }

        override suspend fun updateMetadataSyncState(
            eventId: String,
            synced: Boolean,
            syncStatus: String,
            lastSyncAttempt: Long,
            syncError: String?
        ): Int {
            var updated = 0
            state.value = state.value.map {
                if (it.eventId == eventId) {
                    updated++
                    it.copy(
                        synced = synced,
                        syncStatus = syncStatus,
                        lastSyncAttempt = lastSyncAttempt,
                        syncError = syncError
                    )
                } else it
            }
            return updated
        }

        override suspend fun updateLocation(
            eventId: String,
            latitude: Double?,
            longitude: Double?,
            locationName: String?,
            locationCapturedAt: Long?,
            resetSyncState: Boolean
        ): Int {
            var updated = 0
            state.value = state.value.map {
                if (it.eventId == eventId) {
                    updated++
                    it.copy(
                        latitude = latitude,
                        longitude = longitude,
                        locationName = locationName,
                        locationCapturedAt = locationCapturedAt,
                        synced = if (resetSyncState) false else it.synced,
                        syncStatus = if (resetSyncState) SyncStatus.PENDING.name else it.syncStatus
                    )
                } else it
            }
            return updated
        }

        override suspend fun updateRecordingAvailability(
            eventId: String,
            recordingStatus: String,
            recordingAvailable: Boolean,
            recordingReference: String?
        ): Int {
            var updated = 0
            state.value = state.value.map {
                if (it.eventId == eventId) {
                    updated++
                    it.copy(
                        recordingStatus = recordingStatus,
                        recordingAvailable = recordingAvailable,
                        recordingReference = recordingReference
                    )
                } else it
            }
            return updated
        }
    }
}
