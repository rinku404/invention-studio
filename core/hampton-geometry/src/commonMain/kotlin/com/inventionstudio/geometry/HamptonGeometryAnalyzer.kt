package com.inventionstudio.geometry

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Allocation-light geometric analyzer for Hampton C/S/I line economy, edge quality, and chicken-scratch detection.
 */
object HamptonGeometryAnalyzer {

    private const val TINY_STROKE_LENGTH_PX = 25f
    private const val TURN_COMMIT_RAD = 0.15f
    private const val SHARP_TURN_RAD = 0.50f
    private const val STRAIGHT_ANGLE_THRESHOLD_RAD = 0.24f
    private const val STRAIGHT_DEVIATION_RATIO = 0.045f

    /**
     * Classifies a single polyline stroke into C / S / I / FRAGMENTED and HARD_BONE / SOFT_FLESH / NEUTRAL
     * without allocating objects in the inner loop.
     */
    fun analyzeStroke(
        xs: FloatArray,
        ys: FloatArray,
        pressures: FloatArray = FloatArray(0),
    ): StrokeAnalysis {
        val n = min(xs.size, ys.size)
        if (n <= 0) {
            return StrokeAnalysis(
                curveType = CurveType.I_STRAIGHT,
                lengthPx = 0f,
                curvatureScore = 0f,
                edgeQuality = EdgeQuality.NEUTRAL,
                avgPressure = 0f,
                inflectionCount = 0,
            )
        }

        val hasPressures = pressures.isNotEmpty()
        var pressureSum = 0f
        var minPressure = if (hasPressures) 1f else 0.5f
        var maxPressure = if (hasPressures) 0f else 0.5f
        var maxStepPressureDelta = 0f

        val pCount = min(n, pressures.size)
        if (hasPressures) {
            for (i in 0 until pCount) {
                val p = pressures[i].coerceIn(0f, 1f)
                pressureSum += p
                if (p < minPressure) minPressure = p
                if (p > maxPressure) maxPressure = p
                if (i > 0) {
                    val prevP = pressures[i - 1].coerceIn(0f, 1f)
                    val dp = abs(p - prevP)
                    if (dp > maxStepPressureDelta) maxStepPressureDelta = dp
                }
            }
        }
        val avgPressure = if (hasPressures && pCount > 0) pressureSum / pCount else 0.5f

        if (n == 1) {
            return StrokeAnalysis(
                curveType = CurveType.I_STRAIGHT,
                lengthPx = 0f,
                curvatureScore = 0f,
                edgeQuality = EdgeQuality.NEUTRAL,
                avgPressure = avgPressure,
                inflectionCount = 0,
            )
        }

        // Pass 1: total arc length and max perpendicular deviation from end-to-end chord.
        var totalLength = 0f
        for (i in 1 until n) {
            totalLength += hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
        }

        val startX = xs[0]
        val startY = ys[0]
        val endX = xs[n - 1]
        val endY = ys[n - 1]
        val chordDx = endX - startX
        val chordDy = endY - startY
        val chordLen = hypot(chordDx, chordDy)

        var maxPerpDist = 0f
        if (chordLen > 1e-4f) {
            val invChord = 1f / chordLen
            for (i in 1 until n - 1) {
                val vx = xs[i] - startX
                val vy = ys[i] - startY
                val cross = abs(vx * chordDy - vy * chordDx) * invChord
                if (cross > maxPerpDist) maxPerpDist = cross
            }
        }

        if (totalLength < 1e-3f) {
            return StrokeAnalysis(
                curveType = CurveType.I_STRAIGHT,
                lengthPx = totalLength,
                curvatureScore = 0f,
                edgeQuality = EdgeQuality.NEUTRAL,
                avgPressure = avgPressure,
                inflectionCount = 0,
            )
        }

        // Pass 2: adaptive chord stepping to filter micro-jitter without allocating arrays.
        val stepPx = (totalLength / 24f).coerceIn(2f, 12f)
        var anchorX = startX
        var anchorY = startY
        var prevUx = 0f
        var prevUy = 0f
        var hasPrevDir = false

        var signedAngleSum = 0f
        var absAngleSum = 0f
        var maxSingleTurnAbs = 0f
        var sharpTurnCount = 0
        var pendingSignedTurn = 0f
        var lastSignificantSign = 0
        var inflectionCount = 0

        for (i in 1 until n) {
            val dx = xs[i] - anchorX
            val dy = ys[i] - anchorY
            val segLen = hypot(dx, dy)
            val isLast = i == n - 1
            if (segLen < stepPx && !(isLast && segLen > 1e-3f)) {
                continue
            }
            val invLen = 1f / segLen
            val ux = dx * invLen
            val uy = dy * invLen
            anchorX = xs[i]
            anchorY = ys[i]

            if (!hasPrevDir) {
                prevUx = ux
                prevUy = uy
                hasPrevDir = true
                continue
            }

            val cross = prevUx * uy - prevUy * ux
            val dot = (prevUx * ux + prevUy * uy).coerceIn(-1f, 1f)
            val dTheta = atan2(cross, dot)
            val absDTheta = abs(dTheta)

            signedAngleSum += dTheta
            absAngleSum += absDTheta
            if (absDTheta > maxSingleTurnAbs) maxSingleTurnAbs = absDTheta
            if (absDTheta >= SHARP_TURN_RAD) sharpTurnCount++

            pendingSignedTurn += dTheta
            if (abs(pendingSignedTurn) >= TURN_COMMIT_RAD) {
                val sign = if (pendingSignedTurn > 0f) 1 else -1
                if (lastSignificantSign != 0 && sign != lastSignificantSign) {
                    inflectionCount++
                }
                lastSignificantSign = sign
                pendingSignedTurn = 0f
            }

            prevUx = ux
            prevUy = uy
        }

        val deviationRatio = maxPerpDist / totalLength
        val endToEndRatio = chordLen / totalLength
        val effectiveAngleSum = if (inflectionCount == 0) abs(signedAngleSum) else absAngleSum
        val curvatureScore = (effectiveAngleSum / PI.toFloat()).coerceIn(0f, 1f)

        val curveType = when {
            inflectionCount >= 3 ||
                sharpTurnCount >= 2 ||
                (absAngleSum > 6.5f && inflectionCount >= 2) ||
                (endToEndRatio < 0.25f && absAngleSum > 4.5f) -> CurveType.FRAGMENTED

            abs(signedAngleSum) < STRAIGHT_ANGLE_THRESHOLD_RAD &&
                deviationRatio < STRAIGHT_DEVIATION_RATIO &&
                maxSingleTurnAbs < 0.25f &&
                inflectionCount == 0 -> CurveType.I_STRAIGHT

            inflectionCount in 1..2 -> CurveType.S_CURVE

            else -> CurveType.C_CURVE
        }

        val edgeQuality = classifyEdgeQuality(
            curvatureScore = curvatureScore,
            maxSingleTurnAbs = maxSingleTurnAbs,
            sharpTurnCount = sharpTurnCount,
            inflectionCount = inflectionCount,
            hasPressures = hasPressures,
            avgPressure = avgPressure,
            maxPressure = maxPressure,
            maxStepPressureDelta = maxStepPressureDelta,
        )

        return StrokeAnalysis(
            curveType = curveType,
            lengthPx = totalLength,
            curvatureScore = curvatureScore,
            edgeQuality = edgeQuality,
            avgPressure = avgPressure,
            inflectionCount = inflectionCount,
        )
    }

    /**
     * Evaluates line economy, chicken-scratching, and symmetry warnings across a gesture layer.
     */
    fun analyzeGestureLayer(
        strokes: List<StrokeAnalysis>,
        strokeLengths: List<Float>,
    ): GestureTelemetry {
        val strokeCount = strokes.size
        if (strokeCount == 0) {
            return GestureTelemetry(
                strokeCount = 0,
                cCount = 0,
                sCount = 0,
                iCount = 0,
                fragmentedCount = 0,
                chickenScratchRatio = 0f,
                symmetryWarning = false,
                economyScore0To100 = 0,
                hints = listOf("Start with long, continuous C, S, and I gesture lines."),
            )
        }

        var cCount = 0
        var sCount = 0
        var iCount = 0
        var fragmentedCount = 0
        var tinyCount = 0
        var scratchCount = 0
        var lengthSum = 0f
        var lengthSqSum = 0f

        for (i in 0 until strokeCount) {
            val analysis = strokes[i]
            val len = if (i < strokeLengths.size) strokeLengths[i] else analysis.lengthPx
            lengthSum += len
            lengthSqSum += len * len

            val isTiny = len < TINY_STROKE_LENGTH_PX
            if (isTiny) tinyCount++

            when (analysis.curveType) {
                CurveType.C_CURVE -> cCount++
                CurveType.S_CURVE -> sCount++
                CurveType.I_STRAIGHT -> iCount++
                CurveType.FRAGMENTED -> fragmentedCount++
            }

            if (isTiny || analysis.curveType == CurveType.FRAGMENTED) {
                scratchCount++
            }
        }

        val avgLength = lengthSum / strokeCount
        val variance = max(0f, (lengthSqSum / strokeCount) - (avgLength * avgLength))
        val lengthCv = if (avgLength > 1e-3f) sqrt(variance) / avgLength else 0f

        val chickenScratchRatio = scratchCount.toFloat() / strokeCount
        val fragRatio = fragmentedCount.toFloat() / strokeCount

        val symmetryWarning = strokeCount >= 4 &&
            sCount == 0 &&
            (cCount >= 2 || iCount >= 4) &&
            (lengthCv < 0.22f || (cCount + iCount >= 6 && lengthCv < 0.35f))

        var score = 100f
        score -= chickenScratchRatio * 55f
        score -= fragRatio * 20f
        if (strokeCount > 25) {
            score -= ((strokeCount - 25) * 1.2f).coerceAtMost(25f)
        }
        if (symmetryWarning) {
            score -= 10f
        }
        if (avgLength < 60f) {
            score -= 15f
        }
        val economyScore = score.toInt().coerceIn(0, 100)

        val hints = buildList {
            if (chickenScratchRatio >= 0.30f || tinyCount >= 4) {
                add("Use longer, continuous C/S/I curves instead of short sketchy marks.")
            }
            if (fragmentedCount > 0 && fragRatio >= 0.20f) {
                add("Commit to one decisive stroke per contour instead of fragmented marks.")
            }
            if (symmetryWarning) {
                add("Break parallel symmetry with opposing straight-against-curve and S-curve rhythms.")
            } else if (strokeCount >= 6 && sCount == 0) {
                add("Introduce S-curves to link the torso and limbs with rhythmic flow.")
            }
            if (strokeCount > 24) {
                add("Simplify your gesture pass: aim for 10 to 18 economical lines.")
            }
        }

        return GestureTelemetry(
            strokeCount = strokeCount,
            cCount = cCount,
            sCount = sCount,
            iCount = iCount,
            fragmentedCount = fragmentedCount,
            chickenScratchRatio = chickenScratchRatio,
            symmetryWarning = symmetryWarning,
            economyScore0To100 = economyScore,
            hints = hints,
        )
    }

    private fun classifyEdgeQuality(
        curvatureScore: Float,
        maxSingleTurnAbs: Float,
        sharpTurnCount: Int,
        inflectionCount: Int,
        hasPressures: Boolean,
        avgPressure: Float,
        maxPressure: Float,
        maxStepPressureDelta: Float,
    ): EdgeQuality {
        val hasCrispTurn = maxSingleTurnAbs >= SHARP_TURN_RAD || sharpTurnCount >= 1
        val highPressureSharpness = hasPressures && (
            (maxPressure >= 0.72f && maxStepPressureDelta >= 0.20f) ||
                (avgPressure >= 0.70f && maxPressure >= 0.80f)
            )
        if (hasCrispTurn || highPressureSharpness) {
            return EdgeQuality.HARD_BONE
        }

        val isBroadSmoothCurve = maxSingleTurnAbs < 0.42f &&
            inflectionCount <= 2 &&
            curvatureScore >= 0.10f
        val isGentlePressure = !hasPressures ||
            (maxStepPressureDelta < 0.18f && avgPressure in 0.15f..0.62f)

        return if (isBroadSmoothCurve && isGentlePressure) {
            EdgeQuality.SOFT_FLESH
        } else {
            EdgeQuality.NEUTRAL
        }
    }
}
