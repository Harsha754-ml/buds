package com.harsha.buds.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.automirrored.rounded.VolumeMute
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SettingsBluetooth
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.harsha.buds.audio.AudioLabState
import com.harsha.buds.bluetooth.BluetoothEngineState
import com.harsha.buds.domain.BatteryFreshness
import com.harsha.buds.domain.CapabilityStatus
import com.harsha.buds.domain.ConnectionState
import com.harsha.buds.domain.DeviceSnapshot
import com.harsha.buds.domain.ProbeStage
import com.harsha.buds.ui.components.DeviceCategoryIllustration
import com.harsha.buds.ui.components.InstrumentBatteryBar
import com.harsha.buds.ui.components.SplitBatteryTile
import com.harsha.buds.ui.components.batteryTone
import com.harsha.buds.ui.theme.BudsSuccess
import com.harsha.buds.ui.theme.BudsWarning
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class DeviceTab(val label: String) {
    CONNECTED("Connected"),
    PAIRED("Paired"),
    ALL("All devices")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DevicesScreen(
    btState: BluetoothEngineState,
    audioState: AudioLabState,
    onSelectDevice: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onSetAlias: (String, String?) -> Unit,
    onRefresh: () -> Unit,
    onOpenLab: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onRequestPermissions: () -> Unit,
    onVolumeChange: (Int) -> Unit,
    onToggleMute: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    var activeTab by remember { mutableStateOf(DeviceTab.PAIRED) }
    var searchQuery by remember { mutableStateOf("") }
    var showCapabilities by remember { mutableStateOf(false) }
    var aliasTarget by remember { mutableStateOf<DeviceSnapshot?>(null) }

    val selected = btState.selectedDevice
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    val filtered = remember(btState.devices, activeTab, searchQuery) {
        val q = searchQuery.trim().lowercase()
        btState.devices.filter { d ->
            val tabOk = when (activeTab) {
                DeviceTab.CONNECTED -> d.connectionState == ConnectionState.CONNECTED
                DeviceTab.PAIRED -> d.identity.isAudioDevice
                DeviceTab.ALL -> true
            }
            val queryOk = q.isEmpty() ||
                d.identity.displayName.lowercase().contains(q) ||
                d.identity.rawName.lowercase().contains(q) ||
                d.identity.manufacturerLabel.lowercase().contains(q)
            tabOk && queryOk
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Explicit differentiated top state when Bluetooth is unavailable, disabled, or permission denied.
        when (btState.globalConnectionState) {
            ConnectionState.BLUETOOTH_UNAVAILABLE -> {
                item {
                    StateCallout(
                        icon = Icons.Rounded.BluetoothDisabled,
                        title = "Bluetooth unavailable",
                        body = "This device does not report a supported Bluetooth adapter.",
                        actionLabel = null,
                        onAction = null
                    )
                }
            }
            ConnectionState.PERMISSION_DENIED -> {
                item {
                    StateCallout(
                        icon = Icons.Rounded.Lock,
                        title = "Bluetooth permission needed",
                        body = "Buds reads paired devices and battery status locally on your phone. Nothing leaves this device.",
                        actionLabel = "Grant access",
                        onAction = onRequestPermissions
                    )
                }
            }
            ConnectionState.BLUETOOTH_DISABLED -> {
                item {
                    StateCallout(
                        icon = Icons.Rounded.BluetoothDisabled,
                        title = "Bluetooth is off",
                        body = "Turn on Bluetooth to inspect connected headphones and battery status.",
                        actionLabel = "Turn on Bluetooth",
                        onAction = onEnableBluetooth,
                        secondaryLabel = "Settings",
                        onSecondary = onOpenBluetoothSettings
                    )
                }
            }
            else -> {
                // Active device hero section
                if (selected == null) {
                    item {
                        StateCallout(
                            icon = Icons.AutoMirrored.Rounded.BluetoothSearching,
                            title = "No paired devices yet",
                            body = "Pair your earbuds or headphones in Android Bluetooth settings, then return here.",
                            actionLabel = "Pair a device",
                            onAction = onOpenBluetoothSettings
                        )
                    }
                } else {
                    item {
                        ActiveDeviceHero(
                            device = selected,
                            timeLabel = selected.lastBatterySuccessMs?.let { timeFmt.format(Date(it)) },
                            activeProbeStage = btState.activeProbe?.takeIf { it.deviceId == selected.identity.id }?.stage,
                            onRefresh = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onRefresh()
                            },
                            onOpenCapabilities = { showCapabilities = true },
                            onOpenLab = onOpenLab,
                            onOpenSettings = onOpenBluetoothSettings,
                            onToggleFavorite = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToggleFavorite(selected.identity.id)
                            },
                            onEditAlias = { aliasTarget = selected }
                        )
                    }
                }

                // Compact media volume & active route strip
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (audioState.mediaRoute.confirmed) "Media output" else "Media output (unconfirmed)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = audioState.mediaRoute.outputName,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = if (audioState.isMuted) "Muted" else "${audioState.volumePercent}%",
                                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                                        color = if (audioState.isMuted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                                    )
                                    IconButton(
                                        onClick = onToggleMute,
                                        enabled = !audioState.isVolumeFixed,
                                        modifier = Modifier.semantics {
                                            contentDescription = if (audioState.isMuted) "Unmute media" else "Mute media"
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (audioState.isMuted) Icons.AutoMirrored.Rounded.VolumeMute else Icons.AutoMirrored.Rounded.VolumeUp,
                                            contentDescription = null,
                                            tint = if (audioState.isMuted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                            Slider(
                                value = audioState.volumePercent.toFloat(),
                                onValueChange = { onVolumeChange(it.toInt()) },
                                valueRange = 0f..100f,
                                enabled = !audioState.isVolumeFixed,
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                )
                            )
                            if (audioState.isVolumeFixed) {
                                Text(
                                    text = "Fixed volume output — use hardware controls.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Device list controls
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DeviceTab.entries.forEach { tab ->
                                FilterChip(
                                    selected = activeTab == tab,
                                    onClick = { activeTab = tab },
                                    label = { Text(tab.label) }
                                )
                            }
                        }
                        if (btState.devices.size > 3 || searchQuery.isNotEmpty()) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = { Text("Search devices or brands") },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                if (filtered.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = when {
                                    searchQuery.isNotBlank() -> "No devices match \"$searchQuery\"."
                                    activeTab == DeviceTab.CONNECTED -> "No Bluetooth devices are currently connected."
                                    else -> "No matching audio devices. Try switching to \"All devices\"."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(filtered, key = { it.identity.id }) { device ->
                        DeviceListRow(
                            device = device,
                            selected = device.identity.id == selected?.identity?.id,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectDevice(device.identity.id)
                            }
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }

    if (showCapabilities && selected != null) {
        ModalBottomSheet(
            onDismissRequest = { showCapabilities = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            CapabilitySheetContent(selected)
        }
    }

    aliasTarget?.let { target ->
        var text by remember(target.identity.id) { mutableStateOf(target.identity.alias.orEmpty()) }
        AlertDialog(
            onDismissRequest = { aliasTarget = null },
            title = { Text("Display name") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Hardware name: ${target.identity.rawName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        singleLine = true,
                        label = { Text("Local alias") },
                        placeholder = { Text("Leave blank to reset") }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSetAlias(target.identity.id, text)
                    aliasTarget = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { aliasTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveDeviceHero(
    device: DeviceSnapshot,
    timeLabel: String?,
    activeProbeStage: ProbeStage?,
    onRefresh: () -> Unit,
    onOpenCapabilities: () -> Unit,
    onOpenLab: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleFavorite: () -> Unit,
    onEditAlias: () -> Unit
) {
    val agg = device.aggregateBattery
    val isConnected = device.connectionState == ConnectionState.CONNECTED

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            DeviceCategoryIllustration(
                                category = device.identity.category,
                                tint = MaterialTheme.colorScheme.onSurface,
                                accent = if (isConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                size = 48.dp
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = device.identity.displayName,
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (isConnected) BudsSuccess else MaterialTheme.colorScheme.outline)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = when {
                                    isConnected && device.isActiveMediaRoute -> "Connected · Playing route"
                                    isConnected -> "Connected · Not active media route"
                                    else -> "Paired · Disconnected"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Row {
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            imageVector = if (device.identity.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            contentDescription = if (device.identity.isFavorite) "Remove favorite" else "Favorite device",
                            tint = if (device.identity.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onEditAlias) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Rename locally", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            // Primary battery display (never invents L/R/Case when only aggregate is reported)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = if (agg?.isAvailable == true) agg.formatPercent() else "—",
                        style = MaterialTheme.typography.displaySmall,
                        color = batteryTone(agg?.percent, agg?.charging, agg?.freshness ?: BatteryFreshness.UNAVAILABLE)
                    )
                    Text(
                        text = when {
                            agg?.isAvailable == true && agg.freshness == BatteryFreshness.STALE ->
                                "Last known (${agg.source.label})"
                            agg?.isAvailable == true ->
                                agg.source.label + (agg.charging?.let { if (it) " · Charging" else " · Discharging" } ?: "")
                            isConnected -> "Battery unavailable from OS"
                            else -> "Connect device to read battery"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (timeLabel != null) {
                    Text(
                        text = "Updated $timeLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            InstrumentBatteryBar(reading = agg, modifier = Modifier.fillMaxWidth())

            // Split L / R / Case section only when split readings are actually available
            AnimatedVisibility(visible = device.hasSplitBattery) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SplitBatteryTile("Left", device.leftBattery, modifier = Modifier.weight(1f))
                    SplitBatteryTile("Right", device.rightBattery, modifier = Modifier.weight(1f))
                    SplitBatteryTile("Case", device.caseBattery, showCaseIcon = true, modifier = Modifier.weight(1f))
                }
            }

            // Anonymous BLE Battery Service instances (never guessed as L/R/Case)
            if (device.bleBatteryInstances.size > 1) {
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    device.bleBatteryInstances.forEach { inst ->
                        Text(
                            text = "${inst.instanceLabel ?: "BLE"}: ${inst.formatPercent()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (activeProbeStage != null && activeProbeStage != ProbeStage.IDLE) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Lab probe: ${activeProbeStage.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onRefresh,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Refresh")
                }
                OutlinedButton(
                    onClick = onOpenCapabilities,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Details")
                }
                OutlinedButton(
                    onClick = if (isConnected) onOpenLab else onOpenSettings,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Icon(
                        if (isConnected) Icons.AutoMirrored.Rounded.BluetoothSearching else Icons.Rounded.SettingsBluetooth,
                        contentDescription = if (isConnected) "Diagnostics" else "Bluetooth settings",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DeviceListRow(
    device: DeviceSnapshot,
    selected: Boolean,
    onClick: () -> Unit
) {
    val isConnected = device.connectionState == ConnectionState.CONNECTED
    val bg = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer
    val border = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant
    val fg = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    val sub = if (selected) fg.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bg,
        border = BorderStroke(1.dp, border),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DeviceCategoryIllustration(
                category = device.identity.category,
                tint = fg,
                accent = if (isConnected) BudsSuccess else sub,
                size = 36.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = device.identity.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (device.identity.isFavorite) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Rounded.Star, contentDescription = "Favorite", tint = if (selected) fg else MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                    }
                }
                Text(
                    text = buildString {
                        append(device.identity.category.label)
                        append(" · ")
                        append(if (isConnected) "Connected" else "Paired")
                        if (device.isActiveMediaRoute) append(" · Playing")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = sub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = device.aggregateBattery?.formatPercent() ?: "—",
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                color = if (selected) fg else batteryTone(device.aggregateBattery?.percent, device.aggregateBattery?.charging, device.aggregateBattery?.freshness ?: BatteryFreshness.UNAVAILABLE)
            )
        }
    }
}

@Composable
private fun StateCallout(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
    actionLabel: String?,
    onAction: (() -> Unit)?,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (actionLabel != null && onAction != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onAction, shape = RoundedCornerShape(12.dp)) { Text(actionLabel) }
                    if (secondaryLabel != null && onSecondary != null) {
                        OutlinedButton(onClick = onSecondary, shape = RoundedCornerShape(12.dp)) { Text(secondaryLabel) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CapabilitySheetContent(device: DeviceSnapshot) {
    val cap = device.capabilities
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Text(device.identity.displayName, style = MaterialTheme.typography.headlineSmall)
        Text(
            "${device.compatibility.manufacturer} · ${device.compatibility.supportLevel.label}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(14.dp))
        CapabilityRow("Aggregate battery", cap.aggregateBattery)
        CapabilityRow("Individual L / R battery", cap.splitBattery)
        CapabilityRow("Case battery", cap.caseBattery)
        CapabilityRow("Charging state", cap.chargingStatus)
        CapabilityRow("Codec info", cap.codecInfo)
        CapabilityRow("Noise control (ANC)", cap.noiseControl)
        CapabilityRow("Touch controls", cap.touchControl)
        CapabilityRow("In-ear detection", cap.inEarDetection)
        CapabilityRow("Hardware EQ", cap.hardwareEqualizer)
        CapabilityRow("System EQ (compat)", cap.systemEqualizer)
        CapabilityRow("Locator sound (route)", cap.routeLocatorSound)
        CapabilityRow("Native locate protocol", cap.nativeLocate)
        CapabilityRow("Protocol diagnostics", cap.diagnostics)
        Spacer(Modifier.height(12.dp))
        Text(
            device.compatibility.knownLimitations,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun CapabilityRow(label: String, status: CapabilityStatus) {
    val color = when (status) {
        CapabilityStatus.VERIFIED -> BudsSuccess
        CapabilityStatus.AVAILABLE -> MaterialTheme.colorScheme.primary
        CapabilityStatus.EXPERIMENTAL -> BudsWarning
        CapabilityStatus.UNKNOWN, CapabilityStatus.UNSUPPORTED -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(status.label, style = MaterialTheme.typography.labelMedium, color = color)
    }
}
