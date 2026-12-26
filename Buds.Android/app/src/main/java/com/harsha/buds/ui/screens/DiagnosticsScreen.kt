package com.harsha.buds.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.harsha.buds.bluetooth.BluetoothUiState
import com.harsha.buds.ui.theme.BudsMint
import java.util.UUID

private val KnownUuidNames = mapOf(
    UUID.fromString("0000110b-0000-1000-8000-00805f9b34fb") to "A2DP Sink",
    UUID.fromString("0000110e-0000-1000-8000-00805f9b34fb") to "AVRCP",
    UUID.fromString("0000111e-0000-1000-8000-00805f9b34fb") to "HFP",
    UUID.fromString("00001108-0000-1000-8000-00805f9b34fb") to "HSP",
    UUID.fromString("00001101-0000-1000-8000-00805f9b34fb") to "SPP",
    UUID.fromString("0000fd2d-0000-1000-8000-00805f9b34fb") to "Xiaomi RCSP",
    UUID.fromString("0000fe2c-0000-1000-8000-00805f9b34fb") to "Fast Pair",
    UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb") to "BLE Battery",
    UUID.fromString("0000184e-0000-1000-8000-00805f9b34fb") to "LE Audio",
    UUID.fromString("0000110a-0000-1000-8000-00805f9b34fb") to "A2DP Source"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiagnosticsScreen(
    btState: BluetoothUiState,
    onProbe: () -> Unit,
    onFetchUuids: () -> Unit,
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val selected = btState.selectedDevice

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Universal Compatibility Stack Status
        item {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text("Universal Protocol Lab", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Inspects every Bluetooth battery layer: hidden HFP/Fast Pair API, live broadcasts, BLE GATT 0x180F, and RFCOMM RCSP/SPP.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(Modifier.height(14.dp))

                    DiagRow("Permissions", if (btState.hasPermissions) "Granted" else "Missing", btState.hasPermissions)
                    DiagRow("Bluetooth Radio", if (btState.bluetoothEnabled) "Active" else "Off", btState.bluetoothEnabled)
                    DiagRow("Selected Device", selected?.name ?: "None", selected != null)
                    DiagRow("Address", selected?.address ?: "—", selected != null)
                    DiagRow("Brand Classifier", selected?.brandLabel ?: "—", true)
                    DiagRow("Battery Source", selected?.batterySource ?: "Unavailable", selected?.batterySource != null)
                    DiagRow(
                        "Last Sync",
                        btState.lastUpdated.ifBlank { "Never" },
                        btState.lastUpdated.isNotBlank()
                    )

                    Spacer(Modifier.height(14.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = if (btState.hasPermissions) onProbe else onRequestPermissions,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Radar, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (btState.hasPermissions) "Run Probe" else "Grant Access")
                        }
                        OutlinedButton(
                            onClick = onFetchUuids,
                            enabled = selected != null && btState.hasPermissions,
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.Sync, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("SDP Scan")
                        }
                    }
                }
            }
        }

        // Service UUIDs card
        if (selected != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            "ADVERTISED UUIDS (${selected.uuids.size})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        if (selected.uuids.isEmpty()) {
                            Text(
                                "No cached UUIDs yet. Tap \"SDP Scan\" to discover services.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                selected.uuids.forEach { uuid ->
                                    val friendly = KnownUuidNames[uuid]
                                        ?: uuid.toString().substring(4, 8).uppercase()
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                                    ) {
                                        Text(
                                            text = friendly,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = if (KnownUuidNames.containsKey(uuid)) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Event Log Header
        item {
            Text(
                "LIVE EVENT LOG (${btState.logs.size})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp, top = 4.dp)
            )
        }

        if (btState.logs.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Connect earbuds or tap Run Probe to capture live Bluetooth & battery events.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(btState.logs) { event ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = event.timestamp,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = event.tag,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = event.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun DiagRow(label: String, value: String, ok: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (ok) BudsMint else MaterialTheme.colorScheme.onSurface
        )
    }
}
