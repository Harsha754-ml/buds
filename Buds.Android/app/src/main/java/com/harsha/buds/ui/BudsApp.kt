package com.harsha.buds.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.harsha.buds.R
import com.harsha.buds.ui.screens.DevicesScreen
import com.harsha.buds.ui.screens.LabScreen
import com.harsha.buds.ui.screens.SettingsScreen
import com.harsha.buds.ui.screens.SoundScreen
import com.harsha.buds.ui.theme.BudsTheme
import com.harsha.buds.ui.theme.LocalReducedMotion

private enum class BudsTab(val label: String, val icon: ImageVector) {
    DEVICES("Devices", Icons.Rounded.Headphones),
    SOUND("Sound", Icons.Rounded.GraphicEq),
    LAB("Lab", Icons.Rounded.Terminal)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudsApp(
    viewModel: BudsViewModel,
    widthSizeClass: WindowWidthSizeClass,
    onRequestPermissions: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onOpenBluetoothSettings: () -> Unit
) {
    val btState by viewModel.btState.collectAsStateWithLifecycle()
    val audioState by viewModel.audioState.collectAsStateWithLifecycle()
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(BudsTab.DEVICES) }
    var showSettings by rememberSaveable { mutableStateOf(false) }

    val useRail = widthSizeClass != WindowWidthSizeClass.Compact

    BudsTheme(
        themeMode = prefs.themeMode,
        dynamicColors = prefs.dynamicColors,
        reducedMotionOverride = prefs.reducedMotion
    ) {
        val reducedMotion = LocalReducedMotion.current

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    ),
                    navigationIcon = {
                        if (showSettings) {
                            IconButton(onClick = { showSettings = false }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                            }
                        }
                    },
                    title = {
                        if (showSettings) {
                            Text("Settings", style = MaterialTheme.typography.titleLarge)
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Image(
                                    painter = painterResource(R.drawable.buds_logo),
                                    contentDescription = "Buds",
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(7.dp))
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Buds",
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
                                )
                            }
                        }
                    },
                    actions = {
                        if (!showSettings) {
                            IconButton(onClick = { showSettings = true }) {
                                Icon(Icons.Rounded.Settings, contentDescription = "Settings and About")
                            }
                        }
                    }
                )
            },
            bottomBar = {
                if (!useRail && !showSettings) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                        BudsTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = currentTab == tab,
                                onClick = { currentTab = tab },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail && !showSettings) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        BudsTab.entries.forEach { tab ->
                            NavigationRailItem(
                                selected = currentTab == tab,
                                onClick = { currentTab = tab },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }

                Crossfade(
                    targetState = if (showSettings) "SETTINGS" else currentTab.name,
                    animationSpec = tween(durationMillis = if (reducedMotion) 0 else 180),
                    label = "screenCrossfade",
                    modifier = Modifier.weight(1f)
                ) { target ->
                    when (target) {
                        "SETTINGS" -> SettingsScreen(
                            prefs = prefs,
                            updateState = updateState,
                            onCheckForUpdates = viewModel::checkForUpdates,
                            onDownloadUpdate = viewModel::downloadUpdate,
                            onCancelDownload = viewModel::cancelUpdateDownload,
                            onInstallUpdate = viewModel::installReadyUpdate,
                            onOpenReleasePage = viewModel::openReleasePage,
                            onThemeMode = viewModel::setThemeMode,
                            onDynamicColors = viewModel::setDynamicColors,
                            onReducedMotion = viewModel::setReducedMotion,
                            onAutoApplyProfiles = viewModel::setAutoApplyProfiles,
                            onRedactDiagnostics = viewModel::setRedactDiagnostics
                        )
                        BudsTab.DEVICES.name -> DevicesScreen(
                            btState = btState,
                            audioState = audioState,
                            onSelectDevice = viewModel::selectDevice,
                            onToggleFavorite = viewModel::toggleFavorite,
                            onSetAlias = viewModel::setAlias,
                            onRefresh = viewModel::refreshAll,
                            onOpenLab = { currentTab = BudsTab.LAB },
                            onEnableBluetooth = onEnableBluetooth,
                            onOpenBluetoothSettings = onOpenBluetoothSettings,
                            onRequestPermissions = onRequestPermissions,
                            onVolumeChange = viewModel.audio::setVolumePercent,
                            onToggleMute = viewModel.audio::toggleMute
                        )
                        BudsTab.SOUND.name -> SoundScreen(
                            selectedDevice = btState.selectedDevice,
                            audioState = audioState,
                            prefs = prefs,
                            onToggleEq = viewModel.audio::setEqEnabled,
                            onBuiltInPreset = viewModel::applyBuiltInPreset,
                            onCustomPreset = viewModel::applyCustomPreset,
                            onBandChange = viewModel::setBandLevel,
                            onResetEq = viewModel.audio::resetEqToFlat,
                            onToggleCompare = viewModel.audio::toggleCompareOriginal,
                            onSavePreset = { viewModel.saveCustomPreset(it) },
                            onDeletePreset = viewModel::deleteCustomPreset,
                            onExportPresetsJson = viewModel::exportPresetsJson,
                            onImportPresetsJson = viewModel::importPresetsJson,
                            onBindProfile = viewModel::bindProfileToSelectedDevice,
                            onBassBoost = viewModel.audio::setBassBoost,
                            onVirtualizer = viewModel.audio::setVirtualizer,
                            onPlayLocator = viewModel::playSafeLocator,
                            onStopLocator = viewModel::stopLocator
                        )
                        BudsTab.LAB.name -> LabScreen(
                            btState = btState,
                            redactByDefault = prefs.redactDiagnosticsByDefault,
                            onStartProbe = viewModel.bluetooth::startProbe,
                            onCancelProbe = { viewModel.bluetooth.cancelActiveProbe() },
                            onFetchUuids = viewModel.bluetooth::fetchUuidsForSelected,
                            onClearLogs = viewModel.bluetooth::clearLogs,
                            onExportJson = viewModel.bluetooth::exportDiagnosticsJson,
                            onExportText = viewModel.bluetooth::exportDiagnosticsText,
                            onRequestPermissions = onRequestPermissions
                        )
                    }
                }
            }
        }
    }
}
