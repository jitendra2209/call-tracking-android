package com.mobile.call.tracking.data.local.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.mobile.call.tracking.data.local.dao.AppSettingsDao
import com.mobile.call.tracking.data.local.dao.CallLogDao
import com.mobile.call.tracking.data.local.dao.RecordingDao
import com.mobile.call.tracking.data.local.entity.AppSettingsEntity
import com.mobile.call.tracking.data.local.entity.CallLogEntity
import com.mobile.call.tracking.data.local.entity.RecordingEntity

/**
 * Local-first Room database storing tracked calls, recording metadata,
 * and local application preferences.
 */
@Database(
    entities = [
        CallLogEntity::class,
        RecordingEntity::class,
        AppSettingsEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class CallTrackerDatabase : RoomDatabase() {

    abstract fun callLogDao(): CallLogDao

    abstract fun recordingDao(): RecordingDao

    abstract fun appSettingsDao(): AppSettingsDao

    companion object {
        const val DATABASE_NAME = "call_tracker.db"
    }
}
