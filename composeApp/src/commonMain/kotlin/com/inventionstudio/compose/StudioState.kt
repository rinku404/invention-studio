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
import com.inventionstudio.ai.HamptonCritiqueResponse
import com.inventionstudio.ai.InventionPromptCard
import com.inventionstudio.ai.LayerExportPayload
import com.inventionstudio.ai.OfflineMockAiMentorRepository
import com.inventionstudio.ai.PureKotlinPngRasterizer
import com.inventionstudio.ai.ScaffoldingLevel
import com.inventionstudio.canvas.BrushPreset
import com.inventionstudio.canvas.CanvasController
import com.inventionstudio.canvas.DrawingLayer
import com.inventionstudio.canvas.LayerKind
import com.inventionstudio.canvas.LayerTemplates
import com.inventionstudio.canvas.MutableStrokeBuffer
import com.inventionstudio.canvas.SPenButtonAction
import com.inventionstudio.canvas.ThreeSurfacePoolPlan
import com.inventionstudio.canvas.VectorStroke
import com.inventionstudio.geometry.GestureTelemetry
import com.inventionstudio.geometry.HamptonGeometryAnalyzer
import com.inventionstudio.geometry.HamptonRole
import com.inventionstudio.rig3d.CharacterBlueprint
import com.inventionstudio.rig3d.CharacterPresets
import com.inventionstudio.rig3d.DEG_TO_RAD
import com.inventionstudio.rig3d.HamptonFormsBuilder
import com.inventionstudio.rig3d.IkSolver3D
import com.inventionstudio.rig3d.JointId
import com.inventionstudio.rig3d.PoseRig3D
import com.inventionstudio.rig3d.ProjectedRigScene
import com.inventionstudio.rig3d.RAD_TO_DEG
import com.inventionstudio.rig3d.RigKinematics
import com.inventionstudio.rig3d.SolvedRig3D
import com.inventionstudio.rig3d.Vec2
import com.inventionstudio.rig3d.Vec3
import com.inventionstudio.storage.FileStudioStorageRepository
import com.inventionstudio.storage.HamptonProject
import com.inventionstudio.storage.ProjectSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object StudioColors {
    val PaperArchival = Color(0xFFF7F4EC)
    val StudioBg = Color(0xFF14171C)
    val PanelBg = Color(0xEE1D2128)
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

enum class StudioStage(val label: String) {
    WIREFRAME("1. Wireframe"),
    FORMS("2. Forms"),
    HAND_DRAW("3. Hand-Draw"),
}

enum class GestureTimerOption(val label: String, val seconds: Int?) {
    OFF("Off", null),
    S30("30s", 30),
    M1("1m", 60),
    M2("2m", 120),
    M5("5m", 300),
}

enum class LayerTemplateOption(val label: String) {
    FULL_FIGURE("Full Figure"),
    GESTURE_SPRINT("Gesture Sprint"),
    ANATOMY_GSV("Anatomy G->S->V"),
    HEAD_9_STEP("9-Step Head"),
}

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
    private val compactJson = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    var canvasController by mutableStateOf(CanvasController())
        private set

    var activeBlueprint by mutableStateOf(CharacterPresets.Natural75)
        private set

    var savedCharacters by mutableStateOf(CharacterPresets.all)
        private set

    var savedProjects by mutableStateOf<List<ProjectSummary>>(emptyList())
        private set

    var currentProjectId by mutableStateOf("study_${currentEpochMs()}")
        private set

    var currentProjectTitle by mutableStateOf("Untitled Figure Study")

    var pose by mutableStateOf(PoseRig3D.neutral(CharacterPresets.Natural75))
        private set

    var solvedRig by mutableStateOf(
        RigKinematics.solveWorldPositions(CharacterPresets.Natural75, PoseRig3D.neutral(CharacterPresets.Natural75)),
    )
        private set

    var viewportAspect by mutableFloatStateOf(
        ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH.toFloat() / ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT.toFloat(),
    )
        private set

    var projectedScene by mutableStateOf(
        HamptonFormsBuilder.buildScene(
            blueprint = CharacterPresets.Natural75,
            pose = PoseRig3D.neutral(CharacterPresets.Natural75),
            solved = RigKinematics.solveWorldPositions(
                CharacterPresets.Natural75,
                PoseRig3D.neutral(CharacterPresets.Natural75),
            ),
            viewportAspect = ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH.toFloat() / ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT.toFloat(),
        ),
    )
        private set

    var stage by mutableStateOf(StudioStage.HAND_DRAW)
    var activeTemplate by mutableStateOf(LayerTemplateOption.FULL_FIGURE)
        private set

    var selectedJoint by mutableStateOf<JointId?>(null)
    var isOrbitPeeking by mutableStateOf(false)
    var showPlumbLine by mutableStateOf(false)
    var showLandmarks by mutableStateOf(false)
    var showLightTerminator by mutableStateOf(false)
    var showUnderdrawingAndAi by mutableStateOf(true)
    var redlineOpacity by mutableFloatStateOf(0.85f)
    var scaffoldingLevel by mutableStateOf(ScaffoldingLevel.REDLINE)
    private var capturedSketchAnchors: Map<JointId, Vec2>? = null

    var activePrompt by mutableStateOf<InventionPromptCard?>(null)
        private set
    var latestCritique by mutableStateOf<HamptonCritiqueResponse?>(null)
        private set
    var gestureTelemetry by mutableStateOf<GestureTelemetry?>(null)
        private set

    var toastMessage by mutableStateOf<String?>(null)
        private set
    var isAiBusy by mutableStateOf(false)
        private set
    var stylusOnlyMode by mutableStateOf(defaultStylusOnly)

    var gestureTimerOption by mutableStateOf(GestureTimerOption.OFF)
        private set
    var timerRemainingSec by mutableStateOf<Int?>(null)
        private set

    var lightAzimuthDeg by mutableFloatStateOf(-50f)
        private set
    var lightElevationDeg by mutableFloatStateOf(44f)
        private set

    var apiKeyConfigured by mutableStateOf(!apiKeyProvider.getApiKey().isNullOrBlank())
        private set
    var apiTestStatus by mutableStateOf<String?>(null)
        private set
    var isTestingApi by mutableStateOf(false)
        private set

    private var strokeCounter by mutableIntStateOf(1)
    private var toastJob: Job? = null
    private var timerJob: Job? = null

    init {
        syncLightAnglesFromPose(pose.lightDirection)
        scope.launch {
            refreshCharacters()
            refreshProjects()
        }
    }

    fun getCurrentApiKey(): String = apiKeyProvider.getApiKey().orEmpty()

    private fun activeMentorRepository(): AiMentorRepository =
        if (!apiKeyProvider.getApiKey().isNullOrBlank()) onlineRepository else offlineRepository

    fun isUsingOfflineMock(): Boolean = apiKeyProvider.getApiKey().isNullOrBlank()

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

    fun handleSPenAction(action: SPenButtonAction) {
        when (action) {
            SPenButtonAction.TOGGLE_ERASER -> {
                canvasController.toggleEraser()
                val st = canvasController.state
                if (st.isEraserActive) {
                    showToast("Eraser ON")
                } else {
                    showToast("Brush: ${brushDisplayName(st.activeBrush)}")
                }
            }

            SPenButtonAction.UNDO -> {
                val undone = canvasController.undo()
                recomputeGestureTelemetry()
                showToast(if (undone) "Undo" else "Nothing to undo")
            }

            SPenButtonAction.TOGGLE_AI_OVERLAY -> {
                showUnderdrawingAndAi = !showUnderdrawingAndAi
                showToast(if (showUnderdrawingAndAi) "AI/Rig Overlay ON" else "AI/Rig Overlay OFF")
            }
        }
    }

    fun undoStroke() {
        if (canvasController.undo()) {
            recomputeGestureTelemetry()
            showToast("Undo")
        }
    }

    fun redoStroke() {
        if (canvasController.redo()) {
            recomputeGestureTelemetry()
            showToast("Redo")
        }
    }

    fun selectStage(newStage: StudioStage) {
        stage = newStage
        when (newStage) {
            StudioStage.WIREFRAME -> {
                ensureRigLayerVisible("wireframe_3d")
            }

            StudioStage.FORMS -> {
                ensureRigLayerVisible("base_forms_3d")
            }

            StudioStage.HAND_DRAW -> {
                selectedJoint = null
            }
        }
    }

    private fun ensureRigLayerVisible(layerId: String) {
        val layer = canvasController.state.layers.firstOrNull { it.id == layerId }
        if (layer != null && !layer.visible) {
            canvasController.toggleLayerVisibility(layerId)
        }
        if (!showUnderdrawingAndAi) {
            showUnderdrawingAndAi = true
        }
    }

    fun toggleOrbitPeek() {
        isOrbitPeeking = !isOrbitPeeking
        rebuildProjectedScene()
        showToast(if (isOrbitPeeking) "Orbit Peek ON" else "Orbit Peek OFF")
    }

    fun selectJoint(jointId: JointId?) {
        selectedJoint = jointId
    }

    fun dragSelectedJoint(normalized2D: Vec2, viewportAspect: Float) {
        val joint = selectedJoint ?: return
        this.viewportAspect = viewportAspect
        val activePose = effectivePoseForEditing()
        val updated = IkSolver3D.dragJointScreen(activeBlueprint, activePose, joint, normalized2D, viewportAspect)
        pose = if (pose.lockedDrawingCamera != null && isOrbitPeeking) {
            updated.copy(lockedDrawingCamera = pose.lockedDrawingCamera)
        } else {
            updated
        }
        refreshRigAndScene()
    }

    fun adjustSelectedJointDepth(deltaDepth: Float, viewportAspect: Float) {
        val joint = selectedJoint ?: return
        this.viewportAspect = viewportAspect
        val activePose = effectivePoseForEditing()
        val updated = IkSolver3D.adjustJointDepth(activeBlueprint, activePose, joint, deltaDepth, viewportAspect)
        pose = if (pose.lockedDrawingCamera != null && isOrbitPeeking) {
            updated.copy(lockedDrawingCamera = pose.lockedDrawingCamera)
        } else {
            updated
        }
        refreshRigAndScene()
    }

    fun orbitCamera(deltaYawDeg: Float, deltaPitchDeg: Float) {
        val baseCam = if (isOrbitPeeking) pose.camera else pose.effectiveCamera
        val nextCam = baseCam.copy(
            yawDeg = ((baseCam.yawDeg + deltaYawDeg + 540f) % 360f) - 180f,
            pitchDeg = (baseCam.pitchDeg + deltaPitchDeg).coerceIn(-80f, 80f),
        )
        pose = if (pose.lockedDrawingCamera != null && !isOrbitPeeking) {
            pose.copy(lockedDrawingCamera = nextCam, camera = nextCam)
        } else {
            pose.copy(camera = nextCam)
        }
        rebuildProjectedScene()
    }

    fun toggleLockDrawingCamera() {
        pose = if (pose.lockedDrawingCamera == null) {
            val locked = pose.camera
            showToast("Drawing Camera Locked")
            pose.copy(lockedDrawingCamera = locked)
        } else {
            showToast("Drawing Camera Unlocked")
            pose.copy(lockedDrawingCamera = null)
        }
        rebuildProjectedScene()
    }

    fun setHorizonY(y: Float) {
        val clamped = y.coerceIn(0.1f, 0.9f)
        pose = pose.copy(
            camera = pose.camera.copy(horizonNormalizedY = clamped),
            lockedDrawingCamera = pose.lockedDrawingCamera?.copy(horizonNormalizedY = clamped),
        )
        rebuildProjectedScene()
    }

    fun setLightDirectionAngle(azimuthDeg: Float, elevationDeg: Float) {
        lightAzimuthDeg = azimuthDeg
        lightElevationDeg = elevationDeg.coerceIn(-80f, 85f)
        val azRad = lightAzimuthDeg * DEG_TO_RAD
        val elRad = lightElevationDeg * DEG_TO_RAD
        val cosEl = cos(elRad)
        val dir = Vec3(
            x = sin(azRad) * cosEl,
            y = sin(elRad),
            z = cos(azRad) * cosEl,
        ).normalizedOr(PoseRig3D.DEFAULT_LIGHT_DIRECTION)
        pose = pose.copy(lightDirection = dir)
        rebuildProjectedScene()
    }

    fun toggleAllowStretch() {
        pose = pose.copy(allowStretch = !pose.allowStretch)
        refreshRigAndScene()
        showToast(if (pose.allowStretch) "Limb Stretch ON" else "Rigid Bones ON")
    }

    fun resetPoseToNeutral() {
        pose = PoseRig3D.neutral(activeBlueprint).copy(
            camera = pose.camera,
            lockedDrawingCamera = pose.lockedDrawingCamera,
            lightDirection = pose.lightDirection,
        )
        selectedJoint = null
        refreshRigAndScene()
        showToast("Pose Reset")
    }

    fun selectPenMode() {
        stage = StudioStage.HAND_DRAW
        selectedJoint = null
        if (canvasController.state.isEraserActive) {
            canvasController.toggleEraser()
        }
        canvasController.selectBrush(BrushPreset.COL_ERASE_BLUE)
    }

    fun selectEraserMode() {
        stage = StudioStage.HAND_DRAW
        selectedJoint = null
        if (!canvasController.state.isEraserActive) {
            canvasController.toggleEraser()
        }
    }

    fun selectAdjustOverlayMode() {
        stage = StudioStage.WIREFRAME
        ensureRigLayerVisible("wireframe_3d")
        ensureRigLayerVisible("base_forms_3d")
        showUnderdrawingAndAi = true
    }

    fun hasHandStrokes(): Boolean =
        canvasController.state.layers.any { it.kind == LayerKind.HAND_DRAWN && it.strokes.isNotEmpty() }

    fun clearActiveDrawing() {
        val active = canvasController.activeLayer() ?: return
        if (canvasController.clearLayer(active.id)) {
            capturedSketchAnchors = null
            recomputeGestureTelemetry()
            showToast("Sketch cleared")
        }
    }

    fun morphDrawingToOverlay() {
        val targetLayer = canvasController.activeLayer()?.takeIf { it.kind == LayerKind.HAND_DRAWN && it.strokes.isNotEmpty() }
            ?: canvasController.state.layers.firstOrNull { it.kind == LayerKind.HAND_DRAWN && it.strokes.isNotEmpty() }

        if (targetLayer == null) {
            showToast("Draw a sketch first", 1600L)
            return
        }

        val w = ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH.toFloat()
        val h = ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT.toFloat()
        val targetAnchors = StrokeProportionMorpher.extractJointMap(projectedScene)
        val sourceAnchors = capturedSketchAnchors
            ?: StrokeProportionMorpher.inferSketchAnchorsFromStrokes(targetLayer.strokes, w, h, targetAnchors)

        val morphed = StrokeProportionMorpher.morphStrokes(
            strokes = targetLayer.strokes,
            srcAnchors = sourceAnchors,
            dstAnchors = targetAnchors,
            canvasWidth = w,
            canvasHeight = h,
            idSuffix = currentEpochMs().toString(),
        )
        if (canvasController.replaceLayerStrokes(targetLayer.id, morphed)) {
            capturedSketchAnchors = targetAnchors
            recomputeGestureTelemetry()
            showToast("Morphed to ${activeBlueprint.name}!", 1600L)
        }
    }

    fun addCompletedStroke(buffer: MutableStrokeBuffer) {
        if (buffer.size <= 0) return
        val state = canvasController.state
        val layer = canvasController.activeLayer() ?: return
        if (layer.locked || state.isEraserActive) return

        val strokeId = "s_${currentEpochMs()}_${strokeCounter++}"
        val stroke = buffer.toVectorStroke(
            id = strokeId,
            layerId = layer.id,
            brush = state.activeBrush,
            colorArgb = state.activeColorArgb,
            baseWidthPx = state.activeBrush.baseWidthPx,
            opacity = state.activeBrush.opacity,
        )
        if (canvasController.addStroke(stroke)) {
            if (capturedSketchAnchors == null) {
                capturedSketchAnchors = StrokeProportionMorpher.extractJointMap(projectedScene)
            }
            if (layer.role == HamptonRole.GESTURE || layer.role == HamptonRole.ANATOMY_GESTURE) {
                recomputeGestureTelemetry()
            }
        }
    }

    fun eraseAt(x: Float, y: Float, radiusPx: Float = BrushPreset.ERASER.baseWidthPx * 0.7f) {
        if (canvasController.eraseNearPoint(x, y, radiusPx)) {
            recomputeGestureTelemetry()
        }
    }

    fun addNewHandLayer() {
        val count = canvasController.state.layers.count { it.kind == LayerKind.HAND_DRAWN } + 1
        val newLayer = DrawingLayer(
            id = "custom_${currentEpochMs()}_$count",
            name = "Study Layer $count",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.ORGANIC_CONTOUR,
            visible = true,
            opacity = 1.0f,
            sendToAi = true,
        )
        if (canvasController.addLayer(newLayer)) {
            canvasController.selectActiveLayer(newLayer.id)
        }
    }

    fun switchLayerTemplate(template: LayerTemplateOption) {
        val layers = when (template) {
            LayerTemplateOption.FULL_FIGURE -> LayerTemplates.fullFigureHamptonStack()
            LayerTemplateOption.GESTURE_SPRINT -> LayerTemplates.timedGestureSprintStack()
            LayerTemplateOption.ANATOMY_GSV -> LayerTemplates.anatomyGsvStudyStack()
            LayerTemplateOption.HEAD_9_STEP -> LayerTemplates.headNineStepStack()
        }
        activeTemplate = template
        canvasController = CanvasController(initialLayers = layers)
        gestureTelemetry = null
        latestCritique = null
        showToast("Template: ${template.label}")
    }

    fun selectGestureTimer(option: GestureTimerOption) {
        gestureTimerOption = option
        timerJob?.cancel()
        val secs = option.seconds
        if (secs == null) {
            timerRemainingSec = null
            return
        }
        timerRemainingSec = secs
        timerJob = scope.launch {
            var remaining = secs
            while (remaining > 0) {
                delay(1000L)
                remaining--
                timerRemainingSec = remaining
            }
            showToast("Time's up! (${option.label})", 2200L)
        }
    }

    fun requestNewInventionPose(hint: String? = null) {
        if (isAiBusy) return
        scope.launch {
            isAiBusy = true
            try {
                val repo = activeMentorRepository()
                val result = repo.generateInventionPose(activeBlueprint, hint)
                result.onSuccess { response ->
                    activePrompt = response.promptCard
                    pose = response.pose.copy(characterId = activeBlueprint.id)
                    syncLightAnglesFromPose(pose.lightDirection)
                    selectedJoint = null
                    refreshRigAndScene()
                    ensureRigLayerVisible("base_forms_3d")
                    showToast("Pose: ${response.promptCard.title}", 1800L)
                }.onFailure { err ->
                    showToast("Pose error: ${err.message ?: "Unknown"}", 2500L)
                }
            } finally {
                isAiBusy = false
            }
        }
    }

    fun requestFitWireframeToGesture() {
        if (isAiBusy) return
        scope.launch {
            isAiBusy = true
            try {
                val state = canvasController.state
                val gestureLayer = state.layers.firstOrNull {
                    it.kind == LayerKind.HAND_DRAWN && it.role == HamptonRole.GESTURE && it.strokes.isNotEmpty()
                } ?: state.layers.firstOrNull {
                    it.kind == LayerKind.HAND_DRAWN && it.strokes.isNotEmpty()
                }

                if (gestureLayer == null) {
                    showToast("Draw a sketch first", 1800L)
                    return@launch
                }

                if (isUsingOfflineMock()) {
                    // Instant pure-Kotlin on-device 3D-constrained pose fit from your actual strokes!
                    val fittedPose = SketchPoseFitter.fitPoseToStrokes(
                        blueprint = activeBlueprint,
                        currentPose = pose,
                        strokes = gestureLayer.strokes,
                        canvasWidth = ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH.toFloat(),
                        canvasHeight = ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT.toFloat(),
                        viewportAspect = viewportAspect,
                    )
                    pose = fittedPose
                    selectedJoint = null
                    refreshRigAndScene()
                    capturedSketchAnchors = StrokeProportionMorpher.extractJointMap(projectedScene)
                    ensureRigLayerVisible("wireframe_3d")
                    ensureRigLayerVisible("base_forms_3d")
                    showToast("Overlay fitted to sketch!", 1800L)
                    return@launch
                }

                val pngBase64 = rasterizer.rasterizeLayersToPngBase64(
                    layers = listOf(gestureLayer),
                    canvasWidth = ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH,
                    canvasHeight = ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT,
                    maxLongEdge = 1024,
                )
                val telemetryJson = gestureTelemetry?.let { compactJson.encodeToString(it) }
                val payload = LayerExportPayload(
                    targetLayerPngBase64 = pngBase64,
                    contextLayersPngBase64 = null,
                    targetRole = gestureLayer.role,
                    includedLayerNames = listOf(gestureLayer.name),
                    projectedRigJson = HamptonFormsBuilder.buildSummaryJson(
                        activeBlueprint,
                        pose,
                        solvedRig,
                        projectedScene,
                        viewportAspect,
                    ).toJsonString(),
                    gestureTelemetryJson = telemetryJson,
                )

                val result = activeMentorRepository().fitWireframeToGesture(activeBlueprint, payload)
                result.onSuccess { response ->
                    pose = response.pose.copy(characterId = activeBlueprint.id)
                    syncLightAnglesFromPose(pose.lightDirection)
                    selectedJoint = null
                    refreshRigAndScene()
                    capturedSketchAnchors = StrokeProportionMorpher.extractJointMap(projectedScene)
                    ensureRigLayerVisible("wireframe_3d")
                    ensureRigLayerVisible("base_forms_3d")
                    showToast("Overlay fitted by Gemini!", 1800L)
                }.onFailure { err ->
                    // Graceful fallback to instant on-device fit if network/API fails
                    pose = SketchPoseFitter.fitPoseToStrokes(
                        blueprint = activeBlueprint,
                        currentPose = pose,
                        strokes = gestureLayer.strokes,
                        canvasWidth = ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH.toFloat(),
                        canvasHeight = ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT.toFloat(),
                        viewportAspect = viewportAspect,
                    )
                    selectedJoint = null
                    refreshRigAndScene()
                    capturedSketchAnchors = StrokeProportionMorpher.extractJointMap(projectedScene)
                    showToast("Fitted locally (${err.message?.take(32) ?: "offline"})", 2200L)
                }
            } finally {
                isAiBusy = false
            }
        }
    }

    fun requestCritiqueSelectedLayers() {
        if (isAiBusy) return
        scope.launch {
            isAiBusy = true
            try {
                val selectedLayers = canvasController.getSelectedAiLayers()
                val activeLayer = canvasController.activeLayer()
                val targetLayer = if (activeLayer != null && activeLayer.kind == LayerKind.HAND_DRAWN) {
                    activeLayer
                } else {
                    selectedLayers.lastOrNull { it.kind == LayerKind.HAND_DRAWN } ?: activeLayer
                }

                if (targetLayer == null) {
                    showToast("No target layer selected", 1800L)
                    return@launch
                }

                val contextLayers = selectedLayers.filter { it.id != targetLayer.id && it.kind == LayerKind.HAND_DRAWN }
                val targetPng = rasterizer.rasterizeLayersToPngBase64(
                    layers = listOf(targetLayer),
                    canvasWidth = ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH,
                    canvasHeight = ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT,
                    maxLongEdge = 1024,
                )
                val contextPng = if (contextLayers.isNotEmpty()) {
                    rasterizer.rasterizeLayersToPngBase64(
                        layers = contextLayers,
                        canvasWidth = ThreeSurfacePoolPlan.DEFAULT_CANVAS_WIDTH,
                        canvasHeight = ThreeSurfacePoolPlan.DEFAULT_CANVAS_HEIGHT,
                        maxLongEdge = 1024,
                    )
                } else {
                    null
                }

                val rigSummary = HamptonFormsBuilder.buildSummaryJson(
                    activeBlueprint,
                    pose,
                    solvedRig,
                    projectedScene,
                    viewportAspect,
                ).toJsonString()
                val telemetryJson = gestureTelemetry?.let { compactJson.encodeToString(it) }

                val payload = LayerExportPayload(
                    targetLayerPngBase64 = targetPng,
                    contextLayersPngBase64 = contextPng,
                    targetRole = targetLayer.role,
                    includedLayerNames = selectedLayers.map { it.name },
                    projectedRigJson = rigSummary,
                    gestureTelemetryJson = telemetryJson,
                )

                val result = activeMentorRepository().critiqueSelectedLayers(payload, scaffoldingLevel)
                result.onSuccess { critique ->
                    latestCritique = critique
                    showUnderdrawingAndAi = true
                    showToast("Critique ready (${critique.coachingCards.size} cards)", 1800L)
                }.onFailure { err ->
                    showToast("Critique error: ${err.message ?: "Unknown"}", 2500L)
                }
            } finally {
                isAiBusy = false
            }
        }
    }

    fun saveCurrentProject(title: String? = null) {
        val resolvedTitle = title?.trim()?.takeIf { it.isNotEmpty() } ?: currentProjectTitle
        currentProjectTitle = resolvedTitle
        val state = canvasController.state
        val promptJson = activePrompt?.let { compactJson.encodeToString(it) }
        val project = HamptonProject(
            id = currentProjectId,
            title = resolvedTitle,
            updatedAtMs = currentEpochMs(),
            characterId = activeBlueprint.id,
            pose = pose,
            layers = state.layers,
            activeLayerId = state.activeLayerId,
            activePrompt = promptJson,
        )
        scope.launch {
            storageRepository.saveProject(project)
            refreshProjects()
            showToast("Saved: $resolvedTitle")
        }
    }

    fun loadProject(id: String) {
        scope.launch {
            val loaded = storageRepository.loadProject(id)
            if (loaded == null) {
                showToast("Project not found")
                return@launch
            }
            val matchedCharacter = savedCharacters.firstOrNull { it.id == loaded.characterId }
                ?: CharacterPresets.byId(loaded.characterId)
                ?: activeBlueprint
            activeBlueprint = matchedCharacter
            currentProjectId = loaded.id
            currentProjectTitle = loaded.title
            pose = loaded.pose
            syncLightAnglesFromPose(loaded.pose.lightDirection)
            canvasController = CanvasController(
                initialLayers = loaded.layers,
                initialActiveLayerId = loaded.activeLayerId,
            )
            activePrompt = loaded.activePrompt?.let { raw ->
                runCatching { compactJson.decodeFromString<InventionPromptCard>(raw) }.getOrNull()
            }
            latestCritique = null
            selectedJoint = null
            refreshRigAndScene()
            recomputeGestureTelemetry()
            showToast("Loaded: ${loaded.title}")
        }
    }

    fun deleteProject(id: String) {
        scope.launch {
            storageRepository.deleteProject(id)
            refreshProjects()
            showToast("Project deleted")
        }
    }

    fun createNewProject() {
        currentProjectId = "study_${currentEpochMs()}"
        currentProjectTitle = "Untitled Figure Study"
        pose = PoseRig3D.neutral(activeBlueprint)
        syncLightAnglesFromPose(pose.lightDirection)
        switchLayerTemplate(activeTemplate)
        activePrompt = null
        latestCritique = null
        selectedJoint = null
        refreshRigAndScene()
        showToast("New study created")
    }

    fun saveCharacter(blueprint: CharacterBlueprint) {
        val clean = blueprint.copy(dimensions = blueprint.dimensions.coerced())
        activeBlueprint = clean
        pose = pose.copy(
            characterId = clean.id,
            camera = pose.camera.copy(targetY = clean.dimensions.headHeightUnits * 0.5f),
        )
        refreshRigAndScene()
        scope.launch {
            storageRepository.saveCharacter(clean)
            refreshCharacters()
            showToast("Character saved: ${clean.name}")
        }
    }

    fun previewCharacterDimensions(blueprint: CharacterBlueprint) {
        activeBlueprint = blueprint.copy(dimensions = blueprint.dimensions.coerced())
        refreshRigAndScene()
    }

    fun selectCharacter(id: String) {
        val chosen = savedCharacters.firstOrNull { it.id == id } ?: CharacterPresets.byId(id) ?: return
        activeBlueprint = chosen
        pose = pose.copy(
            characterId = chosen.id,
            camera = pose.camera.copy(targetY = chosen.dimensions.headHeightUnits * 0.5f),
            lockedDrawingCamera = pose.lockedDrawingCamera?.copy(targetY = chosen.dimensions.headHeightUnits * 0.5f),
        )
        refreshRigAndScene()
        showToast("Character: ${chosen.name}")
    }

    fun saveApiKey(key: String) {
        apiKeyProvider.setApiKey(key)
        apiKeyConfigured = !apiKeyProvider.getApiKey().isNullOrBlank()
        apiTestStatus = if (apiKeyConfigured) "Key saved locally" else "Key cleared (Offline Mock active)"
    }

    fun testApiKey() {
        if (isTestingApi) return
        scope.launch {
            isTestingApi = true
            apiTestStatus = "Testing connection..."
            try {
                val res = activeMentorRepository().testConnection()
                apiTestStatus = res.fold(
                    onSuccess = { it },
                    onFailure = { "Error: ${it.message ?: "Connection failed"}" },
                )
            } finally {
                isTestingApi = false
            }
        }
    }

    fun updateViewportAspect(aspect: Float) {
        if (!aspect.isFinite() || aspect <= 0.1f) return
        if (kotlin.math.abs(aspect - viewportAspect) > 0.01f) {
            viewportAspect = aspect
            rebuildProjectedScene()
        }
    }

    suspend fun refreshCharacters() {
        savedCharacters = storageRepository.listCharacters().ifEmpty { CharacterPresets.all }
    }

    suspend fun refreshProjects() {
        savedProjects = storageRepository.listProjects()
    }

    private fun effectivePoseForEditing(): PoseRig3D =
        if (pose.lockedDrawingCamera != null && isOrbitPeeking) {
            pose.copy(lockedDrawingCamera = null)
        } else {
            pose
        }

    private fun refreshRigAndScene() {
        solvedRig = RigKinematics.solveWorldPositions(activeBlueprint, pose)
        rebuildProjectedScene()
    }

    private fun rebuildProjectedScene() {
        val scenePose = effectivePoseForEditing()
        projectedScene = HamptonFormsBuilder.buildScene(
            blueprint = activeBlueprint,
            pose = scenePose,
            solved = solvedRig,
            viewportAspect = viewportAspect,
        )
    }

    private fun syncLightAnglesFromPose(lightDir: Vec3) {
        val n = lightDir.normalizedOr(PoseRig3D.DEFAULT_LIGHT_DIRECTION)
        lightElevationDeg = (asin(n.y.coerceIn(-1f, 1f)) * RAD_TO_DEG).coerceIn(-80f, 85f)
        lightAzimuthDeg = atan2(n.x, n.z) * RAD_TO_DEG
    }

    private fun recomputeGestureTelemetry() {
        val layers = canvasController.state.layers
        val gestureLayer = layers.firstOrNull { it.role == HamptonRole.GESTURE && it.kind == LayerKind.HAND_DRAWN }
            ?: layers.firstOrNull { it.role == HamptonRole.ANATOMY_GESTURE && it.kind == LayerKind.HAND_DRAWN }
        if (gestureLayer == null || gestureLayer.strokes.isEmpty()) {
            gestureTelemetry = null
            return
        }
        val analyses = ArrayList<com.inventionstudio.geometry.StrokeAnalysis>(gestureLayer.strokes.size)
        val lengths = ArrayList<Float>(gestureLayer.strokes.size)
        for (s in gestureLayer.strokes) {
            val a = HamptonGeometryAnalyzer.analyzeStroke(s.xs, s.ys, s.pressures)
            analyses.add(a)
            lengths.add(a.lengthPx)
        }
        gestureTelemetry = HamptonGeometryAnalyzer.analyzeGestureLayer(analyses, lengths)
    }

    companion object {
        fun brushDisplayName(brush: BrushPreset): String = when (brush) {
            BrushPreset.COL_ERASE_BLUE -> "Col-Erase Blue"
            BrushPreset.COL_ERASE_RED -> "Col-Erase Red"
            BrushPreset.VIOLET_FORM -> "Violet Form"
            BrushPreset.TERRACOTTA_ANATOMY -> "Terracotta"
            BrushPreset.GRAPHITE_HS -> "Graphite H/S"
            BrushPreset.ERASER -> "Eraser"
        }

        private fun currentEpochMs(): Long = currentEpochMillis()
    }
}
