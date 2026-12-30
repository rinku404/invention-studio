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
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.tan

/**
 * Pure-Kotlin on-device 3D-constrained sketch-to-pose fitter.
 * Analyzes hand-drawn sketch strokes to align scale, position, spine lean, head tilt,
 * and 3D-constrained IK arms & legs (including raised/overhead arms and wide stances)
 * onto the selected [CharacterBlueprint]'s exact proportions.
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

        // Find torso core X using median/mean of middle vertical band (25%..62%) so an outstretched
        // arm on one side doesn't bias the body center sideways!
        val torsoPts = pts.filter { it.y in (minY + sketchHeight * 0.24f)..(minY + sketchHeight * 0.62f) }
        val coreX = if (torsoPts.isNotEmpty()) {
            val sortedX = torsoPts.map { it.x }.sorted()
            sortedX[sortedX.size / 2]
        } else {
            (minX + maxX) * 0.5f
        }

        // Estimate head top vs raised hands: look near coreX within 0.22 * sketchHeight horizontally
        val coreHalfSpan = max(sketchHeight * 0.16f, sketchWidth * 0.28f)
        val centralPts = pts.filter { abs(it.x - coreX) <= coreHalfSpan }
        val headTopY = centralPts.minOfOrNull { it.y } ?: minY
        val footBottomY = pts.maxOfOrNull { it.y } ?: maxY
        val bodyHeight = (footBottomY - headTopY).coerceIn(0.14f, 0.92f)
        val bodyCenterY = (headTopY + footBottomY) * 0.5f

        // 1. Clean front-facing camera scaled so the character's head-to-foot height matches bodyHeight
        val fovDeg = currentPose.effectiveCamera.fovDeg.coerceIn(24f, 60f)
        val fovRad = fovDeg * DEG_TO_RAD
        val halfTan = tan(fovRad * 0.5f).coerceAtLeast(0.15f)
        val charHeight = blueprint.dimensions.headHeightUnits
        var desiredDistance = (charHeight / (2f * halfTan * bodyHeight)).coerceIn(4.8f, 24.0f)

        var fitted = frontFacingNeutralPose(blueprint).copy(
            camera = currentPose.effectiveCamera.copy(
                yawDeg = 0f,
                pitchDeg = 0f,
                fovDeg = fovDeg,
                distance = desiredDistance,
                targetY = charHeight * 0.5f,
                horizonNormalizedY = 0.5f,
            ),
            lockedDrawingCamera = null,
            lightDirection = currentPose.lightDirection,
            allowStretch = currentPose.allowStretch,
        )

        // 2-pass exact bounding alignment (distance + root X/Y) so projected head->ankle matches sketch
        repeat(2) {
            val cam = fitted.camera.toOrbitCamera(viewportAspect)
            val solved = RigKinematics.solveWorldPositions(blueprint, fitted)
            val scene = HamptonFormsBuilder.buildScene(blueprint, fitted, solved, viewportAspect)
            val headPos = scene.jointHandles.firstOrNull { it.jointId == JointId.CRANIUM }?.pos
            val footL = scene.jointHandles.firstOrNull { it.jointId == JointId.ANKLE_L }?.pos
            val footR = scene.jointHandles.firstOrNull { it.jointId == JointId.ANKLE_R }?.pos
            val rigTop = (headPos?.y ?: 0.15f) - (bodyHeight / charHeight) * 0.45f
            val rigBottom = max(footL?.y ?: 0.85f, footR?.y ?: 0.85f)
            val rigHeight = (rigBottom - rigTop).coerceAtLeast(0.08f)

            val scaleAdjust = (rigHeight / bodyHeight).coerceIn(0.65f, 1.55f)
            desiredDistance = (fitted.camera.distance * scaleAdjust).coerceIn(4.8f, 24.0f)
            fitted = fitted.copy(camera = fitted.camera.copy(distance = desiredDistance))

            val solved2 = RigKinematics.solveWorldPositions(blueprint, fitted)
            val scene2 = HamptonFormsBuilder.buildScene(blueprint, fitted, solved2, viewportAspect)
            val pelvisPos = scene2.jointHandles.firstOrNull { it.jointId == JointId.PELVIS_ROOT }?.pos
                ?: Vec2(0.5f, 0.5f)
            val top2 = (scene2.jointHandles.firstOrNull { it.jointId == JointId.CRANIUM }?.pos?.y ?: 0.15f) -
                (bodyHeight / charHeight) * 0.45f
            val bot2 = max(
                scene2.jointHandles.firstOrNull { it.jointId == JointId.ANKLE_L }?.pos?.y ?: 0.85f,
                scene2.jointHandles.firstOrNull { it.jointId == JointId.ANKLE_R }?.pos?.y ?: 0.85f,
            )
            val rigCenterY = (top2 + bot2) * 0.5f
            val shiftWorld = fitted.camera.toOrbitCamera(viewportAspect).unprojectScreenDelta(
                deltaNormalized2D = Vec2(coreX - pelvisPos.x, bodyCenterY - rigCenterY),
                depth = desiredDistance,
            )
            fitted = fitted.copy(
                rootPosition = Vec3(
                    x = (fitted.rootPosition.x + shiftWorld.x).coerceIn(-10f, 10f),
                    y = (fitted.rootPosition.y + shiftWorld.y).coerceIn(-6f, 6f),
                    z = 0f,
                ),
            )
        }

        // 3. Spine lean & head tilt from vertical core bands
        fun coreBandX(t0: Float, t1: Float): Float? {
            val y0 = headTopY + bodyHeight * t0
            val y1 = headTopY + bodyHeight * t1
            val band = centralPts.filter { it.y in y0..y1 }
            return if (band.isNotEmpty()) band.map { it.x }.average().toFloat() else null
        }

        val headX = coreBandX(0.00f, 0.16f) ?: coreX
        val chestX = coreBandX(0.20f, 0.44f) ?: coreX
        val pelvisX = coreBandX(0.45f, 0.62f) ?: coreX

        val spineLeanDeg = (atan2(chestX - pelvisX, (0.24f * bodyHeight).coerceAtLeast(0.04f)) * RAD_TO_DEG * 0.75f)
            .coerceIn(-34f, 34f)
        val headTiltDeg = (atan2(headX - chestX, (0.22f * bodyHeight).coerceAtLeast(0.04f)) * RAD_TO_DEG * 0.65f)
            .coerceIn(-28f, 28f)

        val rots = fitted.jointRotations.toMutableMap()
        rots[JointId.PELVIS_ROOT] = JointRomConstraints.clamp(
            JointId.PELVIS_ROOT,
            EulerAngles(0f, 0f, -spineLeanDeg * 0.25f),
        )
        rots[JointId.LUMBAR] = JointRomConstraints.clamp(
            JointId.LUMBAR,
            EulerAngles(0f, 0f, -spineLeanDeg * 0.50f),
        )
        rots[JointId.THORACIC] = JointRomConstraints.clamp(
            JointId.THORACIC,
            EulerAngles(0f, 0f, -spineLeanDeg * 0.45f),
        )
        rots[JointId.CRANIUM] = JointRomConstraints.clamp(
            JointId.CRANIUM,
            EulerAngles(0f, 0f, -headTiltDeg),
        )
        fitted = fitted.copy(jointRotations = rots)

        // 4. Detect arms (including raised arms above head!) & legs relative to projected shoulders & hips
        val preSolved = RigKinematics.solveWorldPositions(blueprint, fitted)
        val preScene = HamptonFormsBuilder.buildScene(blueprint, fitted, preSolved, viewportAspect)
        val shoulderL = preScene.jointHandles.firstOrNull { it.jointId == JointId.SHOULDER_L }?.pos ?: Vec2(chestX - 0.08f, headTopY + bodyHeight * 0.22f)
        val shoulderR = preScene.jointHandles.firstOrNull { it.jointId == JointId.SHOULDER_R }?.pos ?: Vec2(chestX + 0.08f, headTopY + bodyHeight * 0.22f)
        val hipL = preScene.jointHandles.firstOrNull { it.jointId == JointId.HIP_L }?.pos ?: Vec2(pelvisX - 0.05f, headTopY + bodyHeight * 0.52f)
        val hipR = preScene.jointHandles.firstOrNull { it.jointId == JointId.HIP_R }?.pos ?: Vec2(pelvisX + 0.05f, headTopY + bodyHeight * 0.52f)

        val headRadiusX = bodyHeight * 0.095f
        val torsoHalfW = bodyHeight * 0.085f
        val upperCutoffY = headTopY + bodyHeight * 0.66f
        val lowerStartY = headTopY + bodyHeight * 0.64f

        // Left arm target: point on screen-left (note: in front-facing view, character's RIGHT arm is on screen-left,
        // character's LEFT arm is on screen-right — match by whichever shoulder is closer horizontally!)
        val leftScreenShoulderId = if (shoulderL.x < shoulderR.x) JointId.SHOULDER_L else JointId.SHOULDER_R
        val leftScreenWristId = if (shoulderL.x < shoulderR.x) JointId.WRIST_L else JointId.WRIST_R
        val rightScreenWristId = if (shoulderL.x < shoulderR.x) JointId.WRIST_R else JointId.WRIST_L
        val leftScreenShoulderPos = if (shoulderL.x < shoulderR.x) shoulderL else shoulderR
        val rightScreenShoulderPos = if (shoulderL.x < shoulderR.x) shoulderR else shoulderL

        val leftScreenAnkleId = if (hipL.x < hipR.x) JointId.ANKLE_L else JointId.ANKLE_R
        val rightScreenAnkleId = if (hipL.x < hipR.x) JointId.ANKLE_R else JointId.ANKLE_L
        val leftScreenHipPos = if (hipL.x < hipR.x) hipL else hipR
        val rightScreenHipPos = if (hipL.x < hipR.x) hipR else hipL

        // Find farthest arm tip on screen-left and screen-right outside head/torso core
        var leftArmTarget: Vec2? = null
        var leftArmScore = 0f
        var rightArmTarget: Vec2? = null
        var rightArmScore = 0f

        for (p in pts) {
            if (p.y > upperCutoffY) continue
            val isInHeadCore = p.y < headTopY + bodyHeight * 0.19f && abs(p.x - headX) < headRadiusX
            if (isInHeadCore) continue
            val isInTorsoCore = p.y >= headTopY + bodyHeight * 0.19f && abs(p.x - chestX) < torsoHalfW
            if (isInTorsoCore) continue

            if (p.x < chestX) {
                val dist = hypot(p.x - leftScreenShoulderPos.x, p.y - leftScreenShoulderPos.y)
                if (dist > leftArmScore) {
                    leftArmScore = dist
                    leftArmTarget = p
                }
            } else {
                val dist = hypot(p.x - rightScreenShoulderPos.x, p.y - rightScreenShoulderPos.y)
                if (dist > rightArmScore) {
                    rightArmScore = dist
                    rightArmTarget = p
                }
            }
        }

        // Find farthest foot points on screen-left and screen-right in lower leg zone
        var leftFootTarget: Vec2? = null
        var leftFootScore = 0f
        var rightFootTarget: Vec2? = null
        var rightFootScore = 0f

        for (p in pts) {
            if (p.y < lowerStartY) continue
            if (p.x <= pelvisX + bodyHeight * 0.04f) {
                val dist = hypot(p.x - leftScreenHipPos.x, p.y - leftScreenHipPos.y) + (p.y - lowerStartY) * 0.6f
                if (dist > leftFootScore) {
                    leftFootScore = dist
                    leftFootTarget = p
                }
            }
            if (p.x >= pelvisX - bodyHeight * 0.04f) {
                val dist = hypot(p.x - rightScreenHipPos.x, p.y - rightScreenHipPos.y) + (p.y - lowerStartY) * 0.6f
                if (dist > rightFootScore) {
                    rightFootScore = dist
                    rightFootTarget = p
                }
            }
        }

        // 2-pass 3D-constrained IK so arms & legs converge cleanly onto the sketch extremities
        val minArmReach = bodyHeight * 0.09f
        repeat(2) {
            if (leftArmTarget != null && leftArmScore > minArmReach) {
                fitted = IkSolver3D.dragJointScreen(blueprint, fitted, leftScreenWristId, leftArmTarget, viewportAspect)
            }
            if (rightArmTarget != null && rightArmScore > minArmReach) {
                fitted = IkSolver3D.dragJointScreen(blueprint, fitted, rightScreenWristId, rightArmTarget, viewportAspect)
            }
            if (leftFootTarget != null) {
                fitted = IkSolver3D.dragJointScreen(blueprint, fitted, leftScreenAnkleId, leftFootTarget, viewportAspect)
            }
            if (rightFootTarget != null) {
                fitted = IkSolver3D.dragJointScreen(blueprint, fitted, rightScreenAnkleId, rightFootTarget, viewportAspect)
            }
        }

        @Suppress("UNUSED_VARIABLE")
        val unused = leftScreenShoulderId
        return fitted
    }
}

private fun collectNormalizedPoints(
    strokes: List<VectorStroke>,
    canvasWidth: Float,
    canvasHeight: Float,
): List<Vec2> {
    val invW = 1f / canvasWidth.coerceAtLeast(1f)
    val invH = 1f / canvasHeight.coerceAtLeast(1f)
    val pts = ArrayList<Vec2>(512)
    for (stroke in strokes) {
        val count = stroke.pointCount
        val step = max(1, count / 64)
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
