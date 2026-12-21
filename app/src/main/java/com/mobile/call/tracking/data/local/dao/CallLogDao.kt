package com.mobile.call.tracking.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import com.mobile.call.tracking.data.local.entity.CallLogEntity
import com.mobile.call.tracking.data.local.entity.CallLogWithRecordings
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for local call log metadata queries, searches,
 * filters, duplicate checks, and mutations.
 */
@Dao
interface CallLogDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(callLog: CallLogEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(callLogs: List<CallLogEntity>): List<Long>

    @Update
    suspend fun update(callLog: CallLogEntity)

    @Upsert
    suspend fun upsert(callLog: CallLogEntity): Long

    @Delete
    suspend fun delete(callLog: CallLogEntity)

    @Query("DELETE FROM call_logs WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM call_logs WHERE event_id = :eventId")
    suspend fun deleteByEventId(eventId: String): Int

    @Query("SELECT * FROM call_logs ORDER BY call_timestamp DESC")
    suspend fun getAll(): List<CallLogEntity>

    @Query("SELECT * FROM call_logs ORDER BY call_timestamp DESC")
    fun observeAll(): Flow<List<CallLogEntity>>

    @Transaction
    @Query("SELECT * FROM call_logs ORDER BY call_timestamp DESC")
    fun observeAllWithRecordings(): Flow<List<CallLogWithRecordings>>

    @Query(
        """
        SELECT * FROM call_logs
        WHERE IFNULL(phone_number, '') LIKE '%' || :query || '%'
           OR IFNULL(contact_name, '') LIKE '%' || :query || '%'
        ORDER BY call_timestamp DESC
        """
    )
    fun observeSearch(query: String): Flow<List<CallLogEntity>>

    @Query(
        """
        SELECT * FROM call_logs
        WHERE IFNULL(phone_number, '') LIKE '%' || :query || '%'
           OR IFNULL(contact_name, '') LIKE '%' || :query || '%'
        ORDER BY call_timestamp DESC
        """
    )
    suspend fun search(query: String): List<CallLogEntity>

    @Query("SELECT * FROM call_logs WHERE call_type = :callType ORDER BY call_timestamp DESC")
    fun observeByCallType(callType: String): Flow<List<CallLogEntity>>

    @Query("SELECT * FROM call_logs WHERE call_type IN (:callTypes) ORDER BY call_timestamp DESC")
    fun observeByCallTypes(callTypes: List<String>): Flow<List<CallLogEntity>>

    @Query(
        """
        SELECT * FROM call_logs
        WHERE call_timestamp BETWEEN :startMillis AND :endMillis
        ORDER BY call_timestamp DESC
        """
    )
    fun observeByDateRange(startMillis: Long, endMillis: Long): Flow<List<CallLogEntity>>

    @Query("SELECT * FROM call_logs ORDER BY call_timestamp DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<CallLogEntity>>

    @Query("SELECT * FROM call_logs ORDER BY call_timestamp DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<CallLogEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM call_logs WHERE event_id = :eventId)")
    suspend fun existsByEventId(eventId: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM call_logs WHERE system_call_log_id = :systemCallLogId)")
    suspend fun existsBySystemCallLogId(systemCallLogId: String): Boolean

    @Query("SELECT * FROM call_logs WHERE event_id = :eventId LIMIT 1")
    suspend fun getByEventId(eventId: String): CallLogEntity?

    @Query("SELECT * FROM call_logs WHERE event_id = :eventId LIMIT 1")
    fun observeByEventId(eventId: String): Flow<CallLogEntity?>

    @Query("SELECT * FROM call_logs WHERE system_call_log_id = :systemCallLogId LIMIT 1")
    suspend fun getBySystemCallLogId(systemCallLogId: String): CallLogEntity?

    @Query("SELECT * FROM call_logs WHERE synced = 0 ORDER BY call_timestamp ASC")
    suspend fun getPendingMetadataSyncCalls(): List<CallLogEntity>

    @Query("SELECT COUNT(*) FROM call_logs")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM call_logs WHERE synced = 1")
    fun observeSyncedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM call_logs WHERE synced = 0 AND sync_status != 'FAILED'")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM call_logs WHERE synced = 0 AND sync_status = 'FAILED'")
    fun observeFailedCount(): Flow<Int>

    @Query(
        """
        UPDATE call_logs
        SET synced = :synced,
            sync_status = :syncStatus,
            last_sync_attempt = :lastSyncAttempt,
            sync_error = :syncError
        WHERE event_id = :eventId
        """
    )
    suspend fun updateMetadataSyncState(
        eventId: String,
        synced: Boolean,
        syncStatus: String,
        lastSyncAttempt: Long,
        syncError: String?
    ): Int

    @Query(
        """
        UPDATE call_logs
        SET latitude = :latitude,
            longitude = :longitude,
            location_name = :locationName,
            location_captured_at = :locationCapturedAt,
            synced = CASE WHEN :resetSyncState THEN 0 ELSE synced END,
            sync_status = CASE WHEN :resetSyncState THEN 'PENDING' ELSE sync_status END
        WHERE event_id = :eventId
        """
    )
    suspend fun updateLocation(
        eventId: String,
        latitude: Double?,
        longitude: Double?,
        locationName: String?,
        locationCapturedAt: Long?,
        resetSyncState: Boolean
    ): Int

    @Query(
        """
        UPDATE call_logs
        SET recording_status = :recordingStatus,
            recording_available = :recordingAvailable,
            recording_reference = :recordingReference
        WHERE event_id = :eventId
        """
    )
    suspend fun updateRecordingAvailability(
        eventId: String,
        recordingStatus: String,
        recordingAvailable: Boolean,
        recordingReference: String?
    ): Int
}
