package com.mobile.call.tracking.tracking

import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.mobile.call.tracking.core.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Observes [android.provider.CallLog.Calls.CONTENT_URI] for changes and triggers
 * debounced, off-main-thread call-log reconciliation via [CallLogImporter].
 */
@Singleton
class CallLogObserver @Inject constructor(
    private val permissionManager: CallLogPermissionManager,
    private val callLogImporter: CallLogImporter,
    private val syncStatusStore: SyncStatusStore,
    @param:ApplicationScope private val applicationScope: CoroutineScope
) : ContentObserver(Handler(Looper.getMainLooper())) {

    private val debouncedRunner = DebouncedSyncRunner(
        scope = applicationScope,
        debounceDelayMs = OBSERVER_DEBOUNCE_MS,
        action = ::reconcileOnChange
    )

    override fun onChange(selfChange: Boolean) {
        handleCallLogChanged(uri = null)
    }

    override fun onChange(selfChange: Boolean, uri: Uri?) {
        handleCallLogChanged(uri = uri)
    }

    fun cancelPending() {
        debouncedRunner.cancelPending()
    }

    private fun handleCallLogChanged(uri: Uri?) {
        if (!permissionManager.hasCallLogPermission()) {
            Log.w(TAG, "Ignoring call-log change ($uri): READ_CALL_LOG permission not granted.")
            return
        }
        debouncedRunner.trigger()
    }

    private suspend fun reconcileOnChange() {
        try {
            when (val result = callLogImporter.importRecentCalls()) {
                is CallLogImportResult.Success -> {
                    syncStatusStore.recordSuccessfulSync(result.syncedAtMillis)
                    Log.d(
                        TAG,
                        "Observer sync complete: imported=${result.importedCount}, " +
                            "updated=${result.updatedCount}, checked=${result.totalReadCount}"
                    )
                }

                CallLogImportResult.PermissionDenied -> {
                    Log.w(TAG, "Observer sync skipped: READ_CALL_LOG permission denied.")
                }

                is CallLogImportResult.Error -> {
                    Log.e(TAG, "Observer sync failed: ${result.message}")
                }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException while handling call-log observer event", e)
            permissionManager.refreshPermissionStatus()
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error during observer reconciliation", e)
        }
    }

    private companion object {
        const val TAG = "CallLogObserver"
        const val OBSERVER_DEBOUNCE_MS = 1_500L
    }
}
