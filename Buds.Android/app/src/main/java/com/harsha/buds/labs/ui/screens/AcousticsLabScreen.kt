package com.harsha.buds.labs.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.harsha.buds.labs.core.ExperimentRegistry
import com.harsha.buds.labs.core.ExperimentRunState
import com.harsha.buds.labs.core.ExportFormat
import com.harsha.buds.labs.core.MeasurementMetric
import com.harsha.buds.labs.core.PermissionCoordinator
import com.harsha.buds.labs.core.RecordingExportEngine
import com.harsha.buds.labs.engines.AcousticsEngine
import com.harsha.buds.labs.engines.AudioCaptureEngine
import com.harsha.buds.labs.engines.DspEngine
import com.harsha.buds.labs.ui.components.MultiAxisLineChart
import com.harsha.buds.labs.ui.components.UniversalExperimentScaffold
import com.harsha.buds.ui.theme.LocalBudsLabTokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun AcousticsLabScreen(
    initialExperimentId: String?,
    favoriteIds: Set<String>,
    onToggleFavorite: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tokens = LocalBudsLabTokens.current
    var activeId by remember(initialExperimentId) { mutableStateOf(initialExperimentId ?: "acoustics.meter") }
    val spec = remember(activeId) { ExperimentRegistry.byId(activeId) ?: ExperimentRegistry.byId("acoustics.meter")!! }

    // Meter state
    var runState by remember { mutableStateOf(ExperimentRunState.IDLE) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var currentDb by remember { mutableFloatStateOf(-90f) }
    var peakDb by remember { mutableFloatStateOf(-90f) }
    var floorDb by remember { mutableFloatStateOf(-90f) }
    var echoMs by remember { mutableStateOf<Float?>(null) }
    var rt60Sec by remember { mutableStateOf<Float?>(null) }
    val dbHistory = remember { mutableStateListOf<Float>() }
    val runningFlag = remember { AtomicBoolean(false) }
    var job by remember { mutableStateOf<Job?>(null) }

    fun stopMeter() {
        runningFlag.set(false)
        job?.cancel()
        job = null
        runState = ExperimentRunState.IDLE
    }

    fun startMeter() {
        if (!PermissionCoordinator.hasPermission(context, Manifest.permission.RECORD_AUDIO)) {
            errorMsg = "Microphone permission needed for relative dBFS measurement."
            return
        }
        stopMeter()
        errorMsg = null
        peakDb = -90f
        floorDb = 0f
        runningFlag.set(true)
        runState = ExperimentRunState.RUNNING
        var lastUi = 0L
        job = scope.launch {
            AudioCaptureEngine.captureLoop(
                sampleRateHz = 44_100,
                frameSize = 4096,
                runningFlag = runningFlag,
                onError = { errorMsg = it; runState = ExperimentRunState.ERROR },
                onFrame = { frame ->
                    val now = System.currentTimeMillis()
                    if (now - lastUi < 80L) return@captureLoop
                    lastUi = now
                    var sumSq = 0.0; var pk = 0f
                    for (s in frame) { sumSq += s * s; val a = kotlin.math.abs(s); if (a > pk) pk = a }
                    val rms = kotlin.math.sqrt(sumSq / frame.size).toFloat()
                    val rmsDb = DspEngine.linearToDbfs(rms)
                    val pkDb = DspEngine.linearToDbfs(pk)
                    val echo = AcousticsEngine.estimateEchoDelayMs(frame, 44_100)
                    val rt = AcousticsEngine.estimateRt60Schroeder(frame, 44_100).first
                    scope.launch {
                        currentDb = rmsDb
                        if (pkDb > peakDb) peakDb = pkDb
                        if (rmsDb > -110f && rmsDb < floorDb) floorDb = rmsDb
                        if (echo != null) echoMs = echo
                        if (rt != null) rt60Sec = rt
                        dbHistory.add(rmsDb)
                        if (dbHistory.size > 60) dbHistory.removeAt(0)
                    }
                }
            )
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startMeter() else errorMsg = PermissionCoordinator.rationaleFor(Manifest.permission.RECORD_AUDIO)
    }

    // Room sim state
    var roomL by remember { mutableFloatStateOf(5.0f) }
    var roomW by remember { mutableFloatStateOf(4.0f) }
    var roomH by remember { mutableFloatStateOf(2.8f) }
    var absorption by remember { mutableFloatStateOf(0.25f) }
    var srcFracX by remember { mutableFloatStateOf(0.25f) }
    var lstFracX by remember { mutableFloatStateOf(0.75f) }
    val sim = remember(roomL, roomW, roomH, absorption, srcFracX, lstFracX) {
        AcousticsEngine.simulateRoom(roomL, roomW, roomH, absorption, roomL * srcFracX, roomW * 0.45f, roomL * lstFracX, roomW * 0.55f)
    }

    DisposableEffect(Unit) { onDispose { stopMeter() } }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = activeId == "acoustics.meter", onClick = { activeId = "acoustics.meter" }, label = { Text("Level & RT60") })
            FilterChip(selected = activeId == "acoustics.room_sim", onClick = { stopMeter(); activeId = "acoustics.room_sim" }, label = { Text("Room Simulation") })
        }

        UniversalExperimentScaffold(
            spec = spec,
            runState = if (activeId == "acoustics.meter") runState else ExperimentRunState.IDLE,
            isFavorite = spec.id in favoriteIds,
            onToggleFavorite = { onToggleFavorite(spec.id) },
            onBack = onBack,
            metrics = if (activeId == "acoustics.meter") listOf(
                MeasurementMetric("RMS (uncal)", "%.1f".format(currentDb), "dBFS"),
                MeasurementMetric("Peak", "%.1f".format(peakDb), "dBFS"),
                MeasurementMetric("Floor", if (floorDb <= -0.1f) "%.1f".format(floorDb) else "—", "dBFS"),
                MeasurementMetric("Echo lag", echoMs?.let { "%.1f".format(it) } ?: "—", "ms"),
                MeasurementMetric("RT60 (est)", rt60Sec?.let { "%.2f".format(it) } ?: "—", "s")
            ) else listOf(
                MeasurementMetric("Volume", "%.1f".format(sim.volumeM3), "m³"),
                MeasurementMetric("Sabine RT60", "%.2f".format(sim.sabineRt60Sec), "s"),
                MeasurementMetric("Eyring RT60", "%.2f".format(sim.eyringRt60Sec), "s"),
                MeasurementMetric("Paths", "${sim.paths.size}")
            ),
            statusMessage = if (activeId == "acoustics.meter") "Relative dBFS only — uncalibrated phone mic cannot measure true dB SPL." else "SIMULATION: 2D top-down specular shoebox Image-Source Method.",
            errorMessage = errorMsg,
            onStart = if (activeId == "acoustics.meter") ({
                if (PermissionCoordinator.hasPermission(context, Manifest.permission.RECORD_AUDIO)) startMeter()
                else permLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }) else null,
            onStop = if (activeId == "acoustics.meter") ({ stopMeter() }) else null,
            onReset = {
                if (activeId == "acoustics.meter") { dbHistory.clear(); peakDb = -90f; floorDb = 0f; echoMs = null; rt60Sec = null }
                else { roomL = 5f; roomW = 4f; roomH = 2.8f; absorption = 0.25f; srcFracX = 0.25f; lstFracX = 0.75f }
            },
            onExport = {
                val content = if (activeId == "acoustics.meter") {
                    "index,rms_dbfs\n" + dbHistory.mapIndexed { i, v -> "$i,$v" }.joinToString("\n")
                } else {
                    RecordingExportEngine.buildMetadataJson(spec.id, "Room ISM Sim", parameters = mapOf("L" to "$roomL", "W" to "$roomW", "H" to "$roomH", "sabineRt60" to "${sim.sabineRt60Sec}"))
                }
                RecordingExportEngine.writeExportAndShare(
                    context, "buds_acoustics", content.toByteArray(),
                    if (activeId == "acoustics.meter") ExportFormat.CSV else ExportFormat.JSON
                )
            },
            visualization = { isFull ->
                if (activeId == "acoustics.meter") {
                    MultiAxisLineChart(
                        series = listOf(tokens.seriesPrimary to dbHistory.toList()),
                        height = if (isFull) 300.dp else 180.dp,
                        modifier = Modifier.padding(10.dp)
                    )
                } else {
                    Canvas(modifier = Modifier.fillMaxWidth().height(if (isFull) 320.dp else 210.dp).padding(16.dp)) {
                        val scale = minOf(size.width / roomL, size.height / roomW)
                        val ox = (size.width - roomL * scale) / 2f
                        val oy = (size.height - roomW * scale) / 2f
                        drawRect(tokens.chartAxis, Offset(ox, oy), Size(roomL * scale, roomW * scale), style = Stroke(3f))
                        sim.paths.forEach { p ->
                            val color = if (p.order == 0) tokens.seriesPrimary else tokens.seriesTertiary.copy(alpha = 0.75f)
                            for (i in 0 until p.points.lastIndex) {
                                val a = p.points[i]; val b = p.points[i + 1]
                                drawLine(color, Offset(ox + a.first * scale, oy + a.second * scale), Offset(ox + b.first * scale, oy + b.second * scale), strokeWidth = if (p.order == 0) 3f else 1.5f)
                            }
                        }
                        drawCircle(tokens.seriesWarning, 9f, Offset(ox + roomL * srcFracX * scale, oy + roomW * 0.45f * scale))
                        drawCircle(tokens.seriesSecondary, 9f, Offset(ox + roomL * lstFracX * scale, oy + roomW * 0.55f * scale))
                    }
                }
            },
            controls = {
                if (activeId == "acoustics.meter") {
                    Text(
                        "Tap Start to sample the microphone and clap gently to estimate Schroeder RT60 / echo delay. Zero audio is saved unless you tap Export.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LabeledSlider("Room length", roomL, 2f..15f, "${"%.1f".format(roomL)} m") { roomL = it }
                    LabeledSlider("Room width", roomW, 2f..12f, "${"%.1f".format(roomW)} m") { roomW = it }
                    LabeledSlider("Ceiling height", roomH, 2f..8f, "${"%.1f".format(roomH)} m") { roomH = it }
                    LabeledSlider("Avg wall absorption (α)", absorption, 0.05f..0.85f, "%.2f".format(absorption)) { absorption = it }
                    LabeledSlider("Source X position", srcFracX, 0.1f..0.9f, "${"%.1f".format(roomL * srcFracX)} m") { srcFracX = it }
                    LabeledSlider("Listener X position", lstFracX, 0.1f..0.9f, "${"%.1f".format(roomL * lstFracX)} m") { lstFracX = it }
                }
            }
        )
    }
}
