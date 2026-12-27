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

    fun normalizePhoneForFileName(
        phoneNumber: String?,
        countryCode: String? = null,
        countryIso: String? = null
    ): String {
        val resolved = CountryCodeResolver.resolve(
            phoneNumber = phoneNumber,
            countryIsoHint = countryIso,
            explicitCountryCode = countryCode
        )
        if (resolved != null) {
            return resolved.internationalDigits
        }
        val digits = phoneNumber?.filter(Char::isDigit).orEmpty()
        return if (digits.isEmpty()) "unknown" else digits
    }

    fun resolveExtension(mimeType: String?, filePath: String? = null): String {
        val normalizedMime = RecordingFileRules.stripMimeParameters(mimeType)
        return when (normalizedMime) {
            "audio/mp4", "audio/x-m4a", "audio/m4a", "audio/mp4a-latm" -> "m4a"
            "audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave" -> "wav"
            "audio/mpeg", "audio/mp3", "audio/x-mp3", "audio/mpeg3", "audio/x-mpeg-3" -> "mp3"
            "audio/aac", "audio/x-aac", "audio/aac-adts", "audio/x-hx-aac-adts" -> "aac"
            "audio/amr", "audio/amr-nb" -> "amr"
            "audio/amr-wb" -> "awb"
            "audio/ogg", "application/ogg", "application/x-ogg", "audio/vorbis" -> "ogg"
            "audio/opus" -> "opus"
            "audio/speex", "audio/x-speex" -> "spx"
            "audio/3gpp", "audio/3gp", "audio/3ga", "video/3gpp" -> "3gp"
            "audio/3gpp2", "video/3gpp2" -> "3g2"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/webm", "video/webm" -> "webm"
            "audio/x-matroska" -> "mka"
            "audio/x-ms-wma" -> "wma"
            "audio/aiff", "audio/x-aiff" -> "aiff"
            "audio/x-caf" -> "caf"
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
        zoneId: ZoneId = ZoneId.systemDefault(),
        countryCode: String? = null,
        countryIso: String? = null
    ): String {
        val safeNumber = normalizePhoneForFileName(
            phoneNumber = phoneNumber,
            countryCode = countryCode,
            countryIso = countryIso
        )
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
