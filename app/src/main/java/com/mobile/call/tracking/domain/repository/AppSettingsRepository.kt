package com.mobile.call.tracking.domain.repository

import com.mobile.call.tracking.domain.model.AppSettings
import com.mobile.call.tracking.domain.model.RecordingMode
import com.mobile.call.tracking.domain.model.SimSelection
import kotlinx.coroutines.flow.Flow

/**
 * Local-first repository contract for reading and updating user preferences.
 */
interface AppSettingsRepository {

    fun observeSettings(): Flow<AppSettings>

    suspend fun getSettings(): AppSettings

    suspend fun saveSettings(settings: AppSettings)

    suspend fun updateAutoTrackingEnabled(enabled: Boolean)

    suspend fun updateRecordingMode(mode: RecordingMode)

    suspend fun updateRecordingUploadEnabled(enabled: Boolean)

    suspend fun updateLocationTrackingEnabled(enabled: Boolean)

    suspend fun updateSimSelection(selectedSim: SimSelection, prompted: Boolean = true)

    suspend fun updateSimCustomNumbers(sim1Number: String?, sim2Number: String?)

    suspend fun updateApiEndpoint(
        baseUrl: String,
        webhookEndpoint: String,
        audioUploadEndpoint: String
    )
}
