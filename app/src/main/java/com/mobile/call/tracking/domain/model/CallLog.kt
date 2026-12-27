package com.mobile.call.tracking.domain.model

/**
 * Domain representation of a locally tracked cellular call record,
 * including optional location and independent metadata sync state.
 */
data class CallLog(
    val id: Long = 0L,
    val eventId: String,
    val systemCallLogId: String? = null,
    val phoneNumber: String? = null,
    val contactName: String? = null,
    val callType: CallType,
    val callStatus: CallStatus,
    val callTimestamp: Long,
    val durationSeconds: Long,
    val recordingStatus: RecordingStatus = RecordingStatus.NONE,
    val createdAt: Long,
    val synced: Boolean = false,
    val syncStatus: SyncStatus = SyncStatus.PENDING,
    val lastSyncAttempt: Long? = null,
    val syncError: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationName: String? = null,
    val locationCapturedAt: Long? = null,
    val recordingAvailable: Boolean = false,
    val recordingReference: String? = null,
    val countryCode: String? = null,
    val userNumber: String? = null,
    val simSlot: Int? = null
)
