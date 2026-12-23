package com.mobile.call.tracking.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mobile.call.tracking.domain.model.DateRangeFilter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun DateRangeFilterPill(
    selectedRange: DateRangeFilter?,
    onClick: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = remember(selectedRange) { formatDateRangeLabel(selectedRange) }
    val isFiltered = selectedRange != null

    Surface(
        onClick = onClick,
        modifier = modifier,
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
                contentDescription = "Filter by date",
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
fun DateRangePickerModal(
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
