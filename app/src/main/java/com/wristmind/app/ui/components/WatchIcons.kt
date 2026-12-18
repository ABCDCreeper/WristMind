package com.wristmind.app.ui.components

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
import androidx.wear.compose.material3.LocalContentColor

@Composable
fun SparkleIcon(
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w * 0.5f
        val cy = h * 0.5f
        val r = w * 0.44f
        val inner = w * 0.14f
        val path = Path().apply {
            moveTo(cx, cy - r)
            quadraticTo(cx + inner * 0.35f, cy - inner * 0.35f, cx + r, cy)
            quadraticTo(cx + inner * 0.35f, cy + inner * 0.35f, cx, cy + r)
            quadraticTo(cx - inner * 0.35f, cy + inner * 0.35f, cx - r, cy)
            quadraticTo(cx - inner * 0.35f, cy - inner * 0.35f, cx, cy - r)
            close()
        }
        drawPath(path = path, color = tint)
    }
}

@Composable
fun PenIcon(
    modifier: Modifier = Modifier,
    size: Dp = 15.dp,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val path = Path().apply {
            moveTo(w * 0.20f, h * 0.80f)
            lineTo(w * 0.27f, h * 0.57f)
            lineTo(w * 0.68f, h * 0.16f)
            lineTo(w * 0.84f, h * 0.32f)
            lineTo(w * 0.43f, h * 0.73f)
            close()
        }
        drawPath(path = path, color = tint, style = stroke)
    }
}

@Composable
fun SendIcon(
    modifier: Modifier = Modifier,
    size: Dp = 15.dp,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.13f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.82f),
            end = Offset(w * 0.50f, h * 0.20f),
            strokeWidth = stroke.width,
            cap = StrokeCap.Round
        )
        val arrow = Path().apply {
            moveTo(w * 0.24f, h * 0.44f)
            lineTo(w * 0.50f, h * 0.18f)
            lineTo(w * 0.76f, h * 0.44f)
        }
        drawPath(path = arrow, color = tint, style = stroke)
    }
}

@Composable
fun StopIcon(
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier = modifier.size(size)) {
        val side = this.size.minDimension * 0.56f
        val offset = (this.size.minDimension - side) / 2f
        drawRoundRect(
            color = tint,
            topLeft = Offset(offset, offset),
            size = Size(side, side),
            cornerRadius = CornerRadius(side * 0.22f, side * 0.22f)
        )
    }
}

@Composable
fun HistoryIcon(
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeWidth = w * 0.12f
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawArc(
            color = tint,
            startAngle = -55f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(w * 0.14f, h * 0.14f),
            size = Size(w * 0.72f, h * 0.72f),
            style = stroke
        )
        val hands = Path().apply {
            moveTo(w * 0.50f, h * 0.30f)
            lineTo(w * 0.50f, h * 0.52f)
            lineTo(w * 0.65f, h * 0.61f)
        }
        drawPath(path = hands, color = tint, style = stroke)
    }
}

@Composable
fun NewChatIcon(
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeWidth = w * 0.13f
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.20f),
            end = Offset(w * 0.50f, h * 0.80f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.20f, h * 0.50f),
            end = Offset(w * 0.80f, h * 0.50f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun SettingsIcon(
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeWidth = w * 0.12f
        val r = w * 0.11f
        // Two clean slider rows (classic One UI settings sliders)
        drawLine(tint, Offset(w * 0.14f, h * 0.33f), Offset(w * 0.86f, h * 0.33f), strokeWidth, StrokeCap.Round)
        drawCircle(tint, radius = r, center = Offset(w * 0.36f, h * 0.33f))
        drawLine(tint, Offset(w * 0.14f, h * 0.67f), Offset(w * 0.86f, h * 0.67f), strokeWidth, StrokeCap.Round)
        drawCircle(tint, radius = r, center = Offset(w * 0.64f, h * 0.67f))
    }
}

@Composable
fun QrCodeIcon(
    modifier: Modifier = Modifier,
    size: Dp = 15.dp,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val box = w * 0.28f
        val cr = CornerRadius(w * 0.06f, w * 0.06f)
        drawRoundRect(tint, Offset(w * 0.14f, h * 0.14f), Size(box, box), cr, style = stroke)
        drawRoundRect(tint, Offset(w * 0.58f, h * 0.14f), Size(box, box), cr, style = stroke)
        drawRoundRect(tint, Offset(w * 0.14f, h * 0.58f), Size(box, box), cr, style = stroke)
        drawCircle(tint, radius = w * 0.07f, center = Offset(w * 0.64f, h * 0.64f))
        drawCircle(tint, radius = w * 0.07f, center = Offset(w * 0.81f, h * 0.81f))
    }
}

@Composable
fun ImportIcon(
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(tint, Offset(w * 0.50f, h * 0.16f), Offset(w * 0.50f, h * 0.64f), stroke.width, StrokeCap.Round)
        val arrow = Path().apply {
            moveTo(w * 0.30f, h * 0.46f)
            lineTo(w * 0.50f, h * 0.66f)
            lineTo(w * 0.70f, h * 0.46f)
        }
        drawPath(arrow, tint, style = stroke)
        val tray = Path().apply {
            moveTo(w * 0.20f, h * 0.68f)
            lineTo(w * 0.20f, h * 0.82f)
            lineTo(w * 0.80f, h * 0.82f)
            lineTo(w * 0.80f, h * 0.68f)
        }
        drawPath(tray, tint, style = stroke)
    }
}

@Composable
fun SearchIcon(
    modifier: Modifier = Modifier,
    size: Dp = 13.dp,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.13f, cap = StrokeCap.Round)
        drawCircle(tint, radius = w * 0.28f, center = Offset(w * 0.42f, h * 0.42f), style = stroke)
        drawLine(tint, Offset(w * 0.63f, h * 0.63f), Offset(w * 0.86f, h * 0.86f), stroke.width, StrokeCap.Round)
    }
}

@Composable
fun CalcIcon(
    modifier: Modifier = Modifier,
    size: Dp = 13.dp,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeWidth = w * 0.13f
        // Plus top-left, equal bottom-right
        drawLine(tint, Offset(w * 0.18f, h * 0.34f), Offset(w * 0.48f, h * 0.34f), strokeWidth, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.33f, h * 0.19f), Offset(w * 0.33f, h * 0.49f), strokeWidth, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.52f, h * 0.64f), Offset(w * 0.84f, h * 0.64f), strokeWidth, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.52f, h * 0.80f), Offset(w * 0.84f, h * 0.80f), strokeWidth, StrokeCap.Round)
    }
}

@Composable
fun GlobeIcon(
    modifier: Modifier = Modifier,
    size: Dp = 13.dp,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round)
        drawCircle(tint, radius = w * 0.38f, center = Offset(w * 0.5f, h * 0.5f), style = stroke)
        drawLine(tint, Offset(w * 0.14f, h * 0.5f), Offset(w * 0.86f, h * 0.5f), stroke.width, StrokeCap.Round)
        drawOval(tint, topLeft = Offset(w * 0.34f, h * 0.12f), size = Size(w * 0.32f, h * 0.76f), style = stroke)
    }
}

@Composable
fun ClockIcon(
    modifier: Modifier = Modifier,
    size: Dp = 13.dp,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(tint, radius = w * 0.38f, center = Offset(w * 0.5f, h * 0.5f), style = stroke)
        val hands = Path().apply {
            moveTo(w * 0.50f, h * 0.30f)
            lineTo(w * 0.50f, h * 0.52f)
            lineTo(w * 0.65f, h * 0.60f)
        }
        drawPath(hands, tint, style = stroke)
    }
}

@Composable
fun TrashIcon(
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(tint, Offset(w * 0.20f, h * 0.28f), Offset(w * 0.80f, h * 0.28f), stroke.width, StrokeCap.Round)
        drawLine(tint, Offset(w * 0.38f, h * 0.18f), Offset(w * 0.62f, h * 0.18f), stroke.width, StrokeCap.Round)
        val bin = Path().apply {
            moveTo(w * 0.28f, h * 0.28f)
            lineTo(w * 0.32f, h * 0.82f)
            lineTo(w * 0.68f, h * 0.82f)
            lineTo(w * 0.72f, h * 0.28f)
        }
        drawPath(bin, tint, style = stroke)
    }
}

@Composable
fun CheckIcon(
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.15f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val path = Path().apply {
            moveTo(w * 0.20f, h * 0.52f)
            lineTo(w * 0.42f, h * 0.74f)
            lineTo(w * 0.82f, h * 0.28f)
        }
        drawPath(path, tint, style = stroke)
    }
}

@Composable
fun ArrowDownIcon(
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.14f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(tint, Offset(w * 0.50f, h * 0.20f), Offset(w * 0.50f, h * 0.78f), stroke.width, StrokeCap.Round)
        val arrow = Path().apply {
            moveTo(w * 0.26f, h * 0.56f)
            lineTo(w * 0.50f, h * 0.80f)
            lineTo(w * 0.74f, h * 0.56f)
        }
        drawPath(arrow, tint, style = stroke)
    }
}

@Composable
fun ChevronIcon(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 12.dp,
    tint: Color = LocalContentColor.current
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.15f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val path = if (expanded) {
            Path().apply {
                moveTo(w * 0.22f, h * 0.36f)
                lineTo(w * 0.50f, h * 0.66f)
                lineTo(w * 0.78f, h * 0.36f)
            }
        } else {
            Path().apply {
                moveTo(w * 0.36f, h * 0.22f)
                lineTo(w * 0.66f, h * 0.50f)
                lineTo(w * 0.36f, h * 0.78f)
            }
        }
        drawPath(path, tint, style = stroke)
    }
}
