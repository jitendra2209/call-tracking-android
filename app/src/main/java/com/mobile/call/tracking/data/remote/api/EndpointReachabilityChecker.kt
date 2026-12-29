package com.mobile.call.tracking.data.remote.api

import com.mobile.call.tracking.core.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Verifies whether configured webhook and audio-upload endpoints are reachable
 * when manual sync is triggered with no pending local items.
 */
fun interface EndpointReachabilityChecker {
    suspend fun checkEndpoints(webhookUrl: String, audioUploadUrl: String): String?
}

@Singleton
class OkHttpEndpointReachabilityChecker @Inject constructor(
    private val okHttpClient: OkHttpClient,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : EndpointReachabilityChecker {

    override suspend fun checkEndpoints(
        webhookUrl: String,
        audioUploadUrl: String
    ): String? = withContext(ioDispatcher) {
        checkSingleEndpoint(label = "Webhook API", url = webhookUrl)
            ?: checkSingleEndpoint(label = "Audio Upload API", url = audioUploadUrl)
    }

    private fun checkSingleEndpoint(label: String, url: String): String? {
        return try {
            val request = Request.Builder()
                .url(url)
                .get()
                .build()
            okHttpClient.newCall(request).execute().use { response ->
                val code = response.code
                when {
                    code == 404 || code == 410 ->
                        "$label not found (HTTP $code): $url"
                    code >= 500 ->
                        "$label server error (HTTP $code): $url"
                    else -> null
                }
            }
        } catch (e: IOException) {
            "$label unreachable: ${e.message ?: "Network error"}"
        } catch (e: Exception) {
            "$label invalid: ${e.message ?: "Unexpected error"}"
        }
    }
}
