package com.inventionstudio.rig3d

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 3D-constrained Inverse Kinematics solver for S-Pen dragging and Joint Depth Ring adjustments.
 * Preserves rigid 3D bone lengths when [PoseRig3D.allowStretch] is false and enforces [JointRomConstraints].
 */
object IkSolver3D {

    fun dragJointScreen(
        blueprint: CharacterBlueprint,
        pose: PoseRig3D,
        jointId: JointId,
        targetNormalized2D: Vec2,
        viewportAspect: Float
    ): PoseRig3D {
        val solved = RigKinematics.solveWorldPositions(blueprint, pose)
        val currentWorld = solved.jointPositions.getValue(jointId)
        val cam = pose.effectiveCamera.toOrbitCamera(viewportAspect)
        val projected = cam.project(currentWorld)
        val depth = max(0.5f, projected.cameraDepth)
        val worldTarget = cam.unprojectAtDepth(targetNormalized2D, depth)
        return solveJointWorldTarget(blueprint, pose, jointId, worldTarget, solved)
    }

    fun adjustJointDepth(
        blueprint: CharacterBlueprint,
        pose: PoseRig3D,
        jointId: JointId,
        deltaDepth: Float,
        viewportAspect: Float = 16f / 10f
    ): PoseRig3D {
        val solved = RigKinematics.solveWorldPositions(blueprint, pose)
        val currentWorld = solved.jointPositions.getValue(jointId)
        val cam = pose.effectiveCamera.toOrbitCamera(viewportAspect)
        val toJoint = currentWorld - cam.eye
        val dist = max(0.5f, toJoint.length())
        val rayDir = if (dist > 1e-5f) toJoint / dist else cam.camForward
        val clampedTargetDist = max(0.5f, dist + deltaDepth)
        val worldTarget = cam.eye + rayDir * clampedTargetDist
        return solveJointWorldTarget(blueprint, pose, jointId, worldTarget, solved)
    }

    fun solveJointWorldTarget(
        blueprint: CharacterBlueprint,
        pose: PoseRig3D,
        jointId: JointId,
        worldTarget: Vec3,
        preSolved: SolvedRig3D? = null
    ): PoseRig3D {
        val solved = preSolved ?: RigKinematics.solveWorldPositions(blueprint, pose)
        return when (jointId) {
            JointId.PELVIS_ROOT -> {
                val currentRoot = solved.jointPositions.getValue(JointId.PELVIS_ROOT)
                val delta = worldTarget - currentRoot
                pose.copy(rootPosition = pose.rootPosition + delta)
            }

            JointId.WRIST_L -> solveTwoBoneArm(
                blueprint, pose, solved,
                shoulderId = JointId.SHOULDER_L,
                elbowId = JointId.ELBOW_L,
                wristId = JointId.WRIST_L,
                isLeft = true,
                worldTarget = worldTarget
            )

            JointId.WRIST_R -> solveTwoBoneArm(
                blueprint, pose, solved,
                shoulderId = JointId.SHOULDER_R,
                elbowId = JointId.ELBOW_R,
                wristId = JointId.WRIST_R,
                isLeft = false,
                worldTarget = worldTarget
            )

            JointId.HAND_TIP_L -> solveEndTipToWrist(
                blueprint, pose, solved,
                shoulderId = JointId.SHOULDER_L,
                elbowId = JointId.ELBOW_L,
                wristId = JointId.WRIST_L,
                tipId = JointId.HAND_TIP_L,
                isLeft = true,
                worldTarget = worldTarget
            )

            JointId.HAND_TIP_R -> solveEndTipToWrist(
                blueprint, pose, solved,
                shoulderId = JointId.SHOULDER_R,
                elbowId = JointId.ELBOW_R,
                wristId = JointId.WRIST_R,
                tipId = JointId.HAND_TIP_R,
                isLeft = false,
                worldTarget = worldTarget
            )

            JointId.ELBOW_L -> solveSingleBoneAim(
                blueprint, pose, solved,
                parentJointId = JointId.SHOULDER_L,
                childJointId = JointId.ELBOW_L,
                worldTarget = worldTarget
            )

            JointId.ELBOW_R -> solveSingleBoneAim(
                blueprint, pose, solved,
                parentJointId = JointId.SHOULDER_R,
                childJointId = JointId.ELBOW_R,
                worldTarget = worldTarget
            )

            JointId.ANKLE_L -> solveTwoBoneLeg(
                blueprint, pose, solved,
                hipId = JointId.HIP_L,
                kneeId = JointId.KNEE_L,
                ankleId = JointId.ANKLE_L,
                worldTarget = worldTarget
            )

            JointId.ANKLE_R -> solveTwoBoneLeg(
                blueprint, pose, solved,
                hipId = JointId.HIP_R,
                kneeId = JointId.KNEE_R,
                ankleId = JointId.ANKLE_R,
                worldTarget = worldTarget
            )

            JointId.FOOT_TIP_L -> solveFootTipToAnkle(
                blueprint, pose, solved,
                hipId = JointId.HIP_L,
                kneeId = JointId.KNEE_L,
                ankleId = JointId.ANKLE_L,
                tipId = JointId.FOOT_TIP_L,
                worldTarget = worldTarget
            )

            JointId.FOOT_TIP_R -> solveFootTipToAnkle(
                blueprint, pose, solved,
                hipId = JointId.HIP_R,
                kneeId = JointId.KNEE_R,
                ankleId = JointId.ANKLE_R,
                tipId = JointId.FOOT_TIP_R,
                worldTarget = worldTarget
            )

            JointId.KNEE_L -> solveSingleBoneAim(
                blueprint, pose, solved,
                parentJointId = JointId.HIP_L,
                childJointId = JointId.KNEE_L,
                worldTarget = worldTarget
            )

            JointId.KNEE_R -> solveSingleBoneAim(
                blueprint, pose, solved,
                parentJointId = JointId.HIP_R,
                childJointId = JointId.KNEE_R,
                worldTarget = worldTarget
            )

            JointId.SHOULDER_L -> solveSingleBoneAim(
                blueprint, pose, solved,
                parentJointId = JointId.CLAVICLE_L,
                childJointId = JointId.SHOULDER_L,
                worldTarget = worldTarget
            )

            JointId.SHOULDER_R -> solveSingleBoneAim(
                blueprint, pose, solved,
                parentJointId = JointId.CLAVICLE_R,
                childJointId = JointId.SHOULDER_R,
                worldTarget = worldTarget
            )

            JointId.CLAVICLE_L, JointId.CLAVICLE_R -> solveSingleBoneAim(
                blueprint, pose, solved,
                parentJointId = JointId.PIT_OF_NECK,
                childJointId = jointId,
                worldTarget = worldTarget
            )

            JointId.HIP_L, JointId.HIP_R -> solveSingleBoneAim(
                blueprint, pose, solved,
                parentJointId = JointId.PELVIS_ROOT,
                childJointId = jointId,
                worldTarget = worldTarget
            )

            JointId.LUMBAR -> solveSingleBoneAim(
                blueprint, pose, solved,
                parentJointId = JointId.PELVIS_ROOT,
                childJointId = JointId.LUMBAR,
                worldTarget = worldTarget
            )

            JointId.THORACIC -> solveSpineFabrik(
                blueprint, pose, solved,
                chainJoints = listOf(JointId.PELVIS_ROOT, JointId.LUMBAR, JointId.THORACIC),
                worldTarget = worldTarget
            )

            JointId.NECK_BASE_C7, JointId.PIT_OF_NECK -> solveSpineFabrik(
                blueprint, pose, solved,
                chainJoints = listOf(JointId.PELVIS_ROOT, JointId.LUMBAR, JointId.THORACIC, jointId),
                worldTarget = worldTarget
            )

            JointId.CRANIUM -> solveSpineFabrik(
                blueprint, pose, solved,
                chainJoints = listOf(JointId.PELVIS_ROOT, JointId.LUMBAR, JointId.THORACIC, JointId.NECK_BASE_C7, JointId.CRANIUM),
                worldTarget = worldTarget
            )

            JointId.JAW_TIP -> solveSpineFabrik(
                blueprint, pose, solved,
                chainJoints = listOf(JointId.PELVIS_ROOT, JointId.LUMBAR, JointId.THORACIC, JointId.NECK_BASE_C7, JointId.CRANIUM, JointId.JAW_TIP),
                worldTarget = worldTarget
            )
        }
    }

    private fun solveTwoBoneArm(
        blueprint: CharacterBlueprint,
        pose: PoseRig3D,
        solved: SolvedRig3D,
        shoulderId: JointId,
        elbowId: JointId,
        wristId: JointId,
        isLeft: Boolean,
        worldTarget: Vec3
    ): PoseRig3D {
        val rootPos = solved.jointPositions.getValue(shoulderId)
        val midPos = solved.jointPositions.getValue(elbowId)
        val endPos = solved.jointPositions.getValue(wristId)
        val parentRot = solved.jointWorldRotations.getValue(shoulderId.parent!!)
        val thoracicRot = solved.jointWorldRotations.getValue(JointId.THORACIC)

        val l1Rest = RigKinematics.restLocalOffset(blueprint, elbowId).length()
        val l2Rest = RigKinematics.restLocalOffset(blueprint, wristId).length()
        val rawDist = (worldTarget - rootPos).length()

        var l1 = l1Rest
        var l2 = l2Rest
        val lengthsOverride = pose.boneLengthsOverride.toMutableMap()
        val elbowBone = BoneId.forChild(elbowId)!!
        val wristBone = BoneId.forChild(wristId)!!

        if (pose.allowStretch && rawDist > l1Rest + l2Rest && (l1Rest + l2Rest) > 1e-5f) {
            val scale = rawDist / (l1Rest + l2Rest)
            l1 = l1Rest * scale
            l2 = l2Rest * scale
            lengthsOverride[elbowBone] = l1
            lengthsOverride[wristBone] = l2
        } else {
            lengthsOverride.remove(elbowBone)
            lengthsOverride.remove(wristBone)
        }

        // Anatomical elbow pole points backward (-Z) and slightly down (-Y) in thoracic space
        val anatomicalPole = thoracicRot.rotate(Vec3(if (isLeft) -0.15f else 0.15f, -0.35f, -1f)).normalized()
        val targetMidDir = solveTwoBoneDirections(
            rootPos = rootPos,
            currentMidPos = midPos,
            currentEndPos = endPos,
            targetEndPos = worldTarget,
            l1 = l1,
            l2 = l2,
            anatomicalPole = anatomicalPole
        )

        val dir1 = targetMidDir.first
        val dir2 = targetMidDir.second
        val restDir = if (isLeft) Vec3.RIGHT else -Vec3.RIGHT

        // Align shoulder hinge Y-axis perpendicular to the bend plane so elbow bends strictly along local yaw
        val bendCross = dir1.cross(dir2)
        val fallbackFlex = -anatomicalPole
        val flexCross = if (bendCross.lengthSquared() > 1e-5f) bendCross else dir1.cross(fallbackFlex)
        val hingeY = if (flexCross.lengthSquared() > 1e-5f) {
            (if (isLeft) -flexCross else flexCross).normalized()
        } else {
            parentRot.rotate(Vec3.UP)
        }

        val worldX = (if (isLeft) dir1 else -dir1).normalized()
        val worldY = (hingeY - worldX * hingeY.dot(worldX)).normalizedOr(parentRot.rotate(Vec3.UP))
        val worldZ = worldX.cross(worldY).normalized()
        val desiredShoulderWorld = basisToQuat(worldX, worldY, worldZ)

        val shoulderLocal = (parentRot.conjugate() * desiredShoulderWorld).normalized()
        val clampedShoulderEuler = JointRomConstraints.clamp(shoulderId, shoulderLocal.toEuler())
        val actualShoulderWorld = (parentRot * Quat.fromEuler(clampedShoulderEuler)).normalized()

        val actualMidPos = rootPos + actualShoulderWorld.rotate(
            restDir * l1
        )
        val actualDir2 = (worldTarget - actualMidPos).normalizedOr(dir2)
        val localDir2 = actualShoulderWorld.conjugate().rotate(actualDir2).normalized()
        val elbowLocal = Quat.fromToRotation(restDir, localDir2)
        val clampedElbowEuler = JointRomConstraints.clamp(elbowId, elbowLocal.toEuler())

        val newRotations = pose.jointRotations.toMutableMap()
        newRotations[shoulderId] = clampedShoulderEuler
        newRotations[elbowId] = clampedElbowEuler

        return pose.copy(
            jointRotations = newRotations,
            boneLengthsOverride = if (pose.allowStretch) lengthsOverride else emptyMap()
        )
    }

    private fun solveTwoBoneLeg(
        blueprint: CharacterBlueprint,
        pose: PoseRig3D,
        solved: SolvedRig3D,
        hipId: JointId,
        kneeId: JointId,
        ankleId: JointId,
        worldTarget: Vec3
    ): PoseRig3D {
        val rootPos = solved.jointPositions.getValue(hipId)
        val midPos = solved.jointPositions.getValue(kneeId)
        val endPos = solved.jointPositions.getValue(ankleId)
        val parentRot = solved.jointWorldRotations.getValue(hipId.parent!!)

        val l1Rest = RigKinematics.restLocalOffset(blueprint, kneeId).length()
        val l2Rest = RigKinematics.restLocalOffset(blueprint, ankleId).length()
        val rawDist = (worldTarget - rootPos).length()

        var l1 = l1Rest
        var l2 = l2Rest
        val lengthsOverride = pose.boneLengthsOverride.toMutableMap()
        val thighBone = BoneId.forChild(kneeId)!!
        val shinBone = BoneId.forChild(ankleId)!!

        if (pose.allowStretch && rawDist > l1Rest + l2Rest && (l1Rest + l2Rest) > 1e-5f) {
            val scale = rawDist / (l1Rest + l2Rest)
            l1 = l1Rest * scale
            l2 = l2Rest * scale
            lengthsOverride[thighBone] = l1
            lengthsOverride[shinBone] = l2
        } else {
            lengthsOverride.remove(thighBone)
            lengthsOverride.remove(shinBone)
        }

        // Anatomical knee apex points forward (+Z) in pelvis space
        val anatomicalPole = parentRot.rotate(Vec3(0f, 0.1f, 1f)).normalized()
        val (dir1, dir2) = solveTwoBoneDirections(
            rootPos = rootPos,
            currentMidPos = midPos,
            currentEndPos = endPos,
            targetEndPos = worldTarget,
            l1 = l1,
            l2 = l2,
            anatomicalPole = anatomicalPole
        )

        val restDir = -Vec3.UP
        // Knee bends around local +X with (-Y) x (-Z) = +X
        val bendCross = dir1.cross(dir2)
        val flexCross = if (bendCross.lengthSquared() > 1e-5f) bendCross else dir1.cross(-anatomicalPole)
        val worldY = (-dir1).normalized()
        val worldX = if (flexCross.lengthSquared() > 1e-5f) {
            (flexCross - worldY * flexCross.dot(worldY)).normalizedOr(parentRot.rotate(Vec3.RIGHT))
        } else {
            val parentRight = parentRot.rotate(Vec3.RIGHT)
            (parentRight - worldY * parentRight.dot(worldY)).normalizedOr(Vec3.RIGHT)
        }
        val worldZ = worldX.cross(worldY).normalized()
        val desiredHipWorld = basisToQuat(worldX, worldY, worldZ)

        val hipLocal = (parentRot.conjugate() * desiredHipWorld).normalized()
        val clampedHipEuler = JointRomConstraints.clamp(hipId, hipLocal.toEuler())
        val actualHipWorld = (parentRot * Quat.fromEuler(clampedHipEuler)).normalized()

        val actualMidPos = rootPos + actualHipWorld.rotate(restDir * l1)
        val actualDir2 = (worldTarget - actualMidPos).normalizedOr(dir2)
        val localDir2 = actualHipWorld.conjugate().rotate(actualDir2).normalized()
        val kneeLocal = Quat.fromToRotation(restDir, localDir2)
        val clampedKneeEuler = JointRomConstraints.clamp(kneeId, kneeLocal.toEuler())

        val newRotations = pose.jointRotations.toMutableMap()
        newRotations[hipId] = clampedHipEuler
        newRotations[kneeId] = clampedKneeEuler

        return pose.copy(
            jointRotations = newRotations,
            boneLengthsOverride = if (pose.allowStretch) lengthsOverride else emptyMap()
        )
    }

    private fun solveEndTipToWrist(
        blueprint: CharacterBlueprint,
        pose: PoseRig3D,
        solved: SolvedRig3D,
        shoulderId: JointId,
        elbowId: JointId,
        wristId: JointId,
        tipId: JointId,
        isLeft: Boolean,
        worldTarget: Vec3
    ): PoseRig3D {
        val wristPos = solved.jointPositions.getValue(wristId)
        val handDir = (worldTarget - wristPos).normalizedOr(
            (solved.jointPositions.getValue(tipId) - wristPos).normalized()
        )
        val handLen = RigKinematics.restLocalOffset(blueprint, tipId).length()
        val wristTarget = worldTarget - handDir * handLen
        val afterArm = solveTwoBoneArm(blueprint, pose, solved, shoulderId, elbowId, wristId, isLeft, wristTarget)
        val reSolved = RigKinematics.solveWorldPositions(blueprint, afterArm)
        return solveSingleBoneAim(blueprint, afterArm, reSolved, wristId, tipId, worldTarget)
    }

    private fun solveFootTipToAnkle(
        blueprint: CharacterBlueprint,
        pose: PoseRig3D,
        solved: SolvedRig3D,
        hipId: JointId,
        kneeId: JointId,
        ankleId: JointId,
        tipId: JointId,
        worldTarget: Vec3
    ): PoseRig3D {
        val anklePos = solved.jointPositions.getValue(ankleId)
        val tipPos = solved.jointPositions.getValue(tipId)
        val footVec = tipPos - anklePos
        val ankleTarget = worldTarget - footVec
        val afterLeg = solveTwoBoneLeg(blueprint, pose, solved, hipId, kneeId, ankleId, ankleTarget)
        val reSolved = RigKinematics.solveWorldPositions(blueprint, afterLeg)
        return solveSingleBoneAim(blueprint, afterLeg, reSolved, ankleId, tipId, worldTarget)
    }

    private fun solveSingleBoneAim(
        blueprint: CharacterBlueprint,
        pose: PoseRig3D,
        solved: SolvedRig3D,
        parentJointId: JointId,
        childJointId: JointId,
        worldTarget: Vec3
    ): PoseRig3D {
        val parentPos = solved.jointPositions.getValue(parentJointId)
        val childPos = solved.jointPositions.getValue(childJointId)
        val desiredWorldDir = (worldTarget - parentPos).normalized()
        val currentWorldDir = (childPos - parentPos).normalized()
        if (desiredWorldDir.lengthSquared() < 1e-6f || currentWorldDir.lengthSquared() < 1e-6f) {
            return pose
        }
        val deltaWorld = Quat.fromToRotation(currentWorldDir, desiredWorldDir)
        val currentParentWorld = solved.jointWorldRotations.getValue(parentJointId)
        val newParentWorld = (deltaWorld * currentParentWorld).normalized()

        val grandParent = parentJointId.parent
        val newLocal = if (grandParent == null) {
            newParentWorld
        } else {
            val gpWorld = solved.jointWorldRotations.getValue(grandParent)
            (gpWorld.conjugate() * newParentWorld).normalized()
        }

        val clampedEuler = JointRomConstraints.clamp(parentJointId, newLocal.toEuler())
        val newRotations = pose.jointRotations.toMutableMap()
        newRotations[parentJointId] = clampedEuler
        return pose.copy(jointRotations = newRotations)
    }

    /**
     * Damped FABRIK solver for spinal / neck / head chains.
     * Enforces bone lengths and converts solved positions back to ROM-clamped Euler angles.
     */
    private fun solveSpineFabrik(
        blueprint: CharacterBlueprint,
        pose: PoseRig3D,
        solved: SolvedRig3D,
        chainJoints: List<JointId>,
        worldTarget: Vec3
    ): PoseRig3D {
        if (chainJoints.size < 2) return pose
        val n = chainJoints.size
        val positions = Array(n) { i -> solved.jointPositions.getValue(chainJoints[i]) }
        val lengths = FloatArray(n - 1) { i ->
            positions[i].distanceTo(positions[i + 1]).coerceAtLeast(0.05f)
        }

        val rootPinned = positions[0]
        // Damped target prevents extreme single-drag spine snapping
        val dampedTarget = positions[n - 1].lerp(worldTarget, 0.75f)

        val iterations = 10
        for (iter in 0 until iterations) {
            // Forward reaching from tip to root
            positions[n - 1] = dampedTarget
            for (i in n - 2 downTo 0) {
                val dir = (positions[i] - positions[i + 1]).normalizedOr(Vec3.UP)
                positions[i] = positions[i + 1] + dir * lengths[i]
            }
            // Backward reaching pinning root
            positions[0] = rootPinned
            for (i in 0 until n - 1) {
                val dir = (positions[i + 1] - positions[i]).normalizedOr(Vec3.UP)
                positions[i + 1] = positions[i] + dir * lengths[i]
            }
            if (positions[n - 1].distanceTo(dampedTarget) < 1e-4f) break
        }

        val newRotations = pose.jointRotations.toMutableMap()
        var parentWorldRot = Quat.fromEuler(JointRomConstraints.clamp(chainJoints[0], pose.rotationFor(chainJoints[0])))

        // Aim each articulated joint along solved segment direction
        for (i in 1 until n - 1) {
            val jointId = chainJoints[i]
            val childId = chainJoints[i + 1]
            val desiredDir = (positions[i + 1] - positions[i]).normalized()
            val restChildDir = RigKinematics.restLocalOffset(blueprint, childId).normalized()
            val currentLocal = Quat.fromEuler(JointRomConstraints.clamp(jointId, newRotations[jointId] ?: EulerAngles.ZERO))
            val currentWorldRot = (parentWorldRot * currentLocal).normalized()
            val currentChildDir = currentWorldRot.rotate(restChildDir).normalized()

            val delta = Quat.fromToRotation(currentChildDir, desiredDir)
            val targetWorldRot = (delta * currentWorldRot).normalized()
            val targetLocalRot = (parentWorldRot.conjugate() * targetWorldRot).normalized()
            val clampedEuler = JointRomConstraints.clamp(jointId, targetLocalRot.toEuler())
            newRotations[jointId] = clampedEuler
            parentWorldRot = (parentWorldRot * Quat.fromEuler(clampedEuler)).normalized()
        }

        return pose.copy(jointRotations = newRotations)
    }

    /**
     * Computes exact analytical 2-bone directions (root->mid, mid->end) via Law of Cosines.
     */
    private fun solveTwoBoneDirections(
        rootPos: Vec3,
        currentMidPos: Vec3,
        currentEndPos: Vec3,
        targetEndPos: Vec3,
        l1: Float,
        l2: Float,
        anatomicalPole: Vec3
    ): Pair<Vec3, Vec3> {
        val toTarget = targetEndPos - rootPos
        val rawDist = toTarget.length()
        val targetDir = if (rawDist > 1e-6f) toTarget / rawDist else (currentEndPos - rootPos).normalizedOr(-Vec3.UP)

        val minReach = abs(l1 - l2) + 0.02f
        val maxReach = (l1 + l2) - 0.001f
        val d = rawDist.coerceIn(minReach, max(minReach + 0.01f, maxReach))

        val cosAlpha = ((l1 * l1 + d * d - l2 * l2) / (2f * l1 * d)).coerceIn(-1f, 1f)
        val sinAlpha = sqrt(max(0f, 1f - cosAlpha * cosAlpha))

        // Blend current bend plane with anatomical pole so limbs flex anatomically without popping
        val currentMidOffset = (currentMidPos - rootPos).projectOnPlane(targetDir)
        val anatPoleProj = anatomicalPole.projectOnPlane(targetDir)
        val pole = if (currentMidOffset.lengthSquared() > 0.01f && currentMidOffset.dot(anatomicalPole) > 0f) {
            (currentMidOffset.normalized() * 0.45f + anatPoleProj.normalizedOr(anatomicalPole) * 0.55f).normalizedOr(anatomicalPole)
        } else {
            anatPoleProj.normalizedOr(Vec3.UNIT_Z.projectOnPlane(targetDir).normalizedOr(Vec3.UNIT_X))
        }

        val dir1 = (targetDir * cosAlpha + pole * sinAlpha).normalized()
        val midPos = rootPos + dir1 * l1
        val dir2 = (targetDir * d - dir1 * l1).normalizedOr(dir1)
        return dir1 to dir2
    }

    private fun basisToQuat(xAxis: Vec3, yAxis: Vec3, zAxis: Vec3): Quat {
        val m00 = xAxis.x; val m01 = yAxis.x; val m02 = zAxis.x
        val m10 = xAxis.y; val m11 = yAxis.y; val m12 = zAxis.y
        val m20 = xAxis.z; val m21 = yAxis.z; val m22 = zAxis.z

        val trace = m00 + m11 + m22
        return if (trace > 0f) {
            val s = sqrt(trace + 1f) * 2f
            Quat((m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s, 0.25f * s)
        } else if (m00 > m11 && m00 > m22) {
            val s = sqrt(1f + m00 - m11 - m22) * 2f
            Quat(0.25f * s, (m01 + m10) / s, (m02 + m20) / s, (m21 - m12) / s)
        } else if (m11 > m22) {
            val s = sqrt(1f + m11 - m00 - m22) * 2f
            Quat((m01 + m10) / s, 0.25f * s, (m12 + m21) / s, (m02 - m20) / s)
        } else {
            val s = sqrt(1f + m22 - m00 - m11) * 2f
            Quat((m02 + m20) / s, (m12 + m21) / s, 0.25f * s, (m10 - m01) / s)
        }.normalized()
    }
}
