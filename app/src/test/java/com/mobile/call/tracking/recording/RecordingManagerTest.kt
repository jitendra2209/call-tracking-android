package com.mobile.call.tracking.recording

import com.mobile.call.tracking.domain.model.AppSettings
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallStatus
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.CallWithRecordings
import com.mobile.call.tracking.domain.model.Recording
import com.mobile.call.tracking.domain.model.RecordingMode
import com.mobile.call.tracking.domain.model.RecordingSource
import com.mobile.call.tracking.domain.model.RecordingStatus
import com.mobile.call.tracking.domain.model.SimSelection
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.domain.repository.CallLogRepository
import com.mobile.call.tracking.domain.repository.RecordingRepository
import com.mobile.call.tracking.recording.providers.DialerInfoProvider
import com.mobile.call.tracking.recording.providers.UnsupportedRecordingProvider
import com.mobile.call.tracking.worker.CallSyncScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream

class RecordingManagerTest {

    private val provider = UnsupportedRecordingProvider(
        dialerInfoProvider = object : DialerInfoProvider {
            override fun getDefaultDialerPackage(): String? = null
        }
    )

    @Test
    fun attachesImportedRecordingAndDeletesFileAndDbConsistently() = runTest {
        val callRepo = FakeCallLogRepository(
            listOf(
                CallLog(
                    id = 1L,
                    eventId = "evt-1",
                    phoneNumber = "+15550101",
                    callType = CallType.INCOMING,
                    callStatus = CallStatus.COMPLETED,
                    callTimestamp = 1_000L,
                    durationSeconds = 30L,
                    recordingStatus = RecordingStatus.NONE,
                    createdAt = 1_000L
                )
            )
        )
        val recordingRepo = FakeRecordingRepository()
        val settingsRepo = FakeAppSettingsRepository(recordingUploadEnabled = true)
        val fileStorage = FakeRecordingFileStorage()
        val syncScheduler = FakeCallSyncScheduler()
        val manager = RecordingManager(provider, recordingRepo, callRepo, settingsRepo, fileStorage, syncScheduler)

        val recording = Recording(
            recordingId = "rec-1",
            callEventId = "evt-1",
            filePath = "/data/user/0/pkg/files/recordings/rec_evt-1_rec-1.m4a",
            fileSize = 4096L,
            mimeType = "audio/mp4",
            durationSeconds = 30L,
            recordingSource = RecordingSource.USER_IMPORT,
            createdAt = 2_000L
        )

        assertTrue(manager.attachImportedRecording(recording))
        assertEquals(RecordingStatus.IMPORTED, callRepo.getCallByEventId("evt-1")?.recordingStatus)
        assertTrue(callRepo.getCallByEventId("evt-1")?.recordingAvailable == true)
        val savedRec = recordingRepo.getRecordingsForCall("evt-1").first()
        assertEquals(1, recordingRepo.getRecordingsForCall("evt-1").size)
        assertTrue(savedRec.recordingFileName?.endsWith(".m4a") == true)
        assertEquals(1, syncScheduler.enqueueCount)

        assertTrue(manager.deleteRecording("rec-1"))
        assertTrue(fileStorage.deletedPaths.contains(recording.filePath))
        assertTrue(recordingRepo.getRecordingsForCall("evt-1").isEmpty())
        assertEquals(RecordingStatus.NONE, callRepo.getCallByEventId("evt-1")?.recordingStatus)
        assertFalse(callRepo.getCallByEventId("evt-1")?.recordingAvailable == true)
    }

    @Test
    fun savesUnassignedRecordingAndAllowsExplicitLinkingAndDeletion() = runTest {
        val callRepo = FakeCallLogRepository(
            listOf(
                CallLog(
                    id = 1L,
                    eventId = "evt-1",
                    phoneNumber = "+15550101",
                    callType = CallType.OUTGOING,
                    callStatus = CallStatus.COMPLETED,
                    callTimestamp = 1_000L,
                    durationSeconds = 40L,
                    recordingStatus = RecordingStatus.NONE,
                    createdAt = 1_000L
                )
            )
        )
        val recordingRepo = FakeRecordingRepository()
        val settingsRepo = FakeAppSettingsRepository(recordingUploadEnabled = false)
        val fileStorage = FakeRecordingFileStorage()
        val syncScheduler = FakeCallSyncScheduler()
        val manager = RecordingManager(provider, recordingRepo, callRepo, settingsRepo, fileStorage, syncScheduler)

        val unassigned = Recording(
            recordingId = "rec-unassigned",
            callEventId = null,
            filePath = "/data/user/0/pkg/files/recordings/rec_scan_rec-unassigned.mp3",
            fileSize = 2048L,
            mimeType = "audio/mpeg",
            durationSeconds = 20L,
            recordingSource = RecordingSource.DEVICE_OEM,
            displayName = "unknown.mp3",
            sourceIdentifier = "mediastore:123",
            createdAt = 2_000L
        )

        assertTrue(manager.saveDiscoveredRecording(unassigned))
        assertEquals(1, recordingRepo.observeUnassignedRecordings().first().size)
        assertTrue(recordingRepo.existsBySourceIdentifier("mediastore:123"))

        assertTrue(manager.assignRecordingToCall("rec-unassigned", "evt-1"))
        assertEquals(0, recordingRepo.observeUnassignedRecordings().first().size)
        assertEquals(RecordingStatus.RECORDED, callRepo.getCallByEventId("evt-1")?.recordingStatus)
        // Recording upload consent is disabled, so sync should not be auto-triggered.
        assertEquals(0, syncScheduler.enqueueCount)

        assertTrue(manager.deleteRecording("rec-unassigned"))
        assertEquals(RecordingStatus.NONE, callRepo.getCallByEventId("evt-1")?.recordingStatus)
    }

    @Test
    fun refusesToAttachRecordingWhenParentCallDoesNotExist() = runTest {
        val manager = RecordingManager(
            provider,
            FakeRecordingRepository(),
            FakeCallLogRepository(emptyList()),
            FakeAppSettingsRepository(),
            FakeRecordingFileStorage(),
            FakeCallSyncScheduler()
        )

        val recording = Recording(
            recordingId = "rec-orphan",
            callEventId = "missing-call",
            filePath = "/tmp/rec.m4a",
            fileSize = 1024L,
            mimeType = "audio/mp4",
            durationSeconds = 10L,
            recordingSource = RecordingSource.USER_IMPORT,
            createdAt = 1_000L
        )

        assertFalse(manager.attachImportedRecording(recording))
    }

    @Test
    fun startRecordingReturnsUnsupportedWhenDeviceHasNoSupportedProvider() = runTest {
        val manager = RecordingManager(
            provider,
            FakeRecordingRepository(),
            FakeCallLogRepository(emptyList()),
            FakeAppSettingsRepository(),
            FakeRecordingFileStorage(),
            FakeCallSyncScheduler()
        )

        val result = manager.startRecording("evt-1", CallType.OUTGOING)
        assertTrue(result is RecordingActionResult.Unsupported)
    }

    private class FakeRecordingFileStorage : RecordingFileStorage {
        val deletedPaths = mutableListOf<String>()

        override suspend fun copyStreamToPrivateStorage(
            inputStream: InputStream,
            callEventId: String,
            recordingId: String,
            mimeType: String,
            maxBytes: Long
        ): CopiedRecordingFile = CopiedRecordingFile("/tmp/$recordingId.m4a", 1024L, 10L)

        override suspend fun deleteRecordingFile(filePath: String): Boolean {
            deletedPaths.add(filePath)
            return true
        }

        override suspend fun getStorageStats(): RecordingStorageStats =
            RecordingStorageStats(0, 0L, "/tmp")
    }

    private class FakeRecordingRepository : RecordingRepository {
        private val state = MutableStateFlow<List<Recording>>(emptyList())

        override fun observeAllRecordings(): Flow<List<Recording>> = state
        override fun observeUnassignedRecordings(): Flow<List<Recording>> =
            state.map { list -> list.filter { it.callEventId == null } }
        override fun observeRecordingsForCall(callEventId: String): Flow<List<Recording>> =
            state.map { list -> list.filter { it.callEventId == callEventId } }

        override suspend fun existsBySourceIdentifier(sourceIdentifier: String): Boolean =
            state.value.any { it.sourceIdentifier == sourceIdentifier }

        override suspend fun getRecordingsForCall(callEventId: String): List<Recording> =
            state.value.filter { it.callEventId == callEventId }

        override suspend fun getRecordingById(recordingId: String): Recording? =
            state.value.firstOrNull { it.recordingId == recordingId }

        override suspend fun saveRecording(recording: Recording): Long {
            state.value = state.value + recording
            return 1L
        }

        override suspend fun updateRecording(recording: Recording) {
            state.value = state.value.map { if (it.recordingId == recording.recordingId) recording else it }
        }

        override suspend fun deleteRecording(recording: Recording) {
            state.value = state.value.filterNot { it.recordingId == recording.recordingId }
        }

        override suspend fun deleteRecordingById(recordingId: String): Boolean {
            val before = state.value.size
            state.value = state.value.filterNot { it.recordingId == recordingId }
            return before != state.value.size
        }
    }

    private class FakeCallLogRepository(initial: List<CallLog>) : CallLogRepository {
        private val state = MutableStateFlow(initial)

        override fun observeAllCalls(): Flow<List<CallLog>> = state
        override fun observeAllCallsWithRecordings(): Flow<List<CallWithRecordings>> =
            MutableStateFlow(emptyList())
        override fun observeRecentCalls(limit: Int): Flow<List<CallLog>> = state
        override fun observeCallsByType(callType: CallType): Flow<List<CallLog>> = state
        override fun observeCallsByTypes(callTypes: Set<CallType>): Flow<List<CallLog>> = state
        override fun observeCallsByDateRange(startMillis: Long, endMillis: Long): Flow<List<CallLog>> = state
        override fun searchCalls(query: String): Flow<List<CallLog>> = state
        override fun observeCallByEventId(eventId: String): Flow<CallLog?> =
            state.map { list -> list.firstOrNull { it.eventId == eventId } }
        override suspend fun getAllCalls(): List<CallLog> = state.value
        override suspend fun getRecentCalls(limit: Int): List<CallLog> = state.value.take(limit)
        override suspend fun getCallByEventId(eventId: String): CallLog? =
            state.value.firstOrNull { it.eventId == eventId }
        override suspend fun getCallBySystemCallLogId(systemCallLogId: String): CallLog? =
            state.value.firstOrNull { it.systemCallLogId == systemCallLogId }
        override suspend fun existsByEventId(eventId: String): Boolean =
            state.value.any { it.eventId == eventId }
        override suspend fun existsBySystemCallLogId(systemCallLogId: String): Boolean =
            state.value.any { it.systemCallLogId == systemCallLogId }
        override suspend fun saveCall(callLog: CallLog): Long = 1L
        override suspend fun saveCalls(callLogs: List<CallLog>): List<Long> = emptyList()
        override suspend fun updateCall(callLog: CallLog) {
            state.value = state.value.map { if (it.eventId == callLog.eventId) callLog else it }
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
        ) = Unit
        override suspend fun updateRecordingAvailability(
            eventId: String,
            recordingStatus: RecordingStatus,
            recordingAvailable: Boolean,
            recordingReference: String?
        ) {
            state.value = state.value.map {
                if (it.eventId == eventId) {
                    it.copy(
                        recordingStatus = recordingStatus,
                        recordingAvailable = recordingAvailable,
                        recordingReference = recordingReference
                    )
                } else it
            }
        }
    }

    private class FakeAppSettingsRepository(
        recordingUploadEnabled: Boolean = false
    ) : AppSettingsRepository {
        private val settings = MutableStateFlow(
            AppSettings(recordingUploadEnabled = recordingUploadEnabled)
        )
        override fun observeSettings(): Flow<AppSettings> = settings
        override suspend fun getSettings(): AppSettings = settings.value
        override suspend fun saveSettings(settings: AppSettings) {
            this.settings.value = settings
        }
        override suspend fun updateRecordingMode(mode: RecordingMode) = Unit
        override suspend fun updateRecordingUploadEnabled(enabled: Boolean) {
            settings.value = settings.value.copy(recordingUploadEnabled = enabled)
        }
        override suspend fun updateAutoTrackingEnabled(enabled: Boolean) = Unit
        override suspend fun updateLocationTrackingEnabled(enabled: Boolean) = Unit
        override suspend fun updateSimSelection(selectedSim: SimSelection, prompted: Boolean) = Unit
        override suspend fun updateSimCustomNumbers(sim1Number: String?, sim2Number: String?) = Unit
        override suspend fun updateApiEndpoint(
            baseUrl: String,
            webhookEndpoint: String,
            audioUploadEndpoint: String
        ) = Unit
    }

    private class FakeCallSyncScheduler : CallSyncScheduler {
        var enqueueCount: Int = 0
        override fun enqueuePendingSync() {
            enqueueCount++
        }
    }
}
