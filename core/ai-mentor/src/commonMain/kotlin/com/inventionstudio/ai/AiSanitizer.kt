package com.inventionstudio.ai

import com.inventionstudio.rig3d.BoneId
import com.inventionstudio.rig3d.CameraSpec
import com.inventionstudio.rig3d.EulerAngles
import com.inventionstudio.rig3d.JointId
import com.inventionstudio.rig3d.JointRomConstraints
import com.inventionstudio.rig3d.PoseRig3D
import com.inventionstudio.rig3d.Vec2
import com.inventionstudio.rig3d.Vec3

/**
 * Post-LLM sanitization utilities enforcing anatomical ROM limits, valid camera/light bounds,
 * normalized [0..1] redline coordinates, and clean JSON extraction from model text.
 */
object AiSanitizer {

    private const val MIN_FOV_DEG = 20f
    private const val MAX_FOV_DEG = 70f
    private const val MIN_CAMERA_DIST = 4f
    private const val MAX_CAMERA_DIST = 25f
    private const val MIN_CAMERA_PITCH_DEG = -65f
    private const val MAX_CAMERA_PITCH_DEG = 65f
    private const val MIN_HORIZON_Y = 0.1f
    private const val MAX_HORIZON_Y = 0.9f
    private const val MAX_COACHING_CARDS = 3

    /**
     * Clamps every joint rotation via [JointRomConstraints.clamp], clamps camera parameters
     * (`fovDeg` 20..70, `distance` 4..25, `pitchDeg` -65..65, `horizonNormalizedY` 0.1..0.9),
     * ensures finite coordinates, and normalizes `lightDirection`.
     */
    fun clampPoseToRom(pose: PoseRig3D): PoseRig3D {
        val clampedJoints = LinkedHashMap<JointId, EulerAngles>(pose.jointRotations.size)
        for ((jointId, euler) in pose.jointRotations) {
            val finiteEuler = EulerAngles(
                pitchDeg = finiteOr(euler.pitchDeg, 0f),
                yawDeg = finiteOr(euler.yawDeg, 0f),
                rollDeg = finiteOr(euler.rollDeg, 0f),
            )
            clampedJoints[jointId] = JointRomConstraints.clamp(jointId, finiteEuler)
        }

        val safeRoot = Vec3(
            x = finiteOr(pose.rootPosition.x, 0f).coerceIn(-10f, 10f),
            y = finiteOr(pose.rootPosition.y, 0f).coerceIn(-5f, 10f),
            z = finiteOr(pose.rootPosition.z, 0f).coerceIn(-10f, 10f),
        )

        val clampedCamera = sanitizeCamera(pose.camera)
        val clampedLockedCamera = pose.lockedDrawingCamera?.let(::sanitizeCamera)

        val rawLight = pose.lightDirection
        val finiteLight = Vec3(
            x = finiteOr(rawLight.x, PoseRig3D.DEFAULT_LIGHT_DIRECTION.x),
            y = finiteOr(rawLight.y, PoseRig3D.DEFAULT_LIGHT_DIRECTION.y),
            z = finiteOr(rawLight.z, PoseRig3D.DEFAULT_LIGHT_DIRECTION.z),
        )
        val safeLight = finiteLight.normalizedOr(PoseRig3D.DEFAULT_LIGHT_DIRECTION)

        val safeOverrides = if (pose.boneLengthsOverride.isEmpty()) {
            emptyMap()
        } else {
            pose.boneLengthsOverride.entries
                .filter { (_, len) -> len.isFinite() && len > 0.05f }
                .associate { (bone: BoneId, len: Float) -> bone to len.coerceIn(0.05f, 5f) }
        }

        return pose.copy(
            rootPosition = safeRoot,
            jointRotations = clampedJoints,
            camera = clampedCamera,
            lightDirection = safeLight,
            lockedDrawingCamera = clampedLockedCamera,
            boneLengthsOverride = safeOverrides,
        )
    }

    /**
     * Caps coaching cards to at most 3 and clamps all redline/landmark coordinates to [0f..1f]
     * finite values.
     */
    fun sanitizeCritique(response: HamptonCritiqueResponse): HamptonCritiqueResponse {
        val safeCards = response.coachingCards.take(MAX_COACHING_CARDS)
        val safePaths = response.redlinePaths.map { path ->
            path.copy(
                p0 = clampUnitVec2(path.p0),
                p1 = clampUnitVec2(path.p1),
                p2 = clampUnitVec2(path.p2),
                p3 = clampUnitVec2(path.p3),
                colorHex = path.colorHex.takeIf { it.isNotBlank() } ?: "#E53E3E",
            )
        }
        val safePins = response.landmarkPins.map { pin ->
            pin.copy(pos = clampUnitVec2(pin.pos))
        }
        val safePlumbX = response.plumbLineX
            ?.takeIf { it.isFinite() }
            ?.coerceIn(0f, 1f)

        return response.copy(
            coachingCards = safeCards,
            redlinePaths = safePaths,
            landmarkPins = safePins,
            plumbLineX = safePlumbX,
        )
    }

    /**
     * Strips markdown code fences (such as ```` ```json ... ``` ````) and surrounding prose
     * to recover the underlying JSON object or array.
     */
    fun extractJsonFromModelText(raw: String): String {
        var text = raw.trim()
        if (text.isEmpty()) return ""

        // Strip fenced code block if present anywhere in the response
        val fenceStart = text.indexOf("```")
        if (fenceStart >= 0) {
            val afterOpening = text.substring(fenceStart + 3)
            val newlineIdx = afterOpening.indexOf('\n')
            val bodyStart = if (newlineIdx >= 0) {
                val langTag = afterOpening.substring(0, newlineIdx).trim()
                if (langTag.isEmpty() || langTag.equals("json", ignoreCase = true) || langTag.all { it.isLetterOrDigit() }) {
                    afterOpening.substring(newlineIdx + 1)
                } else {
                    afterOpening
                }
            } else {
                afterOpening
            }
            val fenceEnd = bodyStart.lastIndexOf("```")
            text = (if (fenceEnd >= 0) bodyStart.substring(0, fenceEnd) else bodyStart).trim()
        }

        if (text.startsWith("{") && text.endsWith("}")) return text
        if (text.startsWith("[") && text.endsWith("]")) return text

        // Fallback: locate outermost JSON object or array delimiters
        val objStart = text.indexOf('{')
        val objEnd = text.lastIndexOf('}')
        val arrStart = text.indexOf('[')
        val arrEnd = text.lastIndexOf(']')

        return when {
            objStart >= 0 && objEnd > objStart && (arrStart < 0 || objStart < arrStart) ->
                text.substring(objStart, objEnd + 1).trim()
            arrStart >= 0 && arrEnd > arrStart ->
                text.substring(arrStart, arrEnd + 1).trim()
            else -> text
        }
    }

    private fun sanitizeCamera(camera: CameraSpec): CameraSpec {
        val yaw = normalizeAngle180(finiteOr(camera.yawDeg, 20f))
        val pitch = finiteOr(camera.pitchDeg, 8f).coerceIn(MIN_CAMERA_PITCH_DEG, MAX_CAMERA_PITCH_DEG)
        val distance = finiteOr(camera.distance, 11.5f).coerceIn(MIN_CAMERA_DIST, MAX_CAMERA_DIST)
        val fov = finiteOr(camera.fovDeg, 38f).coerceIn(MIN_FOV_DEG, MAX_FOV_DEG)
        val targetY = finiteOr(camera.targetY, 3.75f).coerceIn(-5f, 15f)
        val horizonY = finiteOr(camera.horizonNormalizedY, 0.5f).coerceIn(MIN_HORIZON_Y, MAX_HORIZON_Y)
        return CameraSpec(
            yawDeg = yaw,
            pitchDeg = pitch,
            distance = distance,
            fovDeg = fov,
            targetY = targetY,
            horizonNormalizedY = horizonY,
        )
    }

    private fun clampUnitVec2(v: Vec2): Vec2 = Vec2(
        x = finiteOr(v.x, 0.5f).coerceIn(0f, 1f),
        y = finiteOr(v.y, 0.5f).coerceIn(0f, 1f),
    )

    private fun finiteOr(value: Float, fallback: Float): Float =
        if (value.isFinite()) value else fallback

    private fun normalizeAngle180(deg: Float): Float {
        var a = deg % 360f
        if (a > 180f) a -= 360f
        if (a < -180f) a += 360f
        return a
    }
}
