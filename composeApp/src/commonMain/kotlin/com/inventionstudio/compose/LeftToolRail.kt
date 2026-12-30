package com.inventionstudio.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun LeftToolRail(
    controller: StudioController,
    appUpdater: AppUpdater,
    onOpenAssets: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenUpdates: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val updateState by appUpdater.state.collectAsState()
    val hasNewUpdate = updateState is UpdateState.Available
    val showLabels = controller.showRailLabels
    val railWidth = if (showLabels) 62.dp else 48.dp

    Column(
        modifier = modifier
            .width(railWidth)
            .clip(RoundedCornerShape(16.dp))
            .background(StudioColors.PanelBg)
            .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(16.dp))
            .verticalScroll(rememberScrollState())
            .padding(vertical = 6.dp, horizontal = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (controller.screenMode == EditorScreenMode.ASSET_EDITOR) {
            // FULL-SCREEN ASSET EDITOR RAIL (exact same shell as Scene Studio!)
            RailIconButton(
                icon = StudioIcon.SCULPT,
                label = "Sculpt",
                showLabel = showLabels,
                selected = controller.assetTool == AssetToolMode.SCULPT,
                accent = StudioColors.WarningAmber,
                onClick = { controller.toggleAssetTool(AssetToolMode.SCULPT) },
            )
            RailIconButton(
                icon = StudioIcon.PULL_JOINT,
                label = "+ Joint",
                showLabel = showLabels,
                selected = controller.assetTool == AssetToolMode.PULL_JOINT,
                accent = StudioColors.BalancedGreen,
                onClick = { controller.toggleAssetTool(AssetToolMode.PULL_JOINT) },
            )
            RailIconButton(
                icon = StudioIcon.MOVE,
                label = "Move",
                showLabel = showLabels,
                selected = controller.assetTool == AssetToolMode.MOVE,
                accent = GizmoColors.AxisX,
                onClick = { controller.toggleAssetTool(AssetToolMode.MOVE) },
            )
            RailIconButton(
                icon = StudioIcon.ROTATE,
                label = "Rotate",
                showLabel = showLabels,
                selected = controller.assetTool == AssetToolMode.ROTATE,
                accent = GizmoColors.AxisY,
                onClick = { controller.toggleAssetTool(AssetToolMode.ROTATE) },
            )
            RailIconButton(
                icon = StudioIcon.ADJUST,
                label = "Bend",
                showLabel = showLabels,
                selected = controller.assetTool == AssetToolMode.BEND,
                accent = StudioColors.HamptonViolet,
                onClick = { controller.toggleAssetTool(AssetToolMode.BEND) },
            )

            RailDivider()

            RailIconButton(
                icon = StudioIcon.MIRROR,
                label = "Mirror",
                showLabel = showLabels,
                selected = controller.assetMirrorLR,
                accent = StudioColors.HamptonViolet,
                onClick = {
                    controller.assetMirrorLR = !controller.assetMirrorLR
                    controller.showToast(if (controller.assetMirrorLR) "Mirror L/R ON" else "Mirror L/R OFF")
                },
            )
            RailIconButton(
                icon = StudioIcon.GRID,
                label = "Grid",
                showLabel = showLabels,
                selected = controller.showFloorGrid,
                accent = StudioColors.ColEraseBlue,
                onClick = { controller.toggleFloorGrid() },
            )
            RailIconButton(
                icon = StudioIcon.RESET_VIEW,
                label = "Reset",
                showLabel = showLabels,
                selected = false,
                accent = StudioColors.TextMuted,
                onClick = { controller.resetActiveView() },
            )

            RailDivider()

            RailIconButton(
                icon = StudioIcon.UNDO,
                label = "Undo",
                showLabel = showLabels,
                selected = false,
                accent = StudioColors.TextMuted,
                onClick = { controller.undo() },
            )
            RailIconButton(
                icon = StudioIcon.SAVE_CHECK,
                label = "Save",
                showLabel = showLabels,
                selected = true,
                accent = StudioColors.BalancedGreen,
                onClick = { controller.saveAssetEditorAndReturn(addToSceneIfNew = true) },
            )
            RailIconButton(
                icon = StudioIcon.BACK_ARROW,
                label = "Scene",
                showLabel = showLabels,
                selected = false,
                accent = StudioColors.TextMuted,
                onClick = { controller.exitAssetEditorWithoutSaving() },
            )
        } else {
            // SCENE STUDIO RAIL (Icons + Labels default · Tap active tool again to deselect!)
            RailIconButton(
                icon = StudioIcon.PEN,
                label = "Pen",
                showLabel = showLabels,
                selected = controller.sceneTool == SceneToolMode.PEN,
                accent = StudioColors.ColEraseBlue,
                onClick = { controller.toggleSceneTool(SceneToolMode.PEN) },
            )
            RailIconButton(
                icon = StudioIcon.ERASER,
                label = "Eraser",
                showLabel = showLabels,
                selected = controller.sceneTool == SceneToolMode.ERASER,
                accent = StudioColors.HamptonRed,
                onClick = { controller.toggleSceneTool(SceneToolMode.ERASER) },
            )
            RailIconButton(
                icon = StudioIcon.ADJUST,
                label = "Adjust",
                showLabel = showLabels,
                selected = controller.sceneTool == SceneToolMode.ADJUST,
                accent = StudioColors.HamptonViolet,
                onClick = { controller.toggleSceneTool(SceneToolMode.ADJUST) },
            )

            RailDivider()

            // Dedicated Unity Transform Trio (each shows its live on-object 3D gizmo!)
            RailIconButton(
                icon = StudioIcon.MOVE,
                label = "Move",
                showLabel = showLabels,
                selected = controller.sceneTool == SceneToolMode.MOVE,
                accent = GizmoColors.AxisX,
                onClick = { controller.toggleSceneTool(SceneToolMode.MOVE) },
            )
            RailIconButton(
                icon = StudioIcon.ROTATE,
                label = "Rotate",
                showLabel = showLabels,
                selected = controller.sceneTool == SceneToolMode.ROTATE,
                accent = GizmoColors.AxisY,
                onClick = { controller.toggleSceneTool(SceneToolMode.ROTATE) },
            )
            RailIconButton(
                icon = StudioIcon.SCALE,
                label = "Scale",
                showLabel = showLabels,
                selected = controller.sceneTool == SceneToolMode.SCALE,
                accent = GizmoColors.AxisZ,
                onClick = { controller.toggleSceneTool(SceneToolMode.SCALE) },
            )

            RailDivider()

            RailIconButton(
                icon = StudioIcon.ASSETS,
                label = "Assets",
                showLabel = showLabels,
                selected = false,
                accent = StudioColors.HamptonViolet,
                onClick = onOpenAssets,
            )
            RailIconButton(
                icon = StudioIcon.GRID,
                label = "Grid",
                showLabel = showLabels,
                selected = controller.showFloorGrid,
                accent = StudioColors.ColEraseBlue,
                onClick = { controller.toggleFloorGrid() },
            )
            RailIconButton(
                icon = StudioIcon.RESET_VIEW,
                label = "Reset",
                showLabel = showLabels,
                selected = false,
                accent = StudioColors.TextMuted,
                onClick = { controller.resetActiveView() },
            )

            RailDivider()

            RailIconButton(
                icon = StudioIcon.UNDO,
                label = "Undo",
                showLabel = showLabels,
                selected = false,
                accent = StudioColors.TextMuted,
                onClick = { controller.undo() },
            )
            RailIconButton(
                icon = StudioIcon.UPDATE,
                label = "Update",
                showLabel = showLabels,
                selected = hasNewUpdate,
                accent = StudioColors.BalancedGreen,
                showBadgeDot = hasNewUpdate,
                onClick = onOpenUpdates,
            )
            RailIconButton(
                icon = StudioIcon.SETTINGS,
                label = "Setup",
                showLabel = showLabels,
                selected = false,
                accent = StudioColors.TextMuted,
                onClick = onOpenSettings,
            )
        }
    }
}

@Composable
private fun RailDivider() {
    HorizontalDivider(
        color = StudioColors.PanelBorder,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun RailIconButton(
    icon: StudioIcon,
    label: String,
    showLabel: Boolean,
    selected: Boolean,
    accent: Color,
    showBadgeDot: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent.copy(alpha = 0.28f) else Color.Transparent)
            .border(
                width = 1.dp,
                color = if (selected) accent else Color.Transparent,
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .padding(vertical = if (showLabel) 5.dp else 7.dp, horizontal = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            StudioVectorIcon(
                icon = icon,
                tint = if (selected) Color.White else StudioColors.TextMuted,
                size = 17.dp,
            )
            if (showLabel) {
                Text(
                    text = label,
                    color = if (selected) Color.White else StudioColors.TextMuted,
                    fontSize = 8.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    lineHeight = 10.sp,
                )
            }
        }
        if (showBadgeDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(3.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(StudioColors.BalancedGreen),
            )
        }
    }
}
