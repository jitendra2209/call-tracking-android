package com.mobile.call.tracking.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Local database entity representing metadata for an audio recording and
 * its independent recording sync status.
 */
@Entity(
    tableName = "recordings",
    foreignKeys = [
        ForeignKey(
            entity = CallLogEntity::class,
            parentColumns = ["event_id"],
            childColumns = ["call_event_id"],
            onDelete = ForeignKey.CASCADE,
            onUpdate = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["recording_id"], unique = true),
        Index(value = ["call_event_id"]),
        Index(value = ["source_identifier"]),
        Index(value = ["recording_sync_status"])
    ]
)
data class RecordingEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    @ColumnInfo(name = "recording_id")
    val recordingId: String,

    @ColumnInfo(name = "call_event_id")
    val callEventId: String? = null,

    @ColumnInfo(name = "file_path")
    val filePath: String,

    @ColumnInfo(name = "file_size")
    val fileSize: Long,

    @ColumnInfo(name = "mime_type")
    val mimeType: String,

    @ColumnInfo(name = "duration_seconds")
    val durationSeconds: Long,

    @ColumnInfo(name = "recording_source")
    val recordingSource: String,

    @ColumnInfo(name = "display_name")
    val displayName: String? = null,

    @ColumnInfo(name = "source_identifier")
    val sourceIdentifier: String? = null,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,

    @ColumnInfo(name = "recording_synced")
    val recordingSynced: Boolean = false,

    @ColumnInfo(name = "recording_sync_status")
    val recordingSyncStatus: String = "PENDING",

    @ColumnInfo(name = "recording_sync_error")
    val recordingSyncError: String? = null,

    @ColumnInfo(name = "recording_file_name")
    val recordingFileName: String? = null
)
