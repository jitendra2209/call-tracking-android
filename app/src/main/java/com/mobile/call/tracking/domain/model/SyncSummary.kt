package com.mobile.call.tracking.domain.model

/**
 * Live synchronization counts derived directly from Room queries.
 */
data class SyncSummary(
    val totalCalls: Int = 0,
    val syncedCalls: Int = 0,
    val pendingCalls: Int = 0,
    val failedCalls: Int = 0,
    val pendingRecordings: Int = 0,
    val syncedRecordings: Int = 0
)
