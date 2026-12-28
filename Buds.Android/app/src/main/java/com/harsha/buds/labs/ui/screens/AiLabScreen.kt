package com.harsha.buds.labs.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.harsha.buds.labs.core.ExperimentRegistry
import com.harsha.buds.labs.core.ExperimentRunState
import com.harsha.buds.labs.core.MeasurementMetric
import com.harsha.buds.labs.core.PermissionCoordinator
import com.harsha.buds.labs.engines.AiEngine
import com.harsha.buds.labs.engines.AudioCaptureEngine
import com.harsha.buds.labs.engines.BenchmarkResult
import com.harsha.buds.labs.engines.VadResult
import com.harsha.buds.labs.ui.components.UniversalExperimentScaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun AiLabScreen(
    favoriteIds: Set<String>,
    onToggleFavorite: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val spec = remember { ExperimentRegistry.byId("ai.suite")!! }

    val benchmarks = remember { mutableStateListOf<BenchmarkResult>() }
    var models by remember { mutableStateOf(AiEngine.listModels(context)) }
    var vadThresh by remember { mutableFloatStateOf(-42f) }
    var vadResult by remember { mutableStateOf<VadResult?>(null) }
    var runState by remember { mutableStateOf(ExperimentRunState.IDLE) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val runningFlag = remember { AtomicBoolean(false) }
    var vadJob by remember { mutableStateOf<Job?>(null) }

    fun stopVad() {
        runningFlag.set(false)
        vadJob?.cancel()
        vadJob = null
        runState = ExperimentRunState.IDLE
    }

    fun startVad() {
        if (!PermissionCoordinator.hasPermission(context, Manifest.permission.RECORD_AUDIO)) {
            errorMsg = "Microphone permission needed for live VAD."
            return
        }
        stopVad()
        errorMsg = null
        runningFlag.set(true)
        runState = ExperimentRunState.RUNNING
        var lastUi = 0L
        vadJob = scope.launch {
            AudioCaptureEngine.captureLoop(
                sampleRateHz = 16_000,
                frameSize = 1024,
                runningFlag = runningFlag,
                onError = { errorMsg = it; runState = ExperimentRunState.ERROR },
                onFrame = { frame ->
                    val now = System.currentTimeMillis()
                    if (now - lastUi < 120L) return@captureLoop
                    lastUi = now
                    val res = AiEngine.analyzeVadAndEvent(frame, 16_000, vadThresh)
                    scope.launch { vadResult = res }
                }
            )
        }
    }

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startVad() else errorMsg = PermissionCoordinator.rationaleFor(Manifest.permission.RECORD_AUDIO)
    }

    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            runCatching {
                val name = (uri.lastPathSegment?.substringAfterLast('/') ?: "model.onnx").replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val dest = File(AiEngine.modelsDir(context), name)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { out -> input.copyTo(out) }
                }
                val hash = AiEngine.sha256File(dest).take(16)
                withContext(Dispatchers.Main) {
                    models = AiEngine.listModels(context)
                    statusMsg = "Imported $name (SHA-256: $hash…)"
                }
            }.onFailure { err ->
                withContext(Dispatchers.Main) { errorMsg = "Import failed: ${err.message}" }
            }
        }
    }

    DisposableEffect(Unit) { onDispose { stopVad() } }

    UniversalExperimentScaffold(
        spec = spec,
        runState = runState,
        isFavorite = spec.id in favoriteIds,
        onToggleFavorite = { onToggleFavorite(spec.id) },
        onBack = onBack,
        metrics = listOf(
            MeasurementMetric("Runtime", "CPU/ART"),
            MeasurementMetric("NPU", "Unverified"),
            MeasurementMetric("VAD", vadResult?.let { if (it.isSpeechLikely) "ACTIVE" else "IDLE" } ?: "—"),
            MeasurementMetric("Models", "${models.size}")
        ),
        statusMessage = statusMsg ?: "No cloud uploads. Bundled neural weights are intentionally omitted from the core APK.",
        errorMessage = errorMsg,
        onStart = {
            if (PermissionCoordinator.hasPermission(context, Manifest.permission.RECORD_AUDIO)) startVad()
            else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
        },
        onStop = { stopVad() },
        visualization = {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Classical VAD & Heuristic Event", style = MaterialTheme.typography.titleMedium)
                Text(
                    vadResult?.let { "${it.label}\nEnergy: ${"%.1f".format(it.energyDbfs)} dBFS · ZCR: ${"%.3f".format(it.zeroCrossingRate)} · Flatness: ${"%.2f".format(it.spectralFlatness)}" }
                        ?: "Tap Start to run live signal-based VAD (non-neural).",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                )
                if (benchmarks.isNotEmpty()) {
                    Text("CPU Benchmarks (Measured Wall-Clock)", style = MaterialTheme.typography.titleMedium)
                    benchmarks.forEach { b ->
                        Text("${b.workload}: ${"%.1f".format(b.elapsedMs)} ms (${b.throughputLabel})", style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
                    }
                }
                Text("Local Models (${models.size})", style = MaterialTheme.typography.titleMedium)
                if (models.isEmpty()) {
                    Text("No local .onnx/.tflite models imported yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    models.forEach { m ->
                        Text("${m.fileName} (${m.sizeBytes / 1024} KB) · sha256:${m.sha256Short}…", style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
                    }
                }
            }
        },
        controls = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    scope.launch {
                        statusMsg = "Running CPU benchmarks…"
                        val m = withContext(Dispatchers.Default) { AiEngine.benchmarkMatMul(128) }
                        val f = withContext(Dispatchers.Default) { AiEngine.benchmarkFft(200, 1024) }
                        benchmarks.clear(); benchmarks.add(m); benchmarks.add(f)
                        statusMsg = "Benchmark complete (CPU/ART only)."
                    }
                }) { Text("Run CPU benchmark") }
                OutlinedButton(onClick = { modelPicker.launch(arrayOf("*/*")) }) { Text("Import model") }
            }
            LabeledSlider("VAD energy threshold", vadThresh, -70f..-15f, "${vadThresh.toInt()} dBFS") { vadThresh = it }
        }
    )
}
