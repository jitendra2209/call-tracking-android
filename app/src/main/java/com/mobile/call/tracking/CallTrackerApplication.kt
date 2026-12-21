package com.mobile.call.tracking

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.mobile.call.tracking.tracking.CallTrackingManager
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * Application entry point for Call Tracker.
 * Initializes Hilt dependency injection, Hilt-backed WorkManager configuration,
 * and process-level background call-log tracking.
 */
@HiltAndroidApp
class CallTrackerApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var callTrackingManager: CallTrackingManager

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        callTrackingManager.initialize()
    }
}
