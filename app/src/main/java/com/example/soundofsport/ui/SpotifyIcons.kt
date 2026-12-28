package com.example.soundofsport.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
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

@Composable
fun PlayGlyph(
    tint: Color,
    size: Dp = 24.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.28f, h * 0.16f)
            lineTo(w * 0.84f, h * 0.50f)
            lineTo(w * 0.28f, h * 0.84f)
            close()
        }
        drawPath(path = path, color = tint)
    }
}

@Composable
fun PauseGlyph(
    tint: Color,
    size: Dp = 24.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val barW = w * 0.22f
        val barH = h * 0.66f
        val top = h * 0.17f
        val radius = CornerRadius(barW * 0.35f, barW * 0.35f)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.22f, top),
            size = Size(barW, barH),
            cornerRadius = radius,
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.56f, top),
            size = Size(barW, barH),
            cornerRadius = radius,
        )
    }
}

@Composable
fun SkipPrevGlyph(
    tint: Color,
    size: Dp = 26.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.18f, h * 0.20f),
            size = Size(w * 0.12f, h * 0.60f),
            cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
        )
        val path = Path().apply {
            moveTo(w * 0.82f, h * 0.20f)
            lineTo(w * 0.34f, h * 0.50f)
            lineTo(w * 0.82f, h * 0.80f)
            close()
        }
        drawPath(path = path, color = tint)
    }
}

@Composable
fun SkipNextGlyph(
    tint: Color,
    size: Dp = 26.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.18f, h * 0.20f)
            lineTo(w * 0.66f, h * 0.50f)
            lineTo(w * 0.18f, h * 0.80f)
            close()
        }
        drawPath(path = path, color = tint)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.70f, h * 0.20f),
            size = Size(w * 0.12f, h * 0.60f),
            cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
        )
    }
}

@Composable
fun RepeatLoopGlyph(
    tint: Color,
    isLoopActive: Boolean,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)

        // Top loop path -> right arrow
        val topPath = Path().apply {
            moveTo(w * 0.16f, h * 0.44f)
            lineTo(w * 0.16f, h * 0.32f)
            quadraticTo(w * 0.16f, h * 0.24f, w * 0.26f, h * 0.24f)
            lineTo(w * 0.76f, h * 0.24f)
        }
        drawPath(topPath, color = tint, style = stroke)

        val topArrow = Path().apply {
            moveTo(w * 0.66f, h * 0.14f)
            lineTo(w * 0.80f, h * 0.24f)
            lineTo(w * 0.66f, h * 0.34f)
        }
        drawPath(topArrow, color = tint, style = stroke)

        // Bottom loop path -> left arrow
        val bottomPath = Path().apply {
            moveTo(w * 0.84f, h * 0.56f)
            lineTo(w * 0.84f, h * 0.68f)
            quadraticTo(w * 0.84f, h * 0.76f, w * 0.74f, h * 0.76f)
            lineTo(w * 0.24f, h * 0.76f)
        }
        drawPath(bottomPath, color = tint, style = stroke)

        val bottomArrow = Path().apply {
            moveTo(w * 0.34f, h * 0.66f)
            lineTo(w * 0.20f, h * 0.76f)
            lineTo(w * 0.34f, h * 0.86f)
        }
        drawPath(bottomArrow, color = tint, style = stroke)

        if (isLoopActive) {
            drawCircle(
                color = tint,
                radius = w * 0.07f,
                center = Offset(w * 0.50f, h * 0.94f),
            )
        }
    }
}

@Composable
fun LibraryGlyph(
    tint: Color,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.10f, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.20f, h * 0.18f), Offset(w * 0.20f, h * 0.82f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.44f, h * 0.18f), Offset(w * 0.44f, h * 0.82f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.64f, h * 0.20f), Offset(w * 0.84f, h * 0.82f), strokeWidth = stroke.width, cap = StrokeCap.Round)
    }
}

@Composable
fun WaveformGlyph(
    tint: Color,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val barW = w * 0.11f
        val heights = floatArrayOf(0.36f, 0.76f, 0.54f, 0.86f, 0.40f)
        val xs = floatArrayOf(0.14f, 0.32f, 0.50f, 0.68f, 0.86f)
        for (i in heights.indices) {
            val bh = h * heights[i]
            drawRoundRect(
                color = tint,
                topLeft = Offset((w * xs[i]) - (barW * 0.5f), (h - bh) * 0.5f),
                size = Size(barW, bh),
                cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f),
            )
        }
    }
}

@Composable
fun SlidersGlyph(
    tint: Color,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.09f
        val ys = floatArrayOf(0.26f, 0.50f, 0.74f)
        val knobs = floatArrayOf(0.34f, 0.68f, 0.44f)
        for (i in ys.indices) {
            val y = h * ys[i]
            drawLine(tint, Offset(w * 0.14f, y), Offset(w * 0.86f, y), strokeWidth = sw, cap = StrokeCap.Round)
            drawCircle(tint, radius = w * 0.11f, center = Offset(w * knobs[i], y))
        }
    }
}

@Composable
fun TrashGlyph(
    tint: Color,
    size: Dp = 20.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(tint, Offset(w * 0.20f, h * 0.26f), Offset(w * 0.80f, h * 0.26f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.38f, h * 0.16f), Offset(w * 0.62f, h * 0.16f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        val body = Path().apply {
            moveTo(w * 0.28f, h * 0.28f)
            lineTo(w * 0.33f, h * 0.84f)
            lineTo(w * 0.67f, h * 0.84f)
            lineTo(w * 0.72f, h * 0.28f)
        }
        drawPath(body, color = tint, style = stroke)
        drawLine(tint, Offset(w * 0.44f, h * 0.42f), Offset(w * 0.44f, h * 0.70f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.56f, h * 0.42f), Offset(w * 0.56f, h * 0.70f), strokeWidth = stroke.width, cap = StrokeCap.Round)
    }
}

@Composable
fun PlusGlyph(
    tint: Color,
    size: Dp = 18.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.12f
        drawLine(tint, Offset(w * 0.50f, h * 0.18f), Offset(w * 0.50f, h * 0.82f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(tint, Offset(w * 0.18f, h * 0.50f), Offset(w * 0.82f, h * 0.50f), strokeWidth = sw, cap = StrokeCap.Round)
    }
}

@Composable
fun ChevronDownGlyph(
    tint: Color,
    size: Dp = 18.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.22f, h * 0.36f)
            lineTo(w * 0.50f, h * 0.66f)
            lineTo(w * 0.78f, h * 0.36f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = w * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun SensorPulseGlyph(
    tint: Color,
    size: Dp = 18.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.10f, h * 0.54f)
            lineTo(w * 0.30f, h * 0.54f)
            lineTo(w * 0.42f, h * 0.22f)
            lineTo(w * 0.56f, h * 0.80f)
            lineTo(w * 0.68f, h * 0.42f)
            lineTo(w * 0.78f, h * 0.54f)
            lineTo(w * 0.90f, h * 0.54f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun RestartGlyph(
    tint: Color,
    size: Dp = 20.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawArc(
            color = tint,
            startAngle = -60f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(w * 0.18f, h * 0.18f),
            size = Size(w * 0.64f, h * 0.64f),
            style = stroke,
        )
        val arrow = Path().apply {
            moveTo(w * 0.22f, h * 0.24f)
            lineTo(w * 0.20f, h * 0.44f)
            lineTo(w * 0.39f, h * 0.40f)
        }
        drawPath(arrow, color = tint, style = stroke)
    }
}
