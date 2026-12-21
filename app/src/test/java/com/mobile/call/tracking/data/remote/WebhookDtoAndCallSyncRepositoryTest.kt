package com.mobile.call.tracking.data.remote

import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import com.mobile.call.tracking.data.local.dao.CallLogDao
import com.mobile.call.tracking.data.local.dao.RecordingDao
import com.mobile.call.tracking.data.local.entity.CallLogEntity
import com.mobile.call.tracking.data.local.entity.CallLogWithRecordings
import com.mobile.call.tracking.data.local.entity.RecordingEntity
import com.mobile.call.tracking.data.remote.api.CallWebhookApi
import com.mobile.call.tracking.data.remote.dto.WebhookRecordingDto
import com.mobile.call.tracking.data.remote.dto.WebhookRequestMapper
import com.mobile.call.tracking.data.repository.CallSyncRepositoryImpl
import com.mobile.call.tracking.domain.model.AppSettings
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallStatus
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.RecordingMode
import com.mobile.call.tracking.domain.model.RecordingSource
import com.mobile.call.tracking.domain.model.RecordingStatus
import com.mobile.call.tracking.domain.model.SyncStatus
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.recording.RecordingPayloadEncoder
import com.mobile.call.tracking.tracking.WebhookSyncRecorder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Base64

@OptIn(ExperimentalCoroutinesApi::class)
class WebhookDtoAndCallSyncRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val dispatcher = UnconfinedTestDispatcher()
    private val gson = GsonBuilder().serializeNulls().create()
    private lateinit var server: MockWebServer
    private lateinit var api: CallWebhookApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(OkHttpClient())
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
            .create(CallWebhookApi::class.java)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun webhookRequestSerializesExplicitNullsAndExpectedIsoFields() {
        val timestampMillis = LocalDateTime.of(2026, 12, 19, 10, 30, 25)
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()
        val call = CallLog(
            id = 1L,
            eventId = "evt-null-fields",
            phoneNumber = "+919876543210",
            contactName = "John",
            callType = CallType.INCOMING,
            callStatus = CallStatus.COMPLETED,
            callTimestamp = timestampMillis,
            durationSeconds = 240L,
            recordingStatus = RecordingStatus.NONE,
            createdAt = timestampMillis
        )

        val json = gson.toJson(WebhookRequestMapper.toDto(call, recording = null, zoneId = ZoneOffset.UTC))
        val obj = JsonParser.parseString(json).asJsonObject

        assertEquals("call_completed", obj.get("event").asString)
        assertEquals("evt-null-fields", obj.get("event_id").asString)
        assertEquals("+919876543210", obj.get("phone_number").asString)
        assertEquals("John", obj.get("contact_name").asString)
        assertEquals("incoming", obj.get("call_type").asString)
        assertEquals("answered", obj.get("call_status").asString)
        assertEquals("2026-12-19", obj.get("call_date").asString)
        assertEquals("10:30:25", obj.get("call_time").asString)
        assertEquals(240L, obj.get("duration_seconds").asLong)
        assertFalse(obj.get("recording_available").asBoolean)
        assertTrue(obj.get("recording").isJsonNull)
        assertEquals("Android", obj.get("device_platform").asString)
        assertTrue(obj.get("latitude").isJsonNull)
        assertTrue(obj.get("longitude").isJsonNull)
        assertTrue(obj.get("location_name").isJsonNull)
    }

    @Test
    fun syncAllPendingProcessesCallsIndependentlyAndPreservesFailures() = runTest(dispatcher) {
        val callDao = FakeCallLogDao(
            listOf(
                sampleCallEntity(eventId = "evt-1"),
                sampleCallEntity(eventId = "evt-2")
            )
        )
        val recordingDao = FakeRecordingDao(emptyList())
        val clock = FakeWebhookSyncRecorder()
        val repo = createRepository(callDao, recordingDao, recordingUploadEnabled = true, clock = clock)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"success":true,"event_id":"evt-1","call_saved":true,"recording_saved":null,"message":"Call saved successfully"}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(500)
                .setBody("""{"success":false,"event_id":"evt-2","message":"Database failure"}""")
        )

        val result = repo.syncAllPending()

        assertEquals(1, result.metadataSynced)
        assertEquals(1, result.metadataFailed)
        assertEquals(1, result.retryableFailures)
        assertEquals(1, clock.recordedTimestamps.size)

        val call1 = callDao.getByEventId("evt-1")!!
        assertTrue(call1.synced)
        assertEquals(SyncStatus.SYNCED.name, call1.syncStatus)
        assertNull(call1.syncError)

        val call2 = callDao.getByEventId("evt-2")!!
        assertFalse(call2.synced)
        assertEquals(SyncStatus.FAILED.name, call2.syncStatus)
        assertEquals("Database failure", call2.syncError)
    }

    @Test
    fun syncUploadsM4aRecordingLaterUsingSameEventIdWithoutDuplicatingCall() = runTest(dispatcher) {
        val m4aFile = createValidM4aFile("late_rec.m4a")
        // Metadata was already synced earlier
        val callDao = FakeCallLogDao(
            listOf(
                sampleCallEntity(
                    eventId = "evt-original",
                    synced = true,
                    syncStatus = SyncStatus.SYNCED.name,
                    recordingStatus = RecordingStatus.IMPORTED,
                    recordingAvailable = true
                )
            )
        )
        val recordingDao = FakeRecordingDao(
            listOf(
                sampleRecordingEntity(
                    recordingId = "rec-late",
                    callEventId = "evt-original",
                    file = m4aFile
                )
            )
        )
        val clock = FakeWebhookSyncRecorder()
        val repo = createRepository(callDao, recordingDao, recordingUploadEnabled = true, clock = clock)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"success":true,"event_id":"evt-original","call_saved":true,"recording_saved":true,"message":"Call and recording saved successfully"}""")
        )

        val result = repo.syncAllPending()

        assertEquals(0, result.metadataSynced)
        assertEquals(1, result.recordingsSynced)
        assertEquals(1, server.requestCount)

        val recordedReq = server.takeRequest()
        val payload = JsonParser.parseString(recordedReq.body.readUtf8()).asJsonObject
        assertEquals("evt-original", payload.get("event_id").asString)
        assertTrue(payload.get("recording_available").asBoolean)
        val recObj = payload.getAsJsonObject("recording")
        assertTrue(recObj.get("file_name").asString.endsWith(".m4a"))
        assertEquals("audio/mp4", recObj.get("mime_type").asString)
        assertEquals(
            Base64.getEncoder().encodeToString(m4aFile.readBytes()),
            recObj.get("file_data").asString
        )

        val savedRec = recordingDao.getByRecordingId("rec-late")!!
        assertTrue(savedRec.recordingSynced)
        assertEquals(SyncStatus.SYNCED.name, savedRec.recordingSyncStatus)
    }

    @Test
    fun recordingUploadDisabledSkipsAudioWhileStillSyncingMetadata() = runTest(dispatcher) {
        val m4aFile = createValidM4aFile("consent_off.m4a")
        val callDao = FakeCallLogDao(listOf(sampleCallEntity(eventId = "evt-consent")))
        val recordingDao = FakeRecordingDao(
            listOf(sampleRecordingEntity("rec-1", "evt-consent", m4aFile))
        )
        val repo = createRepository(callDao, recordingDao, recordingUploadEnabled = false)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"success":true,"event_id":"evt-consent","call_saved":true,"recording_saved":null,"message":"Call saved successfully"}""")
        )

        val result = repo.syncAllPending()

        assertEquals(1, result.metadataSynced)
        assertEquals(0, result.recordingsSynced)
        assertEquals(1, result.recordingsSkippedConsent)
        assertEquals(1, server.requestCount)
        assertFalse(recordingDao.getByRecordingId("rec-1")!!.recordingSynced)
    }

    @Test
    fun backendRecordingSaveFalseKeepsRecordingPendingFailedWhileMetadataRemainsSynced() = runTest(dispatcher) {
        val wavFile = createValidWavFile("fail_audio.wav")
        val callDao = FakeCallLogDao(
            listOf(
                sampleCallEntity(
                    eventId = "evt-audio-fail",
                    synced = true,
                    syncStatus = SyncStatus.SYNCED.name
                )
            )
        )
        val recordingDao = FakeRecordingDao(
            listOf(sampleRecordingEntity("rec-fail", "evt-audio-fail", wavFile, mimeType = "audio/wav"))
        )
        val repo = createRepository(callDao, recordingDao, recordingUploadEnabled = true)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"success":false,"event_id":"evt-audio-fail","call_saved":true,"recording_saved":false,"message":"Disk write failed"}""")
        )

        val result = repo.syncAllPending()
        assertEquals(0, result.recordingsSynced)
        assertEquals(1, result.recordingsFailed)

        val rec = recordingDao.getByRecordingId("rec-fail")!!
        assertFalse(rec.recordingSynced)
        assertEquals(SyncStatus.FAILED.name, rec.recordingSyncStatus)
        assertEquals("Disk write failed", rec.recordingSyncError)
        assertTrue(callDao.getByEventId("evt-audio-fail")!!.synced)
    }

    @Test
    fun syncAcceptsStatusSuccessResponseFormatReturnedByLiveWebhook() = runTest(dispatcher) {
        val m4aFile = createValidM4aFile("live_format.m4a")
        val callDao = FakeCallLogDao(listOf(sampleCallEntity(eventId = "evt-live-status")))
        val recordingDao = FakeRecordingDao(
            listOf(sampleRecordingEntity("rec-live", "evt-live-status", m4aFile))
        )
        val repo = createRepository(callDao, recordingDao, recordingUploadEnabled = true)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"status":"success","message":"Webhook logged and email sent"}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"status":"success","message":"Webhook logged and email sent"}""")
        )

        val result = repo.syncAllPending()

        assertEquals(1, result.metadataSynced)
        assertEquals(1, result.recordingsSynced)
        assertEquals(0, result.metadataFailed)
        assertEquals(0, result.recordingsFailed)
        assertTrue(callDao.getByEventId("evt-live-status")!!.synced)
        assertTrue(recordingDao.getByRecordingId("rec-live")!!.recordingSynced)
    }

    @Test
    fun malformedJsonOrClientErrorDoesNotMarkCallSynced() = runTest(dispatcher) {
        val callDao = FakeCallLogDao(
            listOf(
                sampleCallEntity(eventId = "evt-400"),
                sampleCallEntity(eventId = "evt-bad-json")
            )
        )
        val repo = createRepository(callDao, FakeRecordingDao(emptyList()), recordingUploadEnabled = true)

        server.enqueue(MockResponse().setResponseCode(400).setBody("Bad JSON payload"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("not-valid-json"))

        val result = repo.syncAllPending()
        assertEquals(0, result.metadataSynced)
        assertEquals(2, result.metadataFailed)
        assertEquals(0, result.retryableFailures)
        assertFalse(callDao.getByEventId("evt-400")!!.synced)
        assertFalse(callDao.getByEventId("evt-bad-json")!!.synced)
    }

    private fun createRepository(
        callLogDao: CallLogDao,
        recordingDao: RecordingDao,
        recordingUploadEnabled: Boolean,
        clock: FakeWebhookSyncRecorder = FakeWebhookSyncRecorder()
    ): CallSyncRepositoryImpl {
        return CallSyncRepositoryImpl(
            callLogDao = callLogDao,
            recordingDao = recordingDao,
            appSettingsRepository = FakeAppSettingsRepository(recordingUploadEnabled),
            webhookApi = api,
            payloadEncoder = RecordingPayloadEncoder(dispatcher),
            webhookSyncRecorder = clock,
            ioDispatcher = dispatcher
        )
    }

    private fun createValidM4aFile(name: String): File =
        tempFolder.newFile(name).apply {
            writeBytes(
                byteArrayOf(
                    0x00, 0x00, 0x00, 0x18,
                    'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
                    'M'.code.toByte(), '4'.code.toByte(), 'A'.code.toByte(), ' '.code.toByte(),
                    1, 2, 3, 4
                )
            )
        }

    private fun createValidWavFile(name: String): File =
        tempFolder.newFile(name).apply {
            writeBytes(
                byteArrayOf(
                    'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
                    0x24, 0, 0, 0,
                    'W'.code.toByte(), 'A'.code.toByte(), 'V'.code.toByte(), 'E'.code.toByte(),
                    1, 2, 3, 4
                )
            )
        }

    private fun sampleCallEntity(
        eventId: String,
        synced: Boolean = false,
        syncStatus: String = SyncStatus.PENDING.name,
        recordingStatus: RecordingStatus = RecordingStatus.NONE,
        recordingAvailable: Boolean = false
    ) = CallLogEntity(
        id = 1L,
        eventId = eventId,
        systemCallLogId = "sys-$eventId",
        phoneNumber = "+919876543210",
        contactName = "John",
        callType = CallType.INCOMING.name,
        callStatus = CallStatus.COMPLETED.name,
        callTimestamp = 1_766_140_225_000L,
        durationSeconds = 60L,
        recordingStatus = recordingStatus.name,
        createdAt = 1_766_140_225_000L,
        synced = synced,
        syncStatus = syncStatus,
        recordingAvailable = recordingAvailable
    )

    private fun sampleRecordingEntity(
        recordingId: String,
        callEventId: String,
        file: File,
        mimeType: String = "audio/mp4"
    ) = RecordingEntity(
        id = 1L,
        recordingId = recordingId,
        callEventId = callEventId,
        filePath = file.absolutePath,
        fileSize = file.length(),
        mimeType = mimeType,
        durationSeconds = 15L,
        recordingSource = RecordingSource.USER_IMPORT.name,
        createdAt = 1_766_140_300_000L
    )

    private class FakeWebhookSyncRecorder : WebhookSyncRecorder {
        val recordedTimestamps = mutableListOf<Long>()
        override fun recordSuccessfulWebhookSync(timestampMillis: Long) {
            recordedTimestamps.add(timestampMillis)
        }
    }

    private class FakeAppSettingsRepository(uploadEnabled: Boolean) : AppSettingsRepository {
        private val flow = MutableStateFlow(AppSettings(recordingUploadEnabled = uploadEnabled))
        override fun observeSettings(): Flow<AppSettings> = flow
        override suspend fun getSettings(): AppSettings = flow.value
        override suspend fun saveSettings(settings: AppSettings) {
            flow.value = settings
        }
        override suspend fun updateRecordingMode(mode: RecordingMode) = Unit
        override suspend fun updateRecordingUploadEnabled(enabled: Boolean) {
            flow.value = flow.value.copy(recordingUploadEnabled = enabled)
        }
        override suspend fun updateAutoTrackingEnabled(enabled: Boolean) = Unit
        override suspend fun updateLocationTrackingEnabled(enabled: Boolean) = Unit
    }

    private class FakeCallLogDao(initial: List<CallLogEntity>) : CallLogDao {
        private val state = MutableStateFlow(initial)
        override suspend fun insert(callLog: CallLogEntity): Long = 1L
        override suspend fun insertAll(callLogs: List<CallLogEntity>): List<Long> = emptyList()
        override suspend fun update(callLog: CallLogEntity) = Unit
        override suspend fun upsert(callLog: CallLogEntity): Long = 1L
        override suspend fun delete(callLog: CallLogEntity) = Unit
        override suspend fun deleteById(id: Long): Int = 0
        override suspend fun deleteByEventId(eventId: String): Int = 0
        override suspend fun getAll(): List<CallLogEntity> = state.value
        override fun observeAll(): Flow<List<CallLogEntity>> = state
        override fun observeAllWithRecordings(): Flow<List<CallLogWithRecordings>> = MutableStateFlow(emptyList())
        override fun observeSearch(query: String): Flow<List<CallLogEntity>> = state
        override suspend fun search(query: String): List<CallLogEntity> = state.value
        override fun observeByCallType(callType: String): Flow<List<CallLogEntity>> = state
        override fun observeByCallTypes(callTypes: List<String>): Flow<List<CallLogEntity>> = state
        override fun observeByDateRange(startMillis: Long, endMillis: Long): Flow<List<CallLogEntity>> = state
        override fun observeRecent(limit: Int): Flow<List<CallLogEntity>> = state
        override suspend fun getRecent(limit: Int): List<CallLogEntity> = state.value
        override suspend fun existsByEventId(eventId: String): Boolean = state.value.any { it.eventId == eventId }
        override suspend fun existsBySystemCallLogId(systemCallLogId: String): Boolean = false
        override suspend fun getByEventId(eventId: String): CallLogEntity? = state.value.firstOrNull { it.eventId == eventId }
        override fun observeByEventId(eventId: String): Flow<CallLogEntity?> = state.map { it.firstOrNull { c -> c.eventId == eventId } }
        override suspend fun getBySystemCallLogId(systemCallLogId: String): CallLogEntity? = null
        override suspend fun getPendingMetadataSyncCalls(): List<CallLogEntity> = state.value.filter { !it.synced }
        override fun observeTotalCount(): Flow<Int> = state.map { it.size }
        override fun observeSyncedCount(): Flow<Int> = state.map { list -> list.count { it.synced } }
        override fun observePendingCount(): Flow<Int> = state.map { list -> list.count { !it.synced && it.syncStatus != SyncStatus.FAILED.name } }
        override fun observeFailedCount(): Flow<Int> = state.map { list -> list.count { !it.synced && it.syncStatus == SyncStatus.FAILED.name } }
        override suspend fun updateMetadataSyncState(
            eventId: String,
            synced: Boolean,
            syncStatus: String,
            lastSyncAttempt: Long,
            syncError: String?
        ): Int {
            state.value = state.value.map {
                if (it.eventId == eventId) {
                    it.copy(synced = synced, syncStatus = syncStatus, lastSyncAttempt = lastSyncAttempt, syncError = syncError)
                } else it
            }
            return 1
        }
        override suspend fun updateLocation(
            eventId: String,
            latitude: Double?,
            longitude: Double?,
            locationName: String?,
            locationCapturedAt: Long?,
            resetSyncState: Boolean
        ): Int = 0
        override suspend fun updateRecordingAvailability(
            eventId: String,
            recordingStatus: String,
            recordingAvailable: Boolean,
            recordingReference: String?
        ): Int = 0
    }

    private class FakeRecordingDao(initial: List<RecordingEntity>) : RecordingDao {
        private val state = MutableStateFlow(initial)
        override suspend fun insert(recording: RecordingEntity): Long = 1L
        override suspend fun update(recording: RecordingEntity) = Unit
        override suspend fun upsert(recording: RecordingEntity): Long = 1L
        override suspend fun getByCallEventId(callEventId: String): List<RecordingEntity> = state.value.filter { it.callEventId == callEventId }
        override fun observeByCallEventId(callEventId: String): Flow<List<RecordingEntity>> = state
        override suspend fun getByRecordingId(recordingId: String): RecordingEntity? = state.value.firstOrNull { it.recordingId == recordingId }
        override fun observeAll(): Flow<List<RecordingEntity>> = state
        override fun observeUnassigned(): Flow<List<RecordingEntity>> = state
        override suspend fun existsBySourceIdentifier(sourceIdentifier: String): Boolean = false
        override suspend fun getAll(): List<RecordingEntity> = state.value
        override suspend fun delete(recording: RecordingEntity) = Unit
        override suspend fun deleteByRecordingId(recordingId: String): Int = 0
        override suspend fun deleteByCallEventId(callEventId: String): Int = 0
        override suspend fun getPendingRecordingSync(): List<RecordingEntity> = state.value.filter { it.callEventId != null && !it.recordingSynced }
        override suspend fun getPendingRecordingSyncForCall(callEventId: String): List<RecordingEntity> = state.value.filter { it.callEventId == callEventId && !it.recordingSynced }
        override fun observePendingSyncCount(): Flow<Int> = state.map { list -> list.count { it.callEventId != null && !it.recordingSynced } }
        override fun observeSyncedCount(): Flow<Int> = state.map { list -> list.count { it.recordingSynced } }
        override suspend fun updateRecordingSyncState(
            recordingId: String,
            recordingSynced: Boolean,
            syncStatus: String,
            syncError: String?,
            recordingFileName: String?
        ): Int {
            state.value = state.value.map {
                if (it.recordingId == recordingId) {
                    it.copy(
                        recordingSynced = recordingSynced,
                        recordingSyncStatus = syncStatus,
                        recordingSyncError = syncError,
                        recordingFileName = recordingFileName ?: it.recordingFileName
                    )
                } else it
            }
            return 1
        }
    }
}
