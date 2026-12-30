package com.inventionstudio.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inventionstudio.rig3d.CustomFormPresets
import com.inventionstudio.rig3d.EulerAngles
import com.inventionstudio.rig3d.HamptonVolumeType
import com.inventionstudio.rig3d.JointId
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Top Collapsible Inspector — unified with LeftToolRail's exact design grammar:
 * - Flat PanelBg surface separated by quiet HorizontalDividers (no nested colored-border cards).
 * - Transparent-until-selected 10dp rounded icon+label tiles matching RailIconButton.
 * - Tinted translucent scrub badges instead of harsh solid blocks.
 */
@Composable
fun UnityInspectorContent(
    controller: StudioController,
    onOpenCharacterProportions: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (controller.screenMode == EditorScreenMode.ASSET_EDITOR) {
            AssetEditorInspectorBody(controller = controller)
        } else {
            SceneStudioInspectorBody(
                controller = controller,
                onOpenCharacterProportions = onOpenCharacterProportions,
            )
        }
    }
}

@Composable
private fun SceneStudioInspectorBody(
    controller: StudioController,
    onOpenCharacterProportions: (String) -> Unit,
) {
    val item = controller.activeItem()
    if (item == null) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 22.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StudioVectorIcon(StudioIcon.INSPECTOR, StudioColors.TextMuted.copy(alpha = 0.55f), 20.dp)
            Text(
                text = "No selection",
                color = StudioColors.TextMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        return
    }

    when (item) {
        is Character3DLayerItem -> {
            val bp = controller.blueprintForId(item.blueprintId)
            val rootPos = item.pose.rootPosition
            val rootRot = item.pose.rotationFor(JointId.PELVIS_ROOT)

            InspectorItemHeader(
                icon = StudioIcon.ADJUST,
                title = item.name,
                meta = bp.name,
                accent = StudioColors.HamptonViolet,
                onReset = null,
            )

            // Quick Actions row (Left-rail style icon+label tiles)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                StudioTileButton(
                    icon = StudioIcon.INSPECTOR,
                    label = "Proportions",
                    selected = false,
                    accent = StudioColors.HamptonTerracotta,
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenCharacterProportions(item.id) },
                )
                StudioTileButton(
                    icon = StudioIcon.FORM_EGG,
                    label = "Forms",
                    selected = item.showBaseForms,
                    accent = StudioColors.HamptonViolet,
                    modifier = Modifier.weight(1f),
                    onClick = { controller.toggleCharacterForms(item.id) },
                )
                StudioTileButton(
                    icon = StudioIcon.RESET_SMALL,
                    label = "Reset",
                    selected = false,
                    accent = StudioColors.TextMuted,
                    modifier = Modifier.weight(0.8f),
                    onClick = { controller.resetActiveItemTransform() },
                )
            }

            InspectorDivider()

            InspectorTransformSection(
                icon = StudioIcon.MOVE,
                label = "Position",
                accent = GizmoColors.AxisX,
                active = controller.sceneTool == SceneToolMode.MOVE,
                onClickHeader = {
                    if (controller.sceneTool != SceneToolMode.MOVE) controller.toggleSceneTool(SceneToolMode.MOVE)
                },
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    UnityAxisField(
                        "X", GizmoColors.AxisX, rootPos.x, 0.04f, -12f..12f, 1,
                        highlighted = controller.sceneTool == SceneToolMode.MOVE && controller.activeTransformAxis == TransformAxis.X,
                        onActivate = { if (controller.sceneTool != SceneToolMode.MOVE) controller.toggleSceneTool(SceneToolMode.MOVE); controller.activeTransformAxis = TransformAxis.X },
                        onValueChange = { controller.setCharacterTransform(item.id, pos = rootPos.copy(x = it)) },
                        modifier = Modifier.weight(1f),
                    )
                    UnityAxisField(
                        "Y", GizmoColors.AxisY, rootPos.y, 0.04f, -6f..10f, 1,
                        highlighted = controller.sceneTool == SceneToolMode.MOVE && controller.activeTransformAxis == TransformAxis.Y,
                        onActivate = { if (controller.sceneTool != SceneToolMode.MOVE) controller.toggleSceneTool(SceneToolMode.MOVE); controller.activeTransformAxis = TransformAxis.Y },
                        onValueChange = { controller.setCharacterTransform(item.id, pos = rootPos.copy(y = it)) },
                        modifier = Modifier.weight(1f),
                    )
                    UnityAxisField(
                        "Z", GizmoColors.AxisZ, rootPos.z, 0.04f, -12f..12f, 1,
                        highlighted = controller.sceneTool == SceneToolMode.MOVE && controller.activeTransformAxis == TransformAxis.Z,
                        onActivate = { if (controller.sceneTool != SceneToolMode.MOVE) controller.toggleSceneTool(SceneToolMode.MOVE); controller.activeTransformAxis = TransformAxis.Z },
                        onValueChange = { controller.setCharacterTransform(item.id, pos = rootPos.copy(z = it)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            InspectorTransformSection(
                icon = StudioIcon.ROTATE,
                label = "Rotation",
                accent = GizmoColors.AxisY,
                active = controller.sceneTool == SceneToolMode.ROTATE,
                onClickHeader = {
                    if (controller.sceneTool != SceneToolMode.ROTATE) controller.toggleSceneTool(SceneToolMode.ROTATE)
                },
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    UnityAxisField(
                        "X", GizmoColors.AxisX, rootRot.pitchDeg, 0.6f, -85f..85f, 0,
                        highlighted = controller.sceneTool == SceneToolMode.ROTATE && controller.activeTransformAxis == TransformAxis.X,
                        onActivate = { if (controller.sceneTool != SceneToolMode.ROTATE) controller.toggleSceneTool(SceneToolMode.ROTATE); controller.activeTransformAxis = TransformAxis.X },
                        onValueChange = { controller.setCharacterTransform(item.id, rootRot = rootRot.copy(pitchDeg = it)) },
                        modifier = Modifier.weight(1f),
                    )
                    UnityAxisField(
                        "Y", GizmoColors.AxisY, rootRot.yawDeg, 0.8f, -180f..180f, 0,
                        highlighted = controller.sceneTool == SceneToolMode.ROTATE && controller.activeTransformAxis == TransformAxis.Y,
                        onActivate = { if (controller.sceneTool != SceneToolMode.ROTATE) controller.toggleSceneTool(SceneToolMode.ROTATE); controller.activeTransformAxis = TransformAxis.Y },
                        onValueChange = { controller.setCharacterTransform(item.id, rootRot = rootRot.copy(yawDeg = it)) },
                        modifier = Modifier.weight(1f),
                    )
                    UnityAxisField(
                        "Z", GizmoColors.AxisZ, rootRot.rollDeg, 0.6f, -85f..85f, 0,
                        highlighted = controller.sceneTool == SceneToolMode.ROTATE && controller.activeTransformAxis == TransformAxis.Z,
                        onActivate = { if (controller.sceneTool != SceneToolMode.ROTATE) controller.toggleSceneTool(SceneToolMode.ROTATE); controller.activeTransformAxis = TransformAxis.Z },
                        onValueChange = { controller.setCharacterTransform(item.id, rootRot = rootRot.copy(rollDeg = it)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            InspectorTransformSection(
                icon = StudioIcon.SCALE,
                label = "Scale",
                accent = GizmoColors.AxisZ,
                active = controller.sceneTool == SceneToolMode.SCALE,
                onClickHeader = {
                    if (controller.sceneTool != SceneToolMode.SCALE) controller.toggleSceneTool(SceneToolMode.SCALE)
                },
            ) {
                UnityAxisField(
                    "S", GizmoColors.AxisZ, item.scale, 0.01f, 0.25f..3.5f, 2,
                    highlighted = controller.sceneTool == SceneToolMode.SCALE,
                    onActivate = { if (controller.sceneTool != SceneToolMode.SCALE) controller.toggleSceneTool(SceneToolMode.SCALE); controller.activeTransformAxis = TransformAxis.S },
                    onValueChange = { controller.setCharacterTransform(item.id, scale = it) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Selected Joint section when a joint is active
            val selJoint = controller.selectedJoint
            if (selJoint != null) {
                val jr = item.pose.rotationFor(selJoint)
                val isJointLocked = selJoint in item.lockedJoints
                InspectorDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        StudioVectorIcon(
                            StudioIcon.ADJUST,
                            if (isJointLocked) StudioColors.WarningAmber else StudioColors.HamptonViolet,
                            13.dp,
                        )
                        Text(
                            text = selJoint.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() },
                            color = StudioColors.TextPrimary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    StudioCompactTile(
                        icon = if (isJointLocked) StudioIcon.LOCK_CLOSED else StudioIcon.LOCK_OPEN,
                        label = if (isJointLocked) "Locked" else "Lock",
                        selected = isJointLocked,
                        accent = StudioColors.WarningAmber,
                        onClick = { controller.toggleCharacterJointLocked(item.id, selJoint) },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    UnityAxisField("X", GizmoColors.AxisX, jr.pitchDeg, 0.7f, -160f..160f, 0, false, {},
                        { controller.setSelectedCharacterJointRotation(item.id, selJoint, jr.copy(pitchDeg = it)) }, Modifier.weight(1f))
                    UnityAxisField("Y", GizmoColors.AxisY, jr.yawDeg, 0.7f, -160f..160f, 0, false, {},
                        { controller.setSelectedCharacterJointRotation(item.id, selJoint, jr.copy(yawDeg = it)) }, Modifier.weight(1f))
                    UnityAxisField("Z", GizmoColors.AxisZ, jr.rollDeg, 0.7f, -160f..160f, 0, false, {},
                        { controller.setSelectedCharacterJointRotation(item.id, selJoint, jr.copy(rollDeg = it)) }, Modifier.weight(1f))
                }
            }

            if (item.lockedJoints.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StudioVectorIcon(StudioIcon.LOCK_CLOSED, StudioColors.WarningAmber, 11.dp)
                    item.lockedJoints.forEach { lj ->
                        StudioOptionChip(
                            label = lj.name.lowercase().replace('_', ' '),
                            selected = true,
                            accent = StudioColors.WarningAmber,
                            trailingIcon = StudioIcon.CLOSE,
                            onClick = { controller.toggleCharacterJointLocked(item.id, lj) },
                        )
                    }
                }
            }
        }

        is CustomFormLayerItem -> {
            InspectorItemHeader(
                icon = StudioIcon.ASSETS,
                title = item.name,
                meta = "${item.blueprint.nodes.size} parts",
                accent = StudioColors.BalancedGreen,
                onReset = null,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                StudioTileButton(
                    icon = StudioIcon.SCULPT,
                    label = "Edit Form",
                    selected = true,
                    accent = StudioColors.WarningAmber,
                    modifier = Modifier.weight(1f),
                    onClick = { controller.openAssetInFullScreenEditor(item.blueprint, targetLayerId = item.id) },
                )
                StudioTileButton(
                    icon = StudioIcon.RESET_SMALL,
                    label = "Reset",
                    selected = false,
                    accent = StudioColors.TextMuted,
                    modifier = Modifier.weight(0.65f),
                    onClick = { controller.resetActiveItemTransform() },
                )
            }

            InspectorDivider()

            val p = item.rootPosition
            val r = item.rootRotation
            InspectorTransformSection(StudioIcon.MOVE, "Position", GizmoColors.AxisX, controller.sceneTool == SceneToolMode.MOVE,
                { if (controller.sceneTool != SceneToolMode.MOVE) controller.toggleSceneTool(SceneToolMode.MOVE) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    UnityAxisField("X", GizmoColors.AxisX, p.x, 0.04f, -12f..12f, 1, false, {}, { controller.setCustomFormTransform(item.id, pos = p.copy(x = it)) }, Modifier.weight(1f))
                    UnityAxisField("Y", GizmoColors.AxisY, p.y, 0.04f, -6f..10f, 1, false, {}, { controller.setCustomFormTransform(item.id, pos = p.copy(y = it)) }, Modifier.weight(1f))
                    UnityAxisField("Z", GizmoColors.AxisZ, p.z, 0.04f, -12f..12f, 1, false, {}, { controller.setCustomFormTransform(item.id, pos = p.copy(z = it)) }, Modifier.weight(1f))
                }
            }
            InspectorTransformSection(StudioIcon.ROTATE, "Rotation", GizmoColors.AxisY, controller.sceneTool == SceneToolMode.ROTATE,
                { if (controller.sceneTool != SceneToolMode.ROTATE) controller.toggleSceneTool(SceneToolMode.ROTATE) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    UnityAxisField("X", GizmoColors.AxisX, r.pitchDeg, 0.7f, -85f..85f, 0, false, {}, { controller.setCustomFormTransform(item.id, rot = r.copy(pitchDeg = it)) }, Modifier.weight(1f))
                    UnityAxisField("Y", GizmoColors.AxisY, r.yawDeg, 0.8f, -180f..180f, 0, false, {}, { controller.setCustomFormTransform(item.id, rot = r.copy(yawDeg = it)) }, Modifier.weight(1f))
                    UnityAxisField("Z", GizmoColors.AxisZ, r.rollDeg, 0.7f, -85f..85f, 0, false, {}, { controller.setCustomFormTransform(item.id, rot = r.copy(rollDeg = it)) }, Modifier.weight(1f))
                }
            }
            InspectorTransformSection(StudioIcon.SCALE, "Scale", GizmoColors.AxisZ, controller.sceneTool == SceneToolMode.SCALE,
                { if (controller.sceneTool != SceneToolMode.SCALE) controller.toggleSceneTool(SceneToolMode.SCALE) }) {
                UnityAxisField("S", GizmoColors.AxisZ, item.scale, 0.01f, 0.2f..4.0f, 2, false, {}, { controller.setCustomFormTransform(item.id, scale = it) }, Modifier.fillMaxWidth())
            }

            val movableNodes = item.blueprint.nodes.filter { it.parentId != null }
            if (movableNodes.isNotEmpty()) {
                InspectorDivider()
                val activeNode = movableNodes.firstOrNull { it.id == controller.selectedCustomJointId } ?: movableNodes.first()
                val cur = item.jointRotOverrides[activeNode.id] ?: EulerAngles.ZERO
                InspectorTransformSection(StudioIcon.ADJUST, "Joint · ${activeNode.name}", StudioColors.BalancedGreen, controller.sceneTool == SceneToolMode.ADJUST, {}) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        movableNodes.forEach { nd ->
                            StudioOptionChip(
                                label = nd.name,
                                selected = activeNode.id == nd.id,
                                accent = StudioColors.BalancedGreen,
                                onClick = { controller.selectedCustomJointId = nd.id },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        UnityAxisField("X", GizmoColors.AxisX, cur.pitchDeg, 0.8f, -165f..165f, 0, false, {},
                            { controller.setCustomFormJointRotation(item.id, activeNode.id, cur.copy(pitchDeg = it)) }, Modifier.weight(1f))
                        UnityAxisField("Y", GizmoColors.AxisY, cur.yawDeg, 0.8f, -180f..180f, 0, false, {},
                            { controller.setCustomFormJointRotation(item.id, activeNode.id, cur.copy(yawDeg = it)) }, Modifier.weight(1f))
                        UnityAxisField("Z", GizmoColors.AxisZ, cur.rollDeg, 0.8f, -165f..165f, 0, false, {},
                            { controller.setCustomFormJointRotation(item.id, activeNode.id, cur.copy(rollDeg = it)) }, Modifier.weight(1f))
                    }
                }
            }
        }

        is ChildSketchPlaneItem -> {
            val parent = LayerTreeOps.findById(controller.layerTree, item.parentAssetId)
            val isPicking = controller.pickingJointForSketchId == item.id
            val isFlat = controller.editingFlatSketchId == item.id

            InspectorItemHeader(
                icon = StudioIcon.FLAT_PLANE,
                title = item.name,
                meta = "${parent?.name ?: "Asset"} · ${item.anchorJointId}",
                accent = StudioColors.HamptonTerracotta,
                onReset = { controller.resetActiveItemTransform() },
            )

            // Action tiles (Pick / Flat / Clear)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                StudioTileButton(
                    icon = StudioIcon.TARGET_PICK,
                    label = if (isPicking) "Picking" else "Anchor",
                    selected = isPicking,
                    accent = StudioColors.WarningAmber,
                    modifier = Modifier.weight(1f),
                    onClick = { controller.startPickJointForSketch(item.id) },
                )
                StudioTileButton(
                    icon = StudioIcon.FLAT_PLANE,
                    label = if (isFlat) "Done" else "Edit Flat",
                    selected = isFlat,
                    accent = if (isFlat) StudioColors.BalancedGreen else StudioColors.HamptonViolet,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (isFlat) controller.exitSketchFlatEdit()
                        else controller.enterSketchFlatEdit(item.id)
                    },
                )
                StudioTileButton(
                    icon = StudioIcon.CLEAR_INK,
                    label = "Clear",
                    selected = false,
                    accent = StudioColors.HamptonRed,
                    modifier = Modifier.weight(0.8f),
                    onClick = { controller.clearActiveSketchStrokes() },
                )
            }

            // Joint anchor quick selector
            val joints = controller.availableJointIdsForAsset(parent)
            if (joints.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    joints.forEach { jid ->
                        StudioOptionChip(
                            label = jid,
                            selected = item.anchorJointId == jid,
                            accent = StudioColors.HamptonViolet,
                            onClick = { controller.assignSketchAnchorJoint(item.id, jid) },
                        )
                    }
                }
            }

            InspectorDivider()

            // Plane orientation presets
            InspectorSectionLabel("Plane")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                StudioOptionChip("Front", false, StudioColors.ColEraseBlue, Modifier.weight(1f)) { controller.setSketchPlaneOrientationPreset(item.id, "front") }
                StudioOptionChip("Side", false, StudioColors.ColEraseBlue, Modifier.weight(1f)) { controller.setSketchPlaneOrientationPreset(item.id, "side") }
                StudioOptionChip("Top", false, StudioColors.ColEraseBlue, Modifier.weight(1f)) { controller.setSketchPlaneOrientationPreset(item.id, "top") }
                StudioOptionChip("View", true, StudioColors.ColEraseBlue, Modifier.weight(1f)) { controller.setSketchPlaneOrientationPreset(item.id, "view") }
            }

            val rp = item.relPos
            val rr = item.relRot
            InspectorTransformSection(StudioIcon.MOVE, "Offset", GizmoColors.AxisX, controller.sceneTool == SceneToolMode.MOVE,
                { if (controller.sceneTool != SceneToolMode.MOVE) controller.toggleSceneTool(SceneToolMode.MOVE) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    UnityAxisField("X", GizmoColors.AxisX, rp.x, 0.03f, -5f..5f, 2, false, {}, { controller.setChildSketchRelativeTransform(item.id, relPos = rp.copy(x = it)) }, Modifier.weight(1f))
                    UnityAxisField("Y", GizmoColors.AxisY, rp.y, 0.03f, -5f..5f, 2, false, {}, { controller.setChildSketchRelativeTransform(item.id, relPos = rp.copy(y = it)) }, Modifier.weight(1f))
                    UnityAxisField("Z", GizmoColors.AxisZ, rp.z, 0.03f, -5f..5f, 2, false, {}, { controller.setChildSketchRelativeTransform(item.id, relPos = rp.copy(z = it)) }, Modifier.weight(1f))
                }
            }
            InspectorTransformSection(StudioIcon.ROTATE, "Rotation", GizmoColors.AxisY, controller.sceneTool == SceneToolMode.ROTATE,
                { if (controller.sceneTool != SceneToolMode.ROTATE) controller.toggleSceneTool(SceneToolMode.ROTATE) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    UnityAxisField("X", GizmoColors.AxisX, rr.pitchDeg, 0.8f, -90f..90f, 0, false, {}, { controller.setChildSketchRelativeTransform(item.id, relRot = rr.copy(pitchDeg = it)) }, Modifier.weight(1f))
                    UnityAxisField("Y", GizmoColors.AxisY, rr.yawDeg, 0.8f, -180f..180f, 0, false, {}, { controller.setChildSketchRelativeTransform(item.id, relRot = rr.copy(yawDeg = it)) }, Modifier.weight(1f))
                    UnityAxisField("Z", GizmoColors.AxisZ, rr.rollDeg, 0.8f, -180f..180f, 0, false, {}, { controller.setChildSketchRelativeTransform(item.id, relRot = rr.copy(rollDeg = it)) }, Modifier.weight(1f))
                }
            }
            InspectorTransformSection(StudioIcon.SCALE, "Scale", GizmoColors.AxisZ, controller.sceneTool == SceneToolMode.SCALE,
                { if (controller.sceneTool != SceneToolMode.SCALE) controller.toggleSceneTool(SceneToolMode.SCALE) }) {
                UnityAxisField("S", GizmoColors.AxisZ, item.relScale, 0.01f, 0.2f..4f, 2, false, {},
                    { controller.setChildSketchRelativeTransform(item.id, relScale = it) }, Modifier.fillMaxWidth())
            }
        }

        is SketchLayerItem -> {
            val t = item.transform
            InspectorItemHeader(
                icon = StudioIcon.PEN,
                title = item.name,
                meta = "${item.strokes.size} strokes",
                accent = StudioColors.ColEraseBlue,
                onReset = null,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                StudioTileButton(
                    icon = StudioIcon.CLEAR_INK,
                    label = "Clear",
                    selected = false,
                    accent = StudioColors.HamptonRed,
                    modifier = Modifier.weight(1f),
                    onClick = { controller.clearActiveSketchStrokes() },
                )
                StudioTileButton(
                    icon = StudioIcon.RESET_SMALL,
                    label = "Reset",
                    selected = false,
                    accent = StudioColors.TextMuted,
                    modifier = Modifier.weight(1f),
                    onClick = { controller.resetActiveItemTransform() },
                )
            }

            InspectorDivider()

            InspectorTransformSection(StudioIcon.MOVE, "Position", GizmoColors.AxisX, controller.sceneTool == SceneToolMode.MOVE,
                { if (controller.sceneTool != SceneToolMode.MOVE) controller.toggleSceneTool(SceneToolMode.MOVE) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    UnityAxisField("X", GizmoColors.AxisX, t.offsetX, 2f, -1200f..1200f, 0, false, {}, { controller.setStandaloneSketchTransform(item.id, t.copy(offsetX = it)) }, Modifier.weight(1f))
                    UnityAxisField("Y", GizmoColors.AxisY, t.offsetY, 2f, -900f..900f, 0, false, {}, { controller.setStandaloneSketchTransform(item.id, t.copy(offsetY = it)) }, Modifier.weight(1f))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                UnityAxisField("Z°", GizmoColors.AxisY, t.rotationDeg, 0.7f, -180f..180f, 0, false, {}, { controller.setStandaloneSketchTransform(item.id, t.copy(rotationDeg = it)) }, Modifier.weight(1f))
                UnityAxisField("S", GizmoColors.AxisZ, t.scale, 0.01f, 0.2f..4f, 2, false, {}, { controller.setStandaloneSketchTransform(item.id, t.copy(scale = it)) }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun AssetEditorInspectorBody(controller: StudioController) {
    val draft = controller.editingAssetDraft
    val selNode = controller.selectedAssetNode() ?: draft.nodes.firstOrNull()

    // Quiet Asset Name field + Starters strip
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        StudioVectorIcon(StudioIcon.ASSETS, StudioColors.WarningAmber, 14.dp)
        BasicTextField(
            value = draft.name,
            onValueChange = { controller.setEditingAssetName(it) },
            singleLine = true,
            textStyle = TextStyle(color = StudioColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
            cursorBrush = SolidColor(StudioColors.WarningAmber),
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(9.dp))
                .background(StudioColors.StudioBg)
                .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(9.dp))
                .padding(horizontal = 8.dp, vertical = 5.dp),
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CustomFormPresets.starters.forEach { st ->
            StudioOptionChip(
                label = st.name.substringBefore(" "),
                selected = false,
                accent = StudioColors.HamptonViolet,
                onClick = { controller.loadAssetEditorStarter(st) },
            )
        }
    }

    if (selNode == null) return

    InspectorDivider()

    // Explicit Joint vs. Form target switcher (also switches automatically when tapping Joint ball or Form body!)
    val editingForm = controller.assetEditTarget == AssetEditTarget.FORM
    val pivotAccent = Color(0xFF06B6D4)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        StudioTileButton(
            icon = StudioIcon.FORM_JOINT,
            label = "Joint",
            selected = !editingForm,
            accent = pivotAccent,
            modifier = Modifier.weight(1f),
            onClick = { controller.setAssetTarget(AssetEditTarget.JOINT) },
        )
        StudioTileButton(
            icon = StudioIcon.FORM_BOX,
            label = "Form",
            selected = editingForm,
            accent = StudioColors.HamptonTerracotta,
            modifier = Modifier.weight(1f),
            onClick = { controller.setAssetTarget(AssetEditTarget.FORM) },
        )
    }

    if (editingForm) {
        // ---- EDITING THE 3D FORM (Joint stays fixed!) ----
        InspectorSectionLabel("Shape · ${selNode.name}")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(
                Triple(HamptonVolumeType.BOX, StudioIcon.FORM_BOX, "Box"),
                Triple(HamptonVolumeType.CYLINDER, StudioIcon.FORM_CYLINDER, "Cyl"),
                Triple(HamptonVolumeType.EGG, StudioIcon.FORM_EGG, "Egg"),
                Triple(HamptonVolumeType.NONE, StudioIcon.FORM_JOINT, "None"),
            ).forEach { (type, icon, label) ->
                StudioTileButton(
                    icon = icon,
                    label = label,
                    selected = selNode.shape == type,
                    accent = StudioColors.HamptonTerracotta,
                    modifier = Modifier.weight(1f),
                    onClick = { controller.updateAssetNode(selNode.id) { it.copy(shape = type) } },
                )
            }
        }

        InspectorSectionLabel("Size")
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            UnityAxisField("W", GizmoColors.AxisX, selNode.width, 0.02f, 0.06f..3.5f, 2, false, {},
                { controller.updateAssetNode(selNode.id) { n -> n.copy(width = it) } }, Modifier.weight(1f))
            UnityAxisField("L", GizmoColors.AxisY, selNode.length, 0.02f, 0.06f..4.5f, 2, false, {},
                { controller.updateAssetNode(selNode.id) { n -> n.copy(length = it) } }, Modifier.weight(1f))
            UnityAxisField("D", GizmoColors.AxisZ, selNode.depth, 0.02f, 0.06f..3.5f, 2, false, {},
                { controller.updateAssetNode(selNode.id) { n -> n.copy(depth = it) } }, Modifier.weight(1f))
        }

        InspectorSectionLabel("Taper")
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            UnityAxisField("Top", GizmoColors.TaperAmber, selNode.topTaper, 0.02f, 0.02f..2.2f, 2, false, {},
                { controller.updateAssetNode(selNode.id) { n -> n.copy(topTaper = it) } }, Modifier.weight(1f))
            UnityAxisField("Bot", GizmoColors.TaperDeepAmber, selNode.bottomTaper, 0.02f, 0.02f..2.2f, 2, false, {},
                { controller.updateAssetNode(selNode.id) { n -> n.copy(bottomTaper = it) } }, Modifier.weight(1f))
        }

        InspectorDivider()

        // Form Position relative to FIXED Joint (never moves joint or child joints!)
        InspectorTransformSection(
            icon = StudioIcon.MOVE,
            label = "Form Offset",
            accent = StudioColors.HamptonTerracotta,
            active = controller.assetTool == AssetToolMode.MOVE,
            onClickHeader = {
                if (controller.assetTool != AssetToolMode.MOVE) controller.toggleAssetTool(AssetToolMode.MOVE)
            },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                UnityAxisField("X", GizmoColors.AxisX, selNode.shapeOffsetX, 0.03f, -5f..5f, 2,
                    highlighted = controller.assetTool == AssetToolMode.MOVE && controller.activeTransformAxis == TransformAxis.X,
                    onActivate = { if (controller.assetTool != AssetToolMode.MOVE) controller.toggleAssetTool(AssetToolMode.MOVE); controller.activeTransformAxis = TransformAxis.X },
                    onValueChange = { controller.updateAssetNode(selNode.id) { n -> n.copy(shapeOffsetX = it) } },
                    modifier = Modifier.weight(1f))
                UnityAxisField("Y", GizmoColors.AxisY, selNode.shapeOffsetY, 0.03f, -5f..5f, 2,
                    highlighted = controller.assetTool == AssetToolMode.MOVE && controller.activeTransformAxis == TransformAxis.Y,
                    onActivate = { if (controller.assetTool != AssetToolMode.MOVE) controller.toggleAssetTool(AssetToolMode.MOVE); controller.activeTransformAxis = TransformAxis.Y },
                    onValueChange = { controller.updateAssetNode(selNode.id) { n -> n.copy(shapeOffsetY = it) } },
                    modifier = Modifier.weight(1f))
                UnityAxisField("Z", GizmoColors.AxisZ, selNode.shapeOffsetZ, 0.03f, -5f..5f, 2,
                    highlighted = controller.assetTool == AssetToolMode.MOVE && controller.activeTransformAxis == TransformAxis.Z,
                    onActivate = { if (controller.assetTool != AssetToolMode.MOVE) controller.toggleAssetTool(AssetToolMode.MOVE); controller.activeTransformAxis = TransformAxis.Z },
                    onValueChange = { controller.updateAssetNode(selNode.id) { n -> n.copy(shapeOffsetZ = it) } },
                    modifier = Modifier.weight(1f))
            }
        }

        // Form Rotation relative to FIXED Joint (never rotates child joints!)
        val rotActive = controller.assetTool == AssetToolMode.ROTATE || controller.assetTool == AssetToolMode.BEND
        InspectorTransformSection(
            icon = StudioIcon.ROTATE,
            label = "Form Rotation",
            accent = GizmoColors.AxisY,
            active = rotActive,
            onClickHeader = {
                if (controller.assetTool != AssetToolMode.ROTATE) controller.toggleAssetTool(AssetToolMode.ROTATE)
            },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                UnityAxisField("X", GizmoColors.AxisX, selNode.shapeRotXDeg, 0.8f, -180f..180f, 0,
                    highlighted = rotActive && controller.activeTransformAxis == TransformAxis.X,
                    onActivate = { if (!rotActive) controller.toggleAssetTool(AssetToolMode.ROTATE); controller.activeTransformAxis = TransformAxis.X },
                    onValueChange = { controller.updateAssetNode(selNode.id) { n -> n.copy(shapeRotXDeg = it) } },
                    modifier = Modifier.weight(1f))
                UnityAxisField("Y", GizmoColors.AxisY, selNode.shapeRotYDeg, 0.8f, -180f..180f, 0,
                    highlighted = rotActive && controller.activeTransformAxis == TransformAxis.Y,
                    onActivate = { if (!rotActive) controller.toggleAssetTool(AssetToolMode.ROTATE); controller.activeTransformAxis = TransformAxis.Y },
                    onValueChange = { controller.updateAssetNode(selNode.id) { n -> n.copy(shapeRotYDeg = it) } },
                    modifier = Modifier.weight(1f))
                UnityAxisField("Z", GizmoColors.AxisZ, selNode.shapeRotZDeg, 0.8f, -180f..180f, 0,
                    highlighted = rotActive && controller.activeTransformAxis == TransformAxis.Z,
                    onActivate = { if (!rotActive) controller.toggleAssetTool(AssetToolMode.ROTATE); controller.activeTransformAxis = TransformAxis.Z },
                    onValueChange = { controller.updateAssetNode(selNode.id) { n -> n.copy(shapeRotZDeg = it) } },
                    modifier = Modifier.weight(1f))
            }
        }

        StudioCompactTile(
            icon = StudioIcon.RESET_SMALL,
            label = "Center Form on Joint",
            selected = false,
            accent = StudioColors.TextMuted,
            modifier = Modifier.fillMaxWidth(),
            onClick = { controller.resetAssetFormTransform(selNode.id) },
        )
    } else {
        // ---- EDITING THE JOINT (Socket / Hinge / Hierarchy) ----
        InspectorTransformSection(
            icon = StudioIcon.MOVE,
            label = "Joint Offset · ${selNode.name}",
            accent = GizmoColors.AxisX,
            active = controller.assetTool == AssetToolMode.MOVE,
            onClickHeader = {
                if (controller.assetTool != AssetToolMode.MOVE) controller.toggleAssetTool(AssetToolMode.MOVE)
            },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                UnityAxisField("X", GizmoColors.AxisX, selNode.offsetX, 0.03f, -6f..6f, 2,
                    highlighted = controller.assetTool == AssetToolMode.MOVE && controller.activeTransformAxis == TransformAxis.X,
                    onActivate = { if (controller.assetTool != AssetToolMode.MOVE) controller.toggleAssetTool(AssetToolMode.MOVE); controller.activeTransformAxis = TransformAxis.X },
                    onValueChange = { controller.updateAssetNode(selNode.id) { n -> n.copy(offsetX = it) } },
                    modifier = Modifier.weight(1f))
                UnityAxisField("Y", GizmoColors.AxisY, selNode.offsetY, 0.03f, -6f..6f, 2,
                    highlighted = controller.assetTool == AssetToolMode.MOVE && controller.activeTransformAxis == TransformAxis.Y,
                    onActivate = { if (controller.assetTool != AssetToolMode.MOVE) controller.toggleAssetTool(AssetToolMode.MOVE); controller.activeTransformAxis = TransformAxis.Y },
                    onValueChange = { controller.updateAssetNode(selNode.id) { n -> n.copy(offsetY = it) } },
                    modifier = Modifier.weight(1f))
                UnityAxisField("Z", GizmoColors.AxisZ, selNode.offsetZ, 0.03f, -6f..6f, 2,
                    highlighted = controller.assetTool == AssetToolMode.MOVE && controller.activeTransformAxis == TransformAxis.Z,
                    onActivate = { if (controller.assetTool != AssetToolMode.MOVE) controller.toggleAssetTool(AssetToolMode.MOVE); controller.activeTransformAxis = TransformAxis.Z },
                    onValueChange = { controller.updateAssetNode(selNode.id) { n -> n.copy(offsetZ = it) } },
                    modifier = Modifier.weight(1f))
            }
        }

        val rotActive = controller.assetTool == AssetToolMode.ROTATE || controller.assetTool == AssetToolMode.BEND
        InspectorTransformSection(
            icon = StudioIcon.ROTATE,
            label = "Joint Rotation · Twist",
            accent = GizmoColors.AxisY,
            active = rotActive,
            onClickHeader = {
                if (controller.assetTool != AssetToolMode.ROTATE) controller.toggleAssetTool(AssetToolMode.ROTATE)
            },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                UnityAxisField("X", GizmoColors.AxisX, selNode.rotXDeg, 0.8f, -175f..175f, 0,
                    highlighted = rotActive && controller.activeTransformAxis == TransformAxis.X,
                    onActivate = { if (!rotActive) controller.toggleAssetTool(AssetToolMode.ROTATE); controller.activeTransformAxis = TransformAxis.X },
                    onValueChange = { controller.updateAssetNode(selNode.id) { n -> n.copy(rotXDeg = it) } },
                    modifier = Modifier.weight(1f))
                UnityAxisField("Y", GizmoColors.AxisY, selNode.rotYDeg, 0.8f, -180f..180f, 0,
                    highlighted = rotActive && controller.activeTransformAxis == TransformAxis.Y,
                    onActivate = { if (!rotActive) controller.toggleAssetTool(AssetToolMode.ROTATE); controller.activeTransformAxis = TransformAxis.Y },
                    onValueChange = { controller.updateAssetNode(selNode.id) { n -> n.copy(rotYDeg = it) } },
                    modifier = Modifier.weight(1f))
                UnityAxisField("Z", GizmoColors.AxisZ, selNode.rotZDeg, 0.8f, -175f..175f, 0,
                    highlighted = rotActive && controller.activeTransformAxis == TransformAxis.Z,
                    onActivate = { if (!rotActive) controller.toggleAssetTool(AssetToolMode.ROTATE); controller.activeTransformAxis = TransformAxis.Z },
                    onValueChange = { controller.updateAssetNode(selNode.id) { n -> n.copy(rotZDeg = it) } },
                    modifier = Modifier.weight(1f))
            }
        }

        InspectorDivider()

        // Pivot hinge presets (moves Joint inside stationary Form)
        InspectorTransformSection(
            icon = StudioIcon.TARGET_PICK,
            label = "Pivot Hinge",
            accent = pivotAccent,
            active = controller.assetTool == AssetToolMode.PIVOT,
            onClickHeader = {
                if (controller.assetTool != AssetToolMode.PIVOT) controller.toggleAssetTool(AssetToolMode.PIVOT)
            },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                StudioOptionChip("Base", abs(selNode.pivotY + 0.5f) < 0.05f, pivotAccent, Modifier.weight(1f)) {
                    controller.pushAssetUndo()
                    controller.setAssetNodePivot(selNode.id, newPivotX = 0f, newPivotY = -0.5f, newPivotZ = 0f, keepVolumeStationary = true)
                }
                StudioOptionChip("Center", abs(selNode.pivotY) < 0.05f && abs(selNode.pivotX) < 0.05f, pivotAccent, Modifier.weight(1f)) {
                    controller.pushAssetUndo()
                    controller.setAssetNodePivot(selNode.id, newPivotX = 0f, newPivotY = 0f, newPivotZ = 0f, keepVolumeStationary = true)
                }
                StudioOptionChip("Top", abs(selNode.pivotY - 0.5f) < 0.05f, pivotAccent, Modifier.weight(1f)) {
                    controller.pushAssetUndo()
                    controller.setAssetNodePivot(selNode.id, newPivotX = 0f, newPivotY = 0.5f, newPivotZ = 0f, keepVolumeStationary = true)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                UnityAxisField("PX", GizmoColors.AxisX, selNode.pivotX, 0.02f, -2f..2f, 2, false, {},
                    { controller.setAssetNodePivot(selNode.id, newPivotX = it, keepVolumeStationary = true) }, Modifier.weight(1f))
                UnityAxisField("PY", GizmoColors.AxisY, selNode.pivotY, 0.02f, -2f..2f, 2, false, {},
                    { controller.setAssetNodePivot(selNode.id, newPivotY = it, keepVolumeStationary = true) }, Modifier.weight(1f))
                UnityAxisField("PZ", GizmoColors.AxisZ, selNode.pivotZ, 0.02f, -2f..2f, 2, false, {},
                    { controller.setAssetNodePivot(selNode.id, newPivotZ = it, keepVolumeStationary = true) }, Modifier.weight(1f))
            }
        }
    }

    InspectorDivider()

    // Hierarchy & Parent actions (Left-rail icon+label tiles!)
    InspectorSectionLabel("Hierarchy")
    if (selNode.parentId != null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            StudioTileButton(
                icon = StudioIcon.INDENT,
                label = "Child",
                selected = false,
                accent = StudioColors.HamptonViolet,
                modifier = Modifier.weight(1f),
                onClick = { controller.indentAssetNode(selNode.id) },
            )
            StudioTileButton(
                icon = StudioIcon.OUTDENT,
                label = "Up",
                selected = false,
                accent = StudioColors.ColEraseBlue,
                modifier = Modifier.weight(1f),
                onClick = { controller.unindentAssetNode(selNode.id) },
            )
            StudioTileButton(
                icon = if (selNode.locked) StudioIcon.LOCK_CLOSED else StudioIcon.LOCK_OPEN,
                label = if (selNode.locked) "Unlock" else "Lock",
                selected = selNode.locked,
                accent = StudioColors.WarningAmber,
                modifier = Modifier.weight(1f),
                onClick = { controller.toggleAssetSubtreeLocked(selNode.id) },
            )
            StudioTileButton(
                icon = StudioIcon.TRASH,
                label = "Delete",
                selected = false,
                accent = StudioColors.HamptonRed,
                modifier = Modifier.weight(1f),
                onClick = { controller.deleteSelectedAssetNode() },
            )
        }
        val candidates = controller.validAssetParentCandidates(selNode.id)
        if (candidates.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Parent", color = StudioColors.TextMuted, fontSize = 8.5.sp, fontWeight = FontWeight.Medium)
                candidates.forEach { cand ->
                    StudioOptionChip(
                        label = cand.name,
                        selected = selNode.parentId == cand.id,
                        accent = StudioColors.HamptonViolet,
                        onClick = { controller.reparentAssetNode(selNode.id, cand.id) },
                    )
                }
            }
        }
    } else {
        StudioTileButton(
            icon = if (selNode.locked) StudioIcon.LOCK_CLOSED else StudioIcon.LOCK_OPEN,
            label = if (selNode.locked) "Unlock Tree" else "Lock Tree",
            selected = selNode.locked,
            accent = StudioColors.WarningAmber,
            modifier = Modifier.fillMaxWidth(),
            onClick = { controller.toggleAssetSubtreeLocked(selNode.id) },
        )
    }
}

@Composable
private fun InspectorItemHeader(
    icon: StudioIcon,
    title: String,
    meta: String,
    accent: Color,
    onReset: (() -> Unit)?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(9.dp))
                .background(accent.copy(alpha = 0.22f))
                .border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(9.dp))
                .padding(6.dp),
            contentAlignment = Alignment.Center,
        ) {
            StudioVectorIcon(icon, Color.White, 14.dp)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = StudioColors.TextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = meta,
                color = StudioColors.TextMuted,
                fontSize = 8.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onReset != null) {
            StudioIconAction(
                icon = StudioIcon.RESET_SMALL,
                active = false,
                accent = StudioColors.TextMuted,
                size = 13.dp,
                onClick = onReset,
            )
        }
    }
}

@Composable
private fun InspectorDivider() {
    HorizontalDivider(
        color = StudioColors.PanelBorder,
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
    )
}

@Composable
private fun InspectorSectionLabel(text: String) {
    Text(
        text = text,
        color = StudioColors.TextMuted,
        fontSize = 9.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun InspectorTransformSection(
    icon: StudioIcon,
    label: String,
    accent: Color,
    active: Boolean,
    onClickHeader: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) accent.copy(alpha = 0.10f) else Color.Transparent)
            .border(1.dp, if (active) accent.copy(alpha = 0.55f) else Color.Transparent, RoundedCornerShape(10.dp))
            .padding(if (active) 5.dp else 1.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(7.dp))
                .clickable(onClick = onClickHeader)
                .padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            StudioVectorIcon(icon, if (active) Color.White else StudioColors.TextMuted, 13.dp)
            Text(
                text = label,
                color = if (active) Color.White else StudioColors.TextMuted,
                fontSize = 9.5.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
        }
        content()
    }
}

/**
 * Shared Left-Rail-style icon + label tile button.
 * Exact visual DNA of RailIconButton:
 * - RoundedCornerShape(10.dp)
 * - Transparent when unselected, subtle accent fill + 1dp border + crisp white when selected.
 */
@Composable
fun StudioTileButton(
    icon: StudioIcon,
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent.copy(alpha = 0.28f) else Color.Transparent)
            .border(
                width = 1.dp,
                color = if (selected) accent else Color.Transparent,
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 5.dp, horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            StudioVectorIcon(
                icon = icon,
                tint = when {
                    !enabled -> StudioColors.TextMuted.copy(alpha = 0.35f)
                    selected -> Color.White
                    else -> StudioColors.TextMuted
                },
                size = 15.dp,
            )
            Text(
                text = label,
                color = when {
                    !enabled -> StudioColors.TextMuted.copy(alpha = 0.35f)
                    selected -> Color.White
                    else -> StudioColors.TextMuted
                },
                fontSize = 8.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Clip,
                lineHeight = 10.sp,
            )
        }
    }
}

/**
 * Compact horizontal icon + label tile for tight header/inline slots — same Left-Rail DNA.
 */
@Composable
fun StudioCompactTile(
    icon: StudioIcon,
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) accent.copy(alpha = 0.28f) else Color.Transparent)
            .border(1.dp, if (selected) accent else Color.Transparent, RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        StudioVectorIcon(icon, if (selected) Color.White else StudioColors.TextMuted, 12.dp)
        Text(
            text = label,
            color = if (selected) Color.White else StudioColors.TextMuted,
            fontSize = 9.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Clean square transparent icon button matching LeftToolRail's quiet unselected feel.
 */
@Composable
fun StudioIconAction(
    icon: StudioIcon,
    active: Boolean,
    accent: Color,
    size: Dp = 13.dp,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active && enabled) accent.copy(alpha = 0.26f) else Color.Transparent)
            .border(1.dp, if (active && enabled) accent.copy(alpha = 0.85f) else Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(5.dp),
        contentAlignment = Alignment.Center,
    ) {
        StudioVectorIcon(
            icon = icon,
            tint = when {
                !enabled -> StudioColors.TextMuted.copy(alpha = 0.30f)
                active -> Color.White
                else -> StudioColors.TextMuted
            },
            size = size,
        )
    }
}

/**
 * Quiet selectable text option chip (for presets, joint names, parent names).
 * Transparent/quiet when unselected, Left-Rail translucent accent when selected.
 */
@Composable
fun StudioOptionChip(
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    trailingIcon: StudioIcon? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) accent.copy(alpha = 0.26f) else StudioColors.StudioBg.copy(alpha = 0.65f))
            .border(1.dp, if (selected) accent else Color.Transparent, RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else StudioColors.TextMuted,
            fontSize = 9.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailingIcon != null) {
            StudioVectorIcon(trailingIcon, if (selected) Color.White else StudioColors.TextMuted, 9.dp)
        }
    }
}

/**
 * Refined numeric scrub field matching the Left Rail's translucent accent style:
 * - Soft translucent color badge (`color.copy(alpha = 0.22f)`) on the left, draggable horizontally with S-Pen.
 * - Quiet dark input well, tap to type exact numbers.
 */
@Composable
fun UnityAxisField(
    axis: String,
    color: Color,
    value: Float,
    step: Float,
    range: ClosedFloatingPointRange<Float>,
    decimals: Int,
    highlighted: Boolean,
    onActivate: () -> Unit,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var text by remember { mutableStateOf(formatDecimal(value, decimals)) }
    LaunchedEffect(value) {
        val formatted = formatDecimal(value, decimals)
        if (text.toFloatOrNull()?.let { abs(it - value) > step * 0.2f } != false) {
            text = formatted
        }
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(StudioColors.StudioBg)
            .border(1.dp, if (highlighted) color else StudioColors.PanelBorder, RoundedCornerShape(9.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .background(color.copy(alpha = if (highlighted) 0.36f else 0.18f))
                .pointerInput(axis, step, range) {
                    var currentVal = value
                    detectHorizontalDragGestures(
                        onDragStart = {
                            currentVal = value
                            onActivate()
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            currentVal = (currentVal + dragAmount * step * 0.45f).coerceIn(range.start, range.endInclusive)
                            text = formatDecimal(currentVal, decimals)
                            onValueChange(currentVal)
                        },
                    )
                }
                .padding(horizontal = 6.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = axis,
                color = if (highlighted) Color.White else color,
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        BasicTextField(
            value = text,
            onValueChange = { raw ->
                text = raw
                raw.toFloatOrNull()?.let { parsed ->
                    onActivate()
                    onValueChange(parsed.coerceIn(range.start, range.endInclusive))
                }
            },
            singleLine = true,
            textStyle = TextStyle(
                color = StudioColors.TextPrimary,
                fontSize = 9.5.sp,
                fontFamily = FontFamily.Monospace,
            ),
            cursorBrush = SolidColor(color),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                text.toFloatOrNull()?.let { onValueChange(it.coerceIn(range.start, range.endInclusive)) }
            }),
            modifier = Modifier
                .weight(1f)
                .widthIn(min = 24.dp)
                .padding(horizontal = 5.dp, vertical = 5.dp),
        )
    }
}

private fun formatDecimal(v: Float, decimals: Int): String = when (decimals) {
    0 -> v.roundToInt().toString()
    1 -> {
        val r = (v * 10f).roundToInt()
        "${r / 10}.${abs(r % 10)}"
    }
    else -> {
        val r = (v * 100f).roundToInt()
        val frac = abs(r % 100).toString().padStart(2, '0')
        "${r / 100}.$frac"
    }
}
