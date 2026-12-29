package com.inventionstudio.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inventionstudio.ai.HamptonCritiqueResponse
import com.inventionstudio.canvas.BrushPreset
import com.inventionstudio.canvas.DrawingLayer
import com.inventionstudio.canvas.LayerKind
import com.inventionstudio.canvas.MutableStrokeBuffer
import com.inventionstudio.canvas.PackedRibbonBuffer
import com.inventionstudio.canvas.StrokeSmoother
import com.inventionstudio.canvas.ThreeSurfacePoolPlan
import com.inventionstudio.canvas.VectorStroke
import com.inventionstudio.rig3d.BalanceStatus
import com.inventionstudio.rig3d.DEG_TO_RAD
import com.inventionstudio.rig3d.JointId
import com.inventionstudio.rig3d.ProjectedRigScene
import com.inventionstudio.rig3d.RAD_TO_DEG
import com.inventionstudio.rig3d.Vec2
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val PAPER_W = ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH.toFloat()
private const val PAPER_H = ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT.toFloat()
private const val PAPER_ASPECT = PAPER_W / PAPER_H

private enum class ActiveDragMode {
    NONE,
    DRAW_STROKE,
    ERASE_STROKE,
    DRAG_JOINT,
    ADJUST_JOINT_DEPTH,
    ORBIT_CAMERA,
}

private data class ViewportTransform(
    val viewWidth: Float,
    val viewHeight: Float,
    val fitScale: Float,
    val totalScale: Float,
    val pan: Offset,
    val rotationDeg: Float,
) {
    fun screenToCanvas(screen: Offset): Offset {
        val cx = viewWidth * 0.5f + pan.x
        val cy = viewHeight * 0.5f + pan.y
        val dx = screen.x - cx
        val dy = screen.y - cy
        val rad = -rotationDeg * DEG_TO_RAD
        val cosR = cos(rad)
        val sinR = sin(rad)
        val rx = dx * cosR - dy * sinR
        val ry = dx * sinR + dy * cosR
        val invScale = if (totalScale > 1e-4f) 1f / totalScale else 1f
        return Offset(
            x = rx * invScale + PAPER_W * 0.5f,
            y = ry * invScale + PAPER_H * 0.5f,
        )
    }

    fun canvasToScreen(canvasPt: Offset): Offset {
        val dx = (canvasPt.x - PAPER_W * 0.5f) * totalScale
        val dy = (canvasPt.y - PAPER_H * 0.5f) * totalScale
        val rad = rotationDeg * DEG_TO_RAD
        val cosR = cos(rad)
        val sinR = sin(rad)
        val rx = dx * cosR - dy * sinR
        val ry = dx * sinR + dy * cosR
        return Offset(
            x = rx + viewWidth * 0.5f + pan.x,
            y = ry + viewHeight * 0.5f + pan.y,
        )
    }

    fun canvasToNormalized(canvasPt: Offset): Vec2 = Vec2(
        x = (canvasPt.x / PAPER_W).coerceIn(-0.5f, 1.5f),
        y = (canvasPt.y / PAPER_H).coerceIn(-0.5f, 1.5f),
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun StudioCanvasViewport(
    controller: StudioController,
    modifier: Modifier = Modifier,
) {
    val canvasState by controller.canvasController.stateFlow.collectAsState()
    val textMeasurer = rememberTextMeasurer()

    var viewportSize by remember { mutableStateOf(IntSize(2000, 1200)) }
    var userZoom by remember { mutableFloatStateOf(1f) }
    var userPan by remember { mutableStateOf(Offset.Zero) }
    var userRotationDeg by remember { mutableFloatStateOf(0f) }

    val liveStrokeBuffer = remember { MutableStrokeBuffer(256) }
    val liveRibbonBuffer = remember { PackedRibbonBuffer(512) }
    val staticRibbonBuffer = remember { PackedRibbonBuffer(512) }
    val cachedRibbons = remember { HashMap<String, Path>(256) }
    var liveStrokeTick by remember { mutableIntStateOf(0) }
    var eraserCursorCanvas by remember { mutableStateOf<Offset?>(null) }

    val fitScale = remember(viewportSize) {
        val w = viewportSize.width.toFloat().coerceAtLeast(100f)
        val h = viewportSize.height.toFloat().coerceAtLeast(100f)
        min(w / PAPER_W, h / PAPER_H) * 0.94f
    }

    val transform = ViewportTransform(
        viewWidth = viewportSize.width.toFloat().coerceAtLeast(100f),
        viewHeight = viewportSize.height.toFloat().coerceAtLeast(100f),
        fitScale = fitScale,
        totalScale = fitScale * userZoom,
        pan = userPan,
        rotationDeg = userRotationDeg,
    )

    val scene = controller.projectedScene
    val activeStage = controller.stage
    val selectedJoint = controller.selectedJoint
    val isOrbitPeeking = controller.isOrbitPeeking
    val stylusOnly = controller.stylusOnlyMode
    val showOverlay = controller.showUnderdrawingAndAi

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioColors.StudioBg)
            .onSizeChanged { newSize ->
                viewportSize = newSize
                controller.updateViewportAspect(PAPER_ASPECT)
            },
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerScopeScroll { deltaY ->
                        val factor = if (deltaY < 0f) 1.08f else 0.92f
                        userZoom = (userZoom * factor).coerceIn(0.45f, 4.5f)
                    }
                }
                .pointerInput(
                    controller,
                    canvasState.activeLayerId,
                    canvasState.isEraserActive,
                    canvasState.activeBrush,
                    activeStage,
                    isOrbitPeeking,
                    stylusOnly,
                    viewportSize,
                ) {
                    awaitEachGesture {
                        var dragMode = ActiveDragMode.NONE
                        var lastScreenPos = Offset.Zero
                        var activePointerId: Long? = null
                        var prevCentroid: Offset? = null
                        var prevSpan: Float? = null
                        var prevAngle: Float? = null

                        while (true) {
                            val event = awaitPointerEvent()
                            val changes = event.changes
                            val pressed = changes.filter { it.pressed }

                            if (event.type == PointerEventType.Scroll) {
                                val scrollY = changes.firstOrNull()?.scrollDelta?.y ?: 0f
                                if (scrollY != 0f) {
                                    val factor = if (scrollY < 0f) 1.1f else 0.9f
                                    userZoom = (userZoom * factor).coerceIn(0.45f, 4.5f)
                                    changes.forEach { it.consume() }
                                }
                                if (pressed.isEmpty()) break
                                continue
                            }

                            if (pressed.size >= 2) {
                                // Two-finger multi-touch pan / zoom / rotate isolated from stylus ink
                                if (dragMode == ActiveDragMode.DRAW_STROKE) {
                                    liveStrokeBuffer.clear()
                                    liveStrokeTick++
                                }
                                dragMode = ActiveDragMode.NONE
                                activePointerId = null
                                eraserCursorCanvas = null

                                val p0 = pressed[0].position
                                val p1 = pressed[1].position
                                val centroid = (p0 + p1) * 0.5f
                                val span = hypot(p1.x - p0.x, p1.y - p0.y).coerceAtLeast(10f)
                                val angle = atan2(p1.y - p0.y, p1.x - p0.x) * RAD_TO_DEG

                                val pc = prevCentroid
                                val ps = prevSpan
                                val pa = prevAngle
                                if (pc != null && ps != null && pa != null) {
                                    val panDelta = centroid - pc
                                    val zoomRatio = span / ps
                                    var angleDelta = angle - pa
                                    while (angleDelta > 180f) angleDelta -= 360f
                                    while (angleDelta < -180f) angleDelta += 360f

                                    userPan += panDelta
                                    userZoom = (userZoom * zoomRatio).coerceIn(0.45f, 4.5f)
                                    userRotationDeg = (userRotationDeg + angleDelta) % 360f
                                }

                                prevCentroid = centroid
                                prevSpan = span
                                prevAngle = angle
                                pressed.forEach { it.consume() }
                                continue
                            } else {
                                prevCentroid = null
                                prevSpan = null
                                prevAngle = null
                            }

                            if (pressed.isEmpty()) {
                                if (dragMode == ActiveDragMode.DRAW_STROKE && liveStrokeBuffer.size > 0) {
                                    controller.addCompletedStroke(liveStrokeBuffer)
                                    liveStrokeBuffer.clear()
                                    liveStrokeTick++
                                }
                                eraserCursorCanvas = null
                                break
                            }

                            val change = if (activePointerId != null) {
                                pressed.firstOrNull { it.id.value == activePointerId } ?: pressed.first()
                            } else {
                                pressed.first()
                            }

                            val isStylusOrEraser = change.type == PointerType.Stylus || change.type == PointerType.Eraser
                            if (stylusOnly && !isStylusOrEraser) {
                                // Palm rejection: ignore single-finger touch while keeping 2-finger navigation active
                                continue
                            }

                            val currentTransform = ViewportTransform(
                                viewWidth = viewportSize.width.toFloat().coerceAtLeast(100f),
                                viewHeight = viewportSize.height.toFloat().coerceAtLeast(100f),
                                fitScale = fitScale,
                                totalScale = fitScale * userZoom,
                                pan = userPan,
                                rotationDeg = userRotationDeg,
                            )

                            if (dragMode == ActiveDragMode.NONE) {
                                activePointerId = change.id.value
                                lastScreenPos = change.position
                                val canvasPos = currentTransform.screenToCanvas(change.position)

                                dragMode = when {
                                    isOrbitPeeking -> ActiveDragMode.ORBIT_CAMERA
                                    activeStage != StudioStage.HAND_DRAW -> {
                                        val jointHit = findHitJoint(
                                            scene = controller.projectedScene,
                                            canvasPos = canvasPos,
                                            selectedJoint = controller.selectedJoint,
                                            transform = currentTransform,
                                        )
                                        when (jointHit) {
                                            is HitResult.DepthRing -> ActiveDragMode.ADJUST_JOINT_DEPTH
                                            is HitResult.Joint -> {
                                                controller.selectJoint(jointHit.jointId)
                                                ActiveDragMode.DRAG_JOINT
                                            }
                                            HitResult.None -> {
                                                controller.selectJoint(null)
                                                ActiveDragMode.ORBIT_CAMERA
                                            }
                                        }
                                    }

                                    change.type == PointerType.Eraser || canvasState.isEraserActive -> {
                                        eraserCursorCanvas = canvasPos
                                        controller.eraseAt(canvasPos.x, canvasPos.y)
                                        ActiveDragMode.ERASE_STROKE
                                    }

                                    else -> {
                                        liveStrokeBuffer.clear()
                                        val p = resolvePressure(change.pressure, change.type)
                                        liveStrokeBuffer.append(
                                            x = canvasPos.x,
                                            y = canvasPos.y,
                                            pressure = p,
                                            tilt = 0f,
                                            timestampMs = change.uptimeMillis,
                                        )
                                        liveStrokeTick++
                                        ActiveDragMode.DRAW_STROKE
                                    }
                                }
                                change.consume()
                                continue
                            }

                            // Active drag continuation
                            when (dragMode) {
                                ActiveDragMode.ORBIT_CAMERA -> {
                                    val delta = change.position - lastScreenPos
                                    lastScreenPos = change.position
                                    controller.orbitCamera(
                                        deltaYawDeg = -delta.x * 0.28f,
                                        deltaPitchDeg = delta.y * 0.24f,
                                    )
                                    change.consume()
                                }

                                ActiveDragMode.DRAG_JOINT -> {
                                    val canvasPos = currentTransform.screenToCanvas(change.position)
                                    val norm = currentTransform.canvasToNormalized(canvasPos)
                                    controller.dragSelectedJoint(norm, PAPER_ASPECT)
                                    lastScreenPos = change.position
                                    change.consume()
                                }

                                ActiveDragMode.ADJUST_JOINT_DEPTH -> {
                                    val deltaY = change.position.y - lastScreenPos.y
                                    lastScreenPos = change.position
                                    controller.adjustSelectedJointDepth(deltaDepth = -deltaY * 0.025f, viewportAspect = PAPER_ASPECT)
                                    change.consume()
                                }

                                ActiveDragMode.ERASE_STROKE -> {
                                    val canvasPos = currentTransform.screenToCanvas(change.position)
                                    eraserCursorCanvas = canvasPos
                                    controller.eraseAt(canvasPos.x, canvasPos.y)
                                    lastScreenPos = change.position
                                    change.consume()
                                }

                                ActiveDragMode.DRAW_STROKE -> {
                                    for (hist in change.historical) {
                                        val hCanvas = currentTransform.screenToCanvas(hist.position)
                                        val hp = resolvePressure(change.pressure, change.type)
                                        liveStrokeBuffer.append(
                                            x = hCanvas.x,
                                            y = hCanvas.y,
                                            pressure = hp,
                                            tilt = 0f,
                                            timestampMs = hist.uptimeMillis,
                                        )
                                    }
                                    val canvasPos = currentTransform.screenToCanvas(change.position)
                                    val p = resolvePressure(change.pressure, change.type)
                                    liveStrokeBuffer.append(
                                        x = canvasPos.x,
                                        y = canvasPos.y,
                                        pressure = p,
                                        tilt = 0f,
                                        timestampMs = change.uptimeMillis,
                                    )
                                    liveStrokeTick++
                                    lastScreenPos = change.position
                                    change.consume()
                                }

                                ActiveDragMode.NONE -> Unit
                            }
                        }
                    }
                },
        ) {
            // Observe liveStrokeTick so Compose invalidates draw phase on every 120Hz point
            @Suppress("UNUSED_VARIABLE")
            val tick = liveStrokeTick

            val cx = size.width * 0.5f + userPan.x
            val cy = size.height * 0.5f + userPan.y
            val totalScale = fitScale * userZoom

            withTransform({
                translate(left = cx, top = cy)
                rotate(degrees = userRotationDeg, pivot = Offset.Zero)
                scale(scaleX = totalScale, scaleY = totalScale, pivot = Offset.Zero)
                translate(left = -PAPER_W * 0.5f, top = -PAPER_H * 0.5f)
            }) {
                // 1. Archival Paper Sheet
                drawRect(
                    color = Color(0x55000000),
                    topLeft = Offset(10f, 14f),
                    size = Size(PAPER_W, PAPER_H),
                )
                drawRect(
                    color = StudioColors.PaperArchival,
                    topLeft = Offset.Zero,
                    size = Size(PAPER_W, PAPER_H),
                )
                drawRect(
                    color = Color(0xFFD6CFC2),
                    topLeft = Offset.Zero,
                    size = Size(PAPER_W, PAPER_H),
                    style = Stroke(width = 2f),
                )

                val wireframeLayer = canvasState.layers.firstOrNull { it.kind == LayerKind.WIREFRAME_3D }
                val formsLayer = canvasState.layers.firstOrNull { it.kind == LayerKind.BASE_FORMS_3D }

                // 2. Stage 1 Wireframe Rig
                if (showOverlay && wireframeLayer != null && wireframeLayer.visible) {
                    drawWireframeLayer(
                        scene = scene,
                        alpha = if (activeStage == StudioStage.WIREFRAME) 0.92f else wireframeLayer.opacity.coerceIn(0.15f, 0.85f),
                        selectedJoint = if (activeStage != StudioStage.HAND_DRAW) selectedJoint else null,
                        showPlumbLine = controller.showPlumbLine,
                        showLandmarks = controller.showLandmarks,
                        textMeasurer = textMeasurer,
                    )
                }

                // 3. Stage 2 Attached Base Forms
                if (showOverlay && formsLayer != null && formsLayer.visible) {
                    drawBaseFormsLayer(
                        scene = scene,
                        alpha = if (activeStage == StudioStage.FORMS) 0.90f else formsLayer.opacity.coerceIn(0.15f, 0.85f),
                        showTerminator = controller.showLightTerminator,
                    )
                }

                // 4. Stage 3 Hand-Drawn Vector Layers partitioned via ThreeSurfacePoolPlan
                val layerById = canvasState.layers.associateBy { it.id }
                val plan = canvasState.surfacePlan
                drawLayerBucket(plan.partition.underdrawingLayerIds, layerById, cachedRibbons, staticRibbonBuffer)
                plan.partition.activeLayerId?.let { activeId ->
                    drawLayerBucket(listOf(activeId), layerById, cachedRibbons, staticRibbonBuffer)
                }
                drawLayerBucket(plan.partition.overdrawingLayerIds, layerById, cachedRibbons, staticRibbonBuffer)

                // Live in-progress stroke
                if (liveStrokeBuffer.size > 0) {
                    drawLiveStrokeBuffer(
                        buffer = liveStrokeBuffer,
                        brush = canvasState.activeBrush,
                        color = Color(canvasState.activeColorArgb.toInt()),
                        ribbonBuffer = liveRibbonBuffer,
                    )
                }

                // Eraser ring cursor
                eraserCursorCanvas?.let { cursor ->
                    drawCircle(
                        color = StudioColors.HamptonRed.copy(alpha = 0.7f),
                        radius = BrushPreset.ERASER.baseWidthPx * 0.7f,
                        center = cursor,
                        style = Stroke(width = 2.5f),
                    )
                }

                // 5. Non-Destructive AI Vector Redline Overlay
                val critique = controller.latestCritique
                if (showOverlay && critique != null && controller.redlineOpacity > 0.01f) {
                    drawAiRedlineOverlay(
                        critique = critique,
                        opacity = controller.redlineOpacity,
                        textMeasurer = textMeasurer,
                    )
                }

                // 6. Joint Depth Ring HUD (Push/Pull Z-Depth) around selected joint
                if (activeStage != StudioStage.HAND_DRAW && selectedJoint != null) {
                    val handle = scene.jointHandles.firstOrNull { it.jointId == selectedJoint }
                    if (handle != null) {
                        val center = Offset(handle.pos.x * PAPER_W, handle.pos.y * PAPER_H)
                        drawJointDepthRing(center, selectedJoint, textMeasurer)
                    }
                }
            }
        }

        // Reset View pill when panned/zoomed/rotated
        val isTransformed = kotlin.math.abs(userZoom - 1f) > 0.03f ||
            userPan.getDistance() > 8f ||
            kotlin.math.abs(userRotationDeg) > 1f
        if (isTransformed) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(StudioColors.PanelBg)
                    .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(16.dp))
                    .clickable {
                        userZoom = 1f
                        userPan = Offset.Zero
                        userRotationDeg = 0f
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "Reset View (${(userZoom * 100).toInt()}%)",
                    color = StudioColors.TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

private sealed interface HitResult {
    data object None : HitResult
    data class Joint(val jointId: JointId) : HitResult
    data object DepthRing : HitResult
}

private fun findHitJoint(
    scene: ProjectedRigScene,
    canvasPos: Offset,
    selectedJoint: JointId?,
    transform: ViewportTransform,
): HitResult {
    val scaleInv = (1f / transform.totalScale.coerceAtLeast(0.15f))

    // Check Depth Ring around selected joint first
    if (selectedJoint != null) {
        val handle = scene.jointHandles.firstOrNull { it.jointId == selectedJoint }
        if (handle != null) {
            val jCenter = Offset(handle.pos.x * PAPER_W, handle.pos.y * PAPER_H)
            val dist = hypot(canvasPos.x - jCenter.x, canvasPos.y - jCenter.y)
            val ringR = 54f
            if (dist in (ringR - 22f * scaleInv.coerceAtMost(2f))..(ringR + 26f * scaleInv.coerceAtMost(2f))) {
                return HitResult.DepthRing
            }
        }
    }

    val hitRadius = 36f * scaleInv.coerceIn(0.6f, 2.2f)
    var bestJoint: JointId? = null
    var bestDist = hitRadius

    for (handle in scene.jointHandles) {
        val hx = handle.pos.x * PAPER_W
        val hy = handle.pos.y * PAPER_H
        val d = hypot(canvasPos.x - hx, canvasPos.y - hy)
        if (d < bestDist) {
            bestDist = d
            bestJoint = handle.jointId
        }
    }
    return if (bestJoint != null) HitResult.Joint(bestJoint) else HitResult.None
}

private fun resolvePressure(rawPressure: Float, type: PointerType): Float = when {
    type == PointerType.Mouse -> 0.65f
    rawPressure.isFinite() && rawPressure > 0f -> rawPressure.coerceIn(0.05f, 1f)
    else -> 0.55f
}

private fun DrawScope.drawWireframeLayer(
    scene: ProjectedRigScene,
    alpha: Float,
    selectedJoint: JointId?,
    showPlumbLine: Boolean,
    showLandmarks: Boolean,
    textMeasurer: TextMeasurer,
) {
    // Horizon line
    val hy = scene.horizonLineY * PAPER_H
    if (hy in -100f..(PAPER_H + 100f)) {
        drawLine(
            color = Color(0xFF64748B).copy(alpha = 0.35f * alpha),
            start = Offset(0f, hy),
            end = Offset(PAPER_W, hy),
            strokeWidth = 2f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 12f)),
        )
        drawText(
            textMeasurer = textMeasurer,
            text = "HORIZON",
            topLeft = Offset(18f, (hy - 22f).coerceIn(8f, PAPER_H - 30f)),
            style = TextStyle(
                color = Color(0xFF64748B).copy(alpha = 0.55f * alpha),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }

    // Plumb line
    if (showPlumbLine) {
        val plumbColor = when (scene.plumbLine.balanceStatus) {
            BalanceStatus.BALANCED -> StudioColors.BalancedGreen
            BalanceStatus.WEIGHT_SHIFT_LEFT, BalanceStatus.WEIGHT_SHIFT_RIGHT -> StudioColors.WarningAmber
            BalanceStatus.OFF_BALANCE -> StudioColors.HamptonRed
        }.copy(alpha = 0.78f * alpha)

        val pTop = Offset(scene.plumbLine.top.x * PAPER_W, scene.plumbLine.top.y * PAPER_H)
        val pGround = Offset(scene.plumbLine.ground.x * PAPER_W, scene.plumbLine.ground.y * PAPER_H)
        drawLine(
            color = plumbColor,
            start = pTop,
            end = pGround,
            strokeWidth = 3f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
        )
        drawCircle(color = plumbColor, radius = 8f, center = pTop)
        drawCircle(color = plumbColor, radius = 6f, center = pGround)
    }

    // Bones with depth-modulated thickness
    for (bone in scene.bones) {
        val avgDepth = ((bone.depthStart + bone.depthEnd) * 0.5f).coerceIn(3f, 25f)
        val depthMod = (11.5f / avgDepth).coerceIn(0.6f, 1.8f)
        val baseW = if (bone.boneId.isStructuralOffset) 2.2f else 4.2f
        val lineAlpha = (if (bone.boneId.isStructuralOffset) 0.48f else 0.88f) * alpha
        drawLine(
            color = StudioColors.ColEraseBlue.copy(alpha = lineAlpha),
            start = Offset(bone.start.x * PAPER_W, bone.start.y * PAPER_H),
            end = Offset(bone.end.x * PAPER_W, bone.end.y * PAPER_H),
            strokeWidth = baseW * depthMod,
            cap = StrokeCap.Round,
        )
    }

    // Joint Handles
    for (handle in scene.jointHandles) {
        val center = Offset(handle.pos.x * PAPER_W, handle.pos.y * PAPER_H)
        val isSelected = handle.jointId == selectedJoint
        val radius = if (isSelected) 12f else 7.5f
        drawCircle(
            color = if (isSelected) StudioColors.HamptonRed else Color(0xFF1D4ED8).copy(alpha = alpha),
            radius = radius,
            center = center,
        )
        drawCircle(
            color = StudioColors.PaperArchival.copy(alpha = alpha),
            radius = radius * 0.42f,
            center = center,
        )
    }

    // Bony Landmarks
    if (showLandmarks) {
        for (lm in scene.landmarks) {
            if (!lm.isVisible) continue
            val pos = Offset(lm.pos.x * PAPER_W, lm.pos.y * PAPER_H)
            drawCircle(
                color = StudioColors.HamptonRed.copy(alpha = 0.85f * alpha),
                radius = 5.5f,
                center = pos,
            )
        }
    }
}

private fun DrawScope.drawBaseFormsLayer(
    scene: ProjectedRigScene,
    alpha: Float,
    showTerminator: Boolean,
) {
    val frontColor = StudioColors.HamptonViolet.copy(alpha = 0.85f * alpha)
    val backColor = StudioColors.HamptonViolet.copy(alpha = 0.30f * alpha)
    val backDash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
    val crossDash = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))

    // Form Edges (pelvis box, jaw wedge, abdomen pinch-stretch, hands, feet)
    for (edge in scene.formEdges) {
        drawLine(
            color = if (edge.isBackFace) backColor else frontColor,
            start = Offset(edge.start.x * PAPER_W, edge.start.y * PAPER_H),
            end = Offset(edge.end.x * PAPER_W, edge.end.y * PAPER_H),
            strokeWidth = if (edge.isBackFace) 2.0f else 3.2f,
            cap = StrokeCap.Round,
            pathEffect = if (edge.isBackFace) backDash else null,
        )
    }

    // Projected Ellipses (cranium, ribcage egg, limb cross-contour wrapping ellipses)
    for (ellipse in scene.ellipses) {
        val cx = ellipse.center.x * PAPER_W
        val cy = ellipse.center.y * PAPER_H
        val rx = (ellipse.radiusX * PAPER_W).coerceAtLeast(1.5f)
        val ry = (ellipse.radiusY * PAPER_H).coerceAtLeast(1.5f)

        val strokeColor = when {
            ellipse.isHorizonAligned -> StudioColors.HamptonTerracotta.copy(alpha = 0.78f * alpha)
            ellipse.isCrossContour -> StudioColors.HamptonViolet.copy(alpha = 0.56f * alpha)
            else -> frontColor
        }
        val strokeWidth = if (ellipse.isCrossContour) 2.2f else 3.0f

        withTransform({
            rotate(degrees = ellipse.rotationDeg, pivot = Offset(cx, cy))
        }) {
            drawOval(
                color = strokeColor,
                topLeft = Offset(cx - rx, cy - ry),
                size = Size(rx * 2f, ry * 2f),
                style = Stroke(
                    width = strokeWidth,
                    pathEffect = if (ellipse.isCrossContour && !ellipse.isHorizonAligned) crossDash else null,
                ),
            )
        }
    }

    // Light/Shadow Terminators
    if (showTerminator) {
        val termColor = StudioColors.HamptonGraphite.copy(alpha = 0.42f * alpha)
        for (term in scene.terminatorPaths) {
            if (term.points.size < 2) continue
            val path = Path().apply {
                moveTo(term.points[0].x * PAPER_W, term.points[0].y * PAPER_H)
                for (i in 1 until term.points.size) {
                    lineTo(term.points[i].x * PAPER_W, term.points[i].y * PAPER_H)
                }
            }
            drawPath(
                path = path,
                color = termColor,
                style = Stroke(width = 6.5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

private fun DrawScope.drawLayerBucket(
    layerIds: List<String>,
    layerById: Map<String, DrawingLayer>,
    cache: MutableMap<String, Path>,
    ribbonBuffer: PackedRibbonBuffer,
) {
    for (id in layerIds) {
        val layer = layerById[id] ?: continue
        if (!layer.visible || layer.kind != LayerKind.HAND_DRAWN) continue
        val layerAlpha = layer.opacity.coerceIn(0f, 1f)
        if (layerAlpha <= 0.01f) continue

        for (stroke in layer.strokes) {
            if (stroke.brush == BrushPreset.ERASER || stroke.pointCount <= 0) continue
            val path = cache.getOrPut(stroke.id) {
                StrokeSmoother.smoothInto(stroke, ribbonBuffer)
                buildRibbonPath(ribbonBuffer)
            }
            val color = Color(stroke.colorArgb.toInt())
            val effectiveAlpha = (color.alpha * stroke.opacity * layerAlpha).coerceIn(0f, 1f)
            drawPath(
                path = path,
                color = color.copy(alpha = effectiveAlpha),
            )
        }
    }
}

private fun DrawScope.drawLiveStrokeBuffer(
    buffer: MutableStrokeBuffer,
    brush: BrushPreset,
    color: Color,
    ribbonBuffer: PackedRibbonBuffer,
) {
    StrokeSmoother.smoothInto(
        xs = buffer.xs,
        ys = buffer.ys,
        pressures = buffer.pressures,
        pointCount = buffer.size,
        baseWidthPx = brush.baseWidthPx,
        pressureSensitivity = brush.pressureSensitivity,
        out = ribbonBuffer,
    )
    val path = buildRibbonPath(ribbonBuffer)
    drawPath(
        path = path,
        color = color.copy(alpha = brush.opacity),
    )
}

private fun buildRibbonPath(ribbon: PackedRibbonBuffer): Path {
    val path = Path()
    val n = ribbon.count
    if (n <= 0) return path
    if (n == 1) {
        val r = ribbon.halfWidths[0]
        path.addOval(Rect(ribbon.xs[0] - r, ribbon.ys[0] - r, ribbon.xs[0] + r, ribbon.ys[0] + r))
        return path
    }

    val leftX = FloatArray(n)
    val leftY = FloatArray(n)
    val rightX = FloatArray(n)
    val rightY = FloatArray(n)

    for (i in 0 until n) {
        val prev = (i - 1).coerceAtLeast(0)
        val next = (i + 1).coerceAtMost(n - 1)
        var tx = ribbon.xs[next] - ribbon.xs[prev]
        var ty = ribbon.ys[next] - ribbon.ys[prev]
        val len = hypot(tx, ty)
        if (len > 1e-4f) {
            tx /= len
            ty /= len
        } else {
            tx = 1f
            ty = 0f
        }
        val nx = -ty
        val ny = tx
        val hw = ribbon.halfWidths[i]
        leftX[i] = ribbon.xs[i] + nx * hw
        leftY[i] = ribbon.ys[i] + ny * hw
        rightX[i] = ribbon.xs[i] - nx * hw
        rightY[i] = ribbon.ys[i] - ny * hw
    }

    path.moveTo(leftX[0], leftY[0])
    for (i in 1 until n) {
        path.lineTo(leftX[i], leftY[i])
    }
    for (i in n - 1 downTo 0) {
        path.lineTo(rightX[i], rightY[i])
    }
    path.close()

    // Round caps on start and end
    val rStart = ribbon.halfWidths[0]
    path.addOval(Rect(ribbon.xs[0] - rStart, ribbon.ys[0] - rStart, ribbon.xs[0] + rStart, ribbon.ys[0] + rStart))
    val rEnd = ribbon.halfWidths[n - 1]
    path.addOval(Rect(ribbon.xs[n - 1] - rEnd, ribbon.ys[n - 1] - rEnd, ribbon.xs[n - 1] + rEnd, ribbon.ys[n - 1] + rEnd))
    return path
}

private fun DrawScope.drawAiRedlineOverlay(
    critique: HamptonCritiqueResponse,
    opacity: Float,
    textMeasurer: TextMeasurer,
) {
    val alpha = opacity.coerceIn(0f, 1f)

    critique.plumbLineX?.let { px ->
        val x = px * PAPER_W
        drawLine(
            color = StudioColors.HamptonRed.copy(alpha = 0.55f * alpha),
            start = Offset(x, 40f),
            end = Offset(x, PAPER_H - 40f),
            strokeWidth = 2.5f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)),
        )
    }

    for (curve in critique.redlinePaths) {
        val c = parseHexColor(curve.colorHex, StudioColors.HamptonRed).copy(alpha = 0.90f * alpha)
        val path = Path().apply {
            moveTo(curve.p0.x * PAPER_W, curve.p0.y * PAPER_H)
            cubicTo(
                curve.p1.x * PAPER_W,
                curve.p1.y * PAPER_H,
                curve.p2.x * PAPER_W,
                curve.p2.y * PAPER_H,
                curve.p3.x * PAPER_W,
                curve.p3.y * PAPER_H,
            )
        }
        drawPath(
            path = path,
            color = c,
            style = Stroke(width = 4.5f, cap = StrokeCap.Round),
        )
        curve.label?.takeIf { it.isNotBlank() }?.let { lbl ->
            val mx = curve.p1.x * PAPER_W
            val my = curve.p1.y * PAPER_H
            drawText(
                textMeasurer = textMeasurer,
                text = lbl,
                topLeft = Offset(mx + 8f, my - 18f),
                style = TextStyle(color = c, fontSize = 14.sp, fontWeight = FontWeight.Bold),
            )
        }
    }

    for (pin in critique.landmarkPins) {
        val pos = Offset(pin.pos.x * PAPER_W, pin.pos.y * PAPER_H)
        val pinColor = StudioColors.HamptonRed.copy(alpha = alpha)
        drawCircle(color = pinColor, radius = 9f, center = pos, style = Stroke(width = 2.8f))
        drawCircle(color = pinColor, radius = 4f, center = pos)
        val text = if (pin.note.isNullOrBlank()) pin.label else "${pin.label}: ${pin.note}"
        drawText(
            textMeasurer = textMeasurer,
            text = text,
            topLeft = Offset(pos.x + 12f, pos.y - 10f),
            style = TextStyle(color = pinColor, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
        )
    }
}

private fun DrawScope.drawJointDepthRing(
    center: Offset,
    jointId: JointId,
    textMeasurer: TextMeasurer,
) {
    val ringRadius = 54f
    drawCircle(
        color = StudioColors.HamptonTerracotta.copy(alpha = 0.22f),
        radius = ringRadius,
        center = center,
        style = Stroke(width = 16f),
    )
    drawArc(
        color = StudioColors.HamptonTerracotta.copy(alpha = 0.88f),
        startAngle = -65f,
        sweepAngle = 130f,
        useCenter = false,
        topLeft = Offset(center.x - ringRadius, center.y - ringRadius),
        size = Size(ringRadius * 2f, ringRadius * 2f),
        style = Stroke(width = 6f, cap = StrokeCap.Round),
    )
    drawText(
        textMeasurer = textMeasurer,
        text = "${jointId.name}  ±Z",
        topLeft = Offset(center.x + ringRadius + 10f, center.y - 10f),
        style = TextStyle(
            color = StudioColors.HamptonTerracotta,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        ),
    )
}

private fun parseHexColor(hex: String, fallback: Color): Color {
    val clean = hex.trim().removePrefix("#")
    val parsed = clean.toLongOrNull(16) ?: return fallback
    return when (clean.length) {
        6 -> Color((0xFF000000L or parsed).toInt())
        8 -> Color(parsed.toInt())
        else -> fallback
    }
}

private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.awaitPointerScopeScroll(
    onScroll: (Float) -> Unit,
) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if (event.type == PointerEventType.Scroll) {
                val dy = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                if (dy != 0f) {
                    onScroll(dy)
                }
            }
        }
    }
}
