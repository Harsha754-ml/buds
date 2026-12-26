package com.harsha.buds.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.harsha.buds.bluetooth.BluetoothEngineState
import com.harsha.buds.domain.CompatibilityRegistry
import com.harsha.buds.domain.ProbeStage
import com.harsha.buds.ui.theme.BudsSuccess
import com.harsha.buds.ui.theme.BudsWarning
import java.util.UUID

private val KnownUuidLabels = mapOf(
    UUID.fromString("0000110b-0000-1000-8000-00805f9b34fb") to "A2DP Sink",
    UUID.fromString("0000110e-0000-1000-8000-00805f9b34fb") to "AVRCP",
    UUID.fromString("0000111e-0000-1000-8000-00805f9b34fb") to "HFP",
    UUID.fromString("00001108-0000-1000-8000-00805f9b34fb") to "HSP",
    UUID.fromString("00001101-0000-1000-8000-00805f9b34fb") to "SPP",
    UUID.fromString("0000fd2d-0000-1000-8000-00805f9b34fb") to "RCSP",
    UUID.fromString("0000fe2c-0000-1000-8000-00805f9b34fb") to "Fast Pair",
    UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb") to "BLE Battery",
    UUID.fromString("0000184e-0000-1000-8000-00805f9b34fb") to "LE Audio"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LabScreen(
    btState: BluetoothEngineState,
    redactByDefault: Boolean,
    onStartProbe: (Boolean) -> Unit,
    onCancelProbe: () -> Unit,
    onFetchUuids: () -> Unit,
    onClearLogs: () -> Unit,
    onExportJson: (Boolean) -> String,
    onExportText: (Boolean) -> String,
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val selected = btState.selectedDevice
    val probe = btState.activeProbe

    var allowExperimentalRcsp by remember { mutableStateOf(false) }
    var redactExport by remember(redactByDefault) { mutableStateOf(redactByDefault) }
    var logFilterTag by remember { mutableStateOf("ALL") }
    var logQuery by remember { mutableStateOf("") }
    var gattExpanded by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }

    val availableTags = remember(btState.logs) {
        listOf("ALL") + btState.logs.map { it.tag }.distinct().sorted()
    }
    val filteredLogs = remember(btState.logs, logFilterTag, logQuery) {
        val q = logQuery.trim().lowercase()
        btState.logs.filter { e ->
            (logFilterTag == "ALL" || e.tag == logFilterTag) &&
                (q.isEmpty() || e.message.lowercase().contains(q) || e.tag.lowercase().contains(q))
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Probe Runner
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Protocol Lab", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Read-only diagnostics comparing OS battery, BLE Battery Service (0x180F), and gated RCSP telemetry.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Experimental RCSP probe", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Only enable on devices you want to test manually over SPP/RCSP.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = allowExperimentalRcsp, onCheckedChange = { allowExperimentalRcsp = it })
                    }

                    if (probe != null) {
                        if (probe.isActive) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Text(
                            text = "Stage: ${probe.stage.label}",
                            style = MaterialTheme.typography.labelMedium,
                            color = when (probe.stage) {
                                ProbeStage.COMPLETED -> BudsSuccess
                                ProbeStage.TIMED_OUT, ProbeStage.CANCELLED -> BudsWarning
                                else -> MaterialTheme.colorScheme.primary
                            }
                        )
                        Text(probe.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        probe.adapterResults.forEach { line ->
                            Text("· $line", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (probe?.isActive == true) {
                            Button(
                                onClick = onCancelProbe,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Cancel probe")
                            }
                        } else {
                            Button(
                                onClick = {
                                    if (!btState.hasConnectPermission) onRequestPermissions()
                                    else onStartProbe(allowExperimentalRcsp)
                                },
                                enabled = selected != null || !btState.hasConnectPermission,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (btState.hasConnectPermission) "Run probe" else "Grant access")
                            }
                        }
                        OutlinedButton(
                            onClick = onFetchUuids,
                            enabled = selected != null && btState.hasConnectPermission,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("SDP")
                        }
                    }
                }
            }
        }

        // Device & Permission Inspector
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Inspector", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    LabRow("Connect permission", if (btState.hasConnectPermission) "Granted" else "Missing", btState.hasConnectPermission)
                    LabRow("Scan permission", if (btState.hasScanPermission) "Granted" else "Missing", btState.hasScanPermission)
                    LabRow("Bluetooth radio", if (btState.bluetoothEnabled) "Enabled" else "Disabled", btState.bluetoothEnabled)
                    if (selected != null) {
                        LabRow("Device", selected.identity.displayName, true)
                        LabRow("Address", CompatibilityRegistry.redactAddress(selected.identity.address, redactExport), true)
                        LabRow("Compatibility", selected.compatibility.supportLevel.label, selected.compatibility.rcspSupported)
                        LabRow("Aggregate battery", "${selected.aggregateBattery?.formatPercent() ?: "—"} (${selected.aggregateBattery?.source?.label ?: "none"})", selected.aggregateBattery?.isAvailable == true)
                        LabRow("Profiles", selected.profileLabels.joinToString().ifBlank { "None" }, selected.profileLabels.isNotEmpty())
                    }
                }
            }
        }

        // GATT Inspector (collapsible)
        if (probe != null && probe.gattServices.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { gattExpanded = !gattExpanded },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("GATT services (${probe.gattServices.size})", style = MaterialTheme.typography.titleMedium)
                            Icon(if (gattExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
                        }
                        AnimatedVisibility(visible = gattExpanded) {
                            Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                probe.gattServices.forEach { svc ->
                                    Column {
                                        Text(
                                            "${svc.name} · ${svc.uuid.substring(4, 8).uppercase()}",
                                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        svc.characteristics.forEach { ch ->
                                            Text(
                                                "  └ ${ch.name} [${ch.properties.joinToString(",")}]",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Advertised UUIDs
        if (selected != null && selected.uuids.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Advertised UUIDs (${selected.uuids.size})", style = MaterialTheme.typography.titleMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            selected.uuids.forEach { uuid ->
                                val label = KnownUuidLabels[uuid] ?: uuid.toString().substring(4, 8).uppercase()
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = if (KnownUuidLabels.containsKey(uuid)) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Export & Event Log Controls
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Redact IDs on export", style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = redactExport, onCheckedChange = { redactExport = it })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(onExportText(redactExport)))
                                statusNotice = "Summary copied (${if (redactExport) "redacted" else "unredacted"})."
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Copy text")
                        }
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(onExportJson(redactExport)))
                                statusNotice = "JSON copied (${if (redactExport) "redacted" else "unredacted"})."
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Copy JSON")
                        }
                        IconButton(onClick = onClearLogs) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear logs")
                        }
                    }
                    statusNotice?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = BudsSuccess) }
                }
            }
        }

        // Log Search & Tag Filters
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = logQuery,
                    onValueChange = { logQuery = it },
                    placeholder = { Text("Filter event logs") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    availableTags.forEach { tag ->
                        FilterChip(
                            selected = logFilterTag == tag,
                            onClick = { logFilterTag = tag },
                            label = { Text(tag) }
                        )
                    }
                }
            }
        }

        if (filteredLogs.isEmpty()) {
            item {
                Text(
                    "No diagnostic events yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        } else {
            items(filteredLogs, key = { it.id }) { event ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = event.timeLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = event.tag,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = event.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun LabRow(label: String, value: String, ok: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = if (ok) BudsSuccess else MaterialTheme.colorScheme.onSurface
        )
    }
}
