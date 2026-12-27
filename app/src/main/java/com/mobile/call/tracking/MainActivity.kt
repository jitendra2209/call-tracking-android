package com.mobile.call.tracking

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.mobile.call.tracking.presentation.navigation.CallTrackerApp
import com.mobile.call.tracking.recording.RecordingDiscoveryManager
import com.mobile.call.tracking.tracking.CallTrackingManager
import com.mobile.call.tracking.ui.theme.CallTrackingTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Single-activity Compose host for Call Tracker.
 * Requests all required runtime permissions (call log, audio media, and location)
 * on app launch and handles incoming `ACTION_SEND` audio share intents.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var callTrackingManager: CallTrackingManager

    @Inject
    lateinit var recordingDiscoveryManager: RecordingDiscoveryManager

    private var pendingSharedAudioUri by mutableStateOf<Uri?>(null)

    private val startupPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        callTrackingManager.onPermissionChanged()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (savedInstanceState == null) {
            requestMissingStartupPermissions()
            handleIncomingShareIntent(intent)
        }

        setContent {
            CallTrackingTheme {
                CallTrackerApp(
                    sharedAudioUri = pendingSharedAudioUri,
                    onSharedUriConsumed = { pendingSharedAudioUri = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        if (uri != null) {
            pendingSharedAudioUri = uri
            intent.action = null
        }
    }

    private fun requestMissingStartupPermissions() {
        val requiredPermissions = listOf(
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.READ_PHONE_NUMBERS,
            recordingDiscoveryManager.requiredAudioPermission(),
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
        val missingPermissions = requiredPermissions.filter { permission ->
            ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED
        }
        if (missingPermissions.isNotEmpty()) {
            startupPermissionsLauncher.launch(missingPermissions.toTypedArray())
        }
    }
}
