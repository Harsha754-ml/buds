package com.harsha.buds.labs.ui.screens

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.harsha.buds.labs.core.ExperimentRegistry
import com.harsha.buds.labs.core.ExperimentRunState
import com.harsha.buds.labs.core.MeasurementMetric
import com.harsha.buds.labs.core.RecordingExportEngine
import com.harsha.buds.labs.engines.BudsShaderRenderer
import com.harsha.buds.labs.engines.ShaderLibrary
import com.harsha.buds.labs.ui.components.UniversalExperimentScaffold

@Composable
fun ShaderLabScreen(
    favoriteIds: Set<String>,
    onToggleFavorite: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val spec = remember { ExperimentRegistry.byId("shader.playground")!! }
    var selectedPreset by remember { mutableStateOf(ShaderLibrary.PRESETS.first()) }
    var sourceCode by remember { mutableStateOf(selectedPreset.fragmentSource) }
    var showEditor by remember { mutableStateOf(false) }
    var compileOk by remember { mutableStateOf(true) }
    var compileLog by remember { mutableStateOf("GLES 2.0 ready") }
    var runState by remember { mutableStateOf(ExperimentRunState.RUNNING) }
    var paramA by remember { mutableFloatStateOf(0.5f) }
    var paramB by remember { mutableFloatStateOf(0.5f) }
    var tiltText by remember { mutableStateOf("0.0, 0.0") }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    val renderer = remember {
        BudsShaderRenderer(
            initialFragment = selectedPreset.fragmentSource,
            onCompileStatus = { ok, msg ->
                compileOk = ok
                compileLog = msg
            },
            onFrameCaptured = { bmp ->
                val res = RecordingExportEngine.saveBitmapPng(context, "buds_shader_${selectedPreset.id}", bmp, share = true)
                statusMsg = res.fold(onSuccess = { "Exported PNG (${it.name})." }, onFailure = { "Export failed: ${it.message}" })
            }
        )
    }

    // Optional accelerometer tilt uniform
    DisposableEffect(Unit) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val tx = (event.values[0] / 9.8f).coerceIn(-1f, 1f)
                val ty = (event.values[1] / 9.8f).coerceIn(-1f, 1f)
                renderer.tiltX = tx
                renderer.tiltY = ty
                tiltText = "${"%.2f".format(tx)}, ${"%.2f".format(ty)}"
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (accel != null) sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI)
        onDispose {
            sm?.unregisterListener(listener)
            renderer.release()
        }
    }

    renderer.paramA = paramA
    renderer.paramB = paramB
    renderer.isPaused = (runState != ExperimentRunState.RUNNING)

    UniversalExperimentScaffold(
        spec = spec,
        runState = runState,
        isFavorite = spec.id in favoriteIds,
        onToggleFavorite = { onToggleFavorite(spec.id) },
        onBack = onBack,
        metrics = listOf(
            MeasurementMetric("Preset", selectedPreset.title.take(14)),
            MeasurementMetric("Status", if (compileOk) "OK" else "ERR"),
            MeasurementMetric("Tilt", tiltText)
        ),
        sampleRateLabel = "GLES 2.0",
        statusMessage = statusMsg ?: compileLog,
        errorMessage = if (!compileOk) compileLog else null,
        onStart = { runState = ExperimentRunState.RUNNING },
        onPause = { runState = ExperimentRunState.PAUSED },
        onReset = {
            sourceCode = selectedPreset.fragmentSource
            paramA = 0.5f; paramB = 0.5f
            renderer.touchX = 0.5f; renderer.touchY = 0.5f
            renderer.requestCompile(sourceCode)
        },
        onExport = { renderer.requestCapture() },
        visualization = { isFull ->
            AndroidView(
                factory = { ctx ->
                    GLSurfaceView(ctx).apply {
                        setEGLContextClientVersion(2)
                        setRenderer(renderer)
                        renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                        setOnTouchListener { v, event ->
                            if (event.action == MotionEvent.ACTION_MOVE || event.action == MotionEvent.ACTION_DOWN) {
                                renderer.touchX = (event.x / v.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                renderer.touchY = 1f - (event.y / v.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                v.performClick()
                            }
                            true
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isFull) 520.dp else 250.dp)
            )
        },
        controls = {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ShaderLibrary.PRESETS.forEach { preset ->
                    FilterChip(
                        selected = selectedPreset.id == preset.id,
                        onClick = {
                            selectedPreset = preset
                            sourceCode = preset.fragmentSource
                            renderer.requestCompile(sourceCode)
                        },
                        label = { Text(preset.title) }
                    )
                }
            }
            LabeledSlider("uParamA", paramA, 0f..1f, "%.2f".format(paramA)) { paramA = it }
            LabeledSlider("uParamB", paramB, 0f..1f, "%.2f".format(paramB)) { paramB = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { showEditor = !showEditor }) {
                    Text(if (showEditor) "Hide GLSL editor" else "Edit GLSL source")
                }
                if (showEditor) {
                    Button(onClick = { renderer.requestCompile(sourceCode) }) {
                        Text("Compile")
                    }
                }
            }
            if (showEditor) {
                OutlinedTextField(
                    value = sourceCode,
                    onValueChange = { sourceCode = it },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth().height(200.dp)
                )
            }
        }
    )
}
