package com.mobile.call.tracking.domain.repository

import com.mobile.call.tracking.domain.model.SyncSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

data class SyncExecutionState(
    val isSyncing: Boolean = false,
    val totalItems: Int = 0,
    val processedItems: Int = 0,
    val lastResultMessage: String? = null,
    val lastSyncHadError: Boolean = false
)

data class SyncBatchResult(
    val metadataSynced: Int = 0,
    val metadataFailed: Int = 0,
    val recordingsSynced: Int = 0,
    val recordingsFailed: Int = 0,
    val recordingsSkippedConsent: Int = 0,
    val retryableFailures: Int = 0,
    val summaryMessage: String,
    val lastErrorMessage: String? = null
)

/**
 * Coordinates multipart audio recording uploads and call metadata webhook
 * synchronization while keeping Room as the source of truth.
 */
interface CallSyncRepository {

    val syncExecutionState: StateFlow<SyncExecutionState>

    fun observeSyncSummary(): Flow<SyncSummary>

    suspend fun syncAllPending(): SyncBatchResult

    suspend fun retryCallSync(eventId: String): SyncBatchResult
}
