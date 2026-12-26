package com.harsha.buds.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.harsha.buds.domain.BatteryFreshness
import com.harsha.buds.domain.BatteryReading
import com.harsha.buds.ui.theme.BudsSuccess
import com.harsha.buds.ui.theme.BudsWarning
import com.harsha.buds.ui.theme.LocalReducedMotion

@Composable
fun batteryTone(percent: Int?, charging: Boolean? = null, freshness: BatteryFreshness = BatteryFreshness.LIVE): Color {
    if (percent == null) return MaterialTheme.colorScheme.outline
    if (freshness == BatteryFreshness.STALE) return MaterialTheme.colorScheme.onSurfaceVariant
    return when {
        charging == true -> BudsSuccess
        percent <= 20 -> MaterialTheme.colorScheme.error
        percent <= 35 -> BudsWarning
        else -> MaterialTheme.colorScheme.primary
    }
}

@Composable
fun InstrumentBatteryBar(
    reading: BatteryReading?,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp
) {
    val reducedMotion = LocalReducedMotion.current
    val targetFraction = if (reading?.isAvailable == true) (reading.percent ?: 0) / 100f else 0f
    val fraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = if (reducedMotion) snap() else spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f),
        label = "batteryBar"
    )
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val active = batteryTone(reading?.percent, reading?.charging, reading?.freshness ?: BatteryFreshness.UNAVAILABLE)

    Canvas(modifier = modifier.height(height)) {
        val r = size.height / 2f
        drawLine(track, Offset(r, r), Offset(size.width - r, r), strokeWidth = size.height, cap = StrokeCap.Round)
        if (fraction > 0.005f) {
            val endX = r + (size.width - size.height) * fraction
            drawLine(active, Offset(r, r), Offset(endX, r), strokeWidth = size.height, cap = StrokeCap.Round)
        }
    }
}

@Composable
fun SplitBatteryTile(
    label: String,
    reading: BatteryReading?,
    showCaseIcon: Boolean = false,
    modifier: Modifier = Modifier
) {
    val reducedMotion = LocalReducedMotion.current
    val available = reading?.isAvailable == true
    val target = if (available) (reading?.percent ?: 0) / 100f else 0f
    val sweep by animateFloatAsState(
        targetValue = target * 360f,
        animationSpec = if (reducedMotion) snap() else spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.85f),
        label = "split_$label"
    )
    val track = MaterialTheme.colorScheme.outlineVariant
    val active = batteryTone(reading?.percent, reading?.charging, reading?.freshness ?: BatteryFreshness.UNAVAILABLE)

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(modifier = Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokePx = 4.5.dp.toPx()
                    val arcSize = Size(size.width - strokePx, size.height - strokePx)
                    val topLeft = Offset(strokePx / 2f, strokePx / 2f)
                    drawArc(track, -90f, 360f, false, topLeft, arcSize, style = Stroke(strokePx, cap = StrokeCap.Round))
                    if (sweep > 0.5f) {
                        drawArc(active, -90f, sweep, false, topLeft, arcSize, style = Stroke(strokePx, cap = StrokeCap.Round))
                    }
                }
                Text(
                    text = if (available) "${reading?.percent}" else "—",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                    color = if (available) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showCaseIcon) {
                    ChargingCaseIcon(size = 13.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant, accent = active)
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (reading?.charging == true) {
                    Spacer(Modifier.width(2.dp))
                    Icon(Icons.Rounded.Bolt, contentDescription = "Charging", tint = BudsSuccess, modifier = Modifier.size(12.dp))
                }
            }
            if (reading?.freshness == BatteryFreshness.STALE && available) {
                Text(
                    text = "Stale",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
