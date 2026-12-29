package com.inventionstudio.rig3d

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

@Serializable
enum class FormGroup {
    HEAD,
    JAW,
    NECK,
    RIBCAGE,
    ABDOMEN,
    PELVIS,
    UPPER_ARM_L,
    UPPER_ARM_R,
    FOREARM_L,
    FOREARM_R,
    HAND_L,
    HAND_R,
    THIGH_L,
    THIGH_R,
    SHIN_L,
    SHIN_R,
    FOOT_L,
    FOOT_R,
    DELTOID_L,
    DELTOID_R
}

@Serializable
data class ProjectedBoneLine(
    val start: Vec2,
    val end: Vec2,
    val depthStart: Float,
    val depthEnd: Float,
    val boneId: BoneId
)

@Serializable
data class ProjectedJointHandle(
    val jointId: JointId,
    val pos: Vec2,
    val depth: Float
)

@Serializable
data class ProjectedFormEdge(
    val start: Vec2,
    val end: Vec2,
    val isBackFace: Boolean,
    val group: FormGroup
)

@Serializable
data class ProjectedEllipse(
    val center: Vec2,
    val radiusX: Float,
    val radiusY: Float,
    val rotationDeg: Float,
    val isCrossContour: Boolean,
    val isHorizonAligned: Boolean,
    val group: FormGroup
)

@Serializable
data class ProjectedTerminatorPath(
    val points: List<Vec2>,
    val formGroup: FormGroup
)

@Serializable
data class ProjectedLandmark(
    val id: LandmarkId,
    val label: String,
    val pos: Vec2,
    val isVisible: Boolean
)

@Serializable
data class ProjectedPlumbLine(
    val top: Vec2,
    val ground: Vec2,
    val balanceStatus: BalanceStatus
)

@Serializable
data class ProjectedRigScene(
    val bones: List<ProjectedBoneLine>,
    val jointHandles: List<ProjectedJointHandle>,
    val formEdges: List<ProjectedFormEdge>,
    val ellipses: List<ProjectedEllipse>,
    val terminatorPaths: List<ProjectedTerminatorPath>,
    val landmarks: List<ProjectedLandmark>,
    val plumbLine: ProjectedPlumbLine,
    val contrappostoAngleDeg: Float,
    val pelvisTiltDeg: Float,
    val shoulderTiltDeg: Float,
    val horizonLineY: Float
)

/**
 * Compact 2D-projected ground-truth payload for `:core:ai-mentor`.
 */
@Serializable
data class ProjectedRigSummaryJson(
    val characterId: String,
    val headHeightUnits: Float,
    val viewportAspect: Float,
    val horizonLineY: Float,
    val contrappostoAngleDeg: Float,
    val pelvisTiltDeg: Float,
    val shoulderTiltDeg: Float,
    val balanceStatus: BalanceStatus,
    val plumbLineTop: Vec2,
    val plumbLineGround: Vec2,
    val lightDirection: Vec3,
    val jointPositions2D: Map<JointId, Vec2>,
    val jointDepths: Map<JointId, Float>,
    val visibleLandmarks: Map<LandmarkId, Vec2>
) {
    fun toJsonString(): String = compactJson.encodeToString(this)

    companion object {
        private val compactJson = Json { encodeDefaults = true }
    }
}

object HamptonFormsBuilder {

    private val boxEdges = arrayOf(
        intArrayOf(0, 1, 0, 4), // bottom front: bottom(0) & front(4)
        intArrayOf(1, 2, 0, 3), // bottom right: bottom(0) & right(3)
        intArrayOf(2, 3, 0, 5), // bottom back: bottom(0) & back(5)
        intArrayOf(3, 0, 0, 2), // bottom left: bottom(0) & left(2)
        intArrayOf(4, 5, 1, 4), // top front: top(1) & front(4)
        intArrayOf(5, 6, 1, 3), // top right: top(1) & right(3)
        intArrayOf(6, 7, 1, 5), // top back: top(1) & back(5)
        intArrayOf(7, 4, 1, 2), // top left: top(1) & left(2)
        intArrayOf(0, 4, 2, 4), // vertical front-left: left(2) & front(4)
        intArrayOf(1, 5, 3, 4), // vertical front-right: right(3) & front(4)
        intArrayOf(2, 6, 3, 5), // vertical back-right: right(3) & back(5)
        intArrayOf(3, 7, 2, 5)  // vertical back-left: left(2) & back(5)
    )

    private val boxFaceIndices = arrayOf(
        intArrayOf(0, 3, 2, 1), // 0: bottom (-Y)
        intArrayOf(4, 5, 6, 7), // 1: top (+Y)
        intArrayOf(0, 4, 7, 3), // 2: left (-X in local or side)
        intArrayOf(1, 2, 6, 5), // 3: right
        intArrayOf(0, 1, 5, 4), // 4: front (+Z)
        intArrayOf(3, 7, 6, 2)  // 5: back (-Z)
    )

    fun buildScene(
        blueprint: CharacterBlueprint,
        pose: PoseRig3D,
        solved: SolvedRig3D,
        viewportAspect: Float
    ): ProjectedRigScene {
        val d = blueprint.dimensions.coerced()
        val cam = pose.effectiveCamera.toOrbitCamera(viewportAspect)
        val lightDir = pose.lightDirection.normalizedOr(PoseRig3D.DEFAULT_LIGHT_DIRECTION)

        // 1. Project Joint Handles
        val projectedJoints = HashMap<JointId, ProjectedPoint>(28)
        val jointHandles = ArrayList<ProjectedJointHandle>(25)
        for (jointId in JointId.entries) {
            val worldPos = solved.jointPositions.getValue(jointId)
            val proj = cam.project(worldPos)
            projectedJoints[jointId] = proj
            jointHandles.add(ProjectedJointHandle(jointId, proj.normalized2D, proj.cameraDepth))
        }

        // 2. Project Bone Lines
        val bones = ArrayList<ProjectedBoneLine>(BoneId.entries.size)
        for (boneId in BoneId.entries) {
            val pStart = projectedJoints.getValue(boneId.parent)
            val pEnd = projectedJoints.getValue(boneId.child)
            bones.add(
                ProjectedBoneLine(
                    start = pStart.normalized2D,
                    end = pEnd.normalized2D,
                    depthStart = pStart.cameraDepth,
                    depthEnd = pEnd.cameraDepth,
                    boneId = boneId
                )
            )
        }

        val formEdges = ArrayList<ProjectedFormEdge>(72)
        val ellipses = ArrayList<ProjectedEllipse>(36)
        val terminators = ArrayList<ProjectedTerminatorPath>(16)

        // 3. Head Sphere, Side-Plane Cut, Brow/Center Cross-Contours, Jaw Wedge
        buildHeadAndJaw(d, solved, cam, lightDir, formEdges, ellipses, terminators)

        // 4. Ribcage Egg + Cross-Contours + Terminator
        buildRibcage(d, solved, cam, lightDir, ellipses, terminators)

        // 5. Pelvis Box + Terminator
        buildPelvisBox(d, solved, cam, lightDir, formEdges, terminators)

        // 6. Pinch-Stretch Abdominal Contours
        buildAbdomenPinchStretch(d, solved, cam, formEdges, ellipses)

        // 7. Neck & Tapered Limb Cylinders (Cross-Contour Ellipses + Terminators)
        buildLimbsAndNeck(d, solved, cam, lightDir, ellipses, terminators)

        // 8. Hand Mittens & Foot Wedges
        buildHandsAndFeet(d, solved, cam, formEdges)

        // 9. Anatomical Landmarks
        val landmarks = ArrayList<ProjectedLandmark>(LandmarkId.entries.size)
        for (id in LandmarkId.entries) {
            val wPos = solved.landmarks.getValue(id)
            val wNorm = solved.landmarkNormals.getValue(id)
            val proj = cam.project(wPos)
            val viewDir = (cam.eye - wPos).normalized()
            val visible = proj.isInFrontOfCamera && wNorm.dot(viewDir) > -0.15f
            landmarks.add(
                ProjectedLandmark(
                    id = id,
                    label = landmarkLabel(id),
                    pos = proj.normalized2D,
                    isVisible = visible
                )
            )
        }

        // 10. Plumb Line
        val plumbTop = cam.project(solved.plumbLineTop).normalized2D
        val plumbGround = cam.project(solved.plumbLineGround).normalized2D
        val plumbLine = ProjectedPlumbLine(plumbTop, plumbGround, solved.balanceStatus)

        return ProjectedRigScene(
            bones = bones,
            jointHandles = jointHandles,
            formEdges = formEdges,
            ellipses = ellipses,
            terminatorPaths = terminators,
            landmarks = landmarks,
            plumbLine = plumbLine,
            contrappostoAngleDeg = solved.contrappostoAngleDeg,
            pelvisTiltDeg = solved.pelvisTiltDeg,
            shoulderTiltDeg = solved.shoulderTiltDeg,
            horizonLineY = cam.horizonScreenY()
        )
    }

    fun buildSummaryJson(
        blueprint: CharacterBlueprint,
        pose: PoseRig3D,
        solved: SolvedRig3D,
        scene: ProjectedRigScene,
        viewportAspect: Float
    ): ProjectedRigSummaryJson {
        val pos2D = HashMap<JointId, Vec2>(25)
        val depths = HashMap<JointId, Float>(25)
        for (handle in scene.jointHandles) {
            pos2D[handle.jointId] = handle.pos
            depths[handle.jointId] = handle.depth
        }
        val visLandmarks = HashMap<LandmarkId, Vec2>(17)
        for (lm in scene.landmarks) {
            if (lm.isVisible) visLandmarks[lm.id] = lm.pos
        }
        return ProjectedRigSummaryJson(
            characterId = blueprint.id,
            headHeightUnits = blueprint.dimensions.headHeightUnits,
            viewportAspect = viewportAspect,
            horizonLineY = scene.horizonLineY,
            contrappostoAngleDeg = solved.contrappostoAngleDeg,
            pelvisTiltDeg = solved.pelvisTiltDeg,
            shoulderTiltDeg = solved.shoulderTiltDeg,
            balanceStatus = solved.balanceStatus,
            plumbLineTop = scene.plumbLine.top,
            plumbLineGround = scene.plumbLine.ground,
            lightDirection = pose.lightDirection.normalizedOr(PoseRig3D.DEFAULT_LIGHT_DIRECTION),
            jointPositions2D = pos2D,
            jointDepths = depths,
            visibleLandmarks = visLandmarks
        )
    }

    private fun buildHeadAndJaw(
        d: CharacterDimensions,
        solved: SolvedRig3D,
        cam: OrbitCamera,
        lightDir: Vec3,
        formEdges: MutableList<ProjectedFormEdge>,
        ellipses: MutableList<ProjectedEllipse>,
        terminators: MutableList<ProjectedTerminatorPath>
    ) {
        val craniumPos = solved.jointPositions.getValue(JointId.CRANIUM)
        val jawPos = solved.jointPositions.getValue(JointId.JAW_TIP)
        val headRot = solved.jointWorldRotations.getValue(JointId.CRANIUM)
        val headRight = headRot.rotate(Vec3.RIGHT)
        val headUp = headRot.rotate(Vec3.UP)
        val headForward = headRot.rotate(Vec3.FORWARD)
        val r = RigKinematics.CRANIUM_RADIUS

        // Main Cranium Sphere silhouette
        val viewDir = (cam.eye - craniumPos).normalized()
        val sphereU = cam.camRight * r
        val sphereV = cam.camUp * r
        ellipses.add(projectVectorsToEllipse(craniumPos, sphereU, sphereV, isCrossContour = false, FormGroup.HEAD, cam))

        // Brow line cross-contour around equator
        ellipses.add(
            projectVectorsToEllipse(
                craniumPos - headUp * (r * 0.10f),
                headRight * r,
                headForward * r,
                isCrossContour = true,
                group = FormGroup.HEAD,
                cam = cam
            )
        )

        // Vertical midline cross-contour
        ellipses.add(
            projectVectorsToEllipse(
                craniumPos,
                headUp * r,
                headForward * r,
                isCrossContour = true,
                group = FormGroup.HEAD,
                cam = cam
            )
        )

        // Loomis Side-Plane Cut on the camera-facing side of the cranium
        val sideSign = if (headRight.dot(viewDir) >= 0f) 1f else -1f
        val sideCenter = craniumPos + headRight * (sideSign * r * 0.72f)
        val sideRadius = r * 0.66f
        ellipses.add(
            projectVectorsToEllipse(
                sideCenter,
                headForward * sideRadius,
                headUp * sideRadius,
                isCrossContour = false,
                group = FormGroup.HEAD,
                cam = cam
            )
        )

        // Analytical N · L = 0 terminator on Cranium Sphere
        emitSphereTerminator(craniumPos, r, lightDir, cam, FormGroup.HEAD, terminators)

        // Jaw Wedge (tapered prism from zygomatic arch / ear plane down to chin)
        val topHalfW = r * 0.78f
        val chinHalfW = r * (0.36f - 0.14f * d.jawTaper)
        val earBackZ = -r * 0.18f
        val faceFrontZ = r * 0.86f
        val topCenter = craniumPos - headUp * (r * 0.35f)
        val chinBack = jawPos - headForward * (r * 0.40f)
        val chinFront = jawPos

        val jawCorners = arrayOf(
            chinBack - headRight * chinHalfW,      // 0: bottom-back-left
            chinBack + headRight * chinHalfW,      // 1: bottom-back-right
            chinFront + headRight * chinHalfW,     // 2: bottom-front-right
            chinFront - headRight * chinHalfW,     // 3: bottom-front-left
            topCenter - headRight * topHalfW + headForward * earBackZ,    // 4: top-back-left
            topCenter + headRight * topHalfW + headForward * earBackZ,    // 5: top-back-right
            topCenter + headRight * topHalfW + headForward * faceFrontZ,  // 6: top-front-right
            topCenter - headRight * topHalfW + headForward * faceFrontZ   // 7: top-front-left
        )
        // Reorder to match standard boxEdges (0..3 bottom, 4..7 top, front = 0-1-5-4)
        val stdJaw = arrayOf(
            jawCorners[3], jawCorners[2], jawCorners[1], jawCorners[0],
            jawCorners[7], jawCorners[6], jawCorners[5], jawCorners[4]
        )
        emitBoxForm(stdJaw, cam, FormGroup.JAW, formEdges, lightDir = null, terminators = null)
    }

    private fun buildRibcage(
        d: CharacterDimensions,
        solved: SolvedRig3D,
        cam: OrbitCamera,
        lightDir: Vec3,
        ellipses: MutableList<ProjectedEllipse>,
        terminators: MutableList<ProjectedTerminatorPath>
    ) {
        val thoracicPos = solved.jointPositions.getValue(JointId.THORACIC)
        val thoracicRot = solved.jointWorldRotations.getValue(JointId.THORACIC)
        val right = thoracicRot.rotate(Vec3.RIGHT)
        val up = thoracicRot.rotate(Vec3.UP)
        val forward = thoracicRot.rotate(Vec3.FORWARD)

        val rx = d.ribcageWidth * 0.5f
        val ry = d.ribcageHeight * 0.5f
        val rz = (d.ribcageDepth + d.pectoralMass * 0.14f) * 0.5f

        // Analytical ellipsoid silhouette projected from camera view direction
        val viewDir = (cam.eye - thoracicPos).normalized()
        val vLocal = Vec3(viewDir.dot(right) / rx, viewDir.dot(up) / ry, viewDir.dot(forward) / rz).normalized()
        val (s1, s2) = orthonormalBasisPerpTo(vLocal)
        val silU = right * (s1.x * rx) + up * (s1.y * ry) + forward * (s1.z * rz)
        val silV = right * (s2.x * rx) + up * (s2.y * ry) + forward * (s2.z * rz)
        ellipses.add(projectVectorsToEllipse(thoracicPos, silU, silV, isCrossContour = false, FormGroup.RIBCAGE, cam))

        // 3 horizontal wrapping cross-contours (upper pectoral, mid-sternum, 10th rib arch)
        val levels = floatArrayOf(0.55f, 0.0f, -0.58f)
        for (t in levels) {
            val scale = sqrt(max(0.15f, 1f - t * t))
            val ringCenter = thoracicPos + up * (t * ry)
            ellipses.add(
                projectVectorsToEllipse(
                    ringCenter,
                    right * (rx * scale),
                    forward * (rz * scale),
                    isCrossContour = true,
                    group = FormGroup.RIBCAGE,
                    cam = cam
                )
            )
        }

        // Analytical N · L = 0 terminator on Ribcage Egg ellipsoid
        emitEllipsoidTerminator(thoracicPos, right, up, forward, rx, ry, rz, lightDir, cam, FormGroup.RIBCAGE, terminators)
    }

    private fun buildPelvisBox(
        d: CharacterDimensions,
        solved: SolvedRig3D,
        cam: OrbitCamera,
        lightDir: Vec3,
        formEdges: MutableList<ProjectedFormEdge>,
        terminators: MutableList<ProjectedTerminatorPath>
    ) {
        val pelvisPos = solved.jointPositions.getValue(JointId.PELVIS_ROOT)
        val pelvisRot = solved.jointWorldRotations.getValue(JointId.PELVIS_ROOT)
        val right = pelvisRot.rotate(Vec3.RIGHT)
        val up = pelvisRot.rotate(Vec3.UP)
        val forward = pelvisRot.rotate(Vec3.FORWARD)

        val hx = d.pelvisWidth * 0.5f
        val hy = d.pelvisHeight * 0.5f
        val hzFront = d.pelvisDepth * 0.5f
        val hzBack = d.pelvisDepth * 0.5f + d.gluteMass * 0.16f

        val corners = arrayOf(
            pelvisPos - right * hx - up * hy + forward * hzFront, // 0: bottom-left-front
            pelvisPos + right * hx - up * hy + forward * hzFront, // 1: bottom-right-front
            pelvisPos + right * hx - up * hy - forward * hzBack,  // 2: bottom-right-back
            pelvisPos - right * hx - up * hy - forward * hzBack,  // 3: bottom-left-back
            pelvisPos - right * hx + up * hy + forward * hzFront, // 4: top-left-front
            pelvisPos + right * hx + up * hy + forward * hzFront, // 5: top-right-front
            pelvisPos + right * hx + up * hy - forward * hzBack,  // 6: top-right-back
            pelvisPos - right * hx + up * hy - forward * hzBack   // 7: top-left-back
        )

        emitBoxForm(corners, cam, FormGroup.PELVIS, formEdges, lightDir, terminators)
    }

    private fun buildAbdomenPinchStretch(
        d: CharacterDimensions,
        solved: SolvedRig3D,
        cam: OrbitCamera,
        formEdges: MutableList<ProjectedFormEdge>,
        ellipses: MutableList<ProjectedEllipse>
    ) {
        val tenthRibL = solved.landmarks.getValue(LandmarkId.TENTH_RIB_L)
        val tenthRibR = solved.landmarks.getValue(LandmarkId.TENTH_RIB_R)
        val asisL = solved.landmarks.getValue(LandmarkId.ASIS_L)
        val asisR = solved.landmarks.getValue(LandmarkId.ASIS_R)
        val lumbarPos = solved.jointPositions.getValue(JointId.LUMBAR)
        val lumbarRot = solved.jointWorldRotations.getValue(JointId.LUMBAR)

        // Left & right lateral flank pinch-stretch curves (segmented via lumbar mid-waist)
        val waistHalfW = d.pelvisWidth * 0.39f
        val waistHalfD = d.pelvisDepth * 0.38f
        val lumbarRight = lumbarRot.rotate(Vec3.RIGHT)
        val lumbarForward = lumbarRot.rotate(Vec3.FORWARD)
        val waistL = lumbarPos + lumbarRight * waistHalfW
        val waistR = lumbarPos - lumbarRight * waistHalfW

        val pRibL = cam.project(tenthRibL).normalized2D
        val pWaistL = cam.project(waistL).normalized2D
        val pAsisL = cam.project(asisL).normalized2D

        val pRibR = cam.project(tenthRibR).normalized2D
        val pWaistR = cam.project(waistR).normalized2D
        val pAsisR = cam.project(asisR).normalized2D

        formEdges.add(ProjectedFormEdge(pRibL, pWaistL, isBackFace = false, group = FormGroup.ABDOMEN))
        formEdges.add(ProjectedFormEdge(pWaistL, pAsisL, isBackFace = false, group = FormGroup.ABDOMEN))
        formEdges.add(ProjectedFormEdge(pRibR, pWaistR, isBackFace = false, group = FormGroup.ABDOMEN))
        formEdges.add(ProjectedFormEdge(pWaistR, pAsisR, isBackFace = false, group = FormGroup.ABDOMEN))

        // Waist cross-contour ellipse
        ellipses.add(
            projectVectorsToEllipse(
                lumbarPos,
                lumbarRight * waistHalfW,
                lumbarForward * waistHalfD,
                isCrossContour = true,
                group = FormGroup.ABDOMEN,
                cam = cam
            )
        )
    }

    private fun buildLimbsAndNeck(
        d: CharacterDimensions,
        solved: SolvedRig3D,
        cam: OrbitCamera,
        lightDir: Vec3,
        ellipses: MutableList<ProjectedEllipse>,
        terminators: MutableList<ProjectedTerminatorPath>
    ) {
        val trapeziusBoost = d.trapeziusMass * 0.05f
        emitTaperedCylinder(
            frame = solved.boneFrames.getValue(BoneId.NECK),
            rStart = 0.21f + trapeziusBoost,
            rEnd = 0.18f,
            tStops = floatArrayOf(0.35f, 0.70f),
            group = FormGroup.NECK,
            cam = cam,
            lightDir = lightDir,
            ellipses = ellipses,
            terminators = terminators
        )

        val deltoidR = 0.23f + d.deltoidMass * 0.12f
        val elbowR = 0.15f
        val wristR = 0.11f

        // Deltoid caps at shoulder sockets
        val shoulderL = solved.jointPositions.getValue(JointId.SHOULDER_L)
        val shoulderR = solved.jointPositions.getValue(JointId.SHOULDER_R)
        val upperArmLFrame = solved.boneFrames.getValue(BoneId.UPPER_ARM_L)
        val upperArmRFrame = solved.boneFrames.getValue(BoneId.UPPER_ARM_R)

        ellipses.add(
            projectVectorsToEllipse(
                shoulderL,
                cam.camRight * (deltoidR * 0.92f),
                cam.camUp * (deltoidR * 0.92f),
                isCrossContour = false,
                group = FormGroup.DELTOID_L,
                cam = cam
            )
        )
        ellipses.add(
            projectVectorsToEllipse(
                shoulderR,
                cam.camRight * (deltoidR * 0.92f),
                cam.camUp * (deltoidR * 0.92f),
                isCrossContour = false,
                group = FormGroup.DELTOID_R,
                cam = cam
            )
        )

        emitTaperedCylinder(upperArmLFrame, deltoidR, elbowR, floatArrayOf(0.25f, 0.55f, 0.85f), FormGroup.UPPER_ARM_L, cam, lightDir, ellipses, terminators)
        emitTaperedCylinder(upperArmRFrame, deltoidR, elbowR, floatArrayOf(0.25f, 0.55f, 0.85f), FormGroup.UPPER_ARM_R, cam, lightDir, ellipses, terminators)

        emitTaperedCylinder(solved.boneFrames.getValue(BoneId.FOREARM_L), elbowR * 1.05f, wristR, floatArrayOf(0.25f, 0.55f, 0.85f), FormGroup.FOREARM_L, cam, lightDir, ellipses, terminators)
        emitTaperedCylinder(solved.boneFrames.getValue(BoneId.FOREARM_R), elbowR * 1.05f, wristR, floatArrayOf(0.25f, 0.55f, 0.85f), FormGroup.FOREARM_R, cam, lightDir, ellipses, terminators)

        val thighTopR = 0.31f + d.gluteMass * 0.06f
        val kneeR = 0.19f
        val calfTopR = 0.20f + d.calfMass * 0.07f
        val ankleR = 0.12f

        emitTaperedCylinder(solved.boneFrames.getValue(BoneId.THIGH_L), thighTopR, kneeR, floatArrayOf(0.22f, 0.52f, 0.82f), FormGroup.THIGH_L, cam, lightDir, ellipses, terminators)
        emitTaperedCylinder(solved.boneFrames.getValue(BoneId.THIGH_R), thighTopR, kneeR, floatArrayOf(0.22f, 0.52f, 0.82f), FormGroup.THIGH_R, cam, lightDir, ellipses, terminators)

        emitTaperedCylinder(solved.boneFrames.getValue(BoneId.SHIN_L), calfTopR, ankleR, floatArrayOf(0.25f, 0.55f, 0.85f), FormGroup.SHIN_L, cam, lightDir, ellipses, terminators)
        emitTaperedCylinder(solved.boneFrames.getValue(BoneId.SHIN_R), calfTopR, ankleR, floatArrayOf(0.25f, 0.55f, 0.85f), FormGroup.SHIN_R, cam, lightDir, ellipses, terminators)
    }

    private fun buildHandsAndFeet(
        d: CharacterDimensions,
        solved: SolvedRig3D,
        cam: OrbitCamera,
        formEdges: MutableList<ProjectedFormEdge>
    ) {
        emitHandMitten(solved.boneFrames.getValue(BoneId.HAND_L), d.hand, cam, FormGroup.HAND_L, formEdges)
        emitHandMitten(solved.boneFrames.getValue(BoneId.HAND_R), d.hand, cam, FormGroup.HAND_R, formEdges)

        emitFootWedge(solved.boneFrames.getValue(BoneId.FOOT_L), d.foot, cam, FormGroup.FOOT_L, formEdges)
        emitFootWedge(solved.boneFrames.getValue(BoneId.FOOT_R), d.foot, cam, FormGroup.FOOT_R, formEdges)
    }

    private fun emitHandMitten(
        frame: BoneFrame,
        handLength: Float,
        cam: OrbitCamera,
        group: FormGroup,
        formEdges: MutableList<ProjectedFormEdge>
    ) {
        val wristW = 0.13f
        val tipW = 0.08f
        val thickness = 0.055f
        val o = frame.origin
        val tip = o + frame.up * handLength
        val wAxis = frame.forward // palm width (+X in local box)
        val tAxis = frame.right   // wAxis x up = +tAxis (+Z in local box)

        val corners = arrayOf(
            o - wAxis * wristW + tAxis * thickness,
            o + wAxis * wristW + tAxis * thickness,
            o + wAxis * wristW - tAxis * thickness,
            o - wAxis * wristW - tAxis * thickness,
            tip - wAxis * tipW + tAxis * (thickness * 0.7f),
            tip + wAxis * tipW + tAxis * (thickness * 0.7f),
            tip + wAxis * tipW - tAxis * (thickness * 0.7f),
            tip - wAxis * tipW - tAxis * (thickness * 0.7f)
        )
        emitBoxForm(corners, cam, group, formEdges, lightDir = null, terminators = null)
    }

    private fun emitFootWedge(
        frame: BoneFrame,
        footLength: Float,
        cam: OrbitCamera,
        group: FormGroup,
        formEdges: MutableList<ProjectedFormEdge>
    ) {
        val heelPos = frame.origin
        val toePos = frame.origin + frame.up * frame.length
        val right = frame.right
        val soleDown = Vec3(0f, -1f, 0f)
        val heelW = 0.12f
        val toeW = 0.18f
        val heelDrop = (footLength * 0.34f).coerceIn(0.22f, 0.42f)
        val toeThick = 0.07f

        val soleHeelCenter = Vec3(heelPos.x, toePos.y, heelPos.z)
        val corners = arrayOf(
            toePos - right * toeW,                                 // 0: bottom-left-front (toe)
            toePos + right * toeW,                                 // 1: bottom-right-front (toe)
            soleHeelCenter + right * heelW,                        // 2: bottom-right-back (heel)
            soleHeelCenter - right * heelW,                        // 3: bottom-left-back (heel)
            toePos - soleDown * toeThick - right * toeW,           // 4: top-left-front
            toePos - soleDown * toeThick + right * toeW,           // 5: top-right-front
            soleHeelCenter - soleDown * heelDrop + right * heelW,  // 6: top-right-back
            soleHeelCenter - soleDown * heelDrop - right * heelW   // 7: top-left-back
        )
        emitBoxForm(corners, cam, group, formEdges, lightDir = null, terminators = null)
    }

    private fun emitBoxForm(
        corners: Array<Vec3>,
        cam: OrbitCamera,
        group: FormGroup,
        formEdges: MutableList<ProjectedFormEdge>,
        lightDir: Vec3?,
        terminators: MutableList<ProjectedTerminatorPath>?
    ) {
        val projected = Array(8) { i -> cam.project(corners[i]).normalized2D }
        val faceFront = BooleanArray(6)
        val faceLit = BooleanArray(6)

        for (f in 0 until 6) {
            val idx = boxFaceIndices[f]
            val p0 = corners[idx[0]]
            val p1 = corners[idx[1]]
            val p2 = corners[idx[2]]
            val center = (p0 + p1 + p2 + corners[idx[3]]) * 0.25f
            val normal = (p1 - p0).cross(p2 - p0).normalized()
            val viewDir = (cam.eye - center).normalized()
            faceFront[f] = normal.dot(viewDir) > 0f
            if (lightDir != null) {
                faceLit[f] = normal.dot(lightDir) > 0f
            }
        }

        for (edge in boxEdges) {
            val i0 = edge[0]
            val i1 = edge[1]
            val fA = edge[2]
            val fB = edge[3]
            val isBack = !faceFront[fA] && !faceFront[fB]
            formEdges.add(ProjectedFormEdge(projected[i0], projected[i1], isBack, group))

            if (lightDir != null && terminators != null) {
                val isTerminator = (faceLit[fA] != faceLit[fB]) && (faceFront[fA] || faceFront[fB])
                if (isTerminator) {
                    terminators.add(ProjectedTerminatorPath(listOf(projected[i0], projected[i1]), group))
                }
            }
        }
    }

    private fun emitTaperedCylinder(
        frame: BoneFrame,
        rStart: Float,
        rEnd: Float,
        tStops: FloatArray,
        group: FormGroup,
        cam: OrbitCamera,
        lightDir: Vec3,
        ellipses: MutableList<ProjectedEllipse>,
        terminators: MutableList<ProjectedTerminatorPath>
    ) {
        if (frame.length < 1e-4f) return
        for (t in tStops) {
            val r = rStart + (rEnd - rStart) * t
            val center = frame.origin + frame.up * (frame.length * t)
            ellipses.add(
                projectVectorsToEllipse(
                    center = center,
                    uVec = frame.right * r,
                    vVec = frame.forward * r,
                    isCrossContour = true,
                    group = group,
                    cam = cam
                )
            )
        }

        // Analytical N · L = 0 terminator along tapered cylinder
        val axis = frame.up
        val lPerp = lightDir - axis * lightDir.dot(axis)
        if (lPerp.lengthSquared() < 1e-5f) return

        val uAxis = lPerp.normalized()
        val vAxis = axis.cross(uAxis).normalized()
        val slope = (rStart - rEnd) / frame.length
        val uDotL = uAxis.dot(lightDir)
        if (abs(uDotL) < 1e-5f) return

        val cosTheta = (-(axis.dot(lightDir) * slope) / uDotL).coerceIn(-1f, 1f)
        val theta = acos(cosTheta)
        val candidates = floatArrayOf(theta, -theta)

        for (ang in candidates) {
            val c = cos(ang)
            val s = sin(ang)
            val radial = uAxis * c + vAxis * s
            val normal = (radial + axis * slope).normalized()

            val midPt = frame.origin + axis * (frame.length * 0.5f) + radial * ((rStart + rEnd) * 0.5f)
            val viewDir = (cam.eye - midPt).normalized()
            if (normal.dot(viewDir) <= 0f) continue

            val pts = ArrayList<Vec2>(5)
            for (step in 0..4) {
                val t = step * 0.25f
                val r = rStart + (rEnd - rStart) * t
                val p3 = frame.origin + axis * (frame.length * t) + radial * r
                pts.add(cam.project(p3).normalized2D)
            }
            terminators.add(ProjectedTerminatorPath(pts, group))
        }
    }

    private fun emitSphereTerminator(
        center: Vec3,
        radius: Float,
        lightDir: Vec3,
        cam: OrbitCamera,
        group: FormGroup,
        terminators: MutableList<ProjectedTerminatorPath>
    ) {
        val (u, v) = orthonormalBasisPerpTo(lightDir)
        val steps = 24
        val currentArc = ArrayList<Vec2>(steps)

        for (i in 0..steps) {
            val ang = (2.0 * PI * i / steps).toFloat()
            val n = (u * cos(ang) + v * sin(ang)).normalized()
            val p3 = center + n * radius
            val viewDir = (cam.eye - p3).normalized()
            if (n.dot(viewDir) > -0.05f) {
                currentArc.add(cam.project(p3).normalized2D)
            } else if (currentArc.size >= 2) {
                terminators.add(ProjectedTerminatorPath(currentArc.toList(), group))
                currentArc.clear()
            } else {
                currentArc.clear()
            }
        }
        if (currentArc.size >= 2) {
            terminators.add(ProjectedTerminatorPath(currentArc, group))
        }
    }

    private fun emitEllipsoidTerminator(
        center: Vec3,
        right: Vec3,
        up: Vec3,
        forward: Vec3,
        rx: Float,
        ry: Float,
        rz: Float,
        lightDir: Vec3,
        cam: OrbitCamera,
        group: FormGroup,
        terminators: MutableList<ProjectedTerminatorPath>
    ) {
        val lScaled = Vec3(
            lightDir.dot(right) / rx,
            lightDir.dot(up) / ry,
            lightDir.dot(forward) / rz
        ).normalized()
        if (lScaled.lengthSquared() < 1e-6f) return

        val (u, v) = orthonormalBasisPerpTo(lScaled)
        val steps = 24
        val currentArc = ArrayList<Vec2>(steps)

        for (i in 0..steps) {
            val ang = (2.0 * PI * i / steps).toFloat()
            val unitPt = u * cos(ang) + v * sin(ang)
            val p3 = center + right * (unitPt.x * rx) + up * (unitPt.y * ry) + forward * (unitPt.z * rz)
            val normal = (right * (unitPt.x / rx) + up * (unitPt.y / ry) + forward * (unitPt.z / rz)).normalized()
            val viewDir = (cam.eye - p3).normalized()
            if (normal.dot(viewDir) > -0.05f) {
                currentArc.add(cam.project(p3).normalized2D)
            } else if (currentArc.size >= 2) {
                terminators.add(ProjectedTerminatorPath(currentArc.toList(), group))
                currentArc.clear()
            } else {
                currentArc.clear()
            }
        }
        if (currentArc.size >= 2) {
            terminators.add(ProjectedTerminatorPath(currentArc, group))
        }
    }

    /**
     * Analytically projects a 3D ellipse parameterized by P(t) = [center] + [uVec]*cos(t) + [vVec]*sin(t)
     * into a screen-space [ProjectedEllipse] with exact principal axes and horizon-alignment detection.
     */
    internal fun projectVectorsToEllipse(
        center: Vec3,
        uVec: Vec3,
        vVec: Vec3,
        isCrossContour: Boolean,
        group: FormGroup,
        cam: OrbitCamera
    ): ProjectedEllipse {
        val c2 = cam.project(center).normalized2D
        val a = cam.project(center + uVec).normalized2D - c2
        val b = cam.project(center + vVec).normalized2D - c2

        val aa = a.lengthSquared()
        val bb = b.lengthSquared()
        val ab = a.dot(b)

        val sum = aa + bb
        val diff = aa - bb
        val cross2 = 2f * ab
        val disc = sqrt(diff * diff + cross2 * cross2)

        val rMaxSq = max(0f, 0.5f * (sum + disc))
        val rMinSq = max(0f, 0.5f * (sum - disc))
        val radiusX = sqrt(rMaxSq)
        val radiusY = sqrt(rMinSq)

        val t0 = 0.5f * atan2(cross2, diff)
        val major = a * cos(t0) + b * sin(t0)
        val rotationDeg = if (major.lengthSquared() > 1e-10f) atan2(major.y, major.x) * RAD_TO_DEG else 0f

        val isHorizonAligned = isCrossContour && radiusX > 1e-5f && (radiusY <= radiusX * 0.08f)

        return ProjectedEllipse(
            center = c2,
            radiusX = radiusX,
            radiusY = radiusY,
            rotationDeg = rotationDeg,
            isCrossContour = isCrossContour,
            isHorizonAligned = isHorizonAligned,
            group = group
        )
    }

    private fun orthonormalBasisPerpTo(normal: Vec3): Pair<Vec3, Vec3> {
        val n = normal.normalizedOr(Vec3.UP)
        val ref = if (kotlin.math.abs(n.y) < 0.9f) Vec3.UP else Vec3.RIGHT
        val u = ref.cross(n).normalized()
        val v = n.cross(u).normalized()
        return u to v
    }

    private fun landmarkLabel(id: LandmarkId): String = when (id) {
        LandmarkId.PIT_OF_NECK -> "Pit of Neck"
        LandmarkId.C7 -> "C7"
        LandmarkId.ACROMION_L -> "Acromion L"
        LandmarkId.ACROMION_R -> "Acromion R"
        LandmarkId.TENTH_RIB_L -> "10th Rib L"
        LandmarkId.TENTH_RIB_R -> "10th Rib R"
        LandmarkId.ASIS_L -> "ASIS L"
        LandmarkId.ASIS_R -> "ASIS R"
        LandmarkId.TROCHANTER_L -> "Trochanter L"
        LandmarkId.TROCHANTER_R -> "Trochanter R"
        LandmarkId.PATELLA_L -> "Patella L"
        LandmarkId.PATELLA_R -> "Patella R"
        LandmarkId.MALLEOLUS_MEDIAL_L -> "Med. Malleolus L"
        LandmarkId.MALLEOLUS_LATERAL_L -> "Lat. Malleolus L"
        LandmarkId.MALLEOLUS_MEDIAL_R -> "Med. Malleolus R"
        LandmarkId.MALLEOLUS_LATERAL_R -> "Lat. Malleolus R"
        LandmarkId.SACRUM -> "Sacrum"
    }
}
