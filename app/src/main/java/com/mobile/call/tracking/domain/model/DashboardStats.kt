package com.mobile.call.tracking.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class DateRangeFilter(
    val startDate: LocalDate,
    val endDate: LocalDate
) {
    val isSingleDay: Boolean get() = startDate == endDate

    fun contains(date: LocalDate): Boolean =
        !date.isBefore(startDate) && !date.isAfter(endDate)

    fun containsTimestamp(
        timestampMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        val date = Instant.ofEpochMilli(timestampMillis).atZone(zoneId).toLocalDate()
        return contains(date)
    }
}

/**
 * Aggregated call statistics computed directly from persisted Room [CallLog] records.
 */
data class DashboardStats(
    val totalCalls: Int = 0,
    val incomingCalls: Int = 0,
    val outgoingCalls: Int = 0,
    val missedCalls: Int = 0,
    val totalDurationSeconds: Long = 0L,
    val todaysCalls: Int = 0,
    val recentCalls: List<CallLog> = emptyList()
)

object DashboardStatsCalculator {

    private const val DEFAULT_RECENT_LIMIT = 5

    fun calculate(
        calls: List<CallLog>,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        recentLimit: Int = DEFAULT_RECENT_LIMIT,
        dateRange: DateRangeFilter? = null
    ): DashboardStats {
        if (calls.isEmpty()) return DashboardStats()

        val recentCalls = calls.sortedByDescending { it.callTimestamp }.take(recentLimit)
        val filteredCalls = if (dateRange == null) {
            calls
        } else {
            calls.filter { call ->
                dateRange.containsTimestamp(call.callTimestamp, zoneId)
            }
        }

        val today: LocalDate = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        var incoming = 0
        var outgoing = 0
        var missed = 0
        var totalDuration = 0L
        var todaysCount = 0

        for (call in filteredCalls) {
            when (call.callType) {
                CallType.INCOMING -> incoming++
                CallType.OUTGOING -> outgoing++
                CallType.MISSED -> missed++
                CallType.REJECTED, CallType.UNKNOWN -> Unit
            }
            totalDuration += call.durationSeconds.coerceAtLeast(0L)
            val callDate = Instant.ofEpochMilli(call.callTimestamp).atZone(zoneId).toLocalDate()
            if (callDate == today) {
                todaysCount++
            }
        }

        return DashboardStats(
            totalCalls = filteredCalls.size,
            incomingCalls = incoming,
            outgoingCalls = outgoing,
            missedCalls = missed,
            totalDurationSeconds = totalDuration,
            todaysCalls = todaysCount,
            recentCalls = recentCalls
        )
    }
}
