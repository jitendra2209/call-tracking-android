package com.mobile.call.tracking.recording

import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallType
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Pure matching utility that links a discovered or shared audio recording file
 * to a tracked [CallLog] only when the match is unambiguous and reliable.
 * Returns null when uncertain so the user or unassigned list can resolve it safely.
 */
object RecordingCallMatcher {

    private const val PRE_START_TOLERANCE_MS = 60_000L
    private const val POST_END_STRICT_TOLERANCE_MS = 120_000L
    private const val POST_END_PHONE_TOLERANCE_MS = 300_000L
    private const val DURATION_TOLERANCE_SECONDS = 15L
    private const val TIGHT_DURATION_DIFF_SECONDS = 5L
    private const val MIN_PHONE_DIGITS_FOR_MATCH = 7
    private const val MIN_CONTACT_NAME_LENGTH = 3

    // Matches digit groups even when separated by spaces, hyphens, or parentheses
    private val PHONE_GROUP_REGEX = Regex("[+\\d][\\d\\s().-]{5,}\\d")
    // Matches YYYYMMDD[_-]HHMMSS or YYYY-MM-DD[_ -]HH-MM-SS in filenames
    private val FILENAME_DATETIME_REGEX = Regex(
        """(20\d{2})[-_]?(\d{2})[-_]?(\d{2})[T_\s-]?(\d{2})[:_-]?(\d{2})[:_-]?(\d{2})"""
    )

    fun findMatchingCallEventId(
        recordingTimestampMillis: Long,
        recordingDurationSeconds: Long,
        displayName: String?,
        calls: List<CallLog>,
        zoneId: ZoneId = ZoneId.systemDefault(),
        requireMeasuredDurationForTimestampOnly: Boolean = true
    ): String? {
        if (calls.isEmpty()) return null

        // Only answered incoming/outgoing calls with > 0s duration can own a cellular recording.
        val candidateCalls = calls
            .filter {
                (it.callType == CallType.INCOMING || it.callType == CallType.OUTGOING) &&
                    it.durationSeconds > 0L
            }
            .sortedByDescending { it.callTimestamp }
        if (candidateCalls.isEmpty()) return null

        val effectiveTimestamp = recordingTimestampMillis
            .takeIf { it > 0L }
            ?: parseTimestampFromFileName(displayName, zoneId)
            ?: 0L

        val nameDigitTokens = extractPhoneDigitTokens(displayName)
        val identityMatches = findIdentityMatches(
            candidateCalls = candidateCalls,
            nameDigitTokens = nameDigitTokens,
            displayName = displayName
        )

        if (identityMatches.isNotEmpty()) {
            // Filter by timestamp if available
            val timeFiltered = if (effectiveTimestamp > 0L) {
                identityMatches.filter { call ->
                    val callEndMillis = call.callTimestamp + (call.durationSeconds.coerceAtLeast(0L) * 1_000L)
                    effectiveTimestamp in
                        (call.callTimestamp - PRE_START_TOLERANCE_MS)..(callEndMillis + POST_END_PHONE_TOLERANCE_MS) &&
                        isDurationCompatible(recordingDurationSeconds, call.durationSeconds)
                }
            } else {
                identityMatches.filter { call ->
                    isDurationCompatible(recordingDurationSeconds, call.durationSeconds)
                }
            }

            if (timeFiltered.size == 1) {
                return timeFiltered.first().eventId
            }

            if (timeFiltered.size > 1 && effectiveTimestamp > 0L) {
                val tightMatches = timeFiltered.filter { call ->
                    val callEndMillis = call.callTimestamp + (call.durationSeconds.coerceAtLeast(0L) * 1_000L)
                    effectiveTimestamp in call.callTimestamp..(callEndMillis + POST_END_STRICT_TOLERANCE_MS)
                }
                if (tightMatches.size == 1) {
                    return tightMatches.first().eventId
                }
            }

            // If timestamp is missing (e.g. FileProvider share URI), see if duration narrows it to 1 call
            if (effectiveTimestamp <= 0L && recordingDurationSeconds > 0L) {
                val tightDurationMatches = timeFiltered.filter { call ->
                    call.durationSeconds > 0L &&
                        kotlin.math.abs(call.durationSeconds - recordingDurationSeconds) <= TIGHT_DURATION_DIFF_SECONDS
                }
                if (tightDurationMatches.size == 1) {
                    return tightDurationMatches.first().eventId
                }
            }

            // Ambiguous across multiple calls for same contact/number
            if (timeFiltered.isNotEmpty()) return null
        }

        if (effectiveTimestamp <= 0L) return null
        if (requireMeasuredDurationForTimestampOnly && recordingDurationSeconds <= 0L) return null

        val timestampMatches = candidateCalls.filter { call ->
            val callEndMillis = call.callTimestamp + (call.durationSeconds.coerceAtLeast(0L) * 1_000L)
            val inWindow = effectiveTimestamp in
                call.callTimestamp..(callEndMillis + POST_END_STRICT_TOLERANCE_MS)
            inWindow && isDurationCompatible(recordingDurationSeconds, call.durationSeconds)
        }

        return if (timestampMatches.size == 1) {
            timestampMatches.first().eventId
        } else {
            null
        }
    }

    private fun findIdentityMatches(
        candidateCalls: List<CallLog>,
        nameDigitTokens: List<String>,
        displayName: String?
    ): List<CallLog> {
        if (nameDigitTokens.isNotEmpty()) {
            val phoneMatches = candidateCalls.filter { call ->
                val callDigits = call.phoneNumber?.filter(Char::isDigit).orEmpty()
                if (callDigits.length < MIN_PHONE_DIGITS_FOR_MATCH) return@filter false
                nameDigitTokens.any { token ->
                    val suffixLen = minOf(token.length, callDigits.length, 10)
                    suffixLen >= MIN_PHONE_DIGITS_FOR_MATCH &&
                        token.takeLast(suffixLen) == callDigits.takeLast(suffixLen)
                }
            }
            if (phoneMatches.isNotEmpty()) return phoneMatches
        }

        val normalizedFileName = displayName?.trim()?.lowercase().orEmpty()
        if (normalizedFileName.isEmpty()) return emptyList()

        return candidateCalls.filter { call ->
            val contact = call.contactName?.trim()?.lowercase().orEmpty()
            contact.length >= MIN_CONTACT_NAME_LENGTH && normalizedFileName.contains(contact)
        }
    }

    private fun extractPhoneDigitTokens(displayName: String?): List<String> {
        if (displayName.isNullOrBlank()) return emptyList()
        return PHONE_GROUP_REGEX.findAll(displayName)
            .map { match -> match.value.filter(Char::isDigit) }
            .filter { digits -> digits.length >= MIN_PHONE_DIGITS_FOR_MATCH }
            .toList()
    }

    private fun parseTimestampFromFileName(
        displayName: String?,
        zoneId: ZoneId
    ): Long? {
        if (displayName.isNullOrBlank()) return null
        val match = FILENAME_DATETIME_REGEX.find(displayName) ?: return null
        return try {
            val (y, m, d, hh, mm, ss) = match.destructured
            LocalDateTime.of(
                y.toInt(),
                m.toInt(),
                d.toInt(),
                hh.toInt(),
                mm.toInt(),
                ss.toInt()
            ).atZone(zoneId).toInstant().toEpochMilli()
        } catch (_: Exception) {
            null
        }
    }

    private fun isDurationCompatible(
        recordingDurationSeconds: Long,
        callDurationSeconds: Long
    ): Boolean {
        if (callDurationSeconds <= 0L) return false
        if (recordingDurationSeconds <= 0L) return true
        return recordingDurationSeconds <= callDurationSeconds + DURATION_TOLERANCE_SECONDS
    }
}

/**
 * Pure path/filename filter identifying audio entries likely created by a
 * device's call recorder rather than music or unrelated audio files.
 */
object RecordingPathFilter {

    private val CALL_RECORDING_PATH_SEGMENTS = listOf(
        "call_rec",
        "callrecord",
        "call record",
        "callrecordings",
        "call recordings",
        "recordings/call",
        "record/call",
        "sound_recorder/call",
        "phone_record",
        "phonerecord",
        "voicecall"
    )

    fun isLikelyCallRecording(
        relativePathOrData: String?,
        displayName: String?,
        isSystemRecordingFlag: Boolean
    ): Boolean {
        val pathLower = relativePathOrData?.trim()?.lowercase().orEmpty()
        if (CALL_RECORDING_PATH_SEGMENTS.any { pathLower.contains(it) }) {
            return true
        }

        val nameLower = displayName?.trim()?.lowercase().orEmpty()
        if (isSystemRecordingFlag && (nameLower.contains("call") || pathLower.contains("call"))) {
            return true
        }

        return pathLower.contains("/call/") ||
            pathLower.endsWith("/call") ||
            nameLower.startsWith("call_") ||
            nameLower.startsWith("call ")
    }
}
