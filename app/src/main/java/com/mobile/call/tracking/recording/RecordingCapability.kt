package com.mobile.call.tracking.recording

import com.mobile.call.tracking.domain.model.CallType

/**
 * Describes the verified call-recording and recording-discovery capabilities
 * available on the current Android device.
 */
data class RecordingCapability(
    val isCellularRecordingSupported: Boolean,
    val isAutomaticRecordingSupported: Boolean,
    val isManualRecordingSupported: Boolean,
    val isImportSupported: Boolean,
    val supportedCallDirections: Set<CallType>,
    val defaultDialerPackage: String?,
    val deviceManufacturer: String,
    val deviceModel: String,
    val androidVersion: String,
    val apiLevel: Int,
    val automaticSupportSummary: String,
    val limitationExplanation: String
)
