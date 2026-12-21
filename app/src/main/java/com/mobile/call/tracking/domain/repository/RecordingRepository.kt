package com.mobile.call.tracking.domain.repository

import com.mobile.call.tracking.domain.model.Recording
import kotlinx.coroutines.flow.Flow

/**
 * Local-first repository contract for managing call recording metadata.
 */
interface RecordingRepository {

    fun observeAllRecordings(): Flow<List<Recording>>

    fun observeUnassignedRecordings(): Flow<List<Recording>>

    fun observeRecordingsForCall(callEventId: String): Flow<List<Recording>>

    suspend fun existsBySourceIdentifier(sourceIdentifier: String): Boolean

    suspend fun getRecordingsForCall(callEventId: String): List<Recording>

    suspend fun getRecordingById(recordingId: String): Recording?

    suspend fun saveRecording(recording: Recording): Long

    suspend fun updateRecording(recording: Recording)

    suspend fun deleteRecording(recording: Recording)

    suspend fun deleteRecordingById(recordingId: String): Boolean
}
