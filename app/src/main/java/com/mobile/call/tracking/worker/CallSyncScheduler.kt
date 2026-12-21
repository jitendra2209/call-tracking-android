package com.mobile.call.tracking.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Schedules deferred webhook synchronization via WorkManager using
 * connected-network constraints and exponential backoff.
 */
interface CallSyncScheduler {
    fun enqueuePendingSync()
}

@Singleton
class WorkManagerCallSyncScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context
) : CallSyncScheduler {

    override fun enqueuePendingSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<CallSyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                INITIAL_BACKOFF_SECONDS,
                TimeUnit.SECONDS
            )
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_WEBHOOK_SYNC_WORK,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
    }

    companion object {
        const val UNIQUE_WEBHOOK_SYNC_WORK = "call_webhook_sync"
        private const val INITIAL_BACKOFF_SECONDS = 30L
    }
}
