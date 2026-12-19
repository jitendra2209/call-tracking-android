package com.mobile.call.tracking

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/**
 * Application entry point for Call Tracker.
 * Initializes Hilt dependency injection across the application process.
 */
@HiltAndroidApp
class CallTrackerApplication : Application()
