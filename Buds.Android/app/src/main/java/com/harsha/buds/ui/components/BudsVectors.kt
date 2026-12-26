package com.harsha.buds.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.harsha.buds.domain.DeviceCategory

/**
 * Original minimal geometric vector illustrations bundled locally for Buds Design System.
 */
@Composable
fun DeviceCategoryIllustration(
    category: DeviceCategory,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    accent: Color = MaterialTheme.colorScheme.primary,
    size: Dp = 56.dp,
    modifier: Modifier = Modifier
) {
    when (category) {
        DeviceCategory.EARBUDS -> EarbudsVector(tint, accent, modifier.size(size))
        DeviceCategory.HEADPHONES -> HeadphonesVector(tint, accent, modifier.size(size))
        DeviceCategory.HEADSET -> HeadsetVector(tint, accent, modifier.size(size))
        DeviceCategory.SPEAKER -> SpeakerVector(tint, accent, modifier.size(size))
        DeviceCategory.HEARING_DEVICE -> HearingVector(tint, accent, modifier.size(size))
        DeviceCategory.NON_AUDIO -> GenericBtVector(tint, accent, modifier.size(size))
    }
}

@Composable
private fun EarbudsVector(tint: Color, accent: Color, modifier: Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.048f, cap = StrokeCap.Round, join = StrokeJoin.Round)

        // Left bud head & stem
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.16f, h * 0.22f),
            size = Size(w * 0.27f, h * 0.30f),
            cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
            style = stroke
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.24f, h * 0.50f),
            size = Size(w * 0.11f, h * 0.29f),
            cornerRadius = CornerRadius(w * 0.055f, w * 0.055f),
            style = stroke
        )
        drawCircle(color = accent, radius = w * 0.032f, center = Offset(w * 0.26f, h * 0.35f))

        // Right bud head & stem
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.57f, h * 0.22f),
            size = Size(w * 0.27f, h * 0.30f),
            cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
            style = stroke
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.65f, h * 0.50f),
            size = Size(w * 0.11f, h * 0.29f),
            cornerRadius = CornerRadius(w * 0.055f, w * 0.055f),
            style = stroke
        )
        drawCircle(color = accent, radius = w * 0.032f, center = Offset(w * 0.74f, h * 0.35f))
    }
}

@Composable
private fun HeadphonesVector(tint: Color, accent: Color, modifier: Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.048f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawArc(
            color = tint,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.18f, h * 0.16f),
            size = Size(w * 0.64f, h * 0.62f),
            style = stroke
        )
        drawRoundRect(tint, Offset(w * 0.12f, h * 0.45f), Size(w * 0.18f, h * 0.34f), CornerRadius(w * 0.08f), style = stroke)
        drawRoundRect(tint, Offset(w * 0.70f, h * 0.45f), Size(w * 0.18f, h * 0.34f), CornerRadius(w * 0.08f), style = stroke)
        drawLine(accent, Offset(w * 0.21f, h * 0.57f), Offset(w * 0.21f, h * 0.67f), strokeWidth = w * 0.04f, cap = StrokeCap.Round)
        drawLine(accent, Offset(w * 0.79f, h * 0.57f), Offset(w * 0.79f, h * 0.67f), strokeWidth = w * 0.04f, cap = StrokeCap.Round)
    }
}

@Composable
private fun HeadsetVector(tint: Color, accent: Color, modifier: Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.048f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawArc(
            color = tint,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.20f, h * 0.14f),
            size = Size(w * 0.60f, h * 0.56f),
            style = stroke
        )
        drawRoundRect(tint, Offset(w * 0.14f, h * 0.41f), Size(w * 0.15f, h * 0.28f), CornerRadius(w * 0.07f), style = stroke)
        drawRoundRect(tint, Offset(w * 0.71f, h * 0.41f), Size(w * 0.15f, h * 0.28f), CornerRadius(w * 0.07f), style = stroke)
        val boom = Path().apply {
            moveTo(w * 0.78f, h * 0.69f)
            quadraticTo(w * 0.74f, h * 0.85f, w * 0.50f, h * 0.83f)
        }
        drawPath(boom, color = accent, style = stroke)
        drawCircle(accent, radius = w * 0.036f, center = Offset(w * 0.47f, h * 0.83f))
    }
}

@Composable
private fun SpeakerVector(tint: Color, accent: Color, modifier: Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.048f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(tint, Offset(w * 0.24f, h * 0.14f), Size(w * 0.52f, h * 0.72f), CornerRadius(w * 0.10f), style = stroke)
        drawCircle(accent, radius = w * 0.07f, center = Offset(w * 0.50f, h * 0.34f), style = stroke)
        drawCircle(tint, radius = w * 0.14f, center = Offset(w * 0.50f, h * 0.63f), style = stroke)
        drawCircle(accent, radius = w * 0.035f, center = Offset(w * 0.50f, h * 0.63f))
    }
}

@Composable
private fun HearingVector(tint: Color, accent: Color, modifier: Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.048f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawArc(tint, -100f, 180f, false, Offset(w * 0.24f, h * 0.20f), Size(w * 0.48f, h * 0.58f), style = stroke)
        drawCircle(accent, radius = w * 0.07f, center = Offset(w * 0.48f, h * 0.50f), style = stroke)
        drawLine(accent, Offset(w * 0.28f, h * 0.78f), Offset(w * 0.40f, h * 0.70f), strokeWidth = w * 0.045f, cap = StrokeCap.Round)
    }
}

@Composable
private fun GenericBtVector(tint: Color, accent: Color, modifier: Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.048f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val path = Path().apply {
            moveTo(w * 0.34f, h * 0.34f)
            lineTo(w * 0.66f, h * 0.66f)
            lineTo(w * 0.50f, h * 0.82f)
            lineTo(w * 0.50f, h * 0.18f)
            lineTo(w * 0.66f, h * 0.34f)
            lineTo(w * 0.34f, h * 0.66f)
        }
        drawPath(path, color = tint, style = stroke)
        drawCircle(accent, radius = w * 0.032f, center = Offset(w * 0.50f, h * 0.50f))
    }
}

@Composable
fun ChargingCaseIcon(
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    accent: Color = MaterialTheme.colorScheme.primary,
    size: Dp = 20.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.075f, cap = StrokeCap.Round)
        drawRoundRect(tint, Offset(w * 0.12f, h * 0.22f), Size(w * 0.76f, h * 0.56f), CornerRadius(w * 0.16f), style = stroke)
        drawLine(tint, Offset(w * 0.14f, h * 0.44f), Offset(w * 0.86f, h * 0.44f), strokeWidth = w * 0.06f)
        drawCircle(accent, radius = w * 0.055f, center = Offset(w * 0.50f, h * 0.60f))
    }
}
