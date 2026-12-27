package com.mobile.call.tracking.recording

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import com.mobile.call.tracking.core.di.IoDispatcher
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.Recording
import com.mobile.call.tracking.domain.model.RecordingSource
import com.mobile.call.tracking.domain.model.RecordingStatus
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.domain.repository.CallLogRepository
import com.mobile.call.tracking.domain.repository.RecordingRepository
import com.mobile.call.tracking.tracking.SyncStatusStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

sealed interface RecordingDiscoveryResult {
    data class Success(
        val importedMatchedCount: Int,
        val importedUnassignedCount: Int,
        val skippedDuplicateCount: Int,
        val totalScannedCount: Int,
        val syncedAtMillis: Long
    ) : RecordingDiscoveryResult

    data class AccessUnavailable(val reason: String) : RecordingDiscoveryResult
    data class Error(val message: String) : RecordingDiscoveryResult
}

private data class DiscoveredAudioCandidate(
    val uri: Uri,
    val sourceIdentifier: String,
    val displayName: String?,
    val mimeType: String,
    val sizeBytes: Long,
    val durationSeconds: Long,
    val modifiedAtMillis: Long
)

fun interface CallRecordingAutoImporter {
    suspend fun autoImportMatchedRecordingsAfterCall(): RecordingDiscoveryResult
}

/**
 * Discovers existing audio recordings saved by the device's dialer using
 * supported Android APIs: [MediaStore.Audio.Media] (when audio media permission
 * is granted) and/or a user-authorized Storage Access Framework folder
 * (`ACTION_OPEN_DOCUMENT_TREE`).
 */
@Singleton
class RecordingDiscoveryManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val callLogRepository: CallLogRepository,
    private val appSettingsRepository: AppSettingsRepository,
    private val recordingRepository: RecordingRepository,
    private val recordingFileStorage: RecordingFileStorage,
    private val recordingManager: RecordingManager,
    private val syncStatusStore: SyncStatusStore,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : CallRecordingAutoImporter {
    private val scanMutex = Mutex()

    fun requiredAudioPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    fun hasMediaAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            requiredAudioPermission()
        ) == PackageManager.PERMISSION_GRANTED

    fun hasAuthorizedFolder(): Boolean {
        val uriString = syncStatusStore.authorizedRecordingTreeUri.value ?: return false
        val uri = Uri.parse(uriString)
        return context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }
    }

    fun authorizeRecordingFolder(treeUri: Uri): Boolean =
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            syncStatusStore.setAuthorizedRecordingTreeUri(treeUri.toString())
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "Unable to persist folder permission for $treeUri", e)
            false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to authorize folder $treeUri", e)
            false
        }

    fun clearAuthorizedRecordingFolder() {
        val uriString = syncStatusStore.authorizedRecordingTreeUri.value
        if (!uriString.isNullOrBlank()) {
            try {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(uriString),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
                // Ignore if already revoked
            }
        }
        syncStatusStore.setAuthorizedRecordingTreeUri(null)
    }

    suspend fun scanAndImportRecordings(): RecordingDiscoveryResult = scanMutex.withLock {
        withContext(ioDispatcher) {
            val canQueryMediaStore = hasMediaAudioPermission()
            val authorizedTreeUri = syncStatusStore.authorizedRecordingTreeUri.value
                ?.takeIf { hasAuthorizedFolder() }
                ?.let(Uri::parse)

            if (!canQueryMediaStore && authorizedTreeUri == null) {
                return@withContext RecordingDiscoveryResult.AccessUnavailable(
                    "Grant audio media permission or select your dialer's recording folder first."
                )
            }

            try {
                val candidates = collectCandidates(canQueryMediaStore, authorizedTreeUri)
                val settings = appSettingsRepository.getSettings()

                val existingCalls: List<CallLog> = callLogRepository.getAllCalls()
                val availableCalls = existingCalls.filter { call ->
                    (call.callType == CallType.INCOMING || call.callType == CallType.OUTGOING) &&
                        call.durationSeconds > 0L &&
                        call.recordingStatus == RecordingStatus.NONE &&
                        settings.selectedSim.matchesSimSlot(call.simSlot) &&
                        recordingRepository.getRecordingsForCall(call.eventId).isEmpty()
                }.toMutableList()

                var matchedCount = 0
                var unassignedCount = 0
                var duplicateCount = 0

                for (candidate in candidates) {
                    if (recordingRepository.existsBySourceIdentifier(candidate.sourceIdentifier)) {
                        duplicateCount++
                        continue
                    }

                    val imported = importCandidate(candidate, availableCalls)
                    if (imported != null) {
                        val matchedId = imported.callEventId
                        if (matchedId != null) {
                            availableCalls.removeAll { it.eventId == matchedId }
                            matchedCount++
                        } else {
                            unassignedCount++
                        }
                    }
                }

                val syncedAt = System.currentTimeMillis()
                syncStatusStore.recordSuccessfulRecordingScan(syncedAt)

                RecordingDiscoveryResult.Success(
                    importedMatchedCount = matchedCount,
                    importedUnassignedCount = unassignedCount,
                    skippedDuplicateCount = duplicateCount,
                    totalScannedCount = candidates.size,
                    syncedAtMillis = syncedAt
                )
            } catch (e: SecurityException) {
                Log.w(TAG, "Storage access denied during recording scan", e)
                RecordingDiscoveryResult.AccessUnavailable(
                    "Storage access was denied. Re-grant audio permission or re-select the recording folder."
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to scan device recordings", e)
                RecordingDiscoveryResult.Error(e.message ?: "Unable to scan device recordings.")
            }
        }
    }

    /**
     * Strictly discovers recent OEM dialer recordings right after call reconciliation.
     * Refuses to guess: skips files that do not match an unambiguous recent answered
     * call with >0s duration or when the matched call already owns a recording.
     */
    override suspend fun autoImportMatchedRecordingsAfterCall(): RecordingDiscoveryResult = scanMutex.withLock {
        withContext(ioDispatcher) {
            val canQueryMediaStore = hasMediaAudioPermission()
            val authorizedTreeUri = syncStatusStore.authorizedRecordingTreeUri.value
                ?.takeIf { hasAuthorizedFolder() }
                ?.let(Uri::parse)

            if (!canQueryMediaStore && authorizedTreeUri == null) {
                return@withContext RecordingDiscoveryResult.AccessUnavailable(
                    "Audio media permission or authorized folder unavailable."
                )
            }

            try {
                val now = System.currentTimeMillis()
                val recentWindowStart = now - AUTO_IMPORT_LOOKBACK_MS
                val settings = appSettingsRepository.getSettings()
                val allCalls = callLogRepository.getAllCalls()
                val recentCalls = allCalls.filter { it.callTimestamp >= recentWindowStart }
                val eligibleCalls = recentCalls.filter { call ->
                    (call.callType == CallType.INCOMING || call.callType == CallType.OUTGOING) &&
                        call.durationSeconds > 0L &&
                        call.recordingStatus == RecordingStatus.NONE &&
                        settings.selectedSim.matchesSimSlot(call.simSlot) &&
                        recordingRepository.getRecordingsForCall(call.eventId).isEmpty()
                }.toMutableList()

                if (eligibleCalls.isEmpty()) {
                    return@withContext RecordingDiscoveryResult.Success(0, 0, 0, 0, now)
                }

                val candidates = collectCandidates(canQueryMediaStore, authorizedTreeUri)
                    .filter { candidate ->
                        candidate.modifiedAtMillis <= 0L || candidate.modifiedAtMillis >= recentWindowStart
                    }

                var matchedCount = 0
                var duplicateCount = 0

                for (candidate in candidates) {
                    if (eligibleCalls.isEmpty()) break
                    if (recordingRepository.existsBySourceIdentifier(candidate.sourceIdentifier)) {
                        duplicateCount++
                        continue
                    }
                    val imported = importStrictlyMatchedCandidate(candidate, eligibleCalls)
                    if (imported != null) {
                        eligibleCalls.removeAll { it.eventId == imported.callEventId }
                        matchedCount++
                    }
                }

                val syncedAt = System.currentTimeMillis()
                if (matchedCount > 0) {
                    syncStatusStore.recordSuccessfulRecordingScan(syncedAt)
                }

                RecordingDiscoveryResult.Success(
                    importedMatchedCount = matchedCount,
                    importedUnassignedCount = 0,
                    skippedDuplicateCount = duplicateCount,
                    totalScannedCount = candidates.size,
                    syncedAtMillis = syncedAt
                )
            } catch (e: SecurityException) {
                Log.w(TAG, "Storage access denied during auto recording import", e)
                RecordingDiscoveryResult.AccessUnavailable("Storage access was denied.")
            } catch (e: Exception) {
                Log.e(TAG, "Failed auto recording import after call", e)
                RecordingDiscoveryResult.Error(e.message ?: "Unable to auto-import recordings.")
            }
        }
    }

    private fun collectCandidates(
        canQueryMediaStore: Boolean,
        authorizedTreeUri: Uri?
    ): List<DiscoveredAudioCandidate> {
        val candidates = linkedMapOf<String, DiscoveredAudioCandidate>()
        if (canQueryMediaStore) {
            queryMediaStoreCandidates().forEach { candidate ->
                candidates[candidate.sourceIdentifier] = candidate
            }
        }
        if (authorizedTreeUri != null) {
            queryTreeCandidates(authorizedTreeUri).forEach { candidate ->
                candidates[candidate.sourceIdentifier] = candidate
            }
        }
        return candidates.values.toList()
    }

    private suspend fun importStrictlyMatchedCandidate(
        candidate: DiscoveredAudioCandidate,
        recentCalls: List<CallLog>
    ): Recording? {
        // Pre-copy strict eligibility check so non-matching files are never copied.
        val preMatchEventId = RecordingCallMatcher.findMatchingCallEventId(
            recordingTimestampMillis = candidate.modifiedAtMillis,
            recordingDurationSeconds = candidate.durationSeconds,
            displayName = candidate.displayName,
            calls = recentCalls,
            requireMeasuredDurationForTimestampOnly = false
        ) ?: return null

        val targetCall = recentCalls.firstOrNull { it.eventId == preMatchEventId } ?: return null
        if (targetCall.callType != CallType.INCOMING && targetCall.callType != CallType.OUTGOING) {
            return null
        }
        if (targetCall.durationSeconds <= 0L) return null
        if (targetCall.recordingStatus != RecordingStatus.NONE) return null
        if (recordingRepository.getRecordingsForCall(preMatchEventId).isNotEmpty()) return null

        val recordingId = UUID.randomUUID().toString()
        var copiedFilePath: String? = null
        return try {
            val copied = context.contentResolver.openInputStream(candidate.uri)?.use { stream ->
                recordingFileStorage.copyStreamToPrivateStorage(
                    inputStream = stream,
                    callEventId = preMatchEventId,
                    recordingId = recordingId,
                    mimeType = candidate.mimeType
                )
            } ?: return null

            copiedFilePath = copied.filePath
            val effectiveDuration = if (copied.durationSeconds > 0L) {
                copied.durationSeconds
            } else {
                candidate.durationSeconds
            }

            // Re-verify exact unambiguous match after measuring real audio duration.
            val verifiedEventId = RecordingCallMatcher.findMatchingCallEventId(
                recordingTimestampMillis = candidate.modifiedAtMillis,
                recordingDurationSeconds = effectiveDuration,
                displayName = candidate.displayName,
                calls = recentCalls,
                requireMeasuredDurationForTimestampOnly = true
            )
            if (verifiedEventId != preMatchEventId || effectiveDuration <= 0L) {
                recordingFileStorage.deleteRecordingFile(copied.filePath)
                return null
            }

            val recording = Recording(
                recordingId = recordingId,
                callEventId = verifiedEventId,
                filePath = copied.filePath,
                fileSize = copied.fileSize,
                mimeType = candidate.mimeType,
                durationSeconds = effectiveDuration,
                recordingSource = RecordingSource.DEVICE_OEM,
                displayName = candidate.displayName,
                sourceIdentifier = candidate.sourceIdentifier,
                createdAt = candidate.modifiedAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
            )

            val saved = recordingManager.saveDiscoveredRecording(recording)
            if (!saved) {
                recordingFileStorage.deleteRecordingFile(copied.filePath)
                return null
            }
            recording
        } catch (e: Exception) {
            copiedFilePath?.let { recordingFileStorage.deleteRecordingFile(it) }
            Log.w(TAG, "Skipping invalid auto-import candidate ${candidate.uri}", e)
            null
        }
    }

    private suspend fun importCandidate(
        candidate: DiscoveredAudioCandidate,
        calls: List<CallLog>
    ): Recording? {
        val recordingId = UUID.randomUUID().toString()
        var copiedFilePath: String? = null
        return try {
            val copied = context.contentResolver.openInputStream(candidate.uri)?.use { stream ->
                recordingFileStorage.copyStreamToPrivateStorage(
                    inputStream = stream,
                    callEventId = "scan",
                    recordingId = recordingId,
                    mimeType = candidate.mimeType
                )
            } ?: return null

            copiedFilePath = copied.filePath
            val effectiveDuration = if (copied.durationSeconds > 0L) {
                copied.durationSeconds
            } else {
                candidate.durationSeconds
            }

            val matchedCallEventId = RecordingCallMatcher.findMatchingCallEventId(
                recordingTimestampMillis = candidate.modifiedAtMillis,
                recordingDurationSeconds = effectiveDuration,
                displayName = candidate.displayName,
                calls = calls
            )

            val recording = Recording(
                recordingId = recordingId,
                callEventId = matchedCallEventId,
                filePath = copied.filePath,
                fileSize = copied.fileSize,
                mimeType = candidate.mimeType,
                durationSeconds = effectiveDuration,
                recordingSource = RecordingSource.DEVICE_OEM,
                displayName = candidate.displayName,
                sourceIdentifier = candidate.sourceIdentifier,
                createdAt = candidate.modifiedAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
            )

            val saved = recordingManager.saveDiscoveredRecording(recording)
            if (!saved) {
                recordingFileStorage.deleteRecordingFile(copied.filePath)
                return null
            }
            recording
        } catch (e: Exception) {
            copiedFilePath?.let { recordingFileStorage.deleteRecordingFile(it) }
            Log.w(TAG, "Skipping inaccessible or invalid recording ${candidate.uri}", e)
            null
        }
    }

    private fun queryMediaStoreCandidates(): List<DiscoveredAudioCandidate> {
        val results = mutableListOf<DiscoveredAudioCandidate>()
        val projection = buildMediaStoreProjection()

        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            "${MediaStore.Audio.Media.DATE_MODIFIED} DESC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
            val nameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
            val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
            val durationCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
            val modifiedCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
            val addedCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)
            val pathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
            } else {
                @Suppress("DEPRECATION")
                cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
            }
            val isRecCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                cursor.getColumnIndex(MediaStore.Audio.AudioColumns.IS_RECORDING)
            } else {
                -1
            }

            while (cursor.moveToNext() && results.size < MAX_SCAN_RESULTS) {
                if (idCol < 0) continue
                val id = cursor.getLong(idCol)
                val displayName = if (nameCol >= 0) cursor.getString(nameCol) else null
                val rawMime = if (mimeCol >= 0) cursor.getString(mimeCol) else null
                val sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                val durationMs = if (durationCol >= 0) cursor.getLong(durationCol) else 0L
                val dateModifiedSec = if (modifiedCol >= 0) cursor.getLong(modifiedCol) else 0L
                val dateAddedSec = if (addedCol >= 0) cursor.getLong(addedCol) else 0L
                val pathValue = if (pathCol >= 0) cursor.getString(pathCol) else null
                val isSystemRecording = isRecCol >= 0 && cursor.getInt(isRecCol) != 0

                if (sizeBytes <= 0L || sizeBytes > RecordingFileRules.MAX_IMPORT_SIZE_BYTES) continue
                if (!RecordingFileRules.isSupportedAudioType(rawMime, displayName)) continue
                if (!RecordingPathFilter.isLikelyCallRecording(pathValue, displayName, isSystemRecording)) {
                    continue
                }

                val contentUri = ContentUris.withAppendedId(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    id
                )
                val timestampSec = if (dateModifiedSec > 0L) dateModifiedSec else dateAddedSec
                results.add(
                    DiscoveredAudioCandidate(
                        uri = contentUri,
                        sourceIdentifier = "mediastore:$contentUri",
                        displayName = displayName,
                        mimeType = RecordingFileRules.resolveMimeType(rawMime, displayName),
                        sizeBytes = sizeBytes,
                        durationSeconds = (durationMs / 1_000L).coerceAtLeast(0L),
                        modifiedAtMillis = (timestampSec * 1_000L).coerceAtLeast(0L)
                    )
                )
            }
        }
        return results
    }

    private fun buildMediaStoreProjection(): Array<String> {
        val cols = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.DATE_ADDED
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cols.add(MediaStore.Audio.Media.RELATIVE_PATH)
        } else {
            @Suppress("DEPRECATION")
            cols.add(MediaStore.Audio.Media.DATA)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            cols.add(MediaStore.Audio.AudioColumns.IS_RECORDING)
        }
        return cols.toTypedArray()
    }

    private fun queryTreeCandidates(treeUri: Uri): List<DiscoveredAudioCandidate> {
        val results = mutableListOf<DiscoveredAudioCandidate>()
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        collectTreeDocuments(treeUri, rootDocId, depth = 0, results = results)
        return results
    }

    private fun collectTreeDocuments(
        treeUri: Uri,
        parentDocId: String,
        depth: Int,
        results: MutableList<DiscoveredAudioCandidate>
    ) {
        if (depth > MAX_TREE_DEPTH || results.size >= MAX_SCAN_RESULTS) return

        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modifiedCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

            while (cursor.moveToNext() && results.size < MAX_SCAN_RESULTS) {
                if (idCol < 0) continue
                val docId = cursor.getString(idCol) ?: continue
                val displayName = if (nameCol >= 0) cursor.getString(nameCol) else null
                val mimeType = if (mimeCol >= 0) cursor.getString(mimeCol) else null
                val sizeBytes = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                val lastModified = if (modifiedCol >= 0 && !cursor.isNull(modifiedCol)) {
                    cursor.getLong(modifiedCol)
                } else {
                    0L
                }

                if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                    collectTreeDocuments(treeUri, docId, depth + 1, results)
                    continue
                }

                if (sizeBytes <= 0L || sizeBytes > RecordingFileRules.MAX_IMPORT_SIZE_BYTES) continue
                if (!RecordingFileRules.isSupportedAudioType(mimeType, displayName)) continue

                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                results.add(
                    DiscoveredAudioCandidate(
                        uri = docUri,
                        sourceIdentifier = "saf_tree:$docUri",
                        displayName = displayName,
                        mimeType = RecordingFileRules.resolveMimeType(mimeType, displayName),
                        sizeBytes = sizeBytes,
                        durationSeconds = 0L,
                        modifiedAtMillis = lastModified.coerceAtLeast(0L)
                    )
                )
            }
        }
    }

    private companion object {
        const val TAG = "RecordingDiscovery"
        const val MAX_SCAN_RESULTS = 100
        const val MAX_TREE_DEPTH = 2
        const val AUTO_IMPORT_LOOKBACK_MS = 24L * 60L * 60L * 1_000L
    }
}
