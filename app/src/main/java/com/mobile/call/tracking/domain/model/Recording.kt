package com.mobile.call.tracking.domain.model

/**
 * Domain representation of audio recording metadata and its independent
 * webhook synchronization state.
 */
data class Recording(
    val id: Long = 0L,
    val recordingId: String,
    val callEventId: String? = null,
    val filePath: String,
    val fileSize: Long,
    val mimeType: String,
    val durationSeconds: Long,
    val recordingSource: RecordingSource,
    val displayName: String? = null,
    val sourceIdentifier: String? = null,
    val createdAt: Long,
    val recordingSynced: Boolean = false,
    val recordingSyncStatus: SyncStatus = SyncStatus.PENDING,
    val recordingSyncError: String? = null,
    val recordingFileName: String? = null
)
