package com.mobile.call.tracking.tracking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.mobile.call.tracking.core.di.IoDispatcher
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.worker.CallLogWorkScheduler
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Re-establishes periodic WorkManager reconciliation and triggers a catch-up
 * reconciliation job after device reboot when tracking is enabled and permitted.
 *
 * Does not launch foreground services and will not run if the user has
 * force-stopped the app until the user manually opens it again.
 */
@AndroidEntryPoint
class BootCompletedReceiver : BroadcastReceiver() {

    @Inject
    lateinit var permissionManager: CallLogPermissionManager

    @Inject
    lateinit var appSettingsRepository: AppSettingsRepository

    @Inject
    lateinit var workScheduler: CallLogWorkScheduler

    @Inject
    lateinit var callTrackingManager: CallTrackingManager

    @Inject
    @IoDispatcher
    lateinit var ioDispatcher: CoroutineDispatcher

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return

        val pendingResult = goAsync()
        CoroutineScope(ioDispatcher).launch {
            try {
                val settings = appSettingsRepository.getSettings()
                val hasPermission = permissionManager.refreshPermissionStatus()
                if (settings.autoTrackingEnabled && hasPermission) {
                    workScheduler.schedulePeriodicReconciliation()
                    workScheduler.enqueueOneTimeReconciliation()
                    callTrackingManager.startTrackingIfPermitted()
                    Log.d(TAG, "Boot recovery scheduled call-log reconciliation.")
                } else {
                    Log.d(
                        TAG,
                        "Boot recovery skipped: autoTracking=${settings.autoTrackingEnabled}, " +
                            "permission=$hasPermission"
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed during BOOT_COMPLETED handling", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val TAG = "BootCompletedReceiver"
    }
}
