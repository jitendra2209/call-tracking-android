package com.mobile.call.tracking.data.remote.api

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Default and dynamic endpoint builder for the call webhook and multipart audio upload APIs.
 */
object WebhookEndpointConfig {

    const val DEFAULT_BASE_URL = "https://roneglobal.in/r1demo"
    const val DEFAULT_WEBHOOK_ENDPOINT = "/salesmax-webhook.php"
    const val DEFAULT_AUDIO_UPLOAD_ENDPOINT = "/upload-audio.php"

    fun normalizeBaseUrl(rawBaseUrl: String): String =
        rawBaseUrl.trim().trimEnd('/').ifEmpty { DEFAULT_BASE_URL }

    fun normalizeEndpoint(
        rawEndpoint: String,
        fallback: String = DEFAULT_WEBHOOK_ENDPOINT
    ): String {
        val trimmed = rawEndpoint.trim()
        if (trimmed.isEmpty()) return fallback
        return if (trimmed.startsWith("/")) trimmed else "/$trimmed"
    }

    fun buildWebhookUrl(
        baseUrl: String = DEFAULT_BASE_URL,
        endpoint: String = DEFAULT_WEBHOOK_ENDPOINT
    ): String = "${normalizeBaseUrl(baseUrl)}${normalizeEndpoint(endpoint, DEFAULT_WEBHOOK_ENDPOINT)}"

    fun buildAudioUploadUrl(
        baseUrl: String = DEFAULT_BASE_URL,
        audioEndpoint: String = DEFAULT_AUDIO_UPLOAD_ENDPOINT
    ): String = "${normalizeBaseUrl(baseUrl)}${normalizeEndpoint(audioEndpoint, DEFAULT_AUDIO_UPLOAD_ENDPOINT)}"

    fun isValidConfig(
        baseUrl: String,
        webhookEndpoint: String,
        audioEndpoint: String = DEFAULT_AUDIO_UPLOAD_ENDPOINT
    ): Boolean {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (normalizedBase.isEmpty()) return false
        val webhookUrl = buildWebhookUrl(normalizedBase, webhookEndpoint).toHttpUrlOrNull() ?: return false
        val audioUrl = buildAudioUploadUrl(normalizedBase, audioEndpoint).toHttpUrlOrNull() ?: return false
        return isHttpUrlValid(webhookUrl) && isHttpUrlValid(audioUrl)
    }

    private fun isHttpUrlValid(url: okhttp3.HttpUrl): Boolean =
        (url.scheme == "http" || url.scheme == "https") && url.host.isNotBlank()
}
