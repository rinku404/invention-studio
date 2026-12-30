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
 * Right Collapsible Vertical Stack (No Tabs!):
 * - TOP (Collapsible): Unity Inspector — ONLY the selected object's Transform/Properties.
 * - BOTTOM (Collapsible): Layers Hierarchy (in Scene Studio) or Parts & Joints Tree (in Asset Editor).
 */
@Composable
fun RightStudioDock(
    controller: StudioController,
    onOpenAssets: () -> Unit,
    onOpenCharacterProportions: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!controller.rightDockExpanded) {
        // Slim right-edge expand handle (>94% pure canvas!)
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(12.dp))
                .background(StudioColors.PanelBg)
                .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(12.dp))
                .clickable { controller.rightDockExpanded = true }
                .padding(horizontal = 8.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("◀", color = StudioColors.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                StudioVectorIcon(StudioIcon.INSPECTOR, StudioColors.HamptonTerracotta, 15.dp)
                StudioVectorIcon(StudioIcon.LAYERS, StudioColors.HamptonViolet, 15.dp)
            }
        }
        return
    }

    val isAssetEditor = controller.screenMode == EditorScreenMode.ASSET_EDITOR
    val inspOpen = controller.inspectorExpanded
    val layOpen = controller.layersExpanded

    Column(
        modifier = modifier
            .width(292.dp)
            .fillMaxHeight()
            .clip(RoundedCornerShape(16.dp))
            .background(StudioColors.PanelBg)
            .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(16.dp)),
    ) {
        // Compact Top Mode Header + Whole-Dock Collapse
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF161920))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (isAssetEditor) "ASSET EDITOR · ON-PART PULL" else "S-PEN EDIT · FINGERS VIEW",
                color = if (isAssetEditor) StudioColors.WarningAmber else StudioColors.BalancedGreen,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(StudioColors.PanelElevated)
                    .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(6.dp))
                    .clickable { controller.rightDockExpanded = false }
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text("▶", color = StudioColors.TextMuted, fontSize = 10.sp)
            }
        }

        HorizontalDivider(color = StudioColors.PanelBorder)

        // ---- TOP COLLAPSIBLE SECTION: UNITY INSPECTOR ----
        Column(
            modifier = if (inspOpen) Modifier.fillMaxWidth().weight(if (layOpen) 1.15f else 1f) else Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF1A1E26))
                    .clickable { controller.inspectorExpanded = !controller.inspectorExpanded }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(if (inspOpen) "▼" else "▶", color = StudioColors.TextMuted, fontSize = 9.sp)
                StudioVectorIcon(StudioIcon.INSPECTOR, StudioColors.HamptonTerracotta, 14.dp)
                Text("Inspector", color = StudioColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                val badgeName = if (isAssetEditor) {
                    controller.selectedAssetNode()?.name ?: "None"
                } else {
                    controller.activeItem()?.name ?: "None"
                }
                Text(
                    text = badgeName,
                    color = StudioColors.TextMuted,
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (!isAssetEditor && (controller.activeItemId != null || controller.sceneTool != SceneToolMode.NONE)) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(StudioColors.PanelElevated)
                            .clickable { controller.deselectAll() }
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text("×", color = StudioColors.TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (inspOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(8.dp),
                ) {
                    UnityInspectorContent(
                        controller = controller,
                        onOpenCharacterProportions = onOpenCharacterProportions,
                    )
                }
            }
        }

        HorizontalDivider(color = StudioColors.PanelBorder)

        // ---- BOTTOM COLLAPSIBLE SECTION: LAYERS / PARTS & JOINTS ----
        Column(
            modifier = if (layOpen) Modifier.fillMaxWidth().weight(if (inspOpen) 0.85f else 1f) else Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF1A1E26))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f).clickable { controller.layersExpanded = !controller.layersExpanded },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(if (layOpen) "▼" else "▶", color = StudioColors.TextMuted, fontSize = 9.sp)
                    StudioVectorIcon(StudioIcon.LAYERS, StudioColors.HamptonViolet, 14.dp)
                    Text(
                        text = if (isAssetEditor) "Parts & Joints" else "Layers",
                        color = StudioColors.TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (isAssetEditor) {
                    SmallActionPill("+ Child", StudioColors.BalancedGreen, true) {
                        val parentId = controller.assetSelectedNodeId ?: controller.editingAssetDraft.nodes.firstOrNull()?.id
                        if (parentId != null) controller.pullOutNewAssetChildJoint(parentId)
                    }
                } else {
                    SmallActionPill("+ Asset", StudioColors.HamptonViolet, true, onClick = onOpenAssets)
                    SmallActionPill("+ 2D", StudioColors.ColEraseBlue, false) { controller.addStandalone2DSketch() }
                }
            }

            if (layOpen) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clickable {
                            if (!isAssetEditor) controller.deselectAll()
                        }
                        .verticalScroll(rememberScrollState())
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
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

@OptIn(ExperimentalFoundationApi::class)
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
                    subtitle = "${bp.name} · ${item.children.size} planes",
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
                    subtitle = "${item.blueprint.nodes.size} joints · ${item.children.size} planes",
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
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (isSel) Color(0xFF222B3B) else StudioColors.PanelElevated)
                        .border(1.dp, if (isSel) StudioColors.ColEraseBlue else StudioColors.PanelBorder, RoundedCornerShape(9.dp))
                        .clickable { controller.selectLayerItem(item.id) }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        EyeToggleButton(item.visible) { controller.toggleItemVisibility(item.id) }
                        LockToggleButton(item.locked) { controller.toggleItemLocked(item.id) }
                        StudioVectorIcon(StudioIcon.PEN, StudioColors.ColEraseBlue, 12.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.name, color = StudioColors.TextPrimary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("2D Sketch · ${item.strokes.size} strokes", color = StudioColors.TextMuted, fontSize = 8.sp)
                        }
                        TrashActionButton(enabled = !item.locked) { controller.deleteItem(item.id) }
                    }
                    if (isSel && parentAssets.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Child of:", color = StudioColors.TextMuted, fontSize = 8.sp)
                            parentAssets.forEach { pa ->
                                SmallActionPill("↳ ${pa.name}", StudioColors.HamptonTerracotta, false) {
                                    controller.reparentStandaloneSketchAsChild(item.id, pa.id)
                                }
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
            .background(if (selected) accent.copy(alpha = 0.18f) else StudioColors.PanelElevated)
            .border(1.dp, if (selected) accent else StudioColors.PanelBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onSelect)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(StudioColors.StudioBg)
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Text(if (expanded) "▼" else "▶", color = StudioColors.TextMuted, fontSize = 8.sp)
            }
            EyeToggleButton(visible, onToggleVisible)
            LockToggleButton(locked, onToggleLocked)
            StudioVectorIcon(icon, accent, 12.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(name, color = StudioColors.TextPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = StudioColors.TextMuted, fontSize = 8.sp, maxLines = 1)
            }
            SmallActionPill("+ Sk", StudioColors.HamptonTerracotta, true, onClick = onAddChildSketch)
            TrashActionButton(enabled = !locked, onClick = onDelete)
        }
        if (selected) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onEditAsset != null) {
                    SmallActionPill("Edit Form", StudioColors.WarningAmber, true, onClick = onEditAsset)
                }
                SmallActionPill(if (locked) "Unlock All" else "Lock All", StudioColors.WarningAmber, locked, onClick = onToggleLockAll)
                SmallActionPill("▲", StudioColors.TextMuted, false, onClick = onMoveUp)
                SmallActionPill("▼", StudioColors.TextMuted, false, onClick = onMoveDown)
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
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                when {
                    flatEditing -> StudioColors.HamptonViolet.copy(alpha = 0.28f)
                    selected -> StudioColors.HamptonTerracotta.copy(alpha = 0.22f)
                    else -> StudioColors.PanelElevated
                },
            )
            .border(
                width = 1.dp,
                color = when {
                    flatEditing -> StudioColors.HamptonViolet
                    selected -> StudioColors.HamptonTerracotta
                    else -> StudioColors.PanelBorder
                },
                shape = RoundedCornerShape(8.dp),
            )
            .combinedClickable(
                onClick = onSelect,
                onDoubleClick = onDoubleTapFlat,
            )
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            EyeToggleButton(child.visible, onToggleVisible)
            LockToggleButton(child.locked, onToggleLocked)
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(child.name, color = StudioColors.TextPrimary, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text(
                        text = child.anchorJointId,
                        color = Color(0xFFC4B5FD),
                        fontSize = 7.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(StudioColors.HamptonViolet.copy(alpha = 0.28f))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
                Text("2× tap flat · ${child.planeStrokes.size} strokes", color = StudioColors.TextMuted, fontSize = 7.5.sp)
            }
            TrashActionButton(enabled = !child.locked, onClick = onDelete)
        }
        if (selected) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SmallActionPill("← Top", StudioColors.ColEraseBlue, false, onClick = onDetach)
                parentAssets.filter { it.id != child.parentAssetId }.forEach { other ->
                    SmallActionPill("↳ ${other.name}", StudioColors.HamptonViolet, false) {
                        onMoveToParent(other.id)
                    }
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
        val indentDp = (depth.coerceAtMost(5) * 11).dp
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = indentDp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (isSel) StudioColors.HamptonTerracotta.copy(alpha = 0.25f) else StudioColors.PanelElevated)
                .border(1.dp, if (isSel) StudioColors.HamptonTerracotta else StudioColors.PanelBorder, RoundedCornerShape(8.dp))
                .clickable { controller.selectAssetNode(nd.id) }
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                EyeToggleButton(nd.visible) { controller.toggleAssetNodeVisible(nd.id) }
                LockToggleButton(nd.locked) { controller.toggleAssetNodeLocked(nd.id) }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = (if (depth > 0) "↳ " else "") + nd.name,
                        color = if (nd.visible) StudioColors.TextPrimary else StudioColors.TextMuted,
                        fontSize = 10.sp,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(nd.shape.name)
                            if (nd.locked) append(" · Locked")
                            if (!nd.visible) append(" · Hidden")
                        },
                        color = if (nd.locked) StudioColors.WarningAmber else StudioColors.TextMuted,
                        fontSize = 8.sp,
                    )
                }
                TrashActionButton(enabled = canDelete) {
                    controller.deleteAssetNodeById(nd.id)
                }
            }
            if (isSel) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (nd.parentId != null) {
                        SmallActionPill("→ Child", StudioColors.HamptonViolet, false) { controller.indentAssetNode(nd.id) }
                        SmallActionPill("← Up", StudioColors.ColEraseBlue, false) { controller.unindentAssetNode(nd.id) }
                    }
                    SmallActionPill(if (nd.locked) "Unlock Tree" else "Lock Tree", StudioColors.WarningAmber, nd.locked) {
                        controller.toggleAssetSubtreeLocked(nd.id)
                    }
                }
            }
        }
    }
}

@Composable
private fun EyeToggleButton(visible: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (visible) StudioColors.ColEraseBlue.copy(alpha = 0.25f) else StudioColors.StudioBg)
            .clickable(onClick = onClick)
            .padding(4.dp),
    ) {
        StudioVectorIcon(
            icon = if (visible) StudioIcon.EYE_OPEN else StudioIcon.EYE_CLOSED,
            tint = if (visible) Color.White else Color(0xFF64748B),
            size = 12.dp,
        )
    }
}

@Composable
private fun LockToggleButton(locked: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (locked) StudioColors.WarningAmber.copy(alpha = 0.28f) else StudioColors.StudioBg)
            .clickable(onClick = onClick)
            .padding(4.dp),
    ) {
        StudioVectorIcon(
            icon = if (locked) StudioIcon.LOCK_CLOSED else StudioIcon.LOCK_OPEN,
            tint = if (locked) StudioColors.WarningAmber else Color(0xFF64748B),
            size = 12.dp,
        )
    }
}

@Composable
private fun TrashActionButton(enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (enabled) StudioColors.HamptonRed.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(4.dp),
    ) {
        StudioVectorIcon(
            icon = StudioIcon.TRASH,
            tint = if (enabled) StudioColors.HamptonRed else Color(0xFF475569),
            size = 12.dp,
        )
    }
}
