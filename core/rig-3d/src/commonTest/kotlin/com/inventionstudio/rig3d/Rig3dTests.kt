package com.inventionstudio.rig3d

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class Rig3dTests {

    private val eps = 1e-4f

    @Test
    fun math3dEulerQuatAndOrbitCameraRoundTrip() {
        val euler = EulerAngles(pitchDeg = 28f, yawDeg = -47f, rollDeg = 19f)
        val q = euler.toQuat()
        val back = q.toEuler()
        assertEquals(euler.pitchDeg, back.pitchDeg, 0.01f)
        assertEquals(euler.yawDeg, back.yawDeg, 0.01f)
        assertEquals(euler.rollDeg, back.rollDeg, 0.01f)

        val cam = OrbitCamera(
            yawDeg = 25f,
            pitchDeg = 12f,
            distance = 10f,
            fovDeg = 40f,
            targetY = 3.75f,
            horizonNormalizedY = 0.42f,
            aspect = 1.6f
        )
        val worldPt = Vec3(0.8f, 4.2f, -0.6f)
        val proj = cam.project(worldPt)
        assertTrue(proj.isInFrontOfCamera)
        assertTrue(proj.normalized2D.isFinite())

        val unprojected = cam.unprojectAtDepth(proj.normalized2D, proj.cameraDepth)
        assertEquals(worldPt.x, unprojected.x, 1e-3f)
        assertEquals(worldPt.y, unprojected.y, 1e-3f)
        assertEquals(worldPt.z, unprojected.z, 1e-3f)

        val deltaScreen = Vec2(0.05f, -0.04f)
        val deltaWorld = cam.unprojectScreenDelta(deltaScreen, proj.cameraDepth)
        val movedProj = cam.project(worldPt + deltaWorld)
        assertEquals(proj.normalized2D.x + deltaScreen.x, movedProj.normalized2D.x, 1e-3f)
        assertEquals(proj.normalized2D.y + deltaScreen.y, movedProj.normalized2D.y, 1e-3f)
    }

    @Test
    fun characterPresetsAndSerializationRoundTrip() {
        for (preset in CharacterPresets.all) {
            val solved = RigKinematics.solveWorldPositions(preset, PoseRig3D.neutral(preset))
            val crownY = solved.jointPositions.getValue(JointId.CRANIUM).y + RigKinematics.CRANIUM_RADIUS
            assertEquals(preset.dimensions.headHeightUnits, crownY, 0.05f)
            assertEquals(25, solved.jointPositions.size)
            assertEquals(24, solved.boneFrames.size)
            assertEquals(17, solved.landmarks.size)
        }

        val pose = PoseRig3D.neutral(CharacterPresets.Heroic80).copy(
            jointRotations = mapOf(JointId.ELBOW_L to EulerAngles(0f, -45f, 0f)),
            lockedDrawingCamera = CameraSpec(yawDeg = 30f, pitchDeg = 5f, distance = 12f, fovDeg = 35f, targetY = 4f, horizonNormalizedY = 0.45f)
        )
        val encoded = Json.encodeToString(pose)
        val decoded = Json.decodeFromString<PoseRig3D>(encoded)
        assertEquals(pose, decoded)
        assertEquals(30f, decoded.effectiveCamera.yawDeg, eps)
    }

    @Test
    fun boneLengthInvarianceDuringTwoBoneIkDrag() {
        val blueprint = CharacterPresets.Natural75
        var pose = PoseRig3D.neutral(blueprint).copy(allowStretch = false)

        val expectedUpperArmL = RigKinematics.restBoneLength(blueprint, BoneId.UPPER_ARM_L)
        val expectedForearmL = RigKinematics.restBoneLength(blueprint, BoneId.FOREARM_L)
        val expectedThighR = RigKinematics.restBoneLength(blueprint, BoneId.THIGH_R)
        val expectedShinR = RigKinematics.restBoneLength(blueprint, BoneId.SHIN_R)

        // Drag wrist across several targets including far out of reach
        val wristTargets = listOf(
            Vec2(0.75f, 0.35f),
            Vec2(0.52f, 0.45f),
            Vec2(0.95f, 0.10f),
            Vec2(0.30f, 0.55f)
        )
        for (target in wristTargets) {
            pose = IkSolver3D.dragJointScreen(blueprint, pose, JointId.WRIST_L, target, viewportAspect = 1.6f)
            val solved = RigKinematics.solveWorldPositions(blueprint, pose)
            val shoulder = solved.jointPositions.getValue(JointId.SHOULDER_L)
            val elbow = solved.jointPositions.getValue(JointId.ELBOW_L)
            val wrist = solved.jointPositions.getValue(JointId.WRIST_L)
            assertEquals(expectedUpperArmL, shoulder.distanceTo(elbow), 1e-3f)
            assertEquals(expectedForearmL, elbow.distanceTo(wrist), 1e-3f)
        }

        // Drag right ankle
        val ankleTargets = listOf(
            Vec2(0.42f, 0.72f),
            Vec2(0.38f, 0.60f),
            Vec2(0.15f, 0.90f)
        )
        for (target in ankleTargets) {
            pose = IkSolver3D.dragJointScreen(blueprint, pose, JointId.ANKLE_R, target, viewportAspect = 1.6f)
            val solved = RigKinematics.solveWorldPositions(blueprint, pose)
            val hip = solved.jointPositions.getValue(JointId.HIP_R)
            val knee = solved.jointPositions.getValue(JointId.KNEE_R)
            val ankle = solved.jointPositions.getValue(JointId.ANKLE_R)
            assertEquals(expectedThighR, hip.distanceTo(knee), 1e-3f)
            assertEquals(expectedShinR, knee.distanceTo(ankle), 1e-3f)
        }

        // Spine FABRIK drag preserves lumbar and thoracic lengths
        val expectedLumbar = RigKinematics.restBoneLength(blueprint, BoneId.SPINE_LUMBAR)
        val expectedThoracic = RigKinematics.restBoneLength(blueprint, BoneId.SPINE_THORACIC)
        val spinePose = IkSolver3D.dragJointScreen(blueprint, pose, JointId.CRANIUM, Vec2(0.58f, 0.22f), viewportAspect = 1.6f)
        val solvedSpine = RigKinematics.solveWorldPositions(blueprint, spinePose)
        val pelvis = solvedSpine.jointPositions.getValue(JointId.PELVIS_ROOT)
        val lumbar = solvedSpine.jointPositions.getValue(JointId.LUMBAR)
        val thoracic = solvedSpine.jointPositions.getValue(JointId.THORACIC)
        assertEquals(expectedLumbar, pelvis.distanceTo(lumbar), 1e-3f)
        assertEquals(expectedThoracic, lumbar.distanceTo(thoracic), 1e-3f)
    }

    @Test
    fun romClampingPreventsBackwardElbowAndKneeHyperextension() {
        // Direct ROM clamping checks
        val hyperElbowL = JointRomConstraints.clamp(JointId.ELBOW_L, EulerAngles(20f, 65f, 0f))
        assertTrue(hyperElbowL.yawDeg <= 0f, "Left elbow yaw must not go positive (backward hyperextension)")
        assertEquals(0f, hyperElbowL.yawDeg, eps)

        val hyperElbowR = JointRomConstraints.clamp(JointId.ELBOW_R, EulerAngles(-20f, -65f, 0f))
        assertTrue(hyperElbowR.yawDeg >= 0f, "Right elbow yaw must not go negative (backward hyperextension)")
        assertEquals(0f, hyperElbowR.yawDeg, eps)

        val hyperKneeL = JointRomConstraints.clamp(JointId.KNEE_L, EulerAngles(-45f, 0f, 0f))
        assertTrue(hyperKneeL.pitchDeg >= 0f, "Left knee pitch must not go negative (hyperextension)")
        assertEquals(0f, hyperKneeL.pitchDeg, eps)

        val hyperKneeR = JointRomConstraints.clamp(JointId.KNEE_R, EulerAngles(-30f, 0f, 0f))
        assertEquals(0f, hyperKneeR.pitchDeg, eps)

        // IK target pushing knee backward / wrist backward still obeys ROM limits
        val blueprint = CharacterPresets.Natural75
        val basePose = PoseRig3D.neutral(blueprint)
        val solvedBase = RigKinematics.solveWorldPositions(blueprint, basePose)
        val anklePos = solvedBase.jointPositions.getValue(JointId.ANKLE_L)
        val hyperLegPose = IkSolver3D.solveJointWorldTarget(
            blueprint,
            basePose,
            JointId.ANKLE_L,
            anklePos + Vec3(0f, 0.8f, 1.2f)
        )
        val kneePitch = hyperLegPose.rotationFor(JointId.KNEE_L).pitchDeg
        assertTrue(kneePitch in 0f..145f, "Solved knee pitch $kneePitch must stay in [0, 145]")
    }

    @Test
    fun jointDepthRingAdjustsCameraDepthAndForeshortening() {
        val blueprint = CharacterPresets.Natural75
        val aspect = 1.6f
        val basePose = PoseRig3D.neutral(blueprint).copy(
            jointRotations = mapOf(
                JointId.SHOULDER_L to EulerAngles(0f, -25f, -15f),
                JointId.ELBOW_L to EulerAngles(0f, -25f, 0f)
            ),
            camera = CameraSpec(yawDeg = 0f, pitchDeg = 0f, distance = 11f, fovDeg = 38f, targetY = 3.75f)
        )
        val cam = basePose.effectiveCamera.toOrbitCamera(aspect)
        val solvedBase = RigKinematics.solveWorldPositions(blueprint, basePose)

        val wristBaseWorld = solvedBase.jointPositions.getValue(JointId.WRIST_L)
        val elbowBaseWorld = solvedBase.jointPositions.getValue(JointId.ELBOW_L)
        val wristBaseProj = cam.project(wristBaseWorld)
        val elbowBaseProj = cam.project(elbowBaseWorld)
        val baseProjForearmLen = elbowBaseProj.normalized2D.distanceTo(wristBaseProj.normalized2D)
        val baseForearmAlignment = abs((wristBaseWorld - elbowBaseWorld).normalized().dot(cam.camForward))

        // Pull wrist toward camera (negative deltaDepth along view ray -> strong foreshortening)
        val pulledPose = IkSolver3D.adjustJointDepth(blueprint, basePose, JointId.WRIST_L, deltaDepth = -1.8f, viewportAspect = aspect)
        val solvedPulled = RigKinematics.solveWorldPositions(blueprint, pulledPose)
        val wristPulledWorld = solvedPulled.jointPositions.getValue(JointId.WRIST_L)
        val elbowPulledWorld = solvedPulled.jointPositions.getValue(JointId.ELBOW_L)

        val wristPulledProj = cam.project(wristPulledWorld)
        val elbowPulledProj = cam.project(elbowPulledWorld)
        val pulledProjForearmLen = elbowPulledProj.normalized2D.distanceTo(wristPulledProj.normalized2D)
        val pulledForearmAlignment = abs((wristPulledWorld - elbowPulledWorld).normalized().dot(cam.camForward))

        assertTrue(
            wristPulledProj.cameraDepth < wristBaseProj.cameraDepth - 0.5f,
            "Pulling wrist closer must reduce camera depth: base=${wristBaseProj.cameraDepth}, pulled=${wristPulledProj.cameraDepth}"
        )
        assertTrue(
            pulledForearmAlignment > baseForearmAlignment,
            "Pulling wrist toward camera must align forearm more with camera ray (foreshortening): base=$baseForearmAlignment, pulled=$pulledForearmAlignment"
        )
        assertTrue(
            pulledProjForearmLen < baseProjForearmLen,
            "Foreshortening must shorten 2D projected forearm length: base=$baseProjForearmLen, pulled=$pulledProjForearmLen"
        )
        // 3D forearm length stays strictly invariant
        assertEquals(
            RigKinematics.restBoneLength(blueprint, BoneId.FOREARM_L),
            elbowPulledWorld.distanceTo(wristPulledWorld),
            1e-3f
        )

        // Push wrist away from camera (positive deltaDepth) -> depth increases
        val pushedPose = IkSolver3D.adjustJointDepth(blueprint, basePose, JointId.WRIST_L, deltaDepth = 1.6f, viewportAspect = aspect)
        val solvedPushed = RigKinematics.solveWorldPositions(blueprint, pushedPose)
        val wristPushedProj = cam.project(solvedPushed.jointPositions.getValue(JointId.WRIST_L))
        assertTrue(
            wristPushedProj.cameraDepth > wristBaseProj.cameraDepth + 0.3f,
            "Pushing wrist deeper must increase camera depth: base=${wristBaseProj.cameraDepth}, pushed=${wristPushedProj.cameraDepth}"
        )
    }

    @Test
    fun neutralTPosePlumbLineSymmetryAndContrapposto() {
        val blueprint = CharacterPresets.Natural75
        val neutral = PoseRig3D.neutral(blueprint)
        val solvedNeutral = RigKinematics.solveWorldPositions(blueprint, neutral)

        assertEquals(0f, solvedNeutral.centerOfGravity.x, 1e-4f)
        assertEquals(solvedNeutral.plumbLineTop.x, solvedNeutral.plumbLineGround.x, eps)
        assertEquals(BalanceStatus.BALANCED, solvedNeutral.balanceStatus)
        assertEquals(0f, solvedNeutral.pelvisTiltDeg, 1e-3f)
        assertEquals(0f, solvedNeutral.shoulderTiltDeg, 1e-3f)
        assertEquals(0f, solvedNeutral.contrappostoAngleDeg, 1e-3f)

        // Contrapposto pose: pelvis drops right / rises left (+roll), thoracic compensates (-roll)
        val contrapposto = neutral.copy(
            jointRotations = mapOf(
                JointId.PELVIS_ROOT to EulerAngles(0f, 0f, 12f),
                JointId.LUMBAR to EulerAngles(0f, 0f, -10f),
                JointId.THORACIC to EulerAngles(0f, 0f, -10f)
            )
        )
        val solvedContra = RigKinematics.solveWorldPositions(blueprint, contrapposto)
        assertTrue(solvedContra.pelvisTiltDeg > 5f)
        assertTrue(solvedContra.shoulderTiltDeg < 0f)
        assertTrue(abs(solvedContra.contrappostoAngleDeg) > 10f)
    }

    @Test
    fun projectedRigSceneProducesFinitePrimitivesAndTerminators() {
        val blueprint = CharacterPresets.Natural75
        val pose = PoseRig3D.neutral(blueprint).copy(
            jointRotations = mapOf(
                JointId.SHOULDER_L to EulerAngles(10f, -25f, -55f),
                JointId.ELBOW_L to EulerAngles(0f, -60f, 0f),
                JointId.HIP_R to EulerAngles(-20f, 0f, -5f),
                JointId.KNEE_R to EulerAngles(35f, 0f, 0f)
            )
        )
        val solved = RigKinematics.solveWorldPositions(blueprint, pose)
        val scene = HamptonFormsBuilder.buildScene(blueprint, pose, solved, viewportAspect = 1.6f)

        assertEquals(BoneId.entries.size, scene.bones.size)
        assertEquals(JointId.entries.size, scene.jointHandles.size)
        assertEquals(LandmarkId.entries.size, scene.landmarks.size)
        assertTrue(scene.formEdges.isNotEmpty())
        assertTrue(scene.ellipses.isNotEmpty())
        assertTrue(scene.terminatorPaths.isNotEmpty())

        for (bone in scene.bones) {
            assertTrue(bone.start.isFinite() && bone.end.isFinite())
            assertTrue(bone.depthStart.isFinite() && bone.depthEnd.isFinite())
        }
        for (handle in scene.jointHandles) {
            assertTrue(handle.pos.isFinite() && handle.depth.isFinite())
        }
        for (edge in scene.formEdges) {
            assertTrue(edge.start.isFinite() && edge.end.isFinite())
        }
        for (ellipse in scene.ellipses) {
            assertTrue(ellipse.center.isFinite())
            assertTrue(ellipse.radiusX.isFinite() && ellipse.radiusY.isFinite())
            assertTrue(ellipse.rotationDeg.isFinite())
        }
        for (term in scene.terminatorPaths) {
            assertTrue(term.points.size >= 2)
            assertTrue(term.points.all { it.isFinite() })
        }

        // Changing light direction changes analytical terminator curves
        val altPose = pose.copy(lightDirection = Vec3(0.8f, 0.2f, 0.4f).normalized())
        val altScene = HamptonFormsBuilder.buildScene(blueprint, altPose, solved, viewportAspect = 1.6f)
        assertNotEquals(scene.terminatorPaths.first().points, altScene.terminatorPaths.first().points)

        // Compact AI mentor summary JSON serializes cleanly
        val summary = HamptonFormsBuilder.buildSummaryJson(blueprint, pose, solved, scene, viewportAspect = 1.6f)
        val json = summary.toJsonString()
        assertFalse(json.isBlank())
        val decoded = Json.decodeFromString<ProjectedRigSummaryJson>(json)
        assertEquals(blueprint.id, decoded.characterId)
        assertEquals(JointId.entries.size, decoded.jointPositions2D.size)
    }

    @Test
    fun crossContourEllipsesOpenAndCloseRelativeToHorizon() {
        val blueprint = CharacterPresets.Natural75
        val solved = RigKinematics.solveWorldPositions(blueprint, PoseRig3D.neutral(blueprint))
        val thoracicY = solved.jointPositions.getValue(JointId.THORACIC).y

        // Camera exactly at thoracic eye level (pitch = 0, targetY = thoracicY) -> mid-ribcage ring is edge-on
        val levelPose = PoseRig3D.neutral(blueprint).copy(
            camera = CameraSpec(yawDeg = 0f, pitchDeg = 0f, distance = 11f, fovDeg = 38f, targetY = thoracicY)
        )
        val levelScene = HamptonFormsBuilder.buildScene(blueprint, levelPose, solved, viewportAspect = 1.6f)
        val levelRibCross = levelScene.ellipses.filter { it.group == FormGroup.RIBCAGE && it.isCrossContour }
        assertTrue(levelRibCross.any { it.isHorizonAligned }, "Mid-ribcage ring at eye level should be horizon-aligned")

        // Elevated camera (pitch = 35 deg) -> cross-contour ellipses open significantly
        val highPose = levelPose.copy(camera = levelPose.camera.copy(pitchDeg = 35f))
        val highScene = HamptonFormsBuilder.buildScene(blueprint, highPose, solved, viewportAspect = 1.6f)
        val highRibCross = highScene.ellipses.filter { it.group == FormGroup.RIBCAGE && it.isCrossContour }
        assertTrue(highRibCross.all { !it.isHorizonAligned && it.radiusY > it.radiusX * 0.25f })
    }

    @Test
    fun orbitCameraRollAndRayPlaneIntersectionRoundTrip() {
        val cam = OrbitCamera(
            yawDeg = 30f,
            pitchDeg = 15f,
            distance = 8f,
            fovDeg = 38f,
            targetY = 3.5f,
            aspect = 1.6f,
            rollDeg = 22f
        )
        val planeOrigin = Vec3(0.4f, 3.8f, 0.2f)
        val planeNormal = Vec3(0.3f, 0.1f, 0.95f).normalized()
        val sampleOnPlane = planeOrigin + Vec3.UP.cross(planeNormal).normalized() * 0.65f
        val proj = cam.project(sampleOnPlane)
        assertTrue(proj.isInFrontOfCamera)
        val hit = cam.intersectPlane(proj.normalized2D, planeOrigin, planeNormal)
        assertTrue(hit != null)
        assertEquals(sampleOnPlane.x, hit.x, 1e-3f)
        assertEquals(sampleOnPlane.y, hit.y, 1e-3f)
        assertEquals(sampleOnPlane.z, hit.z, 1e-3f)
    }

    @Test
    fun customFormKinematicsAndTaperedHamptonWireframes() {
        for (preset in CustomFormPresets.builtInForms) {
            val solved = CustomFormKinematics.solve(
                blueprint = preset,
                rootPosition = Vec3(1.5f, 0.5f, -0.3f),
                rootRotation = EulerAngles(pitchDeg = 10f, yawDeg = -25f, rollDeg = 5f),
                scale = 1.2f
            )
            assertEquals(preset.nodes.size, solved.framesByNodeId.size)
            for (node in preset.nodes) {
                val frame = solved.framesByNodeId.getValue(node.id)
                assertTrue(frame.position.isFinite())
                val polylines = CustomFormKinematics.buildPartWireframePolylines(node, frame)
                if (node.shape != HamptonVolumeType.NONE) {
                    assertTrue(polylines.isNotEmpty())
                    assertTrue(polylines.all { poly -> poly.all { it.isFinite() } })
                }
            }
        }
        val encoded = Json.encodeToString(CustomFormPresets.HamptonTorsoArms)
        val decoded = Json.decodeFromString<CustomFormBlueprint>(encoded)
        assertEquals(CustomFormPresets.HamptonTorsoArms, decoded)

        // Movable pivot check: Base pivot (-0.5) places bottom face at y = 0; Top pivot (+0.5) places top face at y = 0
        val basePivotNode = CustomFormNode(id = "Arm", shape = HamptonVolumeType.BOX, width = 1f, length = 2f, depth = 1f, pivotY = -0.5f)
        val baseSolved = CustomFormKinematics.solve(CustomFormBlueprint("p1", "BaseTest", nodes = listOf(basePivotNode)))
        val basePts = CustomFormKinematics.buildPartWireframePolylines(basePivotNode, baseSolved.framesByNodeId.getValue("Arm")).flatten()
        assertEquals(0f, basePts.minOf { it.y }, 1e-3f)
        assertEquals(2f, basePts.maxOf { it.y }, 1e-3f)

        val topPivotNode = basePivotNode.copy(pivotY = 0.5f)
        val topSolved = CustomFormKinematics.solve(CustomFormBlueprint("p2", "TopTest", nodes = listOf(topPivotNode)))
        val topPts = CustomFormKinematics.buildPartWireframePolylines(topPivotNode, topSolved.framesByNodeId.getValue("Arm")).flatten()
        assertEquals(-2f, topPts.minOf { it.y }, 1e-3f)
        assertEquals(0f, topPts.maxOf { it.y }, 1e-3f)

        // Independent shape offset & rotation move ONLY the 3D mesh while keeping the joint & child joints fixed!
        val parentJoint = CustomFormNode(
            id = "Parent",
            shape = HamptonVolumeType.BOX,
            width = 1f,
            length = 2f,
            depth = 1f,
            shapeOffsetX = 1.5f,
            shapeRotZDeg = 90f,
        )
        val childJoint = CustomFormNode(id = "Child", parentId = "Parent", offsetY = 2f)
        val indSolved = CustomFormKinematics.solve(CustomFormBlueprint("p3", "IndTest", nodes = listOf(parentJoint, childJoint)))
        assertEquals(0f, indSolved.framesByNodeId.getValue("Parent").position.x, 1e-3f)
        assertEquals(0f, indSolved.framesByNodeId.getValue("Child").position.x, 1e-3f)
        assertEquals(2f, indSolved.framesByNodeId.getValue("Child").position.y, 1e-3f)
        val movedPts = CustomFormKinematics.buildPartWireframePolylines(parentJoint, indSolved.framesByNodeId.getValue("Parent")).flatten()
        assertEquals(0.5f, movedPts.minOf { it.x }, 1e-3f) // centered at x = 1.5, rotated 90deg -> length 2 along X -> [0.5..2.5]
        assertEquals(2.5f, movedPts.maxOf { it.x }, 1e-3f)
    }
}
