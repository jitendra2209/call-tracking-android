package com.mobile.call.tracking.presentation.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mobile.call.tracking.data.remote.api.WebhookEndpointConfig
import com.mobile.call.tracking.domain.model.SimSelection
import com.mobile.call.tracking.presentation.components.CallFormatters
import com.mobile.call.tracking.presentation.components.TwoTabCallPickerDialog
import com.mobile.call.tracking.recording.RecordingPlaybackState
import com.mobile.call.tracking.tracking.SimSlotInfo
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
        onSelectSim = viewModel::setSimSelection,
        onSaveSimNumbers = viewModel::saveSimCustomNumbers,
        onSaveApiConfig = viewModel::saveApiConfig,
        onResetApiConfig = viewModel::resetApiConfig,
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
    onSelectSim: (SimSelection) -> Unit,
    onSaveSimNumbers: (String?, String?) -> Unit,
    onSaveApiConfig: (String, String, String) -> Boolean,
    onResetApiConfig: () -> Unit,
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

            item {
                ApiSettingsCard(
                    savedBaseUrl = uiState.appSettings.apiBaseUrl,
                    savedEndpoint = uiState.appSettings.apiEndpoint,
                    savedAudioUploadEndpoint = uiState.appSettings.audioUploadEndpoint,
                    statusMessage = uiState.recordingStatusMessage,
                    onSaveApiConfig = onSaveApiConfig,
                    onResetApiConfig = onResetApiConfig
                )
            }

            if (uiState.activeSims.isNotEmpty() || uiState.trackingStatus.hasPhoneStatePermission) {
                item {
                    SimSettingsCard(
                        activeSims = uiState.activeSims,
                        selectedSim = uiState.appSettings.selectedSim,
                        savedSim1Number = uiState.appSettings.sim1CustomNumber,
                        savedSim2Number = uiState.appSettings.sim2CustomNumber,
                        onSelectSim = onSelectSim,
                        onSaveSimNumbers = onSaveSimNumbers
                    )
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

@Composable
private fun SimSettingsCard(
    activeSims: List<SimSlotInfo>,
    selectedSim: SimSelection,
    savedSim1Number: String?,
    savedSim2Number: String?,
    onSelectSim: (SimSelection) -> Unit,
    onSaveSimNumbers: (String?, String?) -> Unit
) {
    val sim1 = activeSims.firstOrNull { it.slotNumber == 1 } ?: activeSims.getOrNull(0)
    val sim2 = activeSims.firstOrNull { it.slotNumber == 2 } ?: activeSims.getOrNull(1)
    var sim1Input by remember(savedSim1Number, sim1?.phoneNumber) {
        mutableStateOf(savedSim1Number?.takeIf { it.isNotBlank() } ?: sim1?.phoneNumber.orEmpty())
    }
    var sim2Input by remember(savedSim2Number, sim2?.phoneNumber) {
        mutableStateOf(savedSim2Number?.takeIf { it.isNotBlank() } ?: sim2?.phoneNumber.orEmpty())
    }

    SettingsCard(title = "SIM & Device Number") {
        if (activeSims.size >= 2) {
            Text(
                text = "Active SIMs: ${activeSims.size}. Choose which SIM's calls to track & sync:",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SimRadioRow(
                label = "SIM 1 (${sim1?.displayName ?: "Slot 1"})",
                selected = selectedSim == SimSelection.SIM_1,
                onClick = { onSelectSim(SimSelection.SIM_1) }
            )
            SimRadioRow(
                label = "SIM 2 (${sim2?.displayName ?: "Slot 2"})",
                selected = selectedSim == SimSelection.SIM_2,
                onClick = { onSelectSim(SimSelection.SIM_2) }
            )
            SimRadioRow(
                label = "Both SIMs",
                selected = selectedSim == SimSelection.BOTH,
                onClick = { onSelectSim(SimSelection.BOTH) }
            )
            HorizontalDivider()
        } else if (sim1 != null) {
            PreferenceStatusRow(
                label = "Active SIM",
                value = "SIM 1 (${sim1.displayName})"
            )
            HorizontalDivider()
        }

        OutlinedTextField(
            value = sim1Input,
            onValueChange = { sim1Input = it },
            label = { Text(if (activeSims.size >= 2) "SIM 1 Number (user_number)" else "Your Mobile Number (user_number)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth()
        )
        if (activeSims.size >= 2) {
            OutlinedTextField(
                value = sim2Input,
                onValueChange = { sim2Input = it },
                label = { Text("SIM 2 Number (user_number)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth()
            )
        }
        FilledTonalButton(
            onClick = { onSaveSimNumbers(sim1Input, sim2Input) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Save User Number")
        }
    }
}

@Composable
private fun SimRadioRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 6.dp)
        )
    }
}

@Composable
private fun ApiSettingsCard(
    savedBaseUrl: String,
    savedEndpoint: String,
    savedAudioUploadEndpoint: String,
    statusMessage: String?,
    onSaveApiConfig: (String, String, String) -> Boolean,
    onResetApiConfig: () -> Unit
) {
    var isEditing by remember { mutableStateOf(false) }
    var baseUrlInput by remember(savedBaseUrl) { mutableStateOf(savedBaseUrl) }
    var endpointInput by remember(savedEndpoint) { mutableStateOf(savedEndpoint) }
    var audioEndpointInput by remember(savedAudioUploadEndpoint) {
        mutableStateOf(savedAudioUploadEndpoint)
    }
    var validationError by remember { mutableStateOf<String?>(null) }

    val previewWebhookUrl = WebhookEndpointConfig.buildWebhookUrl(baseUrlInput, endpointInput)
    val previewAudioUrl = WebhookEndpointConfig.buildAudioUploadUrl(baseUrlInput, audioEndpointInput)

    SettingsCard(title = "API Configuration") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Configure backend server URL used for call and audio sync.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            if (!isEditing) {
                TextButton(
                    onClick = {
                        validationError = null
                        isEditing = true
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Edit API URL",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Edit")
                }
            }
        }

        OutlinedTextField(
            value = baseUrlInput,
            onValueChange = {
                baseUrlInput = it
                validationError = null
            },
            label = { Text("Base URL") },
            enabled = isEditing,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = endpointInput,
            onValueChange = {
                endpointInput = it
                validationError = null
            },
            label = { Text("Webhook Endpoint URL") },
            enabled = isEditing,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = audioEndpointInput,
            onValueChange = {
                audioEndpointInput = it
                validationError = null
            },
            label = { Text("Audio Upload Endpoint URL") },
            enabled = isEditing,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth()
        )

        Text(
            text = "Webhook API: $previewWebhookUrl\nAudio Upload API: $previewAudioUrl",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        validationError?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        if (!statusMessage.isNullOrBlank() && validationError == null) {
            Text(
                text = statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (isEditing) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        baseUrlInput = savedBaseUrl
                        endpointInput = savedEndpoint
                        audioEndpointInput = savedAudioUploadEndpoint
                        validationError = null
                        isEditing = false
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cancel")
                }
                FilledTonalButton(
                    onClick = {
                        if (onSaveApiConfig(baseUrlInput, endpointInput, audioEndpointInput)) {
                            baseUrlInput = WebhookEndpointConfig.normalizeBaseUrl(baseUrlInput)
                            endpointInput = WebhookEndpointConfig.normalizeEndpoint(
                                endpointInput,
                                WebhookEndpointConfig.DEFAULT_WEBHOOK_ENDPOINT
                            )
                            audioEndpointInput = WebhookEndpointConfig.normalizeEndpoint(
                                audioEndpointInput,
                                WebhookEndpointConfig.DEFAULT_AUDIO_UPLOAD_ENDPOINT
                            )
                            validationError = null
                            isEditing = false
                        } else {
                            validationError = "Invalid URL. Use http:// or https:// base URL."
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Save")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = {
                        onResetApiConfig()
                        baseUrlInput = WebhookEndpointConfig.DEFAULT_BASE_URL
                        endpointInput = WebhookEndpointConfig.DEFAULT_WEBHOOK_ENDPOINT
                        audioEndpointInput = WebhookEndpointConfig.DEFAULT_AUDIO_UPLOAD_ENDPOINT
                        validationError = null
                        isEditing = false
                    }
                ) {
                    Text("Reset Default")
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun SettingsPreview() {
    CallTrackingTheme(darkTheme = false) {
        SettingsContent(
            uiState = SettingsUiState(),
            onToggleAutoTracking = {},
            onSelectSim = {},
            onSaveSimNumbers = { _, _ -> },
            onSaveApiConfig = { _, _, _ -> true },
            onResetApiConfig = {},
            onTogglePlayPause = {},
            onSeekTo = {},
            onLinkUnassignedRecording = {},
            onDeleteRecording = {}
        )
    }
}
