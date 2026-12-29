package com.mobile.call.tracking.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.mobile.call.tracking.data.remote.api.WebhookEndpointConfig

/**
 * Local-only application preferences stored as a singleton row ([SINGLETON_ID]).
 */
@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey
    val id: Int = SINGLETON_ID,

    @ColumnInfo(name = "recording_mode")
    val recordingMode: String,

    @ColumnInfo(name = "recording_upload_enabled")
    val recordingUploadEnabled: Boolean = true,

    @ColumnInfo(name = "auto_tracking_enabled")
    val autoTrackingEnabled: Boolean,

    @ColumnInfo(name = "location_tracking_enabled")
    val locationTrackingEnabled: Boolean = true,

    @ColumnInfo(name = "selected_sim")
    val selectedSim: String = "BOTH",

    @ColumnInfo(name = "sim_selection_prompted")
    val simSelectionPrompted: Boolean = false,

    @ColumnInfo(name = "sim1_custom_number")
    val sim1CustomNumber: String? = null,

    @ColumnInfo(name = "sim2_custom_number")
    val sim2CustomNumber: String? = null,

    @ColumnInfo(name = "api_base_url")
    val apiBaseUrl: String = WebhookEndpointConfig.DEFAULT_BASE_URL,

    @ColumnInfo(name = "api_endpoint")
    val apiEndpoint: String = WebhookEndpointConfig.DEFAULT_WEBHOOK_ENDPOINT,

    @ColumnInfo(name = "audio_upload_endpoint")
    val audioUploadEndpoint: String = WebhookEndpointConfig.DEFAULT_AUDIO_UPLOAD_ENDPOINT
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}
