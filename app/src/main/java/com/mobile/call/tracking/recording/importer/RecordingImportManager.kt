package com.mobile.call.tracking.recording.importer

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import com.mobile.call.tracking.core.di.IoDispatcher
import com.mobile.call.tracking.domain.model.Recording
import com.mobile.call.tracking.domain.model.RecordingSource
import com.mobile.call.tracking.domain.repository.CallLogRepository
import com.mobile.call.tracking.recording.RecordingCallMatcher
import com.mobile.call.tracking.recording.RecordingFileRules
import com.mobile.call.tracking.recording.RecordingFileStorage
import com.mobile.call.tracking.recording.RecordingManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Outcome of importing a user-selected audio file via Android Storage Access Framework.
 */
sealed interface RecordingImportResult {
    data class Success(
        val recording: Recording,
        val originalDisplayName: String?
    ) : RecordingImportResult

    data class InvalidFile(val reason: String) : RecordingImportResult
    data class CallNotFound(val callEventId: String) : RecordingImportResult
    data object PermissionDenied : RecordingImportResult
    data object FileNotFound : RecordingImportResult
    data class Error(val message: String) : RecordingImportResult
}

/**
 * Outcome of receiving an audio file via Android Share sheet (`ACTION_SEND`).
 */
sealed interface SharedImportOutcome {
    data class Attached(
        val recording: Recording,
        val callEventId: String,
        val originalDisplayName: String?
    ) : SharedImportOutcome

    data class NeedsCallSelection(
        val pendingRecording: Recording,
        val originalDisplayName: String?
    ) : SharedImportOutcome

    data class InvalidFile(val reason: String) : SharedImportOutcome
    data object PermissionDenied : SharedImportOutcome
    data object FileNotFound : SharedImportOutcome
    data class Error(val message: String) : SharedImportOutcome
}

private data class DocumentMetadata(
    val displayName: String?,
    val sizeBytes: Long?,
    val lastModifiedMillis: Long
)

private sealed interface CopiedUriOutcome {
    data class Success(
        val recording: Recording,
        val metadata: DocumentMetadata
    ) : CopiedUriOutcome

    data class InvalidFile(val reason: String) : CopiedUriOutcome
    data object PermissionDenied : CopiedUriOutcome
    data object FileNotFound : CopiedUriOutcome
    data class Error(val message: String) : CopiedUriOutcome
}

/**
 * Handles user-authorized audio recording import via Android Storage Access Framework
 * (`ACTION_OPEN_DOCUMENT`) and Android Share sheet (`ACTION_SEND`), copying validated
 * audio files into application-private storage and linking them to a call record.
 */
@Singleton
class RecordingImportManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val callLogRepository: CallLogRepository,
    private val fileManager: RecordingFileStorage,
    private val recordingManager: RecordingManager,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    suspend fun importFromDocumentUri(
        documentUri: Uri,
        callEventId: String
    ): RecordingImportResult = withContext(ioDispatcher) {
        if (callEventId.isBlank() || callLogRepository.getCallByEventId(callEventId) == null) {
            return@withContext RecordingImportResult.CallNotFound(callEventId)
        }

        when (
            val copyOutcome = copyValidatedAudioUri(
                uri = documentUri,
                callEventIdPrefix = callEventId,
                sourcePrefix = "saf_doc"
            )
        ) {
            is CopiedUriOutcome.Success -> {
                val recording = copyOutcome.recording.copy(callEventId = callEventId)
                val attached = recordingManager.attachImportedRecording(recording)
                if (!attached) {
                    fileManager.deleteRecordingFile(recording.filePath)
                    return@withContext RecordingImportResult.CallNotFound(callEventId)
                }
                RecordingImportResult.Success(
                    recording = recording,
                    originalDisplayName = copyOutcome.metadata.displayName
                )
            }

            is CopiedUriOutcome.InvalidFile -> RecordingImportResult.InvalidFile(copyOutcome.reason)
            CopiedUriOutcome.PermissionDenied -> RecordingImportResult.PermissionDenied
            CopiedUriOutcome.FileNotFound -> RecordingImportResult.FileNotFound
            is CopiedUriOutcome.Error -> RecordingImportResult.Error(copyOutcome.message)
        }
    }

    suspend fun prepareSharedImport(sharedUri: Uri): SharedImportOutcome = withContext(ioDispatcher) {
        when (
            val copyOutcome = copyValidatedAudioUri(
                uri = sharedUri,
                callEventIdPrefix = "shared",
                sourcePrefix = "shared_doc"
            )
        ) {
            is CopiedUriOutcome.Success -> {
                val recording = copyOutcome.recording
                val calls = callLogRepository.getAllCalls()
                val matchedCallEventId = RecordingCallMatcher.findMatchingCallEventId(
                    recordingTimestampMillis = copyOutcome.metadata.lastModifiedMillis,
                    recordingDurationSeconds = recording.durationSeconds,
                    displayName = copyOutcome.metadata.displayName,
                    calls = calls
                )

                if (matchedCallEventId != null) {
                    val linked = recording.copy(callEventId = matchedCallEventId)
                    if (recordingManager.attachImportedRecording(linked)) {
                        return@withContext SharedImportOutcome.Attached(
                            recording = linked,
                            callEventId = matchedCallEventId,
                            originalDisplayName = copyOutcome.metadata.displayName
                        )
                    }
                }

                SharedImportOutcome.NeedsCallSelection(
                    pendingRecording = recording,
                    originalDisplayName = copyOutcome.metadata.displayName
                )
            }

            is CopiedUriOutcome.InvalidFile -> SharedImportOutcome.InvalidFile(copyOutcome.reason)
            CopiedUriOutcome.PermissionDenied -> SharedImportOutcome.PermissionDenied
            CopiedUriOutcome.FileNotFound -> SharedImportOutcome.FileNotFound
            is CopiedUriOutcome.Error -> SharedImportOutcome.Error(copyOutcome.message)
        }
    }

    suspend fun finalizePendingImport(
        pendingRecording: Recording,
        callEventId: String
    ): Boolean = withContext(ioDispatcher) {
        val linked = pendingRecording.copy(callEventId = callEventId)
        val attached = recordingManager.attachImportedRecording(linked)
        if (!attached) {
            fileManager.deleteRecordingFile(pendingRecording.filePath)
        }
        attached
    }

    suspend fun cancelPendingImport(pendingRecording: Recording) {
        fileManager.deleteRecordingFile(pendingRecording.filePath)
    }

    private suspend fun copyValidatedAudioUri(
        uri: Uri,
        callEventIdPrefix: String,
        sourcePrefix: String
    ): CopiedUriOutcome {
        val metadata = readDocumentMetadata(uri)
            ?: return CopiedUriOutcome.PermissionDenied

        val reportedMimeType = try {
            context.contentResolver.getType(uri)
        } catch (e: SecurityException) {
            Log.w(TAG, "Permission denied reading MIME type for $uri", e)
            return CopiedUriOutcome.PermissionDenied
        }

        if (!RecordingFileRules.isSupportedAudioType(reportedMimeType, metadata.displayName)) {
            return CopiedUriOutcome.InvalidFile(
                "Selected file is not a supported audio recording."
            )
        }

        val reportedSize = metadata.sizeBytes
        if (reportedSize != null && reportedSize == 0L) {
            return CopiedUriOutcome.InvalidFile("Selected audio file is empty.")
        }
        if (reportedSize != null && reportedSize > RecordingFileRules.MAX_IMPORT_SIZE_BYTES) {
            return CopiedUriOutcome.InvalidFile(
                "Selected audio file exceeds the 100 MB limit."
            )
        }

        val resolvedMimeType = RecordingFileRules.resolveMimeType(reportedMimeType, metadata.displayName)
        val recordingId = UUID.randomUUID().toString()
        var copiedFilePath: String? = null

        return try {
            val copied = context.contentResolver.openInputStream(uri)?.use { stream ->
                fileManager.copyStreamToPrivateStorage(
                    inputStream = stream,
                    callEventId = callEventIdPrefix,
                    recordingId = recordingId,
                    mimeType = resolvedMimeType
                )
            } ?: return CopiedUriOutcome.FileNotFound

            copiedFilePath = copied.filePath
            val recording = Recording(
                recordingId = recordingId,
                callEventId = null,
                filePath = copied.filePath,
                fileSize = copied.fileSize,
                mimeType = resolvedMimeType,
                durationSeconds = copied.durationSeconds,
                recordingSource = RecordingSource.USER_IMPORT,
                displayName = metadata.displayName,
                sourceIdentifier = "$sourcePrefix:$uri",
                createdAt = System.currentTimeMillis()
            )
            CopiedUriOutcome.Success(recording = recording, metadata = metadata)
        } catch (e: SecurityException) {
            copiedFilePath?.let { fileManager.deleteRecordingFile(it) }
            Log.w(TAG, "Permission revoked while importing recording $uri", e)
            CopiedUriOutcome.PermissionDenied
        } catch (e: FileNotFoundException) {
            copiedFilePath?.let { fileManager.deleteRecordingFile(it) }
            Log.w(TAG, "Selected recording file not found: $uri", e)
            CopiedUriOutcome.FileNotFound
        } catch (e: Exception) {
            copiedFilePath?.let { fileManager.deleteRecordingFile(it) }
            Log.e(TAG, "Failed to import recording from $uri", e)
            CopiedUriOutcome.Error(e.message ?: "Unable to import the selected audio file.")
        }
    }

    private fun readDocumentMetadata(uri: Uri): DocumentMetadata? =
        try {
            var displayName: String? = null
            var sizeBytes: Long? = null
            var lastModified = 0L
            context.contentResolver.query(
                uri,
                arrayOf(
                    OpenableColumns.DISPLAY_NAME,
                    OpenableColumns.SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
                ),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    val modifiedIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                    if (modifiedIdx >= 0 && !cursor.isNull(modifiedIdx)) {
                        lastModified = cursor.getLong(modifiedIdx).coerceAtLeast(0L)
                    }
                }
            }
            DocumentMetadata(
                displayName = displayName,
                sizeBytes = sizeBytes,
                lastModifiedMillis = lastModified
            )
        } catch (e: SecurityException) {
            Log.w(TAG, "Permission denied querying metadata for $uri", e)
            null
        } catch (e: Exception) {
            Log.w(TAG, "Unable to query document metadata for $uri", e)
            DocumentMetadata(displayName = null, sizeBytes = null, lastModifiedMillis = 0L)
        }

    private companion object {
        const val TAG = "RecordingImportManager"
    }
}
