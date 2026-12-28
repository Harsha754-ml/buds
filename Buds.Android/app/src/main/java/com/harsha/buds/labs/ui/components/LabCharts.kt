package com.harsha.buds.labs.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.harsha.buds.labs.engines.GnssSatelliteEntry
import com.harsha.buds.ui.theme.LocalBudsLabTokens
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

@Composable
fun WaveformCanvas(
    samples: FloatArray,
    modifier: Modifier = Modifier,
    height: Dp = 130.dp,
    lineColor: Color? = null
) {
    val tokens = LocalBudsLabTokens.current
    val stroke = lineColor ?: tokens.seriesPrimary
    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        val w = size.width; val h = size.height; val mid = h / 2f
        drawLine(tokens.chartGrid, Offset(0f, mid), Offset(w, mid), strokeWidth = 1f)
        drawLine(tokens.chartGrid, Offset(0f, h * 0.25f), Offset(w, h * 0.25f), strokeWidth = 0.8f)
        drawLine(tokens.chartGrid, Offset(0f, h * 0.75f), Offset(w, h * 0.75f), strokeWidth = 0.8f)
        if (samples.size < 2) return@Canvas
        val path = Path()
        val step = maxOf(1, samples.size / maxOf(1, w.toInt()))
        var first = true
        var i = 0
        while (i < samples.size) {
            val x = (i.toFloat() / (samples.size - 1)) * w
            val y = mid - samples[i].coerceIn(-1f, 1f) * (h * 0.44f)
            if (first) { path.moveTo(x, y); first = false } else path.lineTo(x, y)
            i += step
        }
        drawPath(path, stroke, style = Stroke(width = 2f, cap = StrokeCap.Round))
    }
}

@Composable
fun SpectrumCanvas(
    spectrumDbfs: FloatArray,
    peakHoldDbfs: FloatArray? = null,
    sampleRateHz: Float = 44100f,
    logScale: Boolean = true,
    minDb: Float = -90f,
    maxDb: Float = 0f,
    modifier: Modifier = Modifier,
    height: Dp = 170.dp
) {
    val tokens = LocalBudsLabTokens.current
    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        val w = size.width; val h = size.height
        for (g in 1..3) {
            val y = h * g / 4f
            drawLine(tokens.chartGrid, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
        }
        if (spectrumDbfs.size < 4) return@Canvas
        val nyquist = sampleRateHz / 2f
        val minFreq = 20f
        val logMin = log10(minFreq)
        val logMax = log10(nyquist.coerceAtLeast(100f))

        fun xForBin(k: Int): Float {
            if (!logScale) return (k.toFloat() / (spectrumDbfs.size - 1)) * w
            val f = (k.toFloat() / (spectrumDbfs.size - 1)) * nyquist
            if (f <= minFreq) return 0f
            return (((log10(f) - logMin) / (logMax - logMin)) * w).coerceIn(0f, w)
        }
        fun yForDb(db: Float): Float {
            val norm = ((db - minDb) / (maxDb - minDb)).coerceIn(0f, 1f)
            return h * (1f - norm)
        }

        val path = Path()
        val fill = Path()
        path.moveTo(0f, yForDb(spectrumDbfs[1]))
        fill.moveTo(0f, h)
        fill.lineTo(0f, yForDb(spectrumDbfs[1]))
        for (k in 1 until spectrumDbfs.size) {
            val x = xForBin(k)
            val y = yForDb(spectrumDbfs[k])
            path.lineTo(x, y)
            fill.lineTo(x, y)
        }
        fill.lineTo(w, h)
        fill.close()
        drawPath(fill, tokens.seriesPrimary.copy(alpha = 0.16f))
        drawPath(path, tokens.seriesPrimary, style = Stroke(width = 2f))

        if (peakHoldDbfs != null && peakHoldDbfs.size == spectrumDbfs.size) {
            val pPath = Path()
            pPath.moveTo(0f, yForDb(peakHoldDbfs[1]))
            for (k in 1 until peakHoldDbfs.size) {
                pPath.lineTo(xForBin(k), yForDb(peakHoldDbfs[k]))
            }
            drawPath(pPath, tokens.seriesSecondary.copy(alpha = 0.7f), style = Stroke(width = 1.2f))
        }
    }
}

@Composable
fun SpectrogramCanvas(
    history: List<FloatArray>,
    minDb: Float = -90f,
    maxDb: Float = -10f,
    modifier: Modifier = Modifier,
    height: Dp = 110.dp
) {
    val tokens = LocalBudsLabTokens.current
    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        if (history.isEmpty()) return@Canvas
        val cols = history.size
        val bins = history.first().size
        if (bins < 2) return@Canvas
        val cellW = size.width / cols
        val rows = minOf(36, bins)
        val cellH = size.height / rows
        for (c in 0 until cols) {
            val frame = history[c]
            for (r in 0 until rows) {
                val bin = ((r.toFloat() / rows) * (bins - 1)).toInt()
                val t = ((frame[bin] - minDb) / (maxDb - minDb)).coerceIn(0f, 1f)
                val color = when {
                    t < 0.5f -> lerp(Color(0xFF0A0F18), tokens.seriesTertiary, t * 2f)
                    else -> lerp(tokens.seriesTertiary, tokens.seriesPrimary, (t - 0.5f) * 2f)
                }
                drawRect(
                    color = color,
                    topLeft = Offset(c * cellW, size.height - (r + 1) * cellH),
                    size = Size(cellW + 0.8f, cellH + 0.8f)
                )
            }
        }
    }
}

@Composable
fun MultiAxisLineChart(
    series: List<Pair<Color, List<Float>>>,
    modifier: Modifier = Modifier,
    height: Dp = 150.dp
) {
    val tokens = LocalBudsLabTokens.current
    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        val w = size.width; val h = size.height
        drawLine(tokens.chartGrid, Offset(0f, h / 2f), Offset(w, h / 2f), 1f)
        val all = series.flatMap { it.second }.filter { it.isFinite() }
        if (all.size < 2) return@Canvas
        val minV = all.minOrNull() ?: -1f
        val maxV = all.maxOrNull() ?: 1f
        val span = (maxV - minV).coerceAtLeast(1e-3f)
        series.forEach { (color, vals) ->
            if (vals.size < 2) return@forEach
            val p = Path()
            vals.forEachIndexed { idx, v ->
                val x = (idx.toFloat() / (vals.size - 1)) * w
                val y = h - ((v - minV) / span) * (h * 0.84f) - h * 0.08f
                if (idx == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            drawPath(p, color, style = Stroke(width = 2.2f, cap = StrokeCap.Round))
        }
    }
}

@Composable
fun FilterResponseCanvas(
    magDb: FloatArray,
    modifier: Modifier = Modifier,
    height: Dp = 170.dp,
    minDb: Float = -24f,
    maxDb: Float = 24f
) {
    val tokens = LocalBudsLabTokens.current
    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        val w = size.width; val h = size.height
        val zeroY = h * (maxDb / (maxDb - minDb))
        drawLine(tokens.chartAxis.copy(alpha = 0.6f), Offset(0f, zeroY), Offset(w, zeroY), 1.5f)
        for (i in 1..3) {
            val y = h * i / 4f
            drawLine(tokens.chartGrid, Offset(0f, y), Offset(w, y), 0.8f)
        }
        if (magDb.size < 2) return@Canvas
        val path = Path()
        magDb.forEachIndexed { idx, db ->
            val x = (idx.toFloat() / (magDb.size - 1)) * w
            val y = h * (1f - ((db - minDb) / (maxDb - minDb)).coerceIn(0f, 1f))
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, tokens.seriesPrimary, style = Stroke(width = 2.8f, cap = StrokeCap.Round))
    }
}

@Composable
fun SkyPlotCanvas(
    satellites: List<GnssSatelliteEntry>,
    modifier: Modifier = Modifier,
    height: Dp = 190.dp
) {
    val tokens = LocalBudsLabTokens.current
    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val radius = minOf(cx, cy) * 0.86f
        for (frac in listOf(0.33f, 0.66f, 1f)) {
            drawCircle(tokens.chartGrid, radius * frac, Offset(cx, cy), style = Stroke(1.2f))
        }
        drawLine(tokens.chartGrid, Offset(cx - radius, cy), Offset(cx + radius, cy), 1f)
        drawLine(tokens.chartGrid, Offset(cx, cy - radius), Offset(cx, cy + radius), 1f)
        satellites.forEach { sat ->
            val r = radius * (1f - sat.elevationDeg.coerceIn(0f, 90f) / 90f)
            val rad = (sat.azimuthDeg - 90f) * (PI / 180.0).toFloat()
            val x = cx + cos(rad) * r
            val y = cy + sin(rad) * r
            val color = if (sat.usedInFix) tokens.seriesPrimary else tokens.seriesTertiary
            drawCircle(color, if (sat.usedInFix) 6f else 4.5f, Offset(x, y))
        }
    }
}
