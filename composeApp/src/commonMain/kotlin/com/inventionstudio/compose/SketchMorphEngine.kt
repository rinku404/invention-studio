package com.inventionstudio.compose

import com.inventionstudio.ai.DetectedKeypoint
import com.inventionstudio.ai.SketchKeypointsResponse
import com.inventionstudio.canvas.VectorStroke
import com.inventionstudio.rig3d.CameraSpec
import com.inventionstudio.rig3d.CharacterBlueprint
import com.inventionstudio.rig3d.DEG_TO_RAD
import com.inventionstudio.rig3d.EulerAngles
import com.inventionstudio.rig3d.HamptonFormsBuilder
import com.inventionstudio.rig3d.IkSolver3D
import com.inventionstudio.rig3d.JointId
import com.inventionstudio.rig3d.JointRomConstraints
import com.inventionstudio.rig3d.PoseRig3D
import com.inventionstudio.rig3d.RAD_TO_DEG
import com.inventionstudio.rig3d.RigKinematics
import com.inventionstudio.rig3d.Vec2
import com.inventionstudio.rig3d.Vec3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan

/**
 * Pure-Kotlin on-device 3D-constrained sketch-to-pose fitter and post-LLM scale/position aligner.
 *
 * Preserves the character's 3D viewing orientation (`camera.yawDeg` and `camera.pitchDeg`),
 * aligns 2D screen tilt/roll, scale, and root position directly to the sketch's bounds, and solves
 * 3D-constrained IK arms & legs in the active camera view.
 */
object SketchPoseFitter {

    /**
     * Stage-2 Hybrid Solver: Translates Gemini Vision's detected 2D sketch keypoints, depth hints,
     * and viewing orientation (`cameraYawDeg`, `cameraPitchDeg`) cleanly onto the selected
     * [CharacterBlueprint]'s REAL anatomical proportions using deterministic 3D-constrained IK.
     *
     * Even if the user's sketch has stylized or rough proportions, every bone obeys [blueprint]'s
     * true head-height proportions while matching the sketch's limb directions, spine curve,
     * foreshortening depth, and viewing angle!
     */
    fun solvePoseFromKeypoints(
        blueprint: CharacterBlueprint,
        detected: SketchKeypointsResponse,
        strokes: List<VectorStroke>,
        canvasWidth: Float,
        canvasHeight: Float,
        viewportAspect: Float,
    ): PoseRig3D {
        val confident = detected.keypoints.filterValues { it.confidence >= 0.30f }
        if (confident.size < 3) {
            return fitPoseToStrokes(
                blueprint = blueprint,
                currentPose = frontFacingNeutralPose(blueprint).copy(
                    camera = defaultSceneCamera(blueprint.dimensions.headHeightUnits * 0.5f).copy(
                        yawDeg = detected.cameraYawDeg,
                        pitchDeg = detected.cameraPitchDeg,
                        horizonNormalizedY = detected.horizonNormalizedY,
                    ),
                ),
                strokes = strokes,
                canvasWidth = canvasWidth,
                canvasHeight = canvasHeight,
                viewportAspect = viewportAspect,
            )
        }

        val charHeight = blueprint.dimensions.headHeightUnits
        val fovDeg = 38f
        val fovRad = fovDeg * DEG_TO_RAD
        val halfTan = tan(fovRad * 0.5f).coerceAtLeast(0.15f)

        val minY = confident.values.minOf { it.y }
        val maxY = confident.values.maxOf { it.y }
        val minX = confident.values.minOf { it.x }
        val maxX = confident.values.maxOf { it.x }
        val kpSpan = max((maxY - minY), (maxX - minX) * 0.85f).coerceIn(0.14f, 0.92f)
        val initialDist = (charHeight / (2f * halfTan * kpSpan)).coerceIn(4.8f, 24.0f)

        val targetCam = CameraSpec(
            yawDeg = detected.cameraYawDeg,
            pitchDeg = detected.cameraPitchDeg,
            distance = initialDist,
            fovDeg = fovDeg,
            targetY = charHeight * 0.5f,
            horizonNormalizedY = detected.horizonNormalizedY.coerceIn(0.15f, 0.85f),
        )
        var pose = PoseRig3D.neutral(blueprint).copy(
            camera = targetCam,
            lockedDrawingCamera = null,
        )

        // 1. Orient spine (Pelvis -> Thoracic -> Neck -> Cranium) to match detected torso axis in camera view
        val kpPelvis = confident[JointId.PELVIS_ROOT]
        val kpThoracic = confident[JointId.THORACIC] ?: confident[JointId.NECK_BASE_C7]
        val kpHead = confident[JointId.CRANIUM]
        val yawRad = detected.cameraYawDeg * DEG_TO_RAD
        val cosYaw = cos(yawRad)
        val sinYaw = sin(yawRad)

        val rots = pose.jointRotations.toMutableMap()
        if (kpPelvis != null && kpThoracic != null) {
            val dx = (kpThoracic.x - kpPelvis.x) * viewportAspect
            val dy = kpPelvis.y - kpThoracic.y // positive when thoracic is above pelvis
            val torsoTiltDeg = (atan2(dx, dy.coerceAtLeast(0.02f)) * RAD_TO_DEG).coerceIn(-65f, 65f)
            val depthLeanDeg = ((kpThoracic.depthHint - kpPelvis.depthHint) * 32f).coerceIn(-35f, 35f)
            rots[JointId.PELVIS_ROOT] = JointRomConstraints.clamp(
                JointId.PELVIS_ROOT,
                EulerAngles(
                    pitchDeg = -torsoTiltDeg * sinYaw * 0.45f + depthLeanDeg * 0.45f,
                    yawDeg = 0f,
                    rollDeg = -torsoTiltDeg * cosYaw * 0.45f,
                ),
            )
            rots[JointId.LUMBAR] = JointRomConstraints.clamp(
                JointId.LUMBAR,
                EulerAngles(
                    pitchDeg = -torsoTiltDeg * sinYaw * 0.30f + depthLeanDeg * 0.35f,
                    yawDeg = 0f,
                    rollDeg = -torsoTiltDeg * cosYaw * 0.30f,
                ),
            )
            rots[JointId.THORACIC] = JointRomConstraints.clamp(
                JointId.THORACIC,
                EulerAngles(
                    pitchDeg = -torsoTiltDeg * sinYaw * 0.25f + depthLeanDeg * 0.20f,
                    yawDeg = 0f,
                    rollDeg = -torsoTiltDeg * cosYaw * 0.25f,
                ),
            )
        }
        if (kpThoracic != null && kpHead != null) {
            val hdx = (kpHead.x - kpThoracic.x) * viewportAspect
            val hdy = (kpThoracic.y - kpHead.y).coerceAtLeast(0.02f)
            val headTiltDeg = (atan2(hdx, hdy) * RAD_TO_DEG * 0.5f).coerceIn(-25f, 25f)
            rots[JointId.CRANIUM] = JointRomConstraints.clamp(
                JointId.CRANIUM,
                EulerAngles(
                    pitchDeg = ((kpHead.depthHint - kpThoracic.depthHint) * 20f).coerceIn(-20f, 20f),
                    yawDeg = 0f,
                    rollDeg = -headTiltDeg * cosYaw,
                ),
            )
        }
        pose = pose.copy(jointRotations = rots)

        // 2. Align rig scale & root position cleanly onto the detected sketch keypoints (or strokes)
        pose = alignPoseScaleAndPositionToStrokes(
            blueprint = blueprint,
            pose = pose,
            strokes = strokes,
            canvasWidth = canvasWidth,
            canvasHeight = canvasHeight,
            viewportAspect = viewportAspect,
        )

        // Helper: Translate a detected sketch limb joint into a direction-preserving target scaled
        // onto the REAL character's bone proportions!
        fun retargetLimbJoint(
            anchorJoint: JointId,
            kpAnchor: DetectedKeypoint?,
            kpMid: DetectedKeypoint?,
            kpEnd: DetectedKeypoint?,
            midJoint: JointId,
            endJoint: JointId,
        ) {
            if (kpEnd == null && kpMid == null) return
            val solved = RigKinematics.solveWorldPositions(blueprint, pose)
            val scene = HamptonFormsBuilder.buildScene(blueprint, pose, solved, viewportAspect)
            val rigAnchorPos = scene.jointHandles.firstOrNull { it.jointId == anchorJoint }?.pos ?: return

            // If we have both anchor and end in the sketch, translate the end relative to the REAL rig's anchor
            // so even if the sketch's torso was shorter/wider, the limb points in the EXACT drawn direction!
            if (kpMid != null) {
                val targetMid = if (kpAnchor != null) {
                    Vec2(
                        x = (rigAnchorPos.x + (kpMid.x - kpAnchor.x)).coerceIn(0f, 1f),
                        y = (rigAnchorPos.y + (kpMid.y - kpAnchor.y)).coerceIn(0f, 1f),
                    )
                } else {
                    Vec2(kpMid.x, kpMid.y)
                }
                pose = IkSolver3D.dragJointScreen(blueprint, pose, midJoint, targetMid, viewportAspect)
                if (abs(kpMid.depthHint) > 0.12f) {
                    pose = IkSolver3D.adjustJointDepth(blueprint, pose, midJoint, kpMid.depthHint * 1.4f, viewportAspect)
                }
            }
            if (kpEnd != null) {
                val targetEnd = if (kpAnchor != null) {
                    Vec2(
                        x = (rigAnchorPos.x + (kpEnd.x - kpAnchor.x)).coerceIn(0f, 1f),
                        y = (rigAnchorPos.y + (kpEnd.y - kpAnchor.y)).coerceIn(0f, 1f),
                    )
                } else {
                    Vec2(kpEnd.x, kpEnd.y)
                }
                pose = IkSolver3D.dragJointScreen(blueprint, pose, endJoint, targetEnd, viewportAspect)
                if (abs(kpEnd.depthHint) > 0.12f) {
                    pose = IkSolver3D.adjustJointDepth(blueprint, pose, endJoint, kpEnd.depthHint * 1.8f, viewportAspect)
                }
            }
        }

        // 3. Two-pass 3D-constrained IK retargeting for all 4 limbs onto REAL character proportions
        repeat(2) {
            retargetLimbJoint(
                anchorJoint = JointId.SHOULDER_L,
                kpAnchor = confident[JointId.SHOULDER_L],
                kpMid = confident[JointId.ELBOW_L],
                kpEnd = confident[JointId.WRIST_L],
                midJoint = JointId.ELBOW_L,
                endJoint = JointId.WRIST_L,
            )
            retargetLimbJoint(
                anchorJoint = JointId.SHOULDER_R,
                kpAnchor = confident[JointId.SHOULDER_R],
                kpMid = confident[JointId.ELBOW_R],
                kpEnd = confident[JointId.WRIST_R],
                midJoint = JointId.ELBOW_R,
                endJoint = JointId.WRIST_R,
            )
            retargetLimbJoint(
                anchorJoint = JointId.HIP_L,
                kpAnchor = confident[JointId.HIP_L],
                kpMid = confident[JointId.KNEE_L],
                kpEnd = confident[JointId.ANKLE_L],
                midJoint = JointId.KNEE_L,
                endJoint = JointId.ANKLE_L,
            )
            retargetLimbJoint(
                anchorJoint = JointId.HIP_R,
                kpAnchor = confident[JointId.HIP_R],
                kpMid = confident[JointId.KNEE_R],
                kpEnd = confident[JointId.ANKLE_R],
                midJoint = JointId.KNEE_R,
                endJoint = JointId.ANKLE_R,
            )
        }

        // Final position polish so the retargeted character sits cleanly over the sketch
        return alignPoseScaleAndPositionToStrokes(
            blueprint = blueprint,
            pose = pose,
            strokes = strokes,
            canvasWidth = canvasWidth,
            canvasHeight = canvasHeight,
            viewportAspect = viewportAspect,
        )
    }

    /**
     * Keeps a Gemini-generated (or existing) 3D pose's exact joint angles and camera viewing orientation
     * (`yawDeg`, `pitchDeg`), while solving `camera.distance` and `rootPosition` so the projected 3D rig
     * overlays the drawn sketch at the exact screen position and size.
     */
    fun alignPoseScaleAndPositionToStrokes(
        blueprint: CharacterBlueprint,
        pose: PoseRig3D,
        strokes: List<VectorStroke>,
        canvasWidth: Float,
        canvasHeight: Float,
        viewportAspect: Float,
    ): PoseRig3D {
        val pts = collectNormalizedPoints(strokes, canvasWidth, canvasHeight)
        if (pts.size < 4) return pose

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
        val sketchSpan = max(sketchHeight, sketchWidth * 0.85f)

        var aligned = pose.copy(
            characterId = blueprint.id,
            lockedDrawingCamera = null,
        )

        // 2-pass exact camera distance & root X/Y alignment in the pose's OWN camera view!
        repeat(2) {
            val solved = RigKinematics.solveWorldPositions(blueprint, aligned)
            val scene = HamptonFormsBuilder.buildScene(blueprint, aligned, solved, viewportAspect)
            if (scene.jointHandles.isEmpty()) return aligned

            val rMinX = scene.jointHandles.minOf { it.pos.x }
            val rMaxX = scene.jointHandles.maxOf { it.pos.x }
            val rMinY = scene.jointHandles.minOf { it.pos.y }
            val rMaxY = scene.jointHandles.maxOf { it.pos.y }
            val rigH = (rMaxY - rMinY).coerceAtLeast(0.06f)
            val rigW = (rMaxX - rMinX).coerceAtLeast(0.04f)
            val rigSpan = max(rigH, rigW * 0.85f)

            val scaleAdjust = (rigSpan / sketchSpan).coerceIn(0.45f, 2.2f)
            val nextDist = (aligned.camera.distance * scaleAdjust).coerceIn(4.5f, 24.5f)
            aligned = aligned.copy(camera = aligned.camera.copy(distance = nextDist))

            val solved2 = RigKinematics.solveWorldPositions(blueprint, aligned)
            val scene2 = HamptonFormsBuilder.buildScene(blueprint, aligned, solved2, viewportAspect)
            val rCx = (scene2.jointHandles.minOf { it.pos.x } + scene2.jointHandles.maxOf { it.pos.x }) * 0.5f
            val rCy = (scene2.jointHandles.minOf { it.pos.y } + scene2.jointHandles.maxOf { it.pos.y }) * 0.5f

            val cam = aligned.camera.toOrbitCamera(viewportAspect)
            val worldShift = cam.unprojectScreenDelta(
                deltaNormalized2D = Vec2(sketchCenterX - rCx, sketchCenterY - rCy),
                depth = nextDist,
            )
            aligned = aligned.copy(
                rootPosition = Vec3(
                    x = (aligned.rootPosition.x + worldShift.x).coerceIn(-10f, 10f),
                    y = (aligned.rootPosition.y + worldShift.y).coerceIn(-6f, 6f),
                    z = (aligned.rootPosition.z + worldShift.z).coerceIn(-10f, 10f),
                ),
            )
        }
        return aligned
    }

    /**
     * On-device sketch fitter: preserves the active character's current 3D viewing angle
     * (`camera.yawDeg` & `camera.pitchDeg`), matches overall 2D tilt/orientation via PCA,
     * aligns scale & position, and solves 3D-constrained IK for arms and legs in that view.
     */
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
        var sumX = 0f
        var sumY = 0f
        for (p in pts) {
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
            sumX += p.x
            sumY += p.y
        }

        val meanX = sumX / pts.size
        val meanY = sumY / pts.size
        val sketchHeight = (maxY - minY).coerceIn(0.14f, 0.92f)
        val sketchWidth = (maxX - minX).coerceIn(0.06f, 0.92f)

        // 1. Preserve the user's current viewing orientation (yawDeg & pitchDeg)!
        val preservedYawDeg = currentPose.effectiveCamera.yawDeg
        val preservedPitchDeg = currentPose.effectiveCamera.pitchDeg
        val fovDeg = currentPose.effectiveCamera.fovDeg.coerceIn(24f, 60f)
        val fovRad = fovDeg * DEG_TO_RAD
        val halfTan = tan(fovRad * 0.5f).coerceAtLeast(0.15f)
        val charHeight = blueprint.dimensions.headHeightUnits
        val initialDist = (charHeight / (2f * halfTan * max(sketchHeight, sketchWidth * 0.75f))).coerceIn(4.8f, 24.0f)

        var fitted = PoseRig3D.neutral(blueprint).copy(
            camera = currentPose.effectiveCamera.copy(
                yawDeg = preservedYawDeg,
                pitchDeg = preservedPitchDeg,
                fovDeg = fovDeg,
                distance = initialDist,
                targetY = charHeight * 0.5f,
            ),
            lockedDrawingCamera = null,
            lightDirection = currentPose.lightDirection,
            allowStretch = currentPose.allowStretch,
        )

        // 2. Estimate overall body tilt (2D PCA major axis) so diagonal/leaning/sideways sketches
        // orient the character along the drawn axis!
        var covXX = 0f
        var covYY = 0f
        var covXY = 0f
        for (p in pts) {
            val dx = (p.x - meanX) * viewportAspect
            val dy = p.y - meanY
            covXX += dx * dx
            covYY += dy * dy
            covXY += dx * dy
        }
        // Major eigenvector angle in screen space (0 = horizontal right, +90 = downward)
        val pcaRad = 0.5f * atan2(2f * covXY, covXX - covYY)
        var ux = cos(pcaRad)
        var uy = sin(pcaRad)
        // Ensure axis points UPWARD (negative screen Y) unless nearly horizontal
        if (uy > 0f) {
            ux = -ux
            uy = -uy
        }
        // Tilt angle relative to straight up (0, -1): positive = leaning screen-right, negative = screen-left
        val rawTiltDeg = atan2(ux, -uy) * RAD_TO_DEG
        val clampedTiltDeg = rawTiltDeg.coerceIn(-75f, 75f)

        // Map screen-plane tilt into world pelvis pitch/roll respecting the current camera yaw!
        val yawRad = preservedYawDeg * DEG_TO_RAD
        val cosYaw = cos(yawRad)
        val sinYaw = sin(yawRad)
        val rots = fitted.jointRotations.toMutableMap()
        rots[JointId.PELVIS_ROOT] = JointRomConstraints.clamp(
            JointId.PELVIS_ROOT,
            EulerAngles(
                pitchDeg = -clampedTiltDeg * sinYaw * 0.55f,
                yawDeg = 0f,
                rollDeg = -clampedTiltDeg * cosYaw * 0.55f,
            ),
        )
        rots[JointId.LUMBAR] = JointRomConstraints.clamp(
            JointId.LUMBAR,
            EulerAngles(
                pitchDeg = -clampedTiltDeg * sinYaw * 0.25f,
                yawDeg = 0f,
                rollDeg = -clampedTiltDeg * cosYaw * 0.25f,
            ),
        )
        rots[JointId.THORACIC] = JointRomConstraints.clamp(
            JointId.THORACIC,
            EulerAngles(
                pitchDeg = -clampedTiltDeg * sinYaw * 0.20f,
                yawDeg = 0f,
                rollDeg = -clampedTiltDeg * cosYaw * 0.20f,
            ),
        )
        fitted = fitted.copy(jointRotations = rots)

        // 3. Align exact scale & screen position onto the sketch in the preserved camera view
        fitted = alignPoseScaleAndPositionToStrokes(
            blueprint = blueprint,
            pose = fitted,
            strokes = strokes,
            canvasWidth = canvasWidth,
            canvasHeight = canvasHeight,
            viewportAspect = viewportAspect,
        )

        // 4. Detect arms & legs relative to projected shoulders/hips in the CURRENT view orientation
        val preSolved = RigKinematics.solveWorldPositions(blueprint, fitted)
        val preScene = HamptonFormsBuilder.buildScene(blueprint, fitted, preSolved, viewportAspect)
        val shoulderL = preScene.jointHandles.firstOrNull { it.jointId == JointId.SHOULDER_L }?.pos
        val shoulderR = preScene.jointHandles.firstOrNull { it.jointId == JointId.SHOULDER_R }?.pos
        val hipL = preScene.jointHandles.firstOrNull { it.jointId == JointId.HIP_L }?.pos
        val hipR = preScene.jointHandles.firstOrNull { it.jointId == JointId.HIP_R }?.pos
        val cranium = preScene.jointHandles.firstOrNull { it.jointId == JointId.CRANIUM }?.pos
        val pelvis = preScene.jointHandles.firstOrNull { it.jointId == JointId.PELVIS_ROOT }?.pos

        if (shoulderL == null || shoulderR == null || hipL == null || hipR == null || cranium == null || pelvis == null) {
            return fitted
        }

        val chestX = (shoulderL.x + shoulderR.x) * 0.5f
        val chestY = (shoulderL.y + shoulderR.y) * 0.5f
        val pelvisX = pelvis.x
        val pelvisY = pelvis.y
        val headRadius = sketchHeight * 0.11f
        val torsoHalfW = sketchHeight * 0.085f

        val isProfileView = abs(sinYaw) > 0.72f
        val screenLeftWristId = if (shoulderL.x <= shoulderR.x) JointId.WRIST_L else JointId.WRIST_R
        val screenRightWristId = if (shoulderL.x <= shoulderR.x) JointId.WRIST_R else JointId.WRIST_L
        val screenLeftShoulder = if (shoulderL.x <= shoulderR.x) shoulderL else shoulderR
        val screenRightShoulder = if (shoulderL.x <= shoulderR.x) shoulderR else shoulderL

        val screenLeftAnkleId = if (hipL.x <= hipR.x) JointId.ANKLE_L else JointId.ANKLE_R
        val screenRightAnkleId = if (hipL.x <= hipR.x) JointId.ANKLE_R else JointId.ANKLE_L
        val screenLeftHip = if (hipL.x <= hipR.x) hipL else hipR
        val screenRightHip = if (hipL.x <= hipR.x) hipR else hipL

        var leftArmTarget: Vec2? = null
        var leftArmScore = 0f
        var rightArmTarget: Vec2? = null
        var rightArmScore = 0f

        for (p in pts) {
            if (p.y > pelvisY + sketchHeight * 0.22f) continue
            if (hypot(p.x - cranium.x, p.y - cranium.y) < headRadius) continue
            if (!isProfileView && p.y > cranium.y + headRadius * 0.5f && abs(p.x - chestX) < torsoHalfW) continue

            if (p.x < chestX) {
                val d = hypot(p.x - screenLeftShoulder.x, p.y - screenLeftShoulder.y)
                if (d > leftArmScore) {
                    leftArmScore = d
                    leftArmTarget = p
                }
            } else {
                val d = hypot(p.x - screenRightShoulder.x, p.y - screenRightShoulder.y)
                if (d > rightArmScore) {
                    rightArmScore = d
                    rightArmTarget = p
                }
            }
        }

        var leftFootTarget: Vec2? = null
        var leftFootScore = 0f
        var rightFootTarget: Vec2? = null
        var rightFootScore = 0f
        val lowerStartY = pelvisY + sketchHeight * 0.14f

        for (p in pts) {
            if (p.y < lowerStartY) continue
            if (p.x <= pelvisX + sketchHeight * 0.04f) {
                val d = hypot(p.x - screenLeftHip.x, p.y - screenLeftHip.y) + (p.y - lowerStartY) * 0.6f
                if (d > leftFootScore) {
                    leftFootScore = d
                    leftFootTarget = p
                }
            }
            if (p.x >= pelvisX - sketchHeight * 0.04f) {
                val d = hypot(p.x - screenRightHip.x, p.y - screenRightHip.y) + (p.y - lowerStartY) * 0.6f
                if (d > rightFootScore) {
                    rightFootScore = d
                    rightFootTarget = p
                }
            }
        }

        val minArmReach = sketchHeight * 0.10f
        repeat(2) {
            if (leftArmTarget != null && leftArmScore > minArmReach) {
                fitted = IkSolver3D.dragJointScreen(blueprint, fitted, screenLeftWristId, leftArmTarget, viewportAspect)
            }
            if (rightArmTarget != null && rightArmScore > minArmReach) {
                fitted = IkSolver3D.dragJointScreen(blueprint, fitted, screenRightWristId, rightArmTarget, viewportAspect)
            }
            if (leftFootTarget != null) {
                fitted = IkSolver3D.dragJointScreen(blueprint, fitted, screenLeftAnkleId, leftFootTarget, viewportAspect)
            }
            if (rightFootTarget != null) {
                fitted = IkSolver3D.dragJointScreen(blueprint, fitted, screenRightAnkleId, rightFootTarget, viewportAspect)
            }
        }

        @Suppress("UNUSED_VARIABLE")
        val unusedY = chestY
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
