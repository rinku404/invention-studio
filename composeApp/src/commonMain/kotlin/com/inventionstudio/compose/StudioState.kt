package com.inventionstudio.compose

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.inventionstudio.ai.AiMentorRepository
import com.inventionstudio.ai.ApiKeyProvider
import com.inventionstudio.ai.GeminiAiMentorRepository
import com.inventionstudio.ai.GeminiModelOption
import com.inventionstudio.canvas.BrushPreset
import com.inventionstudio.canvas.MutableStrokeBuffer
import com.inventionstudio.canvas.SPenButtonAction
import com.inventionstudio.canvas.ThreeSurfacePoolPlan
import com.inventionstudio.rig3d.CameraSpec
import com.inventionstudio.rig3d.CharacterBlueprint
import com.inventionstudio.rig3d.CharacterPresets
import com.inventionstudio.rig3d.CustomFormBlueprint
import com.inventionstudio.rig3d.CustomFormKinematics
import com.inventionstudio.rig3d.CustomFormNode
import com.inventionstudio.rig3d.CustomFormPresets
import com.inventionstudio.rig3d.EulerAngles
import com.inventionstudio.rig3d.HamptonFormsBuilder
import com.inventionstudio.rig3d.HamptonVolumeType
import com.inventionstudio.rig3d.IkSolver3D
import com.inventionstudio.rig3d.JointId
import com.inventionstudio.rig3d.JointRomConstraints
import com.inventionstudio.rig3d.JointWorldFrame
import com.inventionstudio.rig3d.ProjectedRigScene
import com.inventionstudio.rig3d.RigKinematics
import com.inventionstudio.rig3d.SolvedCustomForm3D
import com.inventionstudio.rig3d.SolvedRig3D
import com.inventionstudio.rig3d.Vec2
import com.inventionstudio.rig3d.Vec3
import com.inventionstudio.storage.FileStudioStorageRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object StudioColors {
    val PaperArchival = Color(0xFFF7F4EC)
    val StudioBg = Color(0xFF14171C)
    val PanelBg = Color(0xF21D2128)
    val PanelElevated = Color(0xFF262B34)
    val PanelBorder = Color(0xFF353C49)
    val TextPrimary = Color(0xFFF1F5F9)
    val TextMuted = Color(0xFF94A3B8)

    val ColEraseBlue = Color(0xFF2B6CB0)
    val HamptonRed = Color(0xFFD9534F)
    val HamptonViolet = Color(0xFF7C3AED)
    val HamptonTerracotta = Color(0xFFC05621)
    val HamptonGraphite = Color(0xFF1F2937)
    val BalancedGreen = Color(0xFF22C55E)
    val WarningAmber = Color(0xFFF59E0B)
    val TealForm = Color(0xFF0F766E)
}

enum class EditorScreenMode {
    SCENE_STUDIO,
    ASSET_EDITOR,
}

enum class SceneToolMode {
    NONE,
    PEN,
    ERASER,
    ADJUST,
    MOVE,
    ROTATE,
    SCALE,
}

enum class AssetToolMode {
    NONE,
    SCULPT,
    PULL_JOINT,
    PIVOT,
    MOVE,
    ROTATE,
    BEND,
}

enum class AssetEditTarget {
    JOINT,
    FORM,
}

class StudioController(
    storageRootPath: String,
    private val apiKeyProvider: ApiKeyProvider,
    private val scope: CoroutineScope,
    defaultStylusOnly: Boolean = true,
) {
    val storageRepository = FileStudioStorageRepository(storageRootPath)
    private val onlineRepository: AiMentorRepository = GeminiAiMentorRepository(apiKeyProvider)

    var screenMode by mutableStateOf(EditorScreenMode.SCENE_STUDIO)
        private set

    var savedCharacters by mutableStateOf(CharacterPresets.all)
        private set

    var savedCustomForms by mutableStateOf<List<CustomFormBlueprint>>(emptyList())
        private set

    var layerTree by mutableStateOf<List<StudioLayerItem>>(LayerTreeOps.defaultTree())
        private set

    var activeItemId by mutableStateOf<String?>("char_1")
        private set

    // Single clean scene view camera controlled by fingers (1-finger rotate, 2-finger pan, pinch zoom)
    var viewCamera by mutableStateOf(defaultSceneCamera())
        private set

    var sceneTool by mutableStateOf(SceneToolMode.PEN)
        private set

    var activeTransformAxis by mutableStateOf<TransformAxis?>(null)

    var selectedJoint by mutableStateOf<JointId?>(null)
    var selectedCustomJointId by mutableStateOf<String?>(null)

    // Interactive 🎯 Pick Part on Body mode (for anchoring a child sketch plane to any joint!)
    var pickingJointForSketchId by mutableStateOf<String?>(null)
        private set

    // Fusion 360 Flat Sketch Plane Edit mode (double-click a child sketch in Layers!)
    var editingFlatSketchId by mutableStateOf<String?>(null)
        private set
    private var savedViewBeforeFlat: CameraSpec? = null

    // Full-Screen Asset Editor state (uses exact same shell, rail, inspector & hierarchy!)
    var editingAssetDraft by mutableStateOf(CustomFormPresets.HamptonTorsoArms)
        private set
    var editingAssetTargetLayerId by mutableStateOf<String?>(null)
        private set
    var assetTool by mutableStateOf(AssetToolMode.SCULPT)
        private set
    var assetSelectedNodeId by mutableStateOf<String?>(CustomFormPresets.HamptonTorsoArms.nodes.getOrNull(2)?.id ?: "Ribcage")
        private set
    var assetEditTarget by mutableStateOf(AssetEditTarget.FORM)
        private set
    var assetMirrorLR by mutableStateOf(true)
    var assetPivotKeepVolumeStationary by mutableStateOf(true)
    var assetEditorCamera by mutableStateOf(
        CameraSpec(yawDeg = 28f, pitchDeg = 14f, distance = 7.4f, fovDeg = 38f, targetX = 0f, targetY = 0.5f, targetZ = 0f),
    )
        private set
    var solvedEditingAsset by mutableStateOf(CustomFormKinematics.solve(CustomFormPresets.HamptonTorsoArms))
        private set

    // UI Preferences
    var showFloorGrid by mutableStateOf(true)
    var showRailLabels by mutableStateOf(true) // User prefers Icons + Labels by default!
    var stylusOnlyMode by mutableStateOf(defaultStylusOnly)
    var rightDockExpanded by mutableStateOf(true)
    var inspectorExpanded by mutableStateOf(true)
    var layersExpanded by mutableStateOf(true)
    var zenFullscreenMode by mutableStateOf(false)

    // Floating Blender-style Radial Pie Menu state (opened by 1-finger double-tap or Asset Editor S-Pen button)
    var pieMenuScreenPos by mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)
    var lastStylusScreenPos by mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)
    var viewportSizePx by mutableStateOf(androidx.compose.ui.geometry.Size(2000f, 1200f))

    // Spring-loaded Left Rail hold ("clutch") state
    private var clutchSavedSceneTool: SceneToolMode? = null
    private var clutchSavedAssetTool: AssetToolMode? = null

    var viewportAspect by mutableFloatStateOf(
        ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH.toFloat() / ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT.toFloat(),
    )
        private set

    var solvedByCharId by mutableStateOf<Map<String, SolvedRig3D>>(emptyMap())
        private set
    var scenesByCharId by mutableStateOf<Map<String, ProjectedRigScene>>(emptyMap())
        private set
    var solvedByFormId by mutableStateOf<Map<String, SolvedCustomForm3D>>(emptyMap())
        private set

    var toastMessage by mutableStateOf<String?>(null)
        private set

    // Preserved Gemini API settings for future Turnaround / AI features
    var apiKeyConfigured by mutableStateOf(!apiKeyProvider.getApiKey().isNullOrBlank())
        private set
    var apiTestStatus by mutableStateOf<String?>(null)
        private set
    var isTestingApi by mutableStateOf(false)
        private set
    var selectedModelId by mutableStateOf(
        apiKeyProvider.getSelectedModelId() ?: GeminiAiMentorRepository.DEFAULT_MODEL_ID,
    )
        private set
    var availableModels by mutableStateOf<List<GeminiModelOption>>(emptyList())
        private set
    var isLoadingModels by mutableStateOf(false)
        private set

    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    private val undoStack = ArrayDeque<List<StudioLayerItem>>()
    private val redoStack = ArrayDeque<List<StudioLayerItem>>()
    private val assetUndoStack = ArrayDeque<CustomFormBlueprint>()
    private val assetRedoStack = ArrayDeque<CustomFormBlueprint>()
    private var idCounter by mutableIntStateOf(3)
    private var strokeCounter by mutableIntStateOf(1)
    private var toastJob: Job? = null
    private var previousNonEraserTool: SceneToolMode = SceneToolMode.PEN

    init {
        rebuildAll3DScenes()
        rebuildAssetEditorScene()
        scope.launch {
            refreshCharacters()
            refreshCustomForms()
        }
    }

    fun activeCamera(): CameraSpec =
        if (screenMode == EditorScreenMode.ASSET_EDITOR) assetEditorCamera else viewCamera

    fun blueprintForId(id: String): CharacterBlueprint =
        savedCharacters.firstOrNull { it.id == id }
            ?: CharacterPresets.byId(id)
            ?: CharacterPresets.Natural75

    fun activeItem(): StudioLayerItem? = LayerTreeOps.findById(layerTree, activeItemId)

    fun activeParentAsset(): StudioLayerItem? = LayerTreeOps.findParentAsset(layerTree, activeItemId)

    fun targetSketchLayer(): SketchLayerItem? {
        val act = activeItem()
        if (act is SketchLayerItem) return act
        return layerTree.filterIsInstance<SketchLayerItem>().lastOrNull()
    }

    fun targetChildSketchPlane(): ChildSketchPlaneItem? = activeItem() as? ChildSketchPlaneItem

    fun targetCharacterLayer(): Character3DLayerItem? {
        val act = activeItem()
        if (act is Character3DLayerItem) return act
        val parent = activeParentAsset()
        if (parent is Character3DLayerItem) return parent
        return layerTree.filterIsInstance<Character3DLayerItem>().lastOrNull()
    }

    fun targetCustomFormLayer(): CustomFormLayerItem? {
        val act = activeItem()
        if (act is CustomFormLayerItem) return act
        val parent = activeParentAsset()
        if (parent is CustomFormLayerItem) return parent
        return layerTree.filterIsInstance<CustomFormLayerItem>().lastOrNull()
    }

    fun availableJointIdsForAsset(asset: StudioLayerItem?): List<String> = when (asset) {
        is Character3DLayerItem -> listOf(
            JointId.CRANIUM.name,
            JointId.THORACIC.name,
            JointId.PELVIS_ROOT.name,
            JointId.SHOULDER_L.name,
            JointId.ELBOW_L.name,
            JointId.WRIST_L.name,
            JointId.SHOULDER_R.name,
            JointId.ELBOW_R.name,
            JointId.WRIST_R.name,
            JointId.KNEE_L.name,
            JointId.ANKLE_L.name,
            JointId.KNEE_R.name,
            JointId.ANKLE_R.name,
        )
        is CustomFormLayerItem -> asset.blueprint.nodes.map { it.id }
        else -> emptyList()
    }

    fun jointWorldFramesForAsset(asset: StudioLayerItem?): Map<String, JointWorldFrame> = when (asset) {
        is Character3DLayerItem -> solvedByCharId[asset.id]?.allJointWorldFrames(asset.scale) ?: emptyMap()
        is CustomFormLayerItem -> solvedByFormId[asset.id]?.framesByNodeId ?: emptyMap()
        else -> emptyMap()
    }

    fun resolveSketchPlaneFrame(sketch: ChildSketchPlaneItem): SketchPlaneWorldFrame? {
        val parent = LayerTreeOps.findById(layerTree, sketch.parentAssetId) ?: return null
        val frames = jointWorldFramesForAsset(parent)
        val jf = frames[sketch.anchorJointId] ?: frames.values.firstOrNull() ?: return null
        return SketchPlaneEngine.computePlaneWorldFrame(sketch, jf)
    }

    fun showToast(message: String, durationMs: Long = 1400L) {
        toastMessage = message
        toastJob?.cancel()
        toastJob = scope.launch {
            delay(durationMs)
            if (toastMessage == message) toastMessage = null
        }
    }

    fun dismissToast() {
        toastJob?.cancel()
        toastMessage = null
    }

    fun updateViewportAspect(aspect: Float) {
        if (aspect.isFinite() && aspect > 0.2f && kotlin.math.abs(aspect - viewportAspect) > 0.005f) {
            viewportAspect = aspect
            rebuildAll3DScenes()
        }
    }

    // ---- Left Rail Tool Selection (Tap Active Tool Again -> Deselect to NONE!) ----

    fun toggleSceneTool(tool: SceneToolMode) {
        pickingJointForSketchId = null
        if (sceneTool == tool) {
            sceneTool = SceneToolMode.NONE
            activeTransformAxis = null
            selectedJoint = null
            showToast("Deselected")
            return
        }
        if (tool == SceneToolMode.ERASER && sceneTool != SceneToolMode.ERASER) {
            previousNonEraserTool = sceneTool
        } else if (tool != SceneToolMode.ERASER) {
            previousNonEraserTool = tool
        }
        sceneTool = tool
        activeTransformAxis = when (tool) {
            SceneToolMode.MOVE -> TransformAxis.ALL
            SceneToolMode.ROTATE -> TransformAxis.Y
            SceneToolMode.SCALE -> TransformAxis.S
            else -> null
        }
        if (tool != SceneToolMode.ADJUST) {
            selectedJoint = null
        }
    }

    fun toggleAssetTool(tool: AssetToolMode) {
        assetTool = if (assetTool == tool) AssetToolMode.NONE else tool
        activeTransformAxis = when (assetTool) {
            AssetToolMode.MOVE -> TransformAxis.ALL
            AssetToolMode.ROTATE -> TransformAxis.Y // Default to Twist (Y) on Rotate!
            AssetToolMode.BEND -> TransformAxis.Z
            else -> null
        }
        if (assetTool == AssetToolMode.NONE) showToast("Deselected")
    }

    fun toggleZenFullscreen() {
        zenFullscreenMode = !zenFullscreenMode
        pieMenuScreenPos = null
        showToast(if (zenFullscreenMode) "Zen Mode ON · 2-finger 3× tap to restore" else "Zen Mode OFF")
    }

    fun openPieMenuAt(screenPos: androidx.compose.ui.geometry.Offset) {
        pieMenuScreenPos = screenPos
    }

    fun togglePieMenuAtStylus() {
        if (pieMenuScreenPos != null) {
            pieMenuScreenPos = null
        } else {
            pieMenuScreenPos = lastStylusScreenPos
                ?: androidx.compose.ui.geometry.Offset(viewportSizePx.width * 0.5f, viewportSizePx.height * 0.5f)
        }
    }

    fun dismissPieMenu() {
        pieMenuScreenPos = null
    }

    fun beginSceneToolClutch(tool: SceneToolMode) {
        if (clutchSavedSceneTool == null) {
            clutchSavedSceneTool = sceneTool
        }
        pickingJointForSketchId = null
        sceneTool = tool
        activeTransformAxis = when (tool) {
            SceneToolMode.MOVE -> TransformAxis.ALL
            SceneToolMode.ROTATE -> TransformAxis.Y
            SceneToolMode.SCALE -> TransformAxis.S
            else -> null
        }
        showToast("Hold: ${tool.name}")
    }

    fun endSceneToolClutch() {
        val prev = clutchSavedSceneTool ?: return
        clutchSavedSceneTool = null
        sceneTool = prev
        activeTransformAxis = when (prev) {
            SceneToolMode.MOVE -> TransformAxis.ALL
            SceneToolMode.ROTATE -> TransformAxis.Y
            SceneToolMode.SCALE -> TransformAxis.S
            else -> null
        }
    }

    fun beginAssetToolClutch(tool: AssetToolMode) {
        if (clutchSavedAssetTool == null) {
            clutchSavedAssetTool = assetTool
        }
        assetTool = tool
        showToast("Hold: ${tool.name}")
    }

    fun endAssetToolClutch() {
        val prev = clutchSavedAssetTool ?: return
        clutchSavedAssetTool = null
        assetTool = prev
    }

    fun deselectAll() {
        activeItemId = null
        sceneTool = SceneToolMode.NONE
        activeTransformAxis = null
        selectedJoint = null
        selectedCustomJointId = null
        pickingJointForSketchId = null
        showToast("Deselected")
    }

    fun toggleFloorGrid() {
        showFloorGrid = !showFloorGrid
        showToast(if (showFloorGrid) "Floor Grid ON" else "Floor Grid OFF")
    }

    // ---- Single Clean Finger-Navigated View (1-Finger Rotate, 2-Finger Pan, Pinch Zoom) ----

    fun orbitActiveView(deltaYawDeg: Float, deltaPitchDeg: Float) {
        if (screenMode == EditorScreenMode.ASSET_EDITOR) {
            assetEditorCamera = assetEditorCamera.copy(
                yawDeg = normalizeDeg(assetEditorCamera.yawDeg + deltaYawDeg),
                pitchDeg = (assetEditorCamera.pitchDeg + deltaPitchDeg).coerceIn(-80f, 80f),
                rollDeg = 0f,
            )
            return
        }
        if (editingFlatSketchId != null) {
            editingFlatSketchId = null
            savedViewBeforeFlat = null
        }
        viewCamera = viewCamera.copy(
            yawDeg = normalizeDeg(viewCamera.yawDeg + deltaYawDeg),
            pitchDeg = (viewCamera.pitchDeg + deltaPitchDeg).coerceIn(-80f, 80f),
            rollDeg = 0f,
        )
        rebuildAll3DScenes()
    }

    fun panActiveView(deltaCanvasX: Float, deltaCanvasY: Float, canvasW: Float, canvasH: Float) {
        val base = activeCamera()
        val cam = base.toOrbitCamera(viewportAspect)
        val deltaNorm = Vec2(
            x = -deltaCanvasX / canvasW.coerceAtLeast(1f),
            y = -deltaCanvasY / canvasH.coerceAtLeast(1f),
        )
        val worldDelta = cam.unprojectScreenDelta(deltaNorm, base.distance)
        val next = base.copy(
            targetX = (base.targetX + worldDelta.x).coerceIn(-16f, 16f),
            targetY = (base.targetY + worldDelta.y).coerceIn(-6f, 16f),
            targetZ = (base.targetZ + worldDelta.z).coerceIn(-16f, 16f),
        )
        if (screenMode == EditorScreenMode.ASSET_EDITOR) {
            assetEditorCamera = next
        } else {
            if (editingFlatSketchId != null) {
                editingFlatSketchId = null
                savedViewBeforeFlat = null
            }
            viewCamera = next
            rebuildAll3DScenes()
        }
    }

    fun zoomActiveView(zoomRatio: Float) {
        if (!zoomRatio.isFinite() || zoomRatio <= 0.05f) return
        val base = activeCamera()
        val next = base.copy(distance = (base.distance / zoomRatio).coerceIn(2.2f, 34f))
        if (screenMode == EditorScreenMode.ASSET_EDITOR) {
            assetEditorCamera = next
        } else {
            viewCamera = next
            rebuildAll3DScenes()
        }
    }

    fun resetActiveView() {
        if (screenMode == EditorScreenMode.ASSET_EDITOR) {
            assetEditorCamera = CameraSpec(yawDeg = 28f, pitchDeg = 14f, distance = 7.4f, fovDeg = 38f, targetX = 0f, targetY = 0.5f, targetZ = 0f)
        } else {
            editingFlatSketchId = null
            savedViewBeforeFlat = null
            viewCamera = defaultSceneCamera()
            rebuildAll3DScenes()
        }
        showToast("Reset View")
    }

    // ---- Fusion 360 Child Sketch Plane Operations ----

    fun addChildSketchToAsset(parentAssetId: String) {
        val parent = LayerTreeOps.findById(layerTree, parentAssetId) ?: return
        val defaultJoint = when (parent) {
            is Character3DLayerItem -> JointId.CRANIUM.name
            is CustomFormLayerItem -> parent.blueprint.nodes.firstOrNull()?.id ?: "Root"
            else -> return
        }
        val n = idCounter++
        val newSketch = ChildSketchPlaneItem(
            id = "csketch_$n",
            name = "Sketch Plane $n",
            visible = true,
            opacity = 0.96f,
            parentAssetId = parentAssetId,
            anchorJointId = defaultJoint,
            relPos = Vec3(0f, 0f, 0.44f),
        )
        commitTreeChange(LayerTreeOps.addChildSketch(layerTree, parentAssetId, newSketch))
        activeItemId = newSketch.id
        pickingJointForSketchId = newSketch.id
        showToast("Tap any glowing body part to anchor ${newSketch.name}!")
    }

    fun startPickJointForSketch(sketchId: String) {
        pickingJointForSketchId = if (pickingJointForSketchId == sketchId) null else sketchId
        if (pickingJointForSketchId != null) {
            showToast("Tap any glowing joint on the 3D asset with S-Pen")
        }
    }

    fun assignSketchAnchorJoint(sketchId: String, jointId: String) {
        pickingJointForSketchId = null
        commitTreeChange(
            LayerTreeOps.updateById(layerTree, sketchId) { item ->
                if (item is ChildSketchPlaneItem) item.copy(anchorJointId = jointId) else item
            },
        )
        showToast("Anchored to $jointId")
    }

    fun enterSketchFlatEdit(sketchId: String) {
        val sketch = LayerTreeOps.findById(layerTree, sketchId) as? ChildSketchPlaneItem ?: return
        val plane = resolveSketchPlaneFrame(sketch) ?: return
        if (editingFlatSketchId == null) {
            savedViewBeforeFlat = viewCamera
        }
        activeItemId = sketch.id
        pickingJointForSketchId = null
        editingFlatSketchId = sketch.id
        viewCamera = SketchPlaneEngine.computeLookAtPlaneCamera(plane)
        sceneTool = SceneToolMode.PEN
        rebuildAll3DScenes()
        showToast("Flat Edit: ${sketch.name} (${sketch.anchorJointId}) — Draw with S-Pen!")
    }

    fun exitSketchFlatEdit() {
        editingFlatSketchId = null
        savedViewBeforeFlat?.let {
            viewCamera = it
            savedViewBeforeFlat = null
        }
        rebuildAll3DScenes()
        showToast("Finished Sketch — back to 3D view")
    }

    fun setSketchPlaneOrientationPreset(sketchId: String, preset: String) {
        val sketch = LayerTreeOps.findById(layerTree, sketchId) as? ChildSketchPlaneItem ?: return
        val parent = LayerTreeOps.findById(layerTree, sketch.parentAssetId)
        val frames = jointWorldFramesForAsset(parent)
        val jf = frames[sketch.anchorJointId] ?: frames.values.firstOrNull()
        val (nextPos, nextRot) = when (preset) {
            "front" -> Vec3(0f, 0f, 0.44f) to EulerAngles(0f, 0f, 0f)
            "side" -> Vec3(0.48f, 0f, 0f) to EulerAngles(0f, 90f, 0f)
            "top" -> Vec3(0f, 0.52f, 0f) to EulerAngles(-90f, 0f, 0f)
            "view" -> {
                val rot = if (jf != null) {
                    SketchPlaneEngine.alignPlaneRotationToCamera(jf, viewCamera.toOrbitCamera(viewportAspect))
                } else {
                    sketch.relRot
                }
                sketch.relPos to rot
            }
            else -> return
        }
        commitTreeChange(
            LayerTreeOps.updateById(layerTree, sketchId) { item ->
                if (item is ChildSketchPlaneItem) item.copy(relPos = nextPos, relRot = nextRot) else item
            },
        )
        showToast("Plane orientation: $preset")
    }

    fun addPlaneStrokeUV(sketchId: String, us: FloatArray, vs: FloatArray, pressures: FloatArray) {
        if (us.isEmpty()) return
        val sk = LayerTreeOps.findById(layerTree, sketchId) as? ChildSketchPlaneItem ?: return
        if (sk.locked) {
            showToast("${sk.name} is locked")
            return
        }
        val stroke = PlaneStrokeUV(
            id = "ps_${currentEpochMillis()}_${strokeCounter++}",
            us = us,
            vs = vs,
            pressures = pressures,
        )
        commitTreeChange(
            LayerTreeOps.updateById(layerTree, sketchId) { item ->
                if (item is ChildSketchPlaneItem) item.copy(planeStrokes = item.planeStrokes + stroke, visible = true) else item
            },
        )
    }

    fun erasePlaneStrokeAtUV(sketchId: String, u: Float, v: Float, radiusUV: Float = 0.10f) {
        val sketch = LayerTreeOps.findById(layerTree, sketchId) as? ChildSketchPlaneItem ?: return
        if (sketch.locked) return
        val rSq = radiusUV * radiusUV
        val remaining = sketch.planeStrokes.filterNot { st ->
            var hit = false
            for (i in 0 until st.pointCount) {
                val du = st.us[i] - u
                val dv = st.vs[i] - v
                if (du * du + dv * dv <= rSq) {
                    hit = true
                    break
                }
            }
            hit
        }
        if (remaining.size != sketch.planeStrokes.size) {
            commitTreeChange(
                LayerTreeOps.updateById(layerTree, sketchId) { item ->
                    if (item is ChildSketchPlaneItem) item.copy(planeStrokes = remaining) else item
                },
            )
        }
    }

    fun clearActiveSketchStrokes() {
        when (val act = activeItem()) {
            is ChildSketchPlaneItem -> {
                if (act.planeStrokes.isEmpty()) return
                commitTreeChange(
                    LayerTreeOps.updateById(layerTree, act.id) {
                        if (it is ChildSketchPlaneItem) it.copy(planeStrokes = emptyList()) else it
                    },
                )
                showToast("Cleared ${act.name}")
            }
            is SketchLayerItem -> {
                if (act.strokes.isEmpty()) return
                commitTreeChange(
                    LayerTreeOps.updateById(layerTree, act.id) {
                        if (it is SketchLayerItem) it.copy(strokes = emptyList()) else it
                    },
                )
                showToast("Cleared ${act.name}")
            }
            else -> Unit
        }
    }

    // ---- Direct Unity Inspector & Gizmo Transform Setters ----

    fun updateActiveItemLive(transform: (StudioLayerItem) -> StudioLayerItem) {
        val id = activeItemId ?: return
        layerTree = LayerTreeOps.updateById(layerTree, id, transform)
        rebuildAll3DScenes()
    }

    fun setCharacterTransform(
        charId: String,
        pos: Vec3? = null,
        rootRot: EulerAngles? = null,
        scale: Float? = null,
    ) {
        layerTree = LayerTreeOps.updateById(layerTree, charId) { item ->
            if (item is Character3DLayerItem) {
                val nextPose = item.pose.copy(
                    rootPosition = pos ?: item.pose.rootPosition,
                    jointRotations = if (rootRot != null) {
                        item.pose.jointRotations + (JointId.PELVIS_ROOT to JointRomConstraints.clamp(JointId.PELVIS_ROOT, rootRot))
                    } else item.pose.jointRotations,
                )
                item.copy(pose = nextPose, scale = (scale ?: item.scale).coerceIn(0.25f, 3.5f))
            } else item
        }
        rebuildAll3DScenes()
    }

    fun setCustomFormTransform(
        formId: String,
        pos: Vec3? = null,
        rot: EulerAngles? = null,
        scale: Float? = null,
    ) {
        layerTree = LayerTreeOps.updateById(layerTree, formId) { item ->
            if (item is CustomFormLayerItem) {
                item.copy(
                    rootPosition = pos ?: item.rootPosition,
                    rootRotation = rot ?: item.rootRotation,
                    scale = (scale ?: item.scale).coerceIn(0.2f, 4.0f),
                )
            } else item
        }
        rebuildAll3DScenes()
    }

    fun setCustomFormJointRotation(formId: String, nodeId: String, euler: EulerAngles) {
        layerTree = LayerTreeOps.updateById(layerTree, formId) { item ->
            if (item is CustomFormLayerItem) {
                item.copy(jointRotOverrides = item.jointRotOverrides + (nodeId to euler))
            } else item
        }
        rebuildAll3DScenes()
    }

    fun setChildSketchRelativeTransform(
        sketchId: String,
        relPos: Vec3? = null,
        relRot: EulerAngles? = null,
        relScale: Float? = null,
    ) {
        layerTree = LayerTreeOps.updateById(layerTree, sketchId) { item ->
            if (item is ChildSketchPlaneItem) {
                item.copy(
                    relPos = relPos ?: item.relPos,
                    relRot = relRot ?: item.relRot,
                    relScale = (relScale ?: item.relScale).coerceIn(0.2f, 4.0f),
                )
            } else item
        }
    }

    fun setStandaloneSketchTransform(sketchId: String, transform: LayerTransform) {
        layerTree = LayerTreeOps.updateById(layerTree, sketchId) { item ->
            if (item is SketchLayerItem) item.copy(transform = transform) else item
        }
    }

    fun setSelectedCharacterJointRotation(charId: String, jointId: JointId, euler: EulerAngles) {
        val charLayer = LayerTreeOps.findById(layerTree, charId) as? Character3DLayerItem ?: return
        if (charLayer.locked || jointId in charLayer.lockedJoints) {
            showToast("${jointId.name} is locked")
            return
        }
        val clamped = JointRomConstraints.clamp(jointId, euler)
        layerTree = LayerTreeOps.updateById(layerTree, charId) { item ->
            if (item is Character3DLayerItem) {
                item.copy(pose = item.pose.copy(jointRotations = item.pose.jointRotations + (jointId to clamped)))
            } else item
        }
        rebuildAll3DScenes()
    }

    fun toggleCharacterJointLocked(charId: String, jointId: JointId) {
        val charLayer = LayerTreeOps.findById(layerTree, charId) as? Character3DLayerItem ?: return
        val nextLocked = if (jointId in charLayer.lockedJoints) {
            charLayer.lockedJoints - jointId
        } else {
            charLayer.lockedJoints + jointId
        }
        commitTreeChange(
            LayerTreeOps.updateById(layerTree, charId) { item ->
                if (item is Character3DLayerItem) item.copy(lockedJoints = nextLocked) else item
            },
        )
        showToast(if (jointId in nextLocked) "Locked joint ${jointId.name}" else "Unlocked joint ${jointId.name}")
    }

    fun lockAssetSubtree(parentId: String, lockChildrenToo: Boolean) {
        val parent = LayerTreeOps.findById(layerTree, parentId) ?: return
        val nextLocked = !parent.locked
        commitTreeChange(
            LayerTreeOps.updateById(layerTree, parentId) { item ->
                when (item) {
                    is Character3DLayerItem -> item.copy(
                        locked = nextLocked,
                        children = if (lockChildrenToo) item.children.map { it.copy(locked = nextLocked) } else item.children,
                    )
                    is CustomFormLayerItem -> item.copy(
                        locked = nextLocked,
                        children = if (lockChildrenToo) item.children.map { it.copy(locked = nextLocked) } else item.children,
                    )
                    else -> item
                }
            },
        )
        showToast(
            when {
                lockChildrenToo && nextLocked -> "Locked ${parent.name} & children"
                lockChildrenToo && !nextLocked -> "Unlocked ${parent.name} & children"
                nextLocked -> "Locked parent ${parent.name}"
                else -> "Unlocked parent ${parent.name}"
            },
        )
    }

    /** Reparents a standalone 2D Sketch as a Fusion 360 Child Sketch Plane under [targetParentId]. */
    fun reparentStandaloneSketchAsChild(sketchId: String, targetParentId: String) {
        val sk = LayerTreeOps.findById(layerTree, sketchId) as? SketchLayerItem ?: return
        val parent = LayerTreeOps.findById(layerTree, targetParentId) ?: return
        val defaultJoint = availableJointIdsForAsset(parent).firstOrNull() ?: return
        val childPlane = ChildSketchPlaneItem(
            id = "csketch_${idCounter++}",
            name = sk.name,
            visible = sk.visible,
            locked = sk.locked,
            opacity = sk.opacity,
            parentAssetId = parent.id,
            anchorJointId = defaultJoint,
            relPos = Vec3(0f, 0f, 0.44f),
        )
        val withoutOld = layerTree.filterNot { it.id == sketchId }
        val next = LayerTreeOps.addChildSketch(withoutOld, parent.id, childPlane)
        commitTreeChange(next)
        activeItemId = childPlane.id
        pickingJointForSketchId = childPlane.id
        showToast("Moved \"${sk.name}\" under ${parent.name} — tap a joint!")
    }

    /** Moves an existing Child Sketch Plane to another parent Character or Custom Form. */
    fun reparentChildSketchToAsset(childId: String, newParentId: String) {
        val child = LayerTreeOps.findById(layerTree, childId) as? ChildSketchPlaneItem ?: return
        if (child.parentAssetId == newParentId) return
        val newParent = LayerTreeOps.findById(layerTree, newParentId) ?: return
        val defaultJoint = availableJointIdsForAsset(newParent).firstOrNull() ?: return
        val stripped = LayerTreeOps.deleteById(layerTree, childId)
        val moved = child.copy(parentAssetId = newParentId, anchorJointId = defaultJoint)
        commitTreeChange(LayerTreeOps.addChildSketch(stripped, newParentId, moved))
        activeItemId = moved.id
        showToast("Moved \"${child.name}\" to ${newParent.name}")
    }

    /** Detaches a Child Sketch Plane back to a top-level standalone 2D Sketch layer. */
    fun detachChildSketchToTopLevel(childId: String) {
        val child = LayerTreeOps.findById(layerTree, childId) as? ChildSketchPlaneItem ?: return
        val stripped = LayerTreeOps.deleteById(layerTree, childId)
        val topSketch = SketchLayerItem(
            id = "sketch_${idCounter++}",
            name = child.name,
            visible = child.visible,
            locked = child.locked,
            opacity = child.opacity,
        )
        commitTreeChange(stripped + topSketch)
        activeItemId = topSketch.id
        showToast("Detached \"${child.name}\" to top-level 2D Sketch")
    }

    fun resetActiveItemTransform() {
        val act = activeItem() ?: return
        commitTreeChange(
            LayerTreeOps.updateById(layerTree, act.id) { item ->
                when (item) {
                    is Character3DLayerItem -> item.copy(
                        scale = 1f,
                        pose = item.pose.copy(
                            rootPosition = Vec3.ZERO,
                            jointRotations = item.pose.jointRotations - JointId.PELVIS_ROOT,
                        ),
                    )
                    is CustomFormLayerItem -> item.copy(
                        rootPosition = Vec3(0f, 1.8f, 0f),
                        rootRotation = EulerAngles.ZERO,
                        scale = 1f,
                    )
                    is ChildSketchPlaneItem -> item.copy(
                        relPos = Vec3(0f, 0f, 0.44f),
                        relRot = EulerAngles.ZERO,
                        relScale = 1f,
                    )
                    is SketchLayerItem -> item.copy(transform = LayerTransform())
                }
            },
        )
        showToast("Reset transform: ${act.name}")
    }

    // ---- S-Pen Gizmo Dragging (Axis-Constrained Move / Rotate / Scale) ----

    fun dragActiveItemByGizmo(deltaCanvasX: Float, deltaCanvasY: Float, canvasW: Float, canvasH: Float) {
        val act = activeItem() ?: return
        if (act.locked) return
        val axis = activeTransformAxis
        val dxWorld = deltaCanvasX * 0.008f
        val dyWorld = -deltaCanvasY * 0.008f

        when (sceneTool) {
            SceneToolMode.MOVE -> when (act) {
                is Character3DLayerItem -> {
                    val p = act.pose.rootPosition
                    val next = when (axis) {
                        TransformAxis.X -> p.copy(x = (p.x + dxWorld).coerceIn(-12f, 12f))
                        TransformAxis.Y -> p.copy(y = (p.y + dyWorld).coerceIn(-6f, 10f))
                        TransformAxis.Z -> p.copy(z = (p.z + dxWorld).coerceIn(-12f, 12f))
                        else -> Vec3((p.x + dxWorld).coerceIn(-12f, 12f), (p.y + dyWorld).coerceIn(-6f, 10f), p.z)
                    }
                    setCharacterTransform(act.id, pos = next)
                }
                is CustomFormLayerItem -> {
                    val p = act.rootPosition
                    val next = when (axis) {
                        TransformAxis.X -> p.copy(x = (p.x + dxWorld).coerceIn(-12f, 12f))
                        TransformAxis.Y -> p.copy(y = (p.y + dyWorld).coerceIn(-6f, 10f))
                        TransformAxis.Z -> p.copy(z = (p.z + dxWorld).coerceIn(-12f, 12f))
                        else -> Vec3((p.x + dxWorld).coerceIn(-12f, 12f), (p.y + dyWorld).coerceIn(-6f, 10f), p.z)
                    }
                    setCustomFormTransform(act.id, pos = next)
                }
                is ChildSketchPlaneItem -> {
                    val p = act.relPos
                    val next = when (axis) {
                        TransformAxis.X -> p.copy(x = (p.x + dxWorld * 0.7f).coerceIn(-5f, 5f))
                        TransformAxis.Y -> p.copy(y = (p.y + dyWorld * 0.7f).coerceIn(-5f, 5f))
                        TransformAxis.Z -> p.copy(z = (p.z + dxWorld * 0.7f).coerceIn(-5f, 5f))
                        else -> Vec3((p.x + dxWorld * 0.7f).coerceIn(-5f, 5f), (p.y + dyWorld * 0.7f).coerceIn(-5f, 5f), p.z)
                    }
                    setChildSketchRelativeTransform(act.id, relPos = next)
                }
                is SketchLayerItem -> {
                    val t = act.transform
                    val nx = if (axis == TransformAxis.Y) t.offsetX else (t.offsetX + deltaCanvasX).coerceIn(-canvasW, canvasW)
                    val ny = if (axis == TransformAxis.X) t.offsetY else (t.offsetY + deltaCanvasY).coerceIn(-canvasH, canvasH)
                    setStandaloneSketchTransform(act.id, t.copy(offsetX = nx, offsetY = ny))
                }
            }

            SceneToolMode.ROTATE -> {
                val chosen = axis?.takeIf { it == TransformAxis.X || it == TransformAxis.Y || it == TransformAxis.Z } ?: TransformAxis.Y
                val dDeg = deltaCanvasX * 0.38f
                val dPitch = deltaCanvasY * 0.34f
                when (act) {
                    is Character3DLayerItem -> {
                        val cur = act.pose.rotationFor(JointId.PELVIS_ROOT)
                        val next = when (chosen) {
                            TransformAxis.X -> cur.copy(pitchDeg = (cur.pitchDeg + dPitch).coerceIn(-85f, 85f))
                            TransformAxis.Z -> cur.copy(rollDeg = normalizeDeg(cur.rollDeg + dDeg))
                            else -> cur.copy(yawDeg = normalizeDeg(cur.yawDeg + dDeg))
                        }
                        setCharacterTransform(act.id, rootRot = next)
                    }
                    is CustomFormLayerItem -> {
                        val cur = act.rootRotation
                        val next = when (chosen) {
                            TransformAxis.X -> cur.copy(pitchDeg = (cur.pitchDeg + dPitch).coerceIn(-85f, 85f))
                            TransformAxis.Z -> cur.copy(rollDeg = normalizeDeg(cur.rollDeg + dDeg))
                            else -> cur.copy(yawDeg = normalizeDeg(cur.yawDeg + dDeg))
                        }
                        setCustomFormTransform(act.id, rot = next)
                    }
                    is ChildSketchPlaneItem -> {
                        val cur = act.relRot
                        val next = when (chosen) {
                            TransformAxis.X -> cur.copy(pitchDeg = (cur.pitchDeg + dPitch).coerceIn(-90f, 90f))
                            TransformAxis.Z -> cur.copy(rollDeg = normalizeDeg(cur.rollDeg + dDeg))
                            else -> cur.copy(yawDeg = normalizeDeg(cur.yawDeg + dDeg))
                        }
                        setChildSketchRelativeTransform(act.id, relRot = next)
                    }
                    is SketchLayerItem -> {
                        val t = act.transform
                        setStandaloneSketchTransform(act.id, t.copy(rotationDeg = normalizeDeg(t.rotationDeg + dDeg)))
                    }
                }
            }

            SceneToolMode.SCALE -> {
                val factor = (1f + (deltaCanvasX - deltaCanvasY) * 0.0028f).coerceIn(0.85f, 1.15f)
                when (act) {
                    is Character3DLayerItem -> setCharacterTransform(act.id, scale = act.scale * factor)
                    is CustomFormLayerItem -> setCustomFormTransform(act.id, scale = act.scale * factor)
                    is ChildSketchPlaneItem -> setChildSketchRelativeTransform(act.id, relScale = act.relScale * factor)
                    is SketchLayerItem -> setStandaloneSketchTransform(
                        act.id,
                        act.transform.copy(scale = (act.transform.scale * factor).coerceIn(0.2f, 4.0f)),
                    )
                }
            }

            else -> Unit
        }
    }

    // ---- Assets Library -> Scene & Full-Screen Asset Editor ----

    fun addCharacterAssetToScene(blueprint: CharacterBlueprint) {
        val n = idCounter++
        val count = layerTree.count { it is Character3DLayerItem }
        val xShift = when (count % 3) {
            1 -> 2.3f
            2 -> -2.3f
            else -> 0f
        }
        val charItem = Character3DLayerItem(
            id = "char_$n",
            name = "Character ${count + 1}",
            visible = true,
            opacity = 0.80f,
            blueprintId = blueprint.id,
            pose = frontFacingNeutralPose(blueprint).copy(rootPosition = Vec3(xShift, 0f, 0f)),
            showBaseForms = true,
            expanded = true,
        )
        commitTreeChange(layerTree + charItem)
        activeItemId = charItem.id
        showToast("Added ${blueprint.name}")
    }

    fun addCustomFormAssetToScene(blueprint: CustomFormBlueprint) {
        val n = idCounter++
        val formItem = CustomFormLayerItem(
            id = "form_$n",
            name = blueprint.name,
            visible = true,
            opacity = 0.88f,
            blueprint = blueprint,
            rootPosition = Vec3(2.0f, 2.0f, 0f),
            expanded = true,
        )
        commitTreeChange(layerTree + formItem)
        activeItemId = formItem.id
        showToast("Added ${blueprint.name}")
    }

    fun addStandalone2DSketch() {
        val n = idCounter++
        val sk = SketchLayerItem(id = "sketch_$n", name = "2D Sketch $n", visible = true, opacity = 1f)
        commitTreeChange(layerTree + sk)
        activeItemId = sk.id
        sceneTool = SceneToolMode.PEN
        showToast("Added ${sk.name}")
    }

    fun openAssetInFullScreenEditor(blueprint: CustomFormBlueprint, targetLayerId: String? = null) {
        assetUndoStack.clear()
        editingAssetDraft = blueprint.copy(nodes = blueprint.nodes.map { it.coerced() })
        editingAssetTargetLayerId = targetLayerId
        assetSelectedNodeId = editingAssetDraft.nodes.firstOrNull { it.parentId != null }?.id
            ?: editingAssetDraft.nodes.firstOrNull()?.id
        assetTool = AssetToolMode.SCULPT
        screenMode = EditorScreenMode.ASSET_EDITOR
        rebuildAssetEditorScene()
        showToast("Asset Editor: ${blueprint.name}")
    }

    fun createNewCustomAssetInEditor(starter: CustomFormBlueprint = CustomFormPresets.HamptonTorsoArms) {
        val freshId = "asset_${currentEpochMillis()}"
        openAssetInFullScreenEditor(
            blueprint = starter.copy(id = freshId, name = "Custom ${starter.name}", category = "Custom"),
            targetLayerId = null,
        )
    }

    fun exitAssetEditorWithoutSaving() {
        screenMode = EditorScreenMode.SCENE_STUDIO
        showToast("Returned to Scene Studio")
    }

    fun saveAssetEditorAndReturn(addToSceneIfNew: Boolean = true) {
        val clean = editingAssetDraft.copy(
            name = editingAssetDraft.name.trim().ifEmpty { "Custom Asset" },
            category = "Custom",
            nodes = editingAssetDraft.nodes.map { it.coerced() },
        )
        val savedId = if (clean.id.startsWith("form_")) "asset_${currentEpochMillis()}" else clean.id
        val toSave = clean.copy(id = savedId)

        savedCustomForms = (savedCustomForms.filterNot { it.id == toSave.id } + toSave)
            .sortedBy { it.name.lowercase() }
        scope.launch {
            runCatching { storageRepository.saveCustomForm(toSave) }
        }

        val targetId = editingAssetTargetLayerId
        if (targetId != null) {
            commitTreeChange(
                LayerTreeOps.updateById(layerTree, targetId) { item ->
                    if (item is CustomFormLayerItem) item.copy(name = toSave.name, blueprint = toSave) else item
                },
            )
            activeItemId = targetId
        } else if (addToSceneIfNew) {
            addCustomFormAssetToScene(toSave)
        }

        screenMode = EditorScreenMode.SCENE_STUDIO
        showToast("Saved asset: ${toSave.name}")
    }

    fun loadAssetEditorStarter(starter: CustomFormBlueprint) {
        pushAssetUndo()
        editingAssetDraft = starter.copy(
            id = editingAssetDraft.id,
            name = starter.name,
            nodes = starter.nodes.map { it.coerced() },
        )
        assetSelectedNodeId = editingAssetDraft.nodes.firstOrNull { it.parentId != null }?.id
            ?: editingAssetDraft.nodes.firstOrNull()?.id
        rebuildAssetEditorScene()
        showToast("Loaded starter: ${starter.name}")
    }

    fun setEditingAssetName(name: String) {
        editingAssetDraft = editingAssetDraft.copy(name = name)
    }

    fun selectAssetNode(nodeId: String?, target: AssetEditTarget? = null) {
        val prevId = assetSelectedNodeId
        val prevTarget = assetEditTarget
        assetSelectedNodeId = nodeId
        if (target != null) assetEditTarget = target
        if (nodeId != null && target != null && (prevId != nodeId || prevTarget != target)) {
            val nm = editingAssetDraft.nodes.firstOrNull { it.id == nodeId }?.name ?: nodeId
            showToast(if (target == AssetEditTarget.JOINT) "Joint · $nm" else "Form · $nm", durationMs = 950L)
        }
    }

    fun setAssetTarget(target: AssetEditTarget) {
        val changed = assetEditTarget != target
        assetEditTarget = target
        if (changed) {
            val nm = selectedAssetNode()?.name ?: return
            showToast(if (target == AssetEditTarget.JOINT) "Editing Joint · $nm" else "Editing Form · $nm", durationMs = 950L)
        }
    }

    fun selectedAssetNode(): CustomFormNode? =
        editingAssetDraft.nodes.firstOrNull { it.id == assetSelectedNodeId }

    fun pushAssetUndo() {
        assetUndoStack.addLast(editingAssetDraft)
        if (assetUndoStack.size > 40) assetUndoStack.removeFirst()
        assetRedoStack.clear()
    }

    /**
     * World-position-preserving hierarchical reparenting inside the Asset Editor!
     * Safely rejects cycles (cannot reparent a node under itself or its own descendants).
     */
    fun reparentAssetNode(nodeId: String, newParentId: String) {
        val nodes = editingAssetDraft.nodes
        val node = nodes.firstOrNull { it.id == nodeId } ?: return
        if (node.locked) {
            showToast("${node.name} is locked")
            return
        }
        if (node.parentId == null || node.parentId == newParentId || nodeId == newParentId) return
        if (isAssetDescendant(newParentId, ancestorId = nodeId)) {
            showToast("Cannot parent under own child")
            return
        }
        val oldFrames = solvedEditingAsset.framesByNodeId
        val nodeWorldPos = oldFrames[nodeId]?.position
        val newParentFrame = oldFrames[newParentId]
        val (nx, ny, nz) = if (nodeWorldPos != null && newParentFrame != null) {
            val delta = nodeWorldPos - newParentFrame.position
            Triple(
                delta.dot(newParentFrame.right).coerceIn(-5f, 5f),
                delta.dot(newParentFrame.up).coerceIn(-5f, 5f),
                delta.dot(newParentFrame.forward).coerceIn(-5f, 5f),
            )
        } else {
            Triple(node.offsetX, node.offsetY, node.offsetZ)
        }

        pushAssetUndo()
        val updated = nodes.map { nd ->
            if (nd.id == nodeId) nd.copy(parentId = newParentId, offsetX = nx, offsetY = ny, offsetZ = nz) else nd
        }
        // Topological sort so parents always precede children during kinematic solve!
        editingAssetDraft = editingAssetDraft.copy(nodes = topologicalSortAssetNodes(updated))
        rebuildAssetEditorScene()
        showToast("${node.name} → child of $newParentId")
    }

    fun indentAssetNode(nodeId: String) {
        val ordered = orderedAssetNodesWithDepth()
        val idx = ordered.indexOfFirst { it.first.id == nodeId }
        if (idx <= 0) return
        val candidate = ordered[idx - 1].first
        reparentAssetNode(nodeId, candidate.id)
    }

    fun unindentAssetNode(nodeId: String) {
        val node = editingAssetDraft.nodes.firstOrNull { it.id == nodeId } ?: return
        val parent = editingAssetDraft.nodes.firstOrNull { it.id == node.parentId } ?: return
        val grandParentId = parent.parentId ?: return
        reparentAssetNode(nodeId, grandParentId)
    }

    fun toggleAssetSubtreeLocked(nodeId: String) {
        val target = editingAssetDraft.nodes.firstOrNull { it.id == nodeId } ?: return
        pushAssetUndo()
        val nextLocked = !target.locked
        val subtree = mutableSetOf(nodeId)
        var added = true
        while (added) {
            added = false
            for (n in editingAssetDraft.nodes) {
                if (n.parentId in subtree && n.id !in subtree) {
                    subtree.add(n.id)
                    added = true
                }
            }
        }
        editingAssetDraft = editingAssetDraft.copy(
            nodes = editingAssetDraft.nodes.map { nd ->
                if (nd.id in subtree) nd.copy(locked = nextLocked) else nd
            },
        )
        showToast(if (nextLocked) "Locked ${target.name} & children" else "Unlocked ${target.name} & children")
    }

    fun orderedAssetNodesWithDepth(): List<Pair<CustomFormNode, Int>> {
        val nodes = editingAssetDraft.nodes
        val byParent = nodes.groupBy { it.parentId }
        val result = ArrayList<Pair<CustomFormNode, Int>>(nodes.size)
        val visited = HashSet<String>()
        fun dfs(parentId: String?, depth: Int) {
            for (n in byParent[parentId].orEmpty()) {
                if (visited.add(n.id)) {
                    result.add(n to depth)
                    dfs(n.id, depth + 1)
                }
            }
        }
        dfs(null, 0)
        for (n in nodes) {
            if (visited.add(n.id)) result.add(n to 0)
        }
        return result
    }

    fun validAssetParentCandidates(nodeId: String): List<CustomFormNode> =
        editingAssetDraft.nodes.filter { cand ->
            cand.id != nodeId && !isAssetDescendant(cand.id, ancestorId = nodeId)
        }

    private fun isAssetDescendant(candidateId: String, ancestorId: String): Boolean {
        val byId = editingAssetDraft.nodes.associateBy { it.id }
        var cur = byId[candidateId]?.parentId
        var guard = 0
        while (cur != null && guard++ < 64) {
            if (cur == ancestorId) return true
            cur = byId[cur]?.parentId
        }
        return false
    }

    private fun topologicalSortAssetNodes(nodes: List<CustomFormNode>): List<CustomFormNode> {
        val byParent = nodes.groupBy { it.parentId }
        val out = ArrayList<CustomFormNode>(nodes.size)
        val visited = HashSet<String>()
        fun walk(pid: String?) {
            for (n in byParent[pid].orEmpty()) {
                if (visited.add(n.id)) {
                    out.add(n)
                    walk(n.id)
                }
            }
        }
        walk(null)
        for (n in nodes) {
            if (visited.add(n.id)) out.add(n)
        }
        return out
    }

    fun pullOutNewAssetChildJoint(parentId: String): String {
        pushAssetUndo()
        val idx = editingAssetDraft.nodes.size
        val newId = "Part_$idx"
        val child = CustomFormNode(
            id = newId,
            name = newId,
            parentId = parentId,
            offsetX = 0.45f,
            offsetY = 0.35f,
            offsetZ = 0f,
            shape = HamptonVolumeType.CYLINDER,
            width = 0.42f,
            length = 1.05f,
            depth = 0.42f,
            topTaper = 0.90f,
            bottomTaper = 0.72f,
        )
        val nextNodes = editingAssetDraft.nodes.toMutableList()
        nextNodes.add(child)
        if (assetMirrorLR) {
            val mirrorParent = nextNodes.firstOrNull { it.mirrorOf == parentId }?.id ?: parentId
            nextNodes.add(
                child.copy(
                    id = "${newId}_M",
                    name = "${newId}_M",
                    parentId = mirrorParent,
                    offsetX = -child.offsetX,
                    mirrorOf = newId,
                ),
            )
        }
        editingAssetDraft = editingAssetDraft.copy(nodes = nextNodes)
        assetSelectedNodeId = newId
        rebuildAssetEditorScene()
        return newId
    }

    fun updateAssetNode(nodeId: String, mutate: (CustomFormNode) -> CustomFormNode) {
        val target = editingAssetDraft.nodes.firstOrNull { it.id == nodeId } ?: return
        if (target.locked) {
            showToast("${target.name} is locked")
            return
        }
        val updatedTarget = mutate(target).coerced()
        val mirrorPartnerId = if (assetMirrorLR) {
            editingAssetDraft.nodes.firstOrNull { it.mirrorOf == nodeId || target.mirrorOf == it.id }?.id
        } else null

        editingAssetDraft = editingAssetDraft.copy(
            nodes = editingAssetDraft.nodes.map { nd ->
                when (nd.id) {
                    nodeId -> updatedTarget
                    mirrorPartnerId -> if (nd.locked) nd else nd.copy(
                        offsetX = -updatedTarget.offsetX,
                        offsetY = updatedTarget.offsetY,
                        offsetZ = updatedTarget.offsetZ,
                        rotXDeg = updatedTarget.rotXDeg,
                        rotYDeg = -updatedTarget.rotYDeg,
                        rotZDeg = -updatedTarget.rotZDeg,
                        shape = updatedTarget.shape,
                        width = updatedTarget.width,
                        length = updatedTarget.length,
                        depth = updatedTarget.depth,
                        topTaper = updatedTarget.topTaper,
                        bottomTaper = updatedTarget.bottomTaper,
                        pivotX = -updatedTarget.pivotX,
                        pivotY = updatedTarget.pivotY,
                        pivotZ = updatedTarget.pivotZ,
                        shapeOffsetX = -updatedTarget.shapeOffsetX,
                        shapeOffsetY = updatedTarget.shapeOffsetY,
                        shapeOffsetZ = updatedTarget.shapeOffsetZ,
                        shapeRotXDeg = updatedTarget.shapeRotXDeg,
                        shapeRotYDeg = -updatedTarget.shapeRotYDeg,
                        shapeRotZDeg = -updatedTarget.shapeRotZDeg,
                    ).coerced()
                    else -> nd
                }
            },
        )
        rebuildAssetEditorScene()
    }

    fun toggleAssetNodeVisible(nodeId: String) {
        val target = editingAssetDraft.nodes.firstOrNull { it.id == nodeId } ?: return
        pushAssetUndo()
        val nextVis = !target.visible
        editingAssetDraft = editingAssetDraft.copy(
            nodes = editingAssetDraft.nodes.map { nd ->
                if (nd.id == nodeId) nd.copy(visible = nextVis) else nd
            },
        )
        rebuildAssetEditorScene()
    }

    fun toggleAssetNodeLocked(nodeId: String) {
        val target = editingAssetDraft.nodes.firstOrNull { it.id == nodeId } ?: return
        pushAssetUndo()
        val nextLocked = !target.locked
        editingAssetDraft = editingAssetDraft.copy(
            nodes = editingAssetDraft.nodes.map { nd ->
                if (nd.id == nodeId) nd.copy(locked = nextLocked) else nd
            },
        )
        showToast(if (nextLocked) "Locked ${target.name}" else "Unlocked ${target.name}")
    }

    /**
     * Moves the joint pivot inside/outside the form while keeping the 3D volume stationary in world space
     * (just like Blender "Affect Only Origins")!
     */
    fun setAssetNodePivot(
        nodeId: String,
        newPivotX: Float? = null,
        newPivotY: Float? = null,
        newPivotZ: Float? = null,
        keepVolumeStationary: Boolean = true,
    ) {
        updateAssetNode(nodeId) { nd ->
            val targetPx = (newPivotX ?: nd.pivotX).coerceIn(-2.0f, 2.0f)
            val targetPy = (newPivotY ?: nd.pivotY).coerceIn(-2.0f, 2.0f)
            val targetPz = (newPivotZ ?: nd.pivotZ).coerceIn(-2.0f, 2.0f)
            if (keepVolumeStationary) {
                val dPx = targetPx - nd.pivotX
                val dPy = targetPy - nd.pivotY
                val dPz = targetPz - nd.pivotZ
                nd.copy(
                    pivotX = targetPx,
                    pivotY = targetPy,
                    pivotZ = targetPz,
                    offsetX = (nd.offsetX + dPx * nd.width).coerceIn(-6f, 6f),
                    offsetY = (nd.offsetY + dPy * nd.length).coerceIn(-6f, 6f),
                    offsetZ = (nd.offsetZ + dPz * nd.depth).coerceIn(-6f, 6f),
                )
            } else {
                nd.copy(pivotX = targetPx, pivotY = targetPy, pivotZ = targetPz)
            }
        }
    }

    fun sculptSelectedAssetNode(
        handle: SculptHandleKind,
        deltaCanvasX: Float,
        deltaCanvasY: Float,
        handleDir2D: androidx.compose.ui.geometry.Offset = androidx.compose.ui.geometry.Offset(1f, 0f),
        paperAspect: Float = viewportAspect,
    ) {
        val id = assetSelectedNodeId ?: return
        if (handle == SculptHandleKind.SLIDE_SHAPE) {
            slideAssetShapeAroundJoint3D(id, deltaCanvasX, deltaCanvasY, paperAspect)
            return
        }
        // Camera-aware projected pull/squeeze along the handle's actual 2D screen direction!
        val projected = deltaCanvasX * handleDir2D.x + deltaCanvasY * handleDir2D.y
        updateAssetNode(id) { nd ->
            when (handle) {
                SculptHandleKind.LENGTH -> nd.copy(length = (nd.length + projected * 0.0065f).coerceIn(0.06f, 4.5f))
                SculptHandleKind.WIDTH -> nd.copy(width = (nd.width + projected * 0.0065f).coerceIn(0.06f, 3.5f))
                SculptHandleKind.DEPTH -> nd.copy(depth = (nd.depth + projected * 0.0065f).coerceIn(0.06f, 3.5f))
                SculptHandleKind.TOP_TAPER -> nd.copy(topTaper = (nd.topTaper + projected * 0.005f).coerceIn(0.02f, 2.2f))
                SculptHandleKind.BOTTOM_TAPER -> nd.copy(bottomTaper = (nd.bottomTaper + projected * 0.005f).coerceIn(0.02f, 2.2f))
                SculptHandleKind.SLIDE_SHAPE -> nd
            }
        }
    }

    /**
     * Moves ONLY the 3D shape freely around its FIXED joint socket (camera-aligned X/Y/Z).
     * Joint & child joints never move!
     */
    fun slideAssetShapeAroundJoint3D(nodeId: String, deltaCanvasX: Float, deltaCanvasY: Float, paperAspect: Float) {
        moveAssetFormAroundJoint3D(nodeId, deltaCanvasX, deltaCanvasY, TransformAxis.ALL, paperAspect)
    }

    fun moveAssetFormAroundJoint3D(
        nodeId: String,
        deltaCanvasX: Float,
        deltaCanvasY: Float,
        axis: TransformAxis?,
        paperAspect: Float,
    ) {
        val frame = solvedEditingAsset.framesByNodeId[nodeId] ?: return
        val cam = assetEditorCamera.toOrbitCamera(paperAspect)
        val sens = 0.0050f
        val worldDelta = cam.camRight * (deltaCanvasX * sens) + cam.camUp * (-deltaCanvasY * sens)
        val dx = worldDelta.dot(frame.right)
        val dy = worldDelta.dot(frame.up)
        val dz = worldDelta.dot(frame.forward)
        updateAssetNode(nodeId) { nd ->
            when (axis) {
                TransformAxis.X -> nd.copy(shapeOffsetX = (nd.shapeOffsetX + dx).coerceIn(-5f, 5f))
                TransformAxis.Y -> nd.copy(shapeOffsetY = (nd.shapeOffsetY + dy).coerceIn(-5f, 5f))
                TransformAxis.Z -> nd.copy(shapeOffsetZ = (nd.shapeOffsetZ + dz).coerceIn(-5f, 5f))
                else -> nd.copy(
                    shapeOffsetX = (nd.shapeOffsetX + dx).coerceIn(-5f, 5f),
                    shapeOffsetY = (nd.shapeOffsetY + dy).coerceIn(-5f, 5f),
                    shapeOffsetZ = (nd.shapeOffsetZ + dz).coerceIn(-5f, 5f),
                )
            }
        }
    }

    /**
     * Rotates / twists ONLY the 3D shape around its center while keeping the joint & all child joints fixed!
     */
    fun rotateAssetFormAroundJoint3D(
        nodeId: String,
        deltaCanvasX: Float,
        deltaCanvasY: Float,
        axis: TransformAxis?,
        freeBendMode: Boolean,
    ) {
        updateAssetNode(nodeId) { nd ->
            if (freeBendMode && axis == null) {
                nd.copy(
                    shapeRotXDeg = (nd.shapeRotXDeg + deltaCanvasY * 0.38f).coerceIn(-180f, 180f),
                    shapeRotZDeg = (nd.shapeRotZDeg + deltaCanvasX * 0.38f).coerceIn(-180f, 180f),
                )
            } else {
                val degDelta = (deltaCanvasX - deltaCanvasY * 0.45f) * 0.42f
                when (axis ?: TransformAxis.Y) {
                    TransformAxis.X -> nd.copy(shapeRotXDeg = (nd.shapeRotXDeg + deltaCanvasY * 0.42f).coerceIn(-180f, 180f))
                    TransformAxis.Y -> nd.copy(shapeRotYDeg = (nd.shapeRotYDeg + deltaCanvasX * 0.45f).coerceIn(-180f, 180f))
                    TransformAxis.Z -> nd.copy(shapeRotZDeg = (nd.shapeRotZDeg + degDelta).coerceIn(-180f, 180f))
                    else -> nd.copy(shapeRotYDeg = (nd.shapeRotYDeg + deltaCanvasX * 0.45f).coerceIn(-180f, 180f))
                }
            }
        }
    }

    fun resetAssetFormTransform(nodeId: String) {
        pushAssetUndo()
        updateAssetNode(nodeId) { nd ->
            nd.copy(
                pivotX = 0f,
                pivotY = 0f,
                pivotZ = 0f,
                shapeOffsetX = 0f,
                shapeOffsetY = 0f,
                shapeOffsetZ = 0f,
                shapeRotXDeg = 0f,
                shapeRotYDeg = 0f,
                shapeRotZDeg = 0f,
            )
        }
        showToast("Form centered on joint")
    }

    /**
     * Moves the joint pivot in camera-aligned 3D inside/outside the form while keeping the 3D mesh stationary.
     */
    fun dragAssetPivot3D(nodeId: String, deltaCanvasX: Float, deltaCanvasY: Float, paperAspect: Float) {
        if (!assetPivotKeepVolumeStationary) {
            moveAssetFormAroundJoint3D(nodeId, deltaCanvasX, deltaCanvasY, TransformAxis.ALL, paperAspect)
            return
        }
        val frame = solvedEditingAsset.framesByNodeId[nodeId] ?: return
        val cam = assetEditorCamera.toOrbitCamera(paperAspect)
        val sens = 0.0048f
        val worldDelta = cam.camRight * (deltaCanvasX * sens) + cam.camUp * (-deltaCanvasY * sens)
        val localDx = worldDelta.dot(frame.right)
        val localDy = worldDelta.dot(frame.up)
        val localDz = worldDelta.dot(frame.forward)
        updateAssetNode(nodeId) { nd ->
            nd.copy(
                offsetX = (nd.offsetX + localDx).coerceIn(-6f, 6f),
                offsetY = (nd.offsetY + localDy).coerceIn(-6f, 6f),
                offsetZ = (nd.offsetZ + localDz).coerceIn(-6f, 6f),
                shapeOffsetX = (nd.shapeOffsetX - localDx).coerceIn(-5f, 5f),
                shapeOffsetY = (nd.shapeOffsetY - localDy).coerceIn(-5f, 5f),
                shapeOffsetZ = (nd.shapeOffsetZ - localDz).coerceIn(-5f, 5f),
            )
        }
    }

    /**
     * Moves a joint in full 3D (X, Y, Z) either along a locked gizmo axis or freely in the camera plane.
     */
    fun moveAssetNode3D(nodeId: String, deltaCanvasX: Float, deltaCanvasY: Float, axis: TransformAxis?, paperAspect: Float) {
        val frame = solvedEditingAsset.framesByNodeId[nodeId] ?: return
        val cam = assetEditorCamera.toOrbitCamera(paperAspect)
        val sens = 0.0052f
        val worldDelta = cam.camRight * (deltaCanvasX * sens) + cam.camUp * (-deltaCanvasY * sens)
        val dx = worldDelta.dot(frame.right)
        val dy = worldDelta.dot(frame.up)
        val dz = worldDelta.dot(frame.forward)
        updateAssetNode(nodeId) { nd ->
            when (axis) {
                TransformAxis.X -> nd.copy(offsetX = (nd.offsetX + dx).coerceIn(-6f, 6f))
                TransformAxis.Y -> nd.copy(offsetY = (nd.offsetY + dy).coerceIn(-6f, 6f))
                TransformAxis.Z -> nd.copy(offsetZ = (nd.offsetZ + dz).coerceIn(-6f, 6f))
                else -> nd.copy(
                    offsetX = (nd.offsetX + dx).coerceIn(-6f, 6f),
                    offsetY = (nd.offsetY + dy).coerceIn(-6f, 6f),
                    offsetZ = (nd.offsetZ + dz).coerceIn(-6f, 6f),
                )
            }
        }
    }

    /**
     * Rotates / twists / bends a joint in full 3D (X Pitch, Y Twist, Z Bend).
     */
    fun rotateAssetNode3D(
        nodeId: String,
        deltaCanvasX: Float,
        deltaCanvasY: Float,
        axis: TransformAxis?,
        freeBendMode: Boolean,
    ) {
        updateAssetNode(nodeId) { nd ->
            if (freeBendMode && axis == null) {
                nd.copy(
                    rotXDeg = (nd.rotXDeg + deltaCanvasY * 0.35f).coerceIn(-175f, 175f),
                    rotZDeg = (nd.rotZDeg + deltaCanvasX * 0.35f).coerceIn(-175f, 175f),
                )
            } else {
                val degDelta = (deltaCanvasX - deltaCanvasY * 0.45f) * 0.42f
                when (axis ?: TransformAxis.Y) {
                    TransformAxis.X -> nd.copy(rotXDeg = (nd.rotXDeg + deltaCanvasY * 0.42f).coerceIn(-175f, 175f))
                    TransformAxis.Y -> nd.copy(rotYDeg = (nd.rotYDeg + deltaCanvasX * 0.45f).coerceIn(-180f, 180f))
                    TransformAxis.Z -> nd.copy(rotZDeg = (nd.rotZDeg + degDelta).coerceIn(-175f, 175f))
                    else -> nd.copy(rotYDeg = (nd.rotYDeg + deltaCanvasX * 0.45f).coerceIn(-180f, 180f))
                }
            }
        }
    }

    fun deleteAssetNodeById(nodeId: String) {
        val sel = editingAssetDraft.nodes.firstOrNull { it.id == nodeId } ?: return
        if (sel.locked) {
            showToast("${sel.name} is locked")
            return
        }
        if (sel.parentId == null) {
            showToast("Cannot delete Root joint")
            return
        }
        pushAssetUndo()
        val toRemove = mutableSetOf(sel.id)
        if (assetMirrorLR) {
            editingAssetDraft.nodes
                .firstOrNull { (it.mirrorOf == sel.id || sel.mirrorOf == it.id) && !it.locked }
                ?.let { toRemove.add(it.id) }
        }
        // Cascade delete children
        var changed = true
        while (changed) {
            changed = false
            for (n in editingAssetDraft.nodes) {
                if (n.parentId in toRemove && n.id !in toRemove) {
                    toRemove.add(n.id)
                    changed = true
                }
            }
        }
        val remaining = editingAssetDraft.nodes.filterNot { it.id in toRemove }
        editingAssetDraft = editingAssetDraft.copy(nodes = remaining)
        if (assetSelectedNodeId in toRemove) {
            assetSelectedNodeId = remaining.firstOrNull()?.id
        }
        rebuildAssetEditorScene()
        showToast("Deleted ${sel.name}")
    }

    fun deleteSelectedAssetNode() {
        assetSelectedNodeId?.let { deleteAssetNodeById(it) }
    }

    // ---- Layer Tree Operations ----

    fun selectLayerItem(id: String) {
        if (LayerTreeOps.findById(layerTree, id) == null) return
        activeItemId = id
        pickingJointForSketchId = null
        if (editingFlatSketchId != null && editingFlatSketchId != id) {
            exitSketchFlatEdit()
        }
    }

    fun toggleItemVisibility(id: String) {
        commitTreeChange(
            LayerTreeOps.updateById(layerTree, id) { item ->
                when (item) {
                    is Character3DLayerItem -> item.copy(visible = !item.visible)
                    is CustomFormLayerItem -> item.copy(visible = !item.visible)
                    is ChildSketchPlaneItem -> item.copy(visible = !item.visible)
                    is SketchLayerItem -> item.copy(visible = !item.visible)
                }
            },
        )
    }

    fun toggleItemLocked(id: String) {
        val target = LayerTreeOps.findById(layerTree, id) ?: return
        val nextLocked = !target.locked
        commitTreeChange(
            LayerTreeOps.updateById(layerTree, id) { item ->
                when (item) {
                    is Character3DLayerItem -> item.copy(locked = nextLocked)
                    is CustomFormLayerItem -> item.copy(locked = nextLocked)
                    is ChildSketchPlaneItem -> item.copy(locked = nextLocked)
                    is SketchLayerItem -> item.copy(locked = nextLocked)
                }
            },
        )
        showToast(if (nextLocked) "Locked ${target.name}" else "Unlocked ${target.name}")
    }

    fun toggleAssetExpanded(id: String) {
        layerTree = LayerTreeOps.updateById(layerTree, id) { item ->
            when (item) {
                is Character3DLayerItem -> item.copy(expanded = !item.expanded)
                is CustomFormLayerItem -> item.copy(expanded = !item.expanded)
                else -> item
            }
        }
    }

    fun toggleCharacterForms(charId: String) {
        commitTreeChange(
            LayerTreeOps.updateById(layerTree, charId) {
                if (it is Character3DLayerItem) it.copy(showBaseForms = !it.showBaseForms) else it
            },
        )
    }

    fun moveItemUp(id: String) {
        val next = LayerTreeOps.moveItem(layerTree, id, towardTopRenderOrder = true)
        if (next != layerTree) commitTreeChange(next)
    }

    fun moveItemDown(id: String) {
        val next = LayerTreeOps.moveItem(layerTree, id, towardTopRenderOrder = false)
        if (next != layerTree) commitTreeChange(next)
    }

    fun deleteItem(id: String) {
        val target = LayerTreeOps.findById(layerTree, id)
        if (target?.locked == true) {
            showToast("${target.name} is locked")
            return
        }
        val next = LayerTreeOps.deleteById(layerTree, id)
        if (next == layerTree) return
        commitTreeChange(next)
        if (LayerTreeOps.findById(layerTree, activeItemId) == null) {
            activeItemId = layerTree.firstOrNull()?.id
        }
        if (target != null) showToast("Deleted ${target.name}")
    }

    fun setCharacterLayerBlueprint(charLayerId: String, blueprint: CharacterBlueprint) {
        val clean = blueprint.copy(dimensions = blueprint.dimensions.coerced())
        commitTreeChange(
            LayerTreeOps.updateById(layerTree, charLayerId) { item ->
                if (item is Character3DLayerItem) {
                    item.copy(blueprintId = clean.id, pose = item.pose.copy(characterId = clean.id))
                } else item
            },
        )
        showToast("Proportions: ${clean.name}")
    }

    fun previewCharacterDimensions(charLayerId: String, blueprint: CharacterBlueprint) {
        val clean = blueprint.copy(dimensions = blueprint.dimensions.coerced())
        savedCharacters = (savedCharacters.filterNot { it.id == clean.id } + clean)
        layerTree = LayerTreeOps.updateById(layerTree, charLayerId) { item ->
            if (item is Character3DLayerItem) item.copy(blueprintId = clean.id, pose = item.pose.copy(characterId = clean.id)) else item
        }
        rebuildAll3DScenes()
    }

    fun saveCharacter(charLayerId: String, blueprint: CharacterBlueprint) {
        val clean = blueprint.copy(dimensions = blueprint.dimensions.coerced())
        savedCharacters = (savedCharacters.filterNot { it.id == clean.id } + clean)
        setCharacterLayerBlueprint(charLayerId, clean)
        scope.launch { runCatching { storageRepository.saveCharacter(clean) } }
        showToast("Saved ${clean.name}")
    }

    // ---- Standalone 2D Drawing & Erasing ----

    fun addCompletedStroke(buffer: MutableStrokeBuffer) {
        if (buffer.size <= 0 || sceneTool != SceneToolMode.PEN) return
        val target = targetSketchLayer() ?: return
        if (target.locked) {
            showToast("${target.name} is locked")
            return
        }
        val strokeId = "s_${currentEpochMillis()}_${strokeCounter++}"
        val raw = buffer.toVectorStroke(
            id = strokeId,
            layerId = target.id,
            brush = BrushPreset.COL_ERASE_BLUE,
            colorArgb = BrushPreset.COL_ERASE_BLUE.colorArgb,
            baseWidthPx = BrushPreset.COL_ERASE_BLUE.baseWidthPx,
            opacity = BrushPreset.COL_ERASE_BLUE.opacity,
        )
        val pivotX = ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH * 0.5f
        val pivotY = ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT * 0.5f
        val stroke = if (target.transform.isIdentity) raw else {
            val n = raw.pointCount
            val lx = FloatArray(n)
            val ly = FloatArray(n)
            for (i in 0 until n) {
                val (px, py) = target.transform.canvasToLocal(raw.xs[i], raw.ys[i], pivotX, pivotY)
                lx[i] = px
                ly[i] = py
            }
            raw.copy(xs = lx, ys = ly)
        }
        commitTreeChange(
            LayerTreeOps.updateById(layerTree, target.id) {
                if (it is SketchLayerItem) it.copy(strokes = it.strokes + stroke, visible = true) else it
            },
        )
    }

    fun eraseAt(x: Float, y: Float, radiusPx: Float = BrushPreset.ERASER.baseWidthPx * 0.7f) {
        val target = targetSketchLayer() ?: return
        if (target.locked || target.strokes.isEmpty()) return
        val pivotX = ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH * 0.5f
        val pivotY = ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT * 0.5f
        val (lx, ly) = target.transform.canvasToLocal(x, y, pivotX, pivotY)
        val localR = radiusPx / target.transform.scale.coerceAtLeast(0.2f)
        val rSq = localR * localR
        val remaining = target.strokes.filterNot { it.minDistanceSqToPoint(lx, ly) <= rSq }
        if (remaining.size != target.strokes.size) {
            commitTreeChange(
                LayerTreeOps.updateById(layerTree, target.id) {
                    if (it is SketchLayerItem) it.copy(strokes = remaining) else it
                },
            )
        }
    }

    // ---- IK Joint Dragging ----

    fun dragSelectedJoint(normalized2D: Vec2, viewportAspect: Float) {
        val joint = selectedJoint ?: return
        val charLayer = targetCharacterLayer() ?: return
        if (charLayer.locked || joint in charLayer.lockedJoints) return
        this.viewportAspect = viewportAspect
        val bp = blueprintForId(charLayer.blueprintId)
        val viewPose = charLayer.pose.copy(camera = viewCamera, lockedDrawingCamera = null)
        val solvedPose = IkSolver3D.dragJointScreen(bp, viewPose, joint, normalized2D, viewportAspect)
        val updated = preserveLockedCharacterJoints(charLayer, solvedPose)
        layerTree = LayerTreeOps.updateById(layerTree, charLayer.id) {
            if (it is Character3DLayerItem) it.copy(pose = updated) else it
        }
        rebuildAll3DScenes()
    }

    fun adjustSelectedJointDepth(deltaDepth: Float, viewportAspect: Float) {
        val joint = selectedJoint ?: return
        val charLayer = targetCharacterLayer() ?: return
        if (charLayer.locked || joint in charLayer.lockedJoints) return
        this.viewportAspect = viewportAspect
        val bp = blueprintForId(charLayer.blueprintId)
        val viewPose = charLayer.pose.copy(camera = viewCamera, lockedDrawingCamera = null)
        val solvedPose = IkSolver3D.adjustJointDepth(bp, viewPose, joint, deltaDepth, viewportAspect)
        val updated = preserveLockedCharacterJoints(charLayer, solvedPose)
        layerTree = LayerTreeOps.updateById(layerTree, charLayer.id) {
            if (it is Character3DLayerItem) it.copy(pose = updated) else it
        }
        rebuildAll3DScenes()
    }

    private fun preserveLockedCharacterJoints(
        charLayer: Character3DLayerItem,
        solvedPose: com.inventionstudio.rig3d.PoseRig3D,
    ): com.inventionstudio.rig3d.PoseRig3D {
        if (charLayer.lockedJoints.isEmpty()) return solvedPose
        val merged = solvedPose.jointRotations.toMutableMap()
        for (lockedJ in charLayer.lockedJoints) {
            val orig = charLayer.pose.jointRotations[lockedJ]
            if (orig != null) merged[lockedJ] = orig else merged.remove(lockedJ)
        }
        return solvedPose.copy(
            rootPosition = if (JointId.PELVIS_ROOT in charLayer.lockedJoints) charLayer.pose.rootPosition else solvedPose.rootPosition,
            jointRotations = merged,
        )
    }

    // ---- S-Pen Side Button ----

    fun handleSPenAction(action: SPenButtonAction) {
        if (screenMode == EditorScreenMode.ASSET_EDITOR) {
            when (action) {
                SPenButtonAction.TOGGLE_ERASER,
                SPenButtonAction.TOGGLE_AI_OVERLAY -> togglePieMenuAtStylus()
                SPenButtonAction.UNDO -> {
                    val ok = undo()
                    if (!ok) showToast("Nothing to undo")
                }
            }
            return
        }
        when (action) {
            SPenButtonAction.TOGGLE_ERASER -> {
                if (sceneTool == SceneToolMode.ERASER) {
                    sceneTool = previousNonEraserTool
                    showToast(sceneTool.name)
                } else {
                    previousNonEraserTool = sceneTool
                    sceneTool = SceneToolMode.ERASER
                    showToast("Eraser ON")
                }
            }
            SPenButtonAction.UNDO -> {
                val ok = undo()
                showToast(if (ok) "Undo" else "Nothing to undo")
            }
            SPenButtonAction.TOGGLE_AI_OVERLAY -> {
                val target = activeParentAsset() ?: targetCharacterLayer()
                if (target != null) {
                    toggleItemVisibility(target.id)
                    val next = LayerTreeOps.findById(layerTree, target.id)
                    showToast(if (next?.visible == true) "${target.name} ON" else "${target.name} OFF")
                }
            }
        }
    }

    // ---- Undo / Redo ----

    fun pushUndoCheckpoint() {
        if (screenMode == EditorScreenMode.ASSET_EDITOR) {
            pushAssetUndo()
            return
        }
        undoStack.addLast(layerTree)
        if (undoStack.size > 40) undoStack.removeFirst()
        redoStack.clear()
        updateUndoFlags()
    }

    fun undo(): Boolean {
        if (screenMode == EditorScreenMode.ASSET_EDITOR) {
            val prev = assetUndoStack.removeLastOrNull() ?: return false
            assetRedoStack.addLast(editingAssetDraft)
            editingAssetDraft = prev
            rebuildAssetEditorScene()
            showToast("Undo")
            return true
        }
        val prev = undoStack.removeLastOrNull() ?: return false
        redoStack.addLast(layerTree)
        layerTree = prev
        rebuildAll3DScenes()
        updateUndoFlags()
        showToast("Undo")
        return true
    }

    fun redo(silent: Boolean = false): Boolean {
        if (screenMode == EditorScreenMode.ASSET_EDITOR) {
            val next = assetRedoStack.removeLastOrNull() ?: return false
            assetUndoStack.addLast(editingAssetDraft)
            editingAssetDraft = next
            rebuildAssetEditorScene()
            if (!silent) showToast("Redo")
            return true
        }
        val next = redoStack.removeLastOrNull() ?: return false
        undoStack.addLast(layerTree)
        layerTree = next
        rebuildAll3DScenes()
        updateUndoFlags()
        if (!silent) showToast("Redo")
        return true
    }

    private fun commitTreeChange(nextTree: List<StudioLayerItem>) {
        undoStack.addLast(layerTree)
        if (undoStack.size > 40) undoStack.removeFirst()
        redoStack.clear()
        layerTree = nextTree
        rebuildAll3DScenes()
        updateUndoFlags()
    }

    private fun updateUndoFlags() {
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }

    // ---- Preserved Gemini API Key & Model Picker (for future Turnaround feature!) ----

    fun getCurrentApiKey(): String = apiKeyProvider.getApiKey().orEmpty()

    fun saveApiKey(rawKey: String) {
        val trimmed = rawKey.trim()
        apiKeyProvider.setApiKey(trimmed)
        apiKeyConfigured = trimmed.isNotBlank()
        apiTestStatus = if (apiKeyConfigured) "Key saved for future AI / Turnaround features." else "API key cleared."
        if (apiKeyConfigured) fetchAvailableModels() else availableModels = emptyList()
    }

    fun fetchAvailableModels() {
        if (isLoadingModels || !apiKeyConfigured) return
        isLoadingModels = true
        scope.launch {
            try {
                val res = onlineRepository.listAvailableModels()
                res.onSuccess { models ->
                    availableModels = models
                    if (models.isNotEmpty() && models.none { it.id == selectedModelId }) {
                        selectModel(models.first().id)
                    }
                }.onFailure { err ->
                    apiTestStatus = "Could not fetch models: ${err.message ?: "unknown error"}"
                }
            } finally {
                isLoadingModels = false
            }
        }
    }

    fun selectModel(modelId: String) {
        val clean = modelId.removePrefix("models/").trim()
        if (clean.isBlank()) return
        apiKeyProvider.setSelectedModelId(clean)
        selectedModelId = clean
        apiTestStatus = "Selected model: $clean"
        showToast("Model: $clean")
    }

    fun testApiKey() {
        if (isTestingApi) return
        isTestingApi = true
        apiTestStatus = "Testing connection..."
        scope.launch {
            try {
                val res = onlineRepository.testConnection()
                apiTestStatus = res.fold(
                    onSuccess = { msg -> "Connected: $msg" },
                    onFailure = { err -> "Error: ${err.message ?: "Connection failed"}" },
                )
            } finally {
                isTestingApi = false
            }
        }
    }

    private suspend fun refreshCharacters() {
        runCatching { storageRepository.listCharacters() }.onSuccess { list ->
            if (list.isNotEmpty()) {
                savedCharacters = list
                rebuildAll3DScenes()
            }
        }
    }

    private suspend fun refreshCustomForms() {
        runCatching { storageRepository.listCustomForms() }.onSuccess { list ->
            savedCustomForms = list
        }
    }

    fun rebuildAll3DScenes() {
        val newSolvedChars = HashMap<String, SolvedRig3D>()
        val newScenesChars = HashMap<String, ProjectedRigScene>()
        val newSolvedForms = HashMap<String, SolvedCustomForm3D>()

        for (item in layerTree) {
            when (item) {
                is Character3DLayerItem -> {
                    val bp = blueprintForId(item.blueprintId)
                    val solved = RigKinematics.solveWorldPositions(bp, item.pose)
                    val renderPose = item.pose.copy(camera = viewCamera, lockedDrawingCamera = null)
                    val scene = HamptonFormsBuilder.buildScene(bp, renderPose, solved, viewportAspect)
                    newSolvedChars[item.id] = solved
                    newScenesChars[item.id] = scene
                }
                is CustomFormLayerItem -> {
                    newSolvedForms[item.id] = CustomFormKinematics.solve(
                        blueprint = item.blueprint,
                        rootPosition = item.rootPosition,
                        rootRotation = item.rootRotation,
                        scale = item.scale,
                        jointRotOverrides = item.jointRotOverrides,
                    )
                }
                else -> Unit
            }
        }
        solvedByCharId = newSolvedChars
        scenesByCharId = newScenesChars
        solvedByFormId = newSolvedForms
    }

    private fun rebuildAssetEditorScene() {
        solvedEditingAsset = CustomFormKinematics.solve(editingAssetDraft)
    }

    private fun normalizeDeg(deg: Float): Float = ((deg + 540f) % 360f) - 180f
}
