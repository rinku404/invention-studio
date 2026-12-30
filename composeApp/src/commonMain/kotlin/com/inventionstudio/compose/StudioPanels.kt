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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
    onOpenCharacterEditor: (charLayerId: String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenUpdates: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val updateState by appUpdater.state.collectAsState()
    var layersExpanded by remember { mutableStateOf(false) }

    val activeItem = controller.activeItem()
    val hasStrokes = controller.hasActiveSketchStrokes()

    Box(modifier = modifier.fillMaxSize().padding(12.dp)) {
        // 1. Minimal Top-Left Bar: Pen | Eraser | Adjust · Pose to Sketch · (Clear)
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
                    selected = controller.toolMode == StudioToolMode.PEN,
                    onClick = { controller.selectPenMode() },
                )
                StudioChipButton(
                    text = "Eraser",
                    accent = StudioColors.HamptonRed,
                    selected = controller.toolMode == StudioToolMode.ERASER,
                    onClick = { controller.selectEraserMode() },
                )
                StudioChipButton(
                    text = "Adjust",
                    accent = StudioColors.HamptonViolet,
                    selected = controller.toolMode == StudioToolMode.ADJUST,
                    onClick = { controller.selectAdjustMode() },
                )
                StudioChipButton(
                    text = "Transform",
                    accent = StudioColors.HamptonTerracotta,
                    selected = controller.toolMode == StudioToolMode.TRANSFORM,
                    onClick = { controller.selectTransformMode() },
                )
                StudioChipButton(
                    text = "Orbit",
                    accent = StudioColors.WarningAmber,
                    selected = controller.toolMode == StudioToolMode.ORBIT,
                    onClick = { controller.selectOrbitMode() },
                )
            }

            VerticalHairline()

            if (controller.isAiBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = StudioColors.BalancedGreen,
                )
            }
            StudioChipButton(
                text = "Pose to Sketch",
                accent = StudioColors.BalancedGreen,
                selected = false,
                onClick = { controller.poseActiveCharacterToSketch() },
            )

            if (hasStrokes) {
                StudioChipButton(
                    text = "Clear",
                    accent = StudioColors.TextMuted,
                    selected = false,
                    onClick = { controller.clearActiveSketch() },
                )
            }
        }

        // 1b. Transform / Scene Inspection / Quick View-Orientation Strip
        val inspectCam = controller.sceneInspectCamera
        val isTransformMode = controller.toolMode == StudioToolMode.TRANSFORM
        val showAngleStrip = controller.toolMode == StudioToolMode.ADJUST ||
            controller.toolMode == StudioToolMode.ORBIT ||
            isTransformMode ||
            inspectCam != null
        if (showAngleStrip) {
            val activeCam = controller.effectiveViewportCamera()
            val folderName = controller.activeViewFolder()?.name ?: "Folder"
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 50.dp)
                    .horizontalScroll(rememberScrollState())
                    .clip(RoundedCornerShape(12.dp))
                    .background(StudioColors.PanelBg)
                    .border(
                        width = 1.dp,
                        color = when {
                            isTransformMode -> StudioColors.HamptonTerracotta
                            inspectCam != null -> StudioColors.WarningAmber
                            else -> StudioColors.PanelBorder
                        },
                        shape = RoundedCornerShape(12.dp),
                    )
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (isTransformMode) {
                    val targetName = controller.activeItem()?.name ?: "Layer"
                    Text(
                        text = "Transform \"$targetName\" · Fingers: Move/Pinch-Scale · S-Pen: Rotate",
                        color = StudioColors.HamptonTerracotta,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    StudioChipButton(
                        text = "Reset",
                        accent = StudioColors.HamptonRed,
                        selected = false,
                        onClick = { controller.resetActiveLayerTransform() },
                    )
                } else {
                    if (inspectCam != null) {
                        Text(
                            text = if (controller.toolMode == StudioToolMode.ORBIT) {
                                "Scene (${inspectCam.yawDeg.toInt()}°/${inspectCam.pitchDeg.toInt()}°) · Fingers: Move/Zoom · S-Pen: Rotate"
                            } else {
                                "Scene View (${inspectCam.yawDeg.toInt()}° / ${inspectCam.pitchDeg.toInt()}°)"
                            },
                            color = StudioColors.WarningAmber,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        StudioChipButton(
                            text = "Back to $folderName",
                            accent = StudioColors.ColEraseBlue,
                            selected = false,
                            onClick = { controller.returnToActiveFolderView() },
                        )
                        StudioChipButton(
                            text = "Save to $folderName",
                            accent = StudioColors.BalancedGreen,
                            selected = true,
                            onClick = { controller.requestSaveInspectCameraToFolder("Save current scene view angle") },
                        )
                        VerticalHairline()
                    }
                    listOf(
                        "Front" to 0f,
                        "3/4 L" to 45f,
                        "Side L" to 90f,
                        "Back" to 180f,
                        "Side R" to -90f,
                        "3/4 R" to -45f,
                    ).forEach { (label, yaw) ->
                        val diff = kotlin.math.abs(((activeCam.yawDeg - yaw + 540f) % 360f) - 180f)
                        StudioChipButton(
                            text = label,
                            accent = StudioColors.HamptonViolet,
                            selected = diff < 18f,
                            onClick = { controller.previewSceneViewYaw(yaw, label) },
                        )
                    }
                    VerticalHairline()
                    StudioChipButton(
                        text = if (controller.showFloorGrid) "Grid ON" else "Grid OFF",
                        accent = StudioColors.ColEraseBlue,
                        selected = controller.showFloorGrid,
                        onClick = { controller.toggleFloorGrid() },
                    )
                }
            }
        }

        // 2. Tiny Top-Right Utility Pair: Update + Settings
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

        // 3. Bottom-Left ibisPaint-Style Collapsible Folder & Layer Dock
        IbisLayerDock(
            controller = controller,
            activeItem = activeItem,
            expanded = layersExpanded,
            onToggleExpanded = { layersExpanded = !layersExpanded },
            onPickCharacterForLayer = onOpenCharacterEditor,
            modifier = Modifier.align(Alignment.BottomStart),
        )

        // 4. Subtle 1-Second Corner Toast Pill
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
private fun IbisLayerDock(
    controller: StudioController,
    activeItem: StudioLayerItem?,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onPickCharacterForLayer: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .width(360.dp)
                    .heightIn(max = 420.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(StudioColors.PanelBg)
                    .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(14.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Header: + Folder | + Sketch | + 3D | Grid
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Layers",
                        color = StudioColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        StudioChipButton(
                            text = if (controller.showFloorGrid) "Grid" else "No Grid",
                            accent = StudioColors.ColEraseBlue,
                            selected = controller.showFloorGrid,
                            onClick = { controller.toggleFloorGrid() },
                        )
                        StudioChipButton(
                            text = "+ Folder",
                            accent = StudioColors.HamptonTerracotta,
                            selected = false,
                            onClick = { controller.createCharacterFolder() },
                        )
                        StudioChipButton(
                            text = "+ Sketch",
                            accent = StudioColors.ColEraseBlue,
                            selected = false,
                            onClick = { controller.addSketchLayer() },
                        )
                        StudioChipButton(
                            text = "+ 3D",
                            accent = StudioColors.HamptonViolet,
                            selected = false,
                            onClick = { controller.addCharacter3DLayer() },
                        )
                    }
                }

                HorizontalDivider(color = StudioColors.PanelBorder)

                // ibisPaint top-to-bottom folder tree (highest render order on top)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val rootTopFirst = controller.layerTree.reversed()
                    rootTopFirst.forEachIndexed { idx, rootItem ->
                        when (rootItem) {
                            is LayerFolderItem -> {
                                FolderRowCard(
                                    folder = rootItem,
                                    isSelected = controller.activeItemId == rootItem.id,
                                    isActiveCamera = controller.activeViewFolderId == rootItem.id && !controller.isInspectingScene(),
                                    canMoveUp = idx > 0,
                                    canMoveDown = idx < rootTopFirst.lastIndex,
                                    canDelete = controller.layerTree.size > 1,
                                    onSelect = { controller.selectLayerItem(rootItem.id) },
                                    onJumpCamera = { controller.jumpToFolderView(rootItem.id) },
                                    onToggleExpand = { controller.toggleFolderExpanded(rootItem.id) },
                                    onToggleVisible = { controller.toggleItemVisibility(rootItem.id) },
                                    onMoveUp = { controller.moveItemUp(rootItem.id) },
                                    onMoveDown = { controller.moveItemDown(rootItem.id) },
                                    onDelete = { controller.deleteItem(rootItem.id) },
                                )
                                if (rootItem.expanded) {
                                    val childrenTopFirst = rootItem.children.reversed()
                                    childrenTopFirst.forEachIndexed { cIdx, child ->
                                        LeafLayerCard(
                                            item = child,
                                            indented = true,
                                            isSelected = controller.activeItemId == child.id,
                                            canMoveUp = cIdx > 0,
                                            canMoveDown = cIdx < childrenTopFirst.lastIndex,
                                            controller = controller,
                                            onSelect = { controller.selectLayerItem(child.id) },
                                            onToggleVisible = { controller.toggleItemVisibility(child.id) },
                                            onMoveUp = { controller.moveItemUp(child.id) },
                                            onMoveDown = { controller.moveItemDown(child.id) },
                                            onDelete = { controller.deleteItem(child.id) },
                                            onOpacityChange = { controller.setItemOpacity(child.id, it) },
                                            onPickCharacter = { onPickCharacterForLayer(child.id) },
                                        )
                                    }
                                }
                            }

                            is SketchLayerItem, is Character3DLayerItem -> {
                                LeafLayerCard(
                                    item = rootItem,
                                    indented = false,
                                    isSelected = controller.activeItemId == rootItem.id,
                                    canMoveUp = idx > 0,
                                    canMoveDown = idx < rootTopFirst.lastIndex,
                                    controller = controller,
                                    onSelect = { controller.selectLayerItem(rootItem.id) },
                                    onToggleVisible = { controller.toggleItemVisibility(rootItem.id) },
                                    onMoveUp = { controller.moveItemUp(rootItem.id) },
                                    onMoveDown = { controller.moveItemDown(rootItem.id) },
                                    onDelete = { controller.deleteItem(rootItem.id) },
                                    onOpacityChange = { controller.setItemOpacity(rootItem.id, it) },
                                    onPickCharacter = { onPickCharacterForLayer(rootItem.id) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Compact Bottom-Left Pill: active layer dot + name + quick eye toggle + Layers toggle
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(StudioColors.PanelBg)
                .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            val dotColor = when (activeItem) {
                is Character3DLayerItem -> StudioColors.HamptonViolet
                is LayerFolderItem -> StudioColors.HamptonTerracotta
                else -> StudioColors.ColEraseBlue
            }
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = activeItem?.name ?: "Layer",
                color = StudioColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 130.dp),
            )
            if (activeItem != null) {
                SmallIconChip(
                    text = if (activeItem.visible) "👁" else "—",
                    active = activeItem.visible,
                    onClick = { controller.toggleItemVisibility(activeItem.id) },
                )
            }
            StudioChipButton(
                text = if (expanded) "Layers ▼" else "Layers ▲",
                accent = StudioColors.HamptonViolet,
                selected = expanded,
                onClick = onToggleExpanded,
            )
        }
    }
}

@Composable
private fun FolderRowCard(
    folder: LayerFolderItem,
    isSelected: Boolean,
    isActiveCamera: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canDelete: Boolean,
    onSelect: () -> Unit,
    onJumpCamera: () -> Unit,
    onToggleExpand: () -> Unit,
    onToggleVisible: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) Color(0xFF2E2A24) else StudioColors.PanelElevated)
            .border(
                width = 1.dp,
                color = if (isSelected) StudioColors.HamptonTerracotta else StudioColors.PanelBorder,
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onSelect)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        SmallIconChip(
            text = if (folder.expanded) "▼" else "▶",
            active = true,
            onClick = onToggleExpand,
        )
        SmallIconChip(
            text = if (folder.visible) "👁" else "—",
            active = folder.visible,
            onClick = onToggleVisible,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "📁 ${folder.name} (${folder.children.size})",
                color = StudioColors.TextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (isActiveCamera) StudioColors.BalancedGreen.copy(alpha = 0.25f) else StudioColors.StudioBg)
                    .border(
                        width = 1.dp,
                        color = if (isActiveCamera) StudioColors.BalancedGreen else StudioColors.PanelBorder,
                        shape = RoundedCornerShape(5.dp),
                    )
                    .clickable(onClick = onJumpCamera)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            ) {
                Text(
                    text = "📷 ${folder.savedCamera.yawDeg.toInt()}° / ${folder.savedCamera.pitchDeg.toInt()}°",
                    color = if (isActiveCamera) StudioColors.BalancedGreen else StudioColors.TextMuted,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        SmallIconChip(text = "▲", active = canMoveUp, enabled = canMoveUp, onClick = onMoveUp)
        SmallIconChip(text = "▼", active = canMoveDown, enabled = canMoveDown, onClick = onMoveDown)
        if (canDelete) {
            SmallIconChip(text = "×", active = false, onClick = onDelete)
        }
    }
}

@Composable
private fun LeafLayerCard(
    item: StudioLayerItem,
    indented: Boolean,
    isSelected: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    controller: StudioController,
    onSelect: () -> Unit,
    onToggleVisible: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
    onOpacityChange: (Float) -> Unit,
    onPickCharacter: () -> Unit,
) {
    val accent = when (item) {
        is Character3DLayerItem -> StudioColors.HamptonViolet
        else -> StudioColors.ColEraseBlue
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = if (indented) 18.dp else 0.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) Color(0xFF28303E) else StudioColors.PanelElevated)
            .border(
                width = 1.dp,
                color = if (isSelected) accent else StudioColors.PanelBorder,
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onSelect)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            SmallIconChip(
                text = if (item.visible) "👁" else "—",
                active = item.visible,
                onClick = onToggleVisible,
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    color = StudioColors.TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                when (item) {
                    is SketchLayerItem -> {
                        Text(
                            text = "Sketch · ${item.strokes.size} strokes",
                            color = StudioColors.TextMuted,
                            fontSize = 9.sp,
                        )
                    }
                    is Character3DLayerItem -> {
                        val bpName = controller.blueprintForId(item.blueprintId).name
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(StudioColors.HamptonTerracotta.copy(alpha = 0.25f))
                                    .border(1.dp, StudioColors.HamptonTerracotta.copy(alpha = 0.7f), RoundedCornerShape(5.dp))
                                    .clickable(onClick = onPickCharacter)
                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    text = "$bpName ▾",
                                    color = StudioColors.TextPrimary,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(if (item.showBaseForms) StudioColors.HamptonViolet.copy(alpha = 0.3f) else StudioColors.StudioBg)
                                        .clickable { controller.toggleCharacterForms(item.id) }
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        text = if (item.showBaseForms) "Forms ON" else "Forms OFF",
                                        color = StudioColors.TextPrimary,
                                        fontSize = 9.sp,
                                    )
                                }
                            }
                        }
                    }
                    is LayerFolderItem -> Unit
                }
            }

            SmallIconChip(text = "▲", active = canMoveUp, enabled = canMoveUp, onClick = onMoveUp)
            SmallIconChip(text = "▼", active = canMoveDown, enabled = canMoveDown, onClick = onMoveDown)
            SmallIconChip(text = "×", active = false, onClick = onDelete)
        }

        if (isSelected) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Op ${(item.opacity * 100).toInt()}%",
                    color = StudioColors.TextMuted,
                    fontSize = 9.sp,
                    modifier = Modifier.width(42.dp),
                )
                Slider(
                    value = item.opacity,
                    onValueChange = onOpacityChange,
                    valueRange = 0.05f..1f,
                    modifier = Modifier.weight(1f).height(20.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent,
                    ),
                )
            }
        }
    }
}

@Composable
private fun SmallIconChip(
    text: String,
    active: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (active) StudioColors.ColEraseBlue.copy(alpha = 0.28f) else StudioColors.StudioBg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (enabled) StudioColors.TextPrimary else StudioColors.TextMuted.copy(alpha = 0.4f),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
        )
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
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (selected) Color.White else StudioColors.TextPrimary,
            fontSize = 11.sp,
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
