package com.mobile.call.tracking.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallType

/**
 * Reusable dialog displaying only Incoming and Outgoing calls in two separate tabs
 * so the user can attach a recording cleanly without missed/rejected clutter.
 */
@Composable
fun TwoTabCallPickerDialog(
    title: String,
    calls: List<CallLog>,
    subtitle: String? = null,
    onCallSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val incomingCalls = remember(calls) {
        calls.filter { it.callType == CallType.INCOMING }
    }
    val outgoingCalls = remember(calls) {
        calls.filter { it.callType == CallType.OUTGOING }
    }

    val defaultTab = remember(incomingCalls, outgoingCalls) {
        val newestIncoming = incomingCalls.firstOrNull()?.callTimestamp ?: -1L
        val newestOutgoing = outgoingCalls.firstOrNull()?.callTimestamp ?: -1L
        if (newestOutgoing > newestIncoming) 1 else 0
    }
    var selectedTab by remember(defaultTab) { mutableIntStateOf(defaultTab) }
    val visibleCalls = if (selectedTab == 0) incomingCalls else outgoingCalls

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (incomingCalls.isEmpty() && outgoingCalls.isEmpty()) {
                    Text(
                        text = "No incoming or outgoing calls found yet. Sync call history first, then try again."
                    )
                } else {
                    PrimaryTabRow(selectedTabIndex = selectedTab) {
                        Tab(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            text = { Text(text = "Incoming (${incomingCalls.size})") }
                        )
                        Tab(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            text = { Text(text = "Outgoing (${outgoingCalls.size})") }
                        )
                    }

                    if (visibleCalls.isEmpty()) {
                        Text(
                            text = if (selectedTab == 0) {
                                "No incoming calls found."
                            } else {
                                "No outgoing calls found."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp)
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 320.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(visibleCalls, key = { it.eventId }) { call ->
                                Card(
                                    onClick = { onCallSelected(call.eventId) },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = call.contactName ?: call.phoneNumber ?: "Unknown Number",
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            text = "${CallFormatters.formatDateTime(call.callTimestamp)} • ${CallFormatters.formatDuration(call.durationSeconds)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Cancel")
            }
        }
    )
}
