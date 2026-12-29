package com.inventionstudio.geometry

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HamptonGeometryAnalyzerTest {

    @Test
    fun classifiesStraightLineAsIStraight() {
        val count = 20
        val xs = FloatArray(count) { i -> i * 12f }
        val ys = FloatArray(count) { i -> i * 6f + (if (i % 2 == 0) 0.3f else -0.3f) }
        val pressures = FloatArray(count) { 0.45f }

        val analysis = HamptonGeometryAnalyzer.analyzeStroke(xs, ys, pressures)

        assertEquals(CurveType.I_STRAIGHT, analysis.curveType)
        assertEquals(0, analysis.inflectionCount)
        assertTrue(analysis.lengthPx > 200f)
        assertTrue(analysis.curvatureScore < 0.15f)
    }

    @Test
    fun classifiesArcAsCCurve() {
        val count = 30
        val radius = 150f
        val xs = FloatArray(count)
        val ys = FloatArray(count)
        val pressures = FloatArray(count)
        for (i in 0 until count) {
            val t = i.toFloat() / (count - 1)
            val angle = t * (PI.toFloat() * 0.65f)
            xs[i] = radius * cos(angle)
            ys[i] = radius * sin(angle)
            pressures[i] = 0.25f + 0.25f * sin(t * PI.toFloat())
        }

        val analysis = HamptonGeometryAnalyzer.analyzeStroke(xs, ys, pressures)

        assertEquals(CurveType.C_CURVE, analysis.curveType)
        assertEquals(0, analysis.inflectionCount)
        assertEquals(EdgeQuality.SOFT_FLESH, analysis.edgeQuality)
        assertTrue(analysis.curvatureScore > 0.2f)
    }

    @Test
    fun classifiesReversingWaveAsSCurve() {
        val count = 40
        val xs = FloatArray(count)
        val ys = FloatArray(count)
        val pressures = FloatArray(count) { 0.45f }
        for (i in 0 until count) {
            val t = i.toFloat() / (count - 1)
            xs[i] = t * 240f
            ys[i] = sin(t * 2f * PI.toFloat()) * 45f
        }

        val analysis = HamptonGeometryAnalyzer.analyzeStroke(xs, ys, pressures)

        assertEquals(CurveType.S_CURVE, analysis.curveType)
        assertEquals(1, analysis.inflectionCount)
        assertTrue(analysis.lengthPx > 240f)
    }

    @Test
    fun classifiesZigzagAsFragmentedAndHardBone() {
        val xs = floatArrayOf(0f, 30f, 60f, 90f, 120f, 150f, 180f)
        val ys = floatArrayOf(0f, 40f, 0f, 40f, 0f, 40f, 0f)
        val pressures = floatArrayOf(0.85f, 0.90f, 0.85f, 0.90f, 0.85f, 0.90f, 0.85f)

        val analysis = HamptonGeometryAnalyzer.analyzeStroke(xs, ys, pressures)

        assertEquals(CurveType.FRAGMENTED, analysis.curveType)
        assertEquals(EdgeQuality.HARD_BONE, analysis.edgeQuality)
        assertTrue(analysis.inflectionCount >= 3)
    }

    @Test
    fun detectsChickenScratchingInGestureLayer() {
        val tinyStroke = StrokeAnalysis(
            curveType = CurveType.I_STRAIGHT,
            lengthPx = 14f,
            curvatureScore = 0.02f,
            edgeQuality = EdgeQuality.NEUTRAL,
            avgPressure = 0.4f,
            inflectionCount = 0,
        )
        val fragmentedStroke = StrokeAnalysis(
            curveType = CurveType.FRAGMENTED,
            lengthPx = 20f,
            curvatureScore = 0.7f,
            edgeQuality = EdgeQuality.HARD_BONE,
            avgPressure = 0.7f,
            inflectionCount = 4,
        )
        val analyses = List(8) { if (it % 3 == 0) fragmentedStroke else tinyStroke }
        val lengths = analyses.map { it.lengthPx }

        val telemetry = HamptonGeometryAnalyzer.analyzeGestureLayer(analyses, lengths)

        assertEquals(8, telemetry.strokeCount)
        assertEquals(1.0f, telemetry.chickenScratchRatio, 0.001f)
        assertTrue(telemetry.economyScore0To100 < 35)
        assertTrue(telemetry.hints.any { it.contains("longer, continuous C/S/I curves", ignoreCase = true) })
    }

    @Test
    fun evaluatesCleanEconomicalGestureHighly() {
        val analyses = listOf(
            StrokeAnalysis(CurveType.C_CURVE, 180f, 0.35f, EdgeQuality.SOFT_FLESH, 0.4f, 0),
            StrokeAnalysis(CurveType.S_CURVE, 220f, 0.45f, EdgeQuality.SOFT_FLESH, 0.42f, 1),
            StrokeAnalysis(CurveType.I_STRAIGHT, 140f, 0.04f, EdgeQuality.NEUTRAL, 0.45f, 0),
            StrokeAnalysis(CurveType.C_CURVE, 95f, 0.30f, EdgeQuality.SOFT_FLESH, 0.38f, 0),
            StrokeAnalysis(CurveType.S_CURVE, 260f, 0.48f, EdgeQuality.SOFT_FLESH, 0.40f, 1),
        )
        val lengths = analyses.map { it.lengthPx }

        val telemetry = HamptonGeometryAnalyzer.analyzeGestureLayer(analyses, lengths)

        assertEquals(5, telemetry.strokeCount)
        assertEquals(2, telemetry.cCount)
        assertEquals(2, telemetry.sCount)
        assertEquals(1, telemetry.iCount)
        assertEquals(0, telemetry.fragmentedCount)
        assertEquals(0f, telemetry.chickenScratchRatio, 0.001f)
        assertFalse(telemetry.symmetryWarning)
        assertEquals(100, telemetry.economyScore0To100)
    }

    @Test
    fun flagsSymmetryWarningForUniformParallelStrokesWithoutSCurves() {
        val uniformC = StrokeAnalysis(
            curveType = CurveType.C_CURVE,
            lengthPx = 150f,
            curvatureScore = 0.35f,
            edgeQuality = EdgeQuality.SOFT_FLESH,
            avgPressure = 0.45f,
            inflectionCount = 0,
        )
        val analyses = List(6) { uniformC }
        val lengths = List(6) { 150f }

        val telemetry = HamptonGeometryAnalyzer.analyzeGestureLayer(analyses, lengths)

        assertTrue(telemetry.symmetryWarning)
        assertTrue(telemetry.hints.any { it.contains("symmetry", ignoreCase = true) })
    }

    @Test
    fun hamptonRolesAndTelemetrySerializeCleanly() {
        assertEquals("#2B6CB0", HamptonRole.GESTURE.defaultHex)
        assertEquals("#D9534F", HamptonRole.LANDMARKS.defaultHex)
        assertEquals("#7C3AED", HamptonRole.SIMPLE_FORMS.defaultHex)
        assertEquals("#C05621", HamptonRole.ANATOMY_SHAPE.defaultHex)
        assertEquals("#1F2937", HamptonRole.ORGANIC_CONTOUR.defaultHex)
        assertEquals("#4B5563", HamptonRole.DRAPERY.defaultHex)
        assertEquals("#111827", HamptonRole.LIGHT_SHADOW.defaultHex)

        val telemetry = GestureTelemetry(
            strokeCount = 3,
            cCount = 1,
            sCount = 1,
            iCount = 1,
            fragmentedCount = 0,
            chickenScratchRatio = 0f,
            symmetryWarning = false,
            economyScore0To100 = 96,
            hints = emptyList(),
        )
        val json = Json.encodeToString(telemetry)
        val decoded = Json.decodeFromString<GestureTelemetry>(json)
        assertEquals(telemetry, decoded)
    }
}
