package com.mobile.call.tracking.presentation.details

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallStatus
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.RecordingStatus
import com.mobile.call.tracking.domain.model.SyncStatus
import com.mobile.call.tracking.presentation.components.CallFormatters
import com.mobile.call.tracking.presentation.components.callTypeVisual
import com.mobile.call.tracking.recording.RecordingPlaybackState
import com.mobile.call.tracking.ui.theme.CallTrackingTheme

@Composable
fun CallDetailsScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CallDetailsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importRecording(uri)
        }
    }

    CallDetailsContent(
        uiState = uiState,
        onNavigateBack = onNavigateBack,
        onScanDeviceRecordings = viewModel::scanDeviceRecordings,
        onImportRecording = {
            openDocumentLauncher.launch(
                arrayOf("audio/*", "video/3gpp", "video/3gpp2", "application/ogg")
            )
        },
        onRetrySync = viewModel::retrySync,
        onConsumeSyncError = viewModel::consumeErrorSnackbar,
        onTogglePlayPause = viewModel::togglePlayPause,
        onSeekTo = viewModel::seekTo,
        onDeleteRecording = viewModel::deleteRecording,
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallDetailsContent(
    uiState: CallDetailsUiState,
    onNavigateBack: () -> Unit,
    onScanDeviceRecordings: () -> Unit,
    onImportRecording: () -> Unit,
    onRetrySync: () -> Unit,
    onTogglePlayPause: (RecordingItemUi) -> Unit,
    onSeekTo: (Long) -> Unit,
    onDeleteRecording: (String) -> Unit,
    modifier: Modifier = Modifier,
    onConsumeSyncError: () -> Unit = {}
) {
    var pendingDeleteRecordingId by remember { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.errorSnackbarMessage) {
        val errorMessage = uiState.errorSnackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(errorMessage)
        onConsumeSyncError()
    }

    pendingDeleteRecordingId?.let { recordingId ->
        AlertDialog(
            onDismissRequest = { pendingDeleteRecordingId = null },
            title = { Text(text = "Delete Recording?") },
            text = {
                Text(
                    text = "This removes Call Tracking's private copy and metadata. Your original dialer recording on device storage is not deleted."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteRecordingId = null
                        onDeleteRecording(recordingId)
                    }
                ) {
                    Text(text = "Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteRecordingId = null }) {
                    Text(text = "Cancel")
                }
            }
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        },
        topBar = {
            TopAppBar(
                title = { Text(text = "Call Details") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        when {
            uiState.isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            uiState.call == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Call record not found in local database.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            else -> {
                val call = uiState.call
                val visual = remember(call.callType) { callTypeVisual(call.callType) }
                val hasInaccessibleRecording = uiState.recordings.any { !it.hasValidFile }
                val hasPendingOrFailedSync = !call.synced ||
                    uiState.recordings.any { !it.recording.recordingSynced }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surface
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(CircleShape)
                                        .background(visual.containerColor),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = visual.icon,
                                        contentDescription = visual.label,
                                        tint = visual.contentColor,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = call.contactName ?: "Unknown Contact",
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                    Text(
                                        text = call.phoneNumber ?: "Number unavailable",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    item {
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
                                    text = "Call Metadata",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                DetailRow("Call Type", CallFormatters.callTypeLabel(call.callType))
                                HorizontalDivider()
                                DetailRow("Call Status", CallFormatters.callStatusLabel(call.callStatus))
                                HorizontalDivider()
                                DetailRow("User Number", call.userNumber ?: "Unavailable")
                                call.simSlot?.let { slot ->
                                    HorizontalDivider()
                                    DetailRow("SIM", "SIM $slot")
                                }
                                call.countryCode?.let { code ->
                                    HorizontalDivider()
                                    DetailRow("Country Code", "+$code")
                                }
                                HorizontalDivider()
                                DetailRow("Date & Time", CallFormatters.formatDateTime(call.callTimestamp))
                                HorizontalDivider()
                                DetailRow("Duration", CallFormatters.formatDuration(call.durationSeconds))
                                HorizontalDivider()
                                DetailRow(
                                    "Recording",
                                    when {
                                        hasInaccessibleRecording -> "Unavailable (cannot be accessed)"
                                        uiState.recordings.isEmpty() -> "No recording available"
                                        else -> CallFormatters.recordingStatusLabel(call.recordingStatus)
                                    }
                                )
                            }
                        }
                    }

                    item {
                        LocationDetailsCard(call = call)
                    }

                    item {
                        SyncDetailsCard(
                            call = call,
                            recordings = uiState.recordings,
                            hasPendingOrFailedSync = hasPendingOrFailedSync,
                            isRetryingSync = uiState.isRetryingSync,
                            onRetrySync = onRetrySync
                        )
                    }

                    item {
                        Text(
                            text = "Recording",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }

                    if (uiState.recordings.isEmpty()) {
                        item {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "No recording available",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = "If you recorded this call with your phone's default dialer, tap Scan or Import File to attach it.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        FilledTonalButton(
                                            onClick = onScanDeviceRecordings,
                                            enabled = !uiState.isScanningOrImporting,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.FolderOpen,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(text = "Scan")
                                        }
                                        OutlinedButton(
                                            onClick = onImportRecording,
                                            enabled = !uiState.isScanningOrImporting,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.AudioFile,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(text = "Import File")
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        items(
                            items = uiState.recordings,
                            key = { it.recording.recordingId }
                        ) { item ->
                            RecordingDetailCard(
                                item = item,
                                playbackState = uiState.playbackState,
                                isDeleting = uiState.isDeleting,
                                onTogglePlayPause = { onTogglePlayPause(item) },
                                onSeekTo = onSeekTo,
                                onRequestDelete = {
                                    pendingDeleteRecordingId = item.recording.recordingId
                                }
                            )
                        }
                    }

                    uiState.actionMessage?.let { message ->
                        item {
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocationDetailsCard(call: CallLog) {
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Call Location",
                style = MaterialTheme.typography.titleMedium
            )
            if (call.latitude != null && call.longitude != null) {
                DetailRow(
                    "Coordinates",
                    String.format("%.6f, %.6f", call.latitude, call.longitude)
                )
                HorizontalDivider()
                DetailRow(
                    "Location",
                    call.locationName ?: "Place name unavailable"
                )
                call.locationCapturedAt?.let { capturedAt ->
                    HorizontalDivider()
                    DetailRow("Captured At", CallFormatters.formatDateTime(capturedAt))
                }
            } else {
                Text(
                    text = "Location unavailable for this call.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SyncDetailsCard(
    call: CallLog,
    recordings: List<RecordingItemUi>,
    hasPendingOrFailedSync: Boolean,
    isRetryingSync: Boolean,
    onRetrySync: () -> Unit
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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Synchronization Status",
                style = MaterialTheme.typography.titleMedium
            )
            DetailRow(
                "Metadata Sync",
                CallFormatters.syncStatusLabel(call.syncStatus),
                isError = call.syncStatus == SyncStatus.FAILED
            )
            call.lastSyncAttempt?.let { attempt ->
                HorizontalDivider()
                DetailRow("Last Attempt", CallFormatters.formatDateTime(attempt))
            }
            call.syncError?.let { error ->
                Text(
                    text = "Metadata error: $error",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (recordings.isNotEmpty()) {
                HorizontalDivider()
                recordings.forEach { item ->
                    val rec = item.recording
                    DetailRow(
                        "Recording Sync",
                        CallFormatters.syncStatusLabel(rec.recordingSyncStatus),
                        isError = rec.recordingSyncStatus == SyncStatus.FAILED
                    )
                    rec.recordingFileName?.let { fileName ->
                        DetailRow("Reference Name", fileName)
                    }
                    rec.recordingSyncError?.let { error ->
                        Text(
                            text = "Recording error: $error",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            if (hasPendingOrFailedSync) {
                FilledTonalButton(
                    onClick = onRetrySync,
                    enabled = !isRetryingSync,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isRetryingSync) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = "Retrying Sync...")
                    } else {
                        Icon(
                            imageVector = Icons.Default.CloudSync,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = "Retry Sync")
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingDetailCard(
    item: RecordingItemUi,
    playbackState: RecordingPlaybackState,
    isDeleting: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onRequestDelete: () -> Unit
) {
    val recording = item.recording
    val isActiveRecording = playbackState.activeRecordingId == recording.recordingId
    val durationMs = if (isActiveRecording && playbackState.durationMs > 0L) {
        playbackState.durationMs
    } else {
        (recording.durationSeconds * 1_000L).coerceAtLeast(0L)
    }
    val positionMs = if (isActiveRecording) {
        playbackState.currentPositionMs.coerceIn(0L, durationMs.coerceAtLeast(1L))
    } else {
        0L
    }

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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!recording.displayName.isNullOrBlank()) {
                DetailRow("File", recording.displayName)
                HorizontalDivider()
            }
            DetailRow("Source", CallFormatters.recordingSourceLabel(recording.recordingSource))
            HorizontalDivider()
            DetailRow("Duration", CallFormatters.formatDuration(recording.durationSeconds))
            HorizontalDivider()
            DetailRow("File Size", CallFormatters.formatFileSize(recording.fileSize))
            HorizontalDivider()
            DetailRow("MIME Type", recording.mimeType)

            if (item.hasValidFile) {
                if (durationMs > 0L || isActiveRecording) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Slider(
                            value = positionMs.toFloat(),
                            onValueChange = { value ->
                                if (isActiveRecording) {
                                    onSeekTo(value.toLong())
                                }
                            },
                            valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                            enabled = isActiveRecording && durationMs > 0L
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = CallFormatters.formatMillisClock(positionMs),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = CallFormatters.formatMillisClock(durationMs),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onTogglePlayPause,
                        modifier = Modifier.weight(1f)
                    ) {
                        val playingThis = isActiveRecording && playbackState.isPlaying
                        Icon(
                            imageVector = if (playingThis) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = if (playingThis) "Pause" else "Play Recording")
                    }

                    OutlinedButton(
                        onClick = onRequestDelete,
                        enabled = !isDeleting
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete recording",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }

                if (isActiveRecording && playbackState.errorMessage != null) {
                    Text(
                        text = playbackState.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            } else {
                Text(
                    text = "Recording unavailable: the file is missing or cannot be accessed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                OutlinedButton(
                    onClick = onRequestDelete,
                    enabled = !isDeleting,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "Remove Unavailable Entry")
                }
            }
        }
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    isError: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.4f)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.6f)
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun CallDetailsPreview() {
    CallTrackingTheme(darkTheme = false) {
        CallDetailsContent(
            uiState = CallDetailsUiState(
                isLoading = false,
                call = CallLog(
                    eventId = "1",
                    phoneNumber = "+1 555 0100",
                    contactName = "Alex Morgan",
                    callType = CallType.INCOMING,
                    callStatus = CallStatus.COMPLETED,
                    callTimestamp = 1_700_000_000_000L,
                    durationSeconds = 185L,
                    recordingStatus = RecordingStatus.NONE,
                    createdAt = 1_700_000_000_000L
                )
            ),
            onNavigateBack = {},
            onScanDeviceRecordings = {},
            onImportRecording = {},
            onRetrySync = {},
            onTogglePlayPause = {},
            onSeekTo = {},
            onDeleteRecording = {}
        )
    }
}
