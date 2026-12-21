package com.mobile.call.tracking.tracking

import android.provider.CallLog as AndroidCallLog
import com.mobile.call.tracking.domain.model.CallStatus
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.RecordingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CallLogReaderTest {

    @Test
    fun mapsAllSupportedSystemCallTypesCorrectly() {
        assertEquals(
            CallType.INCOMING to CallStatus.COMPLETED,
            CallLogCursorMapper.mapSystemCallType(AndroidCallLog.Calls.INCOMING_TYPE)
        )
        assertEquals(
            CallType.OUTGOING to CallStatus.COMPLETED,
            CallLogCursorMapper.mapSystemCallType(AndroidCallLog.Calls.OUTGOING_TYPE)
        )
        assertEquals(
            CallType.MISSED to CallStatus.MISSED,
            CallLogCursorMapper.mapSystemCallType(AndroidCallLog.Calls.MISSED_TYPE)
        )
        assertEquals(
            CallType.REJECTED to CallStatus.REJECTED,
            CallLogCursorMapper.mapSystemCallType(AndroidCallLog.Calls.REJECTED_TYPE)
        )
        assertEquals(
            CallType.UNKNOWN to CallStatus.UNKNOWN,
            CallLogCursorMapper.mapSystemCallType(999)
        )
    }

    @Test
    fun normalizesBlankStringsAndNegativeNumbers() {
        val mapped = CallLogCursorMapper.toDomain(
            systemCallLogId = " 42 ",
            rawPhoneNumber = "   ",
            rawContactName = "",
            systemCallType = AndroidCallLog.Calls.MISSED_TYPE,
            callTimestamp = -5L,
            durationSeconds = -10L,
            createdAt = 500L,
            eventId = "evt-fixed"
        )

        assertEquals("evt-fixed", mapped.eventId)
        assertEquals("42", mapped.systemCallLogId)
        assertNull(mapped.phoneNumber)
        assertNull(mapped.contactName)
        assertEquals(CallType.MISSED, mapped.callType)
        assertEquals(CallStatus.MISSED, mapped.callStatus)
        assertEquals(0L, mapped.callTimestamp)
        assertEquals(0L, mapped.durationSeconds)
        assertEquals(RecordingStatus.NONE, mapped.recordingStatus)
    }
}
