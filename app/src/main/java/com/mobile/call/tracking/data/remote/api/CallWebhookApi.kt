package com.mobile.call.tracking.data.remote.api

import com.mobile.call.tracking.data.remote.dto.CallWebhookRequestDto
import com.mobile.call.tracking.data.remote.dto.CallWebhookResponseDto
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Headers
import retrofit2.http.POST

interface CallWebhookApi {

    @Headers(
        "Content-Type: application/json",
        "Accept: application/json"
    )
    @POST("r1demo/salesmax-webhook.php")
    suspend fun sendCallEvent(
        @Body request: CallWebhookRequestDto
    ): Response<CallWebhookResponseDto>
}
