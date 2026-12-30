package com.inventionstudio.rig3d

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Michael Hampton constructive form families:
 * - [BOX]: flat constructive planes (with independent top/bottom taper -> Hampton Wedges, pelvis blocks, props)
 * - [CYLINDER]: round tubular volumes (with independent top/bottom taper -> tapered limbs/frustums, or Cones at taper -> 0)
 * - [EGG]: organic ovoid volumes (cranium, ribcage, shoulder/hip spheres)
 * - [NONE]: pure articulated joint without a surrounding volume
 */
@Serializable
enum class HamptonVolumeType {
    BOX,
    CYLINDER,
    EGG,
    NONE
}

@Serializable
data class CustomFormNode(
    val id: String,
    val name: String = id,
    val parentId: String? = null,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val offsetZ: Float = 0f,
    val rotXDeg: Float = 0f,
    val rotYDeg: Float = 0f,
    val rotZDeg: Float = 0f,
    val shape: HamptonVolumeType = HamptonVolumeType.CYLINDER,
    val width: Float = 0.6f,
    val length: Float = 1.1f,
    val depth: Float = 0.6f,
    val topTaper: Float = 0.9f,
    val bottomTaper: Float = 0.9f,
    val pivotX: Float = 0f,
    val pivotY: Float = 0f,
    val pivotZ: Float = 0f,
    val shapeOffsetX: Float = 0f,
    val shapeOffsetY: Float = 0f,
    val shapeOffsetZ: Float = 0f,
    val shapeRotXDeg: Float = 0f,
    val shapeRotYDeg: Float = 0f,
    val shapeRotZDeg: Float = 0f,
    val mirrorOf: String? = null,
    val visible: Boolean = true,
    val locked: Boolean = false
) {
    fun coerced(): CustomFormNode = copy(
        width = width.coerceIn(0.06f, 4.0f),
        length = length.coerceIn(0.06f, 5.0f),
        depth = depth.coerceIn(0.06f, 4.0f),
        topTaper = topTaper.coerceIn(0.02f, 2.2f),
        bottomTaper = bottomTaper.coerceIn(0.02f, 2.2f),
        pivotX = pivotX.coerceIn(-2.0f, 2.0f),
        pivotY = pivotY.coerceIn(-2.0f, 2.0f),
        pivotZ = pivotZ.coerceIn(-2.0f, 2.0f),
        shapeOffsetX = shapeOffsetX.coerceIn(-5.0f, 5.0f),
        shapeOffsetY = shapeOffsetY.coerceIn(-5.0f, 5.0f),
        shapeOffsetZ = shapeOffsetZ.coerceIn(-5.0f, 5.0f),
        shapeRotXDeg = shapeRotXDeg.coerceIn(-180f, 180f),
        shapeRotYDeg = shapeRotYDeg.coerceIn(-180f, 180f),
        shapeRotZDeg = shapeRotZDeg.coerceIn(-180f, 180f),
    )

    /**
     * Local offset of the volume's geometric center relative to its joint rotation pivot `(0, 0, 0)`.
     * Combines normalized hinge presets (`pivotX/Y/Z`) with free 3D form translation (`shapeOffsetX/Y/Z`).
     */
    fun meshCenterOffsetLocal(): Vec3 = Vec3(
        x = -pivotX * width + shapeOffsetX,
        y = -pivotY * length + shapeOffsetY,
        z = -pivotZ * depth + shapeOffsetZ,
    )

    fun shapeLocalQuat(): Quat = EulerAngles(shapeRotXDeg, shapeRotYDeg, shapeRotZDeg).toQuat()

    /** Transforms a point in the shape's own centered space into the joint's local space. */
    fun shapePointToJointLocal(p: Vec3): Vec3 = shapeLocalQuat().rotate(p) + meshCenterOffsetLocal()
}

@Serializable
data class CustomFormBlueprint(
    val id: String,
    val name: String,
    val category: String = "Custom",
    val nodes: List<CustomFormNode>
)

data class SolvedCustomForm3D(
    val blueprint: CustomFormBlueprint,
    val framesByNodeId: Map<String, JointWorldFrame>,
    val parentLinks: List<Pair<String, String>>
)

object CustomFormKinematics {

    fun solve(
        blueprint: CustomFormBlueprint,
        rootPosition: Vec3 = Vec3.ZERO,
        rootRotation: EulerAngles = EulerAngles.ZERO,
        scale: Float = 1f,
        jointRotOverrides: Map<String, EulerAngles> = emptyMap()
    ): SolvedCustomForm3D {
        val safeScale = scale.coerceIn(0.15f, 5f)
        val rootQuat = rootRotation.toQuat()
        val frames = LinkedHashMap<String, JointWorldFrame>(blueprint.nodes.size)
        val quats = HashMap<String, Quat>(blueprint.nodes.size)
        val links = ArrayList<Pair<String, String>>(blueprint.nodes.size)

        for (rawNode in blueprint.nodes) {
            val node = rawNode.coerced()
            val extraRot = jointRotOverrides[node.id] ?: EulerAngles.ZERO
            val localEuler = EulerAngles(
                pitchDeg = node.rotXDeg + extraRot.pitchDeg,
                yawDeg = node.rotYDeg + extraRot.yawDeg,
                rollDeg = node.rotZDeg + extraRot.rollDeg
            )
            val localQuat = localEuler.toQuat()
            val pFrame = node.parentId?.let { frames[it] }
            val pQuat = node.parentId?.let { quats[it] }

            val worldQuat: Quat
            val worldPos: Vec3
            if (pFrame == null || pQuat == null) {
                worldQuat = (rootQuat * localQuat).normalized()
                val off = rootQuat.rotate(Vec3(node.offsetX, node.offsetY, node.offsetZ)) * safeScale
                worldPos = rootPosition + off
            } else {
                worldQuat = (pQuat * localQuat).normalized()
                val off = worldQuat.rotate(Vec3(node.offsetX, node.offsetY, node.offsetZ)) * safeScale
                worldPos = pFrame.position + off
                links.add(node.parentId to node.id)
            }

            quats[node.id] = worldQuat
            frames[node.id] = JointWorldFrame(
                id = node.id,
                position = worldPos,
                right = worldQuat.rotate(Vec3.RIGHT).normalized(),
                up = worldQuat.rotate(Vec3.UP).normalized(),
                forward = worldQuat.rotate(Vec3.FORWARD).normalized(),
                scale = safeScale
            )
        }

        return SolvedCustomForm3D(
            blueprint = blueprint,
            framesByNodeId = frames,
            parentLinks = links
        )
    }

    /**
     * Generates 3D world-space wireframe polylines for a single tapered Hampton constructive part.
     * Supports [HamptonVolumeType.BOX] (incl. Wedges), [HamptonVolumeType.CYLINDER] (incl. Frustums & Cones),
     * and [HamptonVolumeType.EGG] (tapered organic ovoids).
     */
    fun buildPartWireframePolylines(
        node: CustomFormNode,
        frame: JointWorldFrame,
        radialSegments: Int = 18
    ): List<List<Vec3>> {
        val n = node.coerced()
        if (n.shape == HamptonVolumeType.NONE) return emptyList()
        val hx = n.width * 0.5f
        val hy = n.length * 0.5f
        val hz = n.depth * 0.5f
        val tt = n.topTaper
        val bt = n.bottomTaper

        fun w(x: Float, y: Float, z: Float): Vec3 =
            frame.localPointToWorld(n.shapePointToJointLocal(Vec3(x, y, z)))

        return when (n.shape) {
            HamptonVolumeType.BOX -> {
                val b0 = w(-hx * bt, -hy, -hz * bt)
                val b1 = w(hx * bt, -hy, -hz * bt)
                val b2 = w(hx * bt, -hy, hz * bt)
                val b3 = w(-hx * bt, -hy, hz * bt)
                val t0 = w(-hx * tt, hy, -hz * tt)
                val t1 = w(hx * tt, hy, -hz * tt)
                val t2 = w(hx * tt, hy, hz * tt)
                val t3 = w(-hx * tt, hy, hz * tt)
                listOf(
                    listOf(b0, b1, b2, b3, b0),
                    listOf(t0, t1, t2, t3, t0),
                    listOf(b0, t0),
                    listOf(b1, t1),
                    listOf(b2, t2),
                    listOf(b3, t3),
                )
            }

            HamptonVolumeType.CYLINDER -> {
                val segs = radialSegments.coerceAtLeast(8)
                val mt = (tt + bt) * 0.5f
                val bot = ArrayList<Vec3>(segs + 1)
                val mid = ArrayList<Vec3>(segs + 1)
                val top = ArrayList<Vec3>(segs + 1)
                for (i in 0..segs) {
                    val a = (i.toFloat() / segs) * (2.0 * PI).toFloat()
                    val ca = cos(a)
                    val sa = sin(a)
                    bot.add(w(ca * hx * bt, -hy, sa * hz * bt))
                    mid.add(w(ca * hx * mt, 0f, sa * hz * mt))
                    top.add(w(ca * hx * tt, hy, sa * hz * tt))
                }
                val out = ArrayList<List<Vec3>>(8)
                out.add(bot)
                out.add(mid)
                out.add(top)
                for (k in 0 until 4) {
                    val idx = (k * segs) / 4
                    out.add(listOf(bot[idx], top[idx]))
                }
                out
            }

            HamptonVolumeType.EGG -> {
                val segs = radialSegments.coerceAtLeast(10)
                val out = ArrayList<List<Vec3>>(6)
                for (lat in floatArrayOf(-0.55f, 0f, 0.55f)) {
                    val taper = if (lat >= 0f) (1f + (tt - 1f) * lat) else (1f + (bt - 1f) * (-lat))
                    val rScale = sqrt((1f - lat * lat).coerceAtLeast(0.04f)) * taper
                    val ring = ArrayList<Vec3>(segs + 1)
                    for (i in 0..segs) {
                        val a = (i.toFloat() / segs) * (2.0 * PI).toFloat()
                        ring.add(w(cos(a) * hx * rScale, lat * hy, sin(a) * hz * rScale))
                    }
                    out.add(ring)
                }
                for (phi in floatArrayOf(0f, (PI * 0.5).toFloat())) {
                    val meridian = ArrayList<Vec3>(segs + 1)
                    for (i in 0..segs) {
                        val th = (i.toFloat() / segs) * (2.0 * PI).toFloat()
                        val yFrac = sin(th)
                        val taper = if (yFrac >= 0f) (1f + (tt - 1f) * yFrac) else (1f + (bt - 1f) * (-yFrac))
                        val r = cos(th) * taper
                        meridian.add(w(cos(phi) * r * hx, yFrac * hy, sin(phi) * r * hz))
                    }
                    out.add(meridian)
                }
                out
            }

            HamptonVolumeType.NONE -> emptyList()
        }
    }
}

object CustomFormPresets {

    val PerspectiveBox = CustomFormBlueprint(
        id = "form_box",
        name = "Perspective Box / Wedge",
        category = "Forms",
        nodes = listOf(
            CustomFormNode(
                id = "Root", name = "Box", shape = HamptonVolumeType.BOX,
                width = 1.4f, length = 1.4f, depth = 1.4f, topTaper = 1.0f, bottomTaper = 1.0f
            )
        )
    )

    val TaperedCylinder = CustomFormBlueprint(
        id = "form_cylinder",
        name = "Tapered Cylinder / Limb",
        category = "Forms",
        nodes = listOf(
            CustomFormNode(
                id = "Root", name = "Cylinder", shape = HamptonVolumeType.CYLINDER,
                width = 0.9f, length = 2.0f, depth = 0.9f, topTaper = 1.0f, bottomTaper = 0.65f
            )
        )
    )

    val HamptonEgg = CustomFormBlueprint(
        id = "form_egg",
        name = "Hampton Egg / Cranium",
        category = "Forms",
        nodes = listOf(
            CustomFormNode(
                id = "Root", name = "Egg", shape = HamptonVolumeType.EGG,
                width = 1.2f, length = 1.6f, depth = 1.1f, topTaper = 1.05f, bottomTaper = 0.72f
            )
        )
    )

    val ThreeJointLimb = CustomFormBlueprint(
        id = "form_chain3",
        name = "3-Joint Articulated Limb",
        category = "Forms",
        nodes = listOf(
            CustomFormNode(id = "Base", name = "Base", parentId = null, shape = HamptonVolumeType.EGG, width = 0.65f, length = 0.65f, depth = 0.65f, topTaper = 1f, bottomTaper = 1f),
            CustomFormNode(id = "Mid", name = "Mid", parentId = "Base", offsetX = 0.95f, offsetY = 0.45f, shape = HamptonVolumeType.CYLINDER, width = 0.48f, length = 1.25f, depth = 0.48f, topTaper = 1.05f, bottomTaper = 0.68f, rotZDeg = -22f),
            CustomFormNode(id = "Tip", name = "Tip", parentId = "Mid", offsetX = 1.05f, offsetY = -0.15f, shape = HamptonVolumeType.CYLINDER, width = 0.36f, length = 1.15f, depth = 0.36f, topTaper = 0.95f, bottomTaper = 0.25f, rotZDeg = 18f),
        )
    )

    val HamptonTorsoArms = CustomFormBlueprint(
        id = "form_torso_arms",
        name = "Torso & Tapered Arms",
        category = "Starters",
        nodes = listOf(
            CustomFormNode(id = "Ribcage", name = "Ribcage", parentId = null, offsetY = 0.8f, shape = HamptonVolumeType.EGG, width = 1.15f, length = 1.45f, depth = 0.85f, topTaper = 0.85f, bottomTaper = 0.72f),
            CustomFormNode(id = "Pelvis", name = "Pelvis", parentId = "Ribcage", offsetY = -1.4f, shape = HamptonVolumeType.BOX, width = 1.05f, length = 0.85f, depth = 0.72f, topTaper = 1.0f, bottomTaper = 0.76f),
            CustomFormNode(id = "UpperArm_L", name = "UpperArm_L", parentId = "Ribcage", offsetX = 1.1f, offsetY = 0.35f, shape = HamptonVolumeType.CYLINDER, width = 0.48f, length = 1.35f, depth = 0.48f, topTaper = 1.05f, bottomTaper = 0.62f, rotZDeg = -26f),
            CustomFormNode(id = "Forearm_L", name = "Forearm_L", parentId = "UpperArm_L", offsetX = 1.2f, offsetY = -0.3f, offsetZ = 0.12f, shape = HamptonVolumeType.CYLINDER, width = 0.36f, length = 1.2f, depth = 0.36f, topTaper = 1.0f, bottomTaper = 0.42f, rotZDeg = 18f),
            CustomFormNode(id = "UpperArm_R", name = "UpperArm_R", parentId = "Ribcage", offsetX = -1.1f, offsetY = 0.35f, shape = HamptonVolumeType.CYLINDER, width = 0.48f, length = 1.35f, depth = 0.48f, topTaper = 1.05f, bottomTaper = 0.62f, rotZDeg = 26f, mirrorOf = "UpperArm_L"),
            CustomFormNode(id = "Forearm_R", name = "Forearm_R", parentId = "UpperArm_R", offsetX = -1.2f, offsetY = -0.3f, offsetZ = 0.12f, shape = HamptonVolumeType.CYLINDER, width = 0.36f, length = 1.2f, depth = 0.36f, topTaper = 1.0f, bottomTaper = 0.42f, rotZDeg = -18f, mirrorOf = "Forearm_L"),
        )
    )

    val DragonWing = CustomFormBlueprint(
        id = "form_wing",
        name = "Symmetrical Wing",
        category = "Starters",
        nodes = listOf(
            CustomFormNode(id = "Root", name = "Root", parentId = null, shape = HamptonVolumeType.EGG, width = 0.55f, length = 0.65f, depth = 0.5f, topTaper = 1f, bottomTaper = 0.9f),
            CustomFormNode(id = "Upper_L", name = "Upper_L", parentId = "Root", offsetX = 1.0f, offsetY = 0.7f, shape = HamptonVolumeType.CYLINDER, width = 0.38f, length = 1.25f, depth = 0.34f, topTaper = 1.0f, bottomTaper = 0.65f, rotZDeg = -35f),
            CustomFormNode(id = "Tip_L", name = "Tip_L", parentId = "Upper_L", offsetX = 1.1f, offsetY = -0.25f, shape = HamptonVolumeType.BOX, width = 0.55f, length = 1.35f, depth = 0.18f, topTaper = 1.0f, bottomTaper = 0.08f, rotZDeg = -28f),
            CustomFormNode(id = "Upper_R", name = "Upper_R", parentId = "Root", offsetX = -1.0f, offsetY = 0.7f, shape = HamptonVolumeType.CYLINDER, width = 0.38f, length = 1.25f, depth = 0.34f, topTaper = 1.0f, bottomTaper = 0.65f, rotZDeg = 35f, mirrorOf = "Upper_L"),
            CustomFormNode(id = "Tip_R", name = "Tip_R", parentId = "Upper_R", offsetX = -1.1f, offsetY = -0.25f, shape = HamptonVolumeType.BOX, width = 0.55f, length = 1.35f, depth = 0.18f, topTaper = 1.0f, bottomTaper = 0.08f, rotZDeg = 28f, mirrorOf = "Tip_L"),
        )
    )

    val BlankRoot = CustomFormBlueprint(
        id = "form_blank",
        name = "Blank Root Joint",
        category = "Starters",
        nodes = listOf(
            CustomFormNode(id = "Root", name = "Root", parentId = null, shape = HamptonVolumeType.EGG, width = 0.75f, length = 0.75f, depth = 0.75f, topTaper = 1f, bottomTaper = 1f)
        )
    )

    val builtInForms: List<CustomFormBlueprint> = listOf(
        PerspectiveBox,
        TaperedCylinder,
        HamptonEgg,
        ThreeJointLimb,
        HamptonTorsoArms,
        DragonWing,
    )

    val starters: List<CustomFormBlueprint> = listOf(
        BlankRoot,
        ThreeJointLimb,
        HamptonTorsoArms,
        DragonWing,
    )
}
