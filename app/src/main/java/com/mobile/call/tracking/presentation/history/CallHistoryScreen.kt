package com.mobile.call.tracking.presentation.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallStatus
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.DateRangeFilter
import com.mobile.call.tracking.presentation.components.CallRecordCard
import com.mobile.call.tracking.presentation.components.DateRangeFilterPill
import com.mobile.call.tracking.presentation.components.DateRangePickerModal
import com.mobile.call.tracking.ui.theme.CallTrackingTheme

@Composable
fun CallHistoryScreen(
    onCallClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CallHistoryViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    CallHistoryContent(
        uiState = uiState,
        onSearchQueryChanged = viewModel::onSearchQueryChanged,
        onFilterSelected = viewModel::onFilterSelected,
        onDateRangeSelected = viewModel::setDateRangeFilter,
        onRefresh = viewModel::refresh,
        onCallClick = onCallClick,
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallHistoryContent(
    uiState: CallHistoryUiState,
    onSearchQueryChanged: (String) -> Unit,
    onFilterSelected: (CallHistoryFilter) -> Unit,
    onDateRangeSelected: (DateRangeFilter?) -> Unit,
    onRefresh: () -> Unit,
    onCallClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showDatePicker by remember { mutableStateOf(false) }

    if (showDatePicker) {
        DateRangePickerModal(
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
                        text = "Call History (${uiState.calls.size})",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                actions = {
                    DateRangeFilterPill(
                        selectedRange = uiState.selectedDateRange,
                        onClick = { showDatePicker = true },
                        onClear = { onDateRangeSelected(null) },
                        modifier = Modifier.padding(end = 4.dp)
                    )
                    IconButton(
                        onClick = onRefresh,
                        enabled = !uiState.isRefreshing
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh call history"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchQueryChanged,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                placeholder = { Text(text = "Search contact name or number") },
                leadingIcon = {
                    Icon(imageVector = Icons.Default.Search, contentDescription = null)
                },
                trailingIcon = {
                    if (uiState.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChanged("") }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear search"
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(CallHistoryFilter.entries) { filter ->
                    FilterChip(
                        selected = uiState.selectedFilter == filter,
                        onClick = { onFilterSelected(filter) },
                        label = { Text(text = filter.label) }
                    )
                }
            }

            PullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = onRefresh,
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f)
            ) {
                when {
                    uiState.isLoading -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }

                    uiState.errorMessage != null -> {
                        HistoryStateCard(
                            title = "Could Not Load Calls",
                            message = uiState.errorMessage,
                            actionLabel = "Retry",
                            onAction = onRefresh
                        )
                    }

                    uiState.calls.isEmpty() -> {
                        val isFiltered = uiState.searchQuery.isNotBlank() ||
                            uiState.selectedFilter != CallHistoryFilter.ALL ||
                            uiState.selectedDateRange != null
                        HistoryStateCard(
                            title = if (isFiltered) "No Matching Calls" else "No Call History Yet",
                            message = when {
                                isFiltered ->
                                    "Try clearing your search or selecting a different filter."
                                uiState.hasCallLogPermission ->
                                    "Pull down or tap Refresh to sync recent calls from your device."
                                else ->
                                    "Grant Call Log permission on the Home or Settings tab to import calls."
                            },
                            actionLabel = if (!isFiltered && uiState.hasCallLogPermission) "Refresh" else null,
                            onAction = onRefresh
                        )
                    }

                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(
                                items = uiState.calls,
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
        }
    }
}

@Composable
private fun HistoryStateCard(
    title: String,
    message: String,
    actionLabel: String?,
    onAction: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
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
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (actionLabel != null) {
                    Button(onClick = onAction) {
                        Text(text = actionLabel)
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun CallHistoryPreview() {
    CallTrackingTheme(darkTheme = false) {
        CallHistoryContent(
            uiState = CallHistoryUiState(
                isLoading = false,
                hasCallLogPermission = true,
                calls = listOf(
                    CallLog(
                        eventId = "1",
                        phoneNumber = "+1 555 0100",
                        contactName = "Alex Morgan",
                        callType = CallType.OUTGOING,
                        callStatus = CallStatus.COMPLETED,
                        callTimestamp = 1_700_000_000_000L,
                        durationSeconds = 90L,
                        createdAt = 1_700_000_000_000L
                    )
                )
            ),
            onSearchQueryChanged = {},
            onFilterSelected = {},
            onDateRangeSelected = {},
            onRefresh = {},
            onCallClick = {}
        )
    }
}
