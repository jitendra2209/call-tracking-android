package com.mobile.call.tracking.recording

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Generates deterministic, filesystem-safe recording filenames formatted as:
 * `{mobile_number}_{yyyyMMdd_HHmmss}.{extension}`
 */
object RecordingFileNaming {

    private val TIMESTAMP_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US)

    fun normalizePhoneForFileName(phoneNumber: String?): String {
        val digits = phoneNumber?.filter(Char::isDigit).orEmpty()
        if (digits.isEmpty()) return "unknown"
        return if (digits.length > 10) digits.takeLast(10) else digits
    }

    fun resolveExtension(mimeType: String?, filePath: String? = null): String {
        val normalizedMime = mimeType?.trim()?.lowercase().orEmpty()
        return when (normalizedMime) {
            "audio/mp4", "audio/x-m4a", "audio/m4a" -> "m4a"
            "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/aac" -> "aac"
            "audio/amr" -> "amr"
            "audio/amr-wb" -> "awb"
            "audio/ogg" -> "ogg"
            "audio/opus" -> "opus"
            "audio/3gpp" -> "3gp"
            "audio/flac" -> "flac"
            "audio/webm" -> "webm"
            else -> {
                val pathExt = filePath?.substringAfterLast('.', "")
                    ?.trim()
                    ?.lowercase()
                    ?.takeIf { it.matches(Regex("[a-z0-9]{2,5}")) }
                pathExt ?: "m4a"
            }
        }
    }

    fun generateFileName(
        phoneNumber: String?,
        timestampMillis: Long,
        mimeType: String?,
        filePath: String? = null,
        uniqueSuffix: String? = null,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val safeNumber = normalizePhoneForFileName(phoneNumber)
        val safeTimestamp = timestampMillis.coerceAtLeast(0L)
        val formattedTime = Instant.ofEpochMilli(safeTimestamp)
            .atZone(zoneId)
            .format(TIMESTAMP_FORMATTER)
        val extension = resolveExtension(mimeType, filePath)
        val suffixPart = uniqueSuffix
            ?.replace(Regex("[^A-Za-z0-9_-]"), "")
            ?.take(8)
            ?.takeIf { it.isNotEmpty() }
            ?.let { "_$it" }
            .orEmpty()

        return "${safeNumber}_${formattedTime}${suffixPart}.${extension}"
    }
}
