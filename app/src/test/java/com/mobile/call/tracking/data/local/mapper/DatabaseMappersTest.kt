package com.mobile.call.tracking.data.local.mapper

import com.mobile.call.tracking.data.local.entity.AppSettingsEntity
import com.mobile.call.tracking.data.local.entity.CallLogEntity
import com.mobile.call.tracking.data.local.entity.RecordingEntity
import com.mobile.call.tracking.domain.model.AppSettings
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallStatus
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.Recording
import com.mobile.call.tracking.domain.model.RecordingMode
import com.mobile.call.tracking.domain.model.RecordingSource
import com.mobile.call.tracking.domain.model.RecordingStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class DatabaseMappersTest {

    @Test
    fun callLogEntityAndDomainRoundTripPreservesFields() {
        val domain = CallLog(
            id = 7L,
            eventId = "evt-123",
            systemCallLogId = "sys-456",
            phoneNumber = "+15550101",
            contactName = "Alex",
            callType = CallType.INCOMING,
            callStatus = CallStatus.COMPLETED,
            callTimestamp = 1_700_000_000_000L,
            durationSeconds = 95L,
            recordingStatus = RecordingStatus.IMPORTED,
            createdAt = 1_700_000_001_000L
        )

        val roundTripped = domain.toEntity().toDomain()
        assertEquals(domain, roundTripped)
    }

    @Test
    fun unknownCallEnumStringsFallbackSafely() {
        val entity = CallLogEntity(
            id = 1L,
            eventId = "evt-unknown",
            callType = "SOMETHING_NEW",
            callStatus = "WEIRD_STATUS",
            callTimestamp = 100L,
            durationSeconds = 0L,
            recordingStatus = "UNRECOGNIZED",
            createdAt = 100L
        )

        val domain = entity.toDomain()
        assertEquals(CallType.UNKNOWN, domain.callType)
        assertEquals(CallStatus.UNKNOWN, domain.callStatus)
        assertEquals(RecordingStatus.NONE, domain.recordingStatus)
    }

    @Test
    fun recordingEntityAndDomainRoundTripPreservesFields() {
        val domain = Recording(
            id = 3L,
            recordingId = "rec-1",
            callEventId = "evt-123",
            filePath = "/storage/emulated/0/Call/rec.m4a",
            fileSize = 20480L,
            mimeType = "audio/mp4",
            durationSeconds = 42L,
            recordingSource = RecordingSource.USER_IMPORT,
            createdAt = 1_700_000_010_000L
        )

        assertEquals(domain, domain.toEntity().toDomain())
    }

    @Test
    fun appSettingsAlwaysMapsToSingletonId() {
        val settings = AppSettings(
            id = 99,
            recordingMode = RecordingMode.AUTOMATIC,
            recordingUploadEnabled = true,
            autoTrackingEnabled = false
        )

        val entity = settings.toEntity()
        assertEquals(AppSettingsEntity.SINGLETON_ID, entity.id)
        assertEquals(RecordingMode.AUTOMATIC, entity.toDomain().recordingMode)
        assertEquals(RecordingMode.MANUAL, RecordingMode.fromStorageValue("MANUAL_IMPORT_ONLY"))
        assertEquals(RecordingMode.AUTOMATIC, RecordingMode.fromStorageValue("AUTO_WHEN_SUPPORTED"))
        assertEquals(true, entity.toDomain().recordingUploadEnabled)
        assertEquals(false, entity.toDomain().autoTrackingEnabled)
    }
}
