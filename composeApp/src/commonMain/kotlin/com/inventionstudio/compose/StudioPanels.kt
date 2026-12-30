package com.inventionstudio.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun StudioHudOverlay(
    controller: StudioController,
    appUpdater: AppUpdater,
    onOpenCharacterEditor: () -> Unit,
    onOpenSettings: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenProjects: () -> Unit,
    onOpenUpdates: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val canvasState by controller.canvasController.stateFlow.collectAsState()
    val updateState by appUpdater.state.collectAsState()

    val isPenSelected = controller.stage == StudioStage.HAND_DRAW && !canvasState.isEraserActive
    val isEraserSelected = controller.stage == StudioStage.HAND_DRAW && canvasState.isEraserActive
    val isAdjustSelected = controller.stage != StudioStage.HAND_DRAW
    val hasStrokes = canvasState.layers.any { it.strokes.isNotEmpty() }

    Box(modifier = modifier.fillMaxSize().padding(12.dp)) {
        // 1. Minimal Focused Top-Left Control Bar
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .horizontalScroll(rememberScrollState())
                .clip(RoundedCornerShape(14.dp))
                .background(StudioColors.PanelBg)
                .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Core Tools: Pen | Eraser | Adjust Overlay
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(StudioColors.StudioBg)
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                StudioChipButton(
                    text = "Pen",
                    accent = StudioColors.ColEraseBlue,
                    selected = isPenSelected,
                    onClick = { controller.selectPenMode() },
                )
                StudioChipButton(
                    text = "Eraser",
                    accent = StudioColors.HamptonRed,
                    selected = isEraserSelected,
                    onClick = { controller.selectEraserMode() },
                )
                StudioChipButton(
                    text = "Adjust",
                    accent = StudioColors.HamptonViolet,
                    selected = isAdjustSelected,
                    onClick = { controller.selectAdjustOverlayMode() },
                )
            }

            VerticalHairline()

            // Character Proportions Picker
            StudioChipButton(
                text = "${controller.activeBlueprint.name} ▾",
                accent = StudioColors.HamptonTerracotta,
                selected = false,
                onClick = onOpenCharacterEditor,
            )

            VerticalHairline()

            // Fit Overlay to Sketch + Morph Drawing to Character Proportions
            if (controller.isAiBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = StudioColors.ColEraseBlue,
                )
            }
            StudioChipButton(
                text = "Fit Overlay",
                accent = StudioColors.ColEraseBlue,
                selected = false,
                onClick = { controller.requestFitWireframeToGesture() },
            )
            StudioChipButton(
                text = "Morph Sketch",
                accent = StudioColors.BalancedGreen,
                selected = false,
                onClick = { controller.morphDrawingToOverlay() },
            )

            if (hasStrokes) {
                VerticalHairline()
                StudioChipButton(
                    text = "Clear",
                    accent = StudioColors.TextMuted,
                    selected = false,
                    onClick = { controller.clearActiveDrawing() },
                )
            }
        }

        // 2. Tiny Top-Right Utility Pair (Self-Update + Settings)
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .clip(RoundedCornerShape(14.dp))
                .background(StudioColors.PanelBg)
                .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val currentUpdate = updateState
            val hasNewUpdate = currentUpdate is UpdateState.Available || currentUpdate is UpdateState.Downloading
            StudioChipButton(
                text = when (currentUpdate) {
                    is UpdateState.Available -> "↑ Update!"
                    is UpdateState.Downloading -> "↓ ${(currentUpdate.progress * 100).toInt()}%"
                    is UpdateState.Checking -> "..."
                    else -> "↑"
                },
                accent = if (hasNewUpdate) StudioColors.BalancedGreen else StudioColors.ColEraseBlue,
                selected = hasNewUpdate,
                onClick = onOpenUpdates,
            )
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(StudioColors.PanelElevated)
                    .clickable(onClick = onOpenSettings),
                contentAlignment = Alignment.Center,
            ) {
                GearVectorIcon(color = StudioColors.TextPrimary, modifier = Modifier.size(16.dp))
            }
        }

        // 3. Subtle 1-Second Corner Toast Pill for S-Pen & Morph Feedback
        AnimatedVisibility(
            visible = controller.toastMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp),
        ) {
            controller.toastMessage?.let { msg ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xF0111827))
                        .border(1.dp, StudioColors.ColEraseBlue, RoundedCornerShape(20.dp))
                        .clickable { controller.dismissToast() }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = msg,
                        color = StudioColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
internal fun StudioChipButton(
    text: String,
    accent: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) accent.copy(alpha = 0.30f) else StudioColors.PanelElevated)
            .border(
                width = 1.dp,
                color = if (selected) accent else StudioColors.PanelBorder,
                shape = RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (selected) Color.White else StudioColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun VerticalHairline() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(18.dp)
            .background(StudioColors.PanelBorder),
    )
}

@Composable
private fun GearVectorIcon(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val rInner = size.minDimension * 0.22f
        val rOuter = size.minDimension * 0.36f
        val rTooth = size.minDimension * 0.46f
        drawCircle(
            color = color,
            radius = rInner,
            center = Offset(cx, cy),
            style = Stroke(width = 1.6f),
        )
        drawCircle(
            color = color,
            radius = rOuter,
            center = Offset(cx, cy),
            style = Stroke(width = 1.5f),
        )
        for (i in 0 until 8) {
            val ang = (i * 45.0) * (PI / 180.0)
            val cosA = cos(ang).toFloat()
            val sinA = sin(ang).toFloat()
            drawLine(
                color = color,
                start = Offset(cx + cosA * rOuter, cy + sinA * rOuter),
                end = Offset(cx + cosA * rTooth, cy + sinA * rTooth),
                strokeWidth = 2.0f,
                cap = StrokeCap.Round,
            )
        }
    }
}
