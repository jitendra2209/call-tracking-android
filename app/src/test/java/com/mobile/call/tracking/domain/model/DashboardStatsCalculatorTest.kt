package com.mobile.call.tracking.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime

class DashboardStatsCalculatorTest {

    @Test
    fun emptyListProducesZeroStats() {
        val stats = DashboardStatsCalculator.calculate(emptyList())
        assertEquals(0, stats.totalCalls)
        assertEquals(0, stats.incomingCalls)
        assertEquals(0, stats.outgoingCalls)
        assertEquals(0, stats.missedCalls)
        assertEquals(0L, stats.totalDurationSeconds)
        assertEquals(0, stats.todaysCalls)
        assertTrue(stats.recentCalls.isEmpty())
    }

    @Test
    fun calculatesCountsDurationsTodayAndRecentCallsAccurately() {
        val zone = ZoneOffset.UTC
        val now = ZonedDateTime.of(2026, 12, 19, 14, 0, 0, 0, zone).toInstant().toEpochMilli()
        val todayMorning = ZonedDateTime.of(2026, 12, 19, 9, 30, 0, 0, zone).toInstant().toEpochMilli()
        val todayNoon = ZonedDateTime.of(2026, 12, 19, 12, 15, 0, 0, zone).toInstant().toEpochMilli()
        val yesterday = ZonedDateTime.of(2026, 12, 18, 22, 0, 0, 0, zone).toInstant().toEpochMilli()

        val calls = listOf(
            sampleCall("1", CallType.INCOMING, todayMorning, 60L),
            sampleCall("2", CallType.OUTGOING, todayNoon, 120L),
            sampleCall("3", CallType.MISSED, yesterday, 0L),
            sampleCall("4", CallType.REJECTED, yesterday - 10_000L, 0L),
            sampleCall("5", CallType.INCOMING, yesterday - 20_000L, 45L),
            sampleCall("6", CallType.OUTGOING, yesterday - 30_000L, 15L)
        )

        val stats = DashboardStatsCalculator.calculate(
            calls = calls,
            nowMillis = now,
            zoneId = zone,
            recentLimit = 5
        )

        assertEquals(6, stats.totalCalls)
        assertEquals(2, stats.incomingCalls)
        assertEquals(2, stats.outgoingCalls)
        assertEquals(1, stats.missedCalls)
        assertEquals(240L, stats.totalDurationSeconds)
        assertEquals(2, stats.todaysCalls)
        assertEquals(listOf("2", "1", "3", "4", "5"), stats.recentCalls.map { it.eventId })
    }

    @Test
    fun filtersOverviewStatsBySingleDateAndDateRangeWhilePreservingRecentCalls() {
        val zone = ZoneOffset.UTC
        val now = ZonedDateTime.of(2026, 12, 21, 14, 0, 0, 0, zone).toInstant().toEpochMilli()
        val dec19 = ZonedDateTime.of(2026, 12, 19, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val dec20 = ZonedDateTime.of(2026, 12, 20, 11, 0, 0, 0, zone).toInstant().toEpochMilli()
        val dec21 = ZonedDateTime.of(2026, 12, 21, 9, 0, 0, 0, zone).toInstant().toEpochMilli()

        val calls = listOf(
            sampleCall("1", CallType.INCOMING, dec19, 30L),
            sampleCall("2", CallType.OUTGOING, dec20, 40L),
            sampleCall("3", CallType.MISSED, dec20 + 60_000L, 0L),
            sampleCall("4", CallType.INCOMING, dec21, 90L)
        )

        val singleDayStats = DashboardStatsCalculator.calculate(
            calls = calls,
            nowMillis = now,
            zoneId = zone,
            dateRange = DateRangeFilter(LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 20))
        )
        assertEquals(2, singleDayStats.totalCalls)
        assertEquals(0, singleDayStats.incomingCalls)
        assertEquals(1, singleDayStats.outgoingCalls)
        assertEquals(1, singleDayStats.missedCalls)
        assertEquals(40L, singleDayStats.totalDurationSeconds)
        assertEquals(0, singleDayStats.todaysCalls)
        assertEquals(4, singleDayStats.recentCalls.size)

        val rangeStats = DashboardStatsCalculator.calculate(
            calls = calls,
            nowMillis = now,
            zoneId = zone,
            dateRange = DateRangeFilter(LocalDate.of(2026, 12, 20), LocalDate.of(2026, 12, 21))
        )
        assertEquals(3, rangeStats.totalCalls)
        assertEquals(1, rangeStats.incomingCalls)
        assertEquals(1, rangeStats.outgoingCalls)
        assertEquals(1, rangeStats.missedCalls)
        assertEquals(130L, rangeStats.totalDurationSeconds)
        assertEquals(1, rangeStats.todaysCalls)
    }

    private fun sampleCall(
        id: String,
        type: CallType,
        timestamp: Long,
        durationSeconds: Long
    ) = CallLog(
        eventId = id,
        phoneNumber = "+1555010$id",
        callType = type,
        callStatus = CallStatus.COMPLETED,
        callTimestamp = timestamp,
        durationSeconds = durationSeconds,
        createdAt = timestamp
    )
}
