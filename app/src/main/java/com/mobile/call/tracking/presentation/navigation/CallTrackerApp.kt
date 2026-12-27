package com.mobile.call.tracking.presentation.navigation

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mobile.call.tracking.presentation.components.SimSelectionDialog
import com.mobile.call.tracking.presentation.components.TwoTabCallPickerDialog
import com.mobile.call.tracking.presentation.dashboard.DashboardScreen
import com.mobile.call.tracking.presentation.details.CallDetailsScreen
import com.mobile.call.tracking.presentation.details.CallDetailsViewModel
import com.mobile.call.tracking.presentation.history.CallHistoryScreen
import com.mobile.call.tracking.presentation.settings.SettingsScreen

object CallTrackerRoutes {
    const val DASHBOARD = "dashboard"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val CALL_DETAILS = "call_details/{${CallDetailsViewModel.ARG_EVENT_ID}}"

    fun callDetails(eventId: String): String =
        "call_details/${Uri.encode(eventId)}"
}

private enum class TopLevelDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    HOME(CallTrackerRoutes.DASHBOARD, "Home", Icons.Default.Home),
    HISTORY(CallTrackerRoutes.HISTORY, "History", Icons.Default.History),
    SETTINGS(CallTrackerRoutes.SETTINGS, "Settings", Icons.Default.Settings)
}

@Composable
fun CallTrackerApp(
    sharedAudioUri: Uri? = null,
    onSharedUriConsumed: () -> Unit = {},
    shareImportViewModel: ShareImportViewModel = hiltViewModel(),
    simSelectionViewModel: SimSelectionViewModel = hiltViewModel()
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val shareUiState by shareImportViewModel.uiState.collectAsStateWithLifecycle()
    val simUiState by simSelectionViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        simSelectionViewModel.refreshSims()
    }

    if (simUiState.shouldShowDialog) {
        SimSelectionDialog(
            activeSims = simUiState.activeSims,
            initialSelection = simUiState.currentSelection,
            onConfirm = simSelectionViewModel::confirmSimSelection
        )
    }

    LaunchedEffect(sharedAudioUri) {
        if (sharedAudioUri != null) {
            shareImportViewModel.handleSharedAudio(sharedAudioUri)
            onSharedUriConsumed()
        }
    }

    LaunchedEffect(shareUiState) {
        when (val state = shareUiState) {
            is ShareImportUiState.Attached -> {
                navController.navigate(CallTrackerRoutes.callDetails(state.callEventId)) {
                    launchSingleTop = true
                }
                shareImportViewModel.consumeResult()
                snackbarHostState.showSnackbar(state.message)
            }

            is ShareImportUiState.Error -> {
                shareImportViewModel.consumeResult()
                snackbarHostState.showSnackbar(state.message)
            }

            else -> Unit
        }
    }

    when (val state = shareUiState) {
        ShareImportUiState.Importing -> {
            AlertDialog(
                onDismissRequest = {},
                title = { Text(text = "Importing Recording") },
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(text = "Saving shared audio and matching call...")
                    }
                },
                confirmButton = {}
            )
        }

        is ShareImportUiState.NeedsCallSelection -> {
            TwoTabCallPickerDialog(
                title = "Select Call for Recording",
                subtitle = state.originalDisplayName?.let { "File: $it" },
                calls = state.recentCalls,
                onCallSelected = shareImportViewModel::selectCallForPendingImport,
                onDismiss = shareImportViewModel::cancelPendingImport
            )
        }

        else -> Unit
    }

    val showBottomBar = TopLevelDestination.entries.any { tab ->
        currentDestination?.hierarchy?.any { it.route == tab.route } == true
    }

    val navigateToTopLevel: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    TopLevelDestination.entries.forEach { destination ->
                        val selected = currentDestination?.hierarchy?.any {
                            it.route == destination.route
                        } == true

                        NavigationBarItem(
                            selected = selected,
                            onClick = { navigateToTopLevel(destination.route) },
                            icon = {
                                Icon(
                                    imageVector = destination.icon,
                                    contentDescription = destination.label
                                )
                            },
                            label = { Text(text = destination.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = CallTrackerRoutes.DASHBOARD,
            modifier = Modifier
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            composable(CallTrackerRoutes.DASHBOARD) {
                DashboardScreen(
                    onCallClick = { eventId ->
                        navController.navigate(CallTrackerRoutes.callDetails(eventId))
                    },
                    onSeeAllHistoryClick = {
                        navigateToTopLevel(CallTrackerRoutes.HISTORY)
                    }
                )
            }

            composable(CallTrackerRoutes.HISTORY) {
                CallHistoryScreen(
                    onCallClick = { eventId ->
                        navController.navigate(CallTrackerRoutes.callDetails(eventId))
                    }
                )
            }

            composable(CallTrackerRoutes.SETTINGS) {
                SettingsScreen()
            }

            composable(
                route = CallTrackerRoutes.CALL_DETAILS,
                arguments = listOf(
                    navArgument(CallDetailsViewModel.ARG_EVENT_ID) {
                        type = NavType.StringType
                    }
                )
            ) {
                CallDetailsScreen(
                    onNavigateBack = { navController.popBackStack() }
                )
            }
        }
    }
}
