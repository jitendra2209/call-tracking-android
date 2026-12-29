package com.mobile.call.tracking.data.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.mobile.call.tracking.data.local.dao.AppSettingsDao
import com.mobile.call.tracking.data.local.dao.CallLogDao
import com.mobile.call.tracking.data.local.dao.RecordingDao
import com.mobile.call.tracking.data.local.database.CallTrackerDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module providing the singleton [CallTrackerDatabase] and its DAOs.
 */
@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `recordings_new` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `recording_id` TEXT NOT NULL,
                    `call_event_id` TEXT,
                    `file_path` TEXT NOT NULL,
                    `file_size` INTEGER NOT NULL,
                    `mime_type` TEXT NOT NULL,
                    `duration_seconds` INTEGER NOT NULL,
                    `recording_source` TEXT NOT NULL,
                    `display_name` TEXT,
                    `source_identifier` TEXT,
                    `created_at` INTEGER NOT NULL,
                    FOREIGN KEY(`call_event_id`) REFERENCES `call_logs`(`event_id`)
                        ON UPDATE CASCADE ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO `recordings_new` (
                    `id`, `recording_id`, `call_event_id`, `file_path`, `file_size`,
                    `mime_type`, `duration_seconds`, `recording_source`, `created_at`
                )
                SELECT
                    `id`, `recording_id`, `call_event_id`, `file_path`, `file_size`,
                    `mime_type`, `duration_seconds`, `recording_source`, `created_at`
                FROM `recordings`
                """.trimIndent()
            )
            db.execSQL("DROP TABLE `recordings`")
            db.execSQL("ALTER TABLE `recordings_new` RENAME TO `recordings`")
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_recordings_recording_id` ON `recordings` (`recording_id`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_recordings_call_event_id` ON `recordings` (`call_event_id`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_recordings_source_identifier` ON `recordings` (`source_identifier`)"
            )
            db.execSQL(
                "UPDATE `app_settings` SET `recording_mode` = 'MANUAL' WHERE `recording_mode` = 'MANUAL_IMPORT_ONLY'"
            )
            db.execSQL(
                "UPDATE `app_settings` SET `recording_mode` = 'AUTOMATIC' WHERE `recording_mode` = 'AUTO_WHEN_SUPPORTED'"
            )
        }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `call_logs` ADD COLUMN `synced` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `call_logs` ADD COLUMN `sync_status` TEXT NOT NULL DEFAULT 'PENDING'")
            db.execSQL("ALTER TABLE `call_logs` ADD COLUMN `last_sync_attempt` INTEGER")
            db.execSQL("ALTER TABLE `call_logs` ADD COLUMN `sync_error` TEXT")
            db.execSQL("ALTER TABLE `call_logs` ADD COLUMN `latitude` REAL")
            db.execSQL("ALTER TABLE `call_logs` ADD COLUMN `longitude` REAL")
            db.execSQL("ALTER TABLE `call_logs` ADD COLUMN `location_name` TEXT")
            db.execSQL("ALTER TABLE `call_logs` ADD COLUMN `location_captured_at` INTEGER")
            db.execSQL("ALTER TABLE `call_logs` ADD COLUMN `recording_available` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `call_logs` ADD COLUMN `recording_reference` TEXT")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_call_logs_sync_status` ON `call_logs` (`sync_status`)"
            )
            db.execSQL(
                "UPDATE `call_logs` SET `recording_available` = 1 WHERE `recording_status` IN ('RECORDED', 'IMPORTED')"
            )

            db.execSQL("ALTER TABLE `recordings` ADD COLUMN `recording_synced` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `recordings` ADD COLUMN `recording_sync_status` TEXT NOT NULL DEFAULT 'PENDING'")
            db.execSQL("ALTER TABLE `recordings` ADD COLUMN `recording_sync_error` TEXT")
            db.execSQL("ALTER TABLE `recordings` ADD COLUMN `recording_file_name` TEXT")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_recordings_recording_sync_status` ON `recordings` (`recording_sync_status`)"
            )

            db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `location_tracking_enabled` INTEGER NOT NULL DEFAULT 1")
        }
    }

    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("UPDATE `app_settings` SET `recording_upload_enabled` = 1")
        }
    }

    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `call_logs` ADD COLUMN `country_code` TEXT")
            db.execSQL("ALTER TABLE `call_logs` ADD COLUMN `user_number` TEXT")
            db.execSQL("ALTER TABLE `call_logs` ADD COLUMN `sim_slot` INTEGER")
            db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `selected_sim` TEXT NOT NULL DEFAULT 'BOTH'")
            db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `sim_selection_prompted` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `sim1_custom_number` TEXT")
            db.execSQL("ALTER TABLE `app_settings` ADD COLUMN `sim2_custom_number` TEXT")
        }
    }

    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE `app_settings` ADD COLUMN `api_base_url` TEXT NOT NULL DEFAULT 'https://roneglobal.in/r1demo'"
            )
            db.execSQL(
                "ALTER TABLE `app_settings` ADD COLUMN `api_endpoint` TEXT NOT NULL DEFAULT '/salesmax-webhook.php'"
            )
        }
    }

    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE `app_settings` ADD COLUMN `audio_upload_endpoint` TEXT NOT NULL DEFAULT '/upload-audio.php'"
            )
        }
    }

    @Provides
    @Singleton
    fun provideCallTrackerDatabase(
        @ApplicationContext context: Context
    ): CallTrackerDatabase = Room.databaseBuilder(
        context,
        CallTrackerDatabase::class.java,
        CallTrackerDatabase.DATABASE_NAME
    )
        .addMigrations(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7
        )
        .build()

    @Provides
    fun provideCallLogDao(database: CallTrackerDatabase): CallLogDao =
        database.callLogDao()

    @Provides
    fun provideRecordingDao(database: CallTrackerDatabase): RecordingDao =
        database.recordingDao()

    @Provides
    fun provideAppSettingsDao(database: CallTrackerDatabase): AppSettingsDao =
        database.appSettingsDao()
}
