package com.mobile.call.tracking.worker

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.mobile.call.tracking.domain.repository.CallSyncRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Deferred WorkManager worker synchronizing consented multipart audio uploads
 * and pending call metadata to the backend webhook with exponential backoff.
 */
@HiltWorker
class CallSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val callSyncRepository: CallSyncRepository
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val result = callSyncRepository.syncAllPending()
        Log.d(TAG, "Webhook sync worker finished: ${result.summaryMessage}")

        return if (result.retryableFailures > 0 && runAttemptCount < MAX_RETRY_ATTEMPTS) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    private companion object {
        const val TAG = "CallSyncWorker"
        const val MAX_RETRY_ATTEMPTS = 5
    }
}
