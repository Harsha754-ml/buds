package com.harsha.buds.labs.ui.screens

import android.Manifest
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.harsha.buds.labs.core.ExperimentRegistry
import com.harsha.buds.labs.core.ExperimentRunState
import com.harsha.buds.labs.core.MeasurementMetric
import com.harsha.buds.labs.core.PermissionCoordinator
import com.harsha.buds.labs.core.RecordingExportEngine
import com.harsha.buds.labs.engines.Camera2FrameSource
import com.harsha.buds.labs.engines.VisionEngine
import com.harsha.buds.labs.engines.VisionFilter
import com.harsha.buds.labs.ui.components.UniversalExperimentScaffold

@Composable
fun VisionLabScreen(
    favoriteIds: Set<String>,
    onToggleFavorite: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val spec = remember { ExperimentRegistry.byId("vision.classical")!! }
    var filter by remember { mutableStateOf(VisionFilter.CANNY) }
    var threshold by remember { mutableFloatStateOf(85f) }
    var splitRatio by remember { mutableFloatStateOf(0.5f) }
    var useCamera by remember { mutableStateOf(false) }
    var useFront by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val frameW = 160; val frameH = 120
    var sourceArgb by remember { mutableStateOf(VisionEngine.generateCalibrationTarget(frameW, frameH)) }
    var prevGray by remember { mutableStateOf<IntArray?>(null) }
    var camSource by remember { mutableStateOf<Camera2FrameSource?>(null) }

    fun stopCam() { camSource?.stop(); camSource = null; useCamera = false }

    fun startCam() {
        if (!PermissionCoordinator.hasPermission(context, Manifest.permission.CAMERA)) {
            errorMsg = "CAMERA permission required for live frames."
            return
        }
        stopCam()
        errorMsg = null
        val src = Camera2FrameSource(
            context = context,
            targetWidth = frameW,
            targetHeight = frameH,
            onFrame = { argb, _, _ -> sourceArgb = argb },
            onError = { errorMsg = it; useCamera = false }
        )
        camSource = src
        src.start(useFront = useFront)
        useCamera = true
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startCam() else errorMsg = PermissionCoordinator.rationaleFor(Manifest.permission.CAMERA)
    }

    val result = remember(sourceArgb, filter, threshold) {
        val res = VisionEngine.apply(sourceArgb, frameW, frameH, filter, threshold.toInt(), prevGray)
        prevGray = VisionEngine.toGrayscale(sourceArgb)
        res
    }

    val displayBmp = remember(result, sourceArgb, splitRatio) {
        val splitX = (splitRatio * frameW).toInt().coerceIn(0, frameW)
        val merged = IntArray(frameW * frameH) { i ->
            val x = i % frameW
            if (x < splitX) sourceArgb[i] else result.processedArgb[i]
        }
        Bitmap.createBitmap(merged, frameW, frameH, Bitmap.Config.ARGB_8888)
    }

    DisposableEffect(Unit) { onDispose { stopCam() } }

    UniversalExperimentScaffold(
        spec = spec,
        runState = if (useCamera) ExperimentRunState.RUNNING else ExperimentRunState.IDLE,
        isFavorite = spec.id in favoriteIds,
        onToggleFavorite = { onToggleFavorite(spec.id) },
        onBack = onBack,
        metrics = listOf(
            MeasurementMetric("Luma", "%.0f".format(result.stats.meanLuma)),
            MeasurementMetric("Sharpness", "%.0f".format(result.stats.sharpnessLaplacian)),
            MeasurementMetric("Corners", "${result.stats.cornerCount}"),
            MeasurementMetric("Source", if (useCamera) "CAM2" else "TEST")
        ),
        sampleRateLabel = "${frameW}×${frameH} CPU",
        statusMessage = if (useCamera) "Live Camera2 stream (left: original, right: ${filter.label})." else "Synthetic calibration target (tap Start for live Camera2).",
        errorMessage = errorMsg,
        onStart = {
            if (PermissionCoordinator.hasPermission(context, Manifest.permission.CAMERA)) startCam()
            else permLauncher.launch(Manifest.permission.CAMERA)
        },
        onStop = {
            stopCam()
            sourceArgb = VisionEngine.generateCalibrationTarget(frameW, frameH)
        },
        onReset = { filter = VisionFilter.CANNY; threshold = 85f; splitRatio = 0.5f },
        onExport = { RecordingExportEngine.saveBitmapPng(context, "buds_vision_${filter.name.lowercase()}", displayBmp, share = true) },
        visualization = { isFull ->
            Image(
                bitmap = displayBmp.asImageBitmap(),
                contentDescription = "Vision ${filter.label}",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().height(if (isFull) 400.dp else 240.dp).padding(6.dp)
            )
        },
        controls = {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                VisionFilter.entries.forEach { f ->
                    FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) })
                }
            }
            LabeledSlider("Threshold / Sensitivity", threshold, 15f..220f, "${threshold.toInt()}") { threshold = it }
            LabeledSlider("Split compare (Orig | Proc)", splitRatio, 0f..1f, "${(splitRatio * 100).toInt()}%") { splitRatio = it }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = !useFront, onClick = { useFront = false; if (useCamera) startCam() }, label = { Text("Rear cam") })
                FilterChip(selected = useFront, onClick = { useFront = true; if (useCamera) startCam() }, label = { Text("Front cam") })
            }
            Text("Neural object detection/segmentation/depth are marked Unsupported until optional runtime/models are bundled.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    )
}
