package com.inventionstudio.compose

import com.inventionstudio.canvas.VectorStroke
import com.inventionstudio.rig3d.CameraSpec
import com.inventionstudio.rig3d.CharacterBlueprint
import com.inventionstudio.rig3d.CharacterPresets
import com.inventionstudio.rig3d.CustomFormBlueprint
import com.inventionstudio.rig3d.DEG_TO_RAD
import com.inventionstudio.rig3d.EulerAngles
import com.inventionstudio.rig3d.JointId
import com.inventionstudio.rig3d.PoseRig3D
import com.inventionstudio.rig3d.Vec3
import kotlinx.serialization.Serializable
import kotlin.math.cos
import kotlin.math.sin

/**
 * Per-layer 2D transform around canvas pivot (canvasWidth/2, canvasHeight/2).
 */
@Serializable
data class LayerTransform(
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val scale: Float = 1f,
    val rotationDeg: Float = 0f,
) {
    val isIdentity: Boolean
        get() = offsetX == 0f && offsetY == 0f && scale == 1f && rotationDeg == 0f

    fun localToCanvas(x: Float, y: Float, pivotX: Float, pivotY: Float): Pair<Float, Float> {
        val dx = (x - pivotX) * scale
        val dy = (y - pivotY) * scale
        val rad = rotationDeg * DEG_TO_RAD
        val c = cos(rad)
        val s = sin(rad)
        val rx = dx * c - dy * s
        val ry = dx * s + dy * c
        return (rx + pivotX + offsetX) to (ry + pivotY + offsetY)
    }

    fun canvasToLocal(x: Float, y: Float, pivotX: Float, pivotY: Float): Pair<Float, Float> {
        val dx = x - pivotX - offsetX
        val dy = y - pivotY - offsetY
        val rad = -rotationDeg * DEG_TO_RAD
        val c = cos(rad)
        val s = sin(rad)
        val rx = dx * c - dy * s
        val ry = dx * s + dy * c
        val invScale = if (scale > 1e-4f) 1f / scale else 1f
        return (rx * invScale + pivotX) to (ry * invScale + pivotY)
    }
}

fun VectorStroke.transformedBy(transform: LayerTransform, pivotX: Float, pivotY: Float): VectorStroke {
    if (transform.isIdentity) return this
    val n = pointCount
    val outXs = FloatArray(n)
    val outYs = FloatArray(n)
    for (i in 0 until n) {
        val (cx, cy) = transform.localToCanvas(xs[i], ys[i], pivotX, pivotY)
        outXs[i] = cx
        outYs[i] = cy
    }
    return copy(xs = outXs, ys = outYs)
}

/**
 * A single flat 2D stroke stored in a Fusion 360 Sketch Plane's local `(u, v)` coordinate space (z = 0).
 * When viewed head-on (double-click flat edit) it renders flat 1:1; when the 3D scene or parent joint
 * rotates, every `(u, v)` projects through the joint's live 3D frame and naturally perspective-warps.
 */
@Serializable
data class PlaneStrokeUV(
    val id: String,
    val us: FloatArray,
    val vs: FloatArray,
    val pressures: FloatArray,
    val colorArgb: Long = 0xFFC05621L,
    val baseWidthPx: Float = 4.2f,
) {
    val pointCount: Int get() = minOf(us.size, vs.size, pressures.size)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PlaneStrokeUV) return false
        return id == other.id &&
            colorArgb == other.colorArgb &&
            baseWidthPx == other.baseWidthPx &&
            us.contentEquals(other.us) &&
            vs.contentEquals(other.vs) &&
            pressures.contentEquals(other.pressures)
    }

    override fun hashCode(): Int {
        var r = id.hashCode()
        r = 31 * r + us.contentHashCode()
        r = 31 * r + vs.contentHashCode()
        r = 31 * r + pressures.contentHashCode()
        return r
    }
}

/**
 * Studio v2.8 Hierarchy:
 * - [Character3DLayerItem]: 25-joint Hampton character owning [ChildSketchPlaneItem]s anchored to its joints.
 * - [CustomFormLayerItem]: Hampton tapered Box/Cylinder/Egg custom jointed asset owning [ChildSketchPlaneItem]s.
 * - [ChildSketchPlaneItem]: Fusion 360 flat 3D sketch plane anchored to a specific joint on its parent asset,
 *   with custom relative offset, 3D orientation, and scale.
 * - [SketchLayerItem]: Standalone flat screen-space 2D sketch layer.
 */
@Serializable
sealed interface StudioLayerItem {
    val id: String
    val name: String
    val visible: Boolean
    val locked: Boolean
    val opacity: Float
}

@Serializable
data class ChildSketchPlaneItem(
    override val id: String,
    override val name: String,
    override val visible: Boolean = true,
    override val locked: Boolean = false,
    override val opacity: Float = 0.95f,
    val parentAssetId: String,
    val anchorJointId: String = JointId.CRANIUM.name,
    val relPos: Vec3 = Vec3(0f, 0f, 0.44f),
    val relRot: EulerAngles = EulerAngles.ZERO,
    val relScale: Float = 1.0f,
    val planeStrokes: List<PlaneStrokeUV> = emptyList(),
) : StudioLayerItem

@Serializable
data class SketchLayerItem(
    override val id: String,
    override val name: String,
    override val visible: Boolean = true,
    override val locked: Boolean = false,
    override val opacity: Float = 1.0f,
    val strokes: List<VectorStroke> = emptyList(),
    val transform: LayerTransform = LayerTransform(),
) : StudioLayerItem

@Serializable
data class Character3DLayerItem(
    override val id: String,
    override val name: String,
    override val visible: Boolean = true,
    override val locked: Boolean = false,
    override val opacity: Float = 0.78f,
    val blueprintId: String = CharacterPresets.Natural75.id,
    val pose: PoseRig3D = frontFacingNeutralPose(CharacterPresets.Natural75),
    val lockedJoints: Set<JointId> = emptySet(),
    val showBaseForms: Boolean = true,
    val scale: Float = 1.0f,
    val expanded: Boolean = true,
    val children: List<ChildSketchPlaneItem> = emptyList(),
) : StudioLayerItem

@Serializable
data class CustomFormLayerItem(
    override val id: String,
    override val name: String,
    override val visible: Boolean = true,
    override val locked: Boolean = false,
    override val opacity: Float = 0.88f,
    val blueprint: CustomFormBlueprint,
    val rootPosition: Vec3 = Vec3(2.2f, 2.2f, 0f),
    val rootRotation: EulerAngles = EulerAngles.ZERO,
    val scale: Float = 1.0f,
    val jointRotOverrides: Map<String, EulerAngles> = emptyMap(),
    val expanded: Boolean = true,
    val children: List<ChildSketchPlaneItem> = emptyList(),
) : StudioLayerItem

fun defaultSceneCamera(targetY: Float = 3.65f): CameraSpec = CameraSpec(
    yawDeg = 22f,
    pitchDeg = 10f,
    distance = 11.2f,
    fovDeg = 38f,
    targetY = targetY,
    horizonNormalizedY = 0.5f,
    targetX = 0f,
    targetZ = 0f,
    rollDeg = 0f,
)

fun frontFacingNeutralPose(blueprint: CharacterBlueprint): PoseRig3D {
    val neutral = PoseRig3D.neutral(blueprint)
    return neutral.copy(camera = defaultSceneCamera(blueprint.dimensions.headHeightUnits * 0.5f))
}

object LayerTreeOps {

    fun defaultTree(blueprint: CharacterBlueprint = CharacterPresets.Natural75): List<StudioLayerItem> = listOf(
        Character3DLayerItem(
            id = "char_1",
            name = "Character 1",
            visible = true,
            opacity = 0.80f,
            blueprintId = blueprint.id,
            pose = frontFacingNeutralPose(blueprint),
            showBaseForms = true,
            expanded = true,
            children = listOf(
                ChildSketchPlaneItem(
                    id = "csketch_1",
                    name = "Face Plane",
                    visible = true,
                    opacity = 0.96f,
                    parentAssetId = "char_1",
                    anchorJointId = JointId.CRANIUM.name,
                    relPos = Vec3(0f, 0f, 0.44f),
                ),
            ),
        ),
        SketchLayerItem(
            id = "sketch_1",
            name = "2D Sketch 1",
            visible = true,
            opacity = 1f,
            strokes = emptyList(),
        ),
    )

    fun findById(root: List<StudioLayerItem>, id: String?): StudioLayerItem? {
        if (id == null) return null
        for (item in root) {
            if (item.id == id) return item
            when (item) {
                is Character3DLayerItem -> item.children.firstOrNull { it.id == id }?.let { return it }
                is CustomFormLayerItem -> item.children.firstOrNull { it.id == id }?.let { return it }
                else -> Unit
            }
        }
        return null
    }

    fun findParentAsset(root: List<StudioLayerItem>, itemId: String?): StudioLayerItem? {
        if (itemId == null) return null
        for (item in root) {
            when (item) {
                is Character3DLayerItem -> {
                    if (item.id == itemId || item.children.any { it.id == itemId }) return item
                }
                is CustomFormLayerItem -> {
                    if (item.id == itemId || item.children.any { it.id == itemId }) return item
                }
                else -> Unit
            }
        }
        return null
    }

    fun updateById(
        root: List<StudioLayerItem>,
        id: String,
        transform: (StudioLayerItem) -> StudioLayerItem,
    ): List<StudioLayerItem> = root.map { item ->
        when {
            item.id == id -> transform(item)
            item is Character3DLayerItem -> item.copy(
                children = item.children.map { c ->
                    if (c.id == id) (transform(c) as? ChildSketchPlaneItem ?: c) else c
                },
            )
            item is CustomFormLayerItem -> item.copy(
                children = item.children.map { c ->
                    if (c.id == id) (transform(c) as? ChildSketchPlaneItem ?: c) else c
                },
            )
            else -> item
        }
    }

    fun addChildSketch(
        root: List<StudioLayerItem>,
        parentAssetId: String,
        child: ChildSketchPlaneItem,
    ): List<StudioLayerItem> = root.map { item ->
        when {
            item is Character3DLayerItem && item.id == parentAssetId ->
                item.copy(expanded = true, children = item.children + child)
            item is CustomFormLayerItem && item.id == parentAssetId ->
                item.copy(expanded = true, children = item.children + child)
            else -> item
        }
    }

    fun moveItem(root: List<StudioLayerItem>, itemId: String, towardTopRenderOrder: Boolean): List<StudioLayerItem> {
        val rootIdx = root.indexOfFirst { it.id == itemId }
        if (rootIdx >= 0) {
            val targetIdx = if (towardTopRenderOrder) rootIdx + 1 else rootIdx - 1
            if (targetIdx !in root.indices) return root
            val m = root.toMutableList()
            m.add(targetIdx, m.removeAt(rootIdx))
            return m.toList()
        }
        return root.map { item ->
            when (item) {
                is Character3DLayerItem -> {
                    val idx = item.children.indexOfFirst { it.id == itemId }
                    val target = if (towardTopRenderOrder) idx + 1 else idx - 1
                    if (idx >= 0 && target in item.children.indices) {
                        val m = item.children.toMutableList()
                        m.add(target, m.removeAt(idx))
                        item.copy(children = m.toList())
                    } else item
                }
                is CustomFormLayerItem -> {
                    val idx = item.children.indexOfFirst { it.id == itemId }
                    val target = if (towardTopRenderOrder) idx + 1 else idx - 1
                    if (idx >= 0 && target in item.children.indices) {
                        val m = item.children.toMutableList()
                        m.add(target, m.removeAt(idx))
                        item.copy(children = m.toList())
                    } else item
                }
                else -> item
            }
        }
    }

    fun deleteById(root: List<StudioLayerItem>, itemId: String): List<StudioLayerItem> {
        val rootRemoved = root.filterNot { it.id == itemId }
        if (rootRemoved.size != root.size) return rootRemoved.ifEmpty { root }
        return root.map { item ->
            when (item) {
                is Character3DLayerItem -> item.copy(children = item.children.filterNot { it.id == itemId })
                is CustomFormLayerItem -> item.copy(children = item.children.filterNot { it.id == itemId })
                else -> item
            }
        }
    }
}
