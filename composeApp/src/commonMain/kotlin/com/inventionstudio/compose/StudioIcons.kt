package com.inventionstudio.compose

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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class StudioIcon {
    PEN,
    ERASER,
    ADJUST,
    MOVE,
    ROTATE,
    SCALE,
    ASSETS,
    GRID,
    RESET_VIEW,
    UNDO,
    UPDATE,
    SETTINGS,
    LAYERS,
    INSPECTOR,
    SCULPT,
    PULL_JOINT,
    MIRROR,
    SAVE_CHECK,
    BACK_ARROW,
    EYE_OPEN,
    EYE_CLOSED,
    LOCK_OPEN,
    LOCK_CLOSED,
    TARGET_PICK,
    FLAT_PLANE,
    RESET_SMALL,
    TRASH,
    EDIT_PEN,
    CHEVRON_DOWN,
    CHEVRON_RIGHT,
    CHEVRON_LEFT,
    CHEVRON_UP,
    CLOSE,
    PLUS,
    INDENT,
    OUTDENT,
    FORM_BOX,
    FORM_CYLINDER,
    FORM_EGG,
    FORM_JOINT,
    CLEAR_INK,
}

@Composable
fun StudioVectorIcon(
    icon: StudioIcon,
    tint: Color,
    size: Dp = 18.dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = (w * 0.085f).coerceAtLeast(1.6f)
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(nx: Float, ny: Float) = Offset(nx * w, ny * h)

        when (icon) {
            StudioIcon.PEN -> {
                val path = Path().apply {
                    moveTo(w * 0.72f, h * 0.14f)
                    lineTo(w * 0.86f, h * 0.28f)
                    lineTo(w * 0.34f, h * 0.80f)
                    lineTo(w * 0.16f, h * 0.84f)
                    lineTo(w * 0.20f, h * 0.66f)
                    close()
                }
                drawPath(path, color = tint, style = stroke)
                drawLine(tint, p(0.58f, 0.28f), p(0.72f, 0.42f), sw, StrokeCap.Round)
            }

            StudioIcon.ERASER -> {
                val path = Path().apply {
                    moveTo(w * 0.22f, h * 0.62f)
                    lineTo(w * 0.60f, h * 0.24f)
                    lineTo(w * 0.84f, h * 0.48f)
                    lineTo(w * 0.50f, h * 0.82f)
                    lineTo(w * 0.30f, h * 0.82f)
                    close()
                }
                drawPath(path, color = tint, style = stroke)
                drawLine(tint, p(0.42f, 0.42f), p(0.66f, 0.66f), sw, StrokeCap.Round)
                drawLine(tint, p(0.28f, 0.84f), p(0.84f, 0.84f), sw, StrokeCap.Round)
            }

            StudioIcon.ADJUST -> {
                drawLine(tint, p(0.24f, 0.76f), p(0.52f, 0.48f), sw, StrokeCap.Round)
                drawLine(tint, p(0.52f, 0.48f), p(0.76f, 0.22f), sw, StrokeCap.Round)
                drawCircle(tint, w * 0.11f, p(0.24f, 0.76f), style = stroke)
                drawCircle(tint, w * 0.11f, p(0.52f, 0.48f), style = stroke)
                drawCircle(tint, w * 0.11f, p(0.76f, 0.22f), style = stroke)
            }

            StudioIcon.MOVE -> {
                drawLine(tint, p(0.5f, 0.12f), p(0.5f, 0.88f), sw, StrokeCap.Round)
                drawLine(tint, p(0.12f, 0.5f), p(0.88f, 0.5f), sw, StrokeCap.Round)
                // 4 arrowheads
                drawChevron(p(0.5f, 0.12f), p(0.38f, 0.24f), p(0.62f, 0.24f), tint, sw)
                drawChevron(p(0.5f, 0.88f), p(0.38f, 0.76f), p(0.62f, 0.76f), tint, sw)
                drawChevron(p(0.12f, 0.5f), p(0.24f, 0.38f), p(0.24f, 0.62f), tint, sw)
                drawChevron(p(0.88f, 0.5f), p(0.76f, 0.38f), p(0.76f, 0.62f), tint, sw)
            }

            StudioIcon.ROTATE -> {
                drawArc(
                    color = tint,
                    startAngle = 25f,
                    sweepAngle = 285f,
                    useCenter = false,
                    topLeft = Offset(w * 0.16f, h * 0.16f),
                    size = Size(w * 0.68f, h * 0.68f),
                    style = stroke,
                )
                drawLine(tint, p(0.84f, 0.18f), p(0.84f, 0.40f), sw, StrokeCap.Round)
                drawLine(tint, p(0.84f, 0.40f), p(0.62f, 0.40f), sw, StrokeCap.Round)
                drawCircle(tint, w * 0.08f, p(0.5f, 0.5f))
            }

            StudioIcon.SCALE -> {
                drawRoundRect(
                    color = tint,
                    topLeft = p(0.16f, 0.54f),
                    size = Size(w * 0.30f, h * 0.30f),
                    cornerRadius = CornerRadius(2f, 2f),
                    style = stroke,
                )
                drawLine(tint, p(0.50f, 0.50f), p(0.78f, 0.22f), sw, StrokeCap.Round)
                drawRect(tint, topLeft = p(0.68f, 0.14f), size = Size(w * 0.18f, h * 0.18f))
                drawLine(tint, p(0.16f, 0.38f), p(0.16f, 0.18f), sw, StrokeCap.Round)
                drawLine(tint, p(0.16f, 0.18f), p(0.38f, 0.18f), sw, StrokeCap.Round)
                drawLine(tint, p(0.62f, 0.84f), p(0.84f, 0.84f), sw, StrokeCap.Round)
                drawLine(tint, p(0.84f, 0.84f), p(0.84f, 0.62f), sw, StrokeCap.Round)
            }

            StudioIcon.ASSETS -> {
                val hex = Path().apply {
                    moveTo(w * 0.50f, h * 0.10f)
                    lineTo(w * 0.86f, h * 0.30f)
                    lineTo(w * 0.86f, h * 0.70f)
                    lineTo(w * 0.50f, h * 0.90f)
                    lineTo(w * 0.14f, h * 0.70f)
                    lineTo(w * 0.14f, h * 0.30f)
                    close()
                }
                drawPath(hex, tint, style = stroke)
                drawLine(tint, p(0.50f, 0.50f), p(0.86f, 0.30f), sw, StrokeCap.Round)
                drawLine(tint, p(0.50f, 0.50f), p(0.14f, 0.30f), sw, StrokeCap.Round)
                drawLine(tint, p(0.50f, 0.50f), p(0.50f, 0.90f), sw, StrokeCap.Round)
            }

            StudioIcon.GRID -> {
                val trap = Path().apply {
                    moveTo(w * 0.22f, h * 0.40f)
                    lineTo(w * 0.78f, h * 0.40f)
                    lineTo(w * 0.92f, h * 0.82f)
                    lineTo(w * 0.08f, h * 0.82f)
                    close()
                }
                drawPath(trap, tint, style = stroke)
                drawLine(tint, p(0.15f, 0.60f), p(0.85f, 0.60f), sw * 0.85f, StrokeCap.Round)
                drawLine(tint, p(0.40f, 0.40f), p(0.32f, 0.82f), sw * 0.85f, StrokeCap.Round)
                drawLine(tint, p(0.60f, 0.40f), p(0.68f, 0.82f), sw * 0.85f, StrokeCap.Round)
            }

            StudioIcon.RESET_VIEW, StudioIcon.RESET_SMALL -> {
                drawArc(
                    color = tint,
                    startAngle = -55f,
                    sweepAngle = 290f,
                    useCenter = false,
                    topLeft = Offset(w * 0.16f, h * 0.16f),
                    size = Size(w * 0.68f, h * 0.68f),
                    style = stroke,
                )
                drawLine(tint, p(0.18f, 0.16f), p(0.18f, 0.40f), sw, StrokeCap.Round)
                drawLine(tint, p(0.18f, 0.40f), p(0.42f, 0.40f), sw, StrokeCap.Round)
            }

            StudioIcon.UNDO -> {
                drawChevron(p(0.18f, 0.44f), p(0.36f, 0.26f), p(0.36f, 0.62f), tint, sw)
                val path = Path().apply {
                    moveTo(w * 0.22f, h * 0.44f)
                    lineTo(w * 0.62f, h * 0.44f)
                    cubicTo(w * 0.86f, h * 0.44f, w * 0.86f, h * 0.82f, w * 0.60f, h * 0.82f)
                    lineTo(w * 0.46f, h * 0.82f)
                }
                drawPath(path, tint, style = stroke)
            }

            StudioIcon.UPDATE -> {
                drawLine(tint, p(0.50f, 0.16f), p(0.50f, 0.66f), sw, StrokeCap.Round)
                drawChevron(p(0.50f, 0.68f), p(0.32f, 0.50f), p(0.68f, 0.50f), tint, sw)
                drawLine(tint, p(0.18f, 0.84f), p(0.82f, 0.84f), sw, StrokeCap.Round)
            }

            StudioIcon.SETTINGS -> {
                drawCircle(tint, w * 0.16f, p(0.5f, 0.5f), style = stroke)
                for (i in 0 until 8) {
                    val a = (i * 45.0 * PI / 180.0).toFloat()
                    val c = cos(a)
                    val s = sin(a)
                    drawLine(
                        tint,
                        Offset(w * (0.5f + c * 0.26f), h * (0.5f + s * 0.26f)),
                        Offset(w * (0.5f + c * 0.40f), h * (0.5f + s * 0.40f)),
                        sw,
                        StrokeCap.Round,
                    )
                }
            }

            StudioIcon.LAYERS -> {
                val top = Path().apply {
                    moveTo(w * 0.5f, h * 0.14f)
                    lineTo(w * 0.88f, h * 0.34f)
                    lineTo(w * 0.5f, h * 0.54f)
                    lineTo(w * 0.12f, h * 0.34f)
                    close()
                }
                drawPath(top, tint, style = stroke)
                drawChevron(p(0.5f, 0.70f), p(0.14f, 0.52f), p(0.86f, 0.52f), tint, sw)
                drawChevron(p(0.5f, 0.86f), p(0.14f, 0.68f), p(0.86f, 0.68f), tint, sw)
            }

            StudioIcon.INSPECTOR -> {
                drawLine(tint, p(0.14f, 0.26f), p(0.86f, 0.26f), sw, StrokeCap.Round)
                drawLine(tint, p(0.14f, 0.50f), p(0.86f, 0.50f), sw, StrokeCap.Round)
                drawLine(tint, p(0.14f, 0.74f), p(0.86f, 0.74f), sw, StrokeCap.Round)
                drawCircle(tint, w * 0.10f, p(0.36f, 0.26f))
                drawCircle(tint, w * 0.10f, p(0.68f, 0.50f))
                drawCircle(tint, w * 0.10f, p(0.44f, 0.74f))
            }

            StudioIcon.SCULPT -> {
                // On-part diamond pull handle icon
                drawLine(tint, p(0.5f, 0.22f), p(0.5f, 0.78f), sw, StrokeCap.Round)
                drawLine(tint, p(0.22f, 0.5f), p(0.78f, 0.5f), sw, StrokeCap.Round)
                val topD = diamondPath(p(0.5f, 0.18f), w * 0.13f)
                val rightD = diamondPath(p(0.82f, 0.5f), w * 0.13f)
                drawPath(topD, tint)
                drawPath(rightD, tint)
            }

            StudioIcon.PULL_JOINT -> {
                drawLine(tint, p(0.26f, 0.74f), p(0.68f, 0.32f), sw, StrokeCap.Round)
                drawCircle(tint, w * 0.13f, p(0.26f, 0.74f), style = stroke)
                drawCircle(tint, w * 0.13f, p(0.68f, 0.32f))
                drawLine(tint, p(0.76f, 0.12f), p(0.76f, 0.26f), sw * 0.85f, StrokeCap.Round)
                drawLine(tint, p(0.69f, 0.19f), p(0.83f, 0.19f), sw * 0.85f, StrokeCap.Round)
            }

            StudioIcon.MIRROR -> {
                drawLine(tint, p(0.5f, 0.14f), p(0.5f, 0.86f), sw, StrokeCap.Round)
                drawChevron(p(0.36f, 0.5f), p(0.16f, 0.30f), p(0.16f, 0.70f), tint, sw)
                drawChevron(p(0.64f, 0.5f), p(0.84f, 0.30f), p(0.84f, 0.70f), tint, sw)
            }

            StudioIcon.SAVE_CHECK -> {
                val path = Path().apply {
                    moveTo(w * 0.18f, h * 0.54f)
                    lineTo(w * 0.42f, h * 0.78f)
                    lineTo(w * 0.84f, h * 0.24f)
                }
                drawPath(path, tint, style = stroke)
            }

            StudioIcon.BACK_ARROW -> {
                drawChevron(p(0.24f, 0.50f), p(0.54f, 0.20f), p(0.54f, 0.80f), tint, sw)
                drawLine(tint, p(0.26f, 0.50f), p(0.82f, 0.50f), sw, StrokeCap.Round)
            }

            StudioIcon.EYE_OPEN -> {
                val eye = Path().apply {
                    moveTo(w * 0.10f, h * 0.50f)
                    quadraticTo(w * 0.50f, h * 0.12f, w * 0.90f, h * 0.50f)
                    quadraticTo(w * 0.50f, h * 0.88f, w * 0.10f, h * 0.50f)
                    close()
                }
                drawPath(eye, tint, style = stroke)
                drawCircle(tint, w * 0.13f, p(0.50f, 0.50f))
            }

            StudioIcon.EYE_CLOSED -> {
                drawLine(tint, p(0.16f, 0.16f), p(0.84f, 0.84f), sw, StrokeCap.Round)
                drawArc(
                    color = tint,
                    startAngle = 15f,
                    sweepAngle = 150f,
                    useCenter = false,
                    topLeft = Offset(w * 0.14f, h * 0.28f),
                    size = Size(w * 0.72f, h * 0.44f),
                    style = stroke,
                )
            }

            StudioIcon.LOCK_CLOSED -> {
                drawRoundRect(
                    color = tint,
                    topLeft = p(0.22f, 0.46f),
                    size = Size(w * 0.56f, h * 0.42f),
                    cornerRadius = CornerRadius(3f, 3f),
                    style = stroke,
                )
                drawArc(
                    color = tint,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.31f, h * 0.16f),
                    size = Size(w * 0.38f, h * 0.42f),
                    style = stroke,
                )
                drawLine(tint, p(0.31f, 0.37f), p(0.31f, 0.46f), sw, StrokeCap.Round)
                drawLine(tint, p(0.69f, 0.37f), p(0.69f, 0.46f), sw, StrokeCap.Round)
                drawCircle(tint, w * 0.065f, p(0.50f, 0.67f))
            }

            StudioIcon.LOCK_OPEN -> {
                drawRoundRect(
                    color = tint,
                    topLeft = p(0.22f, 0.46f),
                    size = Size(w * 0.56f, h * 0.42f),
                    cornerRadius = CornerRadius(3f, 3f),
                    style = stroke,
                )
                drawArc(
                    color = tint,
                    startAngle = 180f,
                    sweepAngle = 145f,
                    useCenter = false,
                    topLeft = Offset(w * 0.31f, h * 0.14f),
                    size = Size(w * 0.38f, h * 0.40f),
                    style = stroke,
                )
                drawLine(tint, p(0.31f, 0.34f), p(0.31f, 0.46f), sw, StrokeCap.Round)
            }

            StudioIcon.TARGET_PICK -> {
                drawCircle(tint, w * 0.30f, p(0.5f, 0.5f), style = stroke)
                drawCircle(tint, w * 0.09f, p(0.5f, 0.5f))
                drawLine(tint, p(0.5f, 0.10f), p(0.5f, 0.26f), sw, StrokeCap.Round)
                drawLine(tint, p(0.5f, 0.74f), p(0.5f, 0.90f), sw, StrokeCap.Round)
                drawLine(tint, p(0.10f, 0.5f), p(0.26f, 0.5f), sw, StrokeCap.Round)
                drawLine(tint, p(0.74f, 0.5f), p(0.90f, 0.5f), sw, StrokeCap.Round)
            }

            StudioIcon.FLAT_PLANE -> {
                drawRoundRect(
                    color = tint,
                    topLeft = p(0.16f, 0.18f),
                    size = Size(w * 0.68f, h * 0.64f),
                    cornerRadius = CornerRadius(3f, 3f),
                    style = stroke,
                )
                drawLine(tint, p(0.32f, 0.50f), p(0.68f, 0.50f), sw * 0.85f, StrokeCap.Round)
                drawLine(tint, p(0.50f, 0.32f), p(0.50f, 0.68f), sw * 0.85f, StrokeCap.Round)
            }

            StudioIcon.TRASH -> {
                drawLine(tint, p(0.18f, 0.26f), p(0.82f, 0.26f), sw, StrokeCap.Round)
                drawLine(tint, p(0.38f, 0.16f), p(0.62f, 0.16f), sw, StrokeCap.Round)
                val body = Path().apply {
                    moveTo(w * 0.26f, h * 0.28f)
                    lineTo(w * 0.32f, h * 0.84f)
                    lineTo(w * 0.68f, h * 0.84f)
                    lineTo(w * 0.74f, h * 0.28f)
                }
                drawPath(body, tint, style = stroke)
            }

            StudioIcon.EDIT_PEN -> {
                val path = Path().apply {
                    moveTo(w * 0.68f, h * 0.16f)
                    lineTo(w * 0.84f, h * 0.32f)
                    lineTo(w * 0.36f, h * 0.80f)
                    lineTo(w * 0.18f, h * 0.82f)
                    lineTo(w * 0.20f, h * 0.64f)
                    close()
                }
                drawPath(path, tint, style = stroke)
            }

            StudioIcon.CHEVRON_DOWN -> {
                drawChevron(p(0.50f, 0.68f), p(0.22f, 0.36f), p(0.78f, 0.36f), tint, sw)
            }

            StudioIcon.CHEVRON_UP -> {
                drawChevron(p(0.50f, 0.32f), p(0.22f, 0.64f), p(0.78f, 0.64f), tint, sw)
            }

            StudioIcon.CHEVRON_RIGHT -> {
                drawChevron(p(0.66f, 0.50f), p(0.36f, 0.22f), p(0.36f, 0.78f), tint, sw)
            }

            StudioIcon.CHEVRON_LEFT -> {
                drawChevron(p(0.34f, 0.50f), p(0.64f, 0.22f), p(0.64f, 0.78f), tint, sw)
            }

            StudioIcon.CLOSE -> {
                drawLine(tint, p(0.24f, 0.24f), p(0.76f, 0.76f), sw, StrokeCap.Round)
                drawLine(tint, p(0.76f, 0.24f), p(0.24f, 0.76f), sw, StrokeCap.Round)
            }

            StudioIcon.PLUS -> {
                drawLine(tint, p(0.50f, 0.20f), p(0.50f, 0.80f), sw, StrokeCap.Round)
                drawLine(tint, p(0.20f, 0.50f), p(0.80f, 0.50f), sw, StrokeCap.Round)
            }

            StudioIcon.INDENT -> {
                drawLine(tint, p(0.20f, 0.22f), p(0.20f, 0.56f), sw, StrokeCap.Round)
                drawLine(tint, p(0.20f, 0.56f), p(0.78f, 0.56f), sw, StrokeCap.Round)
                drawChevron(p(0.78f, 0.56f), p(0.58f, 0.38f), p(0.58f, 0.74f), tint, sw)
            }

            StudioIcon.OUTDENT -> {
                drawLine(tint, p(0.80f, 0.22f), p(0.80f, 0.56f), sw, StrokeCap.Round)
                drawLine(tint, p(0.80f, 0.56f), p(0.22f, 0.56f), sw, StrokeCap.Round)
                drawChevron(p(0.22f, 0.56f), p(0.42f, 0.38f), p(0.42f, 0.74f), tint, sw)
            }

            StudioIcon.FORM_BOX -> {
                drawRoundRect(
                    color = tint,
                    topLeft = p(0.18f, 0.22f),
                    size = Size(w * 0.64f, h * 0.56f),
                    cornerRadius = CornerRadius(2.5f, 2.5f),
                    style = stroke,
                )
                drawLine(tint, p(0.18f, 0.42f), p(0.82f, 0.42f), sw * 0.75f, StrokeCap.Round)
            }

            StudioIcon.FORM_CYLINDER -> {
                drawOval(tint, topLeft = p(0.22f, 0.14f), size = Size(w * 0.56f, h * 0.22f), style = stroke)
                drawLine(tint, p(0.22f, 0.25f), p(0.22f, 0.74f), sw, StrokeCap.Round)
                drawLine(tint, p(0.78f, 0.25f), p(0.78f, 0.74f), sw, StrokeCap.Round)
                drawArc(
                    color = tint,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = p(0.22f, 0.63f),
                    size = Size(w * 0.56f, h * 0.22f),
                    style = stroke,
                )
            }

            StudioIcon.FORM_EGG -> {
                drawOval(tint, topLeft = p(0.24f, 0.14f), size = Size(w * 0.52f, h * 0.72f), style = stroke)
                drawArc(
                    color = tint,
                    startAngle = 15f,
                    sweepAngle = 150f,
                    useCenter = false,
                    topLeft = p(0.25f, 0.40f),
                    size = Size(w * 0.50f, h * 0.22f),
                    style = Stroke(width = sw * 0.7f, cap = StrokeCap.Round),
                )
            }

            StudioIcon.FORM_JOINT -> {
                drawCircle(tint, w * 0.22f, p(0.50f, 0.50f), style = stroke)
                drawCircle(tint, w * 0.08f, p(0.50f, 0.50f))
            }

            StudioIcon.CLEAR_INK -> {
                drawLine(tint, p(0.20f, 0.78f), p(0.80f, 0.78f), sw, StrokeCap.Round)
                drawLine(tint, p(0.32f, 0.24f), p(0.68f, 0.60f), sw, StrokeCap.Round)
                drawLine(tint, p(0.68f, 0.24f), p(0.32f, 0.60f), sw, StrokeCap.Round)
            }
        }
    }
}

private fun DrawScope.drawChevron(tip: Offset, a: Offset, b: Offset, color: Color, sw: Float) {
    drawLine(color, a, tip, sw, StrokeCap.Round)
    drawLine(color, b, tip, sw, StrokeCap.Round)
}

private fun diamondPath(center: Offset, r: Float): Path = Path().apply {
    moveTo(center.x, center.y - r)
    lineTo(center.x + r, center.y)
    lineTo(center.x, center.y + r)
    lineTo(center.x - r, center.y)
    close()
}
