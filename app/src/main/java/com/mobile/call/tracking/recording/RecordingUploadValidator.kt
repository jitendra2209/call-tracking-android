package com.mobile.call.tracking.recording

import com.mobile.call.tracking.core.di.IoDispatcher
import com.mobile.call.tracking.domain.model.Recording
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

sealed interface RecordingUploadValidationResult {
    data class Valid(
        val file: File,
        val canonicalMimeType: String,
        val fileSizeBytes: Long
    ) : RecordingUploadValidationResult

    data class MissingOrInaccessible(val reason: String) : RecordingUploadValidationResult
    data class UnsupportedFormat(val reason: String) : RecordingUploadValidationResult
    data class Oversized(val reason: String) : RecordingUploadValidationResult
}

/**
 * Validates app-private recording files before multipart upload without
 * loading file bytes into memory or encoding to Base64.
 */
@Singleton
class RecordingUploadValidator @Inject constructor(
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    suspend fun validate(
        recording: Recording,
        maxAudioBytes: Long = RecordingFileRules.MAX_IMPORT_SIZE_BYTES
    ): RecordingUploadValidationResult = withContext(ioDispatcher) {
        val path = recording.filePath.trim()
        if (path.isEmpty() || path.startsWith("content://", ignoreCase = true)) {
            return@withContext RecordingUploadValidationResult.MissingOrInaccessible(
                "Recording must reside in accessible app-private storage before upload."
            )
        }

        val file = File(path)
        if (!file.exists() || !file.isFile || !file.canRead()) {
            return@withContext RecordingUploadValidationResult.MissingOrInaccessible(
                "Recording file does not exist or cannot be read."
            )
        }

        val size = file.length()
        if (size <= 0L) {
            return@withContext RecordingUploadValidationResult.MissingOrInaccessible(
                "Recording file is empty."
            )
        }
        if (size > maxAudioBytes) {
            val maxMb = (maxAudioBytes / (1024L * 1024L)).coerceAtLeast(1L)
            return@withContext RecordingUploadValidationResult.Oversized(
                "Recording exceeds maximum upload size ($maxMb MB)."
            )
        }

        if (!RecordingFileRules.isSupportedAudioType(recording.mimeType, path)) {
            return@withContext RecordingUploadValidationResult.UnsupportedFormat(
                "Unsupported audio recording format for upload."
            )
        }

        val resolvedMime = normalizeUploadMimeType(
            RecordingFileRules.resolveMimeType(recording.mimeType, path)
        )

        RecordingUploadValidationResult.Valid(
            file = file,
            canonicalMimeType = resolvedMime,
            fileSizeBytes = size
        )
    }

    companion object {
        fun normalizeUploadMimeType(mimeType: String): String =
            when (RecordingFileRules.stripMimeParameters(mimeType)) {
                "audio/x-m4a", "audio/m4a", "audio/mp4a-latm" -> "audio/mp4"
                "audio/x-wav", "audio/wave", "audio/vnd.wave" -> "audio/wav"
                "audio/mp3", "audio/x-mp3", "audio/mpeg3", "audio/x-mpeg-3" -> "audio/mpeg"
                "audio/x-aac", "audio/aac-adts", "audio/x-hx-aac-adts" -> "audio/aac"
                "audio/amr-nb" -> "audio/amr"
                "video/3gpp", "audio/3gp", "audio/3ga" -> "audio/3gpp"
                "video/3gpp2" -> "audio/3gpp2"
                "application/ogg", "application/x-ogg", "audio/vorbis" -> "audio/ogg"
                "audio/x-flac" -> "audio/flac"
                "video/webm" -> "audio/webm"
                "audio/x-speex" -> "audio/speex"
                "audio/x-aiff" -> "audio/aiff"
                else -> RecordingFileRules.stripMimeParameters(mimeType)
            }
    }
}
