package com.mobile.call.tracking.recording

import android.content.Context
import android.media.MediaMetadataRetriever
import android.util.Log
import com.mobile.call.tracking.core.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

data class CopiedRecordingFile(
    val filePath: String,
    val fileSize: Long,
    val durationSeconds: Long
)

data class RecordingStorageStats(
    val fileCount: Int,
    val totalBytes: Long,
    val directoryPath: String
)

/**
 * Storage contract for app-private recording files, allowing clean unit testing.
 */
interface RecordingFileStorage {
    suspend fun copyStreamToPrivateStorage(
        inputStream: InputStream,
        callEventId: String,
        recordingId: String,
        mimeType: String,
        maxBytes: Long = RecordingFileRules.MAX_IMPORT_SIZE_BYTES
    ): CopiedRecordingFile

    suspend fun deleteRecordingFile(filePath: String): Boolean

    suspend fun getStorageStats(): RecordingStorageStats
}

/**
 * Manages application-private storage for call recordings, including
 * audio file validation, safe filename generation, streaming copies,
 * duration extraction, and safe deletion.
 */
@Singleton
class RecordingFileManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : RecordingFileStorage {
    private val recordingsDir: File
        get() = File(context.filesDir, RECORDINGS_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }

    override suspend fun copyStreamToPrivateStorage(
        inputStream: InputStream,
        callEventId: String,
        recordingId: String,
        mimeType: String,
        maxBytes: Long
    ): CopiedRecordingFile = withContext(ioDispatcher) {
        val dir = recordingsDir
        val fileName = RecordingFileRules.buildSafeFileName(
            callEventId = callEventId,
            recordingId = recordingId,
            mimeType = mimeType
        )
        val destination = File(dir, fileName)
        var bytesCopied = 0L

        try {
            FileOutputStream(destination).use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = inputStream.read(buffer)
                    if (read == -1) break
                    bytesCopied += read
                    if (bytesCopied > maxBytes) {
                        throw IOException("Audio file exceeds maximum allowed size (${maxBytes / (1024 * 1024)} MB).")
                    }
                    output.write(buffer, 0, read)
                }
                output.flush()
            }

            if (bytesCopied <= 0L) {
                destination.delete()
                throw IOException("Selected audio file is empty.")
            }

            val durationSeconds = extractDurationSeconds(destination)
            CopiedRecordingFile(
                filePath = destination.absolutePath,
                fileSize = bytesCopied,
                durationSeconds = durationSeconds
            )
        } catch (e: Exception) {
            if (destination.exists()) {
                destination.delete()
            }
            throw e
        }
    }

    override suspend fun deleteRecordingFile(filePath: String): Boolean = withContext(ioDispatcher) {
        val trimmed = filePath.trim()
        if (trimmed.isEmpty()) return@withContext false

        val target = File(trimmed)
        if (!target.exists()) return@withContext false

        val baseCanonical = recordingsDir.canonicalFile
        val targetCanonical = target.canonicalFile
        if (targetCanonical.parentFile != baseCanonical) {
            Log.w(TAG, "Refused to delete file outside app-private recordings directory: $trimmed")
            return@withContext false
        }
        targetCanonical.delete()
    }

    override suspend fun getStorageStats(): RecordingStorageStats = withContext(ioDispatcher) {
        val dir = recordingsDir
        val files = dir.listFiles()?.filter { it.isFile }.orEmpty()
        RecordingStorageStats(
            fileCount = files.size,
            totalBytes = files.sumOf { it.length().coerceAtLeast(0L) },
            directoryPath = dir.absolutePath
        )
    }

    private fun extractDurationSeconds(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val durationMs = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION
            )?.toLongOrNull() ?: 0L
            (durationMs / 1_000L).coerceAtLeast(0L)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read audio duration metadata for ${file.name}", e)
            0L
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
                // Ignore release errors
            }
        }
    }

    private companion object {
        const val TAG = "RecordingFileManager"
        const val RECORDINGS_DIR_NAME = "recordings"
        const val MAX_RECORDING_BYTES = 100L * 1024L * 1024L // 100 MB
    }
}

/**
 * Pure validation and filename utilities for recording imports.
 */
object RecordingFileRules {

    const val MAX_IMPORT_SIZE_BYTES = 100L * 1024L * 1024L

    private val SUPPORTED_EXTENSIONS = setOf(
        "mp3", "m4a", "aac", "amr", "awb", "ogg", "oga", "opus", "wav", "3gp", "3gpp", "flac", "webm"
    )

    private val EXTENSION_BY_MIME = mapOf(
        "audio/mpeg" to "mp3",
        "audio/mp3" to "mp3",
        "audio/mp4" to "m4a",
        "audio/x-m4a" to "m4a",
        "audio/m4a" to "m4a",
        "audio/aac" to "aac",
        "audio/amr" to "amr",
        "audio/amr-wb" to "awb",
        "audio/ogg" to "ogg",
        "audio/opus" to "opus",
        "audio/wav" to "wav",
        "audio/x-wav" to "wav",
        "audio/3gpp" to "3gp",
        "audio/flac" to "flac",
        "audio/webm" to "webm"
    )

    fun isSupportedAudioType(mimeType: String?, displayName: String?): Boolean {
        val normalizedMime = mimeType?.trim()?.lowercase()
        if (normalizedMime != null && normalizedMime.startsWith("audio/")) {
            return true
        }
        val extension = displayName?.substringAfterLast('.', "")?.trim()?.lowercase()
        return extension != null && extension in SUPPORTED_EXTENSIONS
    }

    fun resolveMimeType(mimeType: String?, displayName: String?): String {
        val normalized = mimeType?.trim()?.lowercase()
        if (!normalized.isNullOrEmpty() && normalized.startsWith("audio/")) {
            return normalized
        }
        val ext = displayName?.substringAfterLast('.', "")?.trim()?.lowercase()
        return when (ext) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "aac" -> "audio/aac"
            "amr" -> "audio/amr"
            "awb" -> "audio/amr-wb"
            "ogg", "oga" -> "audio/ogg"
            "opus" -> "audio/opus"
            "wav" -> "audio/wav"
            "3gp", "3gpp" -> "audio/3gpp"
            "flac" -> "audio/flac"
            "webm" -> "audio/webm"
            else -> "audio/mpeg"
        }
    }

    fun buildSafeFileName(
        callEventId: String,
        recordingId: String,
        mimeType: String
    ): String {
        val safeCall = callEventId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24).ifEmpty { "call" }
        val safeRec = recordingId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(36).ifEmpty { "rec" }
        val ext = EXTENSION_BY_MIME[mimeType.lowercase()] ?: "m4a"
        return "rec_${safeCall}_${safeRec}.$ext"
    }
}
