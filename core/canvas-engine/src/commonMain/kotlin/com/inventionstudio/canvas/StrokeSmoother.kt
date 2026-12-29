package com.inventionstudio.canvas

import kotlin.math.max
import kotlin.math.min

/**
 * Single smoothed spine vertex with its variable-width half-radius for Skia ribbon rendering.
 */
data class RibbonVertex(
    val x: Float,
    val y: Float,
    val halfWidth: Float,
)

/**
 * Reusable primitive-array ribbon output buffer to avoid per-frame allocations during 120 Hz stylus drawing.
 */
class PackedRibbonBuffer(initialCapacity: Int = 256) {
    var xs = FloatArray(initialCapacity.coerceAtLeast(16))
        private set
    var ys = FloatArray(initialCapacity.coerceAtLeast(16))
        private set
    var halfWidths = FloatArray(initialCapacity.coerceAtLeast(16))
        private set
    var count: Int = 0
        private set

    fun clear() {
        count = 0
    }

    fun add(x: Float, y: Float, halfWidth: Float) {
        if (count == xs.size) {
            val nextCap = xs.size * 2
            xs = xs.copyOf(nextCap)
            ys = ys.copyOf(nextCap)
            halfWidths = halfWidths.copyOf(nextCap)
        }
        xs[count] = x
        ys[count] = y
        halfWidths[count] = halfWidth
        count++
    }
}

/**
 * Catmull-Rom spline smoother producing variable-width ribbon vertices `(x, y, halfWidth)`
 * ready for Skia `Path` construction in Compose.
 */
object StrokeSmoother {

    /**
     * Computes smoothed ribbon vertices as an immutable list.
     */
    fun smooth(
        stroke: VectorStroke,
        subdivisionsPerSegment: Int = 4,
        pressureSensitivity: Float = stroke.brush.pressureSensitivity,
    ): List<RibbonVertex> {
        val buffer = PackedRibbonBuffer(max(16, stroke.pointCount * subdivisionsPerSegment))
        smoothInto(
            xs = stroke.xs,
            ys = stroke.ys,
            pressures = stroke.pressures,
            pointCount = stroke.pointCount,
            baseWidthPx = stroke.baseWidthPx,
            pressureSensitivity = pressureSensitivity,
            subdivisionsPerSegment = subdivisionsPerSegment,
            out = buffer,
        )
        return List(buffer.count) { i ->
            RibbonVertex(buffer.xs[i], buffer.ys[i], buffer.halfWidths[i])
        }
    }

    /**
     * Zero-allocation-per-vertex variant writing smoothed `(x, y, halfWidth)` points into [out].
     */
    fun smoothInto(
        stroke: VectorStroke,
        out: PackedRibbonBuffer,
        subdivisionsPerSegment: Int = 4,
        pressureSensitivity: Float = stroke.brush.pressureSensitivity,
    ) {
        smoothInto(
            xs = stroke.xs,
            ys = stroke.ys,
            pressures = stroke.pressures,
            pointCount = stroke.pointCount,
            baseWidthPx = stroke.baseWidthPx,
            pressureSensitivity = pressureSensitivity,
            subdivisionsPerSegment = subdivisionsPerSegment,
            out = out,
        )
    }

    fun smoothInto(
        xs: FloatArray,
        ys: FloatArray,
        pressures: FloatArray,
        pointCount: Int,
        baseWidthPx: Float,
        pressureSensitivity: Float,
        subdivisionsPerSegment: Int = 4,
        out: PackedRibbonBuffer,
    ) {
        out.clear()
        val n = min(pointCount, min(xs.size, ys.size))
        if (n <= 0) return

        val steps = subdivisionsPerSegment.coerceAtLeast(1)

        if (n == 1) {
            val p = pressureAt(pressures, 0)
            out.add(xs[0], ys[0], computeHalfWidth(baseWidthPx, p, pressureSensitivity))
            return
        }

        if (n == 2) {
            val p0 = pressureAt(pressures, 0)
            val p1 = pressureAt(pressures, 1)
            for (step in 0 until steps) {
                val t = step.toFloat() / steps
                val x = xs[0] + (xs[1] - xs[0]) * t
                val y = ys[0] + (ys[1] - ys[0]) * t
                val p = p0 + (p1 - p0) * t
                out.add(x, y, computeHalfWidth(baseWidthPx, p, pressureSensitivity))
            }
            out.add(xs[1], ys[1], computeHalfWidth(baseWidthPx, p1, pressureSensitivity))
            return
        }

        for (i in 0 until n - 1) {
            val i0 = (i - 1).coerceAtLeast(0)
            val i1 = i
            val i2 = i + 1
            val i3 = (i + 2).coerceAtMost(n - 1)

            val x0 = xs[i0]
            val y0 = ys[i0]
            val p0 = pressureAt(pressures, i0)

            val x1 = xs[i1]
            val y1 = ys[i1]
            val p1 = pressureAt(pressures, i1)

            val x2 = xs[i2]
            val y2 = ys[i2]
            val p2 = pressureAt(pressures, i2)

            val x3 = xs[i3]
            val y3 = ys[i3]
            val p3 = pressureAt(pressures, i3)

            for (step in 0 until steps) {
                val t = step.toFloat() / steps
                val x = catmullRom(x0, x1, x2, x3, t)
                val y = catmullRom(y0, y1, y2, y3, t)
                val p = catmullRom(p0, p1, p2, p3, t).coerceIn(0.05f, 1.0f)
                out.add(x, y, computeHalfWidth(baseWidthPx, p, pressureSensitivity))
            }
        }

        val lastP = pressureAt(pressures, n - 1)
        out.add(xs[n - 1], ys[n - 1], computeHalfWidth(baseWidthPx, lastP, pressureSensitivity))
    }

    fun computeHalfWidth(
        baseWidthPx: Float,
        pressure: Float,
        pressureSensitivity: Float,
    ): Float {
        val p = pressure.coerceIn(0f, 1f)
        val sens = pressureSensitivity.coerceIn(0f, 1f)
        val minScale = 1f - sens * 0.85f
        val scale = minScale + (1f - minScale) * p
        return max(0.25f, 0.5f * baseWidthPx * scale)
    }

    private fun pressureAt(pressures: FloatArray, index: Int): Float =
        if (index in pressures.indices) pressures[index].coerceIn(0f, 1f) else 0.5f

    private fun catmullRom(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
        val t2 = t * t
        val t3 = t2 * t
        return 0.5f * (
            (2f * p1) +
                (-p0 + p2) * t +
                (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2 +
                (-p0 + 3f * p1 - 3f * p2 + p3) * t3
            )
    }
}
