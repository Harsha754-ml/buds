package com.harsha.buds.labs.ui.screens

import android.Manifest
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
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.harsha.buds.labs.core.ExperimentRegistry
import com.harsha.buds.labs.core.ExperimentRunState
import com.harsha.buds.labs.core.ExportFormat
import com.harsha.buds.labs.core.MeasurementMetric
import com.harsha.buds.labs.core.PermissionCoordinator
import com.harsha.buds.labs.core.PresetEngine
import com.harsha.buds.labs.core.RecordingExportEngine
import com.harsha.buds.labs.engines.AudioCaptureEngine
import com.harsha.buds.labs.engines.AudioStats
import com.harsha.buds.labs.engines.BiquadType
import com.harsha.buds.labs.engines.DspEngine
import com.harsha.buds.labs.engines.FingerprintEntry
import com.harsha.buds.labs.engines.WaveformType
import com.harsha.buds.labs.engines.WindowFunction
import com.harsha.buds.labs.ui.components.FilterResponseCanvas
import com.harsha.buds.labs.ui.components.SpectrogramCanvas
import com.harsha.buds.labs.ui.components.SpectrumCanvas
import com.harsha.buds.labs.ui.components.UniversalExperimentScaffold
import com.harsha.buds.labs.ui.components.WaveformCanvas
import com.harsha.buds.ui.theme.LocalBudsLabTokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.pow

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DspLabScreen(
    initialExperimentId: String?,
    favoriteIds: Set<String>,
    onToggleFavorite: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tokens = LocalBudsLabTokens.current

    var activeId by remember(initialExperimentId) {
        mutableStateOf(initialExperimentId ?: "dsp.spectrum")
    }
    val spec = remember(activeId) {
        ExperimentRegistry.byId(activeId) ?: ExperimentRegistry.byId("dsp.spectrum")!!
    }

    // ── Shared Live Spectrum State ──
    var runState by remember { mutableStateOf(ExperimentRunState.IDLE) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var fftSize by remember { mutableIntStateOf(2048) }
    var windowFn by remember { mutableStateOf(WindowFunction.HANN) }
    var logScale by remember { mutableStateOf(true) }
    var peakHoldEnabled by remember { mutableStateOf(true) }
    var waveform by remember { mutableStateOf(FloatArray(0)) }
    var spectrum by remember { mutableStateOf(FloatArray(0)) }
    var peakHold by remember { mutableStateOf<FloatArray?>(null) }
    val spectrogramHistory = remember { mutableStateListOf<FloatArray>() }
    var stats by remember { mutableStateOf<AudioStats?>(null) }
    val runningFlag = remember { AtomicBoolean(false) }
    var captureJob by remember { mutableStateOf<Job?>(null) }

    fun stopCapture() {
        runningFlag.set(false)
        captureJob?.cancel()
        captureJob = null
        runState = ExperimentRunState.IDLE
    }

    fun startMicCapture() {
        if (!PermissionCoordinator.hasPermission(context, Manifest.permission.RECORD_AUDIO)) {
            errorMsg = "Microphone permission required for live capture. Tap Start after granting."
            return
        }
        stopCapture()
        errorMsg = null
        statusMsg = "Capturing live uncalibrated microphone PCM…"
        runningFlag.set(true)
        runState = ExperimentRunState.RUNNING
        val win = DspEngine.buildWindow(fftSize, windowFn)
        val re = DoubleArray(fftSize); val im = DoubleArray(fftSize)
        var lastUiMs = 0L
        captureJob = scope.launch {
            AudioCaptureEngine.captureLoop(
                sampleRateHz = AudioCaptureEngine.DEFAULT_SAMPLE_RATE,
                frameSize = fftSize,
                runningFlag = runningFlag,
                onError = { msg -> errorMsg = msg; runState = ExperimentRunState.ERROR },
                onFrame = { frame ->
                    val now = System.currentTimeMillis()
                    if (now - lastUiMs < 45L) return@captureLoop
                    lastUiMs = now
                    val mag = DspEngine.magnitudeSpectrumDbfs(frame, fftSize, win, re, im)
                    val st = DspEngine.analyzeFrame(frame, mag, AudioCaptureEngine.DEFAULT_SAMPLE_RATE.toFloat(), fftSize)
                    val wfCopy = frame.copyOf()
                    scope.launch {
                        waveform = wfCopy
                        spectrum = mag
                        stats = st
                        peakHold = if (peakHoldEnabled) {
                            val prev = peakHold
                            if (prev == null || prev.size != mag.size) mag.copyOf()
                            else FloatArray(mag.size) { k -> maxOf(mag[k], prev[k] - 0.35f) }
                        } else null
                        spectrogramHistory.add(mag.copyOf())
                        if (spectrogramHistory.size > 48) spectrogramHistory.removeAt(0)
                    }
                }
            )
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startMicCapture()
        else errorMsg = PermissionCoordinator.rationaleFor(Manifest.permission.RECORD_AUDIO)
    }

    // ── Biquad Filter Designer State ──
    var filterType by remember { mutableStateOf(BiquadType.PEAKING) }
    var cutoffHz by remember { mutableFloatStateOf(1000f) }
    var filterGainDb by remember { mutableFloatStateOf(6f) }
    var filterQ by remember { mutableFloatStateOf(1.2f) }
    val biquad = remember(filterType, cutoffHz, filterGainDb, filterQ) {
        DspEngine.designBiquad(filterType, cutoffHz.toDouble(), 48_000.0, filterQ.toDouble(), filterGainDb.toDouble())
    }
    val responseCurve = remember(biquad) {
        FloatArray(128) { i ->
            val f = 20.0 * (20000.0 / 20.0).pow(i.toDouble() / 127.0)
            biquad.responseAt(f, 48_000.0).first.toFloat()
        }
    }

    // ── Signal Generator State ──
    var genType by remember { mutableStateOf(WaveformType.SINE) }
    var genFreq by remember { mutableFloatStateOf(440f) }
    var genSweepEnd by remember { mutableFloatStateOf(4000f) }
    var genAmp by remember { mutableFloatStateOf(0.22f) }
    var genDuration by remember { mutableFloatStateOf(1.5f) }
    var playJob by remember { mutableStateOf<Job?>(null) }
    val genPreview = remember(genType, genFreq, genSweepEnd, genAmp) {
        DspEngine.generateSignal(genType, 44_100, 0.08f, genFreq, genSweepEnd, genAmp)
    }

    // ── Audio Processing & Music Intel State ──
    var procThresh by remember { mutableFloatStateOf(-18f) }
    var procRatio by remember { mutableFloatStateOf(4f) }
    var procGate by remember { mutableFloatStateOf(-48f) }
    var procBass by remember { mutableFloatStateOf(0f) }
    var procEchoMs by remember { mutableFloatStateOf(0f) }
    val testPulse = remember {
        DspEngine.generateSignal(WaveformType.MULTI_TONE, 22_050, 1.0f, 220f, 880f, 0.45f)
    }
    val processed = remember(procThresh, procRatio, procGate, procBass, procEchoMs) {
        DspEngine.processChain(testPulse, 22_050, procThresh, procRatio, procGate, 0f, procBass, procEchoMs)
    }
    val catalog = remember { mutableStateListOf<FingerprintEntry>() }
    val currentFp = remember(processed) {
        val win = DspEngine.buildWindow(1024, WindowFunction.HANN)
        DspEngine.computeFingerprint("Current buffer", DspEngine.magnitudeSpectrumDbfs(processed.samples, 1024, win))
    }

    DisposableEffect(Unit) {
        onDispose {
            stopCapture()
            playJob?.cancel()
        }
    }

    val metrics = when (activeId) {
        "dsp.spectrum" -> listOf(
            MeasurementMetric("Peak", stats?.peakDbfs?.let { "%.1f".format(it) } ?: "—", "dBFS"),
            MeasurementMetric("RMS", stats?.rmsDbfs?.let { "%.1f".format(it) } ?: "—", "dBFS"),
            MeasurementMetric("Dom Freq", stats?.dominantFreqHz?.let { if (it > 0) "%.0f".format(it) else "—" } ?: "—", "Hz"),
            MeasurementMetric("Pitch", stats?.pitchHz?.let { "%.1f".format(it) } ?: "—", "Hz"),
            MeasurementMetric("Centroid", stats?.spectralCentroidHz?.let { "%.0f".format(it) } ?: "—", "Hz")
        )
        "dsp.filters" -> listOf(
            MeasurementMetric("Type", filterType.label),
            MeasurementMetric("Cutoff", "%.0f".format(cutoffHz), "Hz"),
            MeasurementMetric("Q", "%.2f".format(filterQ)),
            MeasurementMetric("Stability", if (biquad.isStable) "STABLE" else "UNSTABLE")
        )
        "dsp.generator" -> listOf(
            MeasurementMetric("Wave", genType.label),
            MeasurementMetric("Freq", "%.0f".format(genFreq), "Hz"),
            MeasurementMetric("Safe Amp", "%.0f".format(genAmp * 100f), "% FS"),
            MeasurementMetric("Duration", "%.1f".format(genDuration), "s")
        )
        else -> listOf(
            MeasurementMetric("Max GR", "%.1f".format(processed.maxGainReductionDb), "dB"),
            MeasurementMetric("Peak Out", "%.1f".format(processed.peakAfterDbfs), "dBFS"),
            MeasurementMetric("Est. BPM", DspEngine.estimateBpm(processed.samples, 22_050)?.let { "%.0f".format(it) } ?: "—", "BPM"),
            MeasurementMetric("FP Hash", currentFp.hash.take(8))
        )
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // Internal categorical experiment tabs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                "dsp.spectrum" to "Live Analysis",
                "dsp.filters" to "Filters",
                "dsp.generator" to "Signal Gen",
                "dsp.processing" to "Process & Intel"
            ).forEach { (id, label) ->
                FilterChip(
                    selected = activeId == id,
                    onClick = {
                        if (activeId != id) {
                            stopCapture()
                            playJob?.cancel()
                            errorMsg = null
                            statusMsg = null
                            activeId = id
                        }
                    },
                    label = { Text(label) }
                )
            }
        }

        UniversalExperimentScaffold(
            spec = spec,
            runState = runState,
            isFavorite = spec.id in favoriteIds,
            onToggleFavorite = { onToggleFavorite(spec.id) },
            onBack = onBack,
            metrics = metrics,
            sampleRateLabel = if (activeId == "dsp.filters") "fs=48 kHz" else "fs=44.1 kHz",
            statusMessage = statusMsg,
            errorMessage = errorMsg,
            onStart = when (activeId) {
                "dsp.spectrum" -> ({
                    if (PermissionCoordinator.hasPermission(context, Manifest.permission.RECORD_AUDIO)) startMicCapture()
                    else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                })
                "dsp.generator" -> ({
                    playJob?.cancel()
                    runState = ExperimentRunState.RUNNING
                    statusMsg = "Playing safe tone (${(genAmp * 100).toInt()}% FS cap)…"
                    val buf = DspEngine.generateSignal(genType, 44_100, genDuration, genFreq, genSweepEnd, genAmp)
                    playJob = scope.launch {
                        AudioCaptureEngine.playMonoBuffer(buf, 44_100) {
                            runState = ExperimentRunState.IDLE
                            statusMsg = "Playback finished."
                        }
                    }
                })
                else -> null
            },
            onStop = when (activeId) {
                "dsp.spectrum" -> ({ stopCapture(); statusMsg = "Stopped and released microphone." })
                "dsp.generator" -> ({ playJob?.cancel(); runState = ExperimentRunState.IDLE; statusMsg = "Playback stopped immediately." })
                else -> null
            },
            onReset = {
                when (activeId) {
                    "dsp.spectrum" -> { fftSize = 2048; windowFn = WindowFunction.HANN; logScale = true; peakHold = null; spectrogramHistory.clear() }
                    "dsp.filters" -> { filterType = BiquadType.PEAKING; cutoffHz = 1000f; filterGainDb = 6f; filterQ = 1.2f }
                    "dsp.generator" -> { genType = WaveformType.SINE; genFreq = 440f; genSweepEnd = 4000f; genAmp = 0.22f; genDuration = 1.5f }
                    else -> { procThresh = -18f; procRatio = 4f; procGate = -48f; procBass = 0f; procEchoMs = 0f }
                }
                statusMsg = "Defaults restored."
            },
            onSavePreset = {
                val params = when (activeId) {
                    "dsp.filters" -> mapOf("type" to filterType.name, "cutoff" to "$cutoffHz", "gain" to "$filterGainDb", "q" to "$filterQ")
                    "dsp.generator" -> mapOf("wave" to genType.name, "freq" to "$genFreq", "amp" to "$genAmp")
                    else -> mapOf("fftSize" to "$fftSize", "window" to windowFn.name)
                }
                PresetEngine.save(context, spec.id, "${spec.subCategory} preset", params)
                statusMsg = "Saved local preset."
            },
            onExport = {
                when (activeId) {
                    "dsp.generator" -> {
                        val buf = DspEngine.generateSignal(genType, 44_100, genDuration, genFreq, genSweepEnd, genAmp)
                        val wav = RecordingExportEngine.encodeMonoWav(buf, 44_100)
                        RecordingExportEngine.writeExportAndShare(context, "buds_signal_${genType.name.lowercase()}", wav, ExportFormat.WAV)
                    }
                    "dsp.filters" -> {
                        val csv = buildString {
                            appendLine("freq_hz,magnitude_db")
                            responseCurve.forEachIndexed { i, db ->
                                val f = 20.0 * (20000.0 / 20.0).pow(i.toDouble() / 127.0)
                                appendLine("%.1f,%.3f".format(f, db))
                            }
                        }
                        RecordingExportEngine.writeExportAndShare(context, "buds_filter_response", csv.toByteArray(), ExportFormat.CSV)
                    }
                    else -> {
                        val json = RecordingExportEngine.buildMetadataJson(
                            spec.id, "DSP Spectrum/Stats", 44100, "dBFS", "Uncalibrated"
                        )
                        RecordingExportEngine.writeExportAndShare(context, "buds_dsp_snapshot", json.toByteArray(), ExportFormat.JSON)
                    }
                }
            },
            visualization = { isFull ->
                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    when (activeId) {
                        "dsp.spectrum" -> {
                            SpectrumCanvas(
                                spectrumDbfs = spectrum,
                                peakHoldDbfs = peakHold,
                                logScale = logScale,
                                height = if (isFull) 300.dp else 170.dp
                            )
                            WaveformCanvas(samples = waveform, height = if (isFull) 120.dp else 80.dp, lineColor = tokens.seriesSecondary)
                            SpectrogramCanvas(history = spectrogramHistory, height = if (isFull) 180.dp else 85.dp)
                        }
                        "dsp.filters" -> {
                            FilterResponseCanvas(magDb = responseCurve, height = if (isFull) 340.dp else 190.dp)
                            Text(
                                "b0=${"%.4f".format(biquad.b0)}  b1=${"%.4f".format(biquad.b1)}  b2=${"%.4f".format(biquad.b2)}  a1=${"%.4f".format(biquad.a1)}  a2=${"%.4f".format(biquad.a2)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        "dsp.generator" -> {
                            WaveformCanvas(samples = genPreview, height = if (isFull) 300.dp else 160.dp)
                            Text(
                                "Safety cap active (max 50% FS). Never auto-plays on launch.",
                                style = MaterialTheme.typography.labelSmall,
                                color = tokens.statusWarning
                            )
                        }
                        else -> {
                            WaveformCanvas(samples = testPulse.copyOfRange(0, minOf(1024, testPulse.size)), height = 80.dp, lineColor = tokens.seriesTertiary)
                            WaveformCanvas(samples = processed.samples.copyOfRange(0, minOf(1024, processed.samples.size)), height = 100.dp)
                            Text(
                                "Local buffer demo (not system-wide audio). Constellation bins: ${currentFp.peakBins.joinToString()}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            },
            controls = {
                when (activeId) {
                    "dsp.spectrum" -> {
                        Text("FFT size", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(512, 1024, 2048, 4096).forEach { n ->
                                FilterChip(selected = fftSize == n, onClick = { fftSize = n }, label = { Text("$n") })
                            }
                        }
                        Text("Window function", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WindowFunction.entries.forEach { wf ->
                                FilterChip(selected = windowFn == wf, onClick = { windowFn = wf }, label = { Text(wf.label) })
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Log frequency axis", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = logScale, onCheckedChange = { logScale = it })
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Peak hold trace", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = peakHoldEnabled, onCheckedChange = { peakHoldEnabled = it; if (!it) peakHold = null })
                        }
                    }
                    "dsp.filters" -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            BiquadType.entries.forEach { t ->
                                FilterChip(selected = filterType == t, onClick = { filterType = t }, label = { Text(t.label) })
                            }
                        }
                        LabeledSlider("Cutoff frequency", cutoffHz, 40f..16000f, "${cutoffHz.toInt()} Hz") { cutoffHz = it }
                        LabeledSlider("Gain", filterGainDb, -18f..18f, "${"%.1f".format(filterGainDb)} dB") { filterGainDb = it }
                        LabeledSlider("Q factor", filterQ, 0.2f..10f, "%.2f".format(filterQ)) { filterQ = it }
                    }
                    "dsp.generator" -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WaveformType.entries.forEach { w ->
                                FilterChip(selected = genType == w, onClick = { genType = w }, label = { Text(w.label) })
                            }
                        }
                        LabeledSlider("Frequency", genFreq, 40f..8000f, "${genFreq.toInt()} Hz") { genFreq = it }
                        if (genType == WaveformType.SWEEP) {
                            LabeledSlider("Sweep end", genSweepEnd, 100f..14000f, "${genSweepEnd.toInt()} Hz") { genSweepEnd = it }
                        }
                        LabeledSlider("Safe amplitude (capped 50%)", genAmp, 0.02f..0.5f, "${(genAmp * 100).toInt()}%") { genAmp = it }
                        LabeledSlider("Duration", genDuration, 0.2f..5f, "${"%.1f".format(genDuration)} s") { genDuration = it }
                    }
                    else -> {
                        LabeledSlider("Compressor threshold", procThresh, -40f..-2f, "${procThresh.toInt()} dBFS") { procThresh = it }
                        LabeledSlider("Ratio", procRatio, 1f..12f, "${"%.1f".format(procRatio)}:1") { procRatio = it }
                        LabeledSlider("Noise gate", procGate, -70f..-15f, "${procGate.toInt()} dBFS") { procGate = it }
                        LabeledSlider("Bass shelf (120 Hz)", procBass, -12f..12f, "${procBass.toInt()} dB") { procBass = it }
                        LabeledSlider("Echo delay", procEchoMs, 0f..350f, "${procEchoMs.toInt()} ms") { procEchoMs = it }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                catalog.add(currentFp.copy(label = "Sample #${catalog.size + 1}"))
                                statusMsg = "Stored fingerprint ${currentFp.hash} in local catalog (${catalog.size} items)."
                            }) { Text("Save fingerprint") }
                            OutlinedButton(onClick = {
                                val hit = DspEngine.matchLocalFingerprint(currentFp, catalog)
                                statusMsg = if (hit != null) "Best local match: ${hit.first.label} (${(hit.second * 100).toInt()}% overlap)"
                                else "Local catalog is empty."
                            }) { Text("Match local") }
                        }
                    }
                }
            }
        )
    }
}

@Composable
internal fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valueLabel, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}
