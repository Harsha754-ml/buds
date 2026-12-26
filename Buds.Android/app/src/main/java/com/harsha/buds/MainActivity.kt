package com.harsha.buds

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import com.harsha.buds.ui.BudsApp
import com.harsha.buds.ui.BudsViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: BudsViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshAll()
    }

    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshAll()
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            BudsApp(
                viewModel = viewModel,
                widthSizeClass = windowSizeClass.widthSizeClass,
                onRequestPermissions = {
                    permissionLauncher.launch(viewModel.bluetooth.requiredAllPermissions())
                },
                onEnableBluetooth = {
                    runCatching {
                        enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                    }.onFailure {
                        runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                    }
                },
                onOpenBluetoothSettings = {
                    runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                }
            )
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.startServices()
    }

    override fun onStop() {
        viewModel.stopServices()
        super.onStop()
    }
}
