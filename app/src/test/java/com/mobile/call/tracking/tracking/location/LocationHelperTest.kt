package com.mobile.call.tracking.tracking.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationHelperTest {

    @Test
    fun acceptsFreshFixNearRecentCallEnd() {
        val now = 1_700_000_100_000L
        val callEnd = now - 30_000L
        val fixTime = now - 10_000L

        assertTrue(
            AndroidCallLocationProvider.isTimestampFreshForCall(
                locationTimeMillis = fixTime,
                callEndTimeMillis = callEnd,
                nowMillis = now
            )
        )
    }

    @Test
    fun rejectsStaleCachedFixOrOldHistoricalCallOrFutureTimestamp() {
        val now = 1_700_001_000_000L
        val recentCallEnd = now - 10_000L

        // Stale cached location (5 minutes old)
        assertFalse(
            AndroidCallLocationProvider.isTimestampFreshForCall(
                locationTimeMillis = now - 5 * 60 * 1_000L,
                callEndTimeMillis = recentCallEnd,
                nowMillis = now
            )
        )

        // Fresh location captured now, but call ended 20 minutes ago (do not attach later location)
        assertFalse(
            AndroidCallLocationProvider.isTimestampFreshForCall(
                locationTimeMillis = now - 5_000L,
                callEndTimeMillis = now - 20 * 60 * 1_000L,
                nowMillis = now
            )
        )

        // Zero or future timestamps are rejected
        assertFalse(
            AndroidCallLocationProvider.isTimestampFreshForCall(
                locationTimeMillis = 0L,
                callEndTimeMillis = recentCallEnd,
                nowMillis = now
            )
        )
        assertFalse(
            AndroidCallLocationProvider.isTimestampFreshForCall(
                locationTimeMillis = now + 10_000L,
                callEndTimeMillis = recentCallEnd,
                nowMillis = now
            )
        )
    }

    @Test
    fun formatsReadableLocationNameAndDeduplicatesParts() {
        assertEquals(
            "Hyderabad, Telangana, India",
            LocationNameFormatter.formatParts("Hyderabad", "Telangana", "India")
        )
        assertEquals(
            "Singapore",
            LocationNameFormatter.formatParts("Singapore", "Singapore", null)
        )
        assertNull(LocationNameFormatter.formatParts("  ", "", null))
        assertNull(LocationNameFormatter.formatAddress(null))
    }
}
