package com.mobile.call.tracking.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mobile.call.tracking.domain.model.CallLog
import com.mobile.call.tracking.domain.model.CallType
import com.mobile.call.tracking.domain.model.RecordingStatus
import com.mobile.call.tracking.ui.theme.IncomingGreen
import com.mobile.call.tracking.ui.theme.IncomingGreenContainer
import com.mobile.call.tracking.ui.theme.MissedRed
import com.mobile.call.tracking.ui.theme.MissedRedContainer
import com.mobile.call.tracking.ui.theme.NeutralSlate
import com.mobile.call.tracking.ui.theme.NeutralSlateContainer
import com.mobile.call.tracking.ui.theme.OutgoingBlue
import com.mobile.call.tracking.ui.theme.OutgoingBlueContainer
import com.mobile.call.tracking.ui.theme.RejectedAmber
import com.mobile.call.tracking.ui.theme.RejectedAmberContainer

/**
 * Reusable Material 3 card displaying a single tracked call record.
 */
@Composable
fun CallRecordCard(
    call: CallLog,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visual = remember(call.callType) { callTypeVisual(call.callType) }
    val formattedDate = remember(call.callTimestamp) {
        CallFormatters.formatDateTime(call.callTimestamp)
    }
    val hasRecording = call.recordingStatus == RecordingStatus.RECORDED ||
        call.recordingStatus == RecordingStatus.IMPORTED

    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(visual.containerColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = visual.icon,
                    contentDescription = visual.label,
                    tint = visual.contentColor,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = call.contactName ?: call.phoneNumber ?: "Unknown Number",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = CallFormatters.formatDuration(call.durationSeconds),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (call.contactName != null && call.phoneNumber != null) {
                    Text(
                        text = call.phoneNumber,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val simLabel = call.simSlot?.let { "SIM $it • " }.orEmpty()
                    Text(
                        text = "${visual.label} • $simLabel$formattedDate",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (hasRecording) {
                        Spacer(modifier = Modifier.width(6.dp))
                        RecordingBadge(label = CallFormatters.recordingStatusLabel(call.recordingStatus))
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordingBadge(label: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.GraphicEq,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

data class CallTypeVisual(
    val icon: ImageVector,
    val label: String,
    val contentColor: Color,
    val containerColor: Color
)

fun callTypeVisual(callType: CallType): CallTypeVisual = when (callType) {
    CallType.INCOMING -> CallTypeVisual(
        icon = Icons.AutoMirrored.Filled.CallReceived,
        label = "Incoming",
        contentColor = IncomingGreen,
        containerColor = IncomingGreenContainer
    )

    CallType.OUTGOING -> CallTypeVisual(
        icon = Icons.AutoMirrored.Filled.CallMade,
        label = "Outgoing",
        contentColor = OutgoingBlue,
        containerColor = OutgoingBlueContainer
    )

    CallType.MISSED -> CallTypeVisual(
        icon = Icons.AutoMirrored.Filled.CallMissed,
        label = "Missed",
        contentColor = MissedRed,
        containerColor = MissedRedContainer
    )

    CallType.REJECTED -> CallTypeVisual(
        icon = Icons.Default.CallEnd,
        label = "Rejected",
        contentColor = RejectedAmber,
        containerColor = RejectedAmberContainer
    )

    CallType.UNKNOWN -> CallTypeVisual(
        icon = Icons.Default.Phone,
        label = "Other",
        contentColor = NeutralSlate,
        containerColor = NeutralSlateContainer
    )
}
