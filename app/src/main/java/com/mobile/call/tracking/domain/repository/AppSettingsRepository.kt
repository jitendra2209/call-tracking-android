package com.mobile.call.tracking.domain.repository

import com.mobile.call.tracking.domain.model.AppSettings
import com.mobile.call.tracking.domain.model.RecordingMode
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
}
