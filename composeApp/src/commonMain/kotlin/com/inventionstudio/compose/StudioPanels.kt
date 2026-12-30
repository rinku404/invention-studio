package com.inventionstudio.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun StudioHudOverlay(
    controller: StudioController,
    appUpdater: AppUpdater,
    onOpenAssets: () -> Unit,
    onOpenCharacterEditor: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenUpdates: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize()) {
        if (!controller.zenFullscreenMode) {
            // 1. LEFT VERTICAL RAIL (Icons + Labels default · Scene Studio & Asset Editor)
            LeftToolRail(
                controller = controller,
                appUpdater = appUpdater,
                onOpenAssets = onOpenAssets,
                onOpenSettings = onOpenSettings,
                onOpenUpdates = onOpenUpdates,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 10.dp, top = 12.dp, bottom = 12.dp),
            )

            // 2. CONDITIONAL TOP CONTEXT PILL (ONLY when in Asset Editor, Flat Sketch Edit, or Pick Part mode!)
            TopContextPill(
                controller = controller,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp),
            )

            // 3. RIGHT COLLAPSIBLE STACK (Inspector ALWAYS Top · Layers / Parts ALWAYS Bottom!)
            RightStudioDock(
                controller = controller,
                onOpenAssets = onOpenAssets,
                onOpenCharacterProportions = onOpenCharacterEditor,
                modifier = Modifier
                    .align(if (controller.rightDockExpanded) Alignment.TopEnd else Alignment.CenterEnd)
                    .padding(end = 10.dp, top = 10.dp, bottom = 10.dp)
                    .then(if (controller.rightDockExpanded) Modifier.fillMaxHeight() else Modifier),
            )
        }

        // 4. FLOATING BLENDER-STYLE RADIAL PIE MENU (Opened by 1-Finger Double-Tap!)
        controller.pieMenuScreenPos?.let { anchor ->
            RadialPieMenuOverlay(
                controller = controller,
                anchorScreenPx = anchor,
                onDismiss = { controller.dismissPieMenu() },
            )
        }

        // 5. TRANSIENT BOTTOM TOAST PILL
        controller.toastMessage?.let { msg ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xEE111827))
                    .border(1.dp, StudioColors.ColEraseBlue, RoundedCornerShape(20.dp))
                    .clickable { controller.dismissToast() }
                    .padding(horizontal = 16.dp, vertical = 7.dp),
            ) {
                Text(
                    text = msg,
                    color = StudioColors.TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun TopContextPill(
    controller: StudioController,
    modifier: Modifier = Modifier,
) {
    when {
        controller.screenMode == EditorScreenMode.ASSET_EDITOR -> {
            Row(
                modifier = modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(StudioColors.PanelBg)
                    .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StudioVectorIcon(StudioIcon.SCULPT, StudioColors.WarningAmber, 14.dp)
                Text(
                    text = controller.editingAssetDraft.name,
                    color = StudioColors.TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                StudioCompactTile(
                    icon = StudioIcon.SAVE_CHECK,
                    label = "Save",
                    selected = true,
                    accent = StudioColors.BalancedGreen,
                    onClick = { controller.saveAssetEditorAndReturn(addToSceneIfNew = true) },
                )
                StudioCompactTile(
                    icon = StudioIcon.CLOSE,
                    label = "Cancel",
                    selected = false,
                    accent = StudioColors.TextMuted,
                    onClick = { controller.exitAssetEditorWithoutSaving() },
                )
            }
        }

        controller.pickingJointForSketchId != null -> {
            Row(
                modifier = modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(StudioColors.PanelBg)
                    .border(1.dp, StudioColors.WarningAmber.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StudioVectorIcon(StudioIcon.TARGET_PICK, StudioColors.WarningAmber, 14.dp)
                Text(
                    text = "Tap joint to anchor plane",
                    color = StudioColors.TextPrimary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                StudioCompactTile(
                    icon = StudioIcon.CLOSE,
                    label = "Cancel",
                    selected = false,
                    accent = StudioColors.TextMuted,
                    onClick = { controller.pickingJointForSketchId?.let { controller.startPickJointForSketch(it) } },
                )
            }
        }

        controller.editingFlatSketchId != null -> {
            val sk = controller.activeItem() as? ChildSketchPlaneItem
            Row(
                modifier = modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(StudioColors.PanelBg)
                    .border(1.dp, StudioColors.HamptonViolet.copy(alpha = 0.75f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StudioVectorIcon(StudioIcon.FLAT_PLANE, StudioColors.HamptonViolet, 14.dp)
                Text(
                    text = "${sk?.name ?: "Plane"} · ${sk?.anchorJointId ?: ""}",
                    color = StudioColors.TextPrimary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                StudioCompactTile(
                    icon = StudioIcon.SAVE_CHECK,
                    label = "Done",
                    selected = true,
                    accent = StudioColors.BalancedGreen,
                    onClick = { controller.exitSketchFlatEdit() },
                )
            }
        }
    }
}

@Composable
fun StudioChipButton(
    text: String,
    accent: Color,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val bg = when {
        !enabled -> StudioColors.PanelElevated.copy(alpha = 0.45f)
        selected -> accent.copy(alpha = 0.30f)
        else -> StudioColors.PanelElevated
    }
    val border = if (selected && enabled) accent else StudioColors.PanelBorder
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (enabled) StudioColors.TextPrimary else StudioColors.TextMuted,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

@Composable
fun studioTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = StudioColors.TextPrimary,
    unfocusedTextColor = StudioColors.TextPrimary,
    focusedBorderColor = StudioColors.ColEraseBlue,
    unfocusedBorderColor = StudioColors.PanelBorder,
    focusedLabelColor = StudioColors.ColEraseBlue,
    unfocusedLabelColor = StudioColors.TextMuted,
    cursorColor = StudioColors.ColEraseBlue,
)
