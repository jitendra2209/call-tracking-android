package com.mobile.call.tracking.data.repository

import com.mobile.call.tracking.data.local.dao.AppSettingsDao
import com.mobile.call.tracking.data.local.dao.RecordingDao
import com.mobile.call.tracking.data.local.entity.AppSettingsEntity
import com.mobile.call.tracking.data.local.entity.RecordingEntity
import com.mobile.call.tracking.domain.model.AppSettings
import com.mobile.call.tracking.domain.model.Recording
import com.mobile.call.tracking.domain.model.RecordingMode
import com.mobile.call.tracking.domain.model.RecordingSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RecordingAndSettingsRepositoryTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Test
    fun recordingRepositorySavesQueriesAndDeletesMetadata() = runTest(dispatcher) {
        val dao = FakeRecordingDao()
        val repository = RecordingRepositoryImpl(dao, dispatcher)

        val recording = Recording(
            recordingId = "rec-1",
            callEventId = "evt-1",
            filePath = "/tmp/call.m4a",
            fileSize = 1024L,
            mimeType = "audio/mp4",
            durationSeconds = 12L,
            recordingSource = RecordingSource.USER_IMPORT,
            createdAt = 100L
        )
        repository.saveRecording(recording)

        assertEquals(1, repository.observeAllRecordings().first().size)
        assertEquals(1, repository.getRecordingsForCall("evt-1").size)
        assertEquals("rec-1", repository.getRecordingById("rec-1")?.recordingId)

        assertTrue(repository.deleteRecordingById("rec-1"))
        assertNull(repository.getRecordingById("rec-1"))
    }

    @Test
    fun appSettingsRepositoryReturnsDefaultsAndUpdatesIndividually() = runTest(dispatcher) {
        val dao = FakeAppSettingsDao()
        val repository = AppSettingsRepositoryImpl(dao, dispatcher)

        assertEquals(AppSettings(), repository.observeSettings().first())
        assertTrue(repository.getSettings().recordingUploadEnabled)

        repository.updateAutoTrackingEnabled(false)
        repository.updateRecordingMode(RecordingMode.OFF)
        repository.updateApiEndpoint("https://example.com/v2/", "custom-hook.php", "custom-audio.php")

        val updated = repository.getSettings()
        assertFalse(updated.autoTrackingEnabled)
        assertEquals(RecordingMode.OFF, updated.recordingMode)
        assertTrue(updated.recordingUploadEnabled)
        assertEquals("https://example.com/v2", updated.apiBaseUrl)
        assertEquals("/custom-hook.php", updated.apiEndpoint)
        assertEquals("/custom-audio.php", updated.audioUploadEndpoint)
    }

    private class FakeRecordingDao : RecordingDao {
        private val state = MutableStateFlow<List<RecordingEntity>>(emptyList())
        private var nextId = 1L

        override suspend fun insert(recording: RecordingEntity): Long {
            val row = recording.copy(id = nextId++)
            state.value = state.value + row
            return row.id
        }

        override suspend fun update(recording: RecordingEntity) {
            state.value = state.value.map { if (it.recordingId == recording.recordingId) recording else it }
        }

        override suspend fun upsert(recording: RecordingEntity): Long {
            val existing = state.value.firstOrNull { it.recordingId == recording.recordingId }
            return if (existing == null) insert(recording) else {
                update(recording.copy(id = existing.id))
                -1L
            }
        }

        override suspend fun getByCallEventId(callEventId: String): List<RecordingEntity> =
            state.value.filter { it.callEventId == callEventId }.sortedByDescending { it.createdAt }

        override fun observeByCallEventId(callEventId: String): Flow<List<RecordingEntity>> =
            observeAll().map { list -> list.filter { it.callEventId == callEventId } }

        override suspend fun getByRecordingId(recordingId: String): RecordingEntity? =
            state.value.firstOrNull { it.recordingId == recordingId }

        override fun observeAll(): Flow<List<RecordingEntity>> =
            state.map { list -> list.sortedByDescending { it.createdAt } }

        override fun observeUnassigned(): Flow<List<RecordingEntity>> =
            observeAll().map { list -> list.filter { it.callEventId == null } }

        override suspend fun existsBySourceIdentifier(sourceIdentifier: String): Boolean =
            state.value.any { it.sourceIdentifier == sourceIdentifier }

        override suspend fun getAll(): List<RecordingEntity> =
            state.value.sortedByDescending { it.createdAt }

        override suspend fun delete(recording: RecordingEntity) {
            state.value = state.value.filterNot { it.recordingId == recording.recordingId }
        }

        override suspend fun deleteByRecordingId(recordingId: String): Int {
            val before = state.value.size
            state.value = state.value.filterNot { it.recordingId == recordingId }
            return before - state.value.size
        }

        override suspend fun deleteByCallEventId(callEventId: String): Int {
            val before = state.value.size
            state.value = state.value.filterNot { it.callEventId == callEventId }
            return before - state.value.size
        }

        override suspend fun getPendingRecordingSync(): List<RecordingEntity> =
            state.value.filter { it.callEventId != null && !it.recordingSynced }

        override suspend fun getPendingRecordingSyncForCall(callEventId: String): List<RecordingEntity> =
            state.value.filter { it.callEventId == callEventId && !it.recordingSynced }

        override fun observePendingSyncCount(): Flow<Int> =
            state.map { list -> list.count { it.callEventId != null && !it.recordingSynced } }

        override fun observeSyncedCount(): Flow<Int> =
            state.map { list -> list.count { it.recordingSynced } }

        override suspend fun updateRecordingSyncState(
            recordingId: String,
            recordingSynced: Boolean,
            syncStatus: String,
            syncError: String?,
            recordingFileName: String?
        ): Int {
            var updated = 0
            state.value = state.value.map {
                if (it.recordingId == recordingId) {
                    updated++
                    it.copy(
                        recordingSynced = recordingSynced,
                        recordingSyncStatus = syncStatus,
                        recordingSyncError = syncError,
                        recordingFileName = recordingFileName ?: it.recordingFileName
                    )
                } else it
            }
            return updated
        }
    }

    private class FakeAppSettingsDao : AppSettingsDao {
        private val state = MutableStateFlow<AppSettingsEntity?>(null)

        override fun observeSettings(id: Int): Flow<AppSettingsEntity?> = state

        override suspend fun getSettings(id: Int): AppSettingsEntity? = state.value

        override suspend fun upsertSettings(settings: AppSettingsEntity) {
            state.value = settings
        }
    }
}
