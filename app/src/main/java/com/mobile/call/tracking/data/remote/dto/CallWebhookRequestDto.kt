package com.mobile.call.tracking.data.remote.dto

import com.google.gson.annotations.SerializedName
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallStatus
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.recording.CountryCodeResolver
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class CallWebhookRequestDto(
    @SerializedName("event")
    val event: String = "call_completed",

    @SerializedName("event_id")
    val eventId: String,

    @SerializedName("phone_number")
    val phoneNumber: String?,

    @SerializedName("country_code")
    val countryCode: String?,

    @SerializedName("user_number")
    val userNumber: String?,

    @SerializedName("contact_name")
    val contactName: String?,

    @SerializedName("call_type")
    val callType: String,

    @SerializedName("call_status")
    val callStatus: String,

    @SerializedName("call_date")
    val callDate: String,

    @SerializedName("call_time")
    val callTime: String,

    @SerializedName("duration_seconds")
    val durationSeconds: Long,

    @SerializedName("recording_available")
    val recordingAvailable: Boolean,

    @SerializedName("ref_name")
    val refName: String?,

    @SerializedName("device_platform")
    val devicePlatform: String = "Android",

    @SerializedName("latitude")
    val latitude: Double?,

    @SerializedName("longitude")
    val longitude: Double?,

    @SerializedName("location_name")
    val locationName: String?
)

object WebhookRequestMapper {

    private val DATE_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
    private val TIME_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)

    fun toDto(
        call: CallLog,
        refName: String? = null,
        zoneId: ZoneId = ZoneId.systemDefault(),
        fallbackCountryCode: String? = null,
        fallbackUserNumber: String? = null
    ): CallWebhookRequestDto {
        val zoned = Instant.ofEpochMilli(call.callTimestamp.coerceAtLeast(0L)).atZone(zoneId)
        val normalizedRefName = refName?.trim()?.takeIf { it.isNotEmpty() }
        val hasRecording = normalizedRefName != null || call.recordingAvailable
        val resolvedCountryCode = call.countryCode?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackCountryCode?.trim()?.takeIf { it.isNotEmpty() }
            ?: CountryCodeResolver.resolve(call.phoneNumber)?.countryCode
        val resolvedUserNumber = call.userNumber?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackUserNumber?.trim()?.takeIf { it.isNotEmpty() }
        return CallWebhookRequestDto(
            event = "call_completed",
            eventId = call.eventId,
            phoneNumber = call.phoneNumber,
            countryCode = resolvedCountryCode,
            userNumber = resolvedUserNumber,
            contactName = call.contactName,
            callType = mapCallType(call.callType),
            callStatus = mapCallStatus(call.callStatus),
            callDate = zoned.format(DATE_FORMATTER),
            callTime = zoned.format(TIME_FORMATTER),
            durationSeconds = call.durationSeconds.coerceAtLeast(0L),
            recordingAvailable = hasRecording,
            refName = normalizedRefName,
            devicePlatform = "Android",
            latitude = call.latitude,
            longitude = call.longitude,
            locationName = call.locationName
        )
    }

    fun mapCallType(type: CallType): String = when (type) {
        CallType.INCOMING -> "incoming"
        CallType.OUTGOING -> "outgoing"
        CallType.MISSED -> "missed"
        CallType.REJECTED -> "rejected"
        CallType.UNKNOWN -> "unknown"
    }

    fun mapCallStatus(status: CallStatus): String = when (status) {
        CallStatus.COMPLETED -> "answered"
        CallStatus.MISSED -> "missed"
        CallStatus.REJECTED -> "rejected"
        CallStatus.UNKNOWN -> "unknown"
    }
}
