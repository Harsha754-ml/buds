package com.harsha.buds

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.harsha.buds.audio.AudioLabController
import com.harsha.buds.bluetooth.BudsBluetoothManager
import com.harsha.buds.ui.BudsApp

class MainActivity : ComponentActivity() {
    private lateinit var btManager: BudsBluetoothManager
    private lateinit var audioController: AudioLabController

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        btManager.start()
        audioController.refreshAudioState()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        btManager = BudsBluetoothManager(applicationContext)
        audioController = AudioLabController(applicationContext)

        if (!btManager.hasRequiredPermissions()) {
            permissionLauncher.launch(btManager.requiredPermissions())
        }

        setContent {
            BudsApp(
                btManager = btManager,
                audioController = audioController,
                onRequestPermissions = {
                    permissionLauncher.launch(btManager.requiredPermissions())
                },
                onOpenBluetoothSettings = {
                    runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                }
            )
        }
    }

    override fun onStart() {
        super.onStart()
        btManager.start()
        audioController.start()
    }

    override fun onStop() {
        btManager.stop()
        audioController.stop()
        super.onStop()
    }
}
