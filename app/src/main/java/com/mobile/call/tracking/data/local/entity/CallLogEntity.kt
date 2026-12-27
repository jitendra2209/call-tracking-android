package com.mobile.call.tracking.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Local database entity representing a tracked cellular call record.
 * [eventId] is a unique UUID used as the stable event_id sent to the backend.
 */
@Entity(
    tableName = "call_logs",
    indices = [
        Index(value = ["event_id"], unique = true),
        Index(value = ["system_call_log_id"]),
        Index(value = ["call_timestamp"]),
        Index(value = ["call_type"]),
        Index(value = ["phone_number"]),
        Index(value = ["contact_name"]),
        Index(value = ["sync_status"])
    ]
)
data class CallLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    @ColumnInfo(name = "event_id")
    val eventId: String,

    @ColumnInfo(name = "system_call_log_id")
    val systemCallLogId: String? = null,

    @ColumnInfo(name = "phone_number")
    val phoneNumber: String? = null,

    @ColumnInfo(name = "contact_name")
    val contactName: String? = null,

    @ColumnInfo(name = "call_type")
    val callType: String,

    @ColumnInfo(name = "call_status")
    val callStatus: String,

    @ColumnInfo(name = "call_timestamp")
    val callTimestamp: Long,

    @ColumnInfo(name = "duration_seconds")
    val durationSeconds: Long,

    @ColumnInfo(name = "recording_status")
    val recordingStatus: String,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,

    @ColumnInfo(name = "synced")
    val synced: Boolean = false,

    @ColumnInfo(name = "sync_status")
    val syncStatus: String = "PENDING",

    @ColumnInfo(name = "last_sync_attempt")
    val lastSyncAttempt: Long? = null,

    @ColumnInfo(name = "sync_error")
    val syncError: String? = null,

    @ColumnInfo(name = "latitude")
    val latitude: Double? = null,

    @ColumnInfo(name = "longitude")
    val longitude: Double? = null,

    @ColumnInfo(name = "location_name")
    val locationName: String? = null,

    @ColumnInfo(name = "location_captured_at")
    val locationCapturedAt: Long? = null,

    @ColumnInfo(name = "recording_available")
    val recordingAvailable: Boolean = false,

    @ColumnInfo(name = "recording_reference")
    val recordingReference: String? = null,

    @ColumnInfo(name = "country_code")
    val countryCode: String? = null,

    @ColumnInfo(name = "user_number")
    val userNumber: String? = null,

    @ColumnInfo(name = "sim_slot")
    val simSlot: Int? = null
)
