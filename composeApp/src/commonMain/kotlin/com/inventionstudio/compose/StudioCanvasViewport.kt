package com.inventionstudio.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.input.pointer.PointerEventPass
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
import androidx.compose.ui.unit.sp
import com.inventionstudio.canvas.BrushPreset
import com.inventionstudio.canvas.MutableStrokeBuffer
import com.inventionstudio.canvas.PackedRibbonBuffer
import com.inventionstudio.canvas.StrokeSmoother
import com.inventionstudio.canvas.ThreeSurfacePoolPlan
import com.inventionstudio.canvas.VectorStroke
import com.inventionstudio.rig3d.CustomFormKinematics
import com.inventionstudio.rig3d.CustomFormNode
import com.inventionstudio.rig3d.EulerAngles
import com.inventionstudio.rig3d.JointId
import com.inventionstudio.rig3d.JointWorldFrame
import com.inventionstudio.rig3d.OrbitCamera
import com.inventionstudio.rig3d.ProjectedRigScene
import com.inventionstudio.rig3d.Vec2
import com.inventionstudio.rig3d.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

private const val PAPER_W = ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH.toFloat()
private const val PAPER_H = ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT.toFloat()
private const val PAPER_ASPECT = PAPER_W / PAPER_H

private enum class CanvasDragAction {
    NONE,
    FINGER_ORBIT_VIEW,
    DRAW_2D_STROKE,
    DRAW_PLANE_STROKE,
    ERASE_2D,
    ERASE_PLANE,
    DRAG_IK_JOINT,
    ADJUST_IK_DEPTH,
    DRAG_GIZMO,
    ASSET_SCULPT_HANDLE,
    ASSET_MOVE_PIVOT,
    ASSET_MOVE_NODE,
    ASSET_ROTATE_NODE,
    ASSET_BEND_NODE,
    ASSET_MOVE_FORM,
    ASSET_ROTATE_FORM,
}

private data class AssetFormHitTarget(
    val nodeId: String,
    val centerCanvas: Offset,
    val segments: List<Pair<Offset, Offset>>,
    val minX: Float,
    val maxX: Float,
    val minY: Float,
    val maxY: Float,
)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun StudioCanvasViewport(
    controller: StudioController,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    var viewportSize by remember { mutableStateOf(IntSize(2000, 1200)) }

    val liveStrokeBuffer = remember { MutableStrokeBuffer(256) }
    val liveRibbonBuffer = remember { PackedRibbonBuffer(512) }
    val staticRibbonBuffer = remember { PackedRibbonBuffer(512) }
    val cachedRibbons = remember { HashMap<String, Path>(256) }
    val livePlaneUs = remember { ArrayList<Float>(128) }
    val livePlaneVs = remember { ArrayList<Float>(128) }
    val livePlanePs = remember { ArrayList<Float>(128) }
    val frameHitTargets = remember { ArrayList<CanvasGizmoHitTarget>(32) }
    val assetJointHits = remember { ArrayList<CanvasGizmoHitTarget>(32) }
    val assetFormHits = remember { ArrayList<AssetFormHitTarget>(32) }
    val pickableBodyJointHits = remember { ArrayList<CanvasGizmoHitTarget>(32) }

    var liveTick by remember { mutableIntStateOf(0) }
    var eraserCursorCanvas by remember { mutableStateOf<Offset?>(null) }
    var lastSingleFingerTapMs by remember { mutableStateOf(0L) }
    var lastSingleFingerTapPos by remember { mutableStateOf(Offset.Zero) }
    var lastTwoFingerTapMs by remember { mutableStateOf(0L) }
    var twoFingerTapCount by remember { mutableIntStateOf(0) }
    var twoFingerUndo1 by remember { mutableStateOf(false) }
    var twoFingerUndo2 by remember { mutableStateOf(false) }

    val fitScale = remember(viewportSize) {
        val w = viewportSize.width.toFloat().coerceAtLeast(100f)
        val h = viewportSize.height.toFloat().coerceAtLeast(100f)
        min(w / PAPER_W, h / PAPER_H) * 0.96f
    }

    fun screenToCanvas(screen: Offset): Offset {
        val vw = viewportSize.width.toFloat().coerceAtLeast(100f)
        val vh = viewportSize.height.toFloat().coerceAtLeast(100f)
        val inv = 1f / fitScale.coerceAtLeast(0.15f)
        return Offset(
            x = (screen.x - vw * 0.5f) * inv + PAPER_W * 0.5f,
            y = (screen.y - vh * 0.5f) * inv + PAPER_H * 0.5f,
        )
    }

    fun canvasToNorm(c: Offset): Vec2 = Vec2(
        x = (c.x / PAPER_W).coerceIn(-0.5f, 1.5f),
        y = (c.y / PAPER_H).coerceIn(-0.5f, 1.5f),
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioColors.StudioBg)
            .onSizeChanged { newSize ->
                viewportSize = newSize
                controller.viewportSizePx = Size(newSize.width.toFloat(), newSize.height.toFloat())
                controller.updateViewportAspect(PAPER_ASPECT)
            },
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(controller) {
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val nonTouch = ev.changes.firstOrNull { it.type != PointerType.Touch }
                            if (nonTouch != null) {
                                controller.lastStylusScreenPos = nonTouch.position
                            }
                        }
                    }
                }
                .pointerInput(
                    controller,
                    controller.screenMode,
                    controller.sceneTool,
                    controller.assetTool,
                    controller.activeItemId,
                    controller.pickingJointForSketchId,
                    controller.stylusOnlyMode,
                    viewportSize,
                ) {
                    awaitEachGesture {
                        var action = CanvasDragAction.NONE
                        var activePointerId: Long? = null
                        var lastScreenPos = Offset.Zero
                        var activeSculptHandle: SculptHandleKind? = null
                        var activeSculptDir2D = Offset(1f, 0f)
                        var activeAssetAxis: TransformAxis? = null
                        var activeAssetNodeId: String? = null
                        var activePlaneSketchId: String? = null

                        var prevCentroid: Offset? = null
                        var prevSpan: Float? = null

                        // Multi-finger quick-tap & 1-finger double-tap detector (zero conflict with drags!)
                        var touchOnlyGesture = true
                        var maxTouchFingers = 0
                        var gestureStartMs = 0L
                        var maxTouchDriftPx = 0f
                        val touchStartPositions = HashMap<Long, Offset>(6)
                        var lastSingleTouchPos = Offset.Zero

                        while (true) {
                            val event = awaitPointerEvent()
                            val changes = event.changes
                            val pressed = changes.filter { it.pressed }

                            if (gestureStartMs == 0L && pressed.isNotEmpty()) {
                                gestureStartMs = pressed.first().uptimeMillis
                            }
                            for (p in pressed) {
                                if (p.type != PointerType.Touch) {
                                    touchOnlyGesture = false
                                } else {
                                    val startP = touchStartPositions.getOrPut(p.id.value) { p.position }
                                    val drift = hypot(p.position.x - startP.x, p.position.y - startP.y)
                                    if (drift > maxTouchDriftPx) maxTouchDriftPx = drift
                                    lastSingleTouchPos = p.position
                                }
                            }
                            val touchCount = pressed.count { it.type == PointerType.Touch }
                            if (touchCount > maxTouchFingers) maxTouchFingers = touchCount

                            // Mouse wheel always zooms the single clean view!
                            if (event.type == PointerEventType.Scroll) {
                                val sy = changes.firstOrNull()?.scrollDelta?.y ?: 0f
                                if (sy != 0f) {
                                    controller.zoomActiveView(if (sy < 0f) 1.12f else 0.89f)
                                    changes.forEach { it.consume() }
                                }
                                if (pressed.isEmpty()) break
                                continue
                            }

                            // 2-FINGER GESTURES: Parallel Slide = Pan View · Pinch = Zoom View (ONLY View!)
                            if (pressed.size >= 2) {
                                if (action == CanvasDragAction.DRAW_2D_STROKE) {
                                    liveStrokeBuffer.clear()
                                    liveTick++
                                }
                                if (action == CanvasDragAction.DRAW_PLANE_STROKE) {
                                    livePlaneUs.clear(); livePlaneVs.clear(); livePlanePs.clear()
                                    liveTick++
                                }
                                action = CanvasDragAction.NONE
                                activePointerId = null
                                eraserCursorCanvas = null

                                val p0 = pressed[0].position
                                val p1 = pressed[1].position
                                val centroid = (p0 + p1) * 0.5f
                                val span = hypot(p1.x - p0.x, p1.y - p0.y).coerceAtLeast(10f)

                                val pc = prevCentroid
                                val ps = prevSpan
                                if (pc != null && ps != null) {
                                    val panDelta = centroid - pc
                                    val zoomRatio = (span / ps).coerceIn(0.5f, 2.0f)
                                    val invScale = 1f / fitScale.coerceAtLeast(0.15f)
                                    controller.panActiveView(panDelta.x * invScale, panDelta.y * invScale, PAPER_W, PAPER_H)
                                    controller.zoomActiveView(zoomRatio)
                                }
                                prevCentroid = centroid
                                prevSpan = span
                                pressed.forEach { it.consume() }
                                continue
                            } else {
                                prevCentroid = null
                                prevSpan = null
                            }

                            if (pressed.isEmpty()) {
                                if (action == CanvasDragAction.DRAW_2D_STROKE && liveStrokeBuffer.size > 0) {
                                    controller.addCompletedStroke(liveStrokeBuffer)
                                    liveStrokeBuffer.clear()
                                    liveTick++
                                }
                                if (action == CanvasDragAction.DRAW_PLANE_STROKE && livePlaneUs.isNotEmpty() && activePlaneSketchId != null) {
                                    controller.addPlaneStrokeUV(
                                        sketchId = activePlaneSketchId,
                                        us = livePlaneUs.toFloatArray(),
                                        vs = livePlaneVs.toFloatArray(),
                                        pressures = livePlanePs.toFloatArray(),
                                    )
                                    livePlaneUs.clear(); livePlaneVs.clear(); livePlanePs.clear()
                                    liveTick++
                                }

                                // Fire clean multi-finger quick taps (max 3 fingers!) & 1-finger double-tap Radial Pie Menu
                                val endMs = changes.firstOrNull()?.uptimeMillis ?: gestureStartMs
                                val durationMs = endMs - gestureStartMs
                                if (touchOnlyGesture && maxTouchFingers in 1..3 && durationMs in 0L..320L && maxTouchDriftPx < 24f) {
                                    when (maxTouchFingers) {
                                        2 -> {
                                            val dt = endMs - lastTwoFingerTapMs
                                            if (dt in 1L..400L && twoFingerTapCount >= 1) {
                                                twoFingerTapCount++
                                            } else {
                                                twoFingerTapCount = 1
                                                twoFingerUndo1 = false
                                                twoFingerUndo2 = false
                                            }
                                            lastTwoFingerTapMs = endMs
                                            when (twoFingerTapCount) {
                                                1 -> twoFingerUndo1 = controller.undo()
                                                2 -> twoFingerUndo2 = controller.undo()
                                                else -> {
                                                    // 2-finger triple-tap -> Zen Fullscreen (silently roll back optimistic undos)
                                                    if (twoFingerUndo2) controller.redo(silent = true)
                                                    if (twoFingerUndo1) controller.redo(silent = true)
                                                    twoFingerTapCount = 0
                                                    lastTwoFingerTapMs = 0L
                                                    twoFingerUndo1 = false
                                                    twoFingerUndo2 = false
                                                    controller.toggleZenFullscreen()
                                                }
                                            }
                                        }
                                        3 -> {
                                            twoFingerTapCount = 0
                                            lastTwoFingerTapMs = 0L
                                            controller.redo()
                                        }
                                        1 -> {
                                            twoFingerTapCount = 0
                                            lastTwoFingerTapMs = 0L
                                            val dt = endMs - lastSingleFingerTapMs
                                            val dist = hypot(
                                                lastSingleTouchPos.x - lastSingleFingerTapPos.x,
                                                lastSingleTouchPos.y - lastSingleFingerTapPos.y,
                                            )
                                            if (dt in 1L..320L && dist < 64f) {
                                                lastSingleFingerTapMs = 0L
                                                controller.openPieMenuAt(lastSingleTouchPos)
                                            } else {
                                                lastSingleFingerTapMs = endMs
                                                lastSingleFingerTapPos = lastSingleTouchPos
                                            }
                                        }
                                    }
                                }

                                eraserCursorCanvas = null
                                break
                            }

                            val change = if (activePointerId != null) {
                                pressed.firstOrNull { it.id.value == activePointerId } ?: pressed.first()
                            } else pressed.first()

                            val isTouchFinger = change.type == PointerType.Touch
                            val isStylusOrDesktopMouse = !isTouchFinger

                            // STRICT FINGER vs S-PEN SEPARATION:
                            // When stylusOnlyMode is ON, 1-finger touch ALWAYS rotates My View (never alters transforms/draws)!
                            if (action == CanvasDragAction.NONE) {
                                activePointerId = change.id.value
                                lastScreenPos = change.position
                                val canvasPos = screenToCanvas(change.position)

                                if (controller.stylusOnlyMode && isTouchFinger) {
                                    action = CanvasDragAction.FINGER_ORBIT_VIEW
                                    change.consume()
                                    continue
                                }

                                // S-Pen (or Desktop Mouse) interaction routing:
                                if (controller.screenMode == EditorScreenMode.ASSET_EDITOR) {
                                    action = beginAssetEditorDrag(
                                        controller = controller,
                                        canvasPos = canvasPos,
                                        sculptTargets = frameHitTargets,
                                        jointTargets = assetJointHits,
                                        formTargets = assetFormHits,
                                        onPickedSculpt = { kind, dir ->
                                            activeSculptHandle = kind
                                            activeSculptDir2D = dir
                                        },
                                        onPickedAxis = { activeAssetAxis = it },
                                        onPickedNode = { activeAssetNodeId = it },
                                    )
                                    change.consume()
                                    continue
                                }

                                // SCENE STUDIO S-Pen routing:
                                // 1. 🎯 Pick Part on Body mode!
                                val pickSketchId = controller.pickingJointForSketchId
                                if (pickSketchId != null) {
                                    val hit = pickableBodyJointHits.minByOrNull {
                                        hypot(canvasPos.x - it.canvasPos.x, canvasPos.y - it.canvasPos.y)
                                    }
                                    if (hit != null && hit.jointId != null && hypot(canvasPos.x - hit.canvasPos.x, canvasPos.y - hit.canvasPos.y) <= hit.hitRadiusPx * 1.35f) {
                                        controller.assignSketchAnchorJoint(pickSketchId, hit.jointId)
                                    }
                                    change.consume()
                                    break
                                }

                                val tool = controller.sceneTool
                                val actItem = controller.activeItem()

                                action = when {
                                    tool == SceneToolMode.NONE -> {
                                        if (isStylusOrDesktopMouse) CanvasDragAction.FINGER_ORBIT_VIEW else CanvasDragAction.NONE
                                    }

                                    tool == SceneToolMode.MOVE || tool == SceneToolMode.ROTATE || tool == SceneToolMode.SCALE -> {
                                        controller.pushUndoCheckpoint()
                                        val hit = frameHitTargets.firstOrNull {
                                            hypot(canvasPos.x - it.canvasPos.x, canvasPos.y - it.canvasPos.y) <= it.hitRadiusPx * 1.35f
                                        }
                                        if (hit?.axis != null) {
                                            controller.activeTransformAxis = hit.axis
                                        }
                                        CanvasDragAction.DRAG_GIZMO
                                    }

                                    tool == SceneToolMode.ADJUST -> {
                                        val charLayer = controller.targetCharacterLayer()
                                        val scene = charLayer?.let { controller.scenesByCharId[it.id] }
                                        if (charLayer != null && scene != null) {
                                            controller.pushUndoCheckpoint()
                                            val unscaled = unscaleAroundCharacterPivot(canvasPos, scene, charLayer.scale)
                                            when (val hit = findHitIkJoint(scene, unscaled, controller.selectedJoint, fitScale)) {
                                                is IkHit.DepthRing -> CanvasDragAction.ADJUST_IK_DEPTH
                                                is IkHit.Joint -> {
                                                    controller.selectedJoint = hit.jointId
                                                    CanvasDragAction.DRAG_IK_JOINT
                                                }
                                                IkHit.None -> {
                                                    controller.selectedJoint = null
                                                    CanvasDragAction.FINGER_ORBIT_VIEW
                                                }
                                            }
                                        } else {
                                            CanvasDragAction.FINGER_ORBIT_VIEW
                                        }
                                    }

                                    change.type == PointerType.Eraser || tool == SceneToolMode.ERASER -> {
                                        eraserCursorCanvas = canvasPos
                                        if (actItem is ChildSketchPlaneItem) {
                                            activePlaneSketchId = actItem.id
                                            val pf = controller.resolveSketchPlaneFrame(actItem)
                                            val uv = pf?.let { SketchPlaneEngine.screenToPlaneUV(canvasToNorm(canvasPos), it, controller.viewCamera.toOrbitCamera(PAPER_ASPECT)) }
                                            if (uv != null) controller.erasePlaneStrokeAtUV(actItem.id, uv.x, uv.y)
                                            CanvasDragAction.ERASE_PLANE
                                        } else {
                                            controller.eraseAt(canvasPos.x, canvasPos.y)
                                            CanvasDragAction.ERASE_2D
                                        }
                                    }

                                    tool == SceneToolMode.PEN -> {
                                        if (actItem is ChildSketchPlaneItem) {
                                            activePlaneSketchId = actItem.id
                                            livePlaneUs.clear(); livePlaneVs.clear(); livePlanePs.clear()
                                            val pf = controller.resolveSketchPlaneFrame(actItem)
                                            val uv = pf?.let { SketchPlaneEngine.screenToPlaneUV(canvasToNorm(canvasPos), it, controller.viewCamera.toOrbitCamera(PAPER_ASPECT)) }
                                            if (uv != null) {
                                                livePlaneUs.add(uv.x)
                                                livePlaneVs.add(uv.y)
                                                livePlanePs.add(resolvePressure(change.pressure, change.type))
                                                liveTick++
                                                CanvasDragAction.DRAW_PLANE_STROKE
                                            } else {
                                                CanvasDragAction.NONE
                                            }
                                        } else {
                                            liveStrokeBuffer.clear()
                                            liveStrokeBuffer.append(canvasPos.x, canvasPos.y, resolvePressure(change.pressure, change.type), 0f, change.uptimeMillis)
                                            liveTick++
                                            CanvasDragAction.DRAW_2D_STROKE
                                        }
                                    }

                                    else -> CanvasDragAction.NONE
                                }
                                change.consume()
                                continue
                            }

                            // ---- ACTIVE DRAG CONTINUATION ----
                            val deltaScreen = change.position - lastScreenPos
                            lastScreenPos = change.position
                            val invFit = 1f / fitScale.coerceAtLeast(0.15f)
                            val dxCanvas = deltaScreen.x * invFit
                            val dyCanvas = deltaScreen.y * invFit

                            when (action) {
                                CanvasDragAction.FINGER_ORBIT_VIEW -> {
                                    controller.orbitActiveView(
                                        deltaYawDeg = -deltaScreen.x * 0.30f,
                                        deltaPitchDeg = deltaScreen.y * 0.25f,
                                    )
                                }

                                CanvasDragAction.DRAG_GIZMO -> {
                                    controller.dragActiveItemByGizmo(dxCanvas, dyCanvas, PAPER_W, PAPER_H)
                                }

                                CanvasDragAction.DRAG_IK_JOINT -> {
                                    val cPos = screenToCanvas(change.position)
                                    val charLayer = controller.targetCharacterLayer()
                                    val scene = charLayer?.let { controller.scenesByCharId[it.id] }
                                    val mapped = if (charLayer != null && scene != null) {
                                        unscaleAroundCharacterPivot(cPos, scene, charLayer.scale)
                                    } else cPos
                                    controller.dragSelectedJoint(canvasToNorm(mapped), PAPER_ASPECT)
                                }

                                CanvasDragAction.ADJUST_IK_DEPTH -> {
                                    controller.adjustSelectedJointDepth(-deltaScreen.y * 0.025f, PAPER_ASPECT)
                                }

                                CanvasDragAction.DRAW_2D_STROKE -> {
                                    val p = resolvePressure(change.pressure, change.type)
                                    for (hist in change.historical) {
                                        val hc = screenToCanvas(hist.position)
                                        liveStrokeBuffer.append(hc.x, hc.y, p, 0f, hist.uptimeMillis)
                                    }
                                    val cPos = screenToCanvas(change.position)
                                    liveStrokeBuffer.append(cPos.x, cPos.y, p, 0f, change.uptimeMillis)
                                    liveTick++
                                }

                                CanvasDragAction.DRAW_PLANE_STROKE -> {
                                    val skId = activePlaneSketchId
                                    val sk = skId?.let { LayerTreeOps.findById(controller.layerTree, it) as? ChildSketchPlaneItem }
                                    val pf = sk?.let { controller.resolveSketchPlaneFrame(it) }
                                    if (pf != null) {
                                        val cPos = screenToCanvas(change.position)
                                        val uv = SketchPlaneEngine.screenToPlaneUV(canvasToNorm(cPos), pf, controller.viewCamera.toOrbitCamera(PAPER_ASPECT))
                                        if (uv != null) {
                                            livePlaneUs.add(uv.x)
                                            livePlaneVs.add(uv.y)
                                            livePlanePs.add(resolvePressure(change.pressure, change.type))
                                            liveTick++
                                        }
                                    }
                                }

                                CanvasDragAction.ERASE_2D -> {
                                    val cPos = screenToCanvas(change.position)
                                    eraserCursorCanvas = cPos
                                    controller.eraseAt(cPos.x, cPos.y)
                                }

                                CanvasDragAction.ERASE_PLANE -> {
                                    val cPos = screenToCanvas(change.position)
                                    eraserCursorCanvas = cPos
                                    val skId = activePlaneSketchId
                                    val sk = skId?.let { LayerTreeOps.findById(controller.layerTree, it) as? ChildSketchPlaneItem }
                                    val pf = sk?.let { controller.resolveSketchPlaneFrame(it) }
                                    val uv = pf?.let { SketchPlaneEngine.screenToPlaneUV(canvasToNorm(cPos), it, controller.viewCamera.toOrbitCamera(PAPER_ASPECT)) }
                                    if (uv != null && skId != null) controller.erasePlaneStrokeAtUV(skId, uv.x, uv.y)
                                }

                                CanvasDragAction.ASSET_SCULPT_HANDLE -> {
                                    activeSculptHandle?.let {
                                        controller.sculptSelectedAssetNode(
                                            handle = it,
                                            deltaCanvasX = dxCanvas,
                                            deltaCanvasY = dyCanvas,
                                            handleDir2D = activeSculptDir2D,
                                            paperAspect = PAPER_ASPECT,
                                        )
                                    }
                                }

                                CanvasDragAction.ASSET_MOVE_PIVOT -> {
                                    val nid = activeAssetNodeId ?: controller.assetSelectedNodeId
                                    if (nid != null) {
                                        controller.dragAssetPivot3D(nid, dxCanvas, dyCanvas, PAPER_ASPECT)
                                    }
                                }

                                CanvasDragAction.ASSET_MOVE_NODE -> {
                                    val nid = activeAssetNodeId ?: controller.assetSelectedNodeId
                                    if (nid != null) {
                                        controller.moveAssetNode3D(nid, dxCanvas, dyCanvas, activeAssetAxis, PAPER_ASPECT)
                                    }
                                }

                                CanvasDragAction.ASSET_ROTATE_NODE -> {
                                    val nid = activeAssetNodeId ?: controller.assetSelectedNodeId
                                    if (nid != null) {
                                        controller.rotateAssetNode3D(
                                            nodeId = nid,
                                            deltaCanvasX = dxCanvas,
                                            deltaCanvasY = dyCanvas,
                                            axis = activeAssetAxis ?: controller.activeTransformAxis ?: TransformAxis.Y,
                                            freeBendMode = false,
                                        )
                                    }
                                }

                                CanvasDragAction.ASSET_BEND_NODE -> {
                                    val nid = activeAssetNodeId ?: controller.assetSelectedNodeId
                                    if (nid != null) {
                                        controller.rotateAssetNode3D(
                                            nodeId = nid,
                                            deltaCanvasX = dxCanvas,
                                            deltaCanvasY = dyCanvas,
                                            axis = activeAssetAxis,
                                            freeBendMode = true,
                                        )
                                    }
                                }

                                CanvasDragAction.ASSET_MOVE_FORM -> {
                                    val nid = activeAssetNodeId ?: controller.assetSelectedNodeId
                                    if (nid != null) {
                                        controller.moveAssetFormAroundJoint3D(nid, dxCanvas, dyCanvas, activeAssetAxis, PAPER_ASPECT)
                                    }
                                }

                                CanvasDragAction.ASSET_ROTATE_FORM -> {
                                    val nid = activeAssetNodeId ?: controller.assetSelectedNodeId
                                    if (nid != null) {
                                        controller.rotateAssetFormAroundJoint3D(
                                            nodeId = nid,
                                            deltaCanvasX = dxCanvas,
                                            deltaCanvasY = dyCanvas,
                                            axis = activeAssetAxis ?: controller.activeTransformAxis ?: TransformAxis.Y,
                                            freeBendMode = controller.assetTool == AssetToolMode.BEND && activeAssetAxis == null,
                                        )
                                    }
                                }

                                CanvasDragAction.NONE -> Unit
                            }
                            change.consume()
                        }
                    }
                },
        ) {
            @Suppress("UNUSED_VARIABLE")
            val tick = liveTick

            frameHitTargets.clear()
            assetJointHits.clear()
            assetFormHits.clear()
            pickableBodyJointHits.clear()

            val cx = size.width * 0.5f
            val cy = size.height * 0.5f

            withTransform({
                translate(left = cx, top = cy)
                scale(scaleX = fitScale, scaleY = fitScale, pivot = Offset.Zero)
                translate(left = -PAPER_W * 0.5f, top = -PAPER_H * 0.5f)
            }) {
                // Archival paper sheet
                drawRect(color = StudioColors.PaperArchival, topLeft = Offset.Zero, size = Size(PAPER_W, PAPER_H))
                drawRect(color = Color(0xFFD6CFC2), topLeft = Offset.Zero, size = Size(PAPER_W, PAPER_H), style = Stroke(width = 2f))

                val activeCam = controller.activeCamera().toOrbitCamera(PAPER_ASPECT)

                withTransform({
                    clipRect(left = 0f, top = 0f, right = PAPER_W, bottom = PAPER_H)
                }) {
                    if (controller.showFloorGrid) {
                        val floorY = if (controller.screenMode == EditorScreenMode.ASSET_EDITOR) -1.6f else 0f
                        drawInfiniteFloorGrid(activeCam, floorY)
                    }

                    if (controller.screenMode == EditorScreenMode.ASSET_EDITOR) {
                        drawFullScreenAssetEditorScene(
                            controller = controller,
                            cam = activeCam,
                            textMeasurer = textMeasurer,
                            outSculptTargets = frameHitTargets,
                            outJointTargets = assetJointHits,
                            outFormTargets = assetFormHits,
                        )
                    } else {
                        drawSceneStudioContents(
                            controller = controller,
                            cam = activeCam,
                            liveStrokeBuffer = liveStrokeBuffer,
                            liveRibbonBuffer = liveRibbonBuffer,
                            staticRibbonBuffer = staticRibbonBuffer,
                            cachedRibbons = cachedRibbons,
                            livePlaneUs = livePlaneUs,
                            livePlaneVs = livePlaneVs,
                            textMeasurer = textMeasurer,
                            outGizmoTargets = frameHitTargets,
                            outPickableJoints = pickableBodyJointHits,
                        )
                    }
                }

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
    }
}

private fun beginAssetEditorDrag(
    controller: StudioController,
    canvasPos: Offset,
    sculptTargets: List<CanvasGizmoHitTarget>,
    jointTargets: List<CanvasGizmoHitTarget>,
    formTargets: List<AssetFormHitTarget>,
    onPickedSculpt: (SculptHandleKind, Offset) -> Unit,
    onPickedAxis: (TransformAxis?) -> Unit,
    onPickedNode: (String) -> Unit,
): CanvasDragAction {
    onPickedAxis(null)

    // 1. Check live on-part S-Pen Sculpt Pull/Squeeze/Slide handles first!
    if (controller.assetTool == AssetToolMode.SCULPT) {
        val hitSculpt = sculptTargets.firstOrNull {
            it.sculptHandle != null && hypot(canvasPos.x - it.canvasPos.x, canvasPos.y - it.canvasPos.y) <= it.hitRadiusPx * 1.3f
        }
        if (hitSculpt?.sculptHandle != null) {
            controller.pushAssetUndo()
            controller.setAssetTarget(AssetEditTarget.FORM)
            onPickedSculpt(hitSculpt.sculptHandle, hitSculpt.dir2D)
            return CanvasDragAction.ASSET_SCULPT_HANDLE
        }
    }

    // 2. Check 3D Move Arrows / Rotate-Twist-Bend Gimbal Ring Knobs on the active target (JOINT or FORM)!
    if (controller.assetTool == AssetToolMode.MOVE ||
        controller.assetTool == AssetToolMode.ROTATE ||
        controller.assetTool == AssetToolMode.BEND
    ) {
        val hitGizmo = sculptTargets.firstOrNull {
            it.axis != null && hypot(canvasPos.x - it.canvasPos.x, canvasPos.y - it.canvasPos.y) <= it.hitRadiusPx * 1.35f
        }
        val selId = controller.assetSelectedNodeId
        if (hitGizmo?.axis != null && selId != null) {
            controller.pushAssetUndo()
            controller.activeTransformAxis = hitGizmo.axis
            onPickedAxis(hitGizmo.axis)
            onPickedNode(selId)
            val editingForm = controller.assetEditTarget == AssetEditTarget.FORM
            return when (controller.assetTool) {
                AssetToolMode.MOVE -> if (editingForm) CanvasDragAction.ASSET_MOVE_FORM else CanvasDragAction.ASSET_MOVE_NODE
                AssetToolMode.ROTATE -> if (editingForm) CanvasDragAction.ASSET_ROTATE_FORM else CanvasDragAction.ASSET_ROTATE_NODE
                else -> if (editingForm) CanvasDragAction.ASSET_ROTATE_FORM else CanvasDragAction.ASSET_BEND_NODE
            }
        }
    }

    // 3. Check Joint balls (tight radius so tapping the surrounding Form selects Form cleanly!)
    val hitJoint = jointTargets.minByOrNull { hypot(canvasPos.x - it.canvasPos.x, canvasPos.y - it.canvasPos.y) }
        ?.takeIf { it.jointId != null && hypot(canvasPos.x - it.canvasPos.x, canvasPos.y - it.canvasPos.y) <= it.hitRadiusPx }
    if (hitJoint?.jointId != null) {
        val jid = hitJoint.jointId
        return when (controller.assetTool) {
            AssetToolMode.PULL_JOINT -> {
                val newId = controller.pullOutNewAssetChildJoint(jid)
                controller.selectAssetNode(newId, AssetEditTarget.JOINT)
                onPickedAxis(TransformAxis.ALL)
                onPickedNode(newId)
                CanvasDragAction.ASSET_MOVE_NODE
            }
            AssetToolMode.PIVOT -> {
                controller.pushAssetUndo()
                controller.selectAssetNode(jid, AssetEditTarget.JOINT)
                onPickedNode(jid)
                CanvasDragAction.ASSET_MOVE_PIVOT
            }
            AssetToolMode.MOVE -> {
                controller.pushAssetUndo()
                controller.selectAssetNode(jid, AssetEditTarget.JOINT)
                onPickedAxis(TransformAxis.ALL)
                onPickedNode(jid)
                CanvasDragAction.ASSET_MOVE_NODE
            }
            AssetToolMode.ROTATE -> {
                controller.pushAssetUndo()
                controller.selectAssetNode(jid, AssetEditTarget.JOINT)
                onPickedAxis(controller.activeTransformAxis ?: TransformAxis.Y)
                onPickedNode(jid)
                CanvasDragAction.ASSET_ROTATE_NODE
            }
            AssetToolMode.BEND -> {
                controller.pushAssetUndo()
                controller.selectAssetNode(jid, AssetEditTarget.JOINT)
                onPickedAxis(null)
                onPickedNode(jid)
                CanvasDragAction.ASSET_BEND_NODE
            }
            else -> {
                controller.selectAssetNode(jid, AssetEditTarget.JOINT)
                CanvasDragAction.NONE
            }
        }
    }

    // 4. Check 3D Form bodies (tapping ANYWHERE on a form selects FORM -> edits ONLY the 3D form around its fixed joint!)
    val hitForm = findHitAssetForm(canvasPos, formTargets)
    if (hitForm != null) {
        val fid = hitForm.nodeId
        val wasAlreadySelectedForm = controller.assetSelectedNodeId == fid && controller.assetEditTarget == AssetEditTarget.FORM
        controller.selectAssetNode(fid, AssetEditTarget.FORM)
        onPickedNode(fid)
        return when (controller.assetTool) {
            AssetToolMode.MOVE -> {
                if (wasAlreadySelectedForm) {
                    controller.pushAssetUndo()
                    onPickedAxis(TransformAxis.ALL)
                    CanvasDragAction.ASSET_MOVE_FORM
                } else CanvasDragAction.NONE
            }
            AssetToolMode.ROTATE -> {
                if (wasAlreadySelectedForm) {
                    controller.pushAssetUndo()
                    onPickedAxis(controller.activeTransformAxis ?: TransformAxis.Y)
                    CanvasDragAction.ASSET_ROTATE_FORM
                } else CanvasDragAction.NONE
            }
            AssetToolMode.BEND -> {
                if (wasAlreadySelectedForm) {
                    controller.pushAssetUndo()
                    onPickedAxis(null)
                    CanvasDragAction.ASSET_ROTATE_FORM
                } else CanvasDragAction.NONE
            }
            AssetToolMode.PIVOT -> {
                controller.pushAssetUndo()
                CanvasDragAction.ASSET_MOVE_PIVOT
            }
            else -> CanvasDragAction.NONE
        }
    }

    // 5. Fallback for Pivot drag anywhere on canvas
    if (controller.assetTool == AssetToolMode.PIVOT) {
        val selId = controller.assetSelectedNodeId
        if (selId != null) {
            controller.pushAssetUndo()
            onPickedNode(selId)
            return CanvasDragAction.ASSET_MOVE_PIVOT
        }
    }

    return CanvasDragAction.FINGER_ORBIT_VIEW
}

private fun findHitAssetForm(canvasPos: Offset, forms: List<AssetFormHitTarget>): AssetFormHitTarget? {
    var bestEdgeHit: AssetFormHitTarget? = null
    var bestEdgeDist = 26f
    for (f in forms) {
        for ((a, b) in f.segments) {
            val d = pointToSegmentDist(canvasPos, a, b)
            if (d < bestEdgeDist) {
                bestEdgeDist = d
                bestEdgeHit = f
            }
        }
    }
    if (bestEdgeHit != null) return bestEdgeHit

    return forms
        .filter { canvasPos.x in (it.minX - 8f)..(it.maxX + 8f) && canvasPos.y in (it.minY - 8f)..(it.maxY + 8f) }
        .minByOrNull { hypot(canvasPos.x - it.centerCanvas.x, canvasPos.y - it.centerCanvas.y) }
}

private fun pointToSegmentDist(p: Offset, a: Offset, b: Offset): Float {
    val abx = b.x - a.x
    val aby = b.y - a.y
    val lenSq = abx * abx + aby * aby
    if (lenSq < 1e-4f) return hypot(p.x - a.x, p.y - a.y)
    val t = (((p.x - a.x) * abx + (p.y - a.y) * aby) / lenSq).coerceIn(0f, 1f)
    return hypot(p.x - (a.x + abx * t), p.y - (a.y + aby * t))
}

private fun DrawScope.drawFullScreenAssetEditorScene(
    controller: StudioController,
    cam: OrbitCamera,
    textMeasurer: TextMeasurer,
    outSculptTargets: MutableList<CanvasGizmoHitTarget>,
    outJointTargets: MutableList<CanvasGizmoHitTarget>,
    outFormTargets: MutableList<AssetFormHitTarget>,
) {
    val solved = controller.solvedEditingAsset
    val selId = controller.assetSelectedNodeId
    val selTarget = controller.assetEditTarget

    // Bone links (only when both endpoints are visible)
    val nodesById = solved.blueprint.nodes.associateBy { it.id }
    for ((pId, cId) in solved.parentLinks) {
        if (nodesById[pId]?.visible == false || nodesById[cId]?.visible == false) continue
        val p = solved.framesByNodeId[pId]?.position ?: continue
        val c = solved.framesByNodeId[cId]?.position ?: continue
        val seg = cam.projectClippedSegment(p, c) ?: continue
        drawLine(
            color = StudioColors.ColEraseBlue.copy(alpha = 0.85f),
            start = Offset(seg.first.x * PAPER_W, seg.first.y * PAPER_H),
            end = Offset(seg.second.x * PAPER_W, seg.second.y * PAPER_H),
            strokeWidth = 4.2f,
            cap = StrokeCap.Round,
        )
    }

    // Tapered Hampton Volumes (respecting node.visible!) + collect 2D hit-test bounds for click-to-select Form!
    for (node in solved.blueprint.nodes) {
        if (!node.visible) continue
        val frame = solved.framesByNodeId[node.id] ?: continue
        val isSel = node.id == selId
        val isSelForm = isSel && selTarget == AssetEditTarget.FORM
        val color = when {
            isSelForm -> StudioColors.HamptonTerracotta
            isSel -> StudioColors.HamptonTerracotta.copy(alpha = 0.72f)
            else -> StudioColors.TealForm
        }
        val sw = when {
            isSelForm -> 3.8f
            isSel -> 2.6f
            else -> 2.1f
        }
        val alpha = when {
            node.locked -> 0.50f
            isSelForm -> 1.0f
            isSel -> 0.78f
            else -> 0.90f
        }

        val polylines = CustomFormKinematics.buildPartWireframePolylines(node, frame)
        val segs2D = ArrayList<Pair<Offset, Offset>>(32)
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (poly in polylines) {
            for (i in 0 until poly.size - 1) {
                val seg = cam.projectClippedSegment(poly[i], poly[i + 1]) ?: continue
                val p1 = Offset(seg.first.x * PAPER_W, seg.first.y * PAPER_H)
                val p2 = Offset(seg.second.x * PAPER_W, seg.second.y * PAPER_H)
                drawLine(color = color.copy(alpha = alpha), start = p1, end = p2, strokeWidth = sw, cap = StrokeCap.Round)
                segs2D.add(p1 to p2)
                minX = minOf(minX, p1.x, p2.x); maxX = maxOf(maxX, p1.x, p2.x)
                minY = minOf(minY, p1.y, p2.y); maxY = maxOf(maxY, p1.y, p2.y)
            }
        }
        if (segs2D.isNotEmpty() && minX.isFinite()) {
            val cProj = cam.project(frame.localPointToWorld(node.meshCenterOffsetLocal()))
            val center2D = if (cProj.isInFrontOfCamera) {
                Offset(cProj.normalized2D.x * PAPER_W, cProj.normalized2D.y * PAPER_H)
            } else {
                Offset((minX + maxX) * 0.5f, (minY + maxY) * 0.5f)
            }
            outFormTargets.add(AssetFormHitTarget(node.id, center2D, segs2D, minX, maxX, minY, maxY))
        }
    }

    // Joint balls (clickable to select JOINT cleanly!)
    for (node in solved.blueprint.nodes) {
        if (!node.visible) continue
        val frame = solved.framesByNodeId[node.id] ?: continue
        val pr = cam.project(frame.position)
        if (!pr.isInFrontOfCamera) continue
        val pt = Offset(pr.normalized2D.x * PAPER_W, pr.normalized2D.y * PAPER_H)
        val isSel = node.id == selId
        val isSelJoint = isSel && selTarget == AssetEditTarget.JOINT
        if (isSelJoint) {
            drawCircle(color = Color(0xFF06B6D4).copy(alpha = 0.25f), radius = 21f, center = pt)
            drawCircle(color = Color(0xFF06B6D4), radius = 21f, center = pt, style = Stroke(width = 2.6f))
        }
        drawCircle(
            color = when {
                node.locked -> Color(0xFF64748B)
                isSelJoint -> StudioColors.WarningAmber
                isSel -> StudioColors.BalancedGreen.copy(alpha = 0.85f)
                else -> StudioColors.BalancedGreen
            },
            radius = if (isSelJoint) 13f else 9.5f,
            center = pt,
        )
        drawCircle(color = Color.White, radius = if (isSelJoint) 13f else 9.5f, center = pt, style = Stroke(width = 2.4f))
        outJointTargets.add(CanvasGizmoHitTarget(jointId = node.id, canvasPos = pt, hitRadiusPx = 28f))
    }

    // Live Gizmos anchored to whichever target is selected: JOINT (at joint ball) or FORM (at form center)!
    val selNode = controller.selectedAssetNode()
    val selFrame = selNode?.let { solved.framesByNodeId[it.id] }
    if (selNode != null && selNode.visible && !selNode.locked && selFrame != null) {
        val editingForm = selTarget == AssetEditTarget.FORM
        val formCenterWorld = selFrame.localPointToWorld(selNode.meshCenterOffsetLocal())
        if (editingForm) {
            val jProj = cam.project(selFrame.position)
            val fProj = cam.project(formCenterWorld)
            if (jProj.isInFrontOfCamera && fProj.isInFrontOfCamera) {
                drawLine(
                    color = GizmoColors.TaperAmber.copy(alpha = 0.7f),
                    start = Offset(jProj.normalized2D.x * PAPER_W, jProj.normalized2D.y * PAPER_H),
                    end = Offset(fProj.normalized2D.x * PAPER_W, fProj.normalized2D.y * PAPER_H),
                    strokeWidth = 2.2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 5f)),
                )
            }
        }

        val gizmoPivot = if (editingForm) formCenterWorld else selFrame.position
        val gizmoPrefix = if (editingForm) "Form · " else "Joint · "
        val gizmoPos = if (editingForm) {
            Vec3(selNode.shapeOffsetX, selNode.shapeOffsetY, selNode.shapeOffsetZ)
        } else {
            Vec3(selNode.offsetX, selNode.offsetY, selNode.offsetZ)
        }
        val gizmoRot = if (editingForm) {
            EulerAngles(selNode.shapeRotXDeg, selNode.shapeRotYDeg, selNode.shapeRotZDeg)
        } else {
            EulerAngles(selNode.rotXDeg, selNode.rotYDeg, selNode.rotZDeg)
        }

        when (controller.assetTool) {
            AssetToolMode.SCULPT -> drawAssetPartSculptHandles(
                node = selNode,
                frame = selFrame,
                cam = cam,
                paperW = PAPER_W,
                paperH = PAPER_H,
                textMeasurer = textMeasurer,
                outTargets = outSculptTargets,
            )
            AssetToolMode.PIVOT -> drawAssetPivotGizmo(
                node = selNode,
                frame = selFrame,
                cam = cam,
                paperW = PAPER_W,
                paperH = PAPER_H,
                textMeasurer = textMeasurer,
            )
            AssetToolMode.MOVE -> drawUnity3DGizmo(
                mode = SceneToolMode.MOVE,
                activeAxis = controller.activeTransformAxis ?: TransformAxis.ALL,
                pivotWorld = gizmoPivot,
                basisRight = selFrame.right,
                basisUp = selFrame.up,
                basisForward = selFrame.forward,
                gizmoScale = 0.65f,
                posDisplay = gizmoPos,
                rotDisplay = gizmoRot,
                scaleDisplay = 1f,
                cam = cam,
                paperW = PAPER_W,
                paperH = PAPER_H,
                textMeasurer = textMeasurer,
                outTargets = outSculptTargets,
                badgePrefix = gizmoPrefix,
            )
            AssetToolMode.ROTATE, AssetToolMode.BEND -> drawUnity3DGizmo(
                mode = SceneToolMode.ROTATE,
                activeAxis = controller.activeTransformAxis ?: if (controller.assetTool == AssetToolMode.ROTATE) TransformAxis.Y else TransformAxis.Z,
                pivotWorld = gizmoPivot,
                basisRight = selFrame.right,
                basisUp = selFrame.up,
                basisForward = selFrame.forward,
                gizmoScale = 0.62f,
                posDisplay = gizmoPos,
                rotDisplay = gizmoRot,
                scaleDisplay = 1f,
                cam = cam,
                paperW = PAPER_W,
                paperH = PAPER_H,
                textMeasurer = textMeasurer,
                outTargets = outSculptTargets,
                badgePrefix = gizmoPrefix,
            )
            else -> Unit
        }
    }
}

private fun DrawScope.drawSceneStudioContents(
    controller: StudioController,
    cam: OrbitCamera,
    liveStrokeBuffer: MutableStrokeBuffer,
    liveRibbonBuffer: PackedRibbonBuffer,
    staticRibbonBuffer: PackedRibbonBuffer,
    cachedRibbons: HashMap<String, Path>,
    livePlaneUs: List<Float>,
    livePlaneVs: List<Float>,
    textMeasurer: TextMeasurer,
    outGizmoTargets: MutableList<CanvasGizmoHitTarget>,
    outPickableJoints: MutableList<CanvasGizmoHitTarget>,
) {
    val activeItem = controller.activeItem()
    val activeParent = controller.activeParentAsset()
    val pickSketchId = controller.pickingJointForSketchId
    val active2DSketchId = controller.targetSketchLayer()?.id

    for (item in controller.layerTree) {
        if (!item.visible) continue
        when (item) {
            is Character3DLayerItem -> {
                val scene = controller.scenesByCharId[item.id] ?: continue
                val isAdjustTarget = controller.sceneTool == SceneToolMode.ADJUST && item.id == controller.targetCharacterLayer()?.id
                val alpha = if (isAdjustTarget) item.opacity.coerceAtLeast(0.78f) else item.opacity
                val pivot = characterPivot(scene)

                withTransform({
                    if (abs(item.scale - 1f) > 1e-3f) {
                        scale(scaleX = item.scale, scaleY = item.scale, pivot = pivot)
                    }
                }) {
                    drawWireframeRig(
                        scene = scene,
                        alpha = alpha,
                        selectedJoint = if (isAdjustTarget) controller.selectedJoint else null,
                        lockedJoints = item.lockedJoints,
                        showHandles = isAdjustTarget,
                    )
                    if (item.showBaseForms) drawBaseForms(scene, alpha * 0.85f)
                    if (isAdjustTarget && controller.selectedJoint != null) {
                        val h = scene.jointHandles.firstOrNull { it.jointId == controller.selectedJoint }
                        if (h != null) {
                            drawJointDepthRing(Offset(h.pos.x * PAPER_W, h.pos.y * PAPER_H), controller.selectedJoint!!, textMeasurer)
                        }
                    }
                }

                // Glowing amber targets if picking a body part for a child sketch!
                if (pickSketchId != null && activeParent?.id == item.id) {
                    val frames = controller.jointWorldFramesForAsset(item)
                    drawPickableJointTargets(frames, controller.availableJointIdsForAsset(item), cam, textMeasurer, outPickableJoints)
                }

                // Render Child Fusion 360 Sketch Planes!
                for (child in item.children) {
                    if (!child.visible) continue
                    val pf = controller.resolveSketchPlaneFrame(child) ?: continue
                    drawChildSketchPlane(
                        child = child,
                        plane = pf,
                        cam = cam,
                        selected = activeItem?.id == child.id,
                        flatEditing = controller.editingFlatSketchId == child.id,
                        liveUs = if (activeItem?.id == child.id) livePlaneUs else emptyList(),
                        liveVs = if (activeItem?.id == child.id) livePlaneVs else emptyList(),
                        textMeasurer = textMeasurer,
                    )
                }
            }

            is CustomFormLayerItem -> {
                val solved = controller.solvedByFormId[item.id] ?: continue
                val nodesById = solved.blueprint.nodes.associateBy { it.id }
                for ((pId, cId) in solved.parentLinks) {
                    if (nodesById[pId]?.visible == false || nodesById[cId]?.visible == false) continue
                    val p = solved.framesByNodeId[pId]?.position ?: continue
                    val c = solved.framesByNodeId[cId]?.position ?: continue
                    val seg = cam.projectClippedSegment(p, c) ?: continue
                    drawLine(
                        color = StudioColors.ColEraseBlue.copy(alpha = item.opacity * 0.85f),
                        start = Offset(seg.first.x * PAPER_W, seg.first.y * PAPER_H),
                        end = Offset(seg.second.x * PAPER_W, seg.second.y * PAPER_H),
                        strokeWidth = 3.8f,
                        cap = StrokeCap.Round,
                    )
                }
                for (nd in solved.blueprint.nodes) {
                    if (!nd.visible) continue
                    val fr = solved.framesByNodeId[nd.id] ?: continue
                    drawCustomFormPart(nd, fr, cam, StudioColors.TealForm, 2.5f, item.opacity)
                }

                if (pickSketchId != null && activeParent?.id == item.id) {
                    drawPickableJointTargets(solved.framesByNodeId, solved.blueprint.nodes.map { it.id }, cam, textMeasurer, outPickableJoints)
                }

                for (child in item.children) {
                    if (!child.visible) continue
                    val pf = controller.resolveSketchPlaneFrame(child) ?: continue
                    drawChildSketchPlane(
                        child = child,
                        plane = pf,
                        cam = cam,
                        selected = activeItem?.id == child.id,
                        flatEditing = controller.editingFlatSketchId == child.id,
                        liveUs = if (activeItem?.id == child.id) livePlaneUs else emptyList(),
                        liveVs = if (activeItem?.id == child.id) livePlaneVs else emptyList(),
                        textMeasurer = textMeasurer,
                    )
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
                    drawSketchStrokes(item.strokes, item.opacity, cachedRibbons, staticRibbonBuffer)
                }
                if (item.id == active2DSketchId && liveStrokeBuffer.size > 0) {
                    drawLiveStrokeBuffer(liveStrokeBuffer, BrushPreset.COL_ERASE_BLUE, StudioColors.ColEraseBlue, liveRibbonBuffer)
                }
            }

            is ChildSketchPlaneItem -> Unit
        }
    }

    // ---- Live On-Object Unity Move / Rotate / Scale Gizmo (hidden when item is locked!) ----
    val tool = controller.sceneTool
    if (pickSketchId == null && activeItem != null && activeItem.visible && !activeItem.locked &&
        (tool == SceneToolMode.MOVE || tool == SceneToolMode.ROTATE || tool == SceneToolMode.SCALE)
    ) {
        when (activeItem) {
            is Character3DLayerItem -> {
                val pelvisPos = controller.solvedByCharId[activeItem.id]?.jointPositions?.get(JointId.PELVIS_ROOT)
                    ?: Vec3(activeItem.pose.rootPosition.x, 3.6f + activeItem.pose.rootPosition.y, activeItem.pose.rootPosition.z)
                drawUnity3DGizmo(
                    mode = tool,
                    activeAxis = controller.activeTransformAxis,
                    pivotWorld = pelvisPos,
                    basisRight = Vec3.RIGHT,
                    basisUp = Vec3.UP,
                    basisForward = Vec3.FORWARD,
                    gizmoScale = activeItem.scale,
                    posDisplay = activeItem.pose.rootPosition,
                    rotDisplay = activeItem.pose.rotationFor(JointId.PELVIS_ROOT),
                    scaleDisplay = activeItem.scale,
                    cam = cam,
                    paperW = PAPER_W,
                    paperH = PAPER_H,
                    textMeasurer = textMeasurer,
                    outTargets = outGizmoTargets,
                )
            }

            is CustomFormLayerItem -> {
                drawUnity3DGizmo(
                    mode = tool,
                    activeAxis = controller.activeTransformAxis,
                    pivotWorld = activeItem.rootPosition,
                    basisRight = Vec3.RIGHT,
                    basisUp = Vec3.UP,
                    basisForward = Vec3.FORWARD,
                    gizmoScale = activeItem.scale * 0.85f,
                    posDisplay = activeItem.rootPosition,
                    rotDisplay = activeItem.rootRotation,
                    scaleDisplay = activeItem.scale,
                    cam = cam,
                    paperW = PAPER_W,
                    paperH = PAPER_H,
                    textMeasurer = textMeasurer,
                    outTargets = outGizmoTargets,
                )
            }

            is ChildSketchPlaneItem -> {
                val pf = controller.resolveSketchPlaneFrame(activeItem)
                if (pf != null) {
                    // Dotted violet link from parent moving joint to sketch plane pivot
                    val jp = cam.project(pf.jointPosition)
                    val op = cam.project(pf.origin)
                    if (jp.isInFrontOfCamera && op.isInFrontOfCamera) {
                        val j2 = Offset(jp.normalized2D.x * PAPER_W, jp.normalized2D.y * PAPER_H)
                        val o2 = Offset(op.normalized2D.x * PAPER_W, op.normalized2D.y * PAPER_H)
                        drawLine(
                            color = GizmoColors.PlaneViolet,
                            start = j2,
                            end = o2,
                            strokeWidth = 2.6f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 7f)),
                        )
                        drawCircle(GizmoColors.PlaneViolet, radius = 8f, center = j2)
                    }
                    drawUnity3DGizmo(
                        mode = tool,
                        activeAxis = controller.activeTransformAxis,
                        pivotWorld = pf.origin,
                        basisRight = pf.right,
                        basisUp = pf.up,
                        basisForward = pf.normal,
                        gizmoScale = pf.scale * 0.55f,
                        posDisplay = activeItem.relPos,
                        rotDisplay = activeItem.relRot,
                        scaleDisplay = activeItem.relScale,
                        cam = cam,
                        paperW = PAPER_W,
                        paperH = PAPER_H,
                        textMeasurer = textMeasurer,
                        outTargets = outGizmoTargets,
                        badgePrefix = "${activeItem.anchorJointId} ",
                    )
                }
            }

            is SketchLayerItem -> {
                drawSketch2DGizmo(tool, activeItem.transform, PAPER_W, PAPER_H, textMeasurer, outGizmoTargets)
            }
        }
    }
}

private fun DrawScope.drawPickableJointTargets(
    frames: Map<String, JointWorldFrame>,
    jointIds: List<String>,
    cam: OrbitCamera,
    textMeasurer: TextMeasurer,
    outPickable: MutableList<CanvasGizmoHitTarget>,
) {
    for (jid in jointIds) {
        val fr = frames[jid] ?: continue
        val pr = cam.project(fr.position)
        if (!pr.isInFrontOfCamera) continue
        val pt = Offset(pr.normalized2D.x * PAPER_W, pr.normalized2D.y * PAPER_H)
        drawCircle(StudioColors.WarningAmber, radius = 15f, center = pt)
        drawCircle(Color.White, radius = 15f, center = pt, style = Stroke(width = 3f))
        drawGizmoBadge(Offset(pt.x + 56f, pt.y), jid, Color(0xD992400E), textMeasurer)
        outPickable.add(CanvasGizmoHitTarget(jointId = jid, canvasPos = pt, hitRadiusPx = 42f))
    }
}

private fun DrawScope.drawChildSketchPlane(
    child: ChildSketchPlaneItem,
    plane: SketchPlaneWorldFrame,
    cam: OrbitCamera,
    selected: Boolean,
    flatEditing: Boolean,
    liveUs: List<Float>,
    liveVs: List<Float>,
    textMeasurer: TextMeasurer,
) {
    // 1. Subtle Fusion 360 3D Sketch Plane rectangle frame
    val hw = SketchPlaneEngine.PLANE_GUIDE_HALF_W
    val hh = SketchPlaneEngine.PLANE_GUIDE_HALF_H
    val corners = listOf(
        plane.uvToWorld(-hw, hh),
        plane.uvToWorld(hw, hh),
        plane.uvToWorld(hw, -hh),
        plane.uvToWorld(-hw, -hh),
    ).map { cam.project(it) }

    if (corners.all { it.isInFrontOfCamera }) {
        val pts = corners.map { Offset(it.normalized2D.x * PAPER_W, it.normalized2D.y * PAPER_H) }
        val borderPath = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            lineTo(pts[1].x, pts[1].y)
            lineTo(pts[2].x, pts[2].y)
            lineTo(pts[3].x, pts[3].y)
            close()
        }
        drawPath(
            path = borderPath,
            color = GizmoColors.PlaneViolet.copy(alpha = if (flatEditing) 0.08f else if (selected) 0.06f else 0.02f),
        )
        drawPath(
            path = borderPath,
            color = GizmoColors.PlaneViolet.copy(alpha = if (flatEditing) 0.92f else if (selected) 0.72f else 0.30f),
            style = Stroke(
                width = if (flatEditing) 3.0f else if (selected) 2.2f else 1.4f,
                pathEffect = if (flatEditing) null else PathEffect.dashPathEffect(floatArrayOf(10f, 7f)),
            ),
        )
        if (selected || flatEditing) {
            drawGizmoBadge(Offset(pts[0].x + 68f, pts[0].y - 16f), "PLANE · ${child.anchorJointId}", GizmoColors.PlaneViolet, textMeasurer)
        }
    }

    // 2. Render every saved flat (u, v) stroke projected through the 3D plane!
    fun drawUVPolyline(us: FloatArray, vs: FloatArray, count: Int, color: Color, width: Float) {
        if (count <= 0) return
        if (count == 1) {
            val pr = cam.project(plane.uvToWorld(us[0], vs[0]))
            if (pr.isInFrontOfCamera) {
                drawCircle(color, radius = width * 0.5f, center = Offset(pr.normalized2D.x * PAPER_W, pr.normalized2D.y * PAPER_H))
            }
            return
        }
        val path = Path()
        var started = false
        for (i in 0 until count) {
            val pr = cam.project(plane.uvToWorld(us[i], vs[i]))
            if (!pr.isInFrontOfCamera) continue
            val pt = Offset(pr.normalized2D.x * PAPER_W, pr.normalized2D.y * PAPER_H)
            if (!started) {
                path.moveTo(pt.x, pt.y)
                started = true
            } else {
                path.lineTo(pt.x, pt.y)
            }
        }
        if (started) {
            drawPath(path, color = color, style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }

    for (st in child.planeStrokes) {
        drawUVPolyline(
            us = st.us,
            vs = st.vs,
            count = st.pointCount,
            color = Color(st.colorArgb.toULong() shl 32).copy(alpha = child.opacity),
            width = if (flatEditing) 5.0f else 4.0f,
        )
    }

    // 3. Live in-progress UV stroke while drawing with S-Pen!
    if (liveUs.isNotEmpty()) {
        drawUVPolyline(
            us = liveUs.toFloatArray(),
            vs = liveVs.toFloatArray(),
            count = minOf(liveUs.size, liveVs.size),
            color = StudioColors.HamptonTerracotta,
            width = 5.0f,
        )
    }
}

private fun DrawScope.drawCustomFormPart(
    node: CustomFormNode,
    frame: JointWorldFrame,
    cam: OrbitCamera,
    color: Color,
    strokeWidth: Float,
    alpha: Float,
) {
    val polylines = CustomFormKinematics.buildPartWireframePolylines(node, frame, radialSegments = 18)
    for (poly in polylines) {
        for (i in 0 until poly.size - 1) {
            val seg = cam.projectClippedSegment(poly[i], poly[i + 1]) ?: continue
            drawLine(
                color = color.copy(alpha = alpha),
                start = Offset(seg.first.x * PAPER_W, seg.first.y * PAPER_H),
                end = Offset(seg.second.x * PAPER_W, seg.second.y * PAPER_H),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
        }
    }
}

private sealed interface IkHit {
    data object None : IkHit
    data class Joint(val jointId: JointId) : IkHit
    data object DepthRing : IkHit
}

private fun characterPivot(scene: ProjectedRigScene): Offset {
    val pelvis = scene.jointHandles.firstOrNull { it.jointId == JointId.PELVIS_ROOT }?.pos
    return if (pelvis != null) Offset(pelvis.x * PAPER_W, pelvis.y * PAPER_H) else Offset(PAPER_W * 0.5f, PAPER_H * 0.5f)
}

private fun unscaleAroundCharacterPivot(canvasPos: Offset, scene: ProjectedRigScene, scale: Float): Offset {
    if (abs(scale - 1f) < 1e-3f) return canvasPos
    val pivot = characterPivot(scene)
    val inv = 1f / scale.coerceAtLeast(0.2f)
    return Offset((canvasPos.x - pivot.x) * inv + pivot.x, (canvasPos.y - pivot.y) * inv + pivot.y)
}

private fun findHitIkJoint(
    scene: ProjectedRigScene,
    canvasPos: Offset,
    selectedJoint: JointId?,
    fitScale: Float,
): IkHit {
    val scaleInv = 1f / fitScale.coerceAtLeast(0.15f)
    if (selectedJoint != null) {
        val h = scene.jointHandles.firstOrNull { it.jointId == selectedJoint }
        if (h != null) {
            val c = Offset(h.pos.x * PAPER_W, h.pos.y * PAPER_H)
            val d = hypot(canvasPos.x - c.x, canvasPos.y - c.y)
            val ringR = 54f
            if (d in (ringR - 22f * scaleInv.coerceAtMost(2f))..(ringR + 26f * scaleInv.coerceAtMost(2f))) return IkHit.DepthRing
        }
    }
    val hitR = 42f * scaleInv.coerceIn(0.6f, 2.2f)
    var best: JointId? = null
    var bestD = hitR
    for (h in scene.jointHandles) {
        val d = hypot(canvasPos.x - h.pos.x * PAPER_W, canvasPos.y - h.pos.y * PAPER_H)
        if (d < bestD) { bestD = d; best = h.jointId }
    }
    return if (best != null) IkHit.Joint(best) else IkHit.None
}

private fun resolvePressure(raw: Float, type: PointerType): Float = when {
    type == PointerType.Mouse -> 0.65f
    raw.isFinite() && raw > 0f -> raw.coerceIn(0.05f, 1f)
    else -> 0.55f
}

private fun DrawScope.drawInfiniteFloorGrid(cam: OrbitCamera, floorY: Float = 0f) {
    val gridRadius = 24
    val subSteps = 5
    val centerX = floor(cam.target.x).toInt()
    val centerZ = floor(cam.target.z).toInt()
    val maxDist = gridRadius.toFloat()

    val horizonY = cam.horizonScreenY() * PAPER_H
    if (horizonY in -20f..(PAPER_H + 20f)) {
        drawLine(
            color = Color(0xFF64748B).copy(alpha = 0.25f),
            start = Offset(0f, horizonY),
            end = Offset(PAPER_W, horizonY),
            strokeWidth = 1.6f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)),
        )
    }

    fun drawSeg(x0: Float, z0: Float, x1: Float, z1: Float, color: Color, baseAlpha: Float, width: Float) {
        val inv = 1f / subSteps
        for (s in 0 until subSteps) {
            val t0 = s * inv
            val t1 = (s + 1) * inv
            val ax = x0 + (x1 - x0) * t0; val az = z0 + (z1 - z0) * t0
            val bx = x0 + (x1 - x0) * t1; val bz = z0 + (z1 - z0) * t1
            val radial = hypot((ax + bx) * 0.5f - cam.target.x, (az + bz) * 0.5f - cam.target.z)
            val fade = (1f - radial / maxDist).coerceIn(0f, 1f)
            val alpha = baseAlpha * fade * fade
            if (alpha < 0.015f) continue
            val seg = cam.projectClippedSegment(Vec3(ax, floorY, az), Vec3(bx, floorY, bz)) ?: continue
            drawLine(color.copy(alpha = alpha), Offset(seg.first.x * PAPER_W, seg.first.y * PAPER_H), Offset(seg.second.x * PAPER_W, seg.second.y * PAPER_H), width)
        }
    }

    val minX = (centerX - gridRadius).toFloat(); val maxX = (centerX + gridRadius).toFloat()
    val minZ = (centerZ - gridRadius).toFloat(); val maxZ = (centerZ + gridRadius).toFloat()
    for (zi in (centerZ - gridRadius)..(centerZ + gridRadius)) {
        val isO = zi == 0; val isM = zi % 5 == 0
        drawSeg(minX, zi.toFloat(), maxX, zi.toFloat(), if (isO) StudioColors.HamptonRed else if (isM) Color(0xFF475569) else Color(0xFF64748B), if (isO) 0.52f else if (isM) 0.34f else 0.18f, if (isO) 2.5f else if (isM) 1.8f else 1.2f)
    }
    for (xi in (centerX - gridRadius)..(centerX + gridRadius)) {
        val isO = xi == 0; val isM = xi % 5 == 0
        drawSeg(xi.toFloat(), minZ, xi.toFloat(), maxZ, if (isO) StudioColors.ColEraseBlue else if (isM) Color(0xFF475569) else Color(0xFF64748B), if (isO) 0.52f else if (isM) 0.34f else 0.18f, if (isO) 2.5f else if (isM) 1.8f else 1.2f)
    }
}

private fun DrawScope.drawWireframeRig(
    scene: ProjectedRigScene,
    alpha: Float,
    selectedJoint: JointId?,
    lockedJoints: Set<JointId>,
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
        for (h in scene.jointHandles) {
            val isSel = h.jointId == selectedJoint
            val isLocked = h.jointId in lockedJoints
            val pt = Offset(h.pos.x * PAPER_W, h.pos.y * PAPER_H)
            drawCircle(
                color = when {
                    isLocked -> StudioColors.WarningAmber
                    isSel -> StudioColors.HamptonRed
                    else -> StudioColors.ColEraseBlue
                },
                radius = if (isSel || isLocked) 13f else 8.5f,
                center = pt,
            )
            drawCircle(color = Color.White, radius = if (isSel || isLocked) 13f else 8.5f, center = pt, style = Stroke(width = 2.4f))
            if (isLocked) {
                drawCircle(
                    color = StudioColors.WarningAmber,
                    radius = 20f,
                    center = pt,
                    style = Stroke(width = 2.6f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))),
                )
            }
        }
    }
}

private fun DrawScope.drawBaseForms(scene: ProjectedRigScene, alpha: Float) {
    for (edge in scene.formEdges) {
        drawLine(
            color = StudioColors.HamptonViolet.copy(alpha = 0.72f * alpha),
            start = Offset(edge.start.x * PAPER_W, edge.start.y * PAPER_H),
            end = Offset(edge.end.x * PAPER_W, edge.end.y * PAPER_H),
            strokeWidth = 2.2f,
            cap = StrokeCap.Round,
        )
    }
    for (el in scene.ellipses) {
        val c = Offset(el.center.x * PAPER_W, el.center.y * PAPER_H)
        val rx = (el.radiusX * PAPER_W).coerceAtLeast(1f)
        val ry = (el.radiusY * PAPER_H).coerceAtLeast(1f)
        withTransform({ rotate(degrees = el.rotationDeg, pivot = c) }) {
            drawOval(
                color = StudioColors.HamptonViolet.copy(alpha = (if (el.isCrossContour) 0.50f else 0.72f) * alpha),
                topLeft = Offset(c.x - rx, c.y - ry),
                size = Size(rx * 2f, ry * 2f),
                style = Stroke(width = if (el.isCrossContour) 1.7f else 2.2f),
            )
        }
    }
}

private fun DrawScope.drawJointDepthRing(center: Offset, jointId: JointId, textMeasurer: TextMeasurer) {
    drawCircle(
        color = StudioColors.HamptonRed.copy(alpha = 0.85f),
        radius = 54f,
        center = center,
        style = Stroke(width = 3.2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
    )
    drawGizmoBadge(Offset(center.x, center.y - 68f), "${jointId.name} (Depth Ring)", StudioColors.HamptonRed, textMeasurer)
}

private fun DrawScope.drawSketchStrokes(
    strokes: List<VectorStroke>,
    layerAlpha: Float,
    cache: HashMap<String, Path>,
    ribbonBuffer: PackedRibbonBuffer,
) {
    for (stroke in strokes) {
        val path = cache.getOrPut(stroke.id) { buildRibbonPath(stroke, ribbonBuffer) }
        val baseColor = Color(stroke.colorArgb.toULong() shl 32)
        drawPath(path = path, color = baseColor.copy(alpha = (stroke.opacity * layerAlpha).coerceIn(0f, 1f)))
    }
}

private fun DrawScope.drawLiveStrokeBuffer(
    buffer: MutableStrokeBuffer,
    brush: BrushPreset,
    color: Color,
    ribbonBuffer: PackedRibbonBuffer,
) {
    if (buffer.size <= 0) return
    val tmp = buffer.toVectorStroke("live", "live", brush, brush.colorArgb, brush.baseWidthPx, brush.opacity)
    val path = buildRibbonPath(tmp, ribbonBuffer)
    drawPath(path = path, color = color.copy(alpha = brush.opacity))
}

private fun buildRibbonPath(stroke: VectorStroke, ribbonBuffer: PackedRibbonBuffer): Path {
    val path = Path()
    val count = stroke.pointCount
    if (count <= 0) return path
    if (count == 1) {
        val r = (stroke.baseWidthPx * (0.4f + 0.6f * stroke.pressures[0])).coerceAtLeast(1.5f) * 0.5f
        path.addOval(androidx.compose.ui.geometry.Rect(stroke.xs[0] - r, stroke.ys[0] - r, stroke.xs[0] + r, stroke.ys[0] + r))
        return path
    }
    StrokeSmoother.smoothInto(stroke = stroke, out = ribbonBuffer)
    val n = ribbonBuffer.count
    if (n < 2) return path
    val xs = ribbonBuffer.xs
    val ys = ribbonBuffer.ys
    val hw = ribbonBuffer.halfWidths
    val leftX = FloatArray(n)
    val leftY = FloatArray(n)
    val rightX = FloatArray(n)
    val rightY = FloatArray(n)
    for (i in 0 until n) {
        val prev = (i - 1).coerceAtLeast(0)
        val next = (i + 1).coerceAtMost(n - 1)
        val dx = xs[next] - xs[prev]
        val dy = ys[next] - ys[prev]
        val len = hypot(dx, dy).coerceAtLeast(1e-4f)
        val nx = -dy / len
        val ny = dx / len
        val r = hw[i]
        leftX[i] = xs[i] + nx * r
        leftY[i] = ys[i] + ny * r
        rightX[i] = xs[i] - nx * r
        rightY[i] = ys[i] - ny * r
    }
    path.moveTo(leftX[0], leftY[0])
    for (i in 1 until n) path.lineTo(leftX[i], leftY[i])
    for (i in n - 1 downTo 0) path.lineTo(rightX[i], rightY[i])
    path.close()
    return path
}
