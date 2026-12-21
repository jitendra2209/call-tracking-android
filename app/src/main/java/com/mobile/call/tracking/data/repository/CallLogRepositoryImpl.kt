package com.mobile.call.tracking.data.repository

import com.mobile.call.tracking.core.di.IoDispatcher
import com.mobile.call.tracking.data.local.dao.CallLogDao
import com.mobile.call.tracking.data.local.mapper.toDomain
import com.mobile.call.tracking.data.local.mapper.toEntity
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.CallWithRecordings
import com.mobile.call.tracking.domain.repository.CallLogRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Room-backed implementation of [CallLogRepository].
 * All database mutations and one-shot reads run on [ioDispatcher].
 */
class CallLogRepositoryImpl @Inject constructor(
    private val callLogDao: CallLogDao,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : CallLogRepository {

    override fun observeAllCalls(): Flow<List<CallLog>> =
        callLogDao.observeAll()
            .map { entities -> entities.map { it.toDomain() } }
            .flowOn(ioDispatcher)

    override fun observeAllCallsWithRecordings(): Flow<List<CallWithRecordings>> =
        callLogDao.observeAllWithRecordings()
            .map { entities -> entities.map { it.toDomain() } }
            .flowOn(ioDispatcher)

    override fun observeRecentCalls(limit: Int): Flow<List<CallLog>> {
        require(limit > 0) { "limit must be positive, was $limit" }
        return callLogDao.observeRecent(limit)
            .map { entities -> entities.map { it.toDomain() } }
            .flowOn(ioDispatcher)
    }

    override fun observeCallsByType(callType: CallType): Flow<List<CallLog>> =
        callLogDao.observeByCallType(callType.name)
            .map { entities -> entities.map { it.toDomain() } }
            .flowOn(ioDispatcher)

    override fun observeCallsByTypes(callTypes: Set<CallType>): Flow<List<CallLog>> {
        if (callTypes.isEmpty()) return flowOf(emptyList())
        return callLogDao.observeByCallTypes(callTypes.map { it.name })
            .map { entities -> entities.map { it.toDomain() } }
            .flowOn(ioDispatcher)
    }

    override fun observeCallsByDateRange(startMillis: Long, endMillis: Long): Flow<List<CallLog>> {
        require(startMillis <= endMillis) {
            "startMillis ($startMillis) must be <= endMillis ($endMillis)"
        }
        return callLogDao.observeByDateRange(startMillis, endMillis)
            .map { entities -> entities.map { it.toDomain() } }
            .flowOn(ioDispatcher)
    }

    override fun searchCalls(query: String): Flow<List<CallLog>> {
        val trimmed = query.trim()
        return if (trimmed.isEmpty()) {
            observeAllCalls()
        } else {
            callLogDao.observeSearch(trimmed)
                .map { entities -> entities.map { it.toDomain() } }
                .flowOn(ioDispatcher)
        }
    }

    override fun observeCallByEventId(eventId: String): Flow<CallLog?> =
        callLogDao.observeByEventId(eventId)
            .map { entity -> entity?.toDomain() }
            .flowOn(ioDispatcher)

    override suspend fun getAllCalls(): List<CallLog> = withContext(ioDispatcher) {
        callLogDao.getAll().map { it.toDomain() }
    }

    override suspend fun getRecentCalls(limit: Int): List<CallLog> {
        require(limit > 0) { "limit must be positive, was $limit" }
        return withContext(ioDispatcher) {
            callLogDao.getRecent(limit).map { it.toDomain() }
        }
    }

    override suspend fun getCallByEventId(eventId: String): CallLog? = withContext(ioDispatcher) {
        callLogDao.getByEventId(eventId)?.toDomain()
    }

    override suspend fun getCallBySystemCallLogId(systemCallLogId: String): CallLog? =
        withContext(ioDispatcher) {
            if (systemCallLogId.isBlank()) null
            else callLogDao.getBySystemCallLogId(systemCallLogId)?.toDomain()
        }

    override suspend fun existsByEventId(eventId: String): Boolean = withContext(ioDispatcher) {
        if (eventId.isBlank()) false else callLogDao.existsByEventId(eventId)
    }

    override suspend fun existsBySystemCallLogId(systemCallLogId: String): Boolean =
        withContext(ioDispatcher) {
            if (systemCallLogId.isBlank()) false
            else callLogDao.existsBySystemCallLogId(systemCallLogId)
        }

    override suspend fun saveCall(callLog: CallLog): Long = withContext(ioDispatcher) {
        callLogDao.upsert(callLog.toEntity())
    }

    override suspend fun saveCalls(callLogs: List<CallLog>): List<Long> = withContext(ioDispatcher) {
        if (callLogs.isEmpty()) emptyList()
        else callLogDao.insertAll(callLogs.map { it.toEntity() })
    }

    override suspend fun updateCall(callLog: CallLog) = withContext(ioDispatcher) {
        callLogDao.update(callLog.toEntity())
    }

    override suspend fun deleteCall(callLog: CallLog) = withContext(ioDispatcher) {
        callLogDao.delete(callLog.toEntity())
    }

    override suspend fun deleteCallByEventId(eventId: String): Boolean = withContext(ioDispatcher) {
        callLogDao.deleteByEventId(eventId) > 0
    }

    override suspend fun updateLocation(
        eventId: String,
        latitude: Double?,
        longitude: Double?,
        locationName: String?,
        locationCapturedAt: Long?,
        resetSyncState: Boolean
    ) {
        withContext(ioDispatcher) {
            callLogDao.updateLocation(
                eventId = eventId,
                latitude = latitude,
                longitude = longitude,
                locationName = locationName,
                locationCapturedAt = locationCapturedAt,
                resetSyncState = resetSyncState
            )
        }
    }

    override suspend fun updateRecordingAvailability(
        eventId: String,
        recordingStatus: com.mobile.call.tracking.domain.model.RecordingStatus,
        recordingAvailable: Boolean,
        recordingReference: String?
    ) {
        withContext(ioDispatcher) {
            callLogDao.updateRecordingAvailability(
                eventId = eventId,
                recordingStatus = recordingStatus.name,
                recordingAvailable = recordingAvailable,
                recordingReference = recordingReference
            )
        }
    }
}
