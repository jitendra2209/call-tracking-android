package com.mobile.call.tracking.domain.model

/**
 * Domain pairing of a [CallLog] with its associated [Recording] metadata entries.
 */
data class CallWithRecordings(
    val callLog: CallLog,
    val recordings: List<Recording>
)
