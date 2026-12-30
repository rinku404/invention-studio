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
import com.inventionstudio.ai.LayerExportPayload
import com.inventionstudio.ai.OfflineMockAiMentorRepository
import com.inventionstudio.ai.PureKotlinPngRasterizer
import com.inventionstudio.canvas.BrushPreset
import com.inventionstudio.canvas.DrawingLayer
import com.inventionstudio.canvas.LayerKind
import com.inventionstudio.canvas.MutableStrokeBuffer
import com.inventionstudio.canvas.SPenButtonAction
import com.inventionstudio.canvas.ThreeSurfacePoolPlan
import com.inventionstudio.canvas.VectorStroke
import com.inventionstudio.geometry.HamptonRole
import com.inventionstudio.rig3d.CameraSpec
import com.inventionstudio.rig3d.CharacterBlueprint
import com.inventionstudio.rig3d.CharacterPresets
import com.inventionstudio.rig3d.EulerAngles
import com.inventionstudio.rig3d.HamptonFormsBuilder
import com.inventionstudio.rig3d.IkSolver3D
import com.inventionstudio.rig3d.JointId
import com.inventionstudio.rig3d.JointRomConstraints
import com.inventionstudio.rig3d.PoseRig3D
import com.inventionstudio.rig3d.ProjectedRigScene
import com.inventionstudio.rig3d.RigKinematics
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
    val PanelBg = Color(0xF01D2128)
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
}

enum class StudioToolMode {
    PEN,
    ERASER,
    ADJUST,
    TRANSFORM,
    ORBIT,
}

data class PendingFolderCameraChange(
    val folderId: String,
    val folderName: String,
    val currentCamera: CameraSpec,
    val proposedCamera: CameraSpec,
    val reason: String,
)

class StudioController(
    storageRootPath: String,
    private val apiKeyProvider: ApiKeyProvider,
    private val scope: CoroutineScope,
    defaultStylusOnly: Boolean = true,
) {
    val storageRepository = FileStudioStorageRepository(storageRootPath)
    private val onlineRepository: AiMentorRepository = GeminiAiMentorRepository(apiKeyProvider)
    private val offlineRepository: AiMentorRepository = OfflineMockAiMentorRepository()
    private val rasterizer = PureKotlinPngRasterizer(backgroundColorArgb = 0xFFFFFFFFL)

    var savedCharacters by mutableStateOf(CharacterPresets.all)
        private set

    var layerTree by mutableStateOf<List<StudioLayerItem>>(LayerTreeOps.defaultTree())
        private set

    var activeItemId by mutableStateOf("sketch_1")
        private set

    var activeViewFolderId by mutableStateOf<String?>("folder_1")
        private set

    /**
     * Non-null ONLY while inspecting the whole 3D scene from a temporary free-orbit angle.
     * Rotating or previewing angles here NEVER mutates any folder's savedCamera until the user
     * explicitly confirms via [pendingFolderCameraChange].
     */
    var sceneInspectCamera by mutableStateOf<CameraSpec?>(null)
        private set

    var pendingFolderCameraChange by mutableStateOf<PendingFolderCameraChange?>(null)
        private set

    var toolMode by mutableStateOf(StudioToolMode.PEN)
        private set

    var selectedJoint by mutableStateOf<JointId?>(null)
    var editingCharacterLayerId by mutableStateOf<String?>(null)
    var showFloorGrid by mutableStateOf(true)

    var viewportAspect by mutableFloatStateOf(
        ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH.toFloat() / ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT.toFloat(),
    )
        private set

    var solvedByCharId by mutableStateOf<Map<String, SolvedRig3D>>(emptyMap())
        private set

    var scenesByCharId by mutableStateOf<Map<String, ProjectedRigScene>>(emptyMap())
        private set

    var toastMessage by mutableStateOf<String?>(null)
        private set
    var isAiBusy by mutableStateOf(false)
        private set
    var stylusOnlyMode by mutableStateOf(defaultStylusOnly)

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
    private var idCounter by mutableIntStateOf(2)
    private var strokeCounter by mutableIntStateOf(1)
    private var toastJob: Job? = null
    private var previousNonEraserMode: StudioToolMode = StudioToolMode.PEN

    init {
        rebuildAllCharacterScenes()
        scope.launch {
            refreshCharacters()
        }
    }

    fun getCurrentApiKey(): String = apiKeyProvider.getApiKey().orEmpty()

    private fun activeMentorRepository(): AiMentorRepository =
        if (!apiKeyProvider.getApiKey().isNullOrBlank()) onlineRepository else offlineRepository

    fun isUsingOfflineMock(): Boolean = apiKeyProvider.getApiKey().isNullOrBlank()

    fun blueprintForId(id: String): CharacterBlueprint =
        savedCharacters.firstOrNull { it.id == id }
            ?: CharacterPresets.byId(id)
            ?: CharacterPresets.Natural75

    fun activeItem(): StudioLayerItem? = LayerTreeOps.findById(layerTree, activeItemId)

    /** Resolves the target Sketch layer for drawing/erasing (active item if Sketch, else sibling in same folder, else first Sketch). */
    fun targetSketchLayer(): SketchLayerItem? {
        val active = activeItem()
        if (active is SketchLayerItem) return active
        val folder = LayerTreeOps.findParentFolder(layerTree, activeItemId)
        folder?.children?.filterIsInstance<SketchLayerItem>()?.lastOrNull()?.let { return it }
        return LayerTreeOps.allLeaves(layerTree).filterIsInstance<SketchLayerItem>().lastOrNull()
    }

    /** Resolves the target 3D Character layer for joint dragging or Pose-to-Sketch (active item if Char3D, else sibling in same folder, else first Char3D). */
    fun targetCharacterLayer(): Character3DLayerItem? {
        val active = activeItem()
        if (active is Character3DLayerItem) return active
        val folder = LayerTreeOps.findParentFolder(layerTree, activeItemId)
        folder?.children?.filterIsInstance<Character3DLayerItem>()?.lastOrNull()?.let { return it }
        return LayerTreeOps.allLeaves(layerTree).filterIsInstance<Character3DLayerItem>().lastOrNull()
    }

    fun editingCharacterLayer(): Character3DLayerItem? =
        editingCharacterLayerId?.let { LayerTreeOps.findById(layerTree, it) as? Character3DLayerItem }
            ?: targetCharacterLayer()

    fun hasActiveSketchStrokes(): Boolean = targetSketchLayer()?.strokes?.isNotEmpty() == true

    fun showToast(message: String, durationMs: Long = 1200L) {
        toastMessage = message
        toastJob?.cancel()
        toastJob = scope.launch {
            delay(durationMs)
            if (toastMessage == message) {
                toastMessage = null
            }
        }
    }

    fun dismissToast() {
        toastJob?.cancel()
        toastMessage = null
    }

    fun toggleFloorGrid() {
        showFloorGrid = !showFloorGrid
        showToast(if (showFloorGrid) "Floor Grid ON" else "Floor Grid OFF")
    }

    fun selectPenMode() {
        toolMode = StudioToolMode.PEN
        previousNonEraserMode = StudioToolMode.PEN
        selectedJoint = null
        targetSketchLayer()?.let { activeItemId = it.id }
    }

    fun selectEraserMode() {
        if (toolMode != StudioToolMode.ERASER) {
            previousNonEraserMode = toolMode
        }
        toolMode = StudioToolMode.ERASER
        selectedJoint = null
        targetSketchLayer()?.let { activeItemId = it.id }
    }

    fun activeViewFolder(): LayerFolderItem? {
        val id = activeViewFolderId
        if (id != null) {
            (LayerTreeOps.findById(layerTree, id) as? LayerFolderItem)?.let { return it }
        }
        return layerTree.filterIsInstance<LayerFolderItem>().firstOrNull()
    }

    fun activeFolderCamera(): CameraSpec =
        activeViewFolder()?.savedCamera ?: defaultFolderCamera(CharacterPresets.Natural75)

    fun effectiveViewportCamera(): CameraSpec =
        sceneInspectCamera ?: activeFolderCamera()

    fun isInspectingScene(): Boolean = sceneInspectCamera != null

    fun jumpToFolderView(folderId: String) {
        val folder = LayerTreeOps.findById(layerTree, folderId) as? LayerFolderItem ?: return
        activeViewFolderId = folder.id
        sceneInspectCamera = null
        if (toolMode == StudioToolMode.ORBIT) {
            toolMode = StudioToolMode.PEN
        }
        rebuildAllCharacterScenes()
        showToast("Camera: ${folder.name} (${folder.savedCamera.yawDeg.toInt()}°)")
    }

    fun returnToActiveFolderView() {
        sceneInspectCamera = null
        if (toolMode == StudioToolMode.ORBIT) {
            toolMode = StudioToolMode.PEN
        }
        rebuildAllCharacterScenes()
        val folderName = activeViewFolder()?.name ?: "Folder"
        showToast("Returned to $folderName camera")
    }

    fun selectTransformMode() {
        if (toolMode == StudioToolMode.TRANSFORM) {
            toolMode = StudioToolMode.PEN
            return
        }
        toolMode = StudioToolMode.TRANSFORM
        selectedJoint = null
    }

    fun selectOrbitMode() {
        if (toolMode == StudioToolMode.ORBIT) {
            toolMode = StudioToolMode.PEN
            return
        }
        toolMode = StudioToolMode.ORBIT
        selectedJoint = null
        if (sceneInspectCamera == null) {
            sceneInspectCamera = activeFolderCamera()
        }
        rebuildAllCharacterScenes()
    }

    fun orbitWholeScene(deltaYawDeg: Float, deltaPitchDeg: Float) {
        val base = effectiveViewportCamera()
        sceneInspectCamera = base.copy(
            yawDeg = ((base.yawDeg + deltaYawDeg + 540f) % 360f) - 180f,
            pitchDeg = (base.pitchDeg + deltaPitchDeg).coerceIn(-80f, 80f),
        )
        rebuildAllCharacterScenes()
    }

    fun panWholeScene(deltaCanvasX: Float, deltaCanvasY: Float, canvasW: Float, canvasH: Float) {
        val base = effectiveViewportCamera()
        val cam = base.toOrbitCamera(viewportAspect)
        val deltaNorm = Vec2(
            x = -deltaCanvasX / canvasW.coerceAtLeast(1f),
            y = -deltaCanvasY / canvasH.coerceAtLeast(1f),
        )
        val worldDelta = cam.unprojectScreenDelta(deltaNorm, base.distance)
        sceneInspectCamera = base.copy(
            targetX = (base.targetX + worldDelta.x).coerceIn(-12f, 12f),
            targetY = (base.targetY + worldDelta.y).coerceIn(-4f, 14f),
            targetZ = (base.targetZ + worldDelta.z).coerceIn(-12f, 12f),
        )
        rebuildAllCharacterScenes()
    }

    fun zoomWholeScene(zoomRatio: Float) {
        if (!zoomRatio.isFinite() || zoomRatio <= 0.05f) return
        val base = effectiveViewportCamera()
        val nextDist = (base.distance / zoomRatio).coerceIn(3.0f, 32.0f)
        sceneInspectCamera = base.copy(distance = nextDist)
        rebuildAllCharacterScenes()
    }

    fun panActiveLayer(deltaCanvasX: Float, deltaCanvasY: Float, canvasW: Float, canvasH: Float) {
        val active = activeItem() ?: return
        val cam = effectiveViewportCamera().toOrbitCamera(viewportAspect)
        val deltaNorm = Vec2(deltaCanvasX / canvasW.coerceAtLeast(1f), deltaCanvasY / canvasH.coerceAtLeast(1f))
        val worldDelta = cam.unprojectScreenDelta(deltaNorm, effectiveViewportCamera().distance)

        fun applyPan(item: StudioLayerItem): StudioLayerItem = when (item) {
            is SketchLayerItem -> item.copy(
                transform = item.transform.copy(
                    offsetX = (item.transform.offsetX + deltaCanvasX).coerceIn(-canvasW, canvasW),
                    offsetY = (item.transform.offsetY + deltaCanvasY).coerceIn(-canvasH, canvasH),
                ),
            )
            is Character3DLayerItem -> item.copy(
                pose = item.pose.copy(
                    rootPosition = Vec3(
                        x = (item.pose.rootPosition.x + worldDelta.x).coerceIn(-12f, 12f),
                        y = (item.pose.rootPosition.y + worldDelta.y).coerceIn(-8f, 10f),
                        z = (item.pose.rootPosition.z + worldDelta.z).coerceIn(-12f, 12f),
                    ),
                ),
            )
            is LayerFolderItem -> item.copy(children = item.children.map(::applyPan))
        }

        layerTree = LayerTreeOps.updateById(layerTree, active.id, ::applyPan)
        rebuildAllCharacterScenes()
    }

    fun scaleActiveLayer(scaleRatio: Float) {
        if (!scaleRatio.isFinite() || scaleRatio <= 0.05f) return
        val active = activeItem() ?: return

        fun applyScale(item: StudioLayerItem): StudioLayerItem = when (item) {
            is SketchLayerItem -> item.copy(
                transform = item.transform.copy(scale = (item.transform.scale * scaleRatio).coerceIn(0.2f, 4.0f)),
            )
            is Character3DLayerItem -> item.copy(
                scale = (item.scale * scaleRatio).coerceIn(0.25f, 3.5f),
            )
            is LayerFolderItem -> item.copy(children = item.children.map(::applyScale))
        }

        layerTree = LayerTreeOps.updateById(layerTree, active.id, ::applyScale)
        rebuildAllCharacterScenes()
    }

    fun rotateActiveLayer(deltaXDeg: Float, deltaYDeg: Float) {
        val active = activeItem() ?: return

        fun applyRotate(item: StudioLayerItem): StudioLayerItem = when (item) {
            is SketchLayerItem -> item.copy(
                transform = item.transform.copy(
                    rotationDeg = ((item.transform.rotationDeg + deltaXDeg + 540f) % 360f) - 180f,
                ),
            )
            is Character3DLayerItem -> {
                val cur = item.pose.rotationFor(JointId.PELVIS_ROOT)
                val nextRot = JointRomConstraints.clamp(
                    JointId.PELVIS_ROOT,
                    EulerAngles(
                        pitchDeg = cur.pitchDeg + deltaYDeg,
                        yawDeg = cur.yawDeg + deltaXDeg,
                        rollDeg = cur.rollDeg,
                    ),
                )
                item.copy(
                    pose = item.pose.copy(
                        jointRotations = item.pose.jointRotations + (JointId.PELVIS_ROOT to nextRot),
                    ),
                )
            }
            is LayerFolderItem -> item.copy(children = item.children.map(::applyRotate))
        }

        layerTree = LayerTreeOps.updateById(layerTree, active.id, ::applyRotate)
        rebuildAllCharacterScenes()
    }

    fun resetActiveLayerTransform() {
        val active = activeItem() ?: return
        fun applyReset(item: StudioLayerItem): StudioLayerItem = when (item) {
            is SketchLayerItem -> item.copy(transform = LayerTransform())
            is Character3DLayerItem -> item.copy(
                scale = 1.0f,
                pose = item.pose.copy(
                    rootPosition = Vec3.ZERO,
                    jointRotations = item.pose.jointRotations - JointId.PELVIS_ROOT,
                ),
            )
            is LayerFolderItem -> item.copy(children = item.children.map(::applyReset))
        }
        commitTreeChange(LayerTreeOps.updateById(layerTree, active.id, ::applyReset))
        showToast("Reset transform: ${active.name}")
    }

    fun previewSceneViewYaw(yawDeg: Float, label: String) {
        val base = effectiveViewportCamera()
        sceneInspectCamera = base.copy(yawDeg = yawDeg, pitchDeg = 0f)
        rebuildAllCharacterScenes()
        showToast("Preview: $label (unsaved)")
    }

    fun requestSaveInspectCameraToFolder(reason: String = "Update folder camera") {
        val folder = activeViewFolder() ?: return
        val proposed = sceneInspectCamera ?: return
        pendingFolderCameraChange = PendingFolderCameraChange(
            folderId = folder.id,
            folderName = folder.name,
            currentCamera = folder.savedCamera,
            proposedCamera = proposed,
            reason = reason,
        )
    }

    fun confirmFolderCameraChange() {
        val pending = pendingFolderCameraChange ?: return
        pendingFolderCameraChange = null
        commitTreeChange(
            LayerTreeOps.updateById(layerTree, pending.folderId) { item ->
                if (item is LayerFolderItem) {
                    item.copy(
                        savedCamera = pending.proposedCamera,
                        children = item.children.map { child ->
                            if (child is Character3DLayerItem) {
                                child.copy(pose = child.pose.copy(camera = pending.proposedCamera, lockedDrawingCamera = null))
                            } else {
                                child
                            }
                        },
                    )
                } else {
                    item
                }
            },
        )
        activeViewFolderId = pending.folderId
        sceneInspectCamera = null
        if (toolMode == StudioToolMode.ORBIT) {
            toolMode = StudioToolMode.ADJUST
        }
        rebuildAllCharacterScenes()
        showToast("Saved camera for ${pending.folderName}")
    }

    fun cancelFolderCameraChange() {
        pendingFolderCameraChange = null
    }

    fun selectAdjustMode() {
        toolMode = StudioToolMode.ADJUST
        previousNonEraserMode = StudioToolMode.ADJUST
        targetCharacterLayer()?.let { charLayer ->
            activeItemId = charLayer.id
            if (!charLayer.visible) {
                toggleItemVisibility(charLayer.id)
            }
        }
    }

    fun selectLayerItem(id: String) {
        val item = LayerTreeOps.findById(layerTree, id) ?: return
        activeItemId = item.id
        LayerTreeOps.findParentFolder(layerTree, item.id)?.let { parent ->
            if (activeViewFolderId != parent.id) {
                activeViewFolderId = parent.id
                if (sceneInspectCamera == null) {
                    rebuildAllCharacterScenes()
                }
            }
        }
        when (item) {
            is SketchLayerItem -> {
                selectedJoint = null
                if (toolMode == StudioToolMode.ADJUST) {
                    toolMode = StudioToolMode.PEN
                }
            }
            is Character3DLayerItem -> {
                if (toolMode != StudioToolMode.TRANSFORM && toolMode != StudioToolMode.ORBIT) {
                    toolMode = StudioToolMode.ADJUST
                }
            }
            is LayerFolderItem -> Unit
        }
    }

    fun handleSPenAction(action: SPenButtonAction) {
        when (action) {
            SPenButtonAction.TOGGLE_ERASER -> {
                if (toolMode == StudioToolMode.ERASER) {
                    toolMode = previousNonEraserMode
                    showToast(if (toolMode == StudioToolMode.ADJUST) "Adjust" else "Pen")
                } else {
                    previousNonEraserMode = toolMode
                    toolMode = StudioToolMode.ERASER
                    selectedJoint = null
                    showToast("Eraser ON")
                }
            }

            SPenButtonAction.UNDO -> {
                val undone = undo()
                showToast(if (undone) "Undo" else "Nothing to undo")
            }

            SPenButtonAction.TOGGLE_AI_OVERLAY -> {
                val charLayer = targetCharacterLayer()
                if (charLayer != null) {
                    toggleItemVisibility(charLayer.id)
                    val updated = LayerTreeOps.findById(layerTree, charLayer.id)
                    showToast(if (updated?.visible == true) "${charLayer.name} ON" else "${charLayer.name} OFF")
                }
            }
        }
    }

    // ---- ibisPaint-style Folder & Layer Tree Operations ----

    fun createCharacterFolder(blueprint: CharacterBlueprint = CharacterPresets.Natural75) {
        val n = idCounter++
        val existingFolders = layerTree.count { it is LayerFolderItem }
        val xShift = when (existingFolders % 3) {
            1 -> 2.1f
            2 -> -2.1f
            else -> 0f
        }
        val initialPose = frontFacingNeutralPose(blueprint).let { base ->
            base.copy(rootPosition = Vec3(xShift, 0f, 0f))
        }
        val charId = "char_$n"
        val sketchId = "sketch_$n"
        val folder = LayerFolderItem(
            id = "folder_$n",
            name = "Character ${existingFolders + 1}",
            visible = true,
            opacity = 1f,
            expanded = true,
            children = listOf(
                Character3DLayerItem(
                    id = charId,
                    name = "3D ${blueprint.name}",
                    visible = true,
                    opacity = 0.72f,
                    blueprintId = blueprint.id,
                    pose = initialPose,
                    showBaseForms = true,
                ),
                SketchLayerItem(
                    id = sketchId,
                    name = "Sketch ${existingFolders + 1}",
                    visible = true,
                    opacity = 1f,
                    strokes = emptyList(),
                ),
            ),
        )
        commitTreeChange(layerTree + folder)
        activeViewFolderId = folder.id
        sceneInspectCamera = null
        activeItemId = sketchId
        toolMode = StudioToolMode.PEN
        showToast("Added ${folder.name}")
    }

    fun addSketchLayer() {
        val n = idCounter++
        val parentFolder = LayerTreeOps.findParentFolder(layerTree, activeItemId)
        val newLayer = SketchLayerItem(
            id = "sketch_$n",
            name = "Sketch $n",
            visible = true,
            opacity = 1f,
        )
        commitTreeChange(LayerTreeOps.addChildToFolderOrRoot(layerTree, parentFolder?.id, newLayer))
        activeItemId = newLayer.id
        toolMode = StudioToolMode.PEN
    }

    fun addCharacter3DLayer(blueprint: CharacterBlueprint = CharacterPresets.Natural75) {
        val n = idCounter++
        val parentFolder = LayerTreeOps.findParentFolder(layerTree, activeItemId)
        val newChar = Character3DLayerItem(
            id = "char_$n",
            name = "3D ${blueprint.name}",
            visible = true,
            opacity = 0.72f,
            blueprintId = blueprint.id,
            pose = frontFacingNeutralPose(blueprint),
            showBaseForms = true,
        )
        commitTreeChange(LayerTreeOps.addChildToFolderOrRoot(layerTree, parentFolder?.id, newChar))
        activeItemId = newChar.id
        toolMode = StudioToolMode.ADJUST
    }

    fun toggleItemVisibility(id: String) {
        commitTreeChange(
            LayerTreeOps.updateById(layerTree, id) { item ->
                when (item) {
                    is LayerFolderItem -> item.copy(visible = !item.visible)
                    is SketchLayerItem -> item.copy(visible = !item.visible)
                    is Character3DLayerItem -> item.copy(visible = !item.visible)
                }
            },
        )
    }

    fun setItemOpacity(id: String, opacity: Float) {
        val clamped = opacity.coerceIn(0f, 1f)
        layerTree = LayerTreeOps.updateById(layerTree, id) { item ->
            when (item) {
                is LayerFolderItem -> item.copy(opacity = clamped)
                is SketchLayerItem -> item.copy(opacity = clamped)
                is Character3DLayerItem -> item.copy(opacity = clamped)
            }
        }
    }

    fun toggleFolderExpanded(folderId: String) {
        layerTree = LayerTreeOps.updateById(layerTree, folderId) { item ->
            if (item is LayerFolderItem) item.copy(expanded = !item.expanded) else item
        }
    }

    fun toggleCharacterForms(charLayerId: String) {
        commitTreeChange(
            LayerTreeOps.updateById(layerTree, charLayerId) { item ->
                if (item is Character3DLayerItem) item.copy(showBaseForms = !item.showBaseForms) else item
            },
        )
    }

    fun moveItemUp(id: String) {
        // Visually up in ibisPaint = higher render order (toward end of list)
        val next = LayerTreeOps.moveItem(layerTree, id, towardTopRenderOrder = true)
        if (next != layerTree) commitTreeChange(next)
    }

    fun moveItemDown(id: String) {
        // Visually down in ibisPaint = lower render order (toward index 0)
        val next = LayerTreeOps.moveItem(layerTree, id, towardTopRenderOrder = false)
        if (next != layerTree) commitTreeChange(next)
    }

    fun deleteItem(id: String) {
        val next = LayerTreeOps.deleteById(layerTree, id)
        if (next == layerTree) return
        commitTreeChange(next)
        if (LayerTreeOps.findById(layerTree, activeItemId) == null) {
            activeItemId = LayerTreeOps.allLeaves(layerTree).lastOrNull()?.id ?: layerTree.first().id
        }
    }

    fun setCharacterLayerBlueprint(charLayerId: String, blueprint: CharacterBlueprint) {
        val clean = blueprint.copy(dimensions = blueprint.dimensions.coerced())
        commitTreeChange(
            LayerTreeOps.updateById(layerTree, charLayerId) { item ->
                if (item is Character3DLayerItem) {
                    item.copy(
                        name = "3D ${clean.name}",
                        blueprintId = clean.id,
                        pose = item.pose.copy(
                            characterId = clean.id,
                            camera = item.pose.camera.copy(targetY = clean.dimensions.headHeightUnits * 0.5f),
                        ),
                    )
                } else {
                    item
                }
            },
        )
        showToast("Character: ${clean.name}")
    }

    // ---- Drawing & Erasing on Target Sketch Layer ----

    fun addCompletedStroke(buffer: MutableStrokeBuffer) {
        if (buffer.size <= 0 || toolMode != StudioToolMode.PEN) return
        val target = targetSketchLayer() ?: return
        val strokeId = "s_${currentEpochMs()}_${strokeCounter++}"
        val rawStroke = buffer.toVectorStroke(
            id = strokeId,
            layerId = target.id,
            brush = BrushPreset.COL_ERASE_BLUE,
            colorArgb = BrushPreset.COL_ERASE_BLUE.colorArgb,
            baseWidthPx = BrushPreset.COL_ERASE_BLUE.baseWidthPx,
            opacity = BrushPreset.COL_ERASE_BLUE.opacity,
        )
        val pivotX = ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH * 0.5f
        val pivotY = ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT * 0.5f
        val stroke = if (target.transform.isIdentity) {
            rawStroke
        } else {
            val n = rawStroke.pointCount
            val localXs = FloatArray(n)
            val localYs = FloatArray(n)
            for (i in 0 until n) {
                val (lx, ly) = target.transform.canvasToLocal(rawStroke.xs[i], rawStroke.ys[i], pivotX, pivotY)
                localXs[i] = lx
                localYs[i] = ly
            }
            rawStroke.copy(xs = localXs, ys = localYs)
        }
        commitTreeChange(
            LayerTreeOps.updateById(layerTree, target.id) { item ->
                if (item is SketchLayerItem) item.copy(strokes = item.strokes + stroke, visible = true) else item
            },
        )
    }

    fun eraseAt(x: Float, y: Float, radiusPx: Float = BrushPreset.ERASER.baseWidthPx * 0.7f) {
        val target = targetSketchLayer() ?: return
        if (target.strokes.isEmpty()) return
        val pivotX = ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH * 0.5f
        val pivotY = ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT * 0.5f
        val (lx, ly) = target.transform.canvasToLocal(x, y, pivotX, pivotY)
        val localRadius = radiusPx / target.transform.scale.coerceAtLeast(0.2f)
        val rSq = localRadius * localRadius
        val remaining = target.strokes.filterNot { it.minDistanceSqToPoint(lx, ly) <= rSq }
        if (remaining.size != target.strokes.size) {
            commitTreeChange(
                LayerTreeOps.updateById(layerTree, target.id) { item ->
                    if (item is SketchLayerItem) item.copy(strokes = remaining) else item
                },
            )
        }
    }

    fun clearActiveSketch() {
        val target = targetSketchLayer() ?: return
        if (target.strokes.isEmpty()) return
        commitTreeChange(
            LayerTreeOps.updateById(layerTree, target.id) { item ->
                if (item is SketchLayerItem) item.copy(strokes = emptyList()) else item
            },
        )
        showToast("Cleared ${target.name}")
    }

    // ---- Manual 3D Character Adjustment (IK Drag, Joint Depth Ring, Orbit) ----

    fun selectJoint(jointId: JointId?) {
        selectedJoint = jointId
    }

    fun dragSelectedJoint(normalized2D: Vec2, viewportAspect: Float) {
        val joint = selectedJoint ?: return
        val charLayer = targetCharacterLayer() ?: return
        this.viewportAspect = viewportAspect
        val bp = blueprintForId(charLayer.blueprintId)
        val viewPose = charLayer.pose.copy(camera = effectiveViewportCamera(), lockedDrawingCamera = null)
        val updatedPose = IkSolver3D.dragJointScreen(bp, viewPose, joint, normalized2D, viewportAspect)
        updateCharPoseLive(charLayer.id, updatedPose)
    }

    fun adjustSelectedJointDepth(deltaDepth: Float, viewportAspect: Float) {
        val joint = selectedJoint ?: return
        val charLayer = targetCharacterLayer() ?: return
        this.viewportAspect = viewportAspect
        val bp = blueprintForId(charLayer.blueprintId)
        val viewPose = charLayer.pose.copy(camera = effectiveViewportCamera(), lockedDrawingCamera = null)
        val updatedPose = IkSolver3D.adjustJointDepth(bp, viewPose, joint, deltaDepth, viewportAspect)
        updateCharPoseLive(charLayer.id, updatedPose)
    }

    fun setActiveCharacterViewYaw(yawDeg: Float, label: String) {
        previewSceneViewYaw(yawDeg, label)
    }

    fun orbitActiveCharacterCamera(deltaYawDeg: Float, deltaPitchDeg: Float) {
        orbitWholeScene(deltaYawDeg, deltaPitchDeg)
    }

    fun pushUndoCheckpointForRigDrag() {
        pushUndoSnapshot(layerTree)
    }

    private fun updateCharPoseLive(charLayerId: String, newPose: PoseRig3D) {
        layerTree = LayerTreeOps.updateById(layerTree, charLayerId) { item ->
            if (item is Character3DLayerItem) item.copy(pose = newPose) else item
        }
        rebuildSingleCharacterScene(charLayerId)
    }

    // ---- Pose to Sketch (Pairs 3D Character + Sketch inside the same Folder!) ----

    fun poseActiveCharacterToSketch() {
        if (isAiBusy) return
        scope.launch {
            isAiBusy = true
            try {
                val activeFolder = LayerTreeOps.findParentFolder(layerTree, activeItemId)
                val charLayer = activeFolder?.children?.filterIsInstance<Character3DLayerItem>()?.lastOrNull()
                    ?: targetCharacterLayer()
                if (charLayer == null) {
                    showToast("Add a 3D Character layer first", 1800L)
                    return@launch
                }

                // Prefer visible sketch layers inside the same folder; fallback to any sketch with strokes
                val folderSketches = activeFolder?.children
                    ?.filterIsInstance<SketchLayerItem>()
                    ?.filter { it.strokes.isNotEmpty() }
                    .orEmpty()
                val sourceSketches = folderSketches.ifEmpty {
                    listOfNotNull(targetSketchLayer()?.takeIf { it.strokes.isNotEmpty() })
                }
                val pivotX = ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH * 0.5f
                val pivotY = ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT * 0.5f
                val combinedStrokes = sourceSketches.flatMap { sketch ->
                    sketch.strokes.map { it.transformedBy(sketch.transform, pivotX, pivotY) }
                }
                if (combinedStrokes.isEmpty()) {
                    showToast("Draw a sketch first", 1800L)
                    return@launch
                }

                val blueprint = blueprintForId(charLayer.blueprintId)
                val w = ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH.toFloat()
                val h = ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT.toFloat()
                val currentCam = effectiveViewportCamera()

                if (isUsingOfflineMock()) {
                    val fittedPose = SketchPoseFitter.fitPoseToStrokes(
                        blueprint = blueprint,
                        currentPose = charLayer.pose.copy(camera = currentCam, lockedDrawingCamera = null),
                        strokes = combinedStrokes,
                        canvasWidth = w,
                        canvasHeight = h,
                        viewportAspect = viewportAspect,
                    )
                    applyFittedPoseRespectingFolderCamera(activeFolder, charLayer, fittedPose, "Matched sketch locally!")
                    return@launch
                }

                val exportLayer = DrawingLayer(
                    id = "fit_export",
                    name = sourceSketches.first().name,
                    kind = LayerKind.HAND_DRAWN,
                    role = HamptonRole.GESTURE,
                    strokes = combinedStrokes,
                )
                val pngBase64 = rasterizer.rasterizeLayersToPngBase64(
                    layers = listOf(exportLayer),
                    canvasWidth = ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH,
                    canvasHeight = ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT,
                    maxLongEdge = 1024,
                )
                val payload = LayerExportPayload(
                    targetLayerPngBase64 = pngBase64,
                    contextLayersPngBase64 = null,
                    targetRole = HamptonRole.GESTURE,
                    includedLayerNames = sourceSketches.map { it.name },
                    projectedRigJson = null,
                    gestureTelemetryJson = null,
                )

                // 2-Stage Hybrid Pipeline:
                // 1) Gemini Vision detects 2D sketch keypoints + depth cues + facing orientation
                // 2) Exact 3D IK translates those landmarks onto the CharacterBlueprint's REAL proportions!
                val result = activeMentorRepository().detectSketchKeypoints(blueprint, payload)
                result.onSuccess { detected ->
                    val retargetedPose = SketchPoseFitter.solvePoseFromKeypoints(
                        blueprint = blueprint,
                        detected = detected,
                        strokes = combinedStrokes,
                        canvasWidth = w,
                        canvasHeight = h,
                        viewportAspect = viewportAspect,
                    )
                    val note = detected.proportionNotes.takeIf { it.isNotBlank() }?.take(48)
                    val msg = if (note != null) "Retargeted: $note" else "Posed to ${blueprint.name}!"
                    applyFittedPoseRespectingFolderCamera(activeFolder, charLayer, retargetedPose, msg)
                }.onFailure { err ->
                    val fallbackPose = SketchPoseFitter.fitPoseToStrokes(
                        blueprint = blueprint,
                        currentPose = charLayer.pose.copy(camera = currentCam, lockedDrawingCamera = null),
                        strokes = combinedStrokes,
                        canvasWidth = w,
                        canvasHeight = h,
                        viewportAspect = viewportAspect,
                    )
                    applyFittedPoseRespectingFolderCamera(
                        activeFolder,
                        charLayer,
                        fallbackPose,
                        "Posed locally (${err.message?.take(26) ?: "offline"})",
                    )
                }
            } finally {
                isAiBusy = false
            }
        }
    }

    // ---- Character Library & Settings ----

    fun previewCharacterDimensions(charLayerId: String, blueprint: CharacterBlueprint) {
        val clean = blueprint.copy(dimensions = blueprint.dimensions.coerced())
        savedCharacters = (savedCharacters.filterNot { it.id == clean.id } + clean)
        layerTree = LayerTreeOps.updateById(layerTree, charLayerId) { item ->
            if (item is Character3DLayerItem) {
                item.copy(
                    name = "3D ${clean.name}",
                    blueprintId = clean.id,
                    pose = item.pose.copy(
                        characterId = clean.id,
                        camera = item.pose.camera.copy(targetY = clean.dimensions.headHeightUnits * 0.5f),
                    ),
                )
            } else {
                item
            }
        }
        rebuildSingleCharacterScene(charLayerId)
    }

    fun saveCharacter(charLayerId: String, blueprint: CharacterBlueprint) {
        val clean = blueprint.copy(dimensions = blueprint.dimensions.coerced())
        savedCharacters = (savedCharacters.filterNot { it.id == clean.id } + clean)
        setCharacterLayerBlueprint(charLayerId, clean)
        scope.launch {
            storageRepository.saveCharacter(clean)
            refreshCharacters()
        }
    }

    fun saveApiKey(key: String) {
        apiKeyProvider.setApiKey(key)
        apiKeyConfigured = !apiKeyProvider.getApiKey().isNullOrBlank()
        if (apiKeyConfigured) {
            apiTestStatus = "Key saved — fetching available models..."
            fetchAvailableModels()
        } else {
            availableModels = emptyList()
            apiTestStatus = "Key cleared (On-device fitter active)"
        }
    }

    fun selectModel(modelId: String) {
        val clean = modelId.trim()
        if (clean.isEmpty()) return
        selectedModelId = clean
        apiKeyProvider.setSelectedModelId(clean)
        apiTestStatus = "Selected model: $clean"
    }

    fun fetchAvailableModels() {
        if (isLoadingModels || isUsingOfflineMock()) return
        scope.launch {
            isLoadingModels = true
            try {
                val res = onlineRepository.listAvailableModels()
                res.onSuccess { list ->
                    availableModels = list
                    if (list.isNotEmpty() && list.none { it.id == selectedModelId }) {
                        selectModel(list.first().id)
                    }
                    apiTestStatus = "Found ${list.size} available models for your key"
                }.onFailure { err ->
                    apiTestStatus = "Error: ${err.message ?: "Failed to load models"}"
                }
            } finally {
                isLoadingModels = false
            }
        }
    }

    fun testApiKey() {
        if (isTestingApi) return
        scope.launch {
            isTestingApi = true
            apiTestStatus = "Testing connection ($selectedModelId)..."
            try {
                val res = activeMentorRepository().testConnection()
                selectedModelId = apiKeyProvider.getSelectedModelId() ?: selectedModelId
                apiTestStatus = res.fold(
                    onSuccess = { it },
                    onFailure = { "Error: ${it.message ?: "Connection failed"}" },
                )
            } finally {
                isTestingApi = false
            }
        }
    }

    fun undo(): Boolean {
        val prev = undoStack.removeLastOrNull() ?: return false
        redoStack.addLast(layerTree)
        layerTree = prev
        syncUndoFlags()
        rebuildAllCharacterScenes()
        return true
    }

    fun redo(): Boolean {
        val next = redoStack.removeLastOrNull() ?: return false
        undoStack.addLast(layerTree)
        layerTree = next
        syncUndoFlags()
        rebuildAllCharacterScenes()
        return true
    }

    fun updateViewportAspect(aspect: Float) {
        if (!aspect.isFinite() || aspect <= 0.1f) return
        if (kotlin.math.abs(aspect - viewportAspect) > 0.01f) {
            viewportAspect = aspect
            rebuildAllCharacterScenes()
        }
    }

    private suspend fun refreshCharacters() {
        savedCharacters = storageRepository.listCharacters().ifEmpty { CharacterPresets.all }
        rebuildAllCharacterScenes()
    }

    private fun commitTreeChange(newTree: List<StudioLayerItem>) {
        pushUndoSnapshot(layerTree)
        layerTree = newTree
        rebuildAllCharacterScenes()
    }

    private fun pushUndoSnapshot(snapshot: List<StudioLayerItem>) {
        undoStack.addLast(snapshot)
        while (undoStack.size > 60) {
            undoStack.removeFirst()
        }
        redoStack.clear()
        syncUndoFlags()
    }

    private fun syncUndoFlags() {
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }

    private fun applyFittedPoseRespectingFolderCamera(
        folder: LayerFolderItem?,
        charLayer: Character3DLayerItem,
        fittedPose: PoseRig3D,
        toast: String,
    ) {
        commitTreeChange(
            LayerTreeOps.updateById(layerTree, charLayer.id) { item ->
                if (item is Character3DLayerItem) item.copy(pose = fittedPose, visible = true) else item
            },
        )
        selectedJoint = null
        // Never overwrite the folder's savedCamera silently! Put the fitted angle into
        // sceneInspectCamera if it differs so the user sees exact alignment and can confirm saving it.
        val savedCam = folder?.savedCamera ?: activeFolderCamera()
        val angleChanged = kotlin.math.abs(fittedPose.camera.yawDeg - savedCam.yawDeg) > 3f ||
            kotlin.math.abs(fittedPose.camera.pitchDeg - savedCam.pitchDeg) > 3f ||
            kotlin.math.abs(fittedPose.camera.distance - savedCam.distance) > 0.6f
        if (angleChanged) {
            sceneInspectCamera = fittedPose.camera
            rebuildAllCharacterScenes()
        }
        showToast(toast, 2200L)
    }

    private fun rebuildAllCharacterScenes() {
        val viewCam = effectiveViewportCamera()
        val chars = LayerTreeOps.allLeaves(layerTree).filterIsInstance<Character3DLayerItem>()
        val nextSolved = LinkedHashMap<String, SolvedRig3D>(chars.size)
        val nextScenes = LinkedHashMap<String, ProjectedRigScene>(chars.size)
        for (ch in chars) {
            val bp = blueprintForId(ch.blueprintId)
            val renderPose = ch.pose.copy(camera = viewCam, lockedDrawingCamera = null)
            val solved = RigKinematics.solveWorldPositions(bp, renderPose)
            val scene = HamptonFormsBuilder.buildScene(bp, renderPose, solved, viewportAspect)
            nextSolved[ch.id] = solved
            nextScenes[ch.id] = scene
        }
        solvedByCharId = nextSolved
        scenesByCharId = nextScenes
    }

    private fun rebuildSingleCharacterScene(charLayerId: String) {
        val viewCam = effectiveViewportCamera()
        val ch = LayerTreeOps.findById(layerTree, charLayerId) as? Character3DLayerItem ?: return
        val bp = blueprintForId(ch.blueprintId)
        val renderPose = ch.pose.copy(camera = viewCam, lockedDrawingCamera = null)
        val solved = RigKinematics.solveWorldPositions(bp, renderPose)
        val scene = HamptonFormsBuilder.buildScene(bp, renderPose, solved, viewportAspect)
        solvedByCharId = solvedByCharId + (charLayerId to solved)
        scenesByCharId = scenesByCharId + (charLayerId to scene)
    }

    private fun currentEpochMs(): Long = currentEpochMillis()
}
