package com.mobile.call.tracking.worker

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.tracking.CallLogImportResult
import com.mobile.call.tracking.tracking.CallLogImporter
import com.mobile.call.tracking.tracking.CallLogPermissionManager
import com.mobile.call.tracking.tracking.SimInfoProvider
import com.mobile.call.tracking.tracking.SyncStatusStore
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Local-only periodic and recovery worker that reconciles recent system call-log
 * entries into Room when auto-tracking is enabled and permission is granted.
 */
@HiltWorker
class CallLogReconciliationWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val permissionManager: CallLogPermissionManager,
    private val appSettingsRepository: AppSettingsRepository,
    private val simInfoProvider: SimInfoProvider,
    private val callLogImporter: CallLogImporter,
    private val syncStatusStore: SyncStatusStore
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val settings = appSettingsRepository.getSettings()
        if (!settings.autoTrackingEnabled) {
            Log.d(TAG, "Skipping reconciliation: auto-tracking is disabled.")
            return Result.success()
        }

        if (simInfoProvider.getActiveSims().size >= 2 && !settings.simSelectionPrompted) {
            Log.d(TAG, "Skipping reconciliation: waiting for user SIM selection.")
            return Result.success()
        }

        if (!permissionManager.refreshPermissionStatus()) {
            Log.w(TAG, "Skipping reconciliation: READ_CALL_LOG permission not granted.")
            return Result.success()
        }

        return when (val result = callLogImporter.importRecentCalls()) {
            is CallLogImportResult.Success -> {
                syncStatusStore.recordSuccessfulSync(result.syncedAtMillis)
                Log.d(
                    TAG,
                    "Worker reconciliation succeeded: imported=${result.importedCount}, " +
                        "updated=${result.updatedCount}, checked=${result.totalReadCount}"
                )
                Result.success()
            }

            CallLogImportResult.PermissionDenied -> {
                Log.w(TAG, "Worker reconciliation stopped: READ_CALL_LOG permission denied.")
                Result.success()
            }

            is CallLogImportResult.Error -> {
                Log.e(TAG, "Worker reconciliation failed (attempt=$runAttemptCount): ${result.message}")
                if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.failure()
            }
        }
    }

    private companion object {
        const val TAG = "CallLogReconWorker"
        const val MAX_RETRY_ATTEMPTS = 3
    }
}
