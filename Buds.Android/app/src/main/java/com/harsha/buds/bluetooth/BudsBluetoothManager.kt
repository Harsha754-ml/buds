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
import com.harsha.buds.bluetooth.adapters.BleBatteryServiceAdapter
import com.harsha.buds.bluetooth.adapters.GenericOsBatteryAdapter
import com.harsha.buds.bluetooth.adapters.RcspProtocolAdapter
import com.harsha.buds.domain.AudioRoute
import com.harsha.buds.domain.BatteryComponent
import com.harsha.buds.domain.BatteryConfidence
import com.harsha.buds.domain.BatteryFreshness
import com.harsha.buds.domain.BatteryReading
import com.harsha.buds.domain.BatterySource
import com.harsha.buds.domain.CapabilityStatus
import com.harsha.buds.domain.CompatibilityRegistry
import com.harsha.buds.domain.ConnectionState
import com.harsha.buds.domain.DeviceCapabilities
import com.harsha.buds.domain.DeviceIdentity
import com.harsha.buds.domain.DeviceSnapshot
import com.harsha.buds.domain.DiagnosticEvent
import com.harsha.buds.domain.ProbeSession
import com.harsha.buds.domain.ProbeStage
import com.harsha.buds.protocol.DeviceClassifier
import com.harsha.buds.protocol.RcspCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class BluetoothEngineState(
    val bluetoothAvailable: Boolean = true,
    val bluetoothEnabled: Boolean = false,
    val hasConnectPermission: Boolean = false,
    val hasScanPermission: Boolean = false,
    val devices: List<DeviceSnapshot> = emptyList(),
    val selectedDeviceId: String? = null,
    val activeProbe: ProbeSession? = null,
    val probeHistory: List<ProbeSession> = emptyList(),
    val lastRefreshAttemptMs: Long? = null,
    val logs: List<DiagnosticEvent> = emptyList()
) {
    val selectedDevice: DeviceSnapshot?
        get() = devices.firstOrNull { it.identity.id == selectedDeviceId }
            ?: devices.firstOrNull { it.connectionState == ConnectionState.CONNECTED && it.identity.isAudioDevice }
            ?: devices.firstOrNull { it.identity.isAudioDevice }
            ?: devices.firstOrNull()

    val globalConnectionState: ConnectionState
        get() = when {
            !bluetoothAvailable -> ConnectionState.BLUETOOTH_UNAVAILABLE
            !hasConnectPermission -> ConnectionState.PERMISSION_DENIED
            !bluetoothEnabled -> ConnectionState.BLUETOOTH_DISABLED
            else -> selectedDevice?.connectionState ?: ConnectionState.DISCONNECTED
        }
}

class BudsBluetoothManager(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private val _state = MutableStateFlow(
        BluetoothEngineState(bluetoothAvailable = adapter != null)
    )
    val state: StateFlow<BluetoothEngineState> = _state.asStateFlow()

    private val eventIdGen = AtomicLong(1L)
    private val probeGen = AtomicLong(1L)
    private val bindingA2dp = AtomicBoolean(false)
    private val bindingHfp = AtomicBoolean(false)

    private var a2dpProxy: BluetoothA2dp? = null
    private var headsetProxy: BluetoothHeadset? = null
    private var receiverRegistered = false
    private var debounceJob: Job? = null
    private var probeJob: Job? = null

    private var cachedFavorites: Set<String> = emptySet()
    private var cachedAliases: Map<String, String> = emptyMap()
    private var cachedPreferredId: String? = null
    private var cachedMediaRoute: AudioRoute = AudioRoute()
    private var cachedCommRoute: AudioRoute = AudioRoute()

    // Timestamped per-device readings (never untimestamped overrides).
    private val aggregateReadings = HashMap<String, BatteryReading>()
    private val splitReadings = HashMap<String, MutableMap<BatteryComponent, BatteryReading>>()
    private val bleInstances = HashMap<String, List<BatteryReading>>()
    private val lastBatterySuccess = HashMap<String, Long>()
    private val deviceMap = HashMap<String, BluetoothDevice>()

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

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
                        val now = System.currentTimeMillis()
                        val reading = BatteryReading(
                            deviceId = device.address,
                            component = BatteryComponent.AGGREGATE,
                            percent = level,
                            charging = null,
                            source = BatterySource.OS_BROADCAST,
                            observedAtMs = now,
                            measuredAtMs = now,
                            freshness = BatteryFreshness.LIVE,
                            confidence = BatteryConfidence.STANDARD
                        )
                        aggregateReadings[device.address] = reading
                        lastBatterySuccess[device.address] = now
                        log("BATT", "${safeName(device)} reported $level% (OS event)", device.address)
                        scheduleRefresh()
                    }
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    log("ACL", "Connected: ${safeName(device)}", device?.address)
                    scheduleRefresh()
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val addr = device?.address
                    if (addr != null) {
                        markDeviceStale(addr)
                        cancelProbeIfForDevice(addr, "Device disconnected during probe.")
                    }
                    log("ACL", "Disconnected: ${safeName(device)}", addr)
                    scheduleRefresh()
                }
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                    val label = if (action == BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED) "A2DP" else "HFP"
                    val stateVal = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                    log(label, "${safeName(device)} state=$stateVal", device?.address)
                    if (stateVal == BluetoothProfile.STATE_DISCONNECTED && device?.address != null) {
                        markDeviceStale(device.address)
                    }
                    scheduleRefresh()
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val btState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (btState == BluetoothAdapter.STATE_OFF || btState == BluetoothAdapter.STATE_TURNING_OFF) {
                        markAllStale()
                        cancelActiveProbe("Bluetooth turned off.")
                        log("BT", "Bluetooth disabled; readings marked stale")
                    } else if (btState == BluetoothAdapter.STATE_ON) {
                        log("BT", "Bluetooth enabled")
                        bindProfileProxiesIfNeeded()
                    }
                    scheduleRefresh()
                }
                BluetoothDevice.ACTION_UUID -> {
                    log("SDP", "Updated service UUIDs for ${safeName(device)}", device?.address)
                    scheduleRefresh()
                }
            }
        }
    }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            when (profile) {
                BluetoothProfile.A2DP -> {
                    a2dpProxy = proxy as? BluetoothA2dp
                    bindingA2dp.set(false)
                }
                BluetoothProfile.HEADSET -> {
                    headsetProxy = proxy as? BluetoothHeadset
                    bindingHfp.set(false)
                }
            }
            scheduleRefresh()
        }

        override fun onServiceDisconnected(profile: Int) {
            when (profile) {
                BluetoothProfile.A2DP -> {
                    a2dpProxy = null
                    bindingA2dp.set(false)
                }
                BluetoothProfile.HEADSET -> {
                    headsetProxy = null
                    bindingHfp.set(false)
                }
            }
            scheduleRefresh()
        }
    }

    fun updateUserMetadata(
        favorites: Set<String>,
        aliases: Map<String, String>,
        preferredDeviceId: String?
    ) {
        cachedFavorites = favorites
        cachedAliases = aliases
        if (preferredDeviceId != null && _state.value.selectedDeviceId == null) {
            cachedPreferredId = preferredDeviceId
        }
        scheduleRefresh(delayMs = 20L)
    }

    fun updateAudioRoutes(mediaRoute: AudioRoute, commRoute: AudioRoute) {
        cachedMediaRoute = mediaRoute
        cachedCommRoute = commRoute
        scheduleRefresh(delayMs = 40L)
    }

    fun requiredConnectPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) arrayOf(Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.BLUETOOTH)

    fun requiredScanPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) arrayOf(Manifest.permission.BLUETOOTH_SCAN)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    fun requiredAllPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun hasConnectPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH) == PackageManager.PERMISSION_GRANTED
        }

    fun hasScanPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }

    fun start() {
        registerReceiverIfNeeded()
        bindProfileProxiesIfNeeded()
        refreshDevices()
    }

    fun stop() {
        debounceJob?.cancel()
        cancelActiveProbe("App moved to background.")
        if (receiverRegistered) {
            runCatching { context.unregisterReceiver(receiver) }
            receiverRegistered = false
        }
        a2dpProxy?.let { runCatching { adapter?.closeProfileProxy(BluetoothProfile.A2DP, it) } }
        headsetProxy?.let { runCatching { adapter?.closeProfileProxy(BluetoothProfile.HEADSET, it) } }
        a2dpProxy = null
        headsetProxy = null
        bindingA2dp.set(false)
        bindingHfp.set(false)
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

    private fun bindProfileProxiesIfNeeded() {
        val btAdapter = adapter ?: return
        if (!hasConnectPermission() || !runCatching { btAdapter.isEnabled }.getOrDefault(false)) return
        if (a2dpProxy == null && bindingA2dp.compareAndSet(false, true)) {
            val ok = runCatching { btAdapter.getProfileProxy(context, profileListener, BluetoothProfile.A2DP) }.getOrDefault(false)
            if (!ok) bindingA2dp.set(false)
        }
        if (headsetProxy == null && bindingHfp.compareAndSet(false, true)) {
            val ok = runCatching { btAdapter.getProfileProxy(context, profileListener, BluetoothProfile.HEADSET) }.getOrDefault(false)
            if (!ok) bindingHfp.set(false)
        }
    }

    private fun scheduleRefresh(delayMs: Long = 180L) {
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(delayMs)
            refreshDevices()
        }
    }

    @SuppressLint("MissingPermission")
    fun refreshDevices() {
        val now = System.currentTimeMillis()
        val hasConnect = hasConnectPermission()
        val hasScan = hasScanPermission()
        val btAdapter = adapter
        val enabled = runCatching { btAdapter?.isEnabled == true }.getOrDefault(false)

        if (btAdapter == null || !hasConnect || !enabled) {
            if (!enabled) markAllStale()
            _state.update {
                it.copy(
                    bluetoothAvailable = btAdapter != null,
                    bluetoothEnabled = enabled,
                    hasConnectPermission = hasConnect,
                    hasScanPermission = hasScan,
                    devices = emptyList(),
                    lastRefreshAttemptMs = now
                )
            }
            return
        }

        bindProfileProxiesIfNeeded()

        val a2dpConnected = runCatching { a2dpProxy?.connectedDevices?.map { it.address }?.toSet() }.getOrNull().orEmpty()
        val hfpConnected = runCatching { headsetProxy?.connectedDevices?.map { it.address }?.toSet() }.getOrNull().orEmpty()

        val bonded = runCatching { btAdapter.bondedDevices }.getOrNull().orEmpty()
        val newDeviceMap = HashMap<String, BluetoothDevice>()

        val snapshots = bonded.map { device ->
            val addr = device.address
            newDeviceMap[addr] = device

            val rawName = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: addr
            val major = runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull()
            val minor = runCatching { device.bluetoothClass?.deviceClass }.getOrNull()
            val uuids = runCatching { device.uuids?.mapNotNull { it?.uuid }?.toSet() }.getOrNull().orEmpty()
            val category = CompatibilityRegistry.classifyCategory(rawName, major, minor, uuids)
            val compat = CompatibilityRegistry.match(rawName)

            val isA2dp = addr in a2dpConnected
            val isHfp = addr in hfpConnected
            val isAcl = GenericOsBatteryAdapter.readIsConnected(device) == true
            val isConnected = isA2dp || isHfp || isAcl

            if (!isConnected) {
                markDeviceStale(addr)
            }

            // Prefer live OS battery API when connected.
            if (isConnected) {
                GenericOsBatteryAdapter.readBattery(device)?.let { reading ->
                    aggregateReadings[addr] = reading
                    lastBatterySuccess[addr] = now
                }
            }

            val agg = aggregateReadings[addr]?.let { it.copy(freshness = it.evaluatedFreshness(now)) }
            val splits = splitReadings[addr]
            val left = splits?.get(BatteryComponent.LEFT)?.let { it.copy(freshness = it.evaluatedFreshness(now)) }
            val right = splits?.get(BatteryComponent.RIGHT)?.let { it.copy(freshness = it.evaluatedFreshness(now)) }
            val caseB = splits?.get(BatteryComponent.CASE)?.let { it.copy(freshness = it.evaluatedFreshness(now)) }
            val gattList = bleInstances[addr].orEmpty().map { it.copy(freshness = it.evaluatedFreshness(now)) }

            val isMediaActive = matchesRoute(cachedMediaRoute, addr, rawName)
            val isCommActive = matchesRoute(cachedCommRoute, addr, rawName)

            val capabilities = DeviceCapabilities(
                aggregateBattery = if (agg?.isAvailable == true) CapabilityStatus.VERIFIED else CapabilityStatus.UNKNOWN,
                splitBattery = when {
                    left?.isAvailable == true || right?.isAvailable == true -> CapabilityStatus.VERIFIED
                    CompatibilityRegistry.canProbeRcsp(rawName, uuids) -> CapabilityStatus.EXPERIMENTAL
                    else -> CapabilityStatus.UNKNOWN
                },
                caseBattery = when {
                    caseB?.isAvailable == true -> CapabilityStatus.VERIFIED
                    CompatibilityRegistry.canProbeRcsp(rawName, uuids) -> CapabilityStatus.EXPERIMENTAL
                    else -> CapabilityStatus.UNKNOWN
                },
                chargingStatus = if (left?.charging != null || right?.charging != null || caseB?.charging != null)
                    CapabilityStatus.VERIFIED else CapabilityStatus.UNKNOWN,
                codecInfo = if (isA2dp) CapabilityStatus.UNKNOWN else CapabilityStatus.UNSUPPORTED,
                noiseControl = CapabilityStatus.UNSUPPORTED,
                touchControl = CapabilityStatus.UNSUPPORTED,
                inEarDetection = CapabilityStatus.UNSUPPORTED,
                hardwareEqualizer = CapabilityStatus.UNSUPPORTED,
                systemEqualizer = CapabilityStatus.AVAILABLE,
                routeLocatorSound = if (isMediaActive || isConnected) CapabilityStatus.AVAILABLE else CapabilityStatus.UNSUPPORTED,
                nativeLocate = CapabilityStatus.UNSUPPORTED,
                diagnostics = CapabilityStatus.AVAILABLE
            )

            DeviceSnapshot(
                identity = DeviceIdentity(
                    id = addr,
                    address = addr,
                    rawName = rawName,
                    alias = cachedAliases[addr],
                    manufacturerLabel = DeviceClassifier.detectBrandLabel(rawName),
                    category = category,
                    isFavorite = addr in cachedFavorites
                ),
                connectionState = if (isConnected) ConnectionState.CONNECTED else ConnectionState.DISCONNECTED,
                isA2dpConnected = isA2dp,
                isHfpConnected = isHfp,
                isActiveMediaRoute = isMediaActive,
                isActiveCommRoute = isCommActive,
                aggregateBattery = agg,
                leftBattery = left,
                rightBattery = right,
                caseBattery = caseB,
                bleBatteryInstances = gattList,
                lastRefreshAttemptMs = now,
                lastBatterySuccessMs = lastBatterySuccess[addr],
                uuids = uuids,
                capabilities = capabilities,
                compatibility = compat,
                majorClass = major,
                minorClass = minor
            )
        }.sortedWith(
            compareByDescending<DeviceSnapshot> { it.connectionState == ConnectionState.CONNECTED }
                .thenByDescending { it.identity.isFavorite }
                .thenByDescending { it.identity.isAudioDevice }
                .thenBy { it.identity.displayName.lowercase(Locale.getDefault()) }
        )

        deviceMap.clear()
        deviceMap.putAll(newDeviceMap)

        _state.update { current ->
            val targetId = current.selectedDeviceId?.takeIf { id -> snapshots.any { it.identity.id == id } }
                ?: cachedPreferredId?.takeIf { id -> snapshots.any { it.identity.id == id } }
                ?: snapshots.firstOrNull { it.connectionState == ConnectionState.CONNECTED && it.identity.isAudioDevice }?.identity?.id
                ?: snapshots.firstOrNull { it.identity.isAudioDevice }?.identity?.id
                ?: snapshots.firstOrNull()?.identity?.id

            current.copy(
                bluetoothAvailable = true,
                bluetoothEnabled = true,
                hasConnectPermission = true,
                hasScanPermission = hasScan,
                devices = snapshots,
                selectedDeviceId = targetId,
                lastRefreshAttemptMs = now
            )
        }
    }

    fun selectDevice(deviceId: String) {
        cachedPreferredId = deviceId
        _state.update { current ->
            // Do not carry another device's active probe into the newly selected device.
            val keepProbe = current.activeProbe?.takeIf { it.deviceId == deviceId }
            current.copy(
                selectedDeviceId = deviceId,
                activeProbe = keepProbe
            )
        }
    }

    fun startProbe(explicitLabOverride: Boolean = false) {
        val target = _state.value.selectedDevice ?: return
        val btDevice = deviceMap[target.identity.id] ?: return
        if (!_state.value.hasConnectPermission || !_state.value.bluetoothEnabled) return

        probeJob?.cancel()
        val generation = probeGen.incrementAndGet()
        val startMs = System.currentTimeMillis()

        val initialSession = ProbeSession(
            generation = generation,
            deviceId = target.identity.id,
            stage = ProbeStage.INSPECTING_DEVICE,
            summary = "Inspecting ${target.identity.displayName}…",
            startedAtMs = startMs,
            explicitLabOverride = explicitLabOverride
        )
        updateProbeIfCurrent(generation, initialSession)
        log("PROBE", "Started probe #$generation on ${target.identity.rawName}", target.identity.id)

        probeJob = scope.launch {
            val notes = mutableListOf<String>()
            var foundAny = false
            var gattServices = emptyList<com.harsha.buds.domain.GattServiceSnapshot>()

            try {
                // Stage 1: Standard OS battery API
                updateProbeIfCurrent(
                    generation,
                    initialSession.copy(
                        stage = ProbeStage.READING_STANDARD_BATTERY,
                        summary = "Reading standard OS battery information…"
                    )
                )
                val osRes = GenericOsBatteryAdapter.probe(context, btDevice, target.uuids, explicitLabOverride)
                notes += "${osRes.adapterName}: ${osRes.statusNote}"
                if (osRes.readings.isNotEmpty()) {
                    osRes.readings.firstOrNull()?.let { r ->
                        aggregateReadings[target.identity.id] = r
                        lastBatterySuccess[target.identity.id] = System.currentTimeMillis()
                    }
                    foundAny = true
                }

                // Stage 2: Check BLE Battery Service (0x180F) & read-only GATT metadata
                updateProbeIfCurrent(
                    generation,
                    initialSession.copy(
                        stage = ProbeStage.CHECKING_SUPPORTED_SERVICES,
                        summary = "Checking BLE Battery Service (0x180F) and GATT services…",
                        adapterResults = notes.toList()
                    )
                )
                val bleRes = BleBatteryServiceAdapter.probe(context, btDevice, target.uuids, explicitLabOverride)
                notes += "${bleRes.adapterName}: ${bleRes.statusNote}"
                gattServices = bleRes.gattServices
                if (bleRes.readings.isNotEmpty()) {
                    bleInstances[target.identity.id] = bleRes.readings
                    lastBatterySuccess[target.identity.id] = System.currentTimeMillis()
                    if (!foundAny) {
                        val first = bleRes.readings.first()
                        aggregateReadings[target.identity.id] = first.copy(component = BatteryComponent.AGGREGATE)
                    }
                    foundAny = true
                }

                // Stage 3: Gated manufacturer protocol (RCSP)
                updateProbeIfCurrent(
                    generation,
                    initialSession.copy(
                        stage = ProbeStage.READING_VERIFIED_PROTOCOL,
                        summary = "Checking verified RCSP control protocol…",
                        adapterResults = notes.toList(),
                        gattServices = gattServices
                    )
                )
                val rcspRes = RcspProtocolAdapter.probe(context, btDevice, target.uuids, explicitLabOverride)
                notes += "${rcspRes.adapterName}: ${rcspRes.statusNote}"
                if (rcspRes.readings.isNotEmpty()) {
                    val map = splitReadings.getOrPut(target.identity.id) { HashMap() }
                    rcspRes.readings.forEach { map[it.component] = it }
                    lastBatterySuccess[target.identity.id] = System.currentTimeMillis()
                    foundAny = true
                }

                val finalStage = when {
                    foundAny -> ProbeStage.COMPLETED
                    bleRes.timedOut || rcspRes.timedOut -> ProbeStage.TIMED_OUT
                    else -> ProbeStage.UNSUPPORTED
                }

                val finished = ProbeSession(
                    generation = generation,
                    deviceId = target.identity.id,
                    stage = finalStage,
                    summary = notes.lastOrNull() ?: "Probe finished.",
                    startedAtMs = startMs,
                    finishedAtMs = System.currentTimeMillis(),
                    adapterResults = notes.toList(),
                    gattServices = gattServices,
                    explicitLabOverride = explicitLabOverride
                )
                finishProbeIfCurrent(generation, finished)
                log("PROBE", "Finished #$generation (${finalStage.label}): ${finished.summary}", target.identity.id)
                refreshDevices()
            } catch (_: CancellationException) {
                finishProbeIfCurrent(
                    generation,
                    ProbeSession(
                        generation = generation,
                        deviceId = target.identity.id,
                        stage = ProbeStage.CANCELLED,
                        summary = "Probe cancelled.",
                        startedAtMs = startMs,
                        finishedAtMs = System.currentTimeMillis(),
                        adapterResults = notes.toList(),
                        gattServices = gattServices,
                        explicitLabOverride = explicitLabOverride
                    )
                )
                log("PROBE", "Cancelled probe #$generation", target.identity.id)
            }
        }
    }

    fun cancelActiveProbe(reason: String = "Cancelled by user.") {
        val current = _state.value.activeProbe ?: return
        if (!current.isActive) return
        probeJob?.cancel()
        finishProbeIfCurrent(
            current.generation,
            current.copy(
                stage = ProbeStage.CANCELLED,
                summary = reason,
                finishedAtMs = System.currentTimeMillis()
            )
        )
    }

    private fun cancelProbeIfForDevice(deviceId: String, reason: String) {
        val current = _state.value.activeProbe ?: return
        if (current.deviceId == deviceId && current.isActive) {
            cancelActiveProbe(reason)
        }
    }

    @SuppressLint("MissingPermission")
    fun fetchUuidsForSelected() {
        val selected = _state.value.selectedDevice ?: return
        val btDevice = deviceMap[selected.identity.id] ?: return
        val ok = runCatching { btDevice.fetchUuidsWithSdp() }.getOrDefault(false)
        log("SDP", if (ok) "Requested SDP refresh for ${selected.identity.rawName}" else "SDP refresh refused", selected.identity.id)
    }

    fun clearLogs() {
        _state.update { it.copy(logs = emptyList()) }
    }

    fun exportDiagnosticsJson(redact: Boolean): String {
        val snapshot = _state.value
        val root = JSONObject()
            .put("schemaVersion", 1)
            .put("exportedAtMs", System.currentTimeMillis())
            .put("redacted", redact)
            .put("bluetoothEnabled", snapshot.bluetoothEnabled)
            .put("hasConnectPermission", snapshot.hasConnectPermission)
            .put("hasScanPermission", snapshot.hasScanPermission)

        snapshot.selectedDevice?.let { d ->
            root.put(
                "selectedDevice",
                JSONObject()
                    .put("name", CompatibilityRegistry.redactName(d.identity.rawName, redact))
                    .put("address", CompatibilityRegistry.redactAddress(d.identity.address, redact))
                    .put("category", d.identity.category.name)
                    .put("manufacturer", d.identity.manufacturerLabel)
                    .put("connectionState", d.connectionState.name)
                    .put("profiles", JSONArray(d.profileLabels))
                    .put("aggregateBattery", d.aggregateBattery?.percent ?: JSONObject.NULL)
                    .put("batterySource", d.aggregateBattery?.source?.name ?: JSONObject.NULL)
                    .put("freshness", d.aggregateBattery?.freshness?.name ?: JSONObject.NULL)
            )
        }

        val logArr = JSONArray()
        snapshot.logs.forEach { e ->
            logArr.put(
                JSONObject()
                    .put("time", e.timeLabel)
                    .put("tag", e.tag)
                    .put("message", if (redact) redactText(e.message) else e.message)
            )
        }
        root.put("events", logArr)
        return root.toString(2)
    }

    fun exportDiagnosticsText(redact: Boolean): String = buildString {
        val s = _state.value
        appendLine("Buds 1.0 Diagnostics Summary (redacted=$redact)")
        appendLine("BT Enabled: ${s.bluetoothEnabled} | ConnectPerm: ${s.hasConnectPermission} | ScanPerm: ${s.hasScanPermission}")
        s.selectedDevice?.let { d ->
            val name = CompatibilityRegistry.redactName(d.identity.rawName, redact)
            val addr = CompatibilityRegistry.redactAddress(d.identity.address, redact)
            appendLine("Device: $name ($addr) | ${d.identity.category.label} | ${d.connectionState.label}")
            appendLine("Battery: ${d.aggregateBattery?.formatPercent() ?: "—"} (${d.aggregateBattery?.source?.label ?: "Unavailable"}, ${d.aggregateBattery?.freshness?.label ?: "—"})")
            appendLine("Profiles: ${d.profileLabels.joinToString().ifBlank { "None" }}")
        }
        appendLine("Events (${s.logs.size}):")
        s.logs.take(30).forEach { e ->
            appendLine("[${e.timeLabel}] ${e.tag}: ${if (redact) redactText(e.message) else e.message}")
        }
    }

    private fun redactText(text: String): String {
        val macRegex = Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}")
        var out = text.replace(macRegex) { m -> CompatibilityRegistry.redactAddress(m.value, true) }
        deviceMap.values.forEach { dev ->
            val name = runCatching { dev.name }.getOrNull()
            if (!name.isNullOrBlank()) {
                out = out.replace(name, CompatibilityRegistry.redactName(name, true))
            }
        }
        return out
    }

    private fun updateProbeIfCurrent(generation: Long, session: ProbeSession) {
        _state.update { current ->
            if (current.activeProbe != null && current.activeProbe.generation > generation) current
            else current.copy(activeProbe = session)
        }
    }

    private fun finishProbeIfCurrent(generation: Long, session: ProbeSession) {
        _state.update { current ->
            val history = (listOf(session) + current.probeHistory).distinctBy { it.generation }.take(12)
            if (current.activeProbe != null && current.activeProbe.generation > generation) {
                current.copy(probeHistory = history)
            } else {
                current.copy(activeProbe = session, probeHistory = history)
            }
        }
    }

    private fun markDeviceStale(address: String) {
        aggregateReadings[address]?.let {
            aggregateReadings[address] = it.copy(freshness = BatteryFreshness.STALE)
        }
        splitReadings[address]?.let { map ->
            map.keys.toList().forEach { key ->
                map[key]?.let { r -> map[key] = r.copy(freshness = BatteryFreshness.STALE) }
            }
        }
        bleInstances[address]?.let { list ->
            bleInstances[address] = list.map { it.copy(freshness = BatteryFreshness.STALE) }
        }
    }

    private fun markAllStale() {
        aggregateReadings.keys.toList().forEach { markDeviceStale(it) }
        splitReadings.keys.toList().forEach { markDeviceStale(it) }
        bleInstances.keys.toList().forEach { markDeviceStale(it) }
    }

    private fun matchesRoute(route: AudioRoute, address: String, rawName: String): Boolean {
        if (!route.confirmed) return false
        if (route.matchedAddress != null) return route.matchedAddress.equals(address, ignoreCase = true)
        return route.outputName.equals(rawName, ignoreCase = true)
    }

    private fun safeName(device: BluetoothDevice?): String {
        if (device == null) return "unknown"
        return if (hasConnectPermission()) {
            runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: device.address
        } else {
            "device"
        }
    }

    private fun log(tag: String, message: String, deviceId: String? = null) {
        val now = System.currentTimeMillis()
        val entry = DiagnosticEvent(
            id = eventIdGen.getAndIncrement(),
            timestampMs = now,
            timeLabel = timeFormat.format(Date(now)),
            tag = tag,
            message = message,
            deviceId = deviceId
        )
        _state.update { current ->
            current.copy(logs = (listOf(entry) + current.logs).take(150))
        }
    }
}
