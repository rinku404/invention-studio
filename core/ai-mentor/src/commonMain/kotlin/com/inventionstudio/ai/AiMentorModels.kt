package com.inventionstudio.ai

import com.inventionstudio.geometry.HamptonRole
import com.inventionstudio.rig3d.JointId
import com.inventionstudio.rig3d.PoseRig3D
import com.inventionstudio.rig3d.Vec2
import kotlinx.serialization.Serializable

/**
 * Pedagogical scaffolding depth requested from the AI mentor.
 */
@Serializable
enum class ScaffoldingLevel {
    GUIDED,
    REDLINE,
    INVENTION,
}

/**
 * Actionable critique item grounded in a specific Michael Hampton principle.
 */
@Serializable
data class CoachingCard(
    val title: String,
    val hamptonPrinciple: String,
    val fix: String,
    val severity: String = "medium",
)

/**
 * Normalized [0..1] cubic Bezier redline curve drawn over the artist's canvas.
 */
@Serializable
data class RedlineCubicBezier(
    val p0: Vec2,
    val p1: Vec2,
    val p2: Vec2,
    val p3: Vec2,
    val label: String? = null,
    val colorHex: String = "#E53E3E",
)

/**
 * Normalized [0..1] anatomical landmark pin overlaid on the canvas.
 */
@Serializable
data class LandmarkPin(
    val label: String,
    val pos: Vec2,
    val note: String? = null,
)

/**
 * Structured critique returned for selected Hampton layers.
 */
@Serializable
data class HamptonCritiqueResponse(
    val targetLayerRole: HamptonRole,
    val overallRead: String,
    val coachingCards: List<CoachingCard>,
    val redlinePaths: List<RedlineCubicBezier> = emptyList(),
    val landmarkPins: List<LandmarkPin> = emptyList(),
    val plumbLineX: Float? = null,
    val suggestedDrillId: String? = null,
)

/**
 * Narrative "About To..." anticipation prompt card for figure invention.
 */
@Serializable
data class InventionPromptCard(
    val title: String,
    val actionVerb: String,
    val weightShift: String,
    val anticipationCue: String,
    val cameraHint: String,
    val lightHint: String,
)

/**
 * Invented 3D pose with narrative prompt metadata and contrapposto notes.
 */
@Serializable
data class InventionPoseResponse(
    val promptCard: InventionPromptCard,
    val pose: PoseRig3D,
    val contrappostoNotes: String,
)

/**
 * Fitted 3D wireframe pose inferred from a hand-drawn Gesture layer.
 */
@Serializable
data class FitWireframeResponse(
    val pose: PoseRig3D,
    val storyRead: String,
    val contrappostoNotes: String,
)

/**
 * Detected 2D anatomical landmark on the artist's sketch plus relative camera-depth hint.
 * [x], [y] are normalized [0..1] top-left image coordinates; [depthHint] is [-1..+1] where
 * negative = closer toward camera, 0 = neutral body plane, positive = farther away from camera.
 */
@Serializable
data class DetectedKeypoint(
    val x: Float,
    val y: Float,
    val depthHint: Float = 0f,
    val confidence: Float = 1f,
)

/**
 * Vision-detected 2D skeleton keypoints, foreshortening depth cues, and viewing orientation
 * extracted from the artist's sketch so our deterministic 3D IK solver can retarget the pose
 * cleanly onto the selected [CharacterBlueprint]'s real anatomical proportions.
 */
@Serializable
data class SketchKeypointsResponse(
    val cameraYawDeg: Float = 0f,
    val cameraPitchDeg: Float = 0f,
    val horizonNormalizedY: Float = 0.5f,
    val keypoints: Map<JointId, DetectedKeypoint> = emptyMap(),
    val storyRead: String = "",
    val proportionNotes: String = "",
)

/**
 * Multimodal payload exported from the layered canvas for AI mentor analysis.
 */
@Serializable
data class LayerExportPayload(
    val targetLayerPngBase64: String,
    val contextLayersPngBase64: String? = null,
    val targetRole: HamptonRole,
    val includedLayerNames: List<String>,
    val projectedRigJson: String? = null,
    val gestureTelemetryJson: String? = null,
)
