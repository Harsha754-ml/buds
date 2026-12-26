package com.harsha.buds.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.harsha.buds.protocol.DeviceClassifier
import com.harsha.buds.protocol.RcspCodec
import com.harsha.buds.protocol.SplitBatteryReport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class BudDevice(
    val address: String,
    val name: String,
    val brandLabel: String,
    val isConnected: Boolean,
    val isA2dpConnected: Boolean,
    val isHfpConnected: Boolean,
    val isAudioDevice: Boolean,
    val majorClass: Int?,
    val batteryPercent: Int?,
    val batterySource: String?,
    val splitBattery: SplitBatteryReport? = null,
    val uuids: Set<UUID> = emptySet(),
    val bluetoothDevice: BluetoothDevice? = null
) {
    val profileBadges: List<String>
        get() = buildList {
            if (isA2dpConnected || RcspCodec.UUID_A2DP_SINK in uuids) add("A2DP")
            if (isHfpConnected || RcspCodec.UUID_HFP in uuids) add("HFP")
            if (RcspCodec.UUID_LE_AUDIO in uuids) add("LE Audio")
            if (RcspCodec.UUID_FAST_PAIR in uuids) add("Fast Pair")
            if (RcspCodec.UUID_RCSP in uuids) add("RCSP")
            if (RcspCodec.UUID_SPP in uuids) add("SPP")
            if (RcspCodec.UUID_BLE_BATTERY_SERVICE in uuids) add("GATT Batt")
        }
}

data class DiagnosticEvent(val timestamp: String, val tag: String, val detail: String)

data class BluetoothUiState(
    val hasPermissions: Boolean = false,
    val bluetoothEnabled: Boolean = false,
    val devices: List<BudDevice> = emptyList(),
    val selectedAddress: String? = null,
    val isProbing: Boolean = false,
    val probeMessage: String = "Tap Probe to check RCSP split battery, SPP, or BLE GATT (0x180F).",
    val lastUpdated: String = "",
    val logs: List<DiagnosticEvent> = emptyList()
) {
    val selectedDevice: BudDevice?
        get() = devices.firstOrNull { it.address == selectedAddress }
            ?: devices.firstOrNull { it.isConnected && it.isAudioDevice }
            ?: devices.firstOrNull { it.isAudioDevice }
            ?: devices.firstOrNull()
}

class BudsBluetoothManager(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private val _state = MutableStateFlow(BluetoothUiState())
    val state: StateFlow<BluetoothUiState> = _state.asStateFlow()

    private var a2dpProxy: BluetoothA2dp? = null
    private var headsetProxy: BluetoothHeadset? = null
    private var receiverRegistered = false
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private val batteryOverrides = HashMap<String, Pair<Int, String>>()
    private val splitOverrides = HashMap<String, SplitBatteryReport>()

    private val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
    private val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"

    private val receiver = object : BroadcastReceiver() {
        @Suppress("DEPRECATION")
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            } else {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            }

            when (action) {
                ACTION_BATTERY_LEVEL_CHANGED -> {
                    val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
                    if (device != null && level in 0..100) {
                        batteryOverrides[device.address] = level to "Live Broadcast"
                        log("BATT", "${safeName(device)} → $level% (broadcast)")
                        refreshDevices()
                    }
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    log("ACL", "Connected: ${safeName(device)}")
                    refreshDevices()
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    log("ACL", "Disconnected: ${safeName(device)}")
                    device?.address?.let { splitOverrides.remove(it) }
                    refreshDevices()
                }
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                    val stateVal = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                    val label = if (action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED) "A2DP" else "HFP"
                    log(label, "${safeName(device)} state=$stateVal")
                    refreshDevices()
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val enabled = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR) == BluetoothAdapter.STATE_ON
                    log("BT", if (enabled) "Bluetooth ON" else "Bluetooth OFF")
                    refreshDevices()
                }
                BluetoothDevice.ACTION_UUID -> {
                    log("UUID", "Updated services for ${safeName(device)}")
                    refreshDevices()
                }
            }
        }
    }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            when (profile) {
                BluetoothProfile.A2DP -> a2dpProxy = proxy as? BluetoothA2dp
                BluetoothProfile.HEADSET -> headsetProxy = proxy as? BluetoothHeadset
            }
            refreshDevices()
        }

        override fun onServiceDisconnected(profile: Int) {
            when (profile) {
                BluetoothProfile.A2DP -> a2dpProxy = null
                BluetoothProfile.HEADSET -> headsetProxy = null
            }
            refreshDevices()
        }
    }

    fun requiredPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    fun hasRequiredPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun start() {
        registerReceiverIfNeeded()
        bindProfileProxies()
        refreshDevices()
    }

    fun stop() {
        if (receiverRegistered) {
            runCatching { context.unregisterReceiver(receiver) }
            receiverRegistered = false
        }
        a2dpProxy?.let { adapter?.closeProfileProxy(BluetoothProfile.A2DP, it) }
        headsetProxy?.let { adapter?.closeProfileProxy(BluetoothProfile.HEADSET, it) }
        a2dpProxy = null
        headsetProxy = null
    }

    private fun registerReceiverIfNeeded() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(ACTION_BATTERY_LEVEL_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_UUID)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        receiverRegistered = true
    }

    private fun bindProfileProxies() {
        val btAdapter = adapter ?: return
        if (!hasRequiredPermissions()) return
        runCatching { btAdapter.getProfileProxy(context, profileListener, BluetoothProfile.A2DP) }
        runCatching { btAdapter.getProfileProxy(context, profileListener, BluetoothProfile.HEADSET) }
    }

    @SuppressLint("MissingPermission")
    fun refreshDevices() {
        val permitted = hasRequiredPermissions()
        val btAdapter = adapter
        val enabled = runCatching { btAdapter?.isEnabled == true }.getOrDefault(false)

        if (!permitted || btAdapter == null || !enabled) {
            _state.update {
                it.copy(
                    hasPermissions = permitted,
                    bluetoothEnabled = enabled,
                    devices = emptyList(),
                    lastUpdated = timeFormat.format(Date())
                )
            }
            return
        }

        if (a2dpProxy == null && headsetProxy == null) bindProfileProxies()

        val a2dpConnected = runCatching { a2dpProxy?.connectedDevices?.map { it.address }?.toSet() }.getOrNull().orEmpty()
        val hfpConnected = runCatching { headsetProxy?.connectedDevices?.map { it.address }?.toSet() }.getOrNull().orEmpty()

        val bonded = runCatching { btAdapter.bondedDevices }.getOrNull().orEmpty()
        val mapped = bonded.map { device ->
            val address = device.address
            val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: address
            val majorClass = runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull()
            val uuids = runCatching { device.uuids?.mapNotNull { it?.uuid }?.toSet() }.getOrNull().orEmpty()

            val isA2dp = address in a2dpConnected
            val isHfp = address in hfpConnected
            val isAcl = UniversalBatteryReader.readIsConnected(device) == true
            val isConnected = isA2dp || isHfp || isAcl

            val sysBattery = UniversalBatteryReader.readSystemBatteryLevel(device)
            val override = batteryOverrides[address]
            val (battery, source) = when {
                sysBattery != null -> sysBattery to "System API (HFP)"
                override != null -> override.first to override.second
                else -> null to null
            }

            BudDevice(
                address = address,
                name = name,
                brandLabel = DeviceClassifier.detectBrandLabel(name),
                isConnected = isConnected,
                isA2dpConnected = isA2dp,
                isHfpConnected = isHfp,
                isAudioDevice = DeviceClassifier.isLikelyAudioDevice(name, majorClass, uuids),
                majorClass = majorClass,
                batteryPercent = battery,
                batterySource = source,
                splitBattery = splitOverrides[address],
                uuids = uuids,
                bluetoothDevice = device
            )
        }.sortedWith(
            compareByDescending<BudDevice> { it.isConnected }
                .thenByDescending { it.isAudioDevice }
                .thenBy { it.name.lowercase(Locale.getDefault()) }
        )

        _state.update { current ->
            val preferred = current.selectedAddress?.takeIf { addr -> mapped.any { it.address == addr } }
                ?: mapped.firstOrNull { it.isConnected && it.isAudioDevice }?.address
                ?: mapped.firstOrNull { it.isAudioDevice }?.address
                ?: mapped.firstOrNull()?.address

            current.copy(
                hasPermissions = true,
                bluetoothEnabled = true,
                devices = mapped,
                selectedAddress = preferred,
                lastUpdated = timeFormat.format(Date())
            )
        }
    }

    fun selectDevice(address: String) {
        _state.update {
            it.copy(
                selectedAddress = address,
                probeMessage = "Ready to probe ${it.devices.firstOrNull { d -> d.address == address }?.name ?: "device"}."
            )
        }
    }

    fun probeSelectedDevice() {
        val target = _state.value.selectedDevice ?: return
        val btDevice = target.bluetoothDevice ?: return
        if (_state.value.isProbing) return

        _state.update {
            it.copy(
                isProbing = true,
                probeMessage = "Probing RFCOMM RCSP, SPP, and BLE GATT (0x180F)…"
            )
        }
        log("PROBE", "Started universal probe on ${target.name} (${target.address})")

        scope.launch {
            val outcome = UniversalBatteryReader.probeUniversal(context, btDevice)
            if (outcome.aggregatePercent != null) {
                batteryOverrides[target.address] = outcome.aggregatePercent to (outcome.source ?: "Probe")
            }
            if (outcome.splitBattery != null) {
                splitOverrides[target.address] = outcome.splitBattery
            }
            log("PROBE", "${target.name}: ${outcome.message}")
            _state.update {
                it.copy(
                    isProbing = false,
                    probeMessage = if (outcome.source != null) "[${outcome.source}] ${outcome.message}" else outcome.message
                )
            }
            refreshDevices()
        }
    }

    @SuppressLint("MissingPermission")
    fun fetchUuidsForSelected() {
        val target = _state.value.selectedDevice?.bluetoothDevice ?: return
        runCatching {
            target.fetchUuidsWithSdp()
            log("SDP", "Requested service discovery for ${safeName(target)}")
        }
    }

    private fun safeName(device: BluetoothDevice?): String {
        if (device == null) return "unknown"
        return if (hasRequiredPermissions()) {
            runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: device.address
        } else {
            "device"
        }
    }

    private fun log(tag: String, detail: String) {
        val entry = DiagnosticEvent(timeFormat.format(Date()), tag, detail)
        _state.update { current ->
            current.copy(logs = (listOf(entry) + current.logs).take(80))
        }
    }
}
