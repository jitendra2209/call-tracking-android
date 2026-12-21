package com.mobile.call.tracking.domain.repository

import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.CallWithRecordings
import kotlinx.coroutines.flow.Flow

/**
 * Local-first repository contract for reading, searching, filtering,
 * and persisting tracked call records.
 */
interface CallLogRepository {

    fun observeAllCalls(): Flow<List<CallLog>>

    fun observeAllCallsWithRecordings(): Flow<List<CallWithRecordings>>

    fun observeRecentCalls(limit: Int): Flow<List<CallLog>>

    fun observeCallsByType(callType: CallType): Flow<List<CallLog>>

    fun observeCallsByTypes(callTypes: Set<CallType>): Flow<List<CallLog>>

    fun observeCallsByDateRange(startMillis: Long, endMillis: Long): Flow<List<CallLog>>

    fun searchCalls(query: String): Flow<List<CallLog>>

    fun observeCallByEventId(eventId: String): Flow<CallLog?>

    suspend fun getAllCalls(): List<CallLog>

    suspend fun getRecentCalls(limit: Int): List<CallLog>

    suspend fun getCallByEventId(eventId: String): CallLog?

    suspend fun getCallBySystemCallLogId(systemCallLogId: String): CallLog?

    suspend fun existsByEventId(eventId: String): Boolean

    suspend fun existsBySystemCallLogId(systemCallLogId: String): Boolean

    suspend fun saveCall(callLog: CallLog): Long

    suspend fun saveCalls(callLogs: List<CallLog>): List<Long>

    suspend fun updateCall(callLog: CallLog)

    suspend fun deleteCall(callLog: CallLog)

    suspend fun deleteCallByEventId(eventId: String): Boolean

    suspend fun updateLocation(
        eventId: String,
        latitude: Double?,
        longitude: Double?,
        locationName: String?,
        locationCapturedAt: Long?,
        resetSyncState: Boolean
    )

    suspend fun updateRecordingAvailability(
        eventId: String,
        recordingStatus: com.mobile.call.tracking.domain.model.RecordingStatus,
        recordingAvailable: Boolean,
        recordingReference: String?
    )
}
