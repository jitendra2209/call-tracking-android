package com.mobile.call.tracking.recording

import com.mobile.call.tracking.core.di.IoDispatcher
import com.mobile.call.tracking.domain.model.Recording
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

sealed interface RecordingEncodeResult {
    data class Success(
        val canonicalMimeType: String,
        val base64Data: String,
        val fileSizeBytes: Long
    ) : RecordingEncodeResult

    data class MissingOrInaccessible(val reason: String) : RecordingEncodeResult
    data class UnsupportedFormat(val reason: String) : RecordingEncodeResult
    data class Oversized(val reason: String) : RecordingEncodeResult
    data class Error(val reason: String) : RecordingEncodeResult
}

/**
 * Validates app-private recording files (M4A / WAV only for webhook transmission)
 * and encodes their exact binary bytes into Base64 off the main thread.
 */
@Singleton
class RecordingPayloadEncoder @Inject constructor(
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    suspend fun validateAndEncode(
        recording: Recording,
        maxAudioBytes: Long = DEFAULT_MAX_AUDIO_BYTES
    ): RecordingEncodeResult = withContext(ioDispatcher) {
        val path = recording.filePath.trim()
        if (path.isEmpty() || path.startsWith("content://", ignoreCase = true)) {
            return@withContext RecordingEncodeResult.MissingOrInaccessible(
                "Recording must reside in accessible app-private storage before upload."
            )
        }

        val file = File(path)
        if (!file.exists() || !file.isFile || !file.canRead()) {
            return@withContext RecordingEncodeResult.MissingOrInaccessible(
                "Recording file does not exist or cannot be read."
            )
        }

        val size = file.length()
        if (size <= 0L) {
            return@withContext RecordingEncodeResult.MissingOrInaccessible(
                "Recording file is empty."
            )
        }
        if (size > maxAudioBytes) {
            val maxMb = maxAudioBytes / (1024L * 1024L)
            return@withContext RecordingEncodeResult.Oversized(
                "Recording exceeds maximum webhook upload size ($maxMb MB)."
            )
        }

        val bytes = try {
            file.readBytes()
        } catch (e: Exception) {
            return@withContext RecordingEncodeResult.Error(
                e.message ?: "Unable to read recording bytes."
            )
        }

        val canonicalMime = detectSupportedWebhookMime(
            headerBytes = bytes,
            reportedMimeType = recording.mimeType,
            filePath = path
        ) ?: return@withContext RecordingEncodeResult.UnsupportedFormat(
            "Only genuine M4A and WAV recordings are supported for webhook upload."
        )

        val base64 = Base64.getEncoder().encodeToString(bytes)
        if (base64.isBlank()) {
            return@withContext RecordingEncodeResult.Error("Failed to encode recording audio.")
        }

        RecordingEncodeResult.Success(
            canonicalMimeType = canonicalMime,
            base64Data = base64,
            fileSizeBytes = bytes.size.toLong()
        )
    }

    companion object {
        // 10 MB raw audio (~13.3 MB Base64 JSON payload)
        const val DEFAULT_MAX_AUDIO_BYTES = 10L * 1024L * 1024L

        fun detectSupportedWebhookMime(
            headerBytes: ByteArray,
            reportedMimeType: String?,
            filePath: String?
        ): String? {
            if (isValidWavHeader(headerBytes)) {
                return "audio/wav"
            }
            if (isValidM4aHeader(headerBytes)) {
                return "audio/mp4"
            }

            // Reject if bytes clearly do not match either M4A or WAV containers
            val mime = reportedMimeType?.trim()?.lowercase().orEmpty()
            val ext = filePath?.substringAfterLast('.', "")?.trim()?.lowercase().orEmpty()
            if (mime in setOf("audio/wav", "audio/x-wav", "audio/wave") || ext == "wav") {
                return null
            }
            if (mime in setOf("audio/mp4", "audio/x-m4a", "audio/m4a") || ext == "m4a") {
                return null
            }
            return null
        }

        fun isValidWavHeader(bytes: ByteArray): Boolean {
            if (bytes.size < 12) return false
            return bytes[0] == 'R'.code.toByte() &&
                bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() &&
                bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() &&
                bytes[9] == 'A'.code.toByte() &&
                bytes[10] == 'V'.code.toByte() &&
                bytes[11] == 'E'.code.toByte()
        }

        fun isValidM4aHeader(bytes: ByteArray): Boolean {
            if (bytes.size < 12) return false
            return bytes[4] == 'f'.code.toByte() &&
                bytes[5] == 't'.code.toByte() &&
                bytes[6] == 'y'.code.toByte() &&
                bytes[7] == 'p'.code.toByte()
        }
    }
}
