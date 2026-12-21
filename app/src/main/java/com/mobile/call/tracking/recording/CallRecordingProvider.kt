package com.mobile.call.tracking.recording

import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.Recording

/**
 * Outcome of starting or stopping call recording via a [CallRecordingProvider].
 */
sealed interface RecordingActionResult {
    data class Started(val callEventId: String) : RecordingActionResult
    data class Stopped(val recording: Recording) : RecordingActionResult
    data class Unsupported(val reason: String) : RecordingActionResult
    data class Failure(val reason: String, val throwable: Throwable? = null) : RecordingActionResult
}

/**
 * Outcome of querying an external/OEM recording provider for an existing recording.
 */
sealed interface RecordingLookupResult {
    data class Found(val recording: Recording) : RecordingLookupResult
    data object NotAvailable : RecordingLookupResult
    data class Unsupported(val reason: String) : RecordingLookupResult
    data class Failure(val reason: String, val throwable: Throwable? = null) : RecordingLookupResult
}

/**
 * Abstraction for legitimate, device-supported call-recording mechanisms.
 * Implementations must never use Accessibility workarounds, root, hidden APIs,
 * or label microphone-only capture as cellular call recording.
 */
interface CallRecordingProvider {
    val providerName: String

    suspend fun getCapability(): RecordingCapability

    suspend fun startRecording(callEventId: String, direction: CallType): RecordingActionResult

    suspend fun stopRecording(callEventId: String): RecordingActionResult

    suspend fun getRecordingInfo(callEventId: String): RecordingLookupResult
}
