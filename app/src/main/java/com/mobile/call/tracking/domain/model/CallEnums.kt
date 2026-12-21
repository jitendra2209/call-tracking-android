package com.mobile.call.tracking.domain.model

enum class CallType {
    INCOMING,
    OUTGOING,
    MISSED,
    REJECTED,
    UNKNOWN;

    companion object {
        fun fromStorageValue(value: String): CallType =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: UNKNOWN
    }
}

enum class CallStatus {
    COMPLETED,
    MISSED,
    REJECTED,
    UNKNOWN;

    companion object {
        fun fromStorageValue(value: String): CallStatus =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: UNKNOWN
    }
}

enum class RecordingStatus {
    NONE,
    RECORDED,
    IMPORTED,
    UNSUPPORTED,
    FAILED;

    companion object {
        fun fromStorageValue(value: String): RecordingStatus =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: NONE
    }
}

enum class RecordingSource {
    DEVICE_OEM,
    USER_IMPORT,
    UNKNOWN;

    companion object {
        fun fromStorageValue(value: String): RecordingSource =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: UNKNOWN
    }
}

enum class RecordingMode {
    OFF,
    MANUAL,
    AUTOMATIC;

    companion object {
        fun fromStorageValue(value: String): RecordingMode = when {
            value.equals("OFF", ignoreCase = true) -> OFF
            value.equals("MANUAL", ignoreCase = true) ||
                value.equals("MANUAL_IMPORT_ONLY", ignoreCase = true) -> MANUAL
            value.equals("AUTOMATIC", ignoreCase = true) ||
                value.equals("AUTO_WHEN_SUPPORTED", ignoreCase = true) -> AUTOMATIC
            else -> MANUAL
        }
    }
}

enum class SyncStatus {
    PENDING,
    SYNCING,
    SYNCED,
    FAILED;

    companion object {
        fun fromStorageValue(value: String): SyncStatus =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: PENDING
    }
}
