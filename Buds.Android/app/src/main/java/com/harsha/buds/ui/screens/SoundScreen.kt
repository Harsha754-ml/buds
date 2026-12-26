package com.harsha.buds.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.harsha.buds.audio.AudioLabState
import com.harsha.buds.audio.EqBandState
import com.harsha.buds.audio.EqPreset
import com.harsha.buds.audio.PingChannel
import com.harsha.buds.data.BudsUserPreferences
import com.harsha.buds.data.CustomEqPreset
import com.harsha.buds.domain.DeviceSnapshot
import com.harsha.buds.ui.theme.BudsSuccess
import com.harsha.buds.ui.theme.BudsWarning
import java.util.Locale

@Composable
fun SoundScreen(
    selectedDevice: DeviceSnapshot?,
    audioState: AudioLabState,
    prefs: BudsUserPreferences,
    onToggleEq: (Boolean) -> Unit,
    onBuiltInPreset: (EqPreset) -> Unit,
    onCustomPreset: (CustomEqPreset) -> Unit,
    onBandChange: (Int, Int) -> Unit,
    onResetEq: () -> Unit,
    onToggleCompare: () -> Unit,
    onSavePreset: (String) -> Unit,
    onDeletePreset: (String) -> Unit,
    onExportPresetsJson: () -> String,
    onImportPresetsJson: (String) -> Int,
    onBindProfile: (String?) -> Unit,
    onBassBoost: (Int) -> Unit,
    onVirtualizer: (Int) -> Unit,
    onPlayLocator: (PingChannel) -> Unit,
    onStopLocator: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    var showSaveDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var pendingLocatorChannel by remember { mutableStateOf<PingChannel?>(null) }
    var feedbackBanner by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Active audio routing summary
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (audioState.mediaRoute.confirmed) "Active media route" else "Media route (unconfirmed)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(audioState.mediaRoute.outputName, style = MaterialTheme.typography.titleMedium)
                    }
                    if (audioState.commRoute.confirmed) {
                        Text(
                            text = "Call: ${audioState.commRoute.outputName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = BudsSuccess
                        )
                    }
                }
            }
        }

        // Equalizer workstation
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Equalizer", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = if (audioState.eqAvailable) audioState.eqCompatibilityNote
                                else "System EQ unavailable on this device/ROM.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = audioState.eqEnabled,
                            onCheckedChange = onToggleEq,
                            enabled = audioState.eqAvailable
                        )
                    }

                    audioState.lastEffectError?.let { err ->
                        Spacer(Modifier.height(8.dp))
                        Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }

                    if (audioState.eqAvailable) {
                        Spacer(Modifier.height(14.dp))

                        // Smooth response curve representing configured gains
                        EqResponseCurve(
                            bands = audioState.bands,
                            minMb = audioState.minLevelMb,
                            maxMb = audioState.maxLevelMb,
                            enabled = audioState.eqEnabled,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(132.dp)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Configured band gains (not measured acoustic response)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(Modifier.height(12.dp))

                        // Built-in + Custom presets
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            EqPreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = audioState.activePresetId == preset.id,
                                    onClick = { onBuiltInPreset(preset) },
                                    label = { Text(preset.label) }
                                )
                            }
                            prefs.customPresets.forEach { custom ->
                                FilterChip(
                                    selected = audioState.activePresetId == custom.id,
                                    onClick = { onCustomPreset(custom) },
                                    label = { Text(custom.name) },
                                    trailingIcon = {
                                        IconButton(
                                            onClick = { onDeletePreset(custom.id) },
                                            modifier = Modifier.size(18.dp)
                                        ) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete preset", modifier = Modifier.size(14.dp))
                                        }
                                    }
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        // Band sliders
                        audioState.bands.forEach { band ->
                            val shownMb = band.appliedMb ?: band.configuredMb
                            val db = shownMb / 100f
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${band.label}Hz",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(48.dp)
                                )
                                Slider(
                                    value = shownMb.toFloat(),
                                    onValueChange = { onBandChange(band.index, it.toInt()) },
                                    valueRange = audioState.minLevelMb.toFloat()..audioState.maxLevelMb.toFloat(),
                                    modifier = Modifier.weight(1f),
                                    colors = SliderDefaults.colors(
                                        thumbColor = MaterialTheme.colorScheme.primary,
                                        activeTrackColor = MaterialTheme.colorScheme.primary,
                                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                    )
                                )
                                Text(
                                    text = String.format(Locale.US, "%+.1f", db),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.width(40.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        // Utility controls: Compare A/B, Reset, Save, Import/Export
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(onClick = onToggleCompare, shape = RoundedCornerShape(10.dp)) {
                                Icon(Icons.AutoMirrored.Rounded.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(if (audioState.comparingOriginal) "Restore" else "Compare")
                            }
                            OutlinedButton(onClick = onResetEq, shape = RoundedCornerShape(10.dp)) {
                                Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Reset")
                            }
                            OutlinedButton(onClick = { showSaveDialog = true }, shape = RoundedCornerShape(10.dp)) {
                                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Save")
                            }
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(onExportPresetsJson()))
                                    feedbackBanner = "Custom presets copied as JSON."
                                },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Export")
                            }
                            OutlinedButton(onClick = { showImportDialog = true }, shape = RoundedCornerShape(10.dp)) {
                                Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Import")
                            }
                        }

                        // Bind current preset to selected device
                        if (selectedDevice != null) {
                            val boundId = prefs.deviceSoundProfiles[selectedDevice.identity.address]
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (boundId != null) "Saved profile: $boundId" else "No profile saved for ${selectedDevice.identity.displayName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    if (boundId == audioState.activePresetId) onBindProfile(null)
                                    else onBindProfile(audioState.activePresetId)
                                }) {
                                    Text(if (boundId == audioState.activePresetId) "Clear" else "Pin to device")
                                }
                            }
                        }

                        feedbackBanner?.let { msg ->
                            Spacer(Modifier.height(6.dp))
                            Text(msg, style = MaterialTheme.typography.labelSmall, color = BudsSuccess)
                        }
                    }
                }
            }
        }

        // Bass boost & Spatial sound
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Bass & Spatial", style = MaterialTheme.typography.titleLarge)

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Bass boost", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (audioState.bassBoostAvailable) "${audioState.bassBoostApplied / 10}%" else "Unavailable",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Slider(
                        value = audioState.bassBoostApplied.toFloat(),
                        onValueChange = { onBassBoost(it.toInt()) },
                        valueRange = 0f..1000f,
                        enabled = audioState.bassBoostAvailable
                    )

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Legacy virtualizer", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (audioState.virtualizerAvailable) "${audioState.virtualizerApplied / 10}%" else "Unavailable",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Slider(
                        value = audioState.virtualizerApplied.toFloat(),
                        onValueChange = { onVirtualizer(it.toInt()) },
                        valueRange = 0f..1000f,
                        enabled = audioState.virtualizerAvailable
                    )

                    Text(
                        text = if (audioState.spatializerAvailable)
                            "Android Spatializer: ${if (audioState.spatializerEnabled) "Enabled in system settings" else "Available (disabled in system settings)"}"
                        else
                            "Android Spatializer is not supported on this device/route.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Safe Find My Buds (Route locator sound)
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("Find My Buds (active route)", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "Plays a gentle pulsed tone through connected audio. Native GPS/case tracking is unsupported.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (audioState.monoAudioEnabled) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Warning, contentDescription = null, tint = BudsWarning, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "System mono audio is enabled — left/right isolation is unavailable.",
                                style = MaterialTheme.typography.bodySmall,
                                color = BudsWarning
                            )
                        }
                    }

                    if (audioState.activePing != null) {
                        LinearProgressIndicator(
                            progress = { audioState.pingProgress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = onStopLocator,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Stop locator sound")
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            PingChannel.entries.forEach { channel ->
                                OutlinedButton(
                                    onClick = { pendingLocatorChannel = channel },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) { Text(channel.label) }
                            }
                        }
                    }

                    audioState.pingStatusNote?.let { note ->
                        Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }

    // Safety dialog before playing locator tone
    pendingLocatorChannel?.let { channel ->
        AlertDialog(
            onDismissRequest = { pendingLocatorChannel = null },
            title = { Text("Remove earbuds first") },
            text = {
                Text(
                    "Buds will play a short, gentle tone on the ${channel.label.lowercase()} channel without raising system volume. Confirm your earbuds are out of your ears."
                )
            },
            confirmButton = {
                Button(onClick = {
                    onPlayLocator(channel)
                    pendingLocatorChannel = null
                }) { Text("Play tone") }
            },
            dismissButton = {
                TextButton(onClick = { pendingLocatorChannel = null }) { Text("Cancel") }
            }
        )
    }

    if (showSaveDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save custom preset") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Preset name") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onSavePreset(name)
                    showSaveDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showImportDialog) {
        var json by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import presets JSON") },
            text = {
                OutlinedTextField(
                    value = json,
                    onValueChange = { json = it },
                    minLines = 4,
                    maxLines = 8,
                    placeholder = { Text("{\"schemaVersion\":1,\"presets\":[...]}") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val count = onImportPresetsJson(json)
                    feedbackBanner = if (count > 0) "Imported $count preset(s)." else "No valid presets found in JSON."
                    showImportDialog = false
                }) { Text("Import") }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun EqResponseCurve(
    bands: List<EqBandState>,
    minMb: Int,
    maxMb: Int,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val lineColor = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val zeroColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)

    Canvas(modifier = modifier) {
        if (bands.isEmpty() || maxMb <= minMb) return@Canvas
        val padX = 12.dp.toPx()
        val padY = 12.dp.toPx()
        val w = size.width - padX * 2
        val h = size.height - padY * 2

        val zeroRatio = (0f - minMb) / (maxMb - minMb)
        val zeroY = padY + h * (1f - zeroRatio)

        // Subtle outer gridlines
        drawLine(gridColor, Offset(padX, padY), Offset(size.width - padX, padY), strokeWidth = 1.dp.toPx())
        drawLine(gridColor, Offset(padX, size.height - padY), Offset(size.width - padX, size.height - padY), strokeWidth = 1.dp.toPx())

        // Zero-dB dashed reference line
        drawLine(
            color = zeroColor,
            start = Offset(padX, zeroY),
            end = Offset(size.width - padX, zeroY),
            strokeWidth = 1.2.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
        )

        val points = bands.mapIndexed { idx, b ->
            val x = if (bands.size == 1) size.width / 2f else padX + (w * idx / (bands.size - 1))
            val value = (b.appliedMb ?: b.configuredMb).toFloat()
            val ratio = ((value - minMb) / (maxMb - minMb)).coerceIn(0f, 1f)
            val y = padY + h * (1f - ratio)
            Offset(x, y)
        }

        val curve = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 1 until points.size) {
                val prev = points[i - 1]
                val curr = points[i]
                val midX = (prev.x + curr.x) / 2f
                cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
            }
        }
        drawPath(curve, color = lineColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))

        points.forEach { pt ->
            drawCircle(color = lineColor, radius = 4.5.dp.toPx(), center = pt)
        }
    }
}
