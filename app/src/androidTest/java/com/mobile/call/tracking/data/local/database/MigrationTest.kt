package com.mobile.call.tracking.data.local.database

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mobile.call.tracking.data.di.DatabaseModule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @After
    fun cleanup() {
        context.deleteDatabase(TEST_DB_V2)
        context.deleteDatabase(TEST_DB_V1)
    }

    @Test
    fun migrate2To3PreservesExistingCallsRecordingsAndSettingsAndPassesRoomValidation() {
        context.deleteDatabase(TEST_DB_V2)
        createPrePopulatedDatabase(TEST_DB_V2, version = 2) { db ->
            createV2Tables(db)
            db.execSQL(
                """
                INSERT INTO call_logs (
                    event_id, system_call_log_id, phone_number, contact_name,
                    call_type, call_status, call_timestamp, duration_seconds,
                    recording_status, created_at
                ) VALUES (
                    'evt-mig-1', '501', '+919876543210', 'Asha',
                    'INCOMING', 'COMPLETED', 1766140225000, 120,
                    'IMPORTED', 1766140230000
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO recordings (
                    recording_id, call_event_id, file_path, file_size,
                    mime_type, duration_seconds, recording_source, display_name,
                    source_identifier, created_at
                ) VALUES (
                    'rec-mig-1', 'evt-mig-1', '/data/user/0/pkg/files/recordings/test.m4a', 8192,
                    'audio/mp4', 118, 'USER_IMPORT', 'test.m4a',
                    'saf:1', 1766140240000
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO app_settings (
                    id, recording_mode, recording_upload_enabled, auto_tracking_enabled
                ) VALUES (1, 'MANUAL', 0, 1)
                """.trimIndent()
            )
        }

        val migratedRoomDb = Room.databaseBuilder(
            context,
            CallTrackerDatabase::class.java,
            TEST_DB_V2
        )
            .addMigrations(
                DatabaseModule.MIGRATION_1_2,
                DatabaseModule.MIGRATION_2_3,
                DatabaseModule.MIGRATION_3_4,
                DatabaseModule.MIGRATION_4_5,
                DatabaseModule.MIGRATION_5_6,
                DatabaseModule.MIGRATION_6_7
            )
            .allowMainThreadQueries()
            .build()

        try {
            // Opening writableDatabase triggers MIGRATION_2_3 AND Room's full OpenDelegate.onValidateSchema
            migratedRoomDb.openHelper.writableDatabase.query(
                "SELECT event_id, synced, sync_status, recording_available FROM call_logs WHERE event_id = 'evt-mig-1'"
            ).use { cursor ->
                assertEquals(1, cursor.count)
                assertTrue(cursor.moveToFirst())
                assertEquals("evt-mig-1", cursor.getString(0))
                assertEquals(0, cursor.getInt(1))
                assertEquals("PENDING", cursor.getString(2))
                assertEquals(1, cursor.getInt(3))
            }

            migratedRoomDb.openHelper.writableDatabase.query(
                "SELECT recording_id, recording_synced, recording_sync_status FROM recordings WHERE recording_id = 'rec-mig-1'"
            ).use { cursor ->
                assertEquals(1, cursor.count)
                assertTrue(cursor.moveToFirst())
                assertEquals("rec-mig-1", cursor.getString(0))
                assertEquals(0, cursor.getInt(1))
                assertEquals("PENDING", cursor.getString(2))
            }

            migratedRoomDb.openHelper.writableDatabase.query(
                "SELECT recording_upload_enabled, location_tracking_enabled FROM app_settings WHERE id = 1"
            ).use { cursor ->
                assertEquals(1, cursor.count)
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
                assertEquals(1, cursor.getInt(1))
            }
        } finally {
            migratedRoomDb.close()
        }
    }

    @Test
    fun migrate1Through3PreservesCallRowsAndBackfillsDefaults() {
        context.deleteDatabase(TEST_DB_V1)
        createPrePopulatedDatabase(TEST_DB_V1, version = 1) { db ->
            createV1Tables(db)
            db.execSQL(
                """
                INSERT INTO call_logs (
                    event_id, system_call_log_id, phone_number, contact_name,
                    call_type, call_status, call_timestamp, duration_seconds,
                    recording_status, created_at
                ) VALUES (
                    'evt-v1', '101', '+15550100', 'V1 User',
                    'OUTGOING', 'COMPLETED', 1700000000000, 45,
                    'NONE', 1700000005000
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO app_settings (
                    id, recording_mode, recording_upload_enabled, auto_tracking_enabled
                ) VALUES (1, 'MANUAL_IMPORT_ONLY', 0, 1)
                """.trimIndent()
            )
        }

        val migratedRoomDb = Room.databaseBuilder(
            context,
            CallTrackerDatabase::class.java,
            TEST_DB_V1
        )
            .addMigrations(
                DatabaseModule.MIGRATION_1_2,
                DatabaseModule.MIGRATION_2_3,
                DatabaseModule.MIGRATION_3_4,
                DatabaseModule.MIGRATION_4_5,
                DatabaseModule.MIGRATION_5_6,
                DatabaseModule.MIGRATION_6_7
            )
            .allowMainThreadQueries()
            .build()

        try {
            val allCalls = migratedRoomDb.openHelper.writableDatabase.query(
                "SELECT event_id, recording_available, sync_status FROM call_logs WHERE event_id = 'evt-v1'"
            )
            allCalls.use { cursor ->
                assertEquals(1, cursor.count)
                assertTrue(cursor.moveToFirst())
                assertEquals("evt-v1", cursor.getString(0))
                assertEquals(0, cursor.getInt(1))
                assertEquals("PENDING", cursor.getString(2))
            }

            migratedRoomDb.openHelper.writableDatabase.query(
                "SELECT recording_mode, recording_upload_enabled, location_tracking_enabled FROM app_settings WHERE id = 1"
            ).use { cursor ->
                assertEquals(1, cursor.count)
                assertTrue(cursor.moveToFirst())
                assertEquals("MANUAL", cursor.getString(0))
                assertEquals(1, cursor.getInt(1))
                assertEquals(1, cursor.getInt(2))
            }
            assertFalse(migratedRoomDb.openHelper.writableDatabase.version < 7)
        } finally {
            migratedRoomDb.close()
        }
    }

    private fun createPrePopulatedDatabase(
        name: String,
        version: Int,
        onCreateSql: (SupportSQLiteDatabase) -> Unit
    ) {
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(name)
            .callback(object : SupportSQLiteOpenHelper.Callback(version) {
                override fun onCreate(db: SupportSQLiteDatabase) = onCreateSql(db)
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()
        val helper = FrameworkSQLiteOpenHelperFactory().create(config)
        helper.writableDatabase.close()
        helper.close()
    }

    private fun createV1Tables(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `call_logs` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `event_id` TEXT NOT NULL,
                `system_call_log_id` TEXT,
                `phone_number` TEXT,
                `contact_name` TEXT,
                `call_type` TEXT NOT NULL,
                `call_status` TEXT NOT NULL,
                `call_timestamp` INTEGER NOT NULL,
                `duration_seconds` INTEGER NOT NULL,
                `recording_status` TEXT NOT NULL,
                `created_at` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_call_logs_event_id` ON `call_logs` (`event_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_logs_system_call_log_id` ON `call_logs` (`system_call_log_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_logs_call_timestamp` ON `call_logs` (`call_timestamp`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_logs_call_type` ON `call_logs` (`call_type`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_logs_phone_number` ON `call_logs` (`phone_number`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_logs_contact_name` ON `call_logs` (`contact_name`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `recordings` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `recording_id` TEXT NOT NULL,
                `call_event_id` TEXT NOT NULL,
                `file_path` TEXT NOT NULL,
                `file_size` INTEGER NOT NULL,
                `mime_type` TEXT NOT NULL,
                `duration_seconds` INTEGER NOT NULL,
                `recording_source` TEXT NOT NULL,
                `created_at` INTEGER NOT NULL,
                FOREIGN KEY(`call_event_id`) REFERENCES `call_logs`(`event_id`)
                    ON UPDATE CASCADE ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_recordings_recording_id` ON `recordings` (`recording_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_recordings_call_event_id` ON `recordings` (`call_event_id`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `app_settings` (
                `id` INTEGER NOT NULL,
                `recording_mode` TEXT NOT NULL,
                `recording_upload_enabled` INTEGER NOT NULL,
                `auto_tracking_enabled` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
    }

    private fun createV2Tables(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `call_logs` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `event_id` TEXT NOT NULL,
                `system_call_log_id` TEXT,
                `phone_number` TEXT,
                `contact_name` TEXT,
                `call_type` TEXT NOT NULL,
                `call_status` TEXT NOT NULL,
                `call_timestamp` INTEGER NOT NULL,
                `duration_seconds` INTEGER NOT NULL,
                `recording_status` TEXT NOT NULL,
                `created_at` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_call_logs_event_id` ON `call_logs` (`event_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_logs_system_call_log_id` ON `call_logs` (`system_call_log_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_logs_call_timestamp` ON `call_logs` (`call_timestamp`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_logs_call_type` ON `call_logs` (`call_type`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_logs_phone_number` ON `call_logs` (`phone_number`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_call_logs_contact_name` ON `call_logs` (`contact_name`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `recordings` (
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
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_recordings_recording_id` ON `recordings` (`recording_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_recordings_call_event_id` ON `recordings` (`call_event_id`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_recordings_source_identifier` ON `recordings` (`source_identifier`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `app_settings` (
                `id` INTEGER NOT NULL,
                `recording_mode` TEXT NOT NULL,
                `recording_upload_enabled` INTEGER NOT NULL,
                `auto_tracking_enabled` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
    }

    companion object {
        private const val TEST_DB_V2 = "migration-v2-test-db"
        private const val TEST_DB_V1 = "migration-v1-test-db"
    }
}
