package com.harsha.buds.labs.ui.screens

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.harsha.buds.labs.core.ExperimentRegistry
import com.harsha.buds.labs.core.ExperimentRunState
import com.harsha.buds.labs.core.ExportFormat
import com.harsha.buds.labs.core.MeasurementMetric
import com.harsha.buds.labs.core.RecordingExportEngine
import com.harsha.buds.labs.engines.DspEngine
import com.harsha.buds.labs.engines.SensorEngine
import com.harsha.buds.labs.engines.SensorSample
import com.harsha.buds.labs.engines.WindowFunction
import com.harsha.buds.labs.ui.components.MultiAxisLineChart
import com.harsha.buds.labs.ui.components.UniversalExperimentScaffold
import com.harsha.buds.ui.theme.LocalBudsLabTokens

@Composable
fun SensorLabScreen(
    favoriteIds: Set<String>,
    onToggleFavorite: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalBudsLabTokens.current
    val spec = remember { ExperimentRegistry.byId("sensors.explorer")!! }
    val sensorManager = remember { context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager }
    val allSensors = remember { sensorManager?.getSensorList(Sensor.TYPE_ALL).orEmpty() }
    val battery = remember { SensorEngine.readBatteryTelemetry(context) }

    var selectedIdx by remember { mutableIntStateOf(0) }
    val activeSensor = allSensors.getOrNull(selectedIdx)
    var runState by remember { mutableStateOf(ExperimentRunState.IDLE) }
    var delayMode by remember { mutableIntStateOf(SensorManager.SENSOR_DELAY_UI) }
    var activeListener by remember { mutableStateOf<SensorEventListener?>(null) }
    var latestSample by remember { mutableStateOf<SensorSample?>(null) }
    val v0Hist = remember { mutableStateListOf<Float>() }
    val v1Hist = remember { mutableStateListOf<Float>() }
    val v2Hist = remember { mutableStateListOf<Float>() }
    val recorded = remember { mutableStateListOf<SensorSample>() }
    var isRecording by remember { mutableStateOf(false) }

    fun stopSensor() {
        activeListener?.let { sensorManager?.unregisterListener(it) }
        activeListener = null
        runState = ExperimentRunState.IDLE
        isRecording = false
    }

    fun startSensor() {
        stopSensor()
        val s = activeSensor ?: return
        val sm = sensorManager ?: return
        activeListener = SensorEngine.registerListener(sm, s, delayMode) { sample ->
            latestSample = sample
            if (sample.values.isNotEmpty()) {
                v0Hist.add(sample.values[0])
                if (v0Hist.size > 80) v0Hist.removeAt(0)
            }
            if (sample.values.size > 1) {
                v1Hist.add(sample.values[1])
                if (v1Hist.size > 80) v1Hist.removeAt(0)
            }
            if (sample.values.size > 2) {
                v2Hist.add(sample.values[2])
                if (v2Hist.size > 80) v2Hist.removeAt(0)
            }
            if (isRecording && recorded.size < 5000) recorded.add(sample)
        }
        runState = ExperimentRunState.RUNNING
    }

    DisposableEffect(Unit) { onDispose { stopSensor() } }

    val unit = activeSensor?.let { SensorEngine.unitForSensor(it.type) }.orEmpty()
    val stats0 = remember(v0Hist.size) { SensorEngine.computeStats(v0Hist) }
    val vibPeakHz = remember(v0Hist.size) {
        if (v0Hist.size >= 64) {
            val n = 64
            val arr = FloatArray(n) { v0Hist[v0Hist.size - n + it] - stats0.mean }
            val win = DspEngine.buildWindow(n, WindowFunction.HANN)
            val mag = DspEngine.magnitudeSpectrumDbfs(arr, n, win)
            DspEngine.peakFrequencyHz(mag, 20f, n)
        } else 0f
    }

    UniversalExperimentScaffold(
        spec = spec,
        runState = runState,
        isFavorite = spec.id in favoriteIds,
        onToggleFavorite = { onToggleFavorite(spec.id) },
        onBack = onBack,
        metrics = listOf(
            MeasurementMetric("X/V0", latestSample?.values?.getOrNull(0)?.let { "%.3f".format(it) } ?: "—", unit),
            MeasurementMetric("Y/V1", latestSample?.values?.getOrNull(1)?.let { "%.3f".format(it) } ?: "—", unit),
            MeasurementMetric("Z/V2", latestSample?.values?.getOrNull(2)?.let { "%.3f".format(it) } ?: "—", unit),
            MeasurementMetric("Mean/Std", "${"%.2f".format(stats0.mean)} ± ${"%.2f".format(stats0.stdDev)}", unit),
            MeasurementMetric("Vib Peak", if (vibPeakHz > 0f) "%.1f".format(vibPeakHz) else "—", "Hz")
        ),
        sampleRateLabel = activeSensor?.let { "maxRange=${it.maximumRange} $unit" } ?: "No sensors exposed",
        statusMessage = activeSensor?.let { "${it.name} · ${it.vendor} · ${it.power} mA" } ?: "No hardware sensors found.",
        onStart = if (activeSensor != null) ({ startSensor() }) else null,
        onStop = { stopSensor() },
        onReset = { v0Hist.clear(); v1Hist.clear(); v2Hist.clear(); recorded.clear(); latestSample = null },
        isRecording = isRecording,
        onToggleRecord = { isRecording = !isRecording },
        onExport = {
            val csv = SensorEngine.toCsv(activeSensor?.name ?: "sensor", unit, if (recorded.isNotEmpty()) recorded else v0Hist.mapIndexed { i, v -> SensorSample(i.toLong(), floatArrayOf(v), 0) })
            RecordingExportEngine.writeExportAndShare(context, "buds_sensor_${activeSensor?.type ?: 0}", csv.toByteArray(), ExportFormat.CSV)
        },
        visualization = { isFull ->
            MultiAxisLineChart(
                series = listOf(
                    tokens.seriesPrimary to v0Hist.toList(),
                    tokens.seriesSecondary to v1Hist.toList(),
                    tokens.seriesTertiary to v2Hist.toList()
                ),
                height = if (isFull) 320.dp else 190.dp,
                modifier = Modifier.padding(10.dp)
            )
        },
        controls = {
            Text("Detected hardware sensors (${allSensors.size})", style = MaterialTheme.typography.labelMedium)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                allSensors.forEachIndexed { idx, s ->
                    FilterChip(
                        selected = idx == selectedIdx,
                        onClick = {
                            val wasRunning = runState == ExperimentRunState.RUNNING
                            stopSensor()
                            selectedIdx = idx
                            v0Hist.clear(); v1Hist.clear(); v2Hist.clear(); recorded.clear(); latestSample = null
                            if (wasRunning) startSensor()
                        },
                        label = { Text(s.name.take(18)) }
                    )
                }
            }
            Text("Sampling rate", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    SensorManager.SENSOR_DELAY_NORMAL to "Normal",
                    SensorManager.SENSOR_DELAY_UI to "UI",
                    SensorManager.SENSOR_DELAY_GAME to "Game"
                ).forEach { (mode, label) ->
                    FilterChip(selected = delayMode == mode, onClick = { delayMode = mode; if (runState == ExperimentRunState.RUNNING) startSensor() }, label = { Text(label) })
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Device Battery Telemetry (NOT ambient temp)", style = MaterialTheme.typography.labelMedium)
                Text(
                    "${battery.percent ?: "—"}% · ${battery.chargingStatus} · ${battery.voltageMv?.let { "${it} mV" } ?: "—"} · Batt temp: ${battery.batteryTempC?.let { "$it °C" } ?: "—"}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    )
}
