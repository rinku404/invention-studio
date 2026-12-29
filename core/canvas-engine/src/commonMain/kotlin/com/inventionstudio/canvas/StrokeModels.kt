package com.inventionstudio.canvas

import kotlinx.serialization.Serializable
import kotlin.math.min

/**
 * Hampton-inspired brush presets tuned for EMR stylus drawing.
 */
@Serializable
enum class BrushPreset(
    val colorArgb: Long,
    val baseWidthPx: Float,
    val opacity: Float,
    val pressureSensitivity: Float,
) {
    COL_ERASE_BLUE(
        colorArgb = 0xFF2B6CB0L,
        baseWidthPx = 4.5f,
        opacity = 0.78f,
        pressureSensitivity = 0.70f,
    ),
    COL_ERASE_RED(
        colorArgb = 0xFFD9534FL,
        baseWidthPx = 4.0f,
        opacity = 0.82f,
        pressureSensitivity = 0.65f,
    ),
    VIOLET_FORM(
        colorArgb = 0xFF7C3AEDL,
        baseWidthPx = 4.5f,
        opacity = 0.85f,
        pressureSensitivity = 0.60f,
    ),
    TERRACOTTA_ANATOMY(
        colorArgb = 0xFFC05621L,
        baseWidthPx = 4.0f,
        opacity = 0.88f,
        pressureSensitivity = 0.75f,
    ),
    GRAPHITE_HS(
        colorArgb = 0xFF1F2937L,
        baseWidthPx = 3.5f,
        opacity = 0.92f,
        pressureSensitivity = 0.85f,
    ),
    ERASER(
        colorArgb = 0x00000000L,
        baseWidthPx = 28.0f,
        opacity = 1.0f,
        pressureSensitivity = 0.25f,
    ),
}

/**
 * Compact packed-array vector stroke optimized for low memory overhead on 4 GB RAM tablets.
 */
@Serializable
data class VectorStroke(
    val id: String,
    val layerId: String,
    val brush: BrushPreset,
    val colorArgb: Long = brush.colorArgb,
    val baseWidthPx: Float = brush.baseWidthPx,
    val opacity: Float = brush.opacity,
    val xs: FloatArray,
    val ys: FloatArray,
    val pressures: FloatArray,
    val tilts: FloatArray,
    val timestampsMs: LongArray,
) {
    val pointCount: Int
        get() = min(xs.size, ys.size)

    /**
     * Returns the squared Euclidean distance from ([px], [py]) to the closest segment of this stroke.
     */
    fun minDistanceSqToPoint(px: Float, py: Float): Float {
        val n = pointCount
        if (n <= 0) return Float.POSITIVE_INFINITY
        if (n == 1) {
            val dx = px - xs[0]
            val dy = py - ys[0]
            return dx * dx + dy * dy
        }

        var minDistSq = Float.POSITIVE_INFINITY
        for (i in 0 until n - 1) {
            val ax = xs[i]
            val ay = ys[i]
            val bx = xs[i + 1]
            val by = ys[i + 1]
            val abx = bx - ax
            val aby = by - ay
            val abLenSq = abx * abx + aby * aby
            val distSq = if (abLenSq <= 1e-6f) {
                val dx = px - ax
                val dy = py - ay
                dx * dx + dy * dy
            } else {
                val t = (((px - ax) * abx + (py - ay) * aby) / abLenSq).coerceIn(0f, 1f)
                val cx = ax + t * abx
                val cy = ay + t * aby
                val dx = px - cx
                val dy = py - cy
                dx * dx + dy * dy
            }
            if (distSq < minDistSq) {
                minDistSq = distSq
            }
        }
        return minDistSq
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VectorStroke) return false

        if (id != other.id) return false
        if (layerId != other.layerId) return false
        if (brush != other.brush) return false
        if (colorArgb != other.colorArgb) return false
        if (baseWidthPx != other.baseWidthPx) return false
        if (opacity != other.opacity) return false
        if (!xs.contentEquals(other.xs)) return false
        if (!ys.contentEquals(other.ys)) return false
        if (!pressures.contentEquals(other.pressures)) return false
        if (!tilts.contentEquals(other.tilts)) return false
        if (!timestampsMs.contentEquals(other.timestampsMs)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + layerId.hashCode()
        result = 31 * result + brush.hashCode()
        result = 31 * result + colorArgb.hashCode()
        result = 31 * result + baseWidthPx.hashCode()
        result = 31 * result + opacity.hashCode()
        result = 31 * result + xs.contentHashCode()
        result = 31 * result + ys.contentHashCode()
        result = 31 * result + pressures.contentHashCode()
        result = 31 * result + tilts.contentHashCode()
        result = 31 * result + timestampsMs.contentHashCode()
        return result
    }
}

/**
 * Reusable primitive-backed buffer for zero-allocation live stylus sampling before committing a [VectorStroke].
 */
class MutableStrokeBuffer(initialCapacity: Int = 128) {
    private var capacity = initialCapacity.coerceAtLeast(16)
    var xs = FloatArray(capacity)
        private set
    var ys = FloatArray(capacity)
        private set
    var pressures = FloatArray(capacity)
        private set
    var tilts = FloatArray(capacity)
        private set
    var timestampsMs = LongArray(capacity)
        private set
    var size: Int = 0
        private set

    fun clear() {
        size = 0
    }

    fun append(
        x: Float,
        y: Float,
        pressure: Float,
        tilt: Float = 0f,
        timestampMs: Long = 0L,
    ) {
        if (size == capacity) {
            grow()
        }
        xs[size] = x
        ys[size] = y
        pressures[size] = pressure.coerceIn(0f, 1f)
        tilts[size] = tilt
        timestampsMs[size] = timestampMs
        size++
    }

    fun toVectorStroke(
        id: String,
        layerId: String,
        brush: BrushPreset,
        colorArgb: Long = brush.colorArgb,
        baseWidthPx: Float = brush.baseWidthPx,
        opacity: Float = brush.opacity,
    ): VectorStroke = VectorStroke(
        id = id,
        layerId = layerId,
        brush = brush,
        colorArgb = colorArgb,
        baseWidthPx = baseWidthPx,
        opacity = opacity,
        xs = xs.copyOf(size),
        ys = ys.copyOf(size),
        pressures = pressures.copyOf(size),
        tilts = tilts.copyOf(size),
        timestampsMs = timestampsMs.copyOf(size),
    )

    private fun grow() {
        val nextCap = capacity * 2
        xs = xs.copyOf(nextCap)
        ys = ys.copyOf(nextCap)
        pressures = pressures.copyOf(nextCap)
        tilts = tilts.copyOf(nextCap)
        timestampsMs = timestampsMs.copyOf(nextCap)
        capacity = nextCap
    }
}
