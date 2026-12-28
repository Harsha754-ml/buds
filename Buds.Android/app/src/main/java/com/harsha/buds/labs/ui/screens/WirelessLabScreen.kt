package com.harsha.buds.labs.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.location.GnssStatus
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.telephony.TelephonyManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.harsha.buds.bluetooth.BluetoothEngineState
import com.harsha.buds.labs.core.ExperimentRegistry
import com.harsha.buds.labs.core.ExperimentRunState
import com.harsha.buds.labs.core.ExportFormat
import com.harsha.buds.labs.core.MeasurementMetric
import com.harsha.buds.labs.core.PermissionCoordinator
import com.harsha.buds.labs.core.RecordingExportEngine
import com.harsha.buds.labs.engines.BleAdvEntry
import com.harsha.buds.labs.engines.GnssSatelliteEntry
import com.harsha.buds.labs.engines.SdrModulation
import com.harsha.buds.labs.engines.WifiNetworkEntry
import com.harsha.buds.labs.engines.WirelessEngine
import com.harsha.buds.labs.ui.components.SkyPlotCanvas
import com.harsha.buds.labs.ui.components.SpectrumCanvas
import com.harsha.buds.labs.ui.components.UniversalExperimentScaffold
import com.harsha.buds.labs.ui.components.WaveformCanvas
import com.harsha.buds.ui.screens.LabScreen
import com.harsha.buds.ui.theme.LocalBudsLabTokens

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WirelessLabScreen(
    initialExperimentId: String?,
    btState: BluetoothEngineState,
    redactByDefault: Boolean,
    onStartProbe: (Boolean) -> Unit,
    onCancelProbe: () -> Unit,
    onFetchUuids: () -> Unit,
    onClearLogs: () -> Unit,
    onExportJson: (Boolean) -> String,
    onExportText: (Boolean) -> String,
    onRequestBtPermissions: () -> Unit,
    favoriteIds: Set<String>,
    onToggleFavorite: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalBudsLabTokens.current
    var activeId by remember(initialExperimentId) { mutableStateOf(initialExperimentId ?: "wireless.protocol") }

    // ── BLE Adv Scanner State ──
    var bleRunning by remember { mutableStateOf(false) }
    var bleError by remember { mutableStateOf<String?>(null) }
    val bleDevices = remember { mutableStateMapOf<String, BleAdvEntry>() }
    var bleCallback by remember { mutableStateOf<ScanCallback?>(null) }

    @SuppressLint("MissingPermission")
    fun stopBle() {
        val btMgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        bleCallback?.let { runCatching { btMgr?.adapter?.bluetoothLeScanner?.stopScan(it) } }
        bleCallback = null
        bleRunning = false
    }

    @SuppressLint("MissingPermission")
    fun startBle() {
        if (!PermissionCoordinator.hasPermission(context, Manifest.permission.BLUETOOTH_SCAN)) {
            bleError = "BLUETOOTH_SCAN permission required."
            return
        }
        val scanner = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter?.bluetoothLeScanner
        if (scanner == null) {
            bleError = "BLE scanner unavailable (is Bluetooth turned on?)."
            return
        }
        stopBle()
        bleError = null
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val addr = result.device?.address ?: return
                val name = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull() ?: "Unknown BLE"
                val prev = bleDevices[addr]
                val hist = ((prev?.rssiHistory.orEmpty()) + result.rssi).takeLast(20)
                val uuids = result.scanRecord?.serviceUuids?.map { it.uuid.toString().substring(4, 8).uppercase() }.orEmpty()
                val mfg = result.scanRecord?.manufacturerSpecificData
                val mfgIds = if (mfg != null) List(mfg.size()) { mfg.keyAt(it) } else emptyList()
                val tx = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && result.txPower != ScanResult.TX_POWER_NOT_PRESENT) result.txPower else null
                bleDevices[addr] = BleAdvEntry(addr, name, result.rssi, tx, uuids, mfgIds, System.currentTimeMillis(), hist)
            }
        }
        bleCallback = cb
        runCatching { scanner.startScan(cb) }.onSuccess { bleRunning = true }.onFailure { bleError = it.message }
    }

    // ── Wi-Fi / Cellular / GNSS State ──
    val wifiList = remember { mutableStateListOf<WifiNetworkEntry>() }
    var wifiScanAgeSec by remember { mutableStateOf<Long?>(null) }
    var cellSummary by remember { mutableStateOf("Tap Refresh after granting permission") }
    val satellites = remember { mutableStateListOf<GnssSatelliteEntry>() }
    var gnssRunning by remember { mutableStateOf(false) }
    var gnssCb by remember { mutableStateOf<GnssStatus.Callback?>(null) }
    var radioError by remember { mutableStateOf<String?>(null) }

    @SuppressLint("MissingPermission")
    fun stopGnss() {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        gnssCb?.let { runCatching { lm?.unregisterGnssStatusCallback(it) } }
        gnssCb = null
        gnssRunning = false
    }

    @SuppressLint("MissingPermission")
    fun refreshWifiAndCell() {
        if (!PermissionCoordinator.hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)) {
            radioError = "ACCESS_FINE_LOCATION is required by Android to read Wi-Fi scans and GNSS satellites."
            return
        }
        radioError = null
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val results = runCatching { wm?.scanResults.orEmpty() }.getOrDefault(emptyList())
        wifiList.clear()
        val nowUs = android.os.SystemClock.elapsedRealtimeNanos() / 1000L
        var oldestAge = 0L
        results.sortedByDescending { it.level }.take(20).forEach { r ->
            val (ch, band) = WirelessEngine.wifiFreqToChannel(r.frequency)
            val ageSec = ((nowUs - r.timestamp) / 1_000_000L).coerceAtLeast(0L)
            if (ageSec > oldestAge) oldestAge = ageSec
            @Suppress("DEPRECATION")
            wifiList.add(WifiNetworkEntry(r.SSID.ifBlank { "<Hidden>" }, r.BSSID.takeLast(5), r.level, r.frequency, ch, band, r.timestamp))
        }
        wifiScanAgeSec = if (results.isNotEmpty()) oldestAge else null
        runCatching {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            cellSummary = "Operator: ${tm?.networkOperatorName?.ifBlank { "Unavailable" } ?: "—"} · Data state: ${tm?.dataState ?: "—"}"
        }
    }

    @SuppressLint("MissingPermission")
    fun startGnss() {
        if (!PermissionCoordinator.hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)) {
            radioError = "ACCESS_FINE_LOCATION required for GNSS sky plot."
            return
        }
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        stopGnss()
        radioError = null
        val cb = object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                satellites.clear()
                for (i in 0 until status.satelliteCount) {
                    val constName = when (status.getConstellationType(i)) {
                        GnssStatus.CONSTELLATION_GPS -> "GPS"
                        GnssStatus.CONSTELLATION_GLONASS -> "GLO"
                        GnssStatus.CONSTELLATION_GALILEO -> "GAL"
                        GnssStatus.CONSTELLATION_BEIDOU -> "BDS"
                        GnssStatus.CONSTELLATION_QZSS -> "QZS"
                        else -> "OTH"
                    }
                    satellites.add(
                        GnssSatelliteEntry(
                            svid = status.getSvid(i),
                            constellation = constName,
                            cn0DbHz = status.getCn0DbHz(i),
                            elevationDeg = status.getElevationDegrees(i),
                            azimuthDeg = status.getAzimuthDegrees(i),
                            usedInFix = status.usedInFix(i)
                        )
                    )
                }
            }
        }
        gnssCb = cb
        runCatching {
            lm.registerGnssStatusCallback(cb, android.os.Handler(android.os.Looper.getMainLooper()))
            gnssRunning = true
        }.onFailure { radioError = it.message }
    }

    val locLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) { refreshWifiAndCell(); startGnss() }
        else radioError = PermissionCoordinator.rationaleFor(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    // ── Virtual SDR State ──
    var sdrMod by remember { mutableStateOf(SdrModulation.FM) }
    var sdrOffset by remember { mutableFloatStateOf(4000f) }
    var sdrSnr by remember { mutableFloatStateOf(24f) }
    val sdrFrame = remember(sdrMod, sdrOffset, sdrSnr) {
        WirelessEngine.synthesizeSdr(sdrMod, carrierOffsetHz = sdrOffset, snrDb = sdrSnr)
    }

    DisposableEffect(Unit) { onDispose { stopBle(); stopGnss() } }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
            listOf(
                "wireless.protocol" to "Protocol Lab",
                "wireless.ble" to "BLE Ads",
                "wireless.wifi_cell_gnss" to "Wi-Fi/GNSS",
                "wireless.sdr" to "Virtual SDR"
            ).forEach { (id, label) ->
                FilterChip(
                    selected = activeId == id,
                    onClick = {
                        if (activeId != id) { stopBle(); stopGnss(); activeId = id }
                    },
                    label = { Text(label) }
                )
            }
        }

        when (activeId) {
            // Preserved original Protocol Lab 100% intact!
            "wireless.protocol" -> LabScreen(
                btState = btState,
                redactByDefault = redactByDefault,
                onStartProbe = onStartProbe,
                onCancelProbe = onCancelProbe,
                onFetchUuids = onFetchUuids,
                onClearLogs = onClearLogs,
                onExportJson = onExportJson,
                onExportText = onExportText,
                onRequestPermissions = onRequestBtPermissions
            )

            "wireless.ble" -> {
                val spec = ExperimentRegistry.byId("wireless.ble")!!
                UniversalExperimentScaffold(
                    spec = spec,
                    runState = if (bleRunning) ExperimentRunState.RUNNING else ExperimentRunState.IDLE,
                    isFavorite = spec.id in favoriteIds,
                    onToggleFavorite = { onToggleFavorite(spec.id) },
                    onBack = onBack,
                    metrics = listOf(
                        MeasurementMetric("Seen", "${bleDevices.size}"),
                        MeasurementMetric("Strongest", bleDevices.values.maxByOrNull { it.rssiDbm }?.let { "${it.rssiDbm}" } ?: "—", "dBm")
                    ),
                    statusMessage = "Passive read-only BLE scan. RSSI distance is only a rough path-loss estimate. No GATT writes.",
                    errorMessage = bleError,
                    onStart = { startBle() },
                    onStop = { stopBle() },
                    onReset = { bleDevices.clear() },
                    onExport = {
                        val csv = "name,rssi_dbm,tx_power,uuids\n" + bleDevices.values.joinToString("\n") {
                            "${it.name},${it.rssiDbm},${it.txPowerDbm ?: ""},${it.serviceUuids.joinToString("|")}"
                        }
                        RecordingExportEngine.writeExportAndShare(context, "buds_ble_scan", csv.toByteArray(), ExportFormat.CSV)
                    },
                    visualization = {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (bleDevices.isEmpty()) {
                                Text("Tap Start to scan nearby BLE advertisements.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                bleDevices.values.sortedByDescending { it.rssiDbm }.take(10).forEach { d ->
                                    Text(
                                        "${d.name} · ${d.rssiDbm} dBm (~${"%.1f".format(d.approxDistanceMeters())} m) · UUIDs:${d.serviceUuids.joinToString().ifBlank { "none" }}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                                    )
                                }
                            }
                        }
                    },
                    controls = {
                        Text("Read-only Bluetooth LE advertisement explorer. Unknown GATT characteristics are never written.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                )
            }

            "wireless.wifi_cell_gnss" -> {
                val spec = ExperimentRegistry.byId("wireless.wifi_cell_gnss")!!
                UniversalExperimentScaffold(
                    spec = spec,
                    runState = if (gnssRunning) ExperimentRunState.RUNNING else ExperimentRunState.IDLE,
                    isFavorite = spec.id in favoriteIds,
                    onToggleFavorite = { onToggleFavorite(spec.id) },
                    onBack = onBack,
                    metrics = listOf(
                        MeasurementMetric("Wi-Fi APs", "${wifiList.size}"),
                        MeasurementMetric("Scan age", wifiScanAgeSec?.let { "$it" } ?: "—", "s"),
                        MeasurementMetric("GNSS Sats", "${satellites.size}"),
                        MeasurementMetric("In Fix", "${satellites.count { it.usedInFix }}")
                    ),
                    statusMessage = cellSummary,
                    errorMessage = radioError,
                    onStart = {
                        if (PermissionCoordinator.hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)) {
                            refreshWifiAndCell(); startGnss()
                        } else locLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                    },
                    onStop = { stopGnss() },
                    visualization = { isFull ->
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SkyPlotCanvas(satellites = satellites, height = if (isFull) 280.dp else 180.dp)
                            wifiList.take(6).forEach { w ->
                                Text(
                                    "Ch ${w.channel} (${w.bandLabel}) · ${w.levelDbm} dBm · ${w.ssid}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                                )
                            }
                        }
                    },
                    controls = {
                        Button(onClick = {
                            if (PermissionCoordinator.hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)) refreshWifiAndCell()
                            else locLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                        }) { Text("Refresh Wi-Fi & Cellular") }
                        Text("Android throttles foreground Wi-Fi scans (4 per 2 min). Scan age reflects actual OS cache freshness.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                )
            }

            else -> {
                val spec = ExperimentRegistry.byId("wireless.sdr")!!
                UniversalExperimentScaffold(
                    spec = spec,
                    runState = ExperimentRunState.IDLE,
                    isFavorite = spec.id in favoriteIds,
                    onToggleFavorite = { onToggleFavorite(spec.id) },
                    onBack = onBack,
                    metrics = listOf(
                        MeasurementMetric("Source", "SIMULATED"),
                        MeasurementMetric("Mod", sdrMod.label),
                        MeasurementMetric("Carrier", "${sdrOffset.toInt()}", "Hz"),
                        MeasurementMetric("SNR", "${sdrSnr.toInt()}", "dB")
                    ),
                    sampleRateLabel = "IQ fs=48 kHz",
                    statusMessage = "SIMULATION ONLY — standard phone BT/Wi-Fi chips do not expose raw RF IQ streams.",
                    visualization = { isFull ->
                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SpectrumCanvas(spectrumDbfs = sdrFrame.spectrumDbfs, logScale = false, height = if (isFull) 260.dp else 155.dp)
                            WaveformCanvas(samples = sdrFrame.demodulated, height = 85.dp, lineColor = tokens.seriesSecondary)
                        }
                    },
                    controls = {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SdrModulation.entries.forEach { m ->
                                FilterChip(selected = sdrMod == m, onClick = { sdrMod = m }, label = { Text(m.label) })
                            }
                        }
                        LabeledSlider("Carrier offset", sdrOffset, -16000f..16000f, "${sdrOffset.toInt()} Hz") { sdrOffset = it }
                        LabeledSlider("Simulated SNR", sdrSnr, 0f..50f, "${sdrSnr.toInt()} dB") { sdrSnr = it }
                    }
                )
            }
        }
    }
}
