package com.mobile.call.tracking.data.remote.dto

import com.google.gson.JsonElement
import com.google.gson.annotations.SerializedName

/**
 * Response payload from `https://roneglobal.in/r1demo/upload-audio.php`.
 * Accepts `status` ("success" / "error"), `message`, and arbitrary `data` (`[]` or object).
 */
data class AudioUploadResponseDto(
    @SerializedName("success")
    val success: Boolean? = null,

    @SerializedName("status")
    val status: String? = null,

    @SerializedName("message")
    val message: String? = null,

    @SerializedName("data")
    val data: JsonElement? = null
) {
    val isUploadAccepted: Boolean
        get() {
            if (success == false || status.equals("error", ignoreCase = true)) return false
            return success == true ||
                status.equals("success", ignoreCase = true) ||
                status.equals("ok", ignoreCase = true)
        }
}
