package com.inventionstudio.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private data class PieSlice(
    val icon: StudioIcon,
    val label: String,
    val accent: Color,
    val active: Boolean,
    val onSelect: () -> Unit,
)

/**
 * Blender-style Floating Radial Pie Menu opened at the user's 1-finger double-tap location.
 * Context-aware: adapts automatically between Scene Studio and Full-Screen Asset Editor.
 */
@Composable
fun RadialPieMenuOverlay(
    controller: StudioController,
    anchorScreenPx: Offset,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val slices = if (controller.screenMode == EditorScreenMode.ASSET_EDITOR) {
        listOf(
            PieSlice(StudioIcon.SCULPT, "Sculpt", StudioColors.WarningAmber, controller.assetTool == AssetToolMode.SCULPT) {
                controller.toggleAssetTool(AssetToolMode.SCULPT)
            },
            PieSlice(StudioIcon.PULL_JOINT, "+ Joint", StudioColors.BalancedGreen, controller.assetTool == AssetToolMode.PULL_JOINT) {
                controller.toggleAssetTool(AssetToolMode.PULL_JOINT)
            },
            PieSlice(StudioIcon.MOVE, "Move", GizmoColors.AxisX, controller.assetTool == AssetToolMode.MOVE) {
                controller.toggleAssetTool(AssetToolMode.MOVE)
            },
            PieSlice(StudioIcon.ROTATE, "Rotate", GizmoColors.AxisY, controller.assetTool == AssetToolMode.ROTATE) {
                controller.toggleAssetTool(AssetToolMode.ROTATE)
            },
            PieSlice(StudioIcon.ADJUST, "Bend", StudioColors.HamptonViolet, controller.assetTool == AssetToolMode.BEND) {
                controller.toggleAssetTool(AssetToolMode.BEND)
            },
            PieSlice(StudioIcon.MIRROR, "Mirror", StudioColors.HamptonViolet, controller.assetMirrorLR) {
                controller.assetMirrorLR = !controller.assetMirrorLR
                controller.showToast(if (controller.assetMirrorLR) "Mirror L/R ON" else "Mirror L/R OFF")
            },
        )
    } else {
        listOf(
            PieSlice(StudioIcon.PEN, "Pen", StudioColors.ColEraseBlue, controller.sceneTool == SceneToolMode.PEN) {
                controller.toggleSceneTool(SceneToolMode.PEN)
            },
            PieSlice(StudioIcon.MOVE, "Move", GizmoColors.AxisX, controller.sceneTool == SceneToolMode.MOVE) {
                controller.toggleSceneTool(SceneToolMode.MOVE)
            },
            PieSlice(StudioIcon.ROTATE, "Rotate", GizmoColors.AxisY, controller.sceneTool == SceneToolMode.ROTATE) {
                controller.toggleSceneTool(SceneToolMode.ROTATE)
            },
            PieSlice(StudioIcon.SCALE, "Scale", GizmoColors.AxisZ, controller.sceneTool == SceneToolMode.SCALE) {
                controller.toggleSceneTool(SceneToolMode.SCALE)
            },
            PieSlice(StudioIcon.ADJUST, "Adjust", StudioColors.HamptonViolet, controller.sceneTool == SceneToolMode.ADJUST) {
                controller.toggleSceneTool(SceneToolMode.ADJUST)
            },
            PieSlice(StudioIcon.ERASER, "Eraser", StudioColors.HamptonRed, controller.sceneTool == SceneToolMode.ERASER) {
                controller.toggleSceneTool(SceneToolMode.ERASER)
            },
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0x45000000))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onDismiss,
            ),
    ) {
        val density = LocalDensity.current
        val wheelDp = 228.dp
        val wheelPx = with(density) { wheelDp.toPx() }
        val halfWheel = wheelPx * 0.5f
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }

        val centerX = anchorScreenPx.x.coerceIn(halfWheel + 16f, (maxW - halfWheel - 16f).coerceAtLeast(halfWheel + 16f))
        val centerY = anchorScreenPx.y.coerceIn(halfWheel + 16f, (maxH - halfWheel - 16f).coerceAtLeast(halfWheel + 16f))

        Box(
            modifier = Modifier
                .offset { IntOffset((centerX - halfWheel).roundToInt(), (centerY - halfWheel).roundToInt()) }
                .size(wheelDp),
            contentAlignment = Alignment.Center,
        ) {
            // Subtle radial ring & spoke guides
            Canvas(modifier = Modifier.fillMaxSize()) {
                val c = Offset(size.width * 0.5f, size.height * 0.5f)
                drawCircle(color = StudioColors.PanelBg.copy(alpha = 0.88f), radius = size.minDimension * 0.48f, center = c)
                drawCircle(color = StudioColors.PanelBorder, radius = size.minDimension * 0.48f, center = c, style = Stroke(width = 2f))
                for (i in 0 until 6) {
                    val deg = -60f + i * 60f
                    val rad = (deg * PI / 180.0).toFloat()
                    val inner = c + Offset(cos(rad) * size.minDimension * 0.16f, sin(rad) * size.minDimension * 0.16f)
                    val outer = c + Offset(cos(rad) * size.minDimension * 0.46f, sin(rad) * size.minDimension * 0.46f)
                    drawLine(StudioColors.PanelBorder.copy(alpha = 0.55f), inner, outer, strokeWidth = 1.4f)
                }
            }

            // 6 Radial Slice Buttons
            val ringRadiusPx = with(density) { 74.dp.toPx() }
            slices.forEachIndexed { idx, slice ->
                val deg = -90f + idx * 60f
                val rad = (deg * PI / 180.0).toFloat()
                val ox = (cos(rad) * ringRadiusPx).roundToInt()
                val oy = (sin(rad) * ringRadiusPx).roundToInt()

                Box(
                    modifier = Modifier
                        .offset { IntOffset(ox, oy) }
                        .size(58.dp)
                        .clip(CircleShape)
                        .background(if (slice.active) slice.accent.copy(alpha = 0.35f) else StudioColors.PanelElevated)
                        .border(1.5.dp, if (slice.active) slice.accent else StudioColors.PanelBorder, CircleShape)
                        .clickable {
                            slice.onSelect()
                            onDismiss()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        StudioVectorIcon(slice.icon, if (slice.active) Color.White else slice.accent, 17.dp)
                        Text(
                            text = slice.label,
                            color = Color.White,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            // Center Hub: Deselect / Idle
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(StudioColors.StudioBg)
                    .border(1.5.dp, StudioColors.PanelBorder, CircleShape)
                    .clickable {
                        if (controller.screenMode == EditorScreenMode.ASSET_EDITOR) {
                            controller.toggleAssetTool(controller.assetTool)
                        } else {
                            controller.deselectAll()
                        }
                        onDismiss()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Idle",
                    color = StudioColors.TextMuted,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
