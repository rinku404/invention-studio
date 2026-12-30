package com.inventionstudio.compose

import com.inventionstudio.canvas.VectorStroke
import com.inventionstudio.rig3d.CharacterBlueprint
import com.inventionstudio.rig3d.DEG_TO_RAD
import com.inventionstudio.rig3d.EulerAngles
import com.inventionstudio.rig3d.HamptonFormsBuilder
import com.inventionstudio.rig3d.IkSolver3D
import com.inventionstudio.rig3d.JointId
import com.inventionstudio.rig3d.JointRomConstraints
import com.inventionstudio.rig3d.PoseRig3D
import com.inventionstudio.rig3d.ProjectedRigScene
import com.inventionstudio.rig3d.RAD_TO_DEG
import com.inventionstudio.rig3d.RigKinematics
import com.inventionstudio.rig3d.Vec2
import com.inventionstudio.rig3d.Vec3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/**
 * Pure-Kotlin on-device engine that:
 * 1) Fits a 3D-constrained Hampton wireframe pose directly to a user's hand-drawn sketch strokes.
 * 2) Smoothly morphs hand-drawn [VectorStroke]s onto a target [CharacterBlueprint]'s proportions
 *    and overlay pose via Inverse-Distance-Weighted (IDW) anchor deformation.
 */
object SketchPoseFitter {

    fun fitPoseToStrokes(
        blueprint: CharacterBlueprint,
        currentPose: PoseRig3D,
        strokes: List<VectorStroke>,
        canvasWidth: Float,
        canvasHeight: Float,
        viewportAspect: Float,
    ): PoseRig3D {
        val pts = collectNormalizedPoints(strokes, canvasWidth, canvasHeight)
        if (pts.size < 4) return currentPose

        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (p in pts) {
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }

        val sketchHeight = (maxY - minY).coerceIn(0.14f, 0.92f)
        val sketchWidth = (maxX - minX).coerceIn(0.06f, 0.92f)
        val sketchCenterX = (minX + maxX) * 0.5f
        val sketchCenterY = (minY + maxY) * 0.5f

        // 1. Compute camera distance so the character's exact head-height matches the sketch height
        val fovRad = currentPose.camera.fovDeg.coerceIn(22f, 65f) * DEG_TO_RAD
        val halfTan = tan(fovRad * 0.5f).coerceAtLeast(0.15f)
        val charHeight = blueprint.dimensions.headHeightUnits
        val desiredDistance = (charHeight / (2f * halfTan * sketchHeight)).coerceIn(5.0f, 22.0f)

        val baseCam = currentPose.effectiveCamera.copy(
            distance = desiredDistance,
            targetY = charHeight * 0.5f,
        )

        // Start from a neutral pose at the fitted camera so proportions stay exact
        var fitted = PoseRig3D.neutral(blueprint).copy(
            camera = baseCam,
            lockedDrawingCamera = currentPose.lockedDrawingCamera?.copy(
                distance = desiredDistance,
                targetY = charHeight * 0.5f,
            ),
            lightDirection = currentPose.lightDirection,
            allowStretch = currentPose.allowStretch,
        )

        // 2. Align rootPosition X/Y so the rig's projected vertical bounds match the sketch bounds
        val orbitCam = baseCam.toOrbitCamera(viewportAspect)
        val initialSolved = RigKinematics.solveWorldPositions(blueprint, fitted)
        val initialScene = HamptonFormsBuilder.buildScene(blueprint, fitted, initialSolved, viewportAspect)
        val rigMinY = initialScene.jointHandles.minOfOrNull { it.pos.y } ?: 0.15f
        val rigMaxY = initialScene.jointHandles.maxOfOrNull { it.pos.y } ?: 0.85f
        val rigCenterX = initialScene.jointHandles.map { it.pos.x }.average().toFloat()
        val rigCenterY = (rigMinY + rigMaxY) * 0.5f

        val deltaScreen = Vec2(sketchCenterX - rigCenterX, sketchCenterY - rigCenterY)
        val worldShift = orbitCam.unprojectScreenDelta(deltaScreen, desiredDistance)
        fitted = fitted.copy(
            rootPosition = Vec3(
                x = worldShift.x.coerceIn(-8f, 8f),
                y = worldShift.y.coerceIn(-5f, 5f),
                z = 0f,
            ),
        )

        // 3. Measure vertical-band centroids for spine lean & head tilt
        fun bandCentroidX(tStart: Float, tEnd: Float): Float? {
            val y0 = minY + sketchHeight * tStart
            val y1 = minY + sketchHeight * tEnd
            var sum = 0f
            var count = 0
            for (p in pts) {
                if (p.y in y0..y1) {
                    sum += p.x
                    count++
                }
            }
            return if (count > 0) sum / count else null
        }

        val headX = bandCentroidX(0.00f, 0.18f) ?: sketchCenterX
        val chestX = bandCentroidX(0.20f, 0.46f) ?: sketchCenterX
        val pelvisX = bandCentroidX(0.46f, 0.64f) ?: sketchCenterX

        // Spine lean roll angle from pelvis -> chest
        val dxSpine = chestX - pelvisX
        val dySpine = (0.55f - 0.33f) * sketchHeight
        val spineLeanDeg = (atan2(dxSpine, dySpine.coerceAtLeast(0.05f)) * RAD_TO_DEG * 0.7f)
            .coerceIn(-30f, 30f)

        val dxHead = headX - chestX
        val headTiltDeg = (atan2(dxHead, (0.24f * sketchHeight).coerceAtLeast(0.04f)) * RAD_TO_DEG * 0.55f)
            .coerceIn(-28f, 28f)

        val updatedRotations = fitted.jointRotations.toMutableMap()
        updatedRotations[JointId.PELVIS_ROOT] = JointRomConstraints.clamp(
            JointId.PELVIS_ROOT,
            EulerAngles(pitchDeg = 0f, yawDeg = 0f, rollDeg = -spineLeanDeg * 0.25f),
        )
        updatedRotations[JointId.LUMBAR] = JointRomConstraints.clamp(
            JointId.LUMBAR,
            EulerAngles(pitchDeg = 0f, yawDeg = 0f, rollDeg = -spineLeanDeg * 0.55f),
        )
        updatedRotations[JointId.THORACIC] = JointRomConstraints.clamp(
            JointId.THORACIC,
            EulerAngles(pitchDeg = 0f, yawDeg = 0f, rollDeg = -spineLeanDeg * 0.45f),
        )
        updatedRotations[JointId.CRANIUM] = JointRomConstraints.clamp(
            JointId.CRANIUM,
            EulerAngles(pitchDeg = 0f, yawDeg = 0f, rollDeg = -headTiltDeg),
        )
        fitted = fitted.copy(jointRotations = updatedRotations)

        // 4. Find extremal arm and foot targets in normalized sketch space and apply 3D-constrained IK
        val upperMinY = minY + sketchHeight * 0.12f
        val upperMaxY = minY + sketchHeight * 0.65f
        val lowerMinY = minY + sketchHeight * 0.68f

        var leftArmPt: Vec2? = null
        var rightArmPt: Vec2? = null
        var leftFootPt: Vec2? = null
        var rightFootPt: Vec2? = null

        for (p in pts) {
            if (p.y in upperMinY..upperMaxY) {
                if (leftArmPt == null || p.x < leftArmPt.x) leftArmPt = p
                if (rightArmPt == null || p.x > rightArmPt.x) rightArmPt = p
            }
            if (p.y >= lowerMinY) {
                if (p.x <= pelvisX + sketchWidth * 0.08f) {
                    if (leftFootPt == null || p.y > leftFootPt.y || (abs(p.y - leftFootPt.y) < 0.03f && p.x < leftFootPt.x)) {
                        leftFootPt = p
                    }
                }
                if (p.x >= pelvisX - sketchWidth * 0.08f) {
                    if (rightFootPt == null || p.y > rightFootPt.y || (abs(p.y - rightFootPt.y) < 0.03f && p.x > rightFootPt.x)) {
                        rightFootPt = p
                    }
                }
            }
        }

        // Only pull arms outward if the sketch actually extends beyond torso width
        val minArmSpread = sketchHeight * 0.12f
        leftArmPt?.takeIf { chestX - it.x > minArmSpread }?.let { target ->
            fitted = IkSolver3D.dragJointScreen(blueprint, fitted, JointId.WRIST_L, target, viewportAspect)
        }
        rightArmPt?.takeIf { it.x - chestX > minArmSpread }?.let { target ->
            fitted = IkSolver3D.dragJointScreen(blueprint, fitted, JointId.WRIST_R, target, viewportAspect)
        }
        leftFootPt?.let { target ->
            fitted = IkSolver3D.dragJointScreen(blueprint, fitted, JointId.ANKLE_L, target, viewportAspect)
        }
        rightFootPt?.let { target ->
            fitted = IkSolver3D.dragJointScreen(blueprint, fitted, JointId.ANKLE_R, target, viewportAspect)
        }

        return fitted
    }
}

object StrokeProportionMorpher {

    private val ANCHOR_JOINTS = listOf(
        JointId.CRANIUM,
        JointId.NECK_BASE_C7,
        JointId.THORACIC,
        JointId.PELVIS_ROOT,
        JointId.SHOULDER_L,
        JointId.SHOULDER_R,
        JointId.ELBOW_L,
        JointId.ELBOW_R,
        JointId.WRIST_L,
        JointId.WRIST_R,
        JointId.HIP_L,
        JointId.HIP_R,
        JointId.KNEE_L,
        JointId.KNEE_R,
        JointId.ANKLE_L,
        JointId.ANKLE_R,
    )

    fun extractJointMap(scene: ProjectedRigScene): Map<JointId, Vec2> {
        val out = LinkedHashMap<JointId, Vec2>(ANCHOR_JOINTS.size)
        for (h in scene.jointHandles) {
            if (h.jointId in ANCHOR_JOINTS) {
                out[h.jointId] = h.pos
            }
        }
        return out
    }

    /**
     * Infers approximate anatomical anchor points directly from raw sketch strokes so even a
     * freehand sketch (drawn before aligning the overlay) can be morphed onto the selected
     * Character Blueprint's proportions.
     */
    fun inferSketchAnchorsFromStrokes(
        strokes: List<VectorStroke>,
        canvasWidth: Float,
        canvasHeight: Float,
        targetJoints: Map<JointId, Vec2>,
    ): Map<JointId, Vec2> {
        val pts = collectNormalizedPoints(strokes, canvasWidth, canvasHeight)
        if (pts.size < 4 || targetJoints.isEmpty()) return targetJoints

        var sMinX = Float.POSITIVE_INFINITY
        var sMaxX = Float.NEGATIVE_INFINITY
        var sMinY = Float.POSITIVE_INFINITY
        var sMaxY = Float.NEGATIVE_INFINITY
        for (p in pts) {
            if (p.x < sMinX) sMinX = p.x
            if (p.x > sMaxX) sMaxX = p.x
            if (p.y < sMinY) sMinY = p.y
            if (p.y > sMaxY) sMaxY = p.y
        }
        val sH = (sMaxY - sMinY).coerceAtLeast(0.08f)
        val sW = (sMaxX - sMinX).coerceAtLeast(0.05f)
        val sCx = (sMinX + sMaxX) * 0.5f

        val tMinX = targetJoints.values.minOf { it.x }
        val tMaxX = targetJoints.values.maxOf { it.x }
        val tMinY = targetJoints.values.minOf { it.y }
        val tMaxY = targetJoints.values.maxOf { it.y }
        val tH = (tMaxY - tMinY).coerceAtLeast(0.08f)
        val tW = (tMaxX - tMinX).coerceAtLeast(0.05f)
        val tCx = (tMinX + tMaxX) * 0.5f

        // Map each target joint proportionally into the sketch's actual bounding box,
        // then refine toward local stroke density so the morph aligns sketch mass -> character proportions.
        val anchors = LinkedHashMap<JointId, Vec2>(targetJoints.size)
        for ((joint, tPos) in targetJoints) {
            val u = (tPos.x - tCx) / tW
            val v = (tPos.y - tMinY) / tH
            val approxX = sCx + u * sW
            val approxY = sMinY + v * sH

            // Pull gently toward nearby stroke points within a local neighborhood
            val radius = max(sH, sW) * 0.18f
            val rSq = radius * radius
            var sumX = approxX * 0.45f
            var sumY = approxY * 0.45f
            var weightSum = 0.45f
            for (p in pts) {
                val dx = p.x - approxX
                val dy = p.y - approxY
                val dSq = dx * dx + dy * dy
                if (dSq <= rSq) {
                    val w = 1f / (dSq + 0.004f)
                    sumX += p.x * w
                    sumY += p.y * w
                    weightSum += w
                }
            }
            anchors[joint] = Vec2(sumX / weightSum, sumY / weightSum)
        }
        return anchors
    }

    /**
     * Smoothly deforms every point of every [VectorStroke] using Shepard / Inverse-Distance-Weighted
     * interpolation from [srcAnchors] to [dstAnchors]. Returns brand-new strokes with fresh IDs
     * so Skia ribbon path caches invalidate cleanly.
     */
    fun morphStrokes(
        strokes: List<VectorStroke>,
        srcAnchors: Map<JointId, Vec2>,
        dstAnchors: Map<JointId, Vec2>,
        canvasWidth: Float,
        canvasHeight: Float,
        idSuffix: String,
    ): List<VectorStroke> {
        if (strokes.isEmpty()) return strokes

        val pairs = ArrayList<Pair<Vec2, Vec2>>(srcAnchors.size)
        for ((joint, src) in srcAnchors) {
            val dst = dstAnchors[joint] ?: continue
            if (src.isFinite() && dst.isFinite()) {
                pairs.add(src to dst)
            }
        }
        if (pairs.isEmpty()) return strokes

        val sigmaSq = 0.095f * 0.095f
        val invW = 1f / canvasWidth.coerceAtLeast(1f)
        val invH = 1f / canvasHeight.coerceAtLeast(1f)

        return strokes.mapIndexed { idx, stroke ->
            val n = stroke.pointCount
            val newXs = FloatArray(n)
            val newYs = FloatArray(n)
            for (i in 0 until n) {
                val nx = stroke.xs[i] * invW
                val ny = stroke.ys[i] * invH

                var dispX = 0f
                var dispY = 0f
                var wSum = 0f
                for ((src, dst) in pairs) {
                    val dx = nx - src.x
                    val dy = ny - src.y
                    val w = 1f / (dx * dx + dy * dy + sigmaSq)
                    dispX += (dst.x - src.x) * w
                    dispY += (dst.y - src.y) * w
                    wSum += w
                }

                val outNx = (nx + if (wSum > 1e-6f) dispX / wSum else 0f).coerceIn(-0.25f, 1.25f)
                val outNy = (ny + if (wSum > 1e-6f) dispY / wSum else 0f).coerceIn(-0.25f, 1.25f)
                newXs[i] = outNx * canvasWidth
                newYs[i] = outNy * canvasHeight
            }
            stroke.copy(
                id = "${stroke.id.substringBefore("_m")}_m${idSuffix}_$idx",
                xs = newXs,
                ys = newYs,
            )
        }
    }
}

private fun collectNormalizedPoints(
    strokes: List<VectorStroke>,
    canvasWidth: Float,
    canvasHeight: Float,
): List<Vec2> {
    val invW = 1f / canvasWidth.coerceAtLeast(1f)
    val invH = 1f / canvasHeight.coerceAtLeast(1f)
    val pts = ArrayList<Vec2>(256)
    for (stroke in strokes) {
        val count = stroke.pointCount
        val step = max(1, count / 48)
        var i = 0
        while (i < count) {
            val x = stroke.xs[i] * invW
            val y = stroke.ys[i] * invH
            if (x.isFinite() && y.isFinite()) {
                pts.add(Vec2(x, y))
            }
            i += step
        }
        if (count > 0 && (count - 1) % step != 0) {
            val last = count - 1
            val x = stroke.xs[last] * invW
            val y = stroke.ys[last] * invH
            if (x.isFinite() && y.isFinite()) {
                pts.add(Vec2(x, y))
            }
        }
    }
    return pts
}
