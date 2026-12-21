package com.mobile.call.tracking.presentation.dashboard

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.PhoneDisabled
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallStatus
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.DashboardStats
import com.mobile.call.tracking.domain.model.DateRangeFilter
import com.mobile.call.tracking.presentation.components.CallFormatters
import com.mobile.call.tracking.presentation.components.CallRecordCard
import com.mobile.call.tracking.presentation.sync.CallSyncUiState
import com.mobile.call.tracking.presentation.sync.CallSyncViewModel
import com.mobile.call.tracking.presentation.sync.SyncButtonPhase
import com.mobile.call.tracking.tracking.TrackingStatus
import com.mobile.call.tracking.ui.theme.CallTrackingTheme
import com.mobile.call.tracking.ui.theme.IncomingGreen
import com.mobile.call.tracking.ui.theme.IncomingGreenContainer
import com.mobile.call.tracking.ui.theme.MissedRed
import com.mobile.call.tracking.ui.theme.MissedRedContainer
import com.mobile.call.tracking.ui.theme.RejectedAmber
import com.mobile.call.tracking.ui.theme.RejectedAmberContainer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun DashboardScreen(
    onCallClick: (String) -> Unit,
    onSeeAllHistoryClick: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DashboardViewModel = hiltViewModel(),
    syncViewModel: CallSyncViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val syncState by syncViewModel.uiState.collectAsStateWithLifecycle()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissionStatus()
    }

    DashboardContent(
        uiState = uiState,
        syncUiState = syncState,
        onRefreshCalls = viewModel::refreshCallHistory,
        onSyncNow = syncViewModel::syncNow,
        onDateRangeSelected = viewModel::setDateRangeFilter,
        onOpenAppSettings = {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            )
            context.startActivity(intent)
        },
        onCallClick = onCallClick,
        onSeeAllHistoryClick = onSeeAllHistoryClick,
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardContent(
    uiState: DashboardUiState,
    syncUiState: CallSyncUiState,
    onRefreshCalls: () -> Unit,
    onSyncNow: () -> Unit,
    onDateRangeSelected: (DateRangeFilter?) -> Unit,
    onOpenAppSettings: () -> Unit,
    onCallClick: (String) -> Unit,
    onSeeAllHistoryClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showDatePicker by remember { mutableStateOf(false) }

    if (showDatePicker) {
        OverviewDateRangePickerDialog(
            initialRange = uiState.selectedDateRange,
            onConfirm = { range ->
                showDatePicker = false
                onDateRangeSelected(range)
            },
            onDismiss = { showDatePicker = false }
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Call Tracker",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                actions = {
                    if (uiState.trackingStatus.hasCallLogPermission) {
                        IconButton(
                            onClick = onRefreshCalls,
                            enabled = !uiState.trackingStatus.isReconciling
                        ) {
                            if (uiState.trackingStatus.isReconciling) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Refresh call history"
                                )
                            }
                        }
                    }
                    SyncAppBarActionCard(
                        phase = syncUiState.syncButtonPhase,
                        onClick = onSyncNow,
                        modifier = Modifier.padding(end = 12.dp)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!uiState.trackingStatus.hasCallLogPermission) {
                item {
                    PermissionWarningCard(
                        icon = Icons.Default.PhoneDisabled,
                        title = "Call Log Permission Required",
                        message = "Tap to open app settings and allow Call Log access to track calls.",
                        onClick = onOpenAppSettings
                    )
                }
            }

            if (!uiState.hasLocationPermission) {
                item {
                    PermissionWarningCard(
                        icon = Icons.Default.LocationOff,
                        title = "Location Permission Not Granted",
                        message = "Call location cannot be captured. Tap to open app settings and allow Location access.",
                        onClick = onOpenAppSettings
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Call Overview",
                        style = MaterialTheme.typography.titleMedium
                    )
                    DateRangeFilterPill(
                        selectedRange = uiState.selectedDateRange,
                        onClick = { showDatePicker = true },
                        onClear = { onDateRangeSelected(null) }
                    )
                }
            }

            item {
                StatsGrid(stats = uiState.stats)
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Recent Call Activity",
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (uiState.stats.recentCalls.isNotEmpty()) {
                        TextButton(onClick = onSeeAllHistoryClick) {
                            Text(text = "View All")
                        }
                    }
                }
            }

            if (uiState.isLoading) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else if (uiState.stats.recentCalls.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = if (uiState.trackingStatus.hasCallLogPermission) {
                                "No call records stored locally yet."
                            } else {
                                "Call Log permission is required to read and store your call history."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(
                    items = uiState.stats.recentCalls,
                    key = { it.eventId }
                ) { call ->
                    CallRecordCard(
                        call = call,
                        onClick = { onCallClick(call.eventId) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DateRangeFilterPill(
    selectedRange: DateRangeFilter?,
    onClick: () -> Unit,
    onClear: () -> Unit
) {
    val label = remember(selectedRange) { formatDateRangeLabel(selectedRange) }
    val isFiltered = selectedRange != null

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (isFiltered) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (isFiltered) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Row(
            modifier = Modifier.padding(
                start = 10.dp,
                end = if (isFiltered) 6.dp else 10.dp,
                top = 6.dp,
                bottom = 6.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.DateRange,
                contentDescription = "Filter overview by date",
                tint = if (isFiltered) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = if (isFiltered) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
            if (isFiltered) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Clear date filter",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(16.dp)
                        .clickable(onClick = onClear)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OverviewDateRangePickerDialog(
    initialRange: DateRangeFilter?,
    onConfirm: (DateRangeFilter?) -> Unit,
    onDismiss: () -> Unit
) {
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = initialRange?.startDate
            ?.atStartOfDay(ZoneOffset.UTC)
            ?.toInstant()
            ?.toEpochMilli(),
        initialSelectedEndDateMillis = initialRange?.endDate
            ?.atStartOfDay(ZoneOffset.UTC)
            ?.toInstant()
            ?.toEpochMilli()
    )
    val today = remember { LocalDate.now() }

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val startMillis = state.selectedStartDateMillis
                    if (startMillis == null) {
                        onConfirm(null)
                    } else {
                        val start = Instant.ofEpochMilli(startMillis)
                            .atZone(ZoneOffset.UTC)
                            .toLocalDate()
                        val end = state.selectedEndDateMillis?.let {
                            Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                        } ?: start
                        val orderedStart = if (start.isAfter(end)) end else start
                        val orderedEnd = if (start.isAfter(end)) start else end
                        onConfirm(DateRangeFilter(orderedStart, orderedEnd))
                    }
                }
            ) {
                Text(text = "Apply")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onConfirm(null) }) {
                    Text(text = "All Dates")
                }
                TextButton(onClick = onDismiss) {
                    Text(text = "Cancel")
                }
            }
        }
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = initialRange?.startDate == today && initialRange.endDate == today,
                    onClick = { onConfirm(DateRangeFilter(today, today)) },
                    label = { Text("Today") }
                )
                FilterChip(
                    selected = initialRange?.startDate == today.minusDays(6) && initialRange.endDate == today,
                    onClick = { onConfirm(DateRangeFilter(today.minusDays(6), today)) },
                    label = { Text("Last 7 Days") }
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            DateRangePicker(
                state = state,
                title = {
                    Text(
                        text = "Select Date or Range",
                        modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 12.dp)
                    )
                },
                showModeToggle = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp)
            )
        }
    }
}

private fun formatDateRangeLabel(range: DateRangeFilter?): String {
    if (range == null) return "All Dates"
    val shortFormatter = DateTimeFormatter.ofPattern("dd MMM", Locale.getDefault())
    val fullFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.getDefault())
    val currentYear = LocalDate.now().year
    return if (range.isSingleDay) {
        if (range.startDate.year == currentYear) {
            range.startDate.format(shortFormatter)
        } else {
            range.startDate.format(fullFormatter)
        }
    } else {
        "${range.startDate.format(shortFormatter)} - ${range.endDate.format(shortFormatter)}"
    }
}

@Composable
private fun SyncAppBarActionCard(
    phase: SyncButtonPhase,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = when (phase) {
        SyncButtonPhase.IDLE -> MaterialTheme.colorScheme.primaryContainer
        SyncButtonPhase.SYNCING -> MaterialTheme.colorScheme.surfaceContainerHigh
        SyncButtonPhase.SUCCESS -> IncomingGreenContainer
        SyncButtonPhase.FAILED -> MissedRedContainer
    }
    val contentColor = when (phase) {
        SyncButtonPhase.IDLE -> MaterialTheme.colorScheme.primary
        SyncButtonPhase.SYNCING -> MaterialTheme.colorScheme.primary
        SyncButtonPhase.SUCCESS -> IncomingGreen
        SyncButtonPhase.FAILED -> MissedRed
    }
    val borderColor = when (phase) {
        SyncButtonPhase.IDLE -> MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
        SyncButtonPhase.SYNCING -> MaterialTheme.colorScheme.outlineVariant
        SyncButtonPhase.SUCCESS -> IncomingGreen.copy(alpha = 0.4f)
        SyncButtonPhase.FAILED -> MissedRed.copy(alpha = 0.4f)
    }

    Surface(
        onClick = onClick,
        enabled = phase == SyncButtonPhase.IDLE,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            when (phase) {
                SyncButtonPhase.IDLE -> {
                    Icon(
                        imageVector = Icons.Default.CloudSync,
                        contentDescription = "Sync Now",
                        tint = contentColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Sync Now",
                        style = MaterialTheme.typography.labelLarge,
                        color = contentColor,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                SyncButtonPhase.SYNCING -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = contentColor
                    )
                    Text(
                        text = "Syncing",
                        style = MaterialTheme.typography.labelLarge,
                        color = contentColor,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                SyncButtonPhase.SUCCESS -> {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Synced",
                        tint = contentColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Synced",
                        style = MaterialTheme.typography.labelLarge,
                        color = contentColor,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                SyncButtonPhase.FAILED -> {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = "Sync failed",
                        tint = contentColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Failed",
                        style = MaterialTheme.typography.labelLarge,
                        color = contentColor,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionWarningCard(
    icon: ImageVector,
    title: String,
    message: String,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = RejectedAmberContainer
        ),
        border = BorderStroke(1.dp, RejectedAmber.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = RejectedAmber
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun StatsGrid(stats: DashboardStats) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StatCard(
                title = "Total Calls",
                value = stats.totalCalls.toString(),
                icon = Icons.Default.Call,
                iconTint = MaterialTheme.colorScheme.primary,
                iconBackground = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.weight(1f)
            )
            StatCard(
                title = "Today",
                value = stats.todaysCalls.toString(),
                icon = Icons.Default.Today,
                iconTint = MaterialTheme.colorScheme.secondary,
                iconBackground = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StatCard(
                title = "Incoming",
                value = stats.incomingCalls.toString(),
                icon = Icons.AutoMirrored.Filled.CallReceived,
                iconTint = IncomingGreen,
                iconBackground = IncomingGreenContainer,
                modifier = Modifier.weight(1f)
            )
            StatCard(
                title = "Outgoing",
                value = stats.outgoingCalls.toString(),
                icon = Icons.AutoMirrored.Filled.CallMade,
                iconTint = MaterialTheme.colorScheme.primary,
                iconBackground = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StatCard(
                title = "Missed",
                value = stats.missedCalls.toString(),
                icon = Icons.AutoMirrored.Filled.CallMissed,
                iconTint = MissedRed,
                iconBackground = MissedRedContainer,
                modifier = Modifier.weight(1f)
            )
            StatCard(
                title = "Total Duration",
                value = CallFormatters.formatTotalDuration(stats.totalDurationSeconds),
                icon = Icons.Default.AccessTime,
                iconTint = MaterialTheme.colorScheme.secondary,
                iconBackground = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun StatCard(
    title: String,
    value: String,
    icon: ImageVector,
    iconTint: Color,
    iconBackground: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(iconBackground),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun DashboardContentPreview() {
    CallTrackingTheme(darkTheme = false) {
        DashboardContent(
            uiState = DashboardUiState(
                isLoading = false,
                trackingStatus = TrackingStatus(
                    hasCallLogPermission = true,
                    isAutoTrackingEnabled = true,
                    isObserverRegistered = true,
                    lastSuccessfulSyncMillis = 1_700_000_000_000L
                ),
                hasLocationPermission = false,
                stats = DashboardStats(
                    totalCalls = 24,
                    incomingCalls = 11,
                    outgoingCalls = 9,
                    missedCalls = 4,
                    totalDurationSeconds = 1860L,
                    todaysCalls = 3,
                    recentCalls = listOf(
                        CallLog(
                            eventId = "1",
                            phoneNumber = "+1 555 0100",
                            contactName = "Alex Morgan",
                            callType = CallType.INCOMING,
                            callStatus = CallStatus.COMPLETED,
                            callTimestamp = 1_700_000_000_000L,
                            durationSeconds = 125L,
                            createdAt = 1_700_000_000_000L
                        )
                    )
                )
            ),
            syncUiState = CallSyncUiState(),
            onRefreshCalls = {},
            onSyncNow = {},
            onDateRangeSelected = {},
            onOpenAppSettings = {},
            onCallClick = {},
            onSeeAllHistoryClick = {}
        )
    }
}
