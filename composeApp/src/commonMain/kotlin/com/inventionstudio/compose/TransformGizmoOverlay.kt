package com.inventionstudio.compose

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.inventionstudio.rig3d.CustomFormNode
import com.inventionstudio.rig3d.DEG_TO_RAD
import com.inventionstudio.rig3d.EulerAngles
import com.inventionstudio.rig3d.JointWorldFrame
import com.inventionstudio.rig3d.OrbitCamera
import com.inventionstudio.rig3d.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

enum class TransformAxis {
    X,
    Y,
    Z,
    S,
    ALL,
}

enum class SculptHandleKind {
    LENGTH,
    WIDTH,
    DEPTH,
    TOP_TAPER,
    BOTTOM_TAPER,
    SLIDE_SHAPE,
}

data class CanvasGizmoHitTarget(
    val axis: TransformAxis? = null,
    val sculptHandle: SculptHandleKind? = null,
    val jointId: String? = null,
    val canvasPos: Offset,
    val hitRadiusPx: Float = 36f,
    val dir2D: Offset = Offset(1f, 0f),
)

object GizmoColors {
    val AxisX = Color(0xFFEF4444)
    val AxisY = Color(0xFF22C55E)
    val AxisZ = Color(0xFF3B82F6)
    val ScaleBlue = Color(0xFF2563EB)
    val TaperAmber = Color(0xFFF59E0B)
    val TaperDeepAmber = Color(0xFFD97706)
    val PlaneViolet = Color(0xFF7C3AED)
}

fun DrawScope.drawUnity3DGizmo(
    mode: SceneToolMode,
    activeAxis: TransformAxis?,
    pivotWorld: Vec3,
    basisRight: Vec3,
    basisUp: Vec3,
    basisForward: Vec3,
    gizmoScale: Float,
    posDisplay: Vec3,
    rotDisplay: EulerAngles,
    scaleDisplay: Float,
    cam: OrbitCamera,
    paperW: Float,
    paperH: Float,
    textMeasurer: TextMeasurer,
    outTargets: MutableList<CanvasGizmoHitTarget>,
    badgePrefix: String = "",
) {
    val oProj = cam.project(pivotWorld)
    if (!oProj.isInFrontOfCamera) return
    val origin = Offset(oProj.normalized2D.x * paperW, oProj.normalized2D.y * paperH)
    val axisLen = (1.85f * gizmoScale).coerceIn(0.85f, 4.0f)

    when (mode) {
        SceneToolMode.MOVE -> {
            val axes = listOf(
                Triple(TransformAxis.X, GizmoColors.AxisX, pivotWorld + basisRight * axisLen),
                Triple(TransformAxis.Y, GizmoColors.AxisY, pivotWorld + basisUp * axisLen),
                Triple(TransformAxis.Z, GizmoColors.AxisZ, pivotWorld + basisForward * axisLen),
            )
            for ((axis, color, tipWorld) in axes) {
                val tp = cam.project(tipWorld)
                if (!tp.isInFrontOfCamera) continue
                val tip = Offset(tp.normalized2D.x * paperW, tp.normalized2D.y * paperH)
                val isAct = activeAxis == axis || activeAxis == TransformAxis.ALL || activeAxis == null
                val alpha = if (isAct) 1f else 0.36f
                drawArrowSegment(origin, tip, color.copy(alpha = alpha), if (isAct) 4.4f else 2.6f, headLen = 18f)
                outTargets.add(CanvasGizmoHitTarget(axis = axis, canvasPos = tip, hitRadiusPx = 42f))
            }
            // Center free-move square
            drawRect(
                color = GizmoColors.TaperAmber.copy(alpha = 0.38f),
                topLeft = Offset(origin.x - 13f, origin.y - 13f),
                size = Size(26f, 26f),
            )
            drawRect(
                color = GizmoColors.TaperAmber,
                topLeft = Offset(origin.x - 13f, origin.y - 13f),
                size = Size(26f, 26f),
                style = Stroke(width = 2.6f),
            )
            outTargets.add(CanvasGizmoHitTarget(axis = TransformAxis.ALL, canvasPos = origin, hitRadiusPx = 32f))
            drawGizmoBadge(
                center = Offset(origin.x, origin.y + 44f),
                text = "${badgePrefix}Pos (${fmt1(posDisplay.x)}, ${fmt1(posDisplay.y)}, ${fmt1(posDisplay.z)})",
                bg = Color(0xE6111827),
                textMeasurer = textMeasurer,
            )
        }

        SceneToolMode.ROTATE -> {
            val radius = (1.55f * gizmoScale).coerceIn(0.65f, 3.6f)
            data class RingSpec(val axis: TransformAxis, val color: Color, val deg: Float, val pt: (Float) -> Vec3)
            val rings = listOf(
                RingSpec(TransformAxis.X, GizmoColors.AxisX, rotDisplay.pitchDeg) { t ->
                    pivotWorld + basisUp * (cos(t) * radius) + basisForward * (sin(t) * radius)
                },
                RingSpec(TransformAxis.Y, GizmoColors.AxisY, rotDisplay.yawDeg) { t ->
                    pivotWorld + basisRight * (sin(t) * radius) + basisForward * (cos(t) * radius)
                },
                RingSpec(TransformAxis.Z, GizmoColors.AxisZ, rotDisplay.rollDeg) { t ->
                    pivotWorld + basisRight * (cos(t) * radius) + basisUp * (sin(t) * radius)
                },
            )
            val chosenAxis = activeAxis?.takeIf { it == TransformAxis.X || it == TransformAxis.Y || it == TransformAxis.Z }
                ?: TransformAxis.Y

            for (ring in rings) {
                val isAct = ring.axis == chosenAxis
                val alpha = if (isAct) 1f else 0.40f
                val path = Path()
                var started = false
                val steps = 40
                for (i in 0..steps) {
                    val t = (i.toFloat() / steps) * (2.0 * PI).toFloat()
                    val pr = cam.project(ring.pt(t))
                    if (!pr.isInFrontOfCamera) continue
                    val pt2 = Offset(pr.normalized2D.x * paperW, pr.normalized2D.y * paperH)
                    if (!started) {
                        path.moveTo(pt2.x, pt2.y)
                        started = true
                    } else {
                        path.lineTo(pt2.x, pt2.y)
                    }
                }
                if (started) {
                    drawPath(path, color = ring.color.copy(alpha = alpha), style = Stroke(width = if (isAct) 4.4f else 2.2f))
                }

                // Shaded degree sweep sector on active ring
                if (isAct && abs(ring.deg) > 1.5f) {
                    val sweepPath = Path().apply { moveTo(origin.x, origin.y) }
                    val endRad = ring.deg * DEG_TO_RAD
                    for (i in 0..16) {
                        val pr = cam.project(ring.pt((i / 16f) * endRad))
                        if (pr.isInFrontOfCamera) {
                            sweepPath.lineTo(pr.normalized2D.x * paperW, pr.normalized2D.y * paperH)
                        }
                    }
                    sweepPath.close()
                    drawPath(sweepPath, color = ring.color.copy(alpha = 0.24f))
                }

                val knobProj = cam.project(ring.pt(ring.deg * DEG_TO_RAD))
                if (knobProj.isInFrontOfCamera) {
                    val knob = Offset(knobProj.normalized2D.x * paperW, knobProj.normalized2D.y * paperH)
                    drawCircle(color = ring.color.copy(alpha = alpha), radius = if (isAct) 11f else 7.5f, center = knob)
                    drawCircle(color = Color.White, radius = if (isAct) 11f else 7.5f, center = knob, style = Stroke(width = 2.2f))
                    outTargets.add(CanvasGizmoHitTarget(axis = ring.axis, canvasPos = knob, hitRadiusPx = 44f))
                }
            }
            val actRing = rings.firstOrNull { it.axis == chosenAxis } ?: rings[1]
            drawGizmoBadge(
                center = Offset(origin.x, origin.y - 108f),
                text = "${badgePrefix}Rot ${actRing.axis.name}: ${actRing.deg.roundToInt()}°",
                bg = actRing.color,
                textMeasurer = textMeasurer,
            )
        }

        SceneToolMode.SCALE -> {
            val axes = listOf(
                Triple(TransformAxis.X, GizmoColors.AxisX, pivotWorld + basisRight * axisLen),
                Triple(TransformAxis.Y, GizmoColors.AxisY, pivotWorld + basisUp * axisLen),
                Triple(TransformAxis.Z, GizmoColors.AxisZ, pivotWorld + basisForward * axisLen),
            )
            val topP = cam.project(pivotWorld + basisUp * (axisLen * 1.35f))
            val botP = cam.project(pivotWorld - basisUp * (axisLen * 1.35f))
            if (topP.isInFrontOfCamera && botP.isInFrontOfCamera) {
                val topY = minOf(topP.normalized2D.y, botP.normalized2D.y) * paperH
                val bh = abs(botP.normalized2D.y - topP.normalized2D.y) * paperH
                val bw = (bh * 0.48f).coerceAtLeast(70f)
                drawRect(
                    color = GizmoColors.ScaleBlue.copy(alpha = 0.72f),
                    topLeft = Offset(origin.x - bw * 0.5f, topY),
                    size = Size(bw, bh.coerceAtLeast(70f)),
                    style = Stroke(width = 2.4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))),
                )
            }
            for ((_, color, tipWorld) in axes) {
                val tp = cam.project(tipWorld)
                if (!tp.isInFrontOfCamera) continue
                val tip = Offset(tp.normalized2D.x * paperW, tp.normalized2D.y * paperH)
                drawLine(color, origin, tip, strokeWidth = 3.8f, cap = StrokeCap.Round)
                drawRect(color, topLeft = Offset(tip.x - 9f, tip.y - 9f), size = Size(18f, 18f))
                drawRect(Color.White, topLeft = Offset(tip.x - 9f, tip.y - 9f), size = Size(18f, 18f), style = Stroke(width = 2f))
                outTargets.add(CanvasGizmoHitTarget(axis = TransformAxis.S, canvasPos = tip, hitRadiusPx = 42f))
            }
            drawRect(GizmoColors.ScaleBlue, topLeft = Offset(origin.x - 11f, origin.y - 11f), size = Size(22f, 22f))
            drawRect(Color.White, topLeft = Offset(origin.x - 11f, origin.y - 11f), size = Size(22f, 22f), style = Stroke(width = 2.2f))
            outTargets.add(CanvasGizmoHitTarget(axis = TransformAxis.S, canvasPos = origin, hitRadiusPx = 34f))
            drawGizmoBadge(
                center = Offset(origin.x, origin.y + 44f),
                text = "${badgePrefix}Scale ${fmt2(scaleDisplay)}x",
                bg = GizmoColors.ScaleBlue,
                textMeasurer = textMeasurer,
            )
        }

        else -> Unit
    }
}

fun DrawScope.drawSketch2DGizmo(
    mode: SceneToolMode,
    transform: LayerTransform,
    paperW: Float,
    paperH: Float,
    textMeasurer: TextMeasurer,
    outTargets: MutableList<CanvasGizmoHitTarget>,
) {
    val cx = paperW * 0.5f + transform.offsetX
    val cy = paperH * 0.5f + transform.offsetY
    val center = Offset(cx, cy)

    when (mode) {
        SceneToolMode.MOVE -> {
            val xTip = Offset(cx + 120f, cy)
            val yTip = Offset(cx, cy - 120f)
            drawArrowSegment(center, xTip, GizmoColors.AxisX, 4.5f, 18f)
            drawArrowSegment(center, yTip, GizmoColors.AxisY, 4.5f, 18f)
            outTargets.add(CanvasGizmoHitTarget(axis = TransformAxis.X, canvasPos = xTip, hitRadiusPx = 42f))
            outTargets.add(CanvasGizmoHitTarget(axis = TransformAxis.Y, canvasPos = yTip, hitRadiusPx = 42f))
            outTargets.add(CanvasGizmoHitTarget(axis = TransformAxis.ALL, canvasPos = center, hitRadiusPx = 34f))
            drawGizmoBadge(Offset(cx, cy + 44f), "Pos (${transform.offsetX.roundToInt()}, ${transform.offsetY.roundToInt()})", Color(0xE6111827), textMeasurer)
        }

        SceneToolMode.ROTATE -> {
            val r = 125f
            drawCircle(GizmoColors.AxisZ, radius = r, center = center, style = Stroke(width = 4f))
            val rad = (transform.rotationDeg - 90f) * DEG_TO_RAD
            val knob = Offset(cx + cos(rad) * r, cy + sin(rad) * r)
            drawCircle(GizmoColors.AxisZ, radius = 11f, center = knob)
            drawCircle(Color.White, radius = 11f, center = knob, style = Stroke(width = 2.2f))
            outTargets.add(CanvasGizmoHitTarget(axis = TransformAxis.Z, canvasPos = knob, hitRadiusPx = 44f))
            drawGizmoBadge(Offset(cx, cy - r - 28f), "Rot Z: ${transform.rotationDeg.roundToInt()}°", GizmoColors.ScaleBlue, textMeasurer)
        }

        SceneToolMode.SCALE -> {
            val bw = 180f * transform.scale
            val bh = 280f * transform.scale
            drawRect(
                color = GizmoColors.ScaleBlue,
                topLeft = Offset(cx - bw * 0.5f, cy - bh * 0.5f),
                size = Size(bw, bh),
                style = Stroke(width = 2.6f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))),
            )
            val corner = Offset(cx + bw * 0.5f, cy - bh * 0.5f)
            drawLine(GizmoColors.ScaleBlue, center, corner, strokeWidth = 3.5f)
            drawRect(GizmoColors.ScaleBlue, Offset(corner.x - 10f, corner.y - 10f), Size(20f, 20f))
            drawRect(Color.White, Offset(corner.x - 10f, corner.y - 10f), Size(20f, 20f), style = Stroke(width = 2f))
            outTargets.add(CanvasGizmoHitTarget(axis = TransformAxis.S, canvasPos = corner, hitRadiusPx = 44f))
            drawGizmoBadge(Offset(cx, cy + bh * 0.5f + 26f), "Scale ${fmt2(transform.scale)}x", GizmoColors.ScaleBlue, textMeasurer)
        }

        else -> Unit
    }
}

/**
 * Full-Screen Asset Editor: Live On-Part S-Pen Sculpt Pull Handles directly on the selected Hampton part:
 * - Green Length diamond (tip)
 * - Red Width diamond (side)
 * - Blue Depth diamond (front)
 * - Amber Top Taper & Bottom Taper diamonds (caps)
 */
fun DrawScope.drawAssetPartSculptHandles(
    node: CustomFormNode,
    frame: JointWorldFrame,
    cam: OrbitCamera,
    paperW: Float,
    paperH: Float,
    textMeasurer: TextMeasurer,
    outTargets: MutableList<CanvasGizmoHitTarget>,
) {
    val n = node.coerced()
    val hx = n.width * 0.5f
    val hy = n.length * 0.5f
    val hz = n.depth * 0.5f
    val cOff = n.meshCenterOffsetLocal()

    data class Spec(val kind: SculptHandleKind, val label: String, val color: Color, val anchorLocal: Vec3, val tipLocal: Vec3)
    val specs = listOf(
        Spec(SculptHandleKind.LENGTH, "Len ${fmt2(n.length)}", GizmoColors.AxisY, cOff + Vec3(0f, hy, 0f), cOff + Vec3(0f, hy + 0.42f, 0f)),
        Spec(SculptHandleKind.WIDTH, "W ${fmt2(n.width)}", GizmoColors.AxisX, cOff + Vec3(hx, 0f, 0f), cOff + Vec3(hx + 0.42f, 0f, 0f)),
        Spec(SculptHandleKind.DEPTH, "D ${fmt2(n.depth)}", GizmoColors.AxisZ, cOff + Vec3(0f, 0f, hz), cOff + Vec3(0f, 0f, hz + 0.42f)),
        Spec(SculptHandleKind.TOP_TAPER, "Top ${(n.topTaper * 100f).roundToInt()}%", GizmoColors.TaperAmber, cOff + Vec3(0f, hy, 0f), cOff + Vec3(hx * n.topTaper + 0.34f, hy, 0f)),
        Spec(SculptHandleKind.BOTTOM_TAPER, "Bot ${(n.bottomTaper * 100f).roundToInt()}%", GizmoColors.TaperDeepAmber, cOff + Vec3(0f, -hy, 0f), cOff + Vec3(hx * n.bottomTaper + 0.34f, -hy, 0f)),
    )

    for (s in specs) {
        val aProj = cam.project(frame.localPointToWorld(s.anchorLocal))
        val tProj = cam.project(frame.localPointToWorld(s.tipLocal))
        if (!aProj.isInFrontOfCamera || !tProj.isInFrontOfCamera) continue
        val a = Offset(aProj.normalized2D.x * paperW, aProj.normalized2D.y * paperH)
        val tip = Offset(tProj.normalized2D.x * paperW, tProj.normalized2D.y * paperH)

        drawLine(s.color, a, tip, strokeWidth = 3.8f, cap = StrokeCap.Round)
        val d = 12f
        val diamond = Path().apply {
            moveTo(tip.x, tip.y - d)
            lineTo(tip.x + d, tip.y)
            lineTo(tip.x, tip.y + d)
            lineTo(tip.x - d, tip.y)
            close()
        }
        drawPath(diamond, s.color)
        drawPath(diamond, Color.White, style = Stroke(width = 2.2f))

        drawGizmoBadge(
            center = Offset(tip.x + 48f, tip.y),
            text = s.label,
            bg = s.color.copy(alpha = 0.92f),
            textMeasurer = textMeasurer,
        )
        val vx = tip.x - a.x
        val vy = tip.y - a.y
        val vLen = kotlin.math.hypot(vx, vy).coerceAtLeast(1f)
        outTargets.add(
            CanvasGizmoHitTarget(
                sculptHandle = s.kind,
                canvasPos = tip,
                hitRadiusPx = 46f,
                dir2D = Offset(vx / vLen, vy / vLen),
            ),
        )
    }

    // Center "Slide Shape" handle at geometric center -> slides the 3D volume freely around the fixed joint!
    val centerProj = cam.project(frame.localPointToWorld(cOff))
    val jointProj = cam.project(frame.position)
    if (centerProj.isInFrontOfCamera) {
        val m2 = Offset(centerProj.normalized2D.x * paperW, centerProj.normalized2D.y * paperH)
        if (jointProj.isInFrontOfCamera) {
            val j2 = Offset(jointProj.normalized2D.x * paperW, jointProj.normalized2D.y * paperH)
            drawLine(
                color = GizmoColors.TaperAmber.copy(alpha = 0.78f),
                start = j2,
                end = m2,
                strokeWidth = 2.4f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 5f)),
            )
        }
        drawRect(
            color = GizmoColors.TaperAmber.copy(alpha = 0.34f),
            topLeft = Offset(m2.x - 13f, m2.y - 13f),
            size = Size(26f, 26f),
        )
        drawRect(
            color = GizmoColors.TaperAmber,
            topLeft = Offset(m2.x - 13f, m2.y - 13f),
            size = Size(26f, 26f),
            style = Stroke(width = 2.6f),
        )
        outTargets.add(
            CanvasGizmoHitTarget(
                sculptHandle = SculptHandleKind.SLIDE_SHAPE,
                canvasPos = m2,
                hitRadiusPx = 40f,
            ),
        )
    }
}

/**
 * Draws a bright Pivot crosshair directly on the joint hinge + dashed tether to the form's geometric center
 * so the artist can drag the pivot anywhere inside/outside the form with the S-Pen!
 */
fun DrawScope.drawAssetPivotGizmo(
    node: CustomFormNode,
    frame: JointWorldFrame,
    cam: OrbitCamera,
    paperW: Float,
    paperH: Float,
    textMeasurer: TextMeasurer,
) {
    val pivotProj = cam.project(frame.position)
    val meshCenterProj = cam.project(frame.localPointToWorld(node.meshCenterOffsetLocal()))
    if (!pivotProj.isInFrontOfCamera) return
    val p2 = Offset(pivotProj.normalized2D.x * paperW, pivotProj.normalized2D.y * paperH)

    if (meshCenterProj.isInFrontOfCamera) {
        val m2 = Offset(meshCenterProj.normalized2D.x * paperW, meshCenterProj.normalized2D.y * paperH)
        drawLine(
            color = GizmoColors.TaperAmber.copy(alpha = 0.85f),
            start = m2,
            end = p2,
            strokeWidth = 2.6f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
        )
        drawCircle(color = GizmoColors.TaperAmber.copy(alpha = 0.7f), radius = 5f, center = m2)
    }

    val crossR = 26f
    drawCircle(color = Color(0xFF06B6D4), radius = 18f, center = p2, style = Stroke(width = 3.2f))
    drawLine(Color(0xFF06B6D4), Offset(p2.x - crossR, p2.y), Offset(p2.x + crossR, p2.y), strokeWidth = 3f, cap = StrokeCap.Round)
    drawLine(Color(0xFF06B6D4), Offset(p2.x, p2.y - crossR), Offset(p2.x, p2.y + crossR), strokeWidth = 3f, cap = StrokeCap.Round)
    drawGizmoBadge(
        center = Offset(p2.x, p2.y - 36f),
        text = "Pivot (${fmt2(node.pivotX)}, ${fmt2(node.pivotY)}, ${fmt2(node.pivotZ)})",
        bg = Color(0xE60891B2),
        textMeasurer = textMeasurer,
    )
}

private fun DrawScope.drawArrowSegment(start: Offset, end: Offset, color: Color, width: Float, headLen: Float) {
    drawLine(color, start, end, strokeWidth = width, cap = StrokeCap.Round)
    val ang = atan2(end.y - start.y, end.x - start.x)
    val path = Path().apply {
        moveTo(end.x, end.y)
        lineTo(end.x - headLen * cos(ang - 0.42f), end.y - headLen * sin(ang - 0.42f))
        lineTo(end.x - headLen * cos(ang + 0.42f), end.y - headLen * sin(ang + 0.42f))
        close()
    }
    drawPath(path, color)
}

fun DrawScope.drawGizmoBadge(
    center: Offset,
    text: String,
    bg: Color,
    textMeasurer: TextMeasurer,
) {
    val layout = textMeasurer.measure(
        text = text,
        style = TextStyle(color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold),
    )
    val bw = layout.size.width + 16f
    val bh = layout.size.height + 8f
    val tl = Offset(center.x - bw * 0.5f, center.y - bh * 0.5f)
    drawRoundRect(color = bg, topLeft = tl, size = Size(bw, bh), cornerRadius = CornerRadius(8f, 8f))
    drawText(layout, topLeft = Offset(tl.x + 8f, tl.y + 4f))
}

private fun fmt1(v: Float): String = ((v * 10f).roundToInt() / 10f).toString()
private fun fmt2(v: Float): String = ((v * 100f).roundToInt() / 100f).toString()
