package com.inventionstudio.rig3d

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

@Serializable
data class CameraSpec(
    val yawDeg: Float = 20f,
    val pitchDeg: Float = 8f,
    val distance: Float = 11.5f,
    val fovDeg: Float = 38f,
    val targetY: Float = 3.75f,
    val horizonNormalizedY: Float = 0.5f,
    val targetX: Float = 0f,
    val targetZ: Float = 0f,
    val rollDeg: Float = 0f
) {
    fun toOrbitCamera(aspect: Float): OrbitCamera = OrbitCamera(
        yawDeg = yawDeg,
        pitchDeg = pitchDeg,
        distance = distance,
        fovDeg = fovDeg,
        targetY = targetY,
        horizonNormalizedY = horizonNormalizedY,
        aspect = aspect,
        targetX = targetX,
        targetZ = targetZ,
        rollDeg = rollDeg
    )
}

@Serializable
data class PoseRig3D(
    val characterId: String,
    val rootPosition: Vec3 = Vec3.ZERO,
    val jointRotations: Map<JointId, EulerAngles> = emptyMap(),
    val allowStretch: Boolean = false,
    val camera: CameraSpec = CameraSpec(),
    val lightDirection: Vec3 = DEFAULT_LIGHT_DIRECTION,
    val lockedDrawingCamera: CameraSpec? = null,
    val boneLengthsOverride: Map<BoneId, Float> = emptyMap()
) {
    val effectiveCamera: CameraSpec
        get() = lockedDrawingCamera ?: camera

    fun rotationFor(jointId: JointId): EulerAngles = jointRotations[jointId] ?: EulerAngles.ZERO

    companion object {
        val DEFAULT_LIGHT_DIRECTION: Vec3 = Vec3(-0.55f, 0.70f, 0.45f).normalized()

        fun neutral(blueprint: CharacterBlueprint): PoseRig3D = PoseRig3D(
            characterId = blueprint.id,
            camera = CameraSpec(targetY = blueprint.dimensions.headHeightUnits * 0.5f)
        )
    }
}

data class RomLimit(
    val minPitchDeg: Float,
    val maxPitchDeg: Float,
    val minYawDeg: Float,
    val maxYawDeg: Float,
    val minRollDeg: Float,
    val maxRollDeg: Float
) {
    fun clamp(euler: EulerAngles): EulerAngles = EulerAngles(
        pitchDeg = normalizeAngle180(euler.pitchDeg).coerceIn(minPitchDeg, maxPitchDeg),
        yawDeg = normalizeAngle180(euler.yawDeg).coerceIn(minYawDeg, maxYawDeg),
        rollDeg = normalizeAngle180(euler.rollDeg).coerceIn(minRollDeg, maxRollDeg)
    )

    private fun normalizeAngle180(deg: Float): Float {
        var a = deg % 360f
        if (a > 180f) a -= 360f
        if (a < -180f) a += 360f
        return a
    }
}

/**
 * Anatomical 3D joint Range-of-Motion limits.
 * Prevents backward elbow/knee hyperextension and constrains spine/shoulder/hip twist & bend.
 */
object JointRomConstraints {
    private val FREE = RomLimit(-89f, 89f, -180f, 180f, -180f, 180f)
    private val RIGID = RomLimit(0f, 0f, 0f, 0f, 0f, 0f)

    private val limits: Map<JointId, RomLimit> = mapOf(
        JointId.PELVIS_ROOT to FREE,
        JointId.LUMBAR to RomLimit(-35f, 45f, -35f, 35f, -30f, 30f),
        JointId.THORACIC to RomLimit(-30f, 35f, -40f, 40f, -25f, 25f),
        JointId.NECK_BASE_C7 to RomLimit(-45f, 55f, -70f, 70f, -40f, 40f),
        JointId.PIT_OF_NECK to RIGID,
        JointId.CRANIUM to RomLimit(-20f, 25f, -25f, 25f, -15f, 15f),
        JointId.JAW_TIP to RIGID,

        JointId.CLAVICLE_L to RomLimit(-15f, 15f, -25f, 25f, -15f, 35f),
        JointId.CLAVICLE_R to RomLimit(-15f, 15f, -25f, 25f, -35f, 15f),
        JointId.SHOULDER_L to RomLimit(-130f, 160f, -100f, 130f, -100f, 95f),
        JointId.SHOULDER_R to RomLimit(-130f, 160f, -130f, 100f, -95f, 100f),
        // Left arm extends along +X: forward flexion toward +Z is negative yaw; positive yaw hyperextends backward.
        JointId.ELBOW_L to RomLimit(-5f, 5f, -145f, 0f, -85f, 85f),
        // Right arm extends along -X: forward flexion toward +Z is positive yaw; negative yaw hyperextends backward.
        JointId.ELBOW_R to RomLimit(-5f, 5f, 0f, 145f, -85f, 85f),
        JointId.WRIST_L to RomLimit(-70f, 70f, -30f, 30f, -20f, 20f),
        JointId.WRIST_R to RomLimit(-70f, 70f, -30f, 30f, -20f, 20f),
        JointId.HAND_TIP_L to RIGID,
        JointId.HAND_TIP_R to RIGID,

        // Legs extend along -Y: forward flexion toward +Z is negative pitch; abduction outward is +roll (L) / -roll (R).
        JointId.HIP_L to RomLimit(-125f, 35f, -45f, 45f, -25f, 65f),
        JointId.HIP_R to RomLimit(-125f, 35f, -45f, 45f, -65f, 25f),
        // Knees extend along -Y: anatomical flexion swings shin backward (-Z), which is positive pitch [0..145].
        JointId.KNEE_L to RomLimit(0f, 145f, -10f, 10f, -5f, 5f),
        JointId.KNEE_R to RomLimit(0f, 145f, -10f, 10f, -5f, 5f),
        JointId.ANKLE_L to RomLimit(-45f, 50f, -20f, 20f, -25f, 25f),
        JointId.ANKLE_R to RomLimit(-45f, 50f, -20f, 20f, -25f, 25f),
        JointId.FOOT_TIP_L to RIGID,
        JointId.FOOT_TIP_R to RIGID
    )

    fun limitFor(jointId: JointId): RomLimit = limits[jointId] ?: FREE

    fun clamp(jointId: JointId, euler: EulerAngles): EulerAngles = limitFor(jointId).clamp(euler)
}

@Serializable
enum class LandmarkId {
    PIT_OF_NECK,
    C7,
    ACROMION_L,
    ACROMION_R,
    TENTH_RIB_L,
    TENTH_RIB_R,
    ASIS_L,
    ASIS_R,
    TROCHANTER_L,
    TROCHANTER_R,
    PATELLA_L,
    PATELLA_R,
    MALLEOLUS_MEDIAL_L,
    MALLEOLUS_LATERAL_L,
    MALLEOLUS_MEDIAL_R,
    MALLEOLUS_LATERAL_R,
    SACRUM
}

@Serializable
enum class BalanceStatus {
    BALANCED,
    WEIGHT_SHIFT_LEFT,
    WEIGHT_SHIFT_RIGHT,
    OFF_BALANCE
}

data class JointWorldFrame(
    val id: String,
    val position: Vec3,
    val right: Vec3,
    val up: Vec3,
    val forward: Vec3,
    val scale: Float = 1f
) {
    fun localPointToWorld(local: Vec3): Vec3 =
        position + right * (local.x * scale) + up * (local.y * scale) + forward * (local.z * scale)

    fun localDirToWorld(dir: Vec3): Vec3 =
        (right * dir.x + up * dir.y + forward * dir.z).normalized()
}

data class BoneFrame(
    val origin: Vec3,
    val right: Vec3,
    val up: Vec3,
    val forward: Vec3,
    val length: Float
)

data class SolvedRig3D(
    val jointPositions: Map<JointId, Vec3>,
    val jointWorldRotations: Map<JointId, Quat>,
    val boneFrames: Map<BoneId, BoneFrame>,
    val landmarks: Map<LandmarkId, Vec3>,
    val landmarkNormals: Map<LandmarkId, Vec3>,
    val centerOfGravity: Vec3,
    val plumbLineTop: Vec3,
    val plumbLineGround: Vec3,
    val balanceStatus: BalanceStatus,
    val pelvisTiltDeg: Float,
    val shoulderTiltDeg: Float,
    val contrappostoAngleDeg: Float
) {
    fun jointWorldFrame(jointId: JointId, uniformScale: Float = 1f): JointWorldFrame {
        val pelvisPos = jointPositions[JointId.PELVIS_ROOT] ?: Vec3.ZERO
        val rawPos = jointPositions[jointId] ?: pelvisPos
        val scaledPos = pelvisPos + (rawPos - pelvisPos) * uniformScale
        val rot = jointWorldRotations[jointId] ?: Quat.IDENTITY
        return JointWorldFrame(
            id = jointId.name,
            position = scaledPos,
            right = rot.rotate(Vec3.RIGHT).normalized(),
            up = rot.rotate(Vec3.UP).normalized(),
            forward = rot.rotate(Vec3.FORWARD).normalized(),
            scale = uniformScale
        )
    }

    fun allJointWorldFrames(uniformScale: Float = 1f): Map<String, JointWorldFrame> =
        JointId.entries.associate { it.name to jointWorldFrame(it, uniformScale) }
}

object RigKinematics {

    private val jointSolveOrder: List<JointId> = listOf(
        JointId.PELVIS_ROOT,
        JointId.LUMBAR,
        JointId.THORACIC,
        JointId.NECK_BASE_C7,
        JointId.PIT_OF_NECK,
        JointId.CRANIUM,
        JointId.JAW_TIP,
        JointId.CLAVICLE_L,
        JointId.CLAVICLE_R,
        JointId.SHOULDER_L,
        JointId.SHOULDER_R,
        JointId.ELBOW_L,
        JointId.ELBOW_R,
        JointId.WRIST_L,
        JointId.WRIST_R,
        JointId.HAND_TIP_L,
        JointId.HAND_TIP_R,
        JointId.HIP_L,
        JointId.HIP_R,
        JointId.KNEE_L,
        JointId.KNEE_R,
        JointId.ANKLE_L,
        JointId.ANKLE_R,
        JointId.FOOT_TIP_L,
        JointId.FOOT_TIP_R
    )

    internal const val CRANIUM_RADIUS: Float = 0.38f

    fun restLocalOffset(blueprint: CharacterBlueprint, jointId: JointId): Vec3 {
        val d = blueprint.dimensions.coerced()
        val soleToAnkle = (d.foot * 0.35f).coerceIn(0.25f, 0.45f)
        val ankleY = soleToAnkle
        val kneeY = ankleY + d.shin
        val hipY = kneeY + d.thigh
        val pelvisRootY = hipY + d.pelvisHeight * 0.35f
        val lumbarY = pelvisRootY + d.pelvisHeight * 0.5f + d.waistGap * 0.5f
        val thoracicY = lumbarY + d.waistGap * 0.5f + d.ribcageHeight * 0.5f
        val pitOfNeckY = thoracicY + d.ribcageHeight * 0.5f
        val neckBaseC7Y = pitOfNeckY + 0.12f
        val craniumY = max(pitOfNeckY + 0.55f, d.headHeightUnits - CRANIUM_RADIUS)
        val jawTipY = craniumY - 0.62f

        val shoulderY = pitOfNeckY - 0.18f
        val clavicleInnerX = 0.08f
        val shoulderX = d.shoulderWidthHeads * 0.5f
        val hipX = d.pelvisWidth * 0.36f

        return when (jointId) {
            JointId.PELVIS_ROOT -> Vec3(0f, pelvisRootY, 0f)
            JointId.LUMBAR -> Vec3(0f, lumbarY - pelvisRootY, 0f)
            JointId.THORACIC -> Vec3(0f, thoracicY - lumbarY, 0.04f)
            JointId.PIT_OF_NECK -> Vec3(0f, pitOfNeckY - thoracicY, d.ribcageDepth * 0.32f)
            JointId.NECK_BASE_C7 -> Vec3(0f, neckBaseC7Y - thoracicY, -d.ribcageDepth * 0.32f)
            JointId.CRANIUM -> Vec3(0f, craniumY - neckBaseC7Y, d.ribcageDepth * 0.32f + 0.05f)
            JointId.JAW_TIP -> Vec3(0f, jawTipY - craniumY, 0.30f)

            JointId.CLAVICLE_L -> Vec3(clavicleInnerX, 0f, -0.02f)
            JointId.CLAVICLE_R -> Vec3(-clavicleInnerX, 0f, -0.02f)
            JointId.SHOULDER_L -> Vec3(shoulderX - clavicleInnerX, shoulderY - pitOfNeckY, -d.ribcageDepth * 0.24f)
            JointId.SHOULDER_R -> Vec3(-(shoulderX - clavicleInnerX), shoulderY - pitOfNeckY, -d.ribcageDepth * 0.24f)
            JointId.ELBOW_L -> Vec3(d.upperArm, 0f, 0f)
            JointId.ELBOW_R -> Vec3(-d.upperArm, 0f, 0f)
            JointId.WRIST_L -> Vec3(d.forearm, 0f, 0f)
            JointId.WRIST_R -> Vec3(-d.forearm, 0f, 0f)
            JointId.HAND_TIP_L -> Vec3(d.hand, 0f, 0f)
            JointId.HAND_TIP_R -> Vec3(-d.hand, 0f, 0f)

            JointId.HIP_L -> Vec3(hipX, hipY - pelvisRootY, 0f)
            JointId.HIP_R -> Vec3(-hipX, hipY - pelvisRootY, 0f)
            JointId.KNEE_L -> Vec3(0f, -d.thigh, 0f)
            JointId.KNEE_R -> Vec3(0f, -d.thigh, 0f)
            JointId.ANKLE_L -> Vec3(0f, -d.shin, 0f)
            JointId.ANKLE_R -> Vec3(0f, -d.shin, 0f)
            JointId.FOOT_TIP_L -> Vec3(0f, -soleToAnkle, d.foot * 0.78f)
            JointId.FOOT_TIP_R -> Vec3(0f, -soleToAnkle, d.foot * 0.78f)
        }
    }

    fun restBoneLength(blueprint: CharacterBlueprint, boneId: BoneId): Float =
        restLocalOffset(blueprint, boneId.child).length()

    fun effectiveBoneOffset(blueprint: CharacterBlueprint, pose: PoseRig3D, jointId: JointId): Vec3 {
        val rest = restLocalOffset(blueprint, jointId)
        if (!pose.allowStretch) return rest
        val bone = BoneId.forChild(jointId) ?: return rest
        val overrideLen = pose.boneLengthsOverride[bone] ?: return rest
        val restLen = rest.length()
        return if (restLen > 1e-6f) rest * (overrideLen / restLen) else rest
    }

    fun solveWorldPositions(blueprint: CharacterBlueprint, pose: PoseRig3D): SolvedRig3D {
        val d = blueprint.dimensions.coerced()
        val worldPos = HashMap<JointId, Vec3>(28)
        val worldRot = HashMap<JointId, Quat>(28)

        for (jointId in jointSolveOrder) {
            val clampedEuler = JointRomConstraints.clamp(jointId, pose.rotationFor(jointId))
            val localQuat = Quat.fromEuler(clampedEuler)
            val parent = jointId.parent

            if (parent == null) {
                val rootRest = restLocalOffset(blueprint, jointId)
                worldPos[jointId] = rootRest + pose.rootPosition
                worldRot[jointId] = localQuat
            } else {
                val pPos = worldPos.getValue(parent)
                val pRot = worldRot.getValue(parent)
                val localOffset = effectiveBoneOffset(blueprint, pose, jointId)
                worldPos[jointId] = pPos + pRot.rotate(localOffset)
                worldRot[jointId] = (pRot * localQuat).normalized()
            }
        }

        val boneFrames = HashMap<BoneId, BoneFrame>(28)
        for (bone in BoneId.entries) {
            val pPos = worldPos.getValue(bone.parent)
            val cPos = worldPos.getValue(bone.child)
            val pRot = worldRot.getValue(bone.parent)
            val delta = cPos - pPos
            val len = delta.length()
            val up = if (len > 1e-6f) delta / len else pRot.rotate(Vec3.UP)

            // Build transverse orthonormal axes aligned with parent's world orientation
            val refRight = pRot.rotate(Vec3.RIGHT)
            val refForward = pRot.rotate(Vec3.FORWARD)
            var right = refRight - up * refRight.dot(up)
            if (right.lengthSquared() < 1e-5f) {
                right = refForward - up * refForward.dot(up)
                if (right.lengthSquared() < 1e-5f) {
                    right = Vec3.UP.cross(up)
                }
            }
            right = right.normalized()
            val forward = up.cross(right).normalized()
            boneFrames[bone] = BoneFrame(pPos, right, up, forward, len)
        }

        val landmarks = HashMap<LandmarkId, Vec3>(20)
        val landmarkNormals = HashMap<LandmarkId, Vec3>(20)

        val pelvisPos = worldPos.getValue(JointId.PELVIS_ROOT)
        val pelvisRot = worldRot.getValue(JointId.PELVIS_ROOT)
        val thoracicPos = worldPos.getValue(JointId.THORACIC)
        val thoracicRot = worldRot.getValue(JointId.THORACIC)
        val pitPos = worldPos.getValue(JointId.PIT_OF_NECK)
        val c7Pos = worldPos.getValue(JointId.NECK_BASE_C7)
        val shoulderL = worldPos.getValue(JointId.SHOULDER_L)
        val shoulderR = worldPos.getValue(JointId.SHOULDER_R)
        val clavLRot = worldRot.getValue(JointId.CLAVICLE_L)
        val clavRRot = worldRot.getValue(JointId.CLAVICLE_R)
        val hipL = worldPos.getValue(JointId.HIP_L)
        val hipR = worldPos.getValue(JointId.HIP_R)
        val kneeL = worldPos.getValue(JointId.KNEE_L)
        val kneeR = worldPos.getValue(JointId.KNEE_R)
        val thighLRot = worldRot.getValue(JointId.HIP_L)
        val thighRRot = worldRot.getValue(JointId.HIP_R)
        val ankleL = worldPos.getValue(JointId.ANKLE_L)
        val ankleR = worldPos.getValue(JointId.ANKLE_R)
        val shinLRot = worldRot.getValue(JointId.KNEE_L)
        val shinRRot = worldRot.getValue(JointId.KNEE_R)

        landmarks[LandmarkId.PIT_OF_NECK] = pitPos + thoracicRot.rotate(Vec3(0f, 0f, 0.03f))
        landmarkNormals[LandmarkId.PIT_OF_NECK] = thoracicRot.rotate(Vec3.FORWARD)

        landmarks[LandmarkId.C7] = c7Pos + thoracicRot.rotate(Vec3(0f, 0f, -0.05f))
        landmarkNormals[LandmarkId.C7] = thoracicRot.rotate(-Vec3.FORWARD)

        landmarks[LandmarkId.ACROMION_L] = shoulderL + clavLRot.rotate(Vec3(0.10f, 0.14f, 0f))
        landmarkNormals[LandmarkId.ACROMION_L] = clavLRot.rotate(Vec3(0.7f, 0.7f, 0f).normalized())

        landmarks[LandmarkId.ACROMION_R] = shoulderR + clavRRot.rotate(Vec3(-0.10f, 0.14f, 0f))
        landmarkNormals[LandmarkId.ACROMION_R] = clavRRot.rotate(Vec3(-0.7f, 0.7f, 0f).normalized())

        landmarks[LandmarkId.TENTH_RIB_L] = thoracicPos + thoracicRot.rotate(
            Vec3(d.ribcageWidth * 0.44f, -d.ribcageHeight * 0.44f, d.ribcageDepth * 0.30f)
        )
        landmarkNormals[LandmarkId.TENTH_RIB_L] = thoracicRot.rotate(Vec3(0.75f, 0f, 0.65f).normalized())

        landmarks[LandmarkId.TENTH_RIB_R] = thoracicPos + thoracicRot.rotate(
            Vec3(-d.ribcageWidth * 0.44f, -d.ribcageHeight * 0.44f, d.ribcageDepth * 0.30f)
        )
        landmarkNormals[LandmarkId.TENTH_RIB_R] = thoracicRot.rotate(Vec3(-0.75f, 0f, 0.65f).normalized())

        landmarks[LandmarkId.ASIS_L] = pelvisPos + pelvisRot.rotate(
            Vec3(d.pelvisWidth * 0.46f, d.pelvisHeight * 0.36f, d.pelvisDepth * 0.45f)
        )
        landmarkNormals[LandmarkId.ASIS_L] = pelvisRot.rotate(Vec3(0.55f, 0.15f, 0.82f).normalized())

        landmarks[LandmarkId.ASIS_R] = pelvisPos + pelvisRot.rotate(
            Vec3(-d.pelvisWidth * 0.46f, d.pelvisHeight * 0.36f, d.pelvisDepth * 0.45f)
        )
        landmarkNormals[LandmarkId.ASIS_R] = pelvisRot.rotate(Vec3(-0.55f, 0.15f, 0.82f).normalized())

        landmarks[LandmarkId.TROCHANTER_L] = hipL + pelvisRot.rotate(Vec3(d.pelvisWidth * 0.22f, -0.04f, -0.04f))
        landmarkNormals[LandmarkId.TROCHANTER_L] = pelvisRot.rotate(Vec3.RIGHT)

        landmarks[LandmarkId.TROCHANTER_R] = hipR + pelvisRot.rotate(Vec3(-d.pelvisWidth * 0.22f, -0.04f, -0.04f))
        landmarkNormals[LandmarkId.TROCHANTER_R] = pelvisRot.rotate(-Vec3.RIGHT)

        landmarks[LandmarkId.PATELLA_L] = kneeL + thighLRot.rotate(Vec3(0f, 0.04f, 0.18f))
        landmarkNormals[LandmarkId.PATELLA_L] = thighLRot.rotate(Vec3.FORWARD)

        landmarks[LandmarkId.PATELLA_R] = kneeR + thighRRot.rotate(Vec3(0f, 0.04f, 0.18f))
        landmarkNormals[LandmarkId.PATELLA_R] = thighRRot.rotate(Vec3.FORWARD)

        landmarks[LandmarkId.MALLEOLUS_MEDIAL_L] = ankleL + shinLRot.rotate(Vec3(-0.11f, 0.03f, 0f))
        landmarkNormals[LandmarkId.MALLEOLUS_MEDIAL_L] = shinLRot.rotate(-Vec3.RIGHT)

        landmarks[LandmarkId.MALLEOLUS_LATERAL_L] = ankleL + shinLRot.rotate(Vec3(0.11f, -0.02f, -0.02f))
        landmarkNormals[LandmarkId.MALLEOLUS_LATERAL_L] = shinLRot.rotate(Vec3.RIGHT)

        landmarks[LandmarkId.MALLEOLUS_MEDIAL_R] = ankleR + shinRRot.rotate(Vec3(0.11f, 0.03f, 0f))
        landmarkNormals[LandmarkId.MALLEOLUS_MEDIAL_R] = shinRRot.rotate(Vec3.RIGHT)

        landmarks[LandmarkId.MALLEOLUS_LATERAL_R] = ankleR + shinRRot.rotate(Vec3(-0.11f, -0.02f, -0.02f))
        landmarkNormals[LandmarkId.MALLEOLUS_LATERAL_R] = shinRRot.rotate(-Vec3.RIGHT)

        landmarks[LandmarkId.SACRUM] = pelvisPos + pelvisRot.rotate(Vec3(0f, 0.10f, -d.pelvisDepth * 0.48f))
        landmarkNormals[LandmarkId.SACRUM] = pelvisRot.rotate(-Vec3.FORWARD)

        val cog = computeCenterOfGravity(worldPos)
        val footTipL = worldPos.getValue(JointId.FOOT_TIP_L)
        val footTipR = worldPos.getValue(JointId.FOOT_TIP_R)
        val groundY = min(min(footTipL.y, footTipR.y), min(ankleL.y, ankleR.y) - 0.15f).coerceAtMost(0f)
        val plumbGround = Vec3(cog.x, groundY, cog.z)
        val balanceStatus = classifyBalance(cog, ankleL, footTipL, ankleR, footTipR)

        val pelvisTiltDeg = lineRollDeg(hipR, hipL)
        val shoulderTiltDeg = lineRollDeg(shoulderR, shoulderL)
        val contrappostoDeg = shoulderTiltDeg - pelvisTiltDeg

        return SolvedRig3D(
            jointPositions = worldPos,
            jointWorldRotations = worldRot,
            boneFrames = boneFrames,
            landmarks = landmarks,
            landmarkNormals = landmarkNormals,
            centerOfGravity = cog,
            plumbLineTop = cog,
            plumbLineGround = plumbGround,
            balanceStatus = balanceStatus,
            pelvisTiltDeg = pelvisTiltDeg,
            shoulderTiltDeg = shoulderTiltDeg,
            contrappostoAngleDeg = contrappostoDeg
        )
    }

    private fun computeCenterOfGravity(pos: Map<JointId, Vec3>): Vec3 {
        val head = pos.getValue(JointId.CRANIUM) * 0.65f + pos.getValue(JointId.NECK_BASE_C7) * 0.35f
        val thorax = pos.getValue(JointId.THORACIC) * 0.72f + pos.getValue(JointId.LUMBAR) * 0.28f
        val pelvis = pos.getValue(JointId.PELVIS_ROOT)
        val upperArmL = pos.getValue(JointId.SHOULDER_L).lerp(pos.getValue(JointId.ELBOW_L), 0.44f)
        val upperArmR = pos.getValue(JointId.SHOULDER_R).lerp(pos.getValue(JointId.ELBOW_R), 0.44f)
        val forearmL = pos.getValue(JointId.ELBOW_L).lerp(pos.getValue(JointId.WRIST_L), 0.43f)
        val forearmR = pos.getValue(JointId.ELBOW_R).lerp(pos.getValue(JointId.WRIST_R), 0.43f)
        val handL = pos.getValue(JointId.WRIST_L).lerp(pos.getValue(JointId.HAND_TIP_L), 0.50f)
        val handR = pos.getValue(JointId.WRIST_R).lerp(pos.getValue(JointId.HAND_TIP_R), 0.50f)
        val thighL = pos.getValue(JointId.HIP_L).lerp(pos.getValue(JointId.KNEE_L), 0.43f)
        val thighR = pos.getValue(JointId.HIP_R).lerp(pos.getValue(JointId.KNEE_R), 0.43f)
        val shinL = pos.getValue(JointId.KNEE_L).lerp(pos.getValue(JointId.ANKLE_L), 0.43f)
        val shinR = pos.getValue(JointId.KNEE_R).lerp(pos.getValue(JointId.ANKLE_R), 0.43f)
        val footL = pos.getValue(JointId.ANKLE_L).lerp(pos.getValue(JointId.FOOT_TIP_L), 0.50f)
        val footR = pos.getValue(JointId.ANKLE_R).lerp(pos.getValue(JointId.FOOT_TIP_R), 0.50f)

        return head * 0.081f +
            thorax * 0.355f +
            pelvis * 0.142f +
            upperArmL * 0.028f + upperArmR * 0.028f +
            forearmL * 0.016f + forearmR * 0.016f +
            handL * 0.006f + handR * 0.006f +
            thighL * 0.100f + thighR * 0.100f +
            shinL * 0.0465f + shinR * 0.0465f +
            footL * 0.0145f + footR * 0.0145f
    }

    private fun classifyBalance(
        cog: Vec3,
        ankleL: Vec3,
        footTipL: Vec3,
        ankleR: Vec3,
        footTipR: Vec3
    ): BalanceStatus {
        val margin = 0.22f
        val minX = min(min(ankleL.x, footTipL.x), min(ankleR.x, footTipR.x)) - margin
        val maxX = max(max(ankleL.x, footTipL.x), max(ankleR.x, footTipR.x)) + margin
        val minZ = min(min(ankleL.z, footTipL.z), min(ankleR.z, footTipR.z)) - margin
        val maxZ = max(max(ankleL.z, footTipL.z), max(ankleR.z, footTipR.z)) + margin

        if (cog.x < minX || cog.x > maxX || cog.z < minZ || cog.z > maxZ) {
            return BalanceStatus.OFF_BALANCE
        }
        val footMidX = (ankleL.x + ankleR.x) * 0.5f
        val footSpan = max(0.35f, abs(ankleL.x - ankleR.x))
        val shift = (cog.x - footMidX) / footSpan
        return when {
            shift > 0.22f -> BalanceStatus.WEIGHT_SHIFT_LEFT
            shift < -0.22f -> BalanceStatus.WEIGHT_SHIFT_RIGHT
            else -> BalanceStatus.BALANCED
        }
    }

    private fun lineRollDeg(rightSidePos: Vec3, leftSidePos: Vec3): Float {
        val delta = leftSidePos - rightSidePos
        val horiz = sqrt(delta.x * delta.x + delta.z * delta.z)
        return if (horiz > 1e-5f) atan2(delta.y, horiz) * RAD_TO_DEG else 0f
    }
}
