package com.mobile.call.tracking.data.remote.api

import com.mobile.call.tracking.data.remote.dto.AudioUploadResponseDto
import com.mobile.call.tracking.data.remote.dto.CallWebhookRequestDto
import com.mobile.call.tracking.data.remote.dto.CallWebhookResponseDto
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Headers
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Url

interface CallWebhookApi {

    @Headers(
        "Content-Type: application/json",
        "Accept: application/json"
    )
    @POST
    suspend fun sendCallEvent(
        @Url url: String,
        @Body request: CallWebhookRequestDto
    ): Response<CallWebhookResponseDto>

    @Multipart
    @Headers("Accept: application/json")
    @POST
    suspend fun uploadAudio(
        @Url url: String,
        @Part("ref_name") refName: RequestBody,
        @Part audio: MultipartBody.Part
    ): Response<AudioUploadResponseDto>
}
