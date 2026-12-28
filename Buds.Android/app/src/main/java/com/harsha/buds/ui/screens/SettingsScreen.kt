package com.harsha.buds.ui.screens

import android.os.Build
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import com.harsha.buds.BuildConfig
import com.harsha.buds.data.BudsUserPreferences
import com.harsha.buds.data.ThemeMode
import com.harsha.buds.ui.theme.BudsSuccess
import com.harsha.buds.update.ReleaseInfo
import com.harsha.buds.update.UpdateUiState

@Composable
fun SettingsScreen(
    prefs: BudsUserPreferences,
    updateState: UpdateUiState,
    onCheckForUpdates: () -> Unit,
    onDownloadUpdate: (ReleaseInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onInstallUpdate: () -> Unit,
    onOpenReleasePage: (String) -> Unit,
    onThemeMode: (ThemeMode) -> Unit,
    onDynamicColors: (Boolean) -> Unit,
    onReducedMotion: (Boolean) -> Unit,
    onAutoApplyProfiles: (Boolean) -> Unit,
    onRedactDiagnostics: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Updates section (strictly opt-in GitHub Releases check & APK installer)
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("Updates", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "Installed: v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    when (updateState) {
                        UpdateUiState.Idle -> {
                            Text(
                                "Checks GitHub Releases only when you tap below — never runs in the background.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(onClick = onCheckForUpdates, shape = RoundedCornerShape(12.dp)) {
                                Text("Check for updates")
                            }
                        }
                        UpdateUiState.Checking -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text("Checking GitHub Releases…", style = MaterialTheme.typography.bodySmall)
                        }
                        is UpdateUiState.UpToDate -> {
                            Text(
                                "You’re up to date (${updateState.checkedTag}).",
                                style = MaterialTheme.typography.bodyMedium,
                                color = BudsSuccess
                            )
                            OutlinedButton(onClick = onCheckForUpdates, shape = RoundedCornerShape(12.dp)) {
                                Text("Check again")
                            }
                        }
                        is UpdateUiState.UpdateAvailable -> {
                            val rel = updateState.release
                            Text(
                                "New version available: ${rel.title}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (rel.notes.isNotBlank()) {
                                Text(
                                    rel.notes.take(400),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (rel.apkDownloadUrl != null) {
                                    Button(onClick = { onDownloadUpdate(rel) }, shape = RoundedCornerShape(12.dp)) {
                                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        val sizeMb = if (rel.apkSizeBytes > 0) " (${String.format("%.1f", rel.apkSizeBytes / 1048576f)} MB)" else ""
                                        Text("Download APK$sizeMb")
                                    }
                                }
                                OutlinedButton(onClick = { onOpenReleasePage(rel.htmlUrl) }, shape = RoundedCornerShape(12.dp)) {
                                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("GitHub")
                                }
                            }
                        }
                        is UpdateUiState.Downloading -> {
                            val pct = updateState.progress?.let { "${(it * 100).toInt()}%" } ?: "…"
                            Text("Downloading ${updateState.release.tagName} · $pct", style = MaterialTheme.typography.bodyMedium)
                            if (updateState.progress != null) {
                                LinearProgressIndicator(progress = { updateState.progress }, modifier = Modifier.fillMaxWidth())
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            OutlinedButton(onClick = onCancelDownload, shape = RoundedCornerShape(12.dp)) {
                                Text("Cancel")
                            }
                        }
                        is UpdateUiState.ReadyToInstall -> {
                            Text(
                                "${updateState.release.tagName} downloaded and ready.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = BudsSuccess
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = onInstallUpdate, shape = RoundedCornerShape(12.dp)) {
                                    Text("Install APK")
                                }
                                OutlinedButton(onClick = { onOpenReleasePage(updateState.release.htmlUrl) }, shape = RoundedCornerShape(12.dp)) {
                                    Text("Release page")
                                }
                            }
                        }
                        is UpdateUiState.Error -> {
                            Text(updateState.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = onCheckForUpdates, shape = RoundedCornerShape(12.dp)) {
                                    Text("Retry")
                                }
                                OutlinedButton(
                                    onClick = { onOpenReleasePage("https://github.com/Harsha754-ml/buds/releases") },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Open GitHub")
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Appearance", style = MaterialTheme.typography.titleLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = prefs.themeMode == mode,
                                onClick = { onThemeMode(mode) },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        SettingToggleRow(
                            title = "Dynamic system colors",
                            subtitle = "Adapt accent palette to your Android wallpaper.",
                            checked = prefs.dynamicColors,
                            onCheckedChange = onDynamicColors
                        )
                    }
                    SettingToggleRow(
                        title = "Reduce motion",
                        subtitle = "Disable spring animations and crossfades.",
                        checked = prefs.reducedMotion,
                        onCheckedChange = onReducedMotion
                    )
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Audio & Privacy", style = MaterialTheme.typography.titleLarge)
                    SettingToggleRow(
                        title = "Auto-apply sound profiles",
                        subtitle = "Apply pinned EQ preset only when active route and EQ are verified.",
                        checked = prefs.autoApplySoundProfiles,
                        onCheckedChange = onAutoApplyProfiles
                    )
                    SettingToggleRow(
                        title = "Redact diagnostics by default",
                        subtitle = "Mask Bluetooth addresses and device names when exporting Lab logs.",
                        checked = prefs.redactDiagnosticsByDefault,
                        onCheckedChange = onRedactDiagnostics
                    )
                }
            }
        }

        item {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val usedBytes = androidx.compose.runtime.remember {
                com.harsha.buds.labs.core.RecordingExportEngine.totalRecordingsBytes(ctx)
            }
            var clearedNote by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Labs local data", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Recordings & exports stay strictly on-device (${String.format("%.2f", usedBytes / 1048576f)} MB used of 200 MB soft cap).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            val removed = com.harsha.buds.labs.core.RecordingExportEngine.deleteAllRecordings(ctx)
                            clearedNote = "Removed $removed local recording/export item(s)."
                        },
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Clear Labs recordings")
                    }
                    clearedNote?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = BudsSuccess) }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("About Buds", style = MaterialTheme.typography.titleLarge)
                    Text("Version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Local-first, offline-first, free and open-source (MIT). Zero telemetry, ads, or accounts. Internet is used only when you explicitly tap Check for updates.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Primary hardware verification target: Redmi Buds 4 Active. Other brands use standard OS and Bluetooth SIG interfaces until verified.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
