package com.inventionstudio.geometry

import kotlinx.serialization.Serializable

/**
 * Pedagogical drawing role aligned with Michael Hampton's *Figure Drawing: Design and Invention*.
 */
@Serializable
enum class HamptonRole(
    val displayName: String,
    val defaultHex: String,
    val defaultColorArgb: Long,
) {
    GESTURE(
        displayName = "Gesture",
        defaultHex = "#2B6CB0",
        defaultColorArgb = 0xFF2B6CB0L,
    ),
    LANDMARKS(
        displayName = "Landmarks",
        defaultHex = "#D9534F",
        defaultColorArgb = 0xFFD9534FL,
    ),
    SIMPLE_FORMS(
        displayName = "Simple Forms",
        defaultHex = "#7C3AED",
        defaultColorArgb = 0xFF7C3AEDL,
    ),
    ANATOMY_GESTURE(
        displayName = "Anatomy Gesture",
        defaultHex = "#D9534F",
        defaultColorArgb = 0xFFD9534FL,
    ),
    ANATOMY_SHAPE(
        displayName = "Anatomy Shape",
        defaultHex = "#C05621",
        defaultColorArgb = 0xFFC05621L,
    ),
    ANATOMY_VOLUME(
        displayName = "Anatomy Volume",
        defaultHex = "#C05621",
        defaultColorArgb = 0xFFC05621L,
    ),
    ORGANIC_CONTOUR(
        displayName = "Organic Contour",
        defaultHex = "#1F2937",
        defaultColorArgb = 0xFF1F2937L,
    ),
    DRAPERY(
        displayName = "Drapery",
        defaultHex = "#4B5563",
        defaultColorArgb = 0xFF4B5563L,
    ),
    LIGHT_SHADOW(
        displayName = "Light & Shadow",
        defaultHex = "#111827",
        defaultColorArgb = 0xFF111827L,
    ),
    CUSTOM(
        displayName = "Custom",
        defaultHex = "#1F2937",
        defaultColorArgb = 0xFF1F2937L,
    ),
}

/**
 * Primary curve archetype for Hampton's C / S / I economy of line.
 */
@Serializable
enum class CurveType {
    I_STRAIGHT,
    C_CURVE,
    S_CURVE,
    FRAGMENTED,
}

/**
 * Edge hardness classification contrasting bony landmarks against soft muscular planes.
 */
@Serializable
enum class EdgeQuality {
    HARD_BONE,
    SOFT_FLESH,
    NEUTRAL,
}

/**
 * Geometric and pressure analysis of a single stroke.
 */
@Serializable
data class StrokeAnalysis(
    val curveType: CurveType,
    val lengthPx: Float,
    val curvatureScore: Float,
    val edgeQuality: EdgeQuality,
    val avgPressure: Float,
    val inflectionCount: Int,
)

/**
 * Layer-level gesture economy and rhythm diagnostics.
 */
@Serializable
data class GestureTelemetry(
    val strokeCount: Int,
    val cCount: Int,
    val sCount: Int,
    val iCount: Int,
    val fragmentedCount: Int,
    val chickenScratchRatio: Float,
    val symmetryWarning: Boolean,
    val economyScore0To100: Int,
    val hints: List<String>,
)
