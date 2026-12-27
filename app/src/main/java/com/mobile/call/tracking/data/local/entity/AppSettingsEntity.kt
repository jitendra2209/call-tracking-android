package com.mobile.call.tracking.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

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
    val sim2CustomNumber: String? = null
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}
