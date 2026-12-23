package com.mobile.call.tracking.tracking

import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.mobile.call.tracking.core.di.ApplicationScope
import com.mobile.call.tracking.recording.CallRecordingAutoImporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Observes [android.provider.CallLog.Calls.CONTENT_URI] for changes and triggers
 * debounced, off-main-thread call-log reconciliation via [CallLogImporter],
 * plus a delayed post-call recording discovery pass for dialers that finalize
 * audio files a few seconds after hangup.
 */
@Singleton
class CallLogObserver @Inject constructor(
    private val permissionManager: CallLogPermissionManager,
    private val callLogImporter: CallLogImporter,
    private val callRecordingAutoImporter: CallRecordingAutoImporter,
    private val syncStatusStore: SyncStatusStore,
    @param:ApplicationScope private val applicationScope: CoroutineScope
) : ContentObserver(Handler(Looper.getMainLooper())) {

    private val debouncedRunner = DebouncedSyncRunner(
        scope = applicationScope,
        debounceDelayMs = OBSERVER_DEBOUNCE_MS,
        action = ::reconcileOnChange
    )

    @Volatile
    private var delayedRecordingImportJob: Job? = null

    override fun onChange(selfChange: Boolean) {
        handleCallLogChanged(uri = null)
    }

    override fun onChange(selfChange: Boolean, uri: Uri?) {
        handleCallLogChanged(uri = uri)
    }

    fun cancelPending() {
        debouncedRunner.cancelPending()
        delayedRecordingImportJob?.cancel()
        delayedRecordingImportJob = null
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
                    if (result.importedCount > 0 || result.updatedCount > 0) {
                        scheduleDelayedRecordingDiscovery()
                    }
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
            if (e is CancellationException) throw e
            Log.e(TAG, "Unexpected error during observer reconciliation", e)
        }
    }

    private fun scheduleDelayedRecordingDiscovery() {
        delayedRecordingImportJob?.cancel()
        delayedRecordingImportJob = applicationScope.launch {
            delay(POST_CALL_RECORDING_RETRY_DELAY_MS)
            try {
                callRecordingAutoImporter.autoImportMatchedRecordingsAfterCall()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Delayed post-call recording scan failed", e)
            }
        }
    }

    private companion object {
        const val TAG = "CallLogObserver"
        const val OBSERVER_DEBOUNCE_MS = 1_500L
        const val POST_CALL_RECORDING_RETRY_DELAY_MS = 5_000L
    }
}
