package com.mobile.call.tracking

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.mobile.call.tracking.presentation.home.HomeScreen
import com.mobile.call.tracking.ui.theme.CallTrackingTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * Single-activity Compose host for Call Tracker.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CallTrackingTheme {
                HomeScreen()
            }
        }
    }
}
