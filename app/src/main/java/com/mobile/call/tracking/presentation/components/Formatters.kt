package com.mobile.call.tracking.presentation.components

import com.mobile.call.tracking.domain.model.CallStatus
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.RecordingMode
import com.mobile.call.tracking.domain.model.RecordingSource
import com.mobile.call.tracking.domain.model.RecordingStatus
import com.mobile.call.tracking.domain.model.SyncStatus
import java.text.DateFormat
import java.util.Date

object CallFormatters {

    fun formatDuration(durationSeconds: Long): String {
        val safeSeconds = durationSeconds.coerceAtLeast(0L)
        val hours = safeSeconds / 3_600L
        val minutes = (safeSeconds % 3_600L) / 60L
        val seconds = safeSeconds % 60L
        return when {
            hours > 0L -> "${hours}h ${minutes}m"
            minutes > 0L -> "${minutes}m ${seconds}s"
            else -> "${seconds}s"
        }
    }

    fun formatTotalDuration(durationSeconds: Long): String {
        val safeSeconds = durationSeconds.coerceAtLeast(0L)
        val hours = safeSeconds / 3_600L
        val minutes = (safeSeconds % 3_600L) / 60L
        val seconds = safeSeconds % 60L
        return when {
            hours > 0L -> "${hours}h ${minutes}m"
            minutes > 0L -> "${minutes}m ${seconds}s"
            else -> "${seconds}s"
        }
    }

    fun formatMillisClock(millis: Long): String {
        val totalSeconds = (millis.coerceAtLeast(0L)) / 1_000L
        val hours = totalSeconds / 3_600L
        val minutes = (totalSeconds % 3_600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format("%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format("%02d:%02d", minutes, seconds)
        }
    }

    fun formatDateTime(timestampMillis: Long): String =
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            .format(Date(timestampMillis))

    fun formatOptionalDateTime(timestampMillis: Long?): String =
        timestampMillis?.let(::formatDateTime) ?: "Never"

    fun formatFileSize(bytes: Long): String {
        val safeBytes = bytes.coerceAtLeast(0L)
        return when {
            safeBytes < 1_024L -> "$safeBytes B"
            safeBytes < 1_024L * 1_024L -> "${safeBytes / 1_024L} KB"
            else -> String.format("%.1f MB", safeBytes / (1_024.0 * 1_024.0))
        }
    }

    fun callTypeLabel(callType: CallType): String = when (callType) {
        CallType.INCOMING -> "Incoming"
        CallType.OUTGOING -> "Outgoing"
        CallType.MISSED -> "Missed"
        CallType.REJECTED -> "Rejected"
        CallType.UNKNOWN -> "Other"
    }

    fun callStatusLabel(callStatus: CallStatus): String = when (callStatus) {
        CallStatus.COMPLETED -> "Completed"
        CallStatus.MISSED -> "Missed"
        CallStatus.REJECTED -> "Rejected"
        CallStatus.UNKNOWN -> "Unknown"
    }

    fun recordingStatusLabel(status: RecordingStatus): String = when (status) {
        RecordingStatus.NONE -> "No recording"
        RecordingStatus.RECORDED -> "Recorded"
        RecordingStatus.IMPORTED -> "Imported"
        RecordingStatus.UNSUPPORTED -> "Not supported"
        RecordingStatus.FAILED -> "Recording failed"
    }

    fun recordingSourceLabel(source: RecordingSource): String = when (source) {
        RecordingSource.DEVICE_OEM -> "Device recording"
        RecordingSource.USER_IMPORT -> "User imported"
        RecordingSource.UNKNOWN -> "Unknown source"
    }

    fun recordingModeLabel(mode: RecordingMode): String = when (mode) {
        RecordingMode.OFF -> "Off"
        RecordingMode.MANUAL -> "Manual"
        RecordingMode.AUTOMATIC -> "Automatic"
    }

    fun syncStatusLabel(status: SyncStatus): String = when (status) {
        SyncStatus.PENDING -> "Pending"
        SyncStatus.SYNCING -> "Syncing"
        SyncStatus.SYNCED -> "Synced"
        SyncStatus.FAILED -> "Failed"
    }
}
