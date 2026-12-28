package com.harsha.buds.labs.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.harsha.buds.labs.core.ExperimentRegistry
import com.harsha.buds.labs.core.ExperimentRunState
import com.harsha.buds.labs.core.MeasurementMetric
import com.harsha.buds.labs.core.RecordingExportEngine
import com.harsha.buds.labs.engines.Boid
import com.harsha.buds.labs.engines.GeometryMode
import com.harsha.buds.labs.engines.NoiseAlgorithm
import com.harsha.buds.labs.engines.ProceduralEngine
import com.harsha.buds.labs.engines.SeededRng
import com.harsha.buds.labs.engines.SimMode
import com.harsha.buds.labs.ui.components.UniversalExperimentScaffold
import com.harsha.buds.ui.theme.LocalBudsLabTokens
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProceduralLabScreen(
    initialExperimentId: String?,
    favoriteIds: Set<String>,
    onToggleFavorite: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val tokens = LocalBudsLabTokens.current
    var activeId by remember(initialExperimentId) { mutableStateOf(initialExperimentId ?: "proc.noise_terrain") }
    val spec = remember(activeId) { ExperimentRegistry.byId(activeId) ?: ExperimentRegistry.byId("proc.noise_terrain")!! }

    // Noise / Terrain
    var noiseAlgo by remember { mutableStateOf(NoiseAlgorithm.TERRAIN) }
    var seed by remember { mutableIntStateOf(1337) }
    var scale by remember { mutableFloatStateOf(5f) }
    var octaves by remember { mutableIntStateOf(4) }
    var erosionDrops by remember { mutableIntStateOf(400) }
    val fieldSize = 96

    val noiseBmp = remember(noiseAlgo, seed, scale, octaves, erosionDrops) {
        val field = ProceduralEngine.generateField(noiseAlgo, fieldSize, seed, scale, octaves, erosionDrops)
        val pixels = ProceduralEngine.colorizeField(field, fieldSize, noiseAlgo == NoiseAlgorithm.TERRAIN)
        Bitmap.createBitmap(pixels, fieldSize, fieldSize, Bitmap.Config.ARGB_8888)
    }

    // Geometry
    var geoMode by remember { mutableStateOf(GeometryMode.MANDELBROT) }
    var maxIter by remember { mutableIntStateOf(48) }
    var juliaRe by remember { mutableFloatStateOf(-0.7f) }
    var lSysIter by remember { mutableIntStateOf(3) }
    val geoBmp = remember(geoMode, maxIter, juliaRe, seed) {
        if (geoMode == GeometryMode.L_SYSTEM) null
        else {
            val field = when (geoMode) {
                GeometryMode.MANDELBROT -> ProceduralEngine.generateFractal(false, fieldSize, maxIter)
                GeometryMode.JULIA -> ProceduralEngine.generateFractal(true, fieldSize, maxIter, juliaRe = juliaRe.toDouble())
                GeometryMode.VORONOI -> ProceduralEngine.generateVoronoi(fieldSize, 18, seed.toLong())
                GeometryMode.L_SYSTEM -> FloatArray(0)
            }
            Bitmap.createBitmap(ProceduralEngine.colorizeField(field, fieldSize, false), fieldSize, fieldSize, Bitmap.Config.ARGB_8888)
        }
    }
    val lSegments = remember(geoMode, lSysIter) {
        if (geoMode == GeometryMode.L_SYSTEM) ProceduralEngine.generateLSystem(lSysIter, 24f) else emptyList()
    }

    // Live Simulation
    var simMode by remember { mutableStateOf(SimMode.BOIDS) }
    var runState by remember { mutableStateOf(ExperimentRunState.IDLE) }
    var tick by remember { mutableIntStateOf(0) }
    val simSize = 40
    var lifeGrid by remember(seed) {
        val rng = SeededRng(seed.toLong())
        mutableStateOf(BooleanArray(simSize * simSize) { rng.nextFloat() > 0.72f })
    }
    val rdU = remember(seed) { FloatArray(simSize * simSize) { 1f } }
    val rdV = remember(seed) {
        FloatArray(simSize * simSize) { i ->
            val x = i % simSize; val y = i / simSize
            if (x in 16..24 && y in 16..24) 1f else 0f
        }
    }
    val rdUNext = remember { FloatArray(simSize * simSize) }
    val rdVNext = remember { FloatArray(simSize * simSize) }
    val boids = remember(seed) {
        val rng = SeededRng(seed.toLong())
        mutableStateListOf<Boid>().apply {
            repeat(55) {
                add(Boid(rng.nextFloat(), rng.nextFloat(), (rng.nextFloat() - 0.5f) * 0.02f, (rng.nextFloat() - 0.5f) * 0.02f))
            }
        }
    }
    val dye = remember(seed) {
        FloatArray(simSize * simSize) { i ->
            val x = i % simSize; val y = i / simSize
            if ((x - 20) * (x - 20) + (y - 20) * (y - 20) < 36) 1f else 0f
        }
    }
    val dyeNext = remember { FloatArray(simSize * simSize) }
    val fluidVx = remember { FloatArray(simSize * simSize) { i -> val y = i / simSize; if (y < 20) 0.7f else -0.7f } }
    val fluidVy = remember { FloatArray(simSize * simSize) { i -> val x = i % simSize; if (x < 20) -0.4f else 0.4f } }

    LaunchedEffect(activeId, simMode, runState) {
        if (activeId != "proc.simulation" || runState != ExperimentRunState.RUNNING) return@LaunchedEffect
        while (true) {
            when (simMode) {
                SimMode.GAME_OF_LIFE -> lifeGrid = ProceduralEngine.stepGameOfLife(lifeGrid, simSize)
                SimMode.REACTION_DIFFUSION -> {
                    repeat(2) {
                        ProceduralEngine.stepReactionDiffusion(rdU, rdV, rdUNext, rdVNext, simSize)
                        rdUNext.copyInto(rdU); rdVNext.copyInto(rdV)
                    }
                }
                SimMode.BOIDS, SimMode.PARTICLES -> ProceduralEngine.stepBoids(boids, attractX = if (simMode == SimMode.PARTICLES) 0.5f else null, attractY = if (simMode == SimMode.PARTICLES) 0.5f else null)
                SimMode.FLUID_2D -> {
                    ProceduralEngine.stepFluidDye(dye, dyeNext, fluidVx, fluidVy, simSize)
                    dyeNext.copyInto(dye)
                    if (tick % 30 == 0) dye[20 * simSize + 20] = 1f
                }
            }
            tick++
            delay(55L)
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("proc.noise_terrain" to "Noise & Terrain", "proc.geometry" to "Geometry", "proc.simulation" to "Simulations").forEach { (id, label) ->
                FilterChip(selected = activeId == id, onClick = { runState = ExperimentRunState.IDLE; activeId = id }, label = { Text(label) })
            }
        }

        UniversalExperimentScaffold(
            spec = spec,
            runState = if (activeId == "proc.simulation") runState else ExperimentRunState.IDLE,
            isFavorite = spec.id in favoriteIds,
            onToggleFavorite = { onToggleFavorite(spec.id) },
            onBack = onBack,
            metrics = listOf(
                MeasurementMetric("Seed", "$seed"),
                MeasurementMetric("Grid", if (activeId == "proc.simulation") "${simSize}×${simSize}" else "${fieldSize}×${fieldSize}"),
                MeasurementMetric("Tick", if (activeId == "proc.simulation") "$tick" else "static")
            ),
            statusMessage = "Deterministic SplitMix64 seed — identical parameters reproduce identical output.",
            onStart = if (activeId == "proc.simulation") ({ runState = ExperimentRunState.RUNNING }) else null,
            onPause = if (activeId == "proc.simulation") ({ runState = ExperimentRunState.PAUSED }) else null,
            onReset = { seed += 1; tick = 0 },
            onExport = {
                val bmp = when (activeId) {
                    "proc.noise_terrain" -> noiseBmp
                    "proc.geometry" -> geoBmp
                    else -> null
                }
                if (bmp != null) RecordingExportEngine.saveBitmapPng(context, "buds_proc_${activeId.replace('.', '_')}", bmp, share = true)
            },
            visualization = { isFull ->
                val h = if (isFull) 360.dp else 230.dp
                when (activeId) {
                    "proc.noise_terrain" -> Image(noiseBmp.asImageBitmap(), contentDescription = noiseAlgo.label, contentScale = ContentScale.Fit, filterQuality = FilterQuality.None, modifier = Modifier.fillMaxWidth().height(h).padding(8.dp))
                    "proc.geometry" -> {
                        if (geoMode == GeometryMode.L_SYSTEM) {
                            Canvas(modifier = Modifier.fillMaxWidth().height(h).padding(12.dp)) {
                                val sc = size.height * 0.48f
                                val ox = size.width / 2f; val oy = size.height * 0.92f
                                lSegments.forEach { seg ->
                                    drawLine(tokens.seriesPrimary, Offset(ox + seg.x0 * sc, oy + seg.y0 * sc), Offset(ox + seg.x1 * sc, oy + seg.y1 * sc), strokeWidth = 1.6f)
                                }
                            }
                        } else if (geoBmp != null) {
                            Image(geoBmp.asImageBitmap(), contentDescription = geoMode.label, contentScale = ContentScale.Fit, filterQuality = FilterQuality.None, modifier = Modifier.fillMaxWidth().height(h).padding(8.dp))
                        }
                    }
                    else -> {
                        val _t = tick // trigger recomposition on tick
                        Canvas(modifier = Modifier.fillMaxWidth().height(h).padding(8.dp)) {
                            val cw = size.width / simSize; val ch = size.height / simSize
                            when (simMode) {
                                SimMode.GAME_OF_LIFE -> {
                                    for (y in 0 until simSize) for (x in 0 until simSize) {
                                        if (lifeGrid[y * simSize + x]) drawRect(tokens.seriesPrimary, Offset(x * cw, y * ch), Size(cw - 1f, ch - 1f))
                                    }
                                }
                                SimMode.REACTION_DIFFUSION -> {
                                    for (y in 0 until simSize) for (x in 0 until simSize) {
                                        val v = rdV[y * simSize + x]
                                        if (v > 0.05f) drawRect(tokens.seriesSecondary.copy(alpha = v.coerceIn(0f, 1f)), Offset(x * cw, y * ch), Size(cw + 0.5f, ch + 0.5f))
                                    }
                                }
                                SimMode.FLUID_2D -> {
                                    for (y in 0 until simSize) for (x in 0 until simSize) {
                                        val v = dye[y * simSize + x]
                                        if (v > 0.02f) drawRect(tokens.seriesTertiary.copy(alpha = v.coerceIn(0f, 1f)), Offset(x * cw, y * ch), Size(cw + 0.5f, ch + 0.5f))
                                    }
                                }
                                SimMode.BOIDS, SimMode.PARTICLES -> {
                                    boids.forEach { b ->
                                        drawCircle(tokens.seriesPrimary, 4.5f, Offset(b.x * size.width, b.y * size.height))
                                    }
                                }
                            }
                            if (_t < 0) drawCircle(tokens.seriesPrimary, 1f)
                        }
                    }
                }
            },
            controls = {
                when (activeId) {
                    "proc.noise_terrain" -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            NoiseAlgorithm.entries.forEach { a ->
                                FilterChip(selected = noiseAlgo == a, onClick = { noiseAlgo = a }, label = { Text(a.label) })
                            }
                        }
                        LabeledSlider("Scale", scale, 1.5f..14f, "%.1f".format(scale)) { scale = it }
                        LabeledSlider("Octaves", octaves.toFloat(), 1f..6f, "$octaves") { octaves = it.toInt() }
                        if (noiseAlgo == NoiseAlgorithm.TERRAIN) {
                            LabeledSlider("Erosion droplets", erosionDrops.toFloat(), 0f..1200f, "$erosionDrops") { erosionDrops = it.toInt() }
                        }
                    }
                    "proc.geometry" -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            GeometryMode.entries.forEach { m ->
                                FilterChip(selected = geoMode == m, onClick = { geoMode = m }, label = { Text(m.label) })
                            }
                        }
                        if (geoMode == GeometryMode.L_SYSTEM) {
                            LabeledSlider("Iterations", lSysIter.toFloat(), 1f..4f, "$lSysIter") { lSysIter = it.toInt() }
                        } else if (geoMode != GeometryMode.VORONOI) {
                            LabeledSlider("Max iterations", maxIter.toFloat(), 16f..96f, "$maxIter") { maxIter = it.toInt() }
                            if (geoMode == GeometryMode.JULIA) {
                                LabeledSlider("Julia Re(c)", juliaRe, -1.2f..0.4f, "%.2f".format(juliaRe)) { juliaRe = it }
                            }
                        }
                    }
                    else -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SimMode.entries.forEach { s ->
                                FilterChip(selected = simMode == s, onClick = { simMode = s }, label = { Text(s.label) })
                            }
                        }
                    }
                }
            }
        )
    }
}
