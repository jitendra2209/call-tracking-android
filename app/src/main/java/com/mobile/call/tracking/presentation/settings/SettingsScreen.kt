package com.mobile.call.tracking.presentation.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mobile.call.tracking.presentation.components.CallFormatters
import com.mobile.call.tracking.presentation.components.TwoTabCallPickerDialog
import com.mobile.call.tracking.recording.RecordingPlaybackState
import com.mobile.call.tracking.ui.theme.CallTrackingTheme

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var pendingAssignRecordingId by remember { mutableStateOf<String?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissions()
    }

    pendingAssignRecordingId?.let { recordingId ->
        TwoTabCallPickerDialog(
            title = "Link Unassigned Recording to Call",
            calls = uiState.recentCallsForImport,
            onCallSelected = { callEventId ->
                pendingAssignRecordingId = null
                viewModel.assignUnassignedRecording(recordingId, callEventId)
            },
            onDismiss = { pendingAssignRecordingId = null }
        )
    }

    SettingsContent(
        uiState = uiState,
        onToggleAutoTracking = viewModel::setAutoTrackingEnabled,
        onTogglePlayPause = viewModel::togglePlayPause,
        onSeekTo = viewModel::seekTo,
        onLinkUnassignedRecording = { pendingAssignRecordingId = it },
        onDeleteRecording = viewModel::deleteRecording,
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsContent(
    uiState: SettingsUiState,
    onToggleAutoTracking: (Boolean) -> Unit,
    onTogglePlayPause: (UnassignedRecordingUi) -> Unit,
    onSeekTo: (Long) -> Unit,
    onLinkUnassignedRecording: (String) -> Unit,
    onDeleteRecording: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tracking = uiState.trackingStatus

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(text = "Settings", style = MaterialTheme.typography.titleLarge) },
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
            item {
                SettingsCard(title = "Call Tracking & Permissions") {
                    PreferenceStatusRow(
                        label = "Call-log permission",
                        value = if (tracking.hasCallLogPermission) "Granted" else "Not granted",
                        isError = !tracking.hasCallLogPermission
                    )
                    HorizontalDivider()
                    PreferenceStatusRow(
                        label = "Tracking status",
                        value = when {
                            !tracking.hasCallLogPermission -> "Waiting for permission"
                            !tracking.isAutoTrackingEnabled -> "Disabled"
                            tracking.isObserverRegistered -> "Observer active"
                            else -> "Background active"
                        }
                    )
                    HorizontalDivider()
                    PreferenceStatusRow(
                        label = "Last call sync",
                        value = CallFormatters.formatOptionalDateTime(tracking.lastSuccessfulSyncMillis)
                    )
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto tracking",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Automatically keep call history synced in the background.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = uiState.appSettings.autoTrackingEnabled,
                            onCheckedChange = onToggleAutoTracking
                        )
                    }
                }
            }

            if (uiState.unassignedRecordings.isNotEmpty()) {
                item {
                    Text(
                        text = "Unassigned Recordings (${uiState.unassignedRecordings.size})",
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                items(
                    items = uiState.unassignedRecordings,
                    key = { it.recording.recordingId }
                ) { item ->
                    UnassignedRecordingCard(
                        item = item,
                        playbackState = uiState.playbackState,
                        canLinkToCall = uiState.recentCallsForImport.isNotEmpty(),
                        onTogglePlayPause = { onTogglePlayPause(item) },
                        onSeekTo = onSeekTo,
                        onLinkClick = { onLinkUnassignedRecording(item.recording.recordingId) },
                        onDeleteClick = { onDeleteRecording(item.recording.recordingId) }
                    )
                }
            }

            item {
                SettingsCard(title = "About") {
                    PreferenceStatusRow(
                        label = "App version",
                        value = uiState.appVersionName
                    )
                }
            }
        }
    }
}

@Composable
private fun UnassignedRecordingCard(
    item: UnassignedRecordingUi,
    playbackState: RecordingPlaybackState,
    canLinkToCall: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onLinkClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val recording = item.recording
    val isActive = playbackState.activeRecordingId == recording.recordingId
    val durationMs = if (isActive && playbackState.durationMs > 0L) {
        playbackState.durationMs
    } else {
        (recording.durationSeconds * 1_000L).coerceAtLeast(0L)
    }
    val positionMs = if (isActive) {
        playbackState.currentPositionMs.coerceIn(0L, durationMs.coerceAtLeast(1L))
    } else {
        0L
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = recording.displayName ?: "Discovered Recording",
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${CallFormatters.formatDateTime(recording.createdAt)} • ${CallFormatters.formatDuration(recording.durationSeconds)} • ${CallFormatters.formatFileSize(recording.fileSize)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (item.hasValidFile && (durationMs > 0L || isActive)) {
                Slider(
                    value = positionMs.toFloat(),
                    onValueChange = { value -> if (isActive) onSeekTo(value.toLong()) },
                    valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                    enabled = isActive && durationMs > 0L
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (item.hasValidFile) {
                    FilledTonalButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier.weight(1f)
                    ) {
                        val playing = isActive && playbackState.isPlaying
                        Icon(
                            imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = if (playing) "Pause" else "Play")
                    }
                } else {
                    Text(
                        text = "File unavailable",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (canLinkToCall) {
                    OutlinedButton(onClick = onLinkClick) {
                        Icon(
                            imageVector = Icons.Default.Link,
                            contentDescription = "Link to call",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(text = "Link")
                    }
                }

                IconButton(onClick = onDeleteClick) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete recording",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium
            )
            content()
        }
    }
}

@Composable
private fun PreferenceStatusRow(
    label: String,
    value: String,
    isError: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.45f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = if (isError) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun SettingsPreview() {
    CallTrackingTheme(darkTheme = false) {
        SettingsContent(
            uiState = SettingsUiState(),
            onToggleAutoTracking = {},
            onTogglePlayPause = {},
            onSeekTo = {},
            onLinkUnassignedRecording = {},
            onDeleteRecording = {}
        )
    }
}
