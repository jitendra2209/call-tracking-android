package com.mobile.call.tracking.recording

import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallStatus
import com.mobile.call.tracking.domain.model.CallType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class RecordingCallMatcherTest {

    @Test
    fun matchesCallBySpacedPhoneDigitsAndTimestampWindow() {
        val calls = listOf(
            sampleCall("evt-1", "+919876543210", "Alex", CallType.OUTGOING, 1_000_000L, 60L),
            sampleCall("evt-2", "+911112223334", "Sam", CallType.INCOMING, 1_050_000L, 45L)
        )

        val matched = RecordingCallMatcher.findMatchingCallEventId(
            recordingTimestampMillis = 1_065_000L,
            recordingDurationSeconds = 58L,
            displayName = "Call recording +91 98765 43210.wav",
            calls = calls
        )

        assertEquals("evt-1", matched)
    }

    @Test
    fun matchesSharedFileWithoutLastModifiedUsingContactNameAndDuration() {
        val calls = listOf(
            sampleCall("evt-1", "+919876543210", "Alex Morgan", CallType.INCOMING, 1_000_000L, 42L),
            sampleCall("evt-2", "+919876543210", "Alex Morgan", CallType.OUTGOING, 2_000_000L, 120L)
        )

        val matched = RecordingCallMatcher.findMatchingCallEventId(
            recordingTimestampMillis = 0L,
            recordingDurationSeconds = 41L,
            displayName = "Call recording - Alex Morgan.wav",
            calls = calls
        )

        assertEquals("evt-1", matched)
    }

    @Test
    fun parsesTimestampFromFilenameWhenContentProviderOmitsLastModified() {
        val zone = ZoneOffset.UTC
        val callStart = ZonedDateTime.of(2026, 12, 19, 14, 30, 0, 0, zone).toInstant().toEpochMilli()
        val calls = listOf(
            sampleCall("evt-1", "+15550101", "Jordan", CallType.OUTGOING, callStart, 60L)
        )

        val matched = RecordingCallMatcher.findMatchingCallEventId(
            recordingTimestampMillis = 0L,
            recordingDurationSeconds = 58L,
            displayName = "call_20261219_143105.wav",
            calls = calls,
            zoneId = zone
        )

        assertEquals("evt-1", matched)
    }

    @Test
    fun matchesUniqueCallByTimestampAndDurationWhenFilenameHasNoNumber() {
        val calls = listOf(
            sampleCall("evt-1", "+15550101", null, CallType.INCOMING, 1_000_000L, 90L),
            sampleCall("evt-2", "+15550102", null, CallType.OUTGOING, 5_000_000L, 40L)
        )

        val matched = RecordingCallMatcher.findMatchingCallEventId(
            recordingTimestampMillis = 1_095_000L,
            recordingDurationSeconds = 88L,
            displayName = "recording_generic.m4a",
            calls = calls
        )

        assertEquals("evt-1", matched)
    }

    @Test
    fun returnsNullWhenAssociationIsAmbiguousOrMissed() {
        val overlappingCalls = listOf(
            sampleCall("evt-1", "+15550101", null, CallType.INCOMING, 1_000_000L, 120L),
            sampleCall("evt-2", "+15550102", null, CallType.OUTGOING, 1_020_000L, 100L),
            sampleCall("evt-3", "+15550103", null, CallType.MISSED, 2_000_000L, 0L)
        )

        assertNull(
            RecordingCallMatcher.findMatchingCallEventId(
                recordingTimestampMillis = 1_050_000L,
                recordingDurationSeconds = 30L,
                displayName = "unknown_recording.m4a",
                calls = overlappingCalls
            )
        )

        assertNull(
            RecordingCallMatcher.findMatchingCallEventId(
                recordingTimestampMillis = 2_005_000L,
                recordingDurationSeconds = 10L,
                displayName = "unknown_recording.m4a",
                calls = overlappingCalls
            )
        )
    }

    @Test
    fun neverMatchesZeroSecondUnansweredCallOrUnmeasuredGenericTimestampFile() {
        val callsWithUnanswered = listOf(
            sampleCall("evt-unanswered", "+919876543210", "Alex", CallType.OUTGOING, 1_000_000L, 0L)
        )
        assertNull(
            RecordingCallMatcher.findMatchingCallEventId(
                recordingTimestampMillis = 1_020_000L,
                recordingDurationSeconds = 30L,
                displayName = "Call recording +91 98765 43210.m4a",
                calls = callsWithUnanswered
            )
        )

        val answeredCall = listOf(
            sampleCall("evt-answered", "+15550101", null, CallType.INCOMING, 1_000_000L, 60L)
        )
        // Strict post-copy mode rejects generic timestamp files with 0s measured duration
        assertNull(
            RecordingCallMatcher.findMatchingCallEventId(
                recordingTimestampMillis = 1_065_000L,
                recordingDurationSeconds = 0L,
                displayName = "recording_generic.m4a",
                calls = answeredCall,
                requireMeasuredDurationForTimestampOnly = true
            )
        )
    }

    @Test
    fun pathFilterIdentifiesCallRecordingFoldersAndIgnoresMusic() {
        assertTrue(
            RecordingPathFilter.isLikelyCallRecording(
                relativePathOrData = "MIUI/sound_recorder/call_rec/",
                displayName = "Call@+919876543210.mp3",
                isSystemRecordingFlag = true
            )
        )
        assertTrue(
            RecordingPathFilter.isLikelyCallRecording(
                relativePathOrData = "Recordings/Call/",
                displayName = "20261219.m4a",
                isSystemRecordingFlag = false
            )
        )
        assertTrue(
            RecordingPathFilter.isLikelyCallRecording(
                relativePathOrData = "Call/",
                displayName = "Voice_001.3ga",
                isSystemRecordingFlag = false
            )
        )
        assertFalse(
            RecordingPathFilter.isLikelyCallRecording(
                relativePathOrData = "Music/Favorites/",
                displayName = "favorite_song.mp3",
                isSystemRecordingFlag = false
            )
        )
    }

    @Test
    fun matchesMultipleSequentialCallsForSameCallerToDistinctRecordings() {
        val calls = listOf(
            sampleCall("evt-1", "+919876543210", "Alex", CallType.INCOMING, 1_000_000L, 30L),
            sampleCall("evt-2", "+919876543210", "Alex", CallType.OUTGOING, 1_060_000L, 45L),
            sampleCall("evt-3", "+919876543210", "Alex", CallType.INCOMING, 1_140_000L, 30L)
        )

        val match1 = RecordingCallMatcher.findMatchingCallEventId(
            recordingTimestampMillis = 1_031_000L,
            recordingDurationSeconds = 30L,
            displayName = "Call recording +91 98765 43210.m4a",
            calls = calls
        )
        val match2 = RecordingCallMatcher.findMatchingCallEventId(
            recordingTimestampMillis = 1_106_000L,
            recordingDurationSeconds = 45L,
            displayName = "Call recording +91 98765 43210.m4a",
            calls = calls
        )
        val match3 = RecordingCallMatcher.findMatchingCallEventId(
            recordingTimestampMillis = 1_171_000L,
            recordingDurationSeconds = 30L,
            displayName = "Call recording +91 98765 43210.m4a",
            calls = calls
        )

        assertEquals("evt-1", match1)
        assertEquals("evt-2", match2)
        assertEquals("evt-3", match3)
    }

    @Test
    fun matchesSequentialCallsWithIdenticalDurationAndGenericFilenames() {
        val calls = listOf(
            sampleCall("evt-1", "+919876543210", "Alex", CallType.OUTGOING, 1_000_000L, 25L),
            sampleCall("evt-2", "+919876543210", "Alex", CallType.INCOMING, 1_050_000L, 25L)
        )

        val match1 = RecordingCallMatcher.findMatchingCallEventId(
            recordingTimestampMillis = 1_026_000L,
            recordingDurationSeconds = 25L,
            displayName = "recording_001.m4a",
            calls = calls
        )
        val match2 = RecordingCallMatcher.findMatchingCallEventId(
            recordingTimestampMillis = 1_076_000L,
            recordingDurationSeconds = 25L,
            displayName = "recording_002.m4a",
            calls = calls
        )

        assertEquals("evt-1", match1)
        assertEquals("evt-2", match2)
    }

    private fun sampleCall(
        eventId: String,
        phone: String,
        contactName: String?,
        type: CallType,
        timestampMillis: Long,
        durationSeconds: Long
    ) = CallLog(
        eventId = eventId,
        phoneNumber = phone,
        contactName = contactName,
        callType = type,
        callStatus = CallStatus.COMPLETED,
        callTimestamp = timestampMillis,
        durationSeconds = durationSeconds,
        createdAt = timestampMillis
    )
}
