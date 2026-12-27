package com.mobile.call.tracking.presentation.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mobile.call.tracking.domain.model.SimSelection
import com.mobile.call.tracking.tracking.SimSlotInfo

@Composable
fun SimSelectionDialog(
    activeSims: List<SimSlotInfo>,
    initialSelection: SimSelection,
    onConfirm: (selection: SimSelection, sim1Number: String?, sim2Number: String?) -> Unit
) {
    val sim1 = activeSims.firstOrNull { it.slotNumber == 1 } ?: activeSims.getOrNull(0)
    val sim2 = activeSims.firstOrNull { it.slotNumber == 2 } ?: activeSims.getOrNull(1)

    var selected by remember(initialSelection) { mutableStateOf(initialSelection) }
    var sim1Input by remember(sim1?.phoneNumber) { mutableStateOf(sim1?.phoneNumber.orEmpty()) }
    var sim2Input by remember(sim2?.phoneNumber) { mutableStateOf(sim2?.phoneNumber.orEmpty()) }

    AlertDialog(
        onDismissRequest = {},
        title = {
            Text(
                text = "Dual SIM Detected",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Choose which SIM's calls and recordings should be tracked, displayed, and synced to the server.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                SimOptionRow(
                    title = buildSimTitle(1, sim1),
                    subtitle = sim1?.phoneNumber?.takeIf { it.isNotBlank() }
                        ?: "Number not exposed by SIM",
                    selected = selected == SimSelection.SIM_1,
                    onClick = { selected = SimSelection.SIM_1 }
                )

                SimOptionRow(
                    title = buildSimTitle(2, sim2),
                    subtitle = sim2?.phoneNumber?.takeIf { it.isNotBlank() }
                        ?: "Number not exposed by SIM",
                    selected = selected == SimSelection.SIM_2,
                    onClick = { selected = SimSelection.SIM_2 }
                )

                SimOptionRow(
                    title = "Both SIMs",
                    subtitle = "Track, show, and sync calls from SIM 1 and SIM 2",
                    selected = selected == SimSelection.BOTH,
                    onClick = { selected = SimSelection.BOTH }
                )

                val needSim1Number = (selected == SimSelection.SIM_1 || selected == SimSelection.BOTH) &&
                    sim1?.phoneNumber.isNullOrBlank()
                val needSim2Number = (selected == SimSelection.SIM_2 || selected == SimSelection.BOTH) &&
                    sim2?.phoneNumber.isNullOrBlank()

                if (needSim1Number) {
                    OutlinedTextField(
                        value = sim1Input,
                        onValueChange = { sim1Input = it },
                        label = { Text("SIM 1 Mobile Number (for API)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (needSim2Number) {
                    OutlinedTextField(
                        value = sim2Input,
                        onValueChange = { sim2Input = it },
                        label = { Text("SIM 2 Mobile Number (for API)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        selected,
                        sim1Input.takeIf { it.isNotBlank() && sim1?.phoneNumber.isNullOrBlank() },
                        sim2Input.takeIf { it.isNotBlank() && sim2?.phoneNumber.isNullOrBlank() }
                    )
                }
            ) {
                Text("Continue")
            }
        }
    )
}

@Composable
private fun SimOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(modifier = Modifier.padding(start = 6.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun buildSimTitle(slotNumber: Int, sim: SimSlotInfo?): String {
    val label = sim?.displayName?.takeIf { it.isNotBlank() }
    return if (label != null && !label.equals("SIM $slotNumber", ignoreCase = true)) {
        "SIM $slotNumber ($label)"
    } else {
        "SIM $slotNumber"
    }
}
