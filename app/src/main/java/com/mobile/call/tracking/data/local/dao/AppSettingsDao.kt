package com.mobile.call.tracking.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.mobile.call.tracking.data.local.entity.AppSettingsEntity
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for reading and updating local application preferences.
 */
@Dao
interface AppSettingsDao {

    @Query("SELECT * FROM app_settings WHERE id = :id LIMIT 1")
    fun observeSettings(id: Int = AppSettingsEntity.SINGLETON_ID): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = :id LIMIT 1")
    suspend fun getSettings(id: Int = AppSettingsEntity.SINGLETON_ID): AppSettingsEntity?

    @Upsert
    suspend fun upsertSettings(settings: AppSettingsEntity)
}
