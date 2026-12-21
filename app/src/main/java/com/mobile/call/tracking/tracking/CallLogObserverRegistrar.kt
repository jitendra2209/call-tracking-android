package com.mobile.call.tracking.tracking

import android.content.Context
import android.provider.CallLog as AndroidCallLog
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Abstracts [android.content.ContentResolver] observer registration so
 * [CallTrackingManager] can manage lifecycle cleanly and be unit-tested on JVM.
 */
interface CallLogObserverRegistrar {
    fun register(): Boolean
    fun unregister()
}

@Singleton
class AndroidCallLogObserverRegistrar @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val permissionManager: CallLogPermissionManager,
    private val callLogObserver: CallLogObserver
) : CallLogObserverRegistrar {

    override fun register(): Boolean {
        if (!permissionManager.hasCallLogPermission()) {
            return false
        }
        return try {
            context.contentResolver.registerContentObserver(
                AndroidCallLog.Calls.CONTENT_URI,
                true,
                callLogObserver
            )
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException registering CallLog ContentObserver", e)
            permissionManager.refreshPermissionStatus()
            false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to register CallLog ContentObserver", e)
            false
        }
    }

    override fun unregister() {
        callLogObserver.cancelPending()
        try {
            context.contentResolver.unregisterContentObserver(callLogObserver)
        } catch (e: Exception) {
            Log.w(TAG, "Error unregistering CallLog ContentObserver", e)
        }
    }

    private companion object {
        const val TAG = "ObserverRegistrar"
    }
}
