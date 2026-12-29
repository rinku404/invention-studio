package com.inventionstudio.canvas

import com.inventionstudio.geometry.HamptonRole
import kotlinx.serialization.Serializable

@Serializable
enum class LayerKind {
    WIREFRAME_3D,
    BASE_FORMS_3D,
    HAND_DRAWN,
}

@Serializable
data class DrawingLayer(
    val id: String,
    val name: String,
    val kind: LayerKind,
    val role: HamptonRole,
    val visible: Boolean = true,
    val opacity: Float = 1.0f,
    val sendToAi: Boolean = true,
    val locked: Boolean = false,
    val strokes: List<VectorStroke> = emptyList(),
)

/**
 * Factory presets for Michael Hampton's layered figure, anatomy, and head studies.
 */
object LayerTemplates {

    fun fullFigureHamptonStack(): List<DrawingLayer> = listOf(
        DrawingLayer(
            id = "wireframe_3d",
            name = "3D Wireframe Rig",
            kind = LayerKind.WIREFRAME_3D,
            role = HamptonRole.GESTURE,
            visible = false,
            opacity = 0.35f,
            sendToAi = false,
            locked = true,
        ),
        DrawingLayer(
            id = "base_forms_3d",
            name = "3D Robo-Mannequin",
            kind = LayerKind.BASE_FORMS_3D,
            role = HamptonRole.SIMPLE_FORMS,
            visible = true,
            opacity = 0.35f,
            sendToAi = false,
            locked = true,
        ),
        DrawingLayer(
            id = "gesture",
            name = "1. Gesture",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.GESTURE,
            visible = true,
            opacity = 0.85f,
            sendToAi = true,
        ),
        DrawingLayer(
            id = "landmarks",
            name = "2. Landmarks",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.LANDMARKS,
            visible = true,
            opacity = 0.90f,
            sendToAi = true,
        ),
        DrawingLayer(
            id = "simple_forms",
            name = "3. Simple Forms",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.SIMPLE_FORMS,
            visible = true,
            opacity = 0.90f,
            sendToAi = true,
        ),
        DrawingLayer(
            id = "anatomy_shape",
            name = "4. Anatomy Shape",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.ANATOMY_SHAPE,
            visible = true,
            opacity = 0.95f,
            sendToAi = true,
        ),
        DrawingLayer(
            id = "anatomy_volume",
            name = "5. Anatomy Volume",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.ANATOMY_VOLUME,
            visible = true,
            opacity = 0.95f,
            sendToAi = true,
        ),
        DrawingLayer(
            id = "organic_contour",
            name = "6. Organic Contour",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.ORGANIC_CONTOUR,
            visible = true,
            opacity = 1.0f,
            sendToAi = true,
        ),
        DrawingLayer(
            id = "drapery",
            name = "7. Drapery",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.DRAPERY,
            visible = true,
            opacity = 1.0f,
            sendToAi = true,
        ),
        DrawingLayer(
            id = "light_shadow",
            name = "8. Light & Shadow",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.LIGHT_SHADOW,
            visible = true,
            opacity = 1.0f,
            sendToAi = true,
        ),
    )

    fun timedGestureSprintStack(): List<DrawingLayer> = listOf(
        DrawingLayer(
            id = "base_forms_3d",
            name = "3D Reference Pose",
            kind = LayerKind.BASE_FORMS_3D,
            role = HamptonRole.GESTURE,
            visible = false,
            opacity = 0.30f,
            sendToAi = false,
            locked = true,
        ),
        DrawingLayer(
            id = "gesture",
            name = "Gesture Sprint",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.GESTURE,
            visible = true,
            opacity = 1.0f,
            sendToAi = true,
        ),
        DrawingLayer(
            id = "landmarks",
            name = "Landmarks & Tilt",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.LANDMARKS,
            visible = true,
            opacity = 0.90f,
            sendToAi = true,
        ),
    )

    fun anatomyGsvStudyStack(): List<DrawingLayer> = listOf(
        DrawingLayer(
            id = "base_forms_3d",
            name = "3D Base Forms",
            kind = LayerKind.BASE_FORMS_3D,
            role = HamptonRole.SIMPLE_FORMS,
            visible = true,
            opacity = 0.30f,
            sendToAi = false,
            locked = true,
        ),
        DrawingLayer(
            id = "anatomy_gesture",
            name = "G — Anatomy Gesture",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.ANATOMY_GESTURE,
            visible = true,
            opacity = 0.85f,
            sendToAi = true,
        ),
        DrawingLayer(
            id = "anatomy_shape",
            name = "S — Anatomy Shape",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.ANATOMY_SHAPE,
            visible = true,
            opacity = 0.95f,
            sendToAi = true,
        ),
        DrawingLayer(
            id = "anatomy_volume",
            name = "V — Anatomy Volume",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.ANATOMY_VOLUME,
            visible = true,
            opacity = 1.0f,
            sendToAi = true,
        ),
        DrawingLayer(
            id = "light_shadow",
            name = "Core Shadow & Tone",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.LIGHT_SHADOW,
            visible = true,
            opacity = 0.90f,
            sendToAi = true,
        ),
    )

    fun headNineStepStack(): List<DrawingLayer> = listOf(
        DrawingLayer(
            id = "base_forms_3d",
            name = "3D Cranial Sphere & Jaw",
            kind = LayerKind.BASE_FORMS_3D,
            role = HamptonRole.SIMPLE_FORMS,
            visible = true,
            opacity = 0.35f,
            sendToAi = false,
            locked = true,
        ),
        DrawingLayer(
            id = "gesture",
            name = "1–3. Sphere, Centerline & Jaw",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.GESTURE,
            visible = true,
            opacity = 0.85f,
            sendToAi = true,
        ),
        DrawingLayer(
            id = "landmarks",
            name = "4–5. Brow, Nose & Ear Landmarks",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.LANDMARKS,
            visible = true,
            opacity = 0.90f,
            sendToAi = true,
        ),
        DrawingLayer(
            id = "simple_forms",
            name = "6–7. Planes & Eye Socket Box",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.SIMPLE_FORMS,
            visible = true,
            opacity = 0.95f,
            sendToAi = true,
        ),
        DrawingLayer(
            id = "organic_contour",
            name = "8. Features & Contour",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.ORGANIC_CONTOUR,
            visible = true,
            opacity = 1.0f,
            sendToAi = true,
        ),
        DrawingLayer(
            id = "light_shadow",
            name = "9. Planar Light & Shadow",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.LIGHT_SHADOW,
            visible = true,
            opacity = 1.0f,
            sendToAi = true,
        ),
    )
}

/**
 * Exact partition of a layer stack into at most 3 offscreen compositing buckets:
 * underdrawing (below active), active layer, and overdrawing (above active).
 */
@Serializable
data class SurfacePartition(
    val underdrawingLayerIds: List<String>,
    val activeLayerId: String?,
    val overdrawingLayerIds: List<String>,
)

/**
 * Pure state model for the 4 GB RAM Tab S6 Lite 3-Surface Skia Compositor.
 * Caps offscreen allocations to 3 RGBA_8888 surfaces (2000x1400 * 4 * 3 = 33.6 MB <= 35 MB).
 */
@Serializable
data class ThreeSurfacePoolPlan(
    val canvasWidth: Int = DEFAULT_CANVAS_WIDTH,
    val canvasHeight: Int = DEFAULT_CANVAS_HEIGHT,
    val underdrawingVersion: Long = 1L,
    val activeLayerVersion: Long = 1L,
    val overdrawingVersion: Long = 1L,
    val partition: SurfacePartition = SurfacePartition(emptyList(), null, emptyList()),
) {
    val maxSurfaceCount: Int = MAX_SURFACES

    val estimatedVramBytes: Long
        get() = canvasWidth.toLong() * canvasHeight.toLong() * BYTES_PER_PIXEL.toLong() * MAX_SURFACES.toLong()

    val activeSurfaceCount: Int
        get() {
            var count = 0
            if (partition.underdrawingLayerIds.isNotEmpty()) count++
            if (partition.activeLayerId != null) count++
            if (partition.overdrawingLayerIds.isNotEmpty()) count++
            return count.coerceAtMost(MAX_SURFACES)
        }

    fun withRecomputedPartition(
        layers: List<DrawingLayer>,
        activeLayerId: String,
        bumpUnderdrawing: Boolean = false,
        bumpActive: Boolean = false,
        bumpOverdrawing: Boolean = false,
    ): ThreeSurfacePoolPlan {
        val nextPartition = computePartition(layers, activeLayerId)
        val partitionChanged = nextPartition != partition
        return copy(
            underdrawingVersion = if (bumpUnderdrawing || partitionChanged) underdrawingVersion + 1 else underdrawingVersion,
            activeLayerVersion = if (bumpActive || partitionChanged) activeLayerVersion + 1 else activeLayerVersion,
            overdrawingVersion = if (bumpOverdrawing || partitionChanged) overdrawingVersion + 1 else overdrawingVersion,
            partition = nextPartition,
        )
    }

    fun invalidatedForLayer(
        changedLayerId: String,
        layers: List<DrawingLayer>,
        activeLayerId: String,
    ): ThreeSurfacePoolPlan {
        val nextPartition = computePartition(layers, activeLayerId)
        val inUnder = changedLayerId in nextPartition.underdrawingLayerIds || changedLayerId in partition.underdrawingLayerIds
        val inActive = changedLayerId == activeLayerId || changedLayerId == partition.activeLayerId
        val inOver = changedLayerId in nextPartition.overdrawingLayerIds || changedLayerId in partition.overdrawingLayerIds
        return withRecomputedPartition(
            layers = layers,
            activeLayerId = activeLayerId,
            bumpUnderdrawing = inUnder,
            bumpActive = inActive,
            bumpOverdrawing = inOver,
        )
    }

    companion object {
        const val DEFAULT_CANVAS_WIDTH: Int = 2000
        const val DEFAULT_CANVAS_HEIGHT: Int = 1400
        const val BYTES_PER_PIXEL: Int = 4
        const val MAX_SURFACES: Int = 3

        fun computePartition(
            layers: List<DrawingLayer>,
            activeLayerId: String,
        ): SurfacePartition {
            val activeIndex = layers.indexOfFirst { it.id == activeLayerId }
            if (activeIndex < 0) {
                val allVisible = layers.filter { it.visible }.map { it.id }
                return SurfacePartition(
                    underdrawingLayerIds = allVisible,
                    activeLayerId = null,
                    overdrawingLayerIds = emptyList(),
                )
            }

            val underIds = ArrayList<String>(activeIndex)
            for (i in 0 until activeIndex) {
                val layer = layers[i]
                if (layer.visible) underIds.add(layer.id)
            }

            val activeVisibleId = if (layers[activeIndex].visible) activeLayerId else null

            val overIds = ArrayList<String>((layers.size - activeIndex - 1).coerceAtLeast(0))
            for (i in activeIndex + 1 until layers.size) {
                val layer = layers[i]
                if (layer.visible) overIds.add(layer.id)
            }

            return SurfacePartition(
                underdrawingLayerIds = underIds,
                activeLayerId = activeVisibleId,
                overdrawingLayerIds = overIds,
            )
        }

        fun fromLayers(
            layers: List<DrawingLayer>,
            activeLayerId: String,
            canvasWidth: Int = DEFAULT_CANVAS_WIDTH,
            canvasHeight: Int = DEFAULT_CANVAS_HEIGHT,
        ): ThreeSurfacePoolPlan = ThreeSurfacePoolPlan(
            canvasWidth = canvasWidth,
            canvasHeight = canvasHeight,
            partition = computePartition(layers, activeLayerId),
        )
    }
}
