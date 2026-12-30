package com.inventionstudio.compose

import com.inventionstudio.canvas.VectorStroke
import com.inventionstudio.rig3d.CameraSpec
import com.inventionstudio.rig3d.CharacterBlueprint
import com.inventionstudio.rig3d.CharacterPresets
import com.inventionstudio.rig3d.DEG_TO_RAD
import com.inventionstudio.rig3d.PoseRig3D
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
 * ibisPaint-style hierarchical layer tree where:
 * - A [LayerFolderItem] groups related layers (e.g., a Sketch layer + a 3D Character layer,
 *   plus any additional drawing or character layers) and can be hidden/reordered as a unit.
 * - Each [Character3DLayerItem] owns its own [blueprintId] (character proportions) and [PoseRig3D].
 * - Each [SketchLayerItem] owns its own hand-drawn [VectorStroke]s and visibility/opacity.
 *
 * Ordering convention (matches bottom-to-top compositing):
 * Index 0 is rendered FIRST (bottom); `lastIndex` is rendered LAST (top).
 * In the ibisPaint-style UI drawer, lists are displayed reversed (topmost rendered layer at top).
 */
@Serializable
sealed interface StudioLayerItem {
    val id: String
    val name: String
    val visible: Boolean
    val opacity: Float
}

@Serializable
data class SketchLayerItem(
    override val id: String,
    override val name: String,
    override val visible: Boolean = true,
    override val opacity: Float = 1.0f,
    val strokes: List<VectorStroke> = emptyList(),
    val transform: LayerTransform = LayerTransform(),
) : StudioLayerItem

@Serializable
data class Character3DLayerItem(
    override val id: String,
    override val name: String,
    override val visible: Boolean = true,
    override val opacity: Float = 0.72f,
    val blueprintId: String = CharacterPresets.Natural75.id,
    val pose: PoseRig3D = frontFacingNeutralPose(CharacterPresets.Natural75),
    val showBaseForms: Boolean = true,
    val scale: Float = 1.0f,
) : StudioLayerItem

@Serializable
data class LayerFolderItem(
    override val id: String,
    override val name: String,
    override val visible: Boolean = true,
    override val opacity: Float = 1.0f,
    val expanded: Boolean = true,
    val savedCamera: CameraSpec = defaultFolderCamera(CharacterPresets.Natural75),
    val children: List<StudioLayerItem> = emptyList(),
) : StudioLayerItem

fun defaultFolderCamera(blueprint: CharacterBlueprint): CameraSpec = CameraSpec(
    yawDeg = 0f,
    pitchDeg = 0f,
    distance = 11.2f,
    fovDeg = 38f,
    targetY = blueprint.dimensions.headHeightUnits * 0.5f,
    horizonNormalizedY = 0.5f,
)

fun frontFacingNeutralPose(blueprint: CharacterBlueprint): PoseRig3D {
    val neutral = PoseRig3D.neutral(blueprint)
    return neutral.copy(camera = defaultFolderCamera(blueprint))
}

data class ResolvedRenderLayer(
    val item: StudioLayerItem,
    val parentFolderId: String?,
    val effectiveOpacity: Float,
)

object LayerTreeOps {

    fun defaultTree(blueprint: CharacterBlueprint = CharacterPresets.Natural75): List<StudioLayerItem> = listOf(
        LayerFolderItem(
            id = "folder_1",
            name = "Character 1",
            visible = true,
            opacity = 1f,
            expanded = true,
            savedCamera = defaultFolderCamera(blueprint),
            children = listOf(
                Character3DLayerItem(
                    id = "char_1",
                    name = "3D ${blueprint.name}",
                    visible = true,
                    opacity = 0.72f,
                    blueprintId = blueprint.id,
                    pose = frontFacingNeutralPose(blueprint),
                    showBaseForms = true,
                ),
                SketchLayerItem(
                    id = "sketch_1",
                    name = "Sketch 1",
                    visible = true,
                    opacity = 1f,
                    strokes = emptyList(),
                ),
            ),
        ),
    )

    fun flattenVisibleForRender(root: List<StudioLayerItem>): List<ResolvedRenderLayer> {
        val out = ArrayList<ResolvedRenderLayer>(16)
        for (item in root) {
            if (!item.visible) continue
            when (item) {
                is LayerFolderItem -> {
                    for (child in item.children) {
                        if (!child.visible) continue
                        out.add(
                            ResolvedRenderLayer(
                                item = child,
                                parentFolderId = item.id,
                                effectiveOpacity = (item.opacity * child.opacity).coerceIn(0f, 1f),
                            ),
                        )
                    }
                }
                is SketchLayerItem, is Character3DLayerItem -> {
                    out.add(
                        ResolvedRenderLayer(
                            item = item,
                            parentFolderId = null,
                            effectiveOpacity = item.opacity.coerceIn(0f, 1f),
                        ),
                    )
                }
            }
        }
        return out
    }

    fun findById(root: List<StudioLayerItem>, id: String): StudioLayerItem? {
        for (item in root) {
            if (item.id == id) return item
            if (item is LayerFolderItem) {
                item.children.firstOrNull { it.id == id }?.let { return it }
            }
        }
        return null
    }

    fun findParentFolder(root: List<StudioLayerItem>, itemId: String): LayerFolderItem? {
        for (item in root) {
            if (item is LayerFolderItem) {
                if (item.id == itemId) return item
                if (item.children.any { it.id == itemId }) return item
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
            item is LayerFolderItem -> item.copy(
                children = item.children.map { child ->
                    if (child.id == id) transform(child) else child
                },
            )
            else -> item
        }
    }

    /**
     * Moves an item visually UP (higher render order = larger index in bottom-to-top list)
     * or DOWN (lower render order = smaller index) within its parent folder or root list.
     */
    fun moveItem(root: List<StudioLayerItem>, itemId: String, towardTopRenderOrder: Boolean): List<StudioLayerItem> {
        val rootIdx = root.indexOfFirst { it.id == itemId }
        if (rootIdx >= 0) {
            val targetIdx = if (towardTopRenderOrder) rootIdx + 1 else rootIdx - 1
            if (targetIdx !in root.indices) return root
            val mutable = root.toMutableList()
            val moved = mutable.removeAt(rootIdx)
            mutable.add(targetIdx, moved)
            return mutable.toList()
        }

        return root.map { item ->
            if (item is LayerFolderItem) {
                val childIdx = item.children.indexOfFirst { it.id == itemId }
                if (childIdx >= 0) {
                    val targetIdx = if (towardTopRenderOrder) childIdx + 1 else childIdx - 1
                    if (targetIdx in item.children.indices) {
                        val mutable = item.children.toMutableList()
                        val moved = mutable.removeAt(childIdx)
                        mutable.add(targetIdx, moved)
                        item.copy(children = mutable.toList())
                    } else {
                        item
                    }
                } else {
                    item
                }
            } else {
                item
            }
        }
    }

    fun addChildToFolderOrRoot(
        root: List<StudioLayerItem>,
        folderId: String?,
        child: StudioLayerItem,
    ): List<StudioLayerItem> {
        if (folderId != null && root.any { it is LayerFolderItem && it.id == folderId }) {
            return root.map { item ->
                if (item is LayerFolderItem && item.id == folderId) {
                    item.copy(expanded = true, children = item.children + child)
                } else {
                    item
                }
            }
        }
        return root + child
    }

    fun deleteById(root: List<StudioLayerItem>, itemId: String): List<StudioLayerItem> {
        val rootRemoved = root.filterNot { it.id == itemId }
        if (rootRemoved.size != root.size) {
            return rootRemoved.ifEmpty { root }
        }
        return root.map { item ->
            if (item is LayerFolderItem) {
                item.copy(children = item.children.filterNot { it.id == itemId })
            } else {
                item
            }
        }
    }

    fun allLeaves(root: List<StudioLayerItem>): List<StudioLayerItem> {
        val out = ArrayList<StudioLayerItem>()
        for (item in root) {
            when (item) {
                is LayerFolderItem -> out.addAll(item.children)
                else -> out.add(item)
            }
        }
        return out
    }
}
