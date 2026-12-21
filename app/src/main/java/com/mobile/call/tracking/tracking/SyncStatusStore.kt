package com.mobile.call.tracking.tracking

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Records completed webhook synchronization timestamps without exposing Android
 * Context dependencies to repository and sync tests.
 */
fun interface WebhookSyncRecorder {
    fun recordSuccessfulWebhookSync(timestampMillis: Long)
}

/**
 * Lightweight local persistence for synchronization timestamps and user-authorized
 * recording folder URIs shared across foreground UI and background workers.
 */
@Singleton
class SyncStatusStore @Inject constructor(
    @ApplicationContext context: Context
) : WebhookSyncRecorder {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _lastSyncTimeMillis = MutableStateFlow(readStoredTimestamp(KEY_LAST_SYNC_MILLIS))
    val lastSyncTimeMillis: StateFlow<Long?> = _lastSyncTimeMillis.asStateFlow()

    private val _lastRecordingScanMillis = MutableStateFlow(readStoredTimestamp(KEY_LAST_RECORDING_SCAN_MILLIS))
    val lastRecordingScanMillis: StateFlow<Long?> = _lastRecordingScanMillis.asStateFlow()

    private val _authorizedRecordingTreeUri = MutableStateFlow(readStoredString(KEY_RECORDING_TREE_URI))
    val authorizedRecordingTreeUri: StateFlow<String?> = _authorizedRecordingTreeUri.asStateFlow()

    private val _lastWebhookSyncMillis = MutableStateFlow(readStoredTimestamp(KEY_LAST_WEBHOOK_SYNC_MILLIS))
    val lastWebhookSyncMillis: StateFlow<Long?> = _lastWebhookSyncMillis.asStateFlow()

    fun recordSuccessfulSync(timestampMillis: Long) {
        prefs.edit().putLong(KEY_LAST_SYNC_MILLIS, timestampMillis).apply()
        _lastSyncTimeMillis.value = timestampMillis
    }

    override fun recordSuccessfulWebhookSync(timestampMillis: Long) {
        prefs.edit().putLong(KEY_LAST_WEBHOOK_SYNC_MILLIS, timestampMillis).apply()
        _lastWebhookSyncMillis.value = timestampMillis
    }

    fun recordSuccessfulRecordingScan(timestampMillis: Long) {
        prefs.edit().putLong(KEY_LAST_RECORDING_SCAN_MILLIS, timestampMillis).apply()
        _lastRecordingScanMillis.value = timestampMillis
    }

    fun setAuthorizedRecordingTreeUri(uriString: String?) {
        prefs.edit().apply {
            if (uriString.isNullOrBlank()) remove(KEY_RECORDING_TREE_URI)
            else putString(KEY_RECORDING_TREE_URI, uriString)
        }.apply()
        _authorizedRecordingTreeUri.value = uriString?.takeIf { it.isNotBlank() }
    }

    private fun readStoredTimestamp(key: String): Long? {
        val stored = prefs.getLong(key, NO_SYNC_YET)
        return if (stored == NO_SYNC_YET) null else stored
    }

    private fun readStoredString(key: String): String? =
        prefs.getString(key, null)?.takeIf { it.isNotBlank() }

    private companion object {
        const val PREFS_NAME = "call_tracker_sync_prefs"
        const val KEY_LAST_SYNC_MILLIS = "last_successful_sync_millis"
        const val KEY_LAST_WEBHOOK_SYNC_MILLIS = "last_successful_webhook_sync_millis"
        const val KEY_LAST_RECORDING_SCAN_MILLIS = "last_recording_scan_millis"
        const val KEY_RECORDING_TREE_URI = "authorized_recording_tree_uri"
        const val NO_SYNC_YET = -1L
    }
}
