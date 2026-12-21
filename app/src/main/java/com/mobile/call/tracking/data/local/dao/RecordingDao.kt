package com.mobile.call.tracking.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import com.mobile.call.tracking.data.local.entity.RecordingEntity
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for local recording metadata associated with call records.
 */
@Dao
interface RecordingDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(recording: RecordingEntity): Long

    @Update
    suspend fun update(recording: RecordingEntity)

    @Upsert
    suspend fun upsert(recording: RecordingEntity): Long

    @Query("SELECT * FROM recordings WHERE call_event_id = :callEventId ORDER BY created_at DESC")
    suspend fun getByCallEventId(callEventId: String): List<RecordingEntity>

    @Query("SELECT * FROM recordings WHERE call_event_id = :callEventId ORDER BY created_at DESC")
    fun observeByCallEventId(callEventId: String): Flow<List<RecordingEntity>>

    @Query("SELECT * FROM recordings WHERE recording_id = :recordingId LIMIT 1")
    suspend fun getByRecordingId(recordingId: String): RecordingEntity?

    @Query("SELECT * FROM recordings WHERE call_event_id IS NULL ORDER BY created_at DESC")
    fun observeUnassigned(): Flow<List<RecordingEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM recordings WHERE source_identifier = :sourceIdentifier)")
    suspend fun existsBySourceIdentifier(sourceIdentifier: String): Boolean

    @Query("SELECT * FROM recordings ORDER BY created_at DESC")
    fun observeAll(): Flow<List<RecordingEntity>>

    @Query("SELECT * FROM recordings ORDER BY created_at DESC")
    suspend fun getAll(): List<RecordingEntity>

    @Delete
    suspend fun delete(recording: RecordingEntity)

    @Query("DELETE FROM recordings WHERE recording_id = :recordingId")
    suspend fun deleteByRecordingId(recordingId: String): Int

    @Query("DELETE FROM recordings WHERE call_event_id = :callEventId")
    suspend fun deleteByCallEventId(callEventId: String): Int

    @Query(
        """
        SELECT * FROM recordings
        WHERE call_event_id IS NOT NULL AND recording_synced = 0
        ORDER BY created_at ASC
        """
    )
    suspend fun getPendingRecordingSync(): List<RecordingEntity>

    @Query(
        """
        SELECT * FROM recordings
        WHERE call_event_id = :callEventId AND recording_synced = 0
        ORDER BY created_at ASC
        """
    )
    suspend fun getPendingRecordingSyncForCall(callEventId: String): List<RecordingEntity>

    @Query("SELECT COUNT(*) FROM recordings WHERE call_event_id IS NOT NULL AND recording_synced = 0")
    fun observePendingSyncCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM recordings WHERE call_event_id IS NOT NULL AND recording_synced = 1")
    fun observeSyncedCount(): Flow<Int>

    @Query(
        """
        UPDATE recordings
        SET recording_synced = :recordingSynced,
            recording_sync_status = :syncStatus,
            recording_sync_error = :syncError,
            recording_file_name = COALESCE(:recordingFileName, recording_file_name)
        WHERE recording_id = :recordingId
        """
    )
    suspend fun updateRecordingSyncState(
        recordingId: String,
        recordingSynced: Boolean,
        syncStatus: String,
        syncError: String?,
        recordingFileName: String?
    ): Int
}
