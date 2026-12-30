package com.inventionstudio.compose

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Right Collapsible Vertical Stack — unified with LeftToolRail's exact design grammar:
 * - Single calm PanelBg container (16dp radius, 1dp PanelBorder), no nested glowing cards.
 * - TOP (Collapsible): Inspector (selected object only).
 * - BOTTOM (Collapsible): Layers (Scene) or Parts (Asset Editor) with transparent-until-selected rows.
 */
@Composable
fun RightStudioDock(
    controller: StudioController,
    onOpenAssets: () -> Unit,
    onOpenCharacterProportions: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!controller.rightDockExpanded) {
        Column(
            modifier = modifier
                .clip(RoundedCornerShape(16.dp))
                .background(StudioColors.PanelBg)
                .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(16.dp))
                .clickable { controller.rightDockExpanded = true }
                .padding(horizontal = 10.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StudioVectorIcon(StudioIcon.CHEVRON_LEFT, StudioColors.TextMuted, 14.dp)
            StudioVectorIcon(StudioIcon.INSPECTOR, StudioColors.TextMuted, 16.dp)
            StudioVectorIcon(StudioIcon.LAYERS, StudioColors.TextMuted, 16.dp)
        }
        return
    }

    val isAssetEditor = controller.screenMode == EditorScreenMode.ASSET_EDITOR
    val inspOpen = controller.inspectorExpanded
    val layOpen = controller.layersExpanded

    Column(
        modifier = modifier
            .width(276.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(16.dp))
            .background(StudioColors.PanelBg)
            .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(16.dp)),
    ) {
        // ---- TOP COLLAPSIBLE SECTION: INSPECTOR ----
        Column(
            modifier = if (inspOpen) Modifier.fillMaxWidth().weight(if (layOpen) 1.15f else 1f) else Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .clickable { controller.inspectorExpanded = !controller.inspectorExpanded }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StudioVectorIcon(
                        icon = if (inspOpen) StudioIcon.CHEVRON_DOWN else StudioIcon.CHEVRON_RIGHT,
                        tint = StudioColors.TextMuted,
                        size = 11.dp,
                    )
                    StudioVectorIcon(
                        icon = StudioIcon.INSPECTOR,
                        tint = if (inspOpen) Color.White else StudioColors.TextMuted,
                        size = 14.dp,
                    )
                    Text(
                        text = "Inspector",
                        color = StudioColors.TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    val badgeName = if (isAssetEditor) {
                        controller.selectedAssetNode()?.name
                    } else {
                        controller.activeItem()?.name
                    }
                    if (badgeName != null) {
                        Text(
                            text = badgeName,
                            color = StudioColors.TextMuted,
                            fontSize = 9.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (!isAssetEditor && (controller.activeItemId != null || controller.sceneTool != SceneToolMode.NONE)) {
                    StudioIconAction(
                        icon = StudioIcon.CLOSE,
                        active = false,
                        accent = StudioColors.TextMuted,
                        size = 12.dp,
                        onClick = { controller.deselectAll() },
                    )
                }

                StudioIconAction(
                    icon = StudioIcon.CHEVRON_RIGHT,
                    active = false,
                    accent = StudioColors.TextMuted,
                    size = 13.dp,
                    onClick = { controller.rightDockExpanded = false },
                )
            }

            if (inspOpen) {
                HorizontalDivider(
                    color = StudioColors.PanelBorder,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    UnityInspectorContent(
                        controller = controller,
                        onOpenCharacterProportions = onOpenCharacterProportions,
                    )
                }
            }
        }

        HorizontalDivider(color = StudioColors.PanelBorder)

        // ---- BOTTOM COLLAPSIBLE SECTION: LAYERS / PARTS ----
        Column(
            modifier = if (layOpen) Modifier.fillMaxWidth().weight(if (inspOpen) 0.85f else 1f) else Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .clickable { controller.layersExpanded = !controller.layersExpanded }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StudioVectorIcon(
                        icon = if (layOpen) StudioIcon.CHEVRON_DOWN else StudioIcon.CHEVRON_RIGHT,
                        tint = StudioColors.TextMuted,
                        size = 11.dp,
                    )
                    StudioVectorIcon(
                        icon = StudioIcon.LAYERS,
                        tint = if (layOpen) Color.White else StudioColors.TextMuted,
                        size = 14.dp,
                    )
                    Text(
                        text = if (isAssetEditor) "Parts" else "Layers",
                        color = StudioColors.TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                if (isAssetEditor) {
                    StudioCompactTile(
                        icon = StudioIcon.PLUS,
                        label = "Child",
                        selected = true,
                        accent = StudioColors.BalancedGreen,
                        onClick = {
                            val parentId = controller.assetSelectedNodeId ?: controller.editingAssetDraft.nodes.firstOrNull()?.id
                            if (parentId != null) controller.pullOutNewAssetChildJoint(parentId)
                        },
                    )
                } else {
                    StudioCompactTile(
                        icon = StudioIcon.PLUS,
                        label = "Asset",
                        selected = false,
                        accent = StudioColors.HamptonViolet,
                        onClick = onOpenAssets,
                    )
                    StudioCompactTile(
                        icon = StudioIcon.PLUS,
                        label = "2D",
                        selected = false,
                        accent = StudioColors.ColEraseBlue,
                        onClick = { controller.addStandalone2DSketch() },
                    )
                }
            }

            if (layOpen) {
                HorizontalDivider(
                    color = StudioColors.PanelBorder,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clickable {
                            if (!isAssetEditor) controller.deselectAll()
                        }
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (isAssetEditor) {
                        AssetPartsHierarchyList(controller = controller)
                    } else {
                        SceneLayersHierarchyList(controller = controller)
                    }
                }
            }
        }
    }
}

@Composable
private fun SceneLayersHierarchyList(controller: StudioController) {
    val parentAssets = controller.layerTree.filter { it is Character3DLayerItem || it is CustomFormLayerItem }
    val reversed = controller.layerTree.asReversed()
    for (item in reversed) {
        val isSel = controller.activeItemId == item.id
        when (item) {
            is Character3DLayerItem -> {
                val bp = controller.blueprintForId(item.blueprintId)
                AssetParentRow(
                    name = item.name,
                    subtitle = "${bp.name} · ${item.children.size}",
                    visible = item.visible,
                    locked = item.locked,
                    expanded = item.expanded,
                    selected = isSel,
                    accent = StudioColors.HamptonViolet,
                    icon = StudioIcon.ADJUST,
                    onSelect = { controller.selectLayerItem(item.id) },
                    onToggleExpand = { controller.toggleAssetExpanded(item.id) },
                    onToggleVisible = { controller.toggleItemVisibility(item.id) },
                    onToggleLocked = { controller.toggleItemLocked(item.id) },
                    onToggleLockAll = { controller.lockAssetSubtree(item.id, lockChildrenToo = true) },
                    onAddChildSketch = { controller.addChildSketchToAsset(item.id) },
                    onEditAsset = null,
                    onMoveUp = { controller.moveItemUp(item.id) },
                    onMoveDown = { controller.moveItemDown(item.id) },
                    onDelete = { controller.deleteItem(item.id) },
                )
                if (item.expanded) {
                    for (child in item.children.asReversed()) {
                        ChildSketchPlaneRow(
                            child = child,
                            parentAssets = parentAssets,
                            selected = controller.activeItemId == child.id,
                            flatEditing = controller.editingFlatSketchId == child.id,
                            onSelect = { controller.selectLayerItem(child.id) },
                            onDoubleTapFlat = { controller.enterSketchFlatEdit(child.id) },
                            onToggleVisible = { controller.toggleItemVisibility(child.id) },
                            onToggleLocked = { controller.toggleItemLocked(child.id) },
                            onMoveToParent = { newPid -> controller.reparentChildSketchToAsset(child.id, newPid) },
                            onDetach = { controller.detachChildSketchToTopLevel(child.id) },
                            onDelete = { controller.deleteItem(child.id) },
                        )
                    }
                }
            }

            is CustomFormLayerItem -> {
                AssetParentRow(
                    name = item.name,
                    subtitle = "${item.blueprint.nodes.size} parts · ${item.children.size}",
                    visible = item.visible,
                    locked = item.locked,
                    expanded = item.expanded,
                    selected = isSel,
                    accent = StudioColors.BalancedGreen,
                    icon = StudioIcon.ASSETS,
                    onSelect = { controller.selectLayerItem(item.id) },
                    onToggleExpand = { controller.toggleAssetExpanded(item.id) },
                    onToggleVisible = { controller.toggleItemVisibility(item.id) },
                    onToggleLocked = { controller.toggleItemLocked(item.id) },
                    onToggleLockAll = { controller.lockAssetSubtree(item.id, lockChildrenToo = true) },
                    onAddChildSketch = { controller.addChildSketchToAsset(item.id) },
                    onEditAsset = { controller.openAssetInFullScreenEditor(item.blueprint, targetLayerId = item.id) },
                    onMoveUp = { controller.moveItemUp(item.id) },
                    onMoveDown = { controller.moveItemDown(item.id) },
                    onDelete = { controller.deleteItem(item.id) },
                )
                if (item.expanded) {
                    for (child in item.children.asReversed()) {
                        ChildSketchPlaneRow(
                            child = child,
                            parentAssets = parentAssets,
                            selected = controller.activeItemId == child.id,
                            flatEditing = controller.editingFlatSketchId == child.id,
                            onSelect = { controller.selectLayerItem(child.id) },
                            onDoubleTapFlat = { controller.enterSketchFlatEdit(child.id) },
                            onToggleVisible = { controller.toggleItemVisibility(child.id) },
                            onToggleLocked = { controller.toggleItemLocked(child.id) },
                            onMoveToParent = { newPid -> controller.reparentChildSketchToAsset(child.id, newPid) },
                            onDetach = { controller.detachChildSketchToTopLevel(child.id) },
                            onDelete = { controller.deleteItem(child.id) },
                        )
                    }
                }
            }

            is SketchLayerItem -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSel) StudioColors.ColEraseBlue.copy(alpha = 0.22f) else Color.Transparent)
                        .border(1.dp, if (isSel) StudioColors.ColEraseBlue else Color.Transparent, RoundedCornerShape(10.dp))
                        .clickable { controller.selectLayerItem(item.id) }
                        .padding(horizontal = 5.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        EyeAction(item.visible) { controller.toggleItemVisibility(item.id) }
                        LockAction(item.locked) { controller.toggleItemLocked(item.id) }
                        StudioVectorIcon(
                            StudioIcon.PEN,
                            if (isSel) Color.White else StudioColors.TextMuted,
                            13.dp,
                            modifier = Modifier.padding(horizontal = 3.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.name,
                                color = if (isSel) Color.White else StudioColors.TextPrimary,
                                fontSize = 10.sp,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${item.strokes.size} strokes",
                                color = StudioColors.TextMuted,
                                fontSize = 8.sp,
                            )
                        }
                        TrashAction(enabled = !item.locked) { controller.deleteItem(item.id) }
                    }
                    if (isSel && parentAssets.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(start = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StudioVectorIcon(StudioIcon.INDENT, StudioColors.TextMuted, 11.dp)
                            parentAssets.forEach { pa ->
                                StudioOptionChip(
                                    label = pa.name,
                                    selected = false,
                                    accent = StudioColors.HamptonTerracotta,
                                    onClick = { controller.reparentStandaloneSketchAsChild(item.id, pa.id) },
                                )
                            }
                        }
                    }
                }
            }

            is ChildSketchPlaneItem -> Unit
        }
    }
}

@Composable
private fun AssetParentRow(
    name: String,
    subtitle: String,
    visible: Boolean,
    locked: Boolean,
    expanded: Boolean,
    selected: Boolean,
    accent: Color,
    icon: StudioIcon,
    onSelect: () -> Unit,
    onToggleExpand: () -> Unit,
    onToggleVisible: () -> Unit,
    onToggleLocked: () -> Unit,
    onToggleLockAll: () -> Unit,
    onAddChildSketch: () -> Unit,
    onEditAsset: (() -> Unit)?,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent.copy(alpha = 0.22f) else Color.Transparent)
            .border(1.dp, if (selected) accent else Color.Transparent, RoundedCornerShape(10.dp))
            .clickable(onClick = onSelect)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            StudioIconAction(
                icon = if (expanded) StudioIcon.CHEVRON_DOWN else StudioIcon.CHEVRON_RIGHT,
                active = false,
                accent = StudioColors.TextMuted,
                size = 10.dp,
                onClick = onToggleExpand,
            )
            EyeAction(visible, onToggleVisible)
            LockAction(locked, onToggleLocked)
            StudioVectorIcon(
                icon = icon,
                tint = if (selected) Color.White else accent,
                size = 13.dp,
                modifier = Modifier.padding(horizontal = 3.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    color = if (selected) Color.White else StudioColors.TextPrimary,
                    fontSize = 10.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    color = StudioColors.TextMuted,
                    fontSize = 8.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            StudioIconAction(
                icon = StudioIcon.PLUS,
                active = false,
                accent = StudioColors.HamptonTerracotta,
                size = 12.dp,
                onClick = onAddChildSketch,
            )
            TrashAction(enabled = !locked, onClick = onDelete)
        }

        if (selected) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onEditAsset != null) {
                    StudioCompactTile(
                        icon = StudioIcon.SCULPT,
                        label = "Edit",
                        selected = true,
                        accent = StudioColors.WarningAmber,
                        onClick = onEditAsset,
                    )
                }
                StudioCompactTile(
                    icon = if (locked) StudioIcon.LOCK_OPEN else StudioIcon.LOCK_CLOSED,
                    label = if (locked) "Unlock" else "Lock All",
                    selected = locked,
                    accent = StudioColors.WarningAmber,
                    onClick = onToggleLockAll,
                )
                StudioIconAction(StudioIcon.CHEVRON_UP, false, StudioColors.TextMuted, 11.dp, onClick = onMoveUp)
                StudioIconAction(StudioIcon.CHEVRON_DOWN, false, StudioColors.TextMuted, 11.dp, onClick = onMoveDown)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChildSketchPlaneRow(
    child: ChildSketchPlaneItem,
    parentAssets: List<StudioLayerItem>,
    selected: Boolean,
    flatEditing: Boolean,
    onSelect: () -> Unit,
    onDoubleTapFlat: () -> Unit,
    onToggleVisible: () -> Unit,
    onToggleLocked: () -> Unit,
    onMoveToParent: (String) -> Unit,
    onDetach: () -> Unit,
    onDelete: () -> Unit,
) {
    val activeAccent = if (flatEditing) StudioColors.HamptonViolet else StudioColors.HamptonTerracotta
    val isActive = selected || flatEditing

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isActive) activeAccent.copy(alpha = 0.22f) else Color.Transparent)
            .border(1.dp, if (isActive) activeAccent else Color.Transparent, RoundedCornerShape(10.dp))
            .combinedClickable(
                onClick = onSelect,
                onDoubleClick = onDoubleTapFlat,
            )
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            EyeAction(child.visible, onToggleVisible)
            LockAction(child.locked, onToggleLocked)
            StudioVectorIcon(
                icon = StudioIcon.FLAT_PLANE,
                tint = if (isActive) Color.White else StudioColors.TextMuted,
                size = 12.dp,
                modifier = Modifier.padding(horizontal = 3.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = child.name,
                    color = if (isActive) Color.White else StudioColors.TextPrimary,
                    fontSize = 9.5.sp,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${child.anchorJointId} · ${child.planeStrokes.size}",
                    color = StudioColors.TextMuted,
                    fontSize = 8.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TrashAction(enabled = !child.locked, onClick = onDelete)
        }
        if (selected) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StudioCompactTile(
                    icon = StudioIcon.OUTDENT,
                    label = "Top",
                    selected = false,
                    accent = StudioColors.ColEraseBlue,
                    onClick = onDetach,
                )
                parentAssets.filter { it.id != child.parentAssetId }.forEach { other ->
                    StudioOptionChip(
                        label = other.name,
                        selected = false,
                        accent = StudioColors.HamptonViolet,
                        onClick = { onMoveToParent(other.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AssetPartsHierarchyList(controller: StudioController) {
    val ordered = controller.orderedAssetNodesWithDepth()
    for ((nd, depth) in ordered) {
        val isSel = controller.assetSelectedNodeId == nd.id
        val canDelete = nd.parentId != null && !nd.locked
        val indentDp = (depth.coerceAtMost(5) * 12).dp
        val shapeIcon = when (nd.shape) {
            com.inventionstudio.rig3d.HamptonVolumeType.BOX -> StudioIcon.FORM_BOX
            com.inventionstudio.rig3d.HamptonVolumeType.CYLINDER -> StudioIcon.FORM_CYLINDER
            com.inventionstudio.rig3d.HamptonVolumeType.EGG -> StudioIcon.FORM_EGG
            com.inventionstudio.rig3d.HamptonVolumeType.NONE -> StudioIcon.FORM_JOINT
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = indentDp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (isSel) StudioColors.HamptonTerracotta.copy(alpha = 0.24f) else Color.Transparent)
                .border(1.dp, if (isSel) StudioColors.HamptonTerracotta else Color.Transparent, RoundedCornerShape(10.dp))
                .clickable { controller.selectAssetNode(nd.id) }
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EyeAction(nd.visible) { controller.toggleAssetNodeVisible(nd.id) }
                LockAction(nd.locked) { controller.toggleAssetNodeLocked(nd.id) }
                StudioVectorIcon(
                    icon = shapeIcon,
                    tint = if (isSel) Color.White else StudioColors.TextMuted,
                    size = 13.dp,
                    modifier = Modifier.padding(horizontal = 3.dp),
                )
                Text(
                    text = nd.name,
                    color = when {
                        !nd.visible -> StudioColors.TextMuted.copy(alpha = 0.55f)
                        isSel -> Color.White
                        else -> StudioColors.TextPrimary
                    },
                    fontSize = 10.sp,
                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TrashAction(enabled = canDelete) {
                    controller.deleteAssetNodeById(nd.id)
                }
            }
            if (isSel) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (nd.parentId != null) {
                        StudioCompactTile(
                            icon = StudioIcon.INDENT,
                            label = "Child",
                            selected = false,
                            accent = StudioColors.HamptonViolet,
                            onClick = { controller.indentAssetNode(nd.id) },
                        )
                        StudioCompactTile(
                            icon = StudioIcon.OUTDENT,
                            label = "Up",
                            selected = false,
                            accent = StudioColors.ColEraseBlue,
                            onClick = { controller.unindentAssetNode(nd.id) },
                        )
                    }
                    StudioCompactTile(
                        icon = if (nd.locked) StudioIcon.LOCK_OPEN else StudioIcon.LOCK_CLOSED,
                        label = if (nd.locked) "Unlock" else "Lock Tree",
                        selected = nd.locked,
                        accent = StudioColors.WarningAmber,
                        onClick = { controller.toggleAssetSubtreeLocked(nd.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun EyeAction(visible: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(5.dp),
        contentAlignment = Alignment.Center,
    ) {
        StudioVectorIcon(
            icon = if (visible) StudioIcon.EYE_OPEN else StudioIcon.EYE_CLOSED,
            tint = if (visible) StudioColors.TextMuted else StudioColors.TextMuted.copy(alpha = 0.42f),
            size = 12.dp,
        )
    }
}

@Composable
private fun LockAction(locked: Boolean, onClick: () -> Unit) {
    StudioIconAction(
        icon = if (locked) StudioIcon.LOCK_CLOSED else StudioIcon.LOCK_OPEN,
        active = locked,
        accent = StudioColors.WarningAmber,
        size = 12.dp,
        enabled = true,
        onClick = onClick,
    )
}

@Composable
private fun TrashAction(enabled: Boolean, onClick: () -> Unit) {
    StudioIconAction(
        icon = StudioIcon.TRASH,
        active = false,
        accent = StudioColors.HamptonRed,
        size = 12.dp,
        enabled = enabled,
        onClick = onClick,
    )
}
