package com.harsha.buds.ui

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import com.harsha.buds.audio.AudioLabController
import com.harsha.buds.bluetooth.BudsBluetoothManager
import com.harsha.buds.ui.screens.DevicesScreen
import com.harsha.buds.ui.screens.DiagnosticsScreen
import com.harsha.buds.ui.screens.SoundScreen
import com.harsha.buds.ui.theme.BudsTheme

private enum class BudsTab(val label: String, val icon: ImageVector) {
    DEVICES("Devices", Icons.Rounded.Headphones),
    SOUND("Sound", Icons.Rounded.GraphicEq),
    DIAGNOSTICS("Lab", Icons.Rounded.Terminal)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudsApp(
    btManager: BudsBluetoothManager,
    audioController: AudioLabController,
    onRequestPermissions: () -> Unit,
    onOpenBluetoothSettings: () -> Unit
) {
    var darkTheme by rememberSaveable { mutableStateOf(true) }
    var currentTab by rememberSaveable { mutableStateOf(BudsTab.DEVICES) }

    val btState by btManager.state.collectAsStateWithLifecycle()
    val audioState by audioController.state.collectAsStateWithLifecycle()

    BudsTheme(darkTheme = darkTheme) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    ),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(R.drawable.buds_logo),
                                contentDescription = "Buds",
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "BUDS",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                            )
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = "v0.2",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { darkTheme = !darkTheme }) {
                            Icon(
                                imageVector = if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = "Toggle theme"
                            )
                        }
                        IconButton(onClick = {
                            btManager.refreshDevices()
                            audioController.refreshAudioState()
                        }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh devices")
                        }
                    }
                )
            },
            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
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
        ) { innerPadding ->
            Crossfade(
                targetState = currentTab,
                label = "tabCrossfade",
                modifier = Modifier.padding(innerPadding)
            ) { tab ->
                when (tab) {
                    BudsTab.DEVICES -> DevicesScreen(
                        btState = btState,
                        audioState = audioState,
                        onSelectDevice = btManager::selectDevice,
                        onProbe = btManager::probeSelectedDevice,
                        onVolumeChange = audioController::setVolumePercent,
                        onToggleMute = audioController::toggleMute,
                        onOpenBluetoothSettings = onOpenBluetoothSettings,
                        onRequestPermissions = onRequestPermissions
                    )
                    BudsTab.SOUND -> SoundScreen(
                        audioState = audioState,
                        onToggleFx = audioController::setFxEnabled,
                        onPreset = audioController::applyPreset,
                        onBandChange = audioController::setBandLevel,
                        onBassBoost = audioController::setBassBoost,
                        onVirtualizer = audioController::setVirtualizer,
                        onPing = audioController::pingEarbud
                    )
                    BudsTab.DIAGNOSTICS -> DiagnosticsScreen(
                        btState = btState,
                        onProbe = btManager::probeSelectedDevice,
                        onFetchUuids = btManager::fetchUuidsForSelected,
                        onRequestPermissions = onRequestPermissions
                    )
                }
            }
        }
    }
}
