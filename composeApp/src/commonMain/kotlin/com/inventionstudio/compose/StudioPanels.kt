package com.inventionstudio.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.inventionstudio.ai.CoachingCard
import com.inventionstudio.ai.InventionPromptCard
import com.inventionstudio.ai.ScaffoldingLevel
import com.inventionstudio.canvas.BrushPreset
import com.inventionstudio.canvas.DrawingLayer
import com.inventionstudio.canvas.LayerKind
import com.inventionstudio.geometry.GestureTelemetry
import com.inventionstudio.rig3d.BalanceStatus
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun StudioHudOverlay(
    controller: StudioController,
    appUpdater: AppUpdater,
    onOpenCharacterEditor: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenProjects: () -> Unit,
    onOpenUpdates: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val canvasState by controller.canvasController.stateFlow.collectAsState()
    val updateState by appUpdater.state.collectAsState()
    var layersExpanded by remember { mutableStateOf(false) }
    var aiDrawerExpanded by remember { mutableStateOf(true) }

    Box(modifier = modifier.fillMaxSize().padding(10.dp)) {
        // 1. Top-Left Compact Strip
        TopLeftStudioStrip(
            controller = controller,
            updateState = updateState,
            onOpenCharacterEditor = onOpenCharacterEditor,
            onOpenProjects = onOpenProjects,
            onOpenUpdates = onOpenUpdates,
            onOpenSettings = onOpenSettings,
            modifier = Modifier.align(Alignment.TopStart),
        )

        // 2. Floating Mini-PiP ("About To..." Invention Prompt Card)
        controller.activePrompt?.let { prompt ->
            FloatingPromptMiniPiP(
                prompt = prompt,
                isAiBusy = controller.isAiBusy,
                onNextPrompt = { controller.requestNewInventionPose() },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 46.dp),
            )
        }

        // 3. Bottom-Left Collapsible Layer Pill + Expandable Layer Drawer
        BottomLeftLayerDock(
            controller = controller,
            layers = canvasState.layers,
            activeLayerId = canvasState.activeLayerId,
            activeBrush = canvasState.activeBrush,
            isEraserActive = canvasState.isEraserActive,
            canUndo = canvasState.canUndo,
            canRedo = canvasState.canRedo,
            expanded = layersExpanded,
            onToggleExpanded = { layersExpanded = !layersExpanded },
            modifier = Modifier.align(Alignment.BottomStart),
        )

        // 4. Right-Edge Collapsible AI Mentor & Rig Drawer
        RightAiMentorDrawer(
            controller = controller,
            selectedAiCount = controller.canvasController.getSelectedAiLayers().size,
            expanded = aiDrawerExpanded,
            onToggleExpanded = { aiDrawerExpanded = !aiDrawerExpanded },
            modifier = Modifier.align(Alignment.TopEnd),
        )

        // 5. 1-Second Corner Toast Pill for S-Pen side-button & action feedback
        AnimatedVisibility(
            visible = controller.toastMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 18.dp),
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
private fun TopLeftStudioStrip(
    controller: StudioController,
    updateState: UpdateState,
    onOpenCharacterEditor: () -> Unit,
    onOpenProjects: () -> Unit,
    onOpenUpdates: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var timerMenuOpen by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()

    Row(
        modifier = modifier
            .horizontalScroll(scrollState)
            .clip(RoundedCornerShape(14.dp))
            .background(StudioColors.PanelBg)
            .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(14.dp))
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Active Character Button
        StudioChipButton(
            text = controller.activeBlueprint.name,
            accent = StudioColors.HamptonTerracotta,
            selected = false,
            onClick = onOpenCharacterEditor,
        )

        VerticalHairline()

        // Stage Tabs
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(StudioColors.StudioBg)
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            StudioStage.entries.forEach { st ->
                StudioChipButton(
                    text = st.label,
                    accent = when (st) {
                        StudioStage.WIREFRAME -> StudioColors.ColEraseBlue
                        StudioStage.FORMS -> StudioColors.HamptonViolet
                        StudioStage.HAND_DRAW -> StudioColors.HamptonTerracotta
                    },
                    selected = controller.stage == st,
                    onClick = { controller.selectStage(st) },
                )
            }
        }

        VerticalHairline()

        // Scaffolding Dial
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(StudioColors.StudioBg)
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ScaffoldingLevel.entries.forEach { lvl ->
                val label = when (lvl) {
                    ScaffoldingLevel.GUIDED -> "Guided"
                    ScaffoldingLevel.REDLINE -> "Redline"
                    ScaffoldingLevel.INVENTION -> "Invention"
                }
                StudioChipButton(
                    text = label,
                    accent = StudioColors.HamptonRed,
                    selected = controller.scaffoldingLevel == lvl,
                    onClick = { controller.scaffoldingLevel = lvl },
                )
            }
        }

        VerticalHairline()

        // Gesture Timer Pill
        Box {
            val timerText = controller.timerRemainingSec?.let { rem ->
                val m = rem / 60
                val s = rem % 60
                "⏱ $m:${s.toString().padStart(2, '0')}"
            } ?: "⏱ ${controller.gestureTimerOption.label}"

            StudioChipButton(
                text = timerText,
                accent = if (controller.timerRemainingSec != null) StudioColors.WarningAmber else StudioColors.ColEraseBlue,
                selected = controller.timerRemainingSec != null,
                onClick = { timerMenuOpen = true },
            )
            DropdownMenu(
                expanded = timerMenuOpen,
                onDismissRequest = { timerMenuOpen = false },
                containerColor = StudioColors.PanelElevated,
            ) {
                GestureTimerOption.entries.forEach { opt ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = opt.label,
                                color = StudioColors.TextPrimary,
                                fontSize = 12.sp,
                            )
                        },
                        onClick = {
                            timerMenuOpen = false
                            controller.selectGestureTimer(opt)
                        },
                    )
                }
            }
        }

        // Save & Projects
        StudioChipButton(
            text = "Save",
            accent = StudioColors.BalancedGreen,
            selected = false,
            onClick = { controller.saveCurrentProject() },
        )
        StudioChipButton(
            text = "Studies",
            accent = StudioColors.ColEraseBlue,
            selected = false,
            onClick = onOpenProjects,
        )

        val hasNewUpdate = updateState is UpdateState.Available || updateState is UpdateState.Downloading
        StudioChipButton(
            text = when (updateState) {
                is UpdateState.Available -> "↑ Update!"
                is UpdateState.Downloading -> "↓ ${(updateState.progress * 100).toInt()}%"
                is UpdateState.Checking -> "Checking..."
                else -> "↑ Update"
            },
            accent = if (hasNewUpdate) StudioColors.BalancedGreen else StudioColors.ColEraseBlue,
            selected = hasNewUpdate,
            onClick = onOpenUpdates,
        )

        // Settings Gear (Vector Canvas icon)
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
}

@Composable
private fun BottomLeftLayerDock(
    controller: StudioController,
    layers: List<DrawingLayer>,
    activeLayerId: String,
    activeBrush: BrushPreset,
    isEraserActive: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeLayer = layers.firstOrNull { it.id == activeLayerId }
    var templateMenuOpen by remember { mutableStateOf(false) }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .width(340.dp)
                    .heightIn(max = 390.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(StudioColors.PanelBg)
                    .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(14.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Header + Template Switcher + Add Layer
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Layers (AI queued: ${controller.canvasController.getSelectedAiLayers().size})",
                        color = StudioColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box {
                            StudioChipButton(
                                text = controller.activeTemplate.label,
                                accent = StudioColors.HamptonViolet,
                                selected = false,
                                onClick = { templateMenuOpen = true },
                            )
                            DropdownMenu(
                                expanded = templateMenuOpen,
                                onDismissRequest = { templateMenuOpen = false },
                                containerColor = StudioColors.PanelElevated,
                            ) {
                                LayerTemplateOption.entries.forEach { tpl ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(tpl.label, color = StudioColors.TextPrimary, fontSize = 12.sp)
                                        },
                                        onClick = {
                                            templateMenuOpen = false
                                            controller.switchLayerTemplate(tpl)
                                        },
                                    )
                                }
                            }
                        }
                        StudioChipButton(
                            text = "+ Layer",
                            accent = StudioColors.ColEraseBlue,
                            selected = false,
                            onClick = { controller.addNewHandLayer() },
                        )
                    }
                }

                // Quick Pencil/Eraser Swatches
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Pen:", color = StudioColors.TextMuted, fontSize = 11.sp)
                    listOf(
                        BrushPreset.COL_ERASE_BLUE to "Blue",
                        BrushPreset.COL_ERASE_RED to "Red",
                        BrushPreset.VIOLET_FORM to "Violet",
                        BrushPreset.TERRACOTTA_ANATOMY to "Terra",
                        BrushPreset.GRAPHITE_HS to "Graph",
                    ).forEach { (preset, _) ->
                        val isSel = !isEraserActive && activeBrush == preset
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Color(preset.colorArgb.toInt()))
                                .border(
                                    width = if (isSel) 2.5.dp else 1.dp,
                                    color = if (isSel) Color.White else StudioColors.PanelBorder,
                                    shape = CircleShape,
                                )
                                .clickable { controller.canvasController.selectBrush(preset) },
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    StudioChipButton(
                        text = if (isEraserActive) "Eraser ON" else "Eraser",
                        accent = StudioColors.HamptonRed,
                        selected = isEraserActive,
                        onClick = { controller.canvasController.toggleEraser() },
                    )
                }

                HorizontalDivider(color = StudioColors.PanelBorder)

                // Layer list (top-to-bottom like traditional drawing apps)
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    items(layers.reversed(), key = { it.id }) { layer ->
                        val isActive = layer.id == activeLayerId
                        LayerRowItem(
                            layer = layer,
                            isActive = isActive,
                            onSelect = {
                                if (layer.kind == LayerKind.WIREFRAME_3D) {
                                    controller.selectStage(StudioStage.WIREFRAME)
                                } else if (layer.kind == LayerKind.BASE_FORMS_3D) {
                                    controller.selectStage(StudioStage.FORMS)
                                } else {
                                    controller.canvasController.selectActiveLayer(layer.id)
                                    if (controller.stage != StudioStage.HAND_DRAW) {
                                        controller.selectStage(StudioStage.HAND_DRAW)
                                    }
                                }
                            },
                            onToggleVisible = { controller.canvasController.toggleLayerVisibility(layer.id) },
                            onToggleSendToAi = { controller.canvasController.toggleSendToAi(layer.id) },
                            onOpacityChange = { controller.canvasController.setLayerOpacity(layer.id, it) },
                        )
                    }
                }
            }
        }

        // Collapsed Slim Pill
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(StudioColors.PanelBg)
                .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(
                        if (isEraserActive) {
                            StudioColors.HamptonRed
                        } else {
                            Color((activeLayer?.role?.defaultColorArgb ?: 0xFF2B6CB0L).toInt())
                        },
                    ),
            )
            Text(
                text = activeLayer?.name ?: "No Layer",
                color = StudioColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 125.dp),
            )
            StudioChipButton(
                text = if (isEraserActive) "Eraser" else StudioController.brushDisplayName(activeBrush).substringBefore(" "),
                accent = if (isEraserActive) StudioColors.HamptonRed else StudioColors.ColEraseBlue,
                selected = isEraserActive,
                onClick = { controller.canvasController.toggleEraser() },
            )
            MiniActionBadge(
                text = "↶",
                enabled = canUndo,
                onClick = { controller.undoStroke() },
            )
            MiniActionBadge(
                text = "↷",
                enabled = canRedo,
                onClick = { controller.redoStroke() },
            )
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
private fun LayerRowItem(
    layer: DrawingLayer,
    isActive: Boolean,
    onSelect: () -> Unit,
    onToggleVisible: () -> Unit,
    onToggleSendToAi: () -> Unit,
    onOpacityChange: (Float) -> Unit,
) {
    val roleColor = Color(layer.role.defaultColorArgb.toInt())
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (isActive) Color(0xFF2B3240) else StudioColors.PanelElevated)
            .border(
                width = 1.dp,
                color = if (isActive) roleColor else StudioColors.PanelBorder,
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onSelect)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Eye visibility toggle
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (layer.visible) StudioColors.ColEraseBlue.copy(alpha = 0.25f) else StudioColors.StudioBg)
                    .clickable(onClick = onToggleVisible)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            ) {
                Text(
                    text = if (layer.visible) "👁" else "—",
                    color = if (layer.visible) StudioColors.TextPrimary else StudioColors.TextMuted,
                    fontSize = 11.sp,
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = layer.name,
                    color = StudioColors.TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(roleColor.copy(alpha = 0.22f))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = if (layer.kind == LayerKind.HAND_DRAWN) layer.role.displayName else "3D Rig",
                            color = roleColor,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (layer.kind == LayerKind.HAND_DRAWN) {
                        Text(
                            text = "${layer.strokes.size} st",
                            color = StudioColors.TextMuted,
                            fontSize = 9.sp,
                        )
                    }
                }
            }

            if (layer.kind == LayerKind.HAND_DRAWN) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("AI", color = StudioColors.TextMuted, fontSize = 9.sp)
                    Checkbox(
                        checked = layer.sendToAi,
                        onCheckedChange = { onToggleSendToAi() },
                        modifier = Modifier.size(22.dp),
                        colors = CheckboxDefaults.colors(
                            checkedColor = StudioColors.HamptonViolet,
                            uncheckedColor = StudioColors.TextMuted,
                        ),
                    )
                }
            }
        }

        // Compact opacity slider for active or visible layer
        if (isActive) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Op ${(layer.opacity * 100).toInt()}%",
                    color = StudioColors.TextMuted,
                    fontSize = 9.sp,
                    modifier = Modifier.width(44.dp),
                )
                Slider(
                    value = layer.opacity,
                    onValueChange = onOpacityChange,
                    valueRange = 0f..1f,
                    modifier = Modifier.weight(1f).height(20.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = roleColor,
                        activeTrackColor = roleColor,
                    ),
                )
            }
        }
    }
}

@Composable
private fun FloatingPromptMiniPiP(
    prompt: InventionPromptCard,
    isAiBusy: Boolean,
    onNextPrompt: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var collapsed by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
            .widthIn(min = 210.dp, max = 300.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(StudioColors.PanelBg)
            .border(1.dp, StudioColors.HamptonTerracotta.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    offsetX += dragAmount.x
                    offsetY += dragAmount.y
                }
            }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = prompt.title,
                color = StudioColors.HamptonTerracotta,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                StudioChipButton(
                    text = if (isAiBusy) "..." else "Next",
                    accent = StudioColors.ColEraseBlue,
                    selected = false,
                    onClick = onNextPrompt,
                )
                StudioChipButton(
                    text = if (collapsed) "+" else "–",
                    accent = StudioColors.TextMuted,
                    selected = false,
                    onClick = { collapsed = !collapsed },
                )
            }
        }

        if (!collapsed) {
            Text(
                text = "${prompt.actionVerb} · ${prompt.weightShift}",
                color = StudioColors.TextPrimary,
                fontSize = 10.sp,
                lineHeight = 13.sp,
            )
            Text(
                text = "Cue: ${prompt.anticipationCue}",
                color = StudioColors.TextMuted,
                fontSize = 10.sp,
                lineHeight = 13.sp,
            )
            Text(
                text = "Cam: ${prompt.cameraHint} | Light: ${prompt.lightHint}",
                color = Color(0xFFCBD5E1),
                fontSize = 9.sp,
                lineHeight = 12.sp,
            )
        }
    }
}

@Composable
private fun RightAiMentorDrawer(
    controller: StudioController,
    selectedAiCount: Int,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Collapse/Expand Header Pill
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(StudioColors.PanelBg)
                .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (controller.isAiBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = StudioColors.HamptonViolet,
                )
            }
            StudioChipButton(
                text = if (controller.showUnderdrawingAndAi) "Overlay ON" else "Overlay OFF",
                accent = StudioColors.HamptonViolet,
                selected = controller.showUnderdrawingAndAi,
                onClick = { controller.showUnderdrawingAndAi = !controller.showUnderdrawingAndAi },
            )
            StudioChipButton(
                text = if (expanded) "Mentor ▶" else "◀ Mentor",
                accent = StudioColors.ColEraseBlue,
                selected = expanded,
                onClick = onToggleExpanded,
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .width(292.dp)
                    .heightIn(max = 520.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(StudioColors.PanelBg)
                    .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(14.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Mode indicator
                Text(
                    text = if (controller.isUsingOfflineMock()) {
                        "AI Mentor · Offline Mock Mode"
                    } else {
                        "AI Mentor · Gemini Connected"
                    },
                    color = StudioColors.TextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                )

                // Primary AI Action Buttons
                ActionPrimaryButton(
                    text = "New \"About To...\" Pose",
                    accent = StudioColors.HamptonTerracotta,
                    enabled = !controller.isAiBusy,
                    onClick = { controller.requestNewInventionPose() },
                )
                ActionPrimaryButton(
                    text = "Fit Wireframe to Gesture",
                    accent = StudioColors.ColEraseBlue,
                    enabled = !controller.isAiBusy,
                    onClick = { controller.requestFitWireframeToGesture() },
                )
                ActionPrimaryButton(
                    text = "Critique Selected Layers ($selectedAiCount)",
                    accent = StudioColors.HamptonViolet,
                    enabled = !controller.isAiBusy,
                    onClick = { controller.requestCritiqueSelectedLayers() },
                )

                // Live Gesture Economy / C-S-I Telemetry
                controller.gestureTelemetry?.let { telemetry ->
                    GestureTelemetryBar(telemetry)
                }

                // 3D Rig / Camera / Light Controls (prominent in Wireframe & Forms stages, plus Orbit Peek)
                HorizontalDivider(color = StudioColors.PanelBorder)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StudioChipButton(
                        text = if (controller.isOrbitPeeking) "Orbit Peek ON" else "Orbit Peek",
                        accent = StudioColors.WarningAmber,
                        selected = controller.isOrbitPeeking,
                        onClick = { controller.toggleOrbitPeek() },
                        modifier = Modifier.weight(1f),
                    )
                    StudioChipButton(
                        text = if (controller.pose.lockedDrawingCamera != null) "Cam Locked" else "Lock Cam",
                        accent = StudioColors.ColEraseBlue,
                        selected = controller.pose.lockedDrawingCamera != null,
                        onClick = { controller.toggleLockDrawingCamera() },
                        modifier = Modifier.weight(1f),
                    )
                }

                if (controller.stage != StudioStage.HAND_DRAW) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        StudioChipButton(
                            text = "Plumb",
                            accent = StudioColors.BalancedGreen,
                            selected = controller.showPlumbLine,
                            onClick = { controller.showPlumbLine = !controller.showPlumbLine },
                        )
                        StudioChipButton(
                            text = "Landmarks",
                            accent = StudioColors.HamptonRed,
                            selected = controller.showLandmarks,
                            onClick = { controller.showLandmarks = !controller.showLandmarks },
                        )
                        StudioChipButton(
                            text = "Shadow",
                            accent = StudioColors.TextPrimary,
                            selected = controller.showLightTerminator,
                            onClick = { controller.showLightTerminator = !controller.showLightTerminator },
                        )
                        StudioChipButton(
                            text = if (controller.pose.allowStretch) "Stretch" else "Rigid",
                            accent = StudioColors.HamptonTerracotta,
                            selected = controller.pose.allowStretch,
                            onClick = { controller.toggleAllowStretch() },
                        )
                    }

                    // Balance & Contrapposto Readout
                    val balanceText = when (controller.projectedScene.plumbLine.balanceStatus) {
                        BalanceStatus.BALANCED -> "Balanced"
                        BalanceStatus.WEIGHT_SHIFT_LEFT -> "Weight Left"
                        BalanceStatus.WEIGHT_SHIFT_RIGHT -> "Weight Right"
                        BalanceStatus.OFF_BALANCE -> "Off Balance"
                    }
                    Text(
                        text = "Balance: $balanceText · Contrapposto: ${controller.projectedScene.contrappostoAngleDeg.roundToInt()}°",
                        color = StudioColors.TextMuted,
                        fontSize = 10.sp,
                    )

                    // Horizon Y Slider
                    LabeledCompactSlider(
                        label = "Horizon Y",
                        valueText = "${(controller.pose.effectiveCamera.horizonNormalizedY * 100).roundToInt()}%",
                        value = controller.pose.effectiveCamera.horizonNormalizedY,
                        range = 0.1f..0.9f,
                        accent = StudioColors.ColEraseBlue,
                        onValueChange = { controller.setHorizonY(it) },
                    )

                    // Light Azimuth & Elevation Sliders
                    LabeledCompactSlider(
                        label = "Light Azimuth",
                        valueText = "${controller.lightAzimuthDeg.roundToInt()}°",
                        value = controller.lightAzimuthDeg,
                        range = -180f..180f,
                        accent = StudioColors.WarningAmber,
                        onValueChange = { controller.setLightDirectionAngle(it, controller.lightElevationDeg) },
                    )
                    LabeledCompactSlider(
                        label = "Light Elev",
                        valueText = "${controller.lightElevationDeg.roundToInt()}°",
                        value = controller.lightElevationDeg,
                        range = -60f..85f,
                        accent = StudioColors.WarningAmber,
                        onValueChange = { controller.setLightDirectionAngle(controller.lightAzimuthDeg, it) },
                    )

                    StudioChipButton(
                        text = "Reset Pose to Neutral",
                        accent = StudioColors.TextMuted,
                        selected = false,
                        onClick = { controller.resetPoseToNeutral() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Redline Overlay Opacity Slider
                LabeledCompactSlider(
                    label = "Redline Opacity",
                    valueText = "${(controller.redlineOpacity * 100).roundToInt()}%",
                    value = controller.redlineOpacity,
                    range = 0f..1f,
                    accent = StudioColors.HamptonRed,
                    onValueChange = { controller.redlineOpacity = it },
                )

                // Critique Coaching Cards (max 3)
                controller.latestCritique?.let { critique ->
                    HorizontalDivider(color = StudioColors.PanelBorder)
                    Text(
                        text = critique.overallRead,
                        color = StudioColors.TextPrimary,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                    )
                    critique.coachingCards.take(3).forEach { card ->
                        CoachingCardView(card)
                    }
                }
            }
        }
    }
}

@Composable
private fun GestureTelemetryBar(telemetry: GestureTelemetry) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(StudioColors.PanelElevated)
            .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(10.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Gesture Economy: ${telemetry.economyScore0To100}/100",
                color = if (telemetry.economyScore0To100 >= 70) StudioColors.BalancedGreen else StudioColors.WarningAmber,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "C:${telemetry.cCount} S:${telemetry.sCount} I:${telemetry.iCount} F:${telemetry.fragmentedCount}",
                color = StudioColors.TextMuted,
                fontSize = 10.sp,
            )
        }
        telemetry.hints.firstOrNull()?.let { hint ->
            Text(
                text = hint,
                color = Color(0xFFCBD5E1),
                fontSize = 10.sp,
                lineHeight = 13.sp,
            )
        }
    }
}

@Composable
private fun CoachingCardView(card: CoachingCard) {
    val sevColor = when (card.severity.lowercase()) {
        "high" -> StudioColors.HamptonRed
        "low" -> StudioColors.BalancedGreen
        else -> StudioColors.WarningAmber
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(StudioColors.PanelElevated)
            .border(1.dp, sevColor.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = card.title,
                color = StudioColors.TextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(sevColor.copy(alpha = 0.22f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = card.severity.uppercase(),
                    color = sevColor,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Text(
            text = card.hamptonPrinciple,
            color = StudioColors.HamptonTerracotta,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = card.fix,
            color = Color(0xFFCBD5E1),
            fontSize = 10.sp,
            lineHeight = 13.sp,
        )
    }
}

@Composable
private fun LabeledCompactSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: Color,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, color = StudioColors.TextMuted, fontSize = 10.sp)
            Text(valueText, color = StudioColors.TextPrimary, fontSize = 10.sp, fontWeight = FontWeight.Medium)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.fillMaxWidth().height(22.dp),
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
            ),
        )
    }
}

@Composable
fun StudioChipButton(
    text: String,
    accent: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) accent.copy(alpha = 0.28f) else StudioColors.PanelElevated)
            .border(
                width = 1.dp,
                color = if (selected) accent else StudioColors.PanelBorder,
                shape = RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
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
private fun ActionPrimaryButton(
    text: String,
    accent: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (enabled) accent.copy(alpha = 0.24f) else StudioColors.PanelElevated)
            .border(1.dp, if (enabled) accent else StudioColors.PanelBorder, RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (enabled) StudioColors.TextPrimary else StudioColors.TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun MiniActionBadge(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(StudioColors.PanelElevated)
            .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(7.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (enabled) StudioColors.TextPrimary else StudioColors.TextMuted,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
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
