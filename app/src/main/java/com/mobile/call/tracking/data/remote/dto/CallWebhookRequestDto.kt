package com.mobile.call.tracking.data.remote.dto

import com.google.gson.annotations.SerializedName
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallStatus
import com.mobile.call.tracking.domain.model.CallType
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

    @SerializedName("recording")
    val recording: WebhookRecordingDto?,

    @SerializedName("device_platform")
    val devicePlatform: String = "Android",

    @SerializedName("latitude")
    val latitude: Double?,

    @SerializedName("longitude")
    val longitude: Double?,

    @SerializedName("location_name")
    val locationName: String?
)

data class WebhookRecordingDto(
    @SerializedName("file_name")
    val fileName: String,

    @SerializedName("mime_type")
    val mimeType: String,

    @SerializedName("file_data")
    val fileData: String
)

object WebhookRequestMapper {

    private val DATE_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
    private val TIME_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)

    fun toDto(
        call: CallLog,
        recording: WebhookRecordingDto? = null,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): CallWebhookRequestDto {
        val zoned = Instant.ofEpochMilli(call.callTimestamp.coerceAtLeast(0L)).atZone(zoneId)
        val hasRecording = recording != null || call.recordingAvailable
        return CallWebhookRequestDto(
            event = "call_completed",
            eventId = call.eventId,
            phoneNumber = call.phoneNumber,
            contactName = call.contactName,
            callType = mapCallType(call.callType),
            callStatus = mapCallStatus(call.callStatus),
            callDate = zoned.format(DATE_FORMATTER),
            callTime = zoned.format(TIME_FORMATTER),
            durationSeconds = call.durationSeconds.coerceAtLeast(0L),
            recordingAvailable = hasRecording,
            recording = recording,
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
