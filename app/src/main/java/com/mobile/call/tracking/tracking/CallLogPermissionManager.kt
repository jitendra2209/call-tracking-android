package com.mobile.call.tracking.tracking

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Centralized manager for checking and observing [Manifest.permission.READ_CALL_LOG].
 */
@Singleton
class CallLogPermissionManager @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private val _isCallLogPermissionGranted = MutableStateFlow(hasCallLogPermission())
    val isCallLogPermissionGranted: StateFlow<Boolean> = _isCallLogPermissionGranted.asStateFlow()

    fun hasCallLogPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED

    /**
     * Re-evaluates the system permission state and updates [isCallLogPermissionGranted].
     */
    fun refreshPermissionStatus(): Boolean {
        val granted = hasCallLogPermission()
        _isCallLogPermissionGranted.value = granted
        return granted
    }

    fun shouldShowRationale(activity: Activity): Boolean =
        ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.READ_CALL_LOG
        )
}
