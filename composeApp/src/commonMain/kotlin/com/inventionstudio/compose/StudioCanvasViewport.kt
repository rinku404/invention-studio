package com.inventionstudio.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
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
import com.inventionstudio.canvas.BrushPreset
import com.inventionstudio.canvas.MutableStrokeBuffer
import com.inventionstudio.canvas.PackedRibbonBuffer
import com.inventionstudio.canvas.StrokeSmoother
import com.inventionstudio.canvas.ThreeSurfacePoolPlan
import com.inventionstudio.canvas.VectorStroke
import com.inventionstudio.rig3d.DEG_TO_RAD
import com.inventionstudio.rig3d.JointId
import com.inventionstudio.rig3d.OrbitCamera
import com.inventionstudio.rig3d.ProjectedRigScene
import com.inventionstudio.rig3d.RAD_TO_DEG
import com.inventionstudio.rig3d.Vec2
import com.inventionstudio.rig3d.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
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
    PAN_CAMERA,
    PAN_LAYER,
    ROTATE_LAYER,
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

    val toolMode = controller.toolMode
    val stylusOnly = controller.stylusOnlyMode
    val selectedJoint = controller.selectedJoint
    val activeCharLayer = controller.targetCharacterLayer()
    val resolvedLayers = LayerTreeOps.flattenVisibleForRender(controller.layerTree)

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
                .pointerInput(controller, toolMode, stylusOnly, viewportSize, controller.activeItemId) {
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
                                    when (toolMode) {
                                        StudioToolMode.ORBIT -> controller.zoomWholeScene(factor)
                                        StudioToolMode.TRANSFORM -> controller.scaleActiveLayer(factor)
                                        else -> userZoom = (userZoom * factor).coerceIn(0.45f, 4.5f)
                                    }
                                    changes.forEach { it.consume() }
                                }
                                if (pressed.isEmpty()) break
                                continue
                            }

                            if (pressed.size >= 2) {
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
                                    val zoomRatio = (span / ps).coerceIn(0.5f, 2.0f)
                                    var angleDelta = angle - pa
                                    while (angleDelta > 180f) angleDelta -= 360f
                                    while (angleDelta < -180f) angleDelta += 360f

                                    val invTotalScale = 1f / (fitScale * userZoom).coerceAtLeast(0.15f)
                                    when (toolMode) {
                                        StudioToolMode.ORBIT -> {
                                            controller.panWholeScene(
                                                deltaCanvasX = panDelta.x * invTotalScale,
                                                deltaCanvasY = panDelta.y * invTotalScale,
                                                canvasW = PAPER_W,
                                                canvasH = PAPER_H,
                                            )
                                            controller.zoomWholeScene(zoomRatio)
                                        }
                                        StudioToolMode.TRANSFORM -> {
                                            controller.panActiveLayer(
                                                deltaCanvasX = panDelta.x * invTotalScale,
                                                deltaCanvasY = panDelta.y * invTotalScale,
                                                canvasW = PAPER_W,
                                                canvasH = PAPER_H,
                                            )
                                            controller.scaleActiveLayer(zoomRatio)
                                        }
                                        else -> {
                                            userPan += panDelta
                                            userZoom = (userZoom * zoomRatio).coerceIn(0.45f, 4.5f)
                                            userRotationDeg = (userRotationDeg + angleDelta) % 360f
                                        }
                                    }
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
                            val isFingerTouch = change.type == PointerType.Touch
                            val allowSingleFingerInMode = toolMode == StudioToolMode.ORBIT || toolMode == StudioToolMode.TRANSFORM
                            if (stylusOnly && !isStylusOrEraser && !allowSingleFingerInMode) {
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
                                    toolMode == StudioToolMode.ORBIT -> {
                                        // Fingers move/pan camera; S-Pen (or mouse) rotates camera!
                                        if (isFingerTouch) ActiveDragMode.PAN_CAMERA else ActiveDragMode.ORBIT_CAMERA
                                    }

                                    toolMode == StudioToolMode.TRANSFORM -> {
                                        controller.pushUndoCheckpointForRigDrag()
                                        // Fingers move/scale layer; S-Pen (or mouse) rotates layer!
                                        if (isFingerTouch) ActiveDragMode.PAN_LAYER else ActiveDragMode.ROTATE_LAYER
                                    }

                                    toolMode == StudioToolMode.ADJUST -> {
                                        val charLayer = controller.targetCharacterLayer()
                                        val scene = charLayer?.let { controller.scenesByCharId[it.id] }
                                        if (scene == null || charLayer == null) {
                                            ActiveDragMode.NONE
                                        } else {
                                            controller.pushUndoCheckpointForRigDrag()
                                            val unscaledCanvasPos = unscaleAroundCharacterPivot(canvasPos, scene, charLayer.scale)
                                            when (
                                                val hit = findHitJoint(
                                                    scene = scene,
                                                    canvasPos = unscaledCanvasPos,
                                                    selectedJoint = controller.selectedJoint,
                                                    transform = currentTransform,
                                                )
                                            ) {
                                                is HitResult.DepthRing -> ActiveDragMode.ADJUST_JOINT_DEPTH
                                                is HitResult.Joint -> {
                                                    controller.selectJoint(hit.jointId)
                                                    ActiveDragMode.DRAG_JOINT
                                                }
                                                HitResult.None -> {
                                                    controller.selectJoint(null)
                                                    ActiveDragMode.ORBIT_CAMERA
                                                }
                                            }
                                        }
                                    }

                                    change.type == PointerType.Eraser || toolMode == StudioToolMode.ERASER -> {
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

                            when (dragMode) {
                                ActiveDragMode.ORBIT_CAMERA -> {
                                    val delta = change.position - lastScreenPos
                                    lastScreenPos = change.position
                                    controller.orbitActiveCharacterCamera(
                                        deltaYawDeg = -delta.x * 0.28f,
                                        deltaPitchDeg = delta.y * 0.24f,
                                    )
                                    change.consume()
                                }

                                ActiveDragMode.PAN_CAMERA -> {
                                    val delta = change.position - lastScreenPos
                                    lastScreenPos = change.position
                                    val invTotalScale = 1f / currentTransform.totalScale.coerceAtLeast(0.15f)
                                    controller.panWholeScene(
                                        deltaCanvasX = delta.x * invTotalScale,
                                        deltaCanvasY = delta.y * invTotalScale,
                                        canvasW = PAPER_W,
                                        canvasH = PAPER_H,
                                    )
                                    change.consume()
                                }

                                ActiveDragMode.PAN_LAYER -> {
                                    val delta = change.position - lastScreenPos
                                    lastScreenPos = change.position
                                    val invTotalScale = 1f / currentTransform.totalScale.coerceAtLeast(0.15f)
                                    controller.panActiveLayer(
                                        deltaCanvasX = delta.x * invTotalScale,
                                        deltaCanvasY = delta.y * invTotalScale,
                                        canvasW = PAPER_W,
                                        canvasH = PAPER_H,
                                    )
                                    change.consume()
                                }

                                ActiveDragMode.ROTATE_LAYER -> {
                                    val delta = change.position - lastScreenPos
                                    lastScreenPos = change.position
                                    controller.rotateActiveLayer(
                                        deltaXDeg = delta.x * 0.35f,
                                        deltaYDeg = delta.y * 0.28f,
                                    )
                                    change.consume()
                                }

                                ActiveDragMode.DRAG_JOINT -> {
                                    val canvasPos = currentTransform.screenToCanvas(change.position)
                                    val charLayer = controller.targetCharacterLayer()
                                    val scene = charLayer?.let { controller.scenesByCharId[it.id] }
                                    val mapped = if (charLayer != null && scene != null) {
                                        unscaleAroundCharacterPivot(canvasPos, scene, charLayer.scale)
                                    } else {
                                        canvasPos
                                    }
                                    controller.dragSelectedJoint(currentTransform.canvasToNormalized(mapped), PAPER_ASPECT)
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
                // Archival paper sheet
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

                // Infinite 3D Perspective Floor Grid (y = 0) clipped cleanly inside the archival paper
                if (controller.showFloorGrid) {
                    val orbitCam = controller.effectiveViewportCamera().toOrbitCamera(PAPER_ASPECT)
                    withTransform({
                        clipRect(left = 0f, top = 0f, right = PAPER_W, bottom = PAPER_H)
                    }) {
                        drawInfiniteFloorGrid(orbitCam)
                    }
                }

                // Render every visible layer in exact ibisPaint bottom-to-top tree order!
                val activeSketchId = controller.targetSketchLayer()?.id
                for (resolved in resolvedLayers) {
                    val alpha = resolved.effectiveOpacity
                    if (alpha <= 0.01f) continue

                    when (val item = resolved.item) {
                        is Character3DLayerItem -> {
                            val scene = controller.scenesByCharId[item.id] ?: continue
                            val isInteractiveTarget = toolMode == StudioToolMode.ADJUST && item.id == activeCharLayer?.id
                            val renderAlpha = if (isInteractiveTarget) alpha.coerceAtLeast(0.75f) else alpha
                            val pivot = characterPivot(scene)

                            withTransform({
                                if (kotlin.math.abs(item.scale - 1f) > 1e-3f) {
                                    scale(scaleX = item.scale, scaleY = item.scale, pivot = pivot)
                                }
                            }) {
                                drawWireframeRig(
                                    scene = scene,
                                    alpha = renderAlpha,
                                    selectedJoint = if (isInteractiveTarget) selectedJoint else null,
                                    showHandles = isInteractiveTarget,
                                )
                                if (item.showBaseForms) {
                                    drawBaseForms(scene = scene, alpha = renderAlpha * 0.85f)
                                }
                                if (isInteractiveTarget && selectedJoint != null) {
                                    val handle = scene.jointHandles.firstOrNull { it.jointId == selectedJoint }
                                    if (handle != null) {
                                        drawJointDepthRing(
                                            center = Offset(handle.pos.x * PAPER_W, handle.pos.y * PAPER_H),
                                            jointId = selectedJoint,
                                            textMeasurer = textMeasurer,
                                        )
                                    }
                                }
                            }
                        }

                        is SketchLayerItem -> {
                            val t = item.transform
                            withTransform({
                                if (!t.isIdentity) {
                                    translate(left = PAPER_W * 0.5f + t.offsetX, top = PAPER_H * 0.5f + t.offsetY)
                                    rotate(degrees = t.rotationDeg, pivot = Offset.Zero)
                                    scale(scaleX = t.scale, scaleY = t.scale, pivot = Offset.Zero)
                                    translate(left = -PAPER_W * 0.5f, top = -PAPER_H * 0.5f)
                                }
                            }) {
                                drawSketchStrokes(
                                    strokes = item.strokes,
                                    layerAlpha = alpha,
                                    cache = cachedRibbons,
                                    ribbonBuffer = staticRibbonBuffer,
                                )
                            }
                            if (item.id == activeSketchId && liveStrokeBuffer.size > 0) {
                                drawLiveStrokeBuffer(
                                    buffer = liveStrokeBuffer,
                                    brush = BrushPreset.COL_ERASE_BLUE,
                                    color = StudioColors.ColEraseBlue,
                                    ribbonBuffer = liveRibbonBuffer,
                                )
                            }
                        }

                        is LayerFolderItem -> Unit
                    }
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
            }
        }

        // Reset View pill when panned/zoomed/rotated
        val isTransformed = kotlin.math.abs(userZoom - 1f) > 0.03f ||
            userPan.getDistance() > 8f ||
            kotlin.math.abs(userRotationDeg) > 1f
        if (isTransformed) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(14.dp)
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

private fun characterPivot(scene: ProjectedRigScene): Offset {
    val pelvis = scene.jointHandles.firstOrNull { it.jointId == JointId.PELVIS_ROOT }?.pos
    return if (pelvis != null) {
        Offset(pelvis.x * PAPER_W, pelvis.y * PAPER_H)
    } else {
        Offset(PAPER_W * 0.5f, PAPER_H * 0.5f)
    }
}

private fun unscaleAroundCharacterPivot(canvasPos: Offset, scene: ProjectedRigScene, scale: Float): Offset {
    if (kotlin.math.abs(scale - 1f) < 1e-3f) return canvasPos
    val pivot = characterPivot(scene)
    val inv = 1f / scale.coerceAtLeast(0.2f)
    return Offset(
        x = (canvasPos.x - pivot.x) * inv + pivot.x,
        y = (canvasPos.y - pivot.y) * inv + pivot.y,
    )
}

private fun findHitJoint(
    scene: ProjectedRigScene,
    canvasPos: Offset,
    selectedJoint: JointId?,
    transform: ViewportTransform,
): HitResult {
    val scaleInv = 1f / transform.totalScale.coerceAtLeast(0.15f)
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

    val hitRadius = 40f * scaleInv.coerceIn(0.6f, 2.2f)
    var bestJoint: JointId? = null
    var bestDist = hitRadius
    for (handle in scene.jointHandles) {
        val d = hypot(canvasPos.x - handle.pos.x * PAPER_W, canvasPos.y - handle.pos.y * PAPER_H)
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

private fun DrawScope.drawInfiniteFloorGrid(cam: OrbitCamera) {
    val gridRadius = 26
    val subSteps = 6
    val centerX = floor(cam.target.x).toInt()
    val centerZ = floor(cam.target.z).toInt()
    val maxDist = gridRadius.toFloat()

    // Subtle 3D horizon line matching camera eye level
    val horizonY = cam.horizonScreenY() * PAPER_H
    if (horizonY in -20f..(PAPER_H + 20f)) {
        drawLine(
            color = Color(0xFF64748B).copy(alpha = 0.28f),
            start = Offset(0f, horizonY),
            end = Offset(PAPER_W, horizonY),
            strokeWidth = 1.8f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)),
        )
    }

    fun drawSegmentedGridLine(
        x0: Float,
        z0: Float,
        x1: Float,
        z1: Float,
        baseColor: Color,
        baseAlpha: Float,
        strokeWidth: Float,
    ) {
        val invSteps = 1f / subSteps
        for (s in 0 until subSteps) {
            val t0 = s * invSteps
            val t1 = (s + 1) * invSteps
            val ax = x0 + (x1 - x0) * t0
            val az = z0 + (z1 - z0) * t0
            val bx = x0 + (x1 - x0) * t1
            val bz = z0 + (z1 - z0) * t1

            val midX = (ax + bx) * 0.5f - cam.target.x
            val midZ = (az + bz) * 0.5f - cam.target.z
            val radial = hypot(midX, midZ)
            val fade = (1f - (radial / maxDist)).coerceIn(0f, 1f)
            val alpha = baseAlpha * fade * fade
            if (alpha < 0.015f) continue

            val projected = cam.projectClippedSegment(Vec3(ax, 0f, az), Vec3(bx, 0f, bz)) ?: continue
            val (pA, pB) = projected
            drawLine(
                color = baseColor.copy(alpha = alpha),
                start = Offset(pA.x * PAPER_W, pA.y * PAPER_H),
                end = Offset(pB.x * PAPER_W, pB.y * PAPER_H),
                strokeWidth = strokeWidth,
            )
        }
    }

    val minX = (centerX - gridRadius).toFloat()
    val maxX = (centerX + gridRadius).toFloat()
    val minZ = (centerZ - gridRadius).toFloat()
    val maxZ = (centerZ + gridRadius).toFloat()

    // Lines parallel to X axis (constant Z)
    for (zi in (centerZ - gridRadius)..(centerZ + gridRadius)) {
        val z = zi.toFloat()
        val isOriginAxis = zi == 0
        val isMajor = zi % 5 == 0
        val color = when {
            isOriginAxis -> StudioColors.HamptonRed
            isMajor -> Color(0xFF475569)
            else -> Color(0xFF64748B)
        }
        val alpha = when {
            isOriginAxis -> 0.55f
            isMajor -> 0.36f
            else -> 0.20f
        }
        val width = when {
            isOriginAxis -> 2.6f
            isMajor -> 2.0f
            else -> 1.25f
        }
        drawSegmentedGridLine(minX, z, maxX, z, color, alpha, width)
    }

    // Lines parallel to Z axis (constant X)
    for (xi in (centerX - gridRadius)..(centerX + gridRadius)) {
        val x = xi.toFloat()
        val isOriginAxis = xi == 0
        val isMajor = xi % 5 == 0
        val color = when {
            isOriginAxis -> StudioColors.ColEraseBlue
            isMajor -> Color(0xFF475569)
            else -> Color(0xFF64748B)
        }
        val alpha = when {
            isOriginAxis -> 0.55f
            isMajor -> 0.36f
            else -> 0.20f
        }
        val width = when {
            isOriginAxis -> 2.6f
            isMajor -> 2.0f
            else -> 1.25f
        }
        drawSegmentedGridLine(x, minZ, x, maxZ, color, alpha, width)
    }
}

private fun DrawScope.drawWireframeRig(
    scene: ProjectedRigScene,
    alpha: Float,
    selectedJoint: JointId?,
    showHandles: Boolean,
) {
    for (bone in scene.bones) {
        val avgDepth = ((bone.depthStart + bone.depthEnd) * 0.5f).coerceIn(3f, 25f)
        val depthMod = (11.5f / avgDepth).coerceIn(0.6f, 1.8f)
        val baseW = if (bone.boneId.isStructuralOffset) 2.2f else 4.2f
        val lineAlpha = (if (bone.boneId.isStructuralOffset) 0.45f else 0.85f) * alpha
        drawLine(
            color = StudioColors.ColEraseBlue.copy(alpha = lineAlpha),
            start = Offset(bone.start.x * PAPER_W, bone.start.y * PAPER_H),
            end = Offset(bone.end.x * PAPER_W, bone.end.y * PAPER_H),
            strokeWidth = baseW * depthMod,
            cap = StrokeCap.Round,
        )
    }

    if (showHandles) {
        for (handle in scene.jointHandles) {
            val center = Offset(handle.pos.x * PAPER_W, handle.pos.y * PAPER_H)
            val isSelected = handle.jointId == selectedJoint
            val radius = if (isSelected) 13f else 8f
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
    }
}

private fun DrawScope.drawBaseForms(
    scene: ProjectedRigScene,
    alpha: Float,
) {
    val frontColor = StudioColors.HamptonViolet.copy(alpha = 0.80f * alpha)
    val backColor = StudioColors.HamptonViolet.copy(alpha = 0.28f * alpha)
    val backDash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
    val crossDash = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))

    for (edge in scene.formEdges) {
        drawLine(
            color = if (edge.isBackFace) backColor else frontColor,
            start = Offset(edge.start.x * PAPER_W, edge.start.y * PAPER_H),
            end = Offset(edge.end.x * PAPER_W, edge.end.y * PAPER_H),
            strokeWidth = if (edge.isBackFace) 2.0f else 3.0f,
            cap = StrokeCap.Round,
            pathEffect = if (edge.isBackFace) backDash else null,
        )
    }

    for (ellipse in scene.ellipses) {
        val cx = ellipse.center.x * PAPER_W
        val cy = ellipse.center.y * PAPER_H
        val rx = (ellipse.radiusX * PAPER_W).coerceAtLeast(1.5f)
        val ry = (ellipse.radiusY * PAPER_H).coerceAtLeast(1.5f)
        val strokeColor = when {
            ellipse.isHorizonAligned -> StudioColors.HamptonTerracotta.copy(alpha = 0.72f * alpha)
            ellipse.isCrossContour -> StudioColors.HamptonViolet.copy(alpha = 0.52f * alpha)
            else -> frontColor
        }
        withTransform({
            rotate(degrees = ellipse.rotationDeg, pivot = Offset(cx, cy))
        }) {
            drawOval(
                color = strokeColor,
                topLeft = Offset(cx - rx, cy - ry),
                size = Size(rx * 2f, ry * 2f),
                style = Stroke(
                    width = if (ellipse.isCrossContour) 2.0f else 2.8f,
                    pathEffect = if (ellipse.isCrossContour && !ellipse.isHorizonAligned) crossDash else null,
                ),
            )
        }
    }
}

private fun DrawScope.drawSketchStrokes(
    strokes: List<VectorStroke>,
    layerAlpha: Float,
    cache: MutableMap<String, Path>,
    ribbonBuffer: PackedRibbonBuffer,
) {
    for (stroke in strokes) {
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

private fun DrawScope.drawLiveStrokeBuffer(
    buffer: MutableStrokeBuffer,
    brush: BrushPreset,
    color: Color,
    ribbonBuffer: PackedRibbonBuffer,
) {
    val count = buffer.size
    if (count <= 0) return
    StrokeSmoother.smoothInto(
        xs = buffer.xs,
        ys = buffer.ys,
        pressures = buffer.pressures,
        pointCount = count,
        baseWidthPx = brush.baseWidthPx,
        pressureSensitivity = brush.pressureSensitivity,
        subdivisionsPerSegment = 4,
        out = ribbonBuffer,
    )
    drawPath(
        path = buildRibbonPath(ribbonBuffer),
        color = color.copy(alpha = brush.opacity),
    )
}

private fun buildRibbonPath(ribbon: PackedRibbonBuffer): Path {
    val n = ribbon.count
    val path = Path()
    if (n <= 0) return path
    if (n == 1) {
        val x = ribbon.xs[0]
        val y = ribbon.ys[0]
        val r = ribbon.halfWidths[0].coerceAtLeast(1f)
        path.addOval(androidx.compose.ui.geometry.Rect(x - r, y - r, x + r, y + r))
        return path
    }

    val leftX = FloatArray(n)
    val leftY = FloatArray(n)
    val rightX = FloatArray(n)
    val rightY = FloatArray(n)
    for (i in 0 until n) {
        val prev = (i - 1).coerceAtLeast(0)
        val next = (i + 1).coerceAtMost(n - 1)
        val dx = ribbon.xs[next] - ribbon.xs[prev]
        val dy = ribbon.ys[next] - ribbon.ys[prev]
        val len = hypot(dx, dy).coerceAtLeast(1e-4f)
        val nx = -dy / len
        val ny = dx / len
        val hw = ribbon.halfWidths[i].coerceAtLeast(0.6f)
        leftX[i] = ribbon.xs[i] + nx * hw
        leftY[i] = ribbon.ys[i] + ny * hw
        rightX[i] = ribbon.xs[i] - nx * hw
        rightY[i] = ribbon.ys[i] - ny * hw
    }

    path.moveTo(leftX[0], leftY[0])
    for (i in 1 until n) path.lineTo(leftX[i], leftY[i])
    for (i in n - 1 downTo 0) path.lineTo(rightX[i], rightY[i])
    path.close()
    return path
}

private fun DrawScope.drawJointDepthRing(
    center: Offset,
    jointId: JointId,
    textMeasurer: TextMeasurer,
) {
    val ringRadius = 54f
    drawCircle(
        color = StudioColors.HamptonTerracotta.copy(alpha = 0.22f),
        radius = ringRadius + 10f,
        center = center,
        style = Stroke(width = 16f),
    )
    drawCircle(
        color = StudioColors.HamptonTerracotta.copy(alpha = 0.9f),
        radius = ringRadius,
        center = center,
        style = Stroke(width = 3.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 8f))),
    )
    drawText(
        textMeasurer = textMeasurer,
        text = "${jointId.name.replace('_', ' ')} ±Z",
        topLeft = Offset(center.x - 48f, center.y - ringRadius - 28f),
        style = TextStyle(
            color = StudioColors.HamptonTerracotta,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        ),
    )
}
