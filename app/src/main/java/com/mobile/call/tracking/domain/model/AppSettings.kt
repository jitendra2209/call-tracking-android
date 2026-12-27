package com.mobile.call.tracking.domain.model

/**
 * Domain representation of local-first application preferences.
 */
data class AppSettings(
    val id: Int = 1,
    val recordingMode: RecordingMode = RecordingMode.MANUAL,
    val recordingUploadEnabled: Boolean = true,
    val autoTrackingEnabled: Boolean = true,
    val locationTrackingEnabled: Boolean = true,
    val selectedSim: SimSelection = SimSelection.BOTH,
    val simSelectionPrompted: Boolean = false,
    val sim1CustomNumber: String? = null,
    val sim2CustomNumber: String? = null
)
