package com.mobile.call.tracking.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * Accepts both the structured webhook response (`success`, `call_saved`,
 * `recording_saved`) and existing demo status payloads (`status: "success"`).
 */
data class CallWebhookResponseDto(
    @SerializedName("success")
    val success: Boolean? = null,

    @SerializedName("status")
    val status: String? = null,

    @SerializedName("event_id")
    val eventId: String? = null,

    @SerializedName("call_saved")
    val callSaved: Boolean? = null,

    @SerializedName("recording_saved")
    val recordingSaved: Boolean? = null,

    @SerializedName("message")
    val message: String? = null
) {
    val isCallAccepted: Boolean
        get() {
            if (callSaved == false || success == false) return false
            return success == true ||
                status.equals("success", ignoreCase = true) ||
                status.equals("ok", ignoreCase = true) ||
                callSaved == true
        }

    val isRecordingAccepted: Boolean
        get() {
            if (recordingSaved == false || success == false) return false
            if (recordingSaved == true) return true
            return success == true ||
                status.equals("success", ignoreCase = true) ||
                status.equals("ok", ignoreCase = true)
        }
}
