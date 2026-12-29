package com.mobile.call.tracking.data.remote

import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import com.mobile.call.tracking.data.local.dao.CallLogDao
import com.mobile.call.tracking.data.local.dao.RecordingDao
import com.mobile.call.tracking.data.local.entity.CallLogEntity
import com.mobile.call.tracking.data.local.entity.CallLogWithRecordings
import com.mobile.call.tracking.data.local.entity.RecordingEntity
import com.mobile.call.tracking.data.remote.api.CallWebhookApi
import com.mobile.call.tracking.data.remote.api.WebhookEndpointConfig
import com.mobile.call.tracking.data.remote.dto.WebhookRequestMapper
import com.mobile.call.tracking.data.repository.CallSyncRepositoryImpl
import com.mobile.call.tracking.domain.model.AppSettings
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallStatus
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.RecordingMode
import com.mobile.call.tracking.domain.model.RecordingSource
import com.mobile.call.tracking.domain.model.RecordingStatus
import com.mobile.call.tracking.domain.model.SimSelection
import com.mobile.call.tracking.domain.model.SyncStatus
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.recording.AudioUploadPreparer
import com.mobile.call.tracking.recording.PreparedUploadAudio
import com.mobile.call.tracking.recording.RecordingUploadValidator
import com.mobile.call.tracking.tracking.SimInfoProvider
import com.mobile.call.tracking.tracking.SimMatcher
import com.mobile.call.tracking.tracking.SimSlotInfo
import com.mobile.call.tracking.tracking.WebhookSyncRecorder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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
    fun webhookRequestSerializesExplicitNullsRefNameAndOmitsBase64Recording() {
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
            createdAt = timestampMillis,
            countryCode = "91",
            userNumber = "+919999888877",
            simSlot = 1
        )

        val jsonWithoutRef = gson.toJson(WebhookRequestMapper.toDto(call, refName = null, zoneId = ZoneOffset.UTC))
        val obj = JsonParser.parseString(jsonWithoutRef).asJsonObject

        assertEquals("call_completed", obj.get("event").asString)
        assertEquals("evt-null-fields", obj.get("event_id").asString)
        assertEquals("+919876543210", obj.get("phone_number").asString)
        assertEquals("91", obj.get("country_code").asString)
        assertEquals("+919999888877", obj.get("user_number").asString)
        assertEquals("John", obj.get("contact_name").asString)
        assertEquals("incoming", obj.get("call_type").asString)
        assertEquals("answered", obj.get("call_status").asString)
        assertEquals("2026-12-19", obj.get("call_date").asString)
        assertEquals("10:30:25", obj.get("call_time").asString)
        assertEquals(240L, obj.get("duration_seconds").asLong)
        assertFalse(obj.get("recording_available").asBoolean)
        assertTrue(obj.get("ref_name").isJsonNull)
        assertFalse(obj.has("recording"))
        assertEquals("Android", obj.get("device_platform").asString)
        assertTrue(obj.get("latitude").isJsonNull)
        assertTrue(obj.get("longitude").isJsonNull)
        assertTrue(obj.get("location_name").isJsonNull)

        val jsonWithRef = gson.toJson(
            WebhookRequestMapper.toDto(
                call = call,
                refName = "9876543210_20261219_103025.m4a",
                zoneId = ZoneOffset.UTC
            )
        )
        val objWithRef = JsonParser.parseString(jsonWithRef).asJsonObject
        assertTrue(objWithRef.get("recording_available").asBoolean)
        assertEquals("9876543210_20261219_103025.m4a", objWithRef.get("ref_name").asString)
        assertFalse(objWithRef.has("recording"))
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
        assertEquals("Database failure", result.lastErrorMessage)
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
    fun syncUploadsAudioToUploadApiThenSendsRefNameInWebhookOnce() = runTest(dispatcher) {
        val m4aFile = createValidM4aFile("call_rec.m4a")
        val callDao = FakeCallLogDao(
            listOf(
                sampleCallEntity(
                    eventId = "evt-with-rec",
                    recordingStatus = RecordingStatus.IMPORTED,
                    recordingAvailable = true
                )
            )
        )
        val recordingDao = FakeRecordingDao(
            listOf(
                sampleRecordingEntity(
                    recordingId = "rec-1",
                    callEventId = "evt-with-rec",
                    file = m4aFile
                )
            )
        )
        val clock = FakeWebhookSyncRecorder()
        val repo = createRepository(callDao, recordingDao, recordingUploadEnabled = true, clock = clock)

        // 1st request: multipart upload to upload-audio.php
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"status":"success","message":"Audio uploaded successfully","data":[]}""")
        )
        // 2nd request: webhook call metadata with ref_name
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"status":"success","message":"Webhook logged and email sent"}""")
        )

        val result = repo.syncAllPending()

        assertEquals(1, result.recordingsSynced)
        assertEquals(1, result.metadataSynced)
        assertEquals(0, result.recordingsFailed)
        assertEquals(0, result.metadataFailed)
        assertEquals(2, server.requestCount)

        val uploadReq = server.takeRequest()
        assertEquals("/r1demo/upload-audio.php", uploadReq.path)
        assertTrue(uploadReq.getHeader("Content-Type")?.startsWith("multipart/form-data") == true)
        val multipartBody = uploadReq.body.readUtf8()
        assertTrue(multipartBody.contains("name=\"ref_name\""))
        assertTrue(multipartBody.contains("name=\"audio\""))

        val savedRec = recordingDao.getByRecordingId("rec-1")!!
        assertTrue(savedRec.recordingSynced)
        assertEquals(SyncStatus.SYNCED.name, savedRec.recordingSyncStatus)
        val expectedRefName = savedRec.recordingFileName!!
        assertTrue(expectedRefName.startsWith("919876543210_"))
        assertTrue(expectedRefName.endsWith(".m4a"))
        assertTrue(multipartBody.contains(expectedRefName))

        val webhookReq = server.takeRequest()
        assertEquals("/r1demo/salesmax-webhook.php", webhookReq.path)
        val webhookPayload = JsonParser.parseString(webhookReq.body.readUtf8()).asJsonObject
        assertEquals("evt-with-rec", webhookPayload.get("event_id").asString)
        assertTrue(webhookPayload.get("recording_available").asBoolean)
        assertEquals(expectedRefName, webhookPayload.get("ref_name").asString)
        assertFalse(webhookPayload.has("recording"))
    }

    @Test
    fun syncUploadsRecordingAttachedAfterMetadataSyncedAndNotifiesWebhookWithRefName() = runTest(dispatcher) {
        val m4aFile = createValidM4aFile("late_rec.m4a")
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
        val repo = createRepository(callDao, recordingDao, recordingUploadEnabled = true)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"status":"success","message":"Audio uploaded","data":{"id":42}}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"success":true,"event_id":"evt-original","call_saved":true,"recording_saved":null,"message":"Call saved successfully"}""")
        )

        val result = repo.syncAllPending()

        assertEquals(0, result.metadataSynced)
        assertEquals(1, result.recordingsSynced)
        assertEquals(0, result.metadataFailed)
        assertEquals(0, result.recordingsFailed)
        assertEquals(2, server.requestCount)

        val uploadReq = server.takeRequest()
        assertEquals("/r1demo/upload-audio.php", uploadReq.path)

        val webhookReq = server.takeRequest()
        assertEquals("/r1demo/salesmax-webhook.php", webhookReq.path)
        val payload = JsonParser.parseString(webhookReq.body.readUtf8()).asJsonObject
        assertEquals("evt-original", payload.get("event_id").asString)
        assertTrue(payload.get("recording_available").asBoolean)

        val savedRec = recordingDao.getByRecordingId("rec-late")!!
        assertTrue(savedRec.recordingSynced)
        assertEquals(SyncStatus.SYNCED.name, savedRec.recordingSyncStatus)
        assertEquals(savedRec.recordingFileName, payload.get("ref_name").asString)
    }

    @Test
    fun recordingUploadDisabledSkipsAudioWhileStillSyncingMetadataWithNullRefName() = runTest(dispatcher) {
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

        val req = server.takeRequest()
        assertEquals("/r1demo/salesmax-webhook.php", req.path)
        val payload = JsonParser.parseString(req.body.readUtf8()).asJsonObject
        assertTrue(payload.get("ref_name").isJsonNull)
    }

    @Test
    fun audioUploadFailureKeepsRecordingFailedWhileMetadataStillSyncsWithoutRefName() = runTest(dispatcher) {
        val wavFile = createValidWavFile("fail_audio.wav")
        val callDao = FakeCallLogDao(listOf(sampleCallEntity(eventId = "evt-audio-fail")))
        val recordingDao = FakeRecordingDao(
            listOf(sampleRecordingEntity("rec-fail", "evt-audio-fail", wavFile, mimeType = "audio/wav"))
        )
        val repo = createRepository(callDao, recordingDao, recordingUploadEnabled = true)

        server.enqueue(
            MockResponse()
                .setResponseCode(415)
                .setBody("""{"status":"error","message":"Unsupported audio format","data":[]}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"status":"success","message":"Webhook logged"}""")
        )

        val result = repo.syncAllPending()
        assertEquals(1, result.metadataSynced)
        assertEquals(0, result.recordingsSynced)
        assertEquals(1, result.recordingsFailed)

        val rec = recordingDao.getByRecordingId("rec-fail")!!
        assertFalse(rec.recordingSynced)
        assertEquals(SyncStatus.FAILED.name, rec.recordingSyncStatus)
        assertEquals("Unsupported audio format", rec.recordingSyncError)
        assertTrue(callDao.getByEventId("evt-audio-fail")!!.synced)

        server.takeRequest() // upload-audio.php
        val webhookReq = server.takeRequest()
        val payload = JsonParser.parseString(webhookReq.body.readUtf8()).asJsonObject
        assertTrue(payload.get("ref_name").isJsonNull)
    }

    @Test
    fun webhookFailureAfterAudioUploadRetriesWebhookWithRefNameWithoutReUploadingAudio() = runTest(dispatcher) {
        val m4aFile = createValidM4aFile("retry_webhook.m4a")
        val callDao = FakeCallLogDao(
            listOf(
                sampleCallEntity(
                    eventId = "evt-retry-wh",
                    recordingStatus = RecordingStatus.IMPORTED,
                    recordingAvailable = true
                )
            )
        )
        val recordingDao = FakeRecordingDao(
            listOf(sampleRecordingEntity("rec-retry", "evt-retry-wh", m4aFile))
        )
        val repo = createRepository(callDao, recordingDao, recordingUploadEnabled = true)

        // First attempt: upload succeeds, webhook fails with 500
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"status":"success","message":"Uploaded","data":[]}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(500)
                .setBody("""{"status":"error","message":"Server busy"}""")
        )

        val firstResult = repo.syncAllPending()
        assertEquals(1, firstResult.recordingsSynced)
        assertEquals(0, firstResult.metadataSynced)
        assertEquals(1, firstResult.metadataFailed)
        assertEquals(1, firstResult.retryableFailures)
        assertTrue(recordingDao.getByRecordingId("rec-retry")!!.recordingSynced)
        assertFalse(callDao.getByEventId("evt-retry-wh")!!.synced)

        // Second attempt: only webhook is called, with ref_name preserved
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"status":"success","message":"Webhook logged"}""")
        )

        val secondResult = repo.syncAllPending()
        assertEquals(0, secondResult.recordingsSynced)
        assertEquals(1, secondResult.metadataSynced)
        assertEquals(0, secondResult.metadataFailed)
        assertEquals(3, server.requestCount)

        server.takeRequest() // 1st upload-audio.php
        server.takeRequest() // 1st salesmax-webhook.php (500)
        val retryReq = server.takeRequest() // 2nd salesmax-webhook.php (200)
        assertEquals("/r1demo/salesmax-webhook.php", retryReq.path)
        val payload = JsonParser.parseString(retryReq.body.readUtf8()).asJsonObject
        assertEquals(
            recordingDao.getByRecordingId("rec-retry")!!.recordingFileName,
            payload.get("ref_name").asString
        )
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

    @Test
    fun syncConvertsNonStandardAudioToTemporaryM4aAndCleansUpTempFile() = runTest(dispatcher) {
        val samsung3gp = tempFolder.newFile("samsung_call.3gp").apply {
            writeBytes(
                byteArrayOf(
                    0x00, 0x00, 0x00, 0x18,
                    'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
                    '3'.code.toByte(), 'g'.code.toByte(), 'p'.code.toByte(), '4'.code.toByte()
                )
            )
        }
        val convertedTempM4a = createValidM4aFile("converted_upload.m4a")
        val fakePreparer = AudioUploadPreparer { _, _ ->
            PreparedUploadAudio(
                file = convertedTempM4a,
                mimeType = "audio/mp4",
                isTemporary = true
            )
        }
        val callDao = FakeCallLogDao(
            listOf(
                sampleCallEntity(
                    eventId = "evt-samsung",
                    recordingStatus = RecordingStatus.RECORDED,
                    recordingAvailable = true
                )
            )
        )
        val recordingDao = FakeRecordingDao(
            listOf(
                sampleRecordingEntity(
                    recordingId = "rec-samsung",
                    callEventId = "evt-samsung",
                    file = samsung3gp,
                    mimeType = "video/3gpp"
                )
            )
        )
        val repo = createRepository(
            callLogDao = callDao,
            recordingDao = recordingDao,
            recordingUploadEnabled = true,
            audioUploadPreparer = fakePreparer
        )

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"status":"success","message":"Audio uploaded successfully","data":[]}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"success":true,"event_id":"evt-samsung","call_saved":true,"recording_saved":true,"message":"Call saved"}""")
        )

        val result = repo.syncAllPending()

        assertEquals(1, result.recordingsSynced)
        assertEquals(1, result.metadataSynced)
        assertFalse(convertedTempM4a.exists())
        assertTrue(samsung3gp.exists())

        val uploadReq = server.takeRequest()
        val multipartBody = uploadReq.body.readUtf8()
        assertTrue(multipartBody.contains(".m4a"))
        val savedRec = recordingDao.getByRecordingId("rec-samsung")!!
        assertTrue(savedRec.recordingFileName?.endsWith(".m4a") == true)
    }

    @Test
    fun syncFiltersOutUnselectedSimCallsWhenDualSimRestrictedToSim1() = runTest(dispatcher) {
        val callDao = FakeCallLogDao(
            listOf(
                sampleCallEntity(eventId = "evt-sim1", simSlot = 1, userNumber = "+919111111111"),
                sampleCallEntity(eventId = "evt-sim2", simSlot = 2, userNumber = "+919222222222")
            )
        )
        val recordingDao = FakeRecordingDao(emptyList())
        val dualSims = listOf(
            SimSlotInfo(1, 10, null, "Airtel", "Airtel", "+919111111111", "IN"),
            SimSlotInfo(2, 20, null, "Jio", "Jio", "+919222222222", "IN")
        )
        val repo = createRepository(
            callLogDao = callDao,
            recordingDao = recordingDao,
            recordingUploadEnabled = true,
            selectedSim = SimSelection.SIM_1,
            simInfoProvider = FakeSimInfoProvider(dualSims)
        )

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"success":true,"event_id":"evt-sim1","call_saved":true,"recording_saved":null,"message":"Call saved"}""")
        )

        val result = repo.syncAllPending()

        assertEquals(1, result.metadataSynced)
        assertEquals(1, server.requestCount)
        val reqBody = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertEquals("evt-sim1", reqBody.get("event_id").asString)
        assertEquals("91", reqBody.get("country_code").asString)
        assertEquals("+919111111111", reqBody.get("user_number").asString)
    }

    @Test
    fun syncUsesUpdatedCustomBaseUrlAndEndpointForSubsequentRequests() = runTest(dispatcher) {
        val m4aFile = createValidM4aFile("custom_url.m4a")
        val callDao = FakeCallLogDao(
            listOf(
                sampleCallEntity(
                    eventId = "evt-custom-url",
                    recordingStatus = RecordingStatus.IMPORTED,
                    recordingAvailable = true
                )
            )
        )
        val recordingDao = FakeRecordingDao(
            listOf(sampleRecordingEntity("rec-custom", "evt-custom-url", m4aFile))
        )
        val repo = createRepository(
            callLogDao = callDao,
            recordingDao = recordingDao,
            recordingUploadEnabled = true,
            apiBaseUrl = server.url("/prod-api").toString().trimEnd('/'),
            apiEndpoint = "/custom-webhook.php",
            audioUploadEndpoint = "/custom-audio.php"
        )

        assertTrue(
            WebhookEndpointConfig.isValidConfig(
                "https://roneglobal.in/r1demo",
                "/salesmax-webhook.php",
                "/upload-audio.php"
            )
        )
        assertFalse(
            WebhookEndpointConfig.isValidConfig(
                "ftp://bad-host",
                "/salesmax-webhook.php",
                "/upload-audio.php"
            )
        )

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"status":"success","message":"Uploaded","data":[]}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"success":true,"event_id":"evt-custom-url","call_saved":true,"message":"OK"}""")
        )

        val result = repo.syncAllPending()
        assertEquals(1, result.recordingsSynced)
        assertEquals(1, result.metadataSynced)

        val uploadReq = server.takeRequest()
        assertEquals("/prod-api/custom-audio.php", uploadReq.path)
        val webhookReq = server.takeRequest()
        assertEquals("/prod-api/custom-webhook.php", webhookReq.path)
    }

    private fun createRepository(
        callLogDao: CallLogDao,
        recordingDao: RecordingDao,
        recordingUploadEnabled: Boolean,
        clock: FakeWebhookSyncRecorder = FakeWebhookSyncRecorder(),
        selectedSim: SimSelection = SimSelection.BOTH,
        simInfoProvider: SimInfoProvider = FakeSimInfoProvider(),
        apiBaseUrl: String = server.url("/r1demo").toString().trimEnd('/'),
        apiEndpoint: String = WebhookEndpointConfig.DEFAULT_WEBHOOK_ENDPOINT,
        audioUploadEndpoint: String = WebhookEndpointConfig.DEFAULT_AUDIO_UPLOAD_ENDPOINT,
        audioUploadPreparer: AudioUploadPreparer = AudioUploadPreparer { sourceFile, canonicalMimeType ->
            PreparedUploadAudio(
                file = sourceFile,
                mimeType = canonicalMimeType,
                isTemporary = false
            )
        }
    ): CallSyncRepositoryImpl {
        return CallSyncRepositoryImpl(
            callLogDao = callLogDao,
            recordingDao = recordingDao,
            appSettingsRepository = FakeAppSettingsRepository(
                uploadEnabled = recordingUploadEnabled,
                selectedSim = selectedSim,
                apiBaseUrl = apiBaseUrl,
                apiEndpoint = apiEndpoint,
                audioUploadEndpoint = audioUploadEndpoint
            ),
            webhookApi = api,
            uploadValidator = RecordingUploadValidator(dispatcher),
            audioUploadPreparer = audioUploadPreparer,
            simInfoProvider = simInfoProvider,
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
        recordingAvailable: Boolean = false,
        simSlot: Int? = null,
        userNumber: String? = null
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
        recordingAvailable = recordingAvailable,
        countryCode = "91",
        userNumber = userNumber,
        simSlot = simSlot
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

    private class FakeAppSettingsRepository(
        uploadEnabled: Boolean,
        selectedSim: SimSelection = SimSelection.BOTH,
        apiBaseUrl: String = WebhookEndpointConfig.DEFAULT_BASE_URL,
        apiEndpoint: String = WebhookEndpointConfig.DEFAULT_WEBHOOK_ENDPOINT,
        audioUploadEndpoint: String = WebhookEndpointConfig.DEFAULT_AUDIO_UPLOAD_ENDPOINT
    ) : AppSettingsRepository {
        private val flow = MutableStateFlow(
            AppSettings(
                recordingUploadEnabled = uploadEnabled,
                selectedSim = selectedSim,
                apiBaseUrl = apiBaseUrl,
                apiEndpoint = apiEndpoint,
                audioUploadEndpoint = audioUploadEndpoint
            )
        )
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
        override suspend fun updateSimSelection(selectedSim: SimSelection, prompted: Boolean) = Unit
        override suspend fun updateSimCustomNumbers(sim1Number: String?, sim2Number: String?) = Unit
        override suspend fun updateApiEndpoint(
            baseUrl: String,
            webhookEndpoint: String,
            audioUploadEndpoint: String
        ) {
            flow.value = flow.value.copy(
                apiBaseUrl = WebhookEndpointConfig.normalizeBaseUrl(baseUrl),
                apiEndpoint = WebhookEndpointConfig.normalizeEndpoint(
                    webhookEndpoint,
                    WebhookEndpointConfig.DEFAULT_WEBHOOK_ENDPOINT
                ),
                audioUploadEndpoint = WebhookEndpointConfig.normalizeEndpoint(
                    audioUploadEndpoint,
                    WebhookEndpointConfig.DEFAULT_AUDIO_UPLOAD_ENDPOINT
                )
            )
        }
    }

    private class FakeSimInfoProvider(
        private val sims: List<SimSlotInfo> = emptyList()
    ) : SimInfoProvider {
        override fun getActiveSims(): List<SimSlotInfo> = sims
        override fun getPhoneAccountToSubscriptionMap(): Map<String, Int> = emptyMap()
        override fun resolveSimForCall(
            phoneAccountId: String?,
            activeSims: List<SimSlotInfo>,
            phoneAccountToSubMap: Map<String, Int>
        ): SimSlotInfo? = SimMatcher.resolveSimForCall(phoneAccountId, activeSims, phoneAccountToSubMap)
        override fun resolveUserNumber(
            simSlot: Int?,
            activeSims: List<SimSlotInfo>,
            settings: AppSettings
        ): String? = SimMatcher.resolveUserNumber(simSlot, activeSims, settings)
        override fun defaultCountryIso(activeSims: List<SimSlotInfo>): String = "IN"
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
