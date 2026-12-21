package com.mobile.call.tracking.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Contract for scheduling and cancelling local WorkManager reconciliation jobs.
 */
interface CallLogWorkScheduler {
    fun schedulePeriodicReconciliation()
    fun enqueueOneTimeReconciliation()
    fun cancelReconciliation()
}

/**
 * WorkManager-backed [CallLogWorkScheduler].
 * Uses [NetworkType.NOT_REQUIRED] and unique work policies to avoid duplicate workers.
 */
@Singleton
class WorkManagerCallLogScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context
) : CallLogWorkScheduler {

    private val workManager: WorkManager
        get() = WorkManager.getInstance(context)

    override fun schedulePeriodicReconciliation() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
            .build()

        val request = PeriodicWorkRequestBuilder<CallLogReconciliationWorker>(
            RECONCILIATION_INTERVAL_MINUTES,
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    override fun enqueueOneTimeReconciliation() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
            .build()

        val request = OneTimeWorkRequestBuilder<CallLogReconciliationWorker>()
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniqueWork(
            ONE_TIME_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    override fun cancelReconciliation() {
        workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
        workManager.cancelUniqueWork(ONE_TIME_WORK_NAME)
    }

    companion object {
        const val PERIODIC_WORK_NAME = "call_log_periodic_reconciliation"
        const val ONE_TIME_WORK_NAME = "call_log_one_time_reconciliation"
        const val RECONCILIATION_INTERVAL_MINUTES = 15L
    }
}
