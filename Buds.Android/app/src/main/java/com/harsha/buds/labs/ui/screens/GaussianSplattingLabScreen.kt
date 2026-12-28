package com.harsha.buds.labs.ui.screens

import android.Manifest
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.harsha.buds.labs.core.ExperimentRegistry
import com.harsha.buds.labs.core.ExperimentRunState
import com.harsha.buds.labs.core.ExportFormat
import com.harsha.buds.labs.core.MeasurementMetric
import com.harsha.buds.labs.core.PermissionCoordinator
import com.harsha.buds.labs.core.RecordingExportEngine
import com.harsha.buds.labs.engines.Camera2FrameSource
import com.harsha.buds.labs.engines.GaussianSplattingEngine
import com.harsha.buds.labs.engines.SplatParseResult
import com.harsha.buds.labs.engines.VisionEngine
import com.harsha.buds.labs.ui.components.UniversalExperimentScaffold
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun GaussianSplattingLabScreen(
    initialExperimentId: String?,
    favoriteIds: Set<String>,
    onToggleFavorite: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var activeId by remember(initialExperimentId) { mutableStateOf(initialExperimentId ?: "gaussian.viewer") }
    val spec = remember(activeId) { ExperimentRegistry.byId(activeId) ?: ExperimentRegistry.byId("gaussian.viewer")!! }

    // ── Phase A: Viewer State ──
    var scene by remember { mutableStateOf(GaussianSplattingEngine.generateSyntheticDemoScene(1600)) }
    var yaw by remember { mutableFloatStateOf(0.55f) }
    var pitch by remember { mutableFloatStateOf(0.35f) }
    var zoom by remember { mutableFloatStateOf(1.0f) }
    var stride by remember { mutableIntStateOf(1) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Could not read file")
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "imported"
            val result = if (name.lowercase().endsWith(".splat")) {
                GaussianSplattingEngine.parseSplatBinary(bytes, name)
            } else {
                GaussianSplattingEngine.parsePly(bytes, name)
            }
            when (result) {
                is SplatParseResult.Success -> {
                    scene = result.scene
                    errorMsg = null
                    statusMsg = "Loaded ${result.scene.splats.size}/${result.scene.declaredVertices} splats (${result.scene.sourceLabel})."
                }
                is SplatParseResult.Error -> errorMsg = result.message
            }
        }.onFailure { errorMsg = it.message ?: "File import failed." }
    }

    // ── Phase B: Guided Capture State ──
    var captureRunning by remember { mutableStateOf(false) }
    var latestBmp by remember { mutableStateOf<Bitmap?>(null) }
    var latestSharpness by remember { mutableFloatStateOf(0f) }
    var capturedCount by remember { mutableIntStateOf(0) }
    var camSource by remember { mutableStateOf<Camera2FrameSource?>(null) }

    fun stopCapture() { camSource?.stop(); camSource = null; captureRunning = false }

    fun startCapture() {
        if (!PermissionCoordinator.hasPermission(context, Manifest.permission.CAMERA)) {
            errorMsg = "CAMERA permission required for guided capture."
            return
        }
        stopCapture()
        errorMsg = null
        val src = Camera2FrameSource(
            context = context,
            targetWidth = 240,
            targetHeight = 180,
            onFrame = { argb, w, h ->
                val gray = VisionEngine.toGrayscale(argb)
                val sharp = VisionEngine.laplacianVariance(gray, w, h)
                val bmp = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888)
                latestSharpness = sharp
                latestBmp = bmp
            },
            onError = { errorMsg = it; captureRunning = false }
        )
        camSource = src
        src.start(useFront = false)
        captureRunning = true
    }

    val camPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startCapture() else errorMsg = PermissionCoordinator.rationaleFor(Manifest.permission.CAMERA)
    }

    DisposableEffect(Unit) { onDispose { stopCapture() } }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = activeId == "gaussian.viewer", onClick = { stopCapture(); activeId = "gaussian.viewer" }, label = { Text("3D Viewer") })
            FilterChip(selected = activeId == "gaussian.capture", onClick = { activeId = "gaussian.capture" }, label = { Text("Guided Capture") })
        }

        UniversalExperimentScaffold(
            spec = spec,
            runState = if (activeId == "gaussian.capture" && captureRunning) ExperimentRunState.RUNNING else ExperimentRunState.IDLE,
            isFavorite = spec.id in favoriteIds,
            onToggleFavorite = { onToggleFavorite(spec.id) },
            onBack = onBack,
            metrics = if (activeId == "gaussian.viewer") listOf(
                MeasurementMetric("Splats", "${scene.splats.size}"),
                MeasurementMetric("Mem Est", "${scene.estimatedMemoryKb}", "KB"),
                MeasurementMetric("Source", if (scene.isSyntheticDemo) "SIM" else "FILE")
            ) else listOf(
                MeasurementMetric("Sharpness", "%.0f".format(latestSharpness), "∇² var"),
                MeasurementMetric("Quality", if (latestSharpness > 120f) "SHARP" else "BLURRY"),
                MeasurementMetric("Captured", "$capturedCount", "frames")
            ),
            statusMessage = statusMsg ?: if (activeId == "gaussian.viewer") scene.sourceLabel else "Phase B capture QA (Phase C on-device training is UNSUPPORTED).",
            errorMessage = errorMsg,
            onStart = if (activeId == "gaussian.capture") ({
                if (PermissionCoordinator.hasPermission(context, Manifest.permission.CAMERA)) startCapture()
                else camPermLauncher.launch(Manifest.permission.CAMERA)
            }) else null,
            onStop = if (activeId == "gaussian.capture") ({ stopCapture() }) else null,
            onReset = {
                if (activeId == "gaussian.viewer") { yaw = 0.55f; pitch = 0.35f; zoom = 1f; stride = 1 }
                else { capturedCount = 0 }
            },
            onExport = {
                val meta = RecordingExportEngine.buildMetadataJson(
                    spec.id,
                    if (activeId == "gaussian.viewer") scene.sourceLabel else "Guided capture session",
                    parameters = mapOf("splats" to "${scene.splats.size}", "capturedFrames" to "$capturedCount")
                )
                RecordingExportEngine.writeExportAndShare(context, "buds_gaussian_meta", meta.toByteArray(), ExportFormat.JSON)
            },
            visualization = { isFull ->
                if (activeId == "gaussian.viewer") {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (isFull) 440.dp else 260.dp)
                            .pointerInput(Unit) {
                                detectTransformGestures { _, pan, gestureZoom, _ ->
                                    yaw += pan.x * 0.008f
                                    pitch = (pitch + pan.y * 0.008f).coerceIn(-1.4f, 1.4f)
                                    zoom = (zoom * gestureZoom).coerceIn(0.3f, 5f)
                                }
                            }
                    ) {
                        val cx = size.width / 2f; val cy = size.height / 2f
                        val scale = minOf(size.width, size.height) * 0.38f * zoom
                        val cyaw = cos(yaw); val syaw = sin(yaw)
                        val cp = cos(pitch); val sp = sin(pitch)

                        val projected = ArrayList<FloatArray>(scene.splats.size / stride + 1)
                        var i = 0
                        while (i < scene.splats.size) {
                            val pt = scene.splats[i]
                            val x1 = pt.x * cyaw - pt.z * syaw
                            val z1 = pt.x * syaw + pt.z * cyaw
                            val y2 = pt.y * cp - z1 * sp
                            val z2 = pt.y * sp + z1 * cp + 3.8f
                            if (z2 > 0.3f) {
                                val invZ = 1f / z2
                                projected.add(floatArrayOf(cx + x1 * scale * invZ, cy - y2 * scale * invZ, z2, pt.r, pt.g, pt.b, pt.opacity, (pt.scale * scale * invZ).coerceIn(2f, 18f)))
                            }
                            i += stride
                        }
                        projected.sortByDescending { it[2] }
                        for (p in projected) {
                            drawCircle(Color(p[3], p[4], p[5], p[6]), p[7], Offset(p[0], p[1]))
                        }
                    }
                } else {
                    val bmp = latestBmp
                    if (bmp != null) {
                        Image(bmp.asImageBitmap(), contentDescription = "Capture preview", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(if (isFull) 380.dp else 230.dp))
                    } else {
                        Text("Tap Start to preview camera and check real Laplacian blur variance before saving frames.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(20.dp))
                    }
                }
            },
            controls = {
                if (activeId == "gaussian.viewer") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { filePicker.launch(arrayOf("*/*")) }) { Text("Import .ply / .splat") }
                        OutlinedButton(onClick = {
                            scene = GaussianSplattingEngine.generateSyntheticDemoScene(1600)
                            statusMsg = "Loaded built-in synthetic demo cloud (SIMULATION)."
                            errorMsg = null
                        }) { Text("Demo cloud") }
                    }
                    Text("Render stride (quality vs speed)", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1, 2, 4).forEach { s ->
                            FilterChip(selected = stride == s, onClick = { stride = s }, label = { Text("${s}×") })
                        }
                    }
                    Text("Drag to orbit · pinch to zoom. On-device 3DGS training (Phase C) is unsupported; export capture sessions for desktop SfM.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Button(
                        enabled = latestBmp != null,
                        onClick = {
                            latestBmp?.let { bmp ->
                                RecordingExportEngine.saveBitmapPng(context, "buds_splat_frame_$capturedCount", bmp, share = false)
                                capturedCount++
                                statusMsg = "Saved frame #$capturedCount locally (sharpness ${"%.0f".format(latestSharpness)})."
                            }
                        }
                    ) { Text("Capture frame to local session") }
                }
            }
        )
    }
}
