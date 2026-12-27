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

    private val _isPhoneStatePermissionGranted = MutableStateFlow(hasPhoneStatePermission())
    val isPhoneStatePermissionGranted: StateFlow<Boolean> = _isPhoneStatePermissionGranted.asStateFlow()

    fun hasCallLogPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED

    fun hasPhoneStatePermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

    fun hasPhoneNumbersPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_NUMBERS
        ) == PackageManager.PERMISSION_GRANTED

    /**
     * Re-evaluates the system permission state and updates [isCallLogPermissionGranted]
     * and [isPhoneStatePermissionGranted].
     */
    fun refreshPermissionStatus(): Boolean {
        val granted = hasCallLogPermission()
        _isCallLogPermissionGranted.value = granted
        _isPhoneStatePermissionGranted.value = hasPhoneStatePermission()
        return granted
    }

    fun shouldShowRationale(activity: Activity): Boolean =
        ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.READ_CALL_LOG
        )
}
