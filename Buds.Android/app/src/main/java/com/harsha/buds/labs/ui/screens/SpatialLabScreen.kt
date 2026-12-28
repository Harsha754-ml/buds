package com.harsha.buds.labs.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.harsha.buds.labs.core.ExperimentRegistry
import com.harsha.buds.labs.core.ExperimentRunState
import com.harsha.buds.labs.core.MeasurementMetric
import com.harsha.buds.labs.core.PermissionCoordinator
import com.harsha.buds.labs.engines.Camera2FrameSource
import com.harsha.buds.labs.engines.GridCell
import com.harsha.buds.labs.engines.SpatialEngine
import com.harsha.buds.labs.engines.VisionEngine
import com.harsha.buds.labs.ui.components.UniversalExperimentScaffold
import com.harsha.buds.ui.theme.LocalBudsLabTokens
import kotlinx.coroutines.delay

@Composable
fun SpatialLabScreen(
    initialExperimentId: String?,
    favoriteIds: Set<String>,
    onToggleFavorite: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalBudsLabTokens.current
    var activeId by remember(initialExperimentId) { mutableStateOf(initialExperimentId ?: "spatial.robotics") }
    val spec = remember(activeId) { ExperimentRegistry.byId(activeId) ?: ExperimentRegistry.byId("spatial.robotics")!! }

    // ── Robot Simulator State ──
    val gridSize = 18
    val startCell = remember { GridCell(1, 1) }
    val goalCell = remember { GridCell(16, 15) }
    var obstacleVersion by remember { mutableIntStateOf(0) }
    val obstacles = remember {
        BooleanArray(gridSize * gridSize).apply {
            for (y in 4..12) this[y * gridSize + 6] = true
            for (y in 6..15) this[y * gridSize + 12] = true
        }
    }
    var useAStar by remember { mutableStateOf(true) }
    var lidarRange by remember { mutableFloatStateOf(7f) }
    var simRunning by remember { mutableStateOf(false) }
    var robotStep by remember { mutableIntStateOf(0) }

    val pathResult = remember(obstacleVersion, useAStar) {
        SpatialEngine.findPath(gridSize, gridSize, obstacles, startCell, goalCell, useAStar)
    }
    val robotCell = pathResult.path.getOrNull(robotStep.coerceIn(0, (pathResult.path.lastIndex).coerceAtLeast(0))) ?: startCell
    val lidarRays = remember(robotCell, obstacleVersion, lidarRange) {
        SpatialEngine.castVirtualLidar(gridSize, gridSize, obstacles, robotCell.x + 0.5f, robotCell.y + 0.5f, 0f, 36, lidarRange)
    }

    LaunchedEffect(simRunning, pathResult) {
        if (!simRunning || !pathResult.found) return@LaunchedEffect
        while (simRunning && robotStep < pathResult.path.lastIndex) {
            delay(220L)
            robotStep++
        }
        simRunning = false
    }

    // ── Visual Odometry State ──
    var voRunning by remember { mutableStateOf(false) }
    var voError by remember { mutableStateOf<String?>(null) }
    val trajectory = remember { mutableStateListOf(0f to 0f) }
    var lastVoDelta by remember { mutableStateOf(0f to 0f) }
    var prevGray by remember { mutableStateOf<IntArray?>(null) }
    var camSource by remember { mutableStateOf<Camera2FrameSource?>(null) }

    fun stopVo() {
        camSource?.stop()
        camSource = null
        voRunning = false
    }

    fun startVo() {
        if (!PermissionCoordinator.hasPermission(context, Manifest.permission.CAMERA)) {
            voError = "CAMERA permission required for Visual Odometry."
            return
        }
        stopVo()
        voError = null
        val src = Camera2FrameSource(
            context = context,
            targetWidth = 120,
            targetHeight = 90,
            onFrame = { argb, w, h ->
                val gray = VisionEngine.toGrayscale(argb)
                val p = prevGray
                if (p != null && p.size == gray.size) {
                    val (dx, dy) = SpatialEngine.estimateTranslationVo(p, gray, w, h)
                    lastVoDelta = dx to dy
                    val last = trajectory.lastOrNull() ?: (0f to 0f)
                    trajectory.add((last.first - dx) to (last.second - dy))
                    if (trajectory.size > 120) trajectory.removeAt(0)
                }
                prevGray = gray
            },
            onError = { voError = it; voRunning = false }
        )
        camSource = src
        src.start(useFront = false)
        voRunning = true
    }

    val camPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startVo() else voError = PermissionCoordinator.rationaleFor(Manifest.permission.CAMERA)
    }

    DisposableEffect(Unit) { onDispose { stopVo() } }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = activeId == "spatial.robotics", onClick = { stopVo(); activeId = "spatial.robotics" }, label = { Text("Robot Sim") })
            FilterChip(selected = activeId == "spatial.vo", onClick = { simRunning = false; activeId = "spatial.vo" }, label = { Text("Visual Odometry") })
        }

        UniversalExperimentScaffold(
            spec = spec,
            runState = if (activeId == "spatial.robotics") (if (simRunning) ExperimentRunState.RUNNING else ExperimentRunState.IDLE) else (if (voRunning) ExperimentRunState.RUNNING else ExperimentRunState.IDLE),
            isFavorite = spec.id in favoriteIds,
            onToggleFavorite = { onToggleFavorite(spec.id) },
            onBack = onBack,
            metrics = if (activeId == "spatial.robotics") listOf(
                MeasurementMetric("Algo", if (useAStar) "A*" else "Dijkstra"),
                MeasurementMetric("Visited", "${pathResult.visited.size}", "nodes"),
                MeasurementMetric("Cost", if (pathResult.found) "%.1f".format(pathResult.cost) else "No path"),
                MeasurementMetric("LiDAR", "${lidarRays.size}", "rays")
            ) else listOf(
                MeasurementMetric("Δx, Δy", "${lastVoDelta.first.toInt()}, ${lastVoDelta.second.toInt()}", "px"),
                MeasurementMetric("Track pts", "${trajectory.size}"),
                MeasurementMetric("ARCore", "Unavailable")
            ),
            statusMessage = if (activeId == "spatial.robotics") "SIMULATION: Tap grid cells to toggle obstacles." else "EXPERIMENTAL: Unscaled monocular Harris+SAD odometry (drift expected).",
            errorMessage = if (activeId == "spatial.vo") voError else null,
            onStart = if (activeId == "spatial.robotics") ({ robotStep = 0; simRunning = true }) else ({
                if (PermissionCoordinator.hasPermission(context, Manifest.permission.CAMERA)) startVo()
                else camPermLauncher.launch(Manifest.permission.CAMERA)
            }),
            onStop = if (activeId == "spatial.robotics") ({ simRunning = false }) else ({ stopVo() }),
            onReset = {
                if (activeId == "spatial.robotics") {
                    for (i in obstacles.indices) obstacles[i] = false
                    for (y in 4..12) obstacles[y * gridSize + 6] = true
                    for (y in 6..15) obstacles[y * gridSize + 12] = true
                    robotStep = 0
                    obstacleVersion++
                } else {
                    trajectory.clear(); trajectory.add(0f to 0f); prevGray = null
                }
            },
            visualization = { isFull ->
                if (activeId == "spatial.robotics") {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (isFull) 380.dp else 260.dp)
                            .padding(10.dp)
                            .pointerInput(Unit) {
                                detectTapGestures { pos ->
                                    val cw = size.width / gridSize.toFloat()
                                    val ch = size.height / gridSize.toFloat()
                                    val gx = (pos.x / cw).toInt().coerceIn(0, gridSize - 1)
                                    val gy = (pos.y / ch).toInt().coerceIn(0, gridSize - 1)
                                    if (GridCell(gx, gy) != startCell && GridCell(gx, gy) != goalCell) {
                                        obstacles[gy * gridSize + gx] = !obstacles[gy * gridSize + gx]
                                        robotStep = 0
                                        obstacleVersion++
                                    }
                                }
                            }
                    ) {
                        val cw = size.width / gridSize; val ch = size.height / gridSize
                        for (y in 0 until gridSize) for (x in 0 until gridSize) {
                            val cell = GridCell(x, y)
                            val col = when {
                                obstacles[y * gridSize + x] -> tokens.chartAxis
                                cell == startCell -> tokens.seriesSecondary
                                cell == goalCell -> tokens.seriesWarning
                                cell in pathResult.visited -> tokens.seriesTertiary.copy(alpha = 0.25f)
                                else -> tokens.chartGrid.copy(alpha = 0.25f)
                            }
                            drawRect(col, Offset(x * cw + 1f, y * ch + 1f), Size(cw - 2f, ch - 2f))
                        }
                        // Path line
                        for (i in 0 until pathResult.path.lastIndex) {
                            val a = pathResult.path[i]; val b = pathResult.path[i + 1]
                            drawLine(tokens.seriesPrimary, Offset((a.x + 0.5f) * cw, (a.y + 0.5f) * ch), Offset((b.x + 0.5f) * cw, (b.y + 0.5f) * ch), strokeWidth = 3.5f)
                        }
                        // Virtual LiDAR rays
                        lidarRays.forEach { ray ->
                            drawLine(tokens.seriesWarning.copy(alpha = 0.35f), Offset((robotCell.x + 0.5f) * cw, (robotCell.y + 0.5f) * ch), Offset(ray.hitX * cw, ray.hitY * ch), strokeWidth = 1f)
                        }
                        drawCircle(tokens.seriesPrimary, minOf(cw, ch) * 0.42f, Offset((robotCell.x + 0.5f) * cw, (robotCell.y + 0.5f) * ch))
                    }
                } else {
                    Canvas(modifier = Modifier.fillMaxWidth().height(if (isFull) 360.dp else 220.dp).padding(12.dp)) {
                        val cx = size.width / 2f; val cy = size.height / 2f
                        drawLine(tokens.chartGrid, Offset(0f, cy), Offset(size.width, cy), 1f)
                        drawLine(tokens.chartGrid, Offset(cx, 0f), Offset(cx, size.height), 1f)
                        for (i in 0 until trajectory.lastIndex) {
                            val a = trajectory[i]; val b = trajectory[i + 1]
                            drawLine(tokens.seriesPrimary, Offset(cx + a.first * 2f, cy + a.second * 2f), Offset(cx + b.first * 2f, cy + b.second * 2f), 2.5f)
                        }
                        trajectory.lastOrNull()?.let { (lx, ly) ->
                            drawCircle(tokens.seriesSecondary, 6f, Offset(cx + lx * 2f, cy + ly * 2f))
                        }
                    }
                }
            },
            controls = {
                if (activeId == "spatial.robotics") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = useAStar, onClick = { useAStar = true; robotStep = 0 }, label = { Text("A* Search") })
                        FilterChip(selected = !useAStar, onClick = { useAStar = false; robotStep = 0 }, label = { Text("Dijkstra") })
                    }
                    LabeledSlider("Virtual LiDAR range", lidarRange, 3f..16f, "${"%.0f".format(lidarRange)} cells") { lidarRange = it }
                } else {
                    Text("Tap Start to track camera feature translation. ARCore SLAM is reported Unavailable (ARCore AAR not bundled in core APK).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }
}
