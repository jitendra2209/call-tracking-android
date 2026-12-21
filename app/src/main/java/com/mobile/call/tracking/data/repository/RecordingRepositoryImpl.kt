package com.mobile.call.tracking.data.repository

import com.mobile.call.tracking.core.di.IoDispatcher
import com.mobile.call.tracking.data.local.dao.RecordingDao
import com.mobile.call.tracking.data.local.mapper.toDomain
import com.mobile.call.tracking.data.local.mapper.toEntity
import com.mobile.call.tracking.domain.model.Recording
import com.mobile.call.tracking.domain.repository.RecordingRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Room-backed implementation of [RecordingRepository].
 */
class RecordingRepositoryImpl @Inject constructor(
    private val recordingDao: RecordingDao,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : RecordingRepository {

    override fun observeAllRecordings(): Flow<List<Recording>> =
        recordingDao.observeAll()
            .map { entities -> entities.map { it.toDomain() } }
            .flowOn(ioDispatcher)

    override fun observeUnassignedRecordings(): Flow<List<Recording>> =
        recordingDao.observeUnassigned()
            .map { entities -> entities.map { it.toDomain() } }
            .flowOn(ioDispatcher)

    override fun observeRecordingsForCall(callEventId: String): Flow<List<Recording>> =
        recordingDao.observeByCallEventId(callEventId)
            .map { entities -> entities.map { it.toDomain() } }
            .flowOn(ioDispatcher)

    override suspend fun existsBySourceIdentifier(sourceIdentifier: String): Boolean =
        withContext(ioDispatcher) {
            if (sourceIdentifier.isBlank()) false
            else recordingDao.existsBySourceIdentifier(sourceIdentifier)
        }

    override suspend fun getRecordingsForCall(callEventId: String): List<Recording> =
        withContext(ioDispatcher) {
            recordingDao.getByCallEventId(callEventId).map { it.toDomain() }
        }

    override suspend fun getRecordingById(recordingId: String): Recording? =
        withContext(ioDispatcher) {
            recordingDao.getByRecordingId(recordingId)?.toDomain()
        }

    override suspend fun saveRecording(recording: Recording): Long = withContext(ioDispatcher) {
        recordingDao.upsert(recording.toEntity())
    }

    override suspend fun updateRecording(recording: Recording) = withContext(ioDispatcher) {
        recordingDao.update(recording.toEntity())
    }

    override suspend fun deleteRecording(recording: Recording) = withContext(ioDispatcher) {
        recordingDao.delete(recording.toEntity())
    }

    override suspend fun deleteRecordingById(recordingId: String): Boolean =
        withContext(ioDispatcher) {
            recordingDao.deleteByRecordingId(recordingId) > 0
        }
}
