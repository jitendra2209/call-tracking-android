package com.mobile.call.tracking.presentation.history

import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.presentation.components.CallFormatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallHistoryFilterAndFormattersTest {

    @Test
    fun historyFiltersMatchExpectedCallTypes() {
        assertTrue(CallHistoryFilter.ALL.matches(CallType.INCOMING))
        assertTrue(CallHistoryFilter.ALL.matches(CallType.REJECTED))
        assertTrue(CallHistoryFilter.ALL.matches(CallType.UNKNOWN))

        assertTrue(CallHistoryFilter.INCOMING.matches(CallType.INCOMING))
        assertFalse(CallHistoryFilter.INCOMING.matches(CallType.OUTGOING))

        assertTrue(CallHistoryFilter.OUTGOING.matches(CallType.OUTGOING))
        assertTrue(CallHistoryFilter.MISSED.matches(CallType.MISSED))
        assertTrue(CallHistoryFilter.REJECTED.matches(CallType.REJECTED))
    }

    @Test
    fun formattersRenderDurationsAndSizesCleanly() {
        assertEquals("0s", CallFormatters.formatDuration(0L))
        assertEquals("45s", CallFormatters.formatDuration(45L))
        assertEquals("2m 5s", CallFormatters.formatDuration(125L))
        assertEquals("1h 5m", CallFormatters.formatTotalDuration(3_900L))
        assertEquals("512 B", CallFormatters.formatFileSize(512L))
        assertEquals("4 KB", CallFormatters.formatFileSize(4_096L))
        assertEquals("Never", CallFormatters.formatOptionalDateTime(null))
    }
}
