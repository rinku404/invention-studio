package com.inventionstudio.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.inventionstudio.rig3d.CharacterPresets
import com.inventionstudio.rig3d.CustomFormBlueprint
import com.inventionstudio.rig3d.CustomFormPresets

private enum class AssetsBrowserTab {
    FIGURES,
    FORMS,
    CUSTOM,
}

@Composable
fun AssetsBrowserDialog(
    controller: StudioController,
    onDismiss: () -> Unit,
) {
    var activeTab by remember { mutableStateOf(AssetsBrowserTab.FORMS) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 520.dp, max = 760.dp)
                .heightIn(max = 520.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(StudioColors.PanelBg)
                .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header + Tabs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StudioVectorIcon(StudioIcon.ASSETS, StudioColors.HamptonViolet, 18.dp)
                    Text("Assets Library", color = StudioColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    StudioChipButton("Figures", StudioColors.HamptonViolet, activeTab == AssetsBrowserTab.FIGURES) { activeTab = AssetsBrowserTab.FIGURES }
                    StudioChipButton("3D Forms", StudioColors.BalancedGreen, activeTab == AssetsBrowserTab.FORMS) { activeTab = AssetsBrowserTab.FORMS }
                    StudioChipButton("My Custom (${controller.savedCustomForms.size})", StudioColors.WarningAmber, activeTab == AssetsBrowserTab.CUSTOM) { activeTab = AssetsBrowserTab.CUSTOM }
                    StudioChipButton("Close", StudioColors.TextMuted, false, onClick = onDismiss)
                }
            }

            HorizontalDivider(color = StudioColors.PanelBorder)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (activeTab) {
                    AssetsBrowserTab.FIGURES -> {
                        val allChars = (CharacterPresets.all + controller.savedCharacters).distinctBy { it.id }
                        allChars.forEach { bp ->
                            AssetRowCard(
                                title = bp.name,
                                subtitle = "25-joint Hampton articulated figure (${bp.dimensions.headHeightUnits} heads)",
                                accent = StudioColors.HamptonViolet,
                                onAdd = {
                                    controller.addCharacterAssetToScene(bp)
                                    onDismiss()
                                },
                                onEdit = null,
                            )
                        }
                    }

                    AssetsBrowserTab.FORMS -> {
                        Text(
                            text = "Hampton constructive forms (Box / Wedge, Tapered Cylinder, Egg / Ovoid) — add to scene or open directly in the full-screen Asset Editor!",
                            color = StudioColors.TextMuted,
                            fontSize = 11.sp,
                        )
                        CustomFormPresets.builtInForms.forEach { form ->
                            AssetRowCard(
                                title = form.name,
                                subtitle = "${form.nodes.size} joint(s): ${form.nodes.joinToString(" · ") { it.name }}",
                                accent = StudioColors.BalancedGreen,
                                onAdd = {
                                    controller.addCustomFormAssetToScene(form)
                                    onDismiss()
                                },
                                onEdit = {
                                    controller.openAssetInFullScreenEditor(form, targetLayerId = null)
                                    onDismiss()
                                },
                            )
                        }
                    }

                    AssetsBrowserTab.CUSTOM -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Build custom articulated forms in the full-screen Asset Editor with live S-Pen pull handles.",
                                color = StudioColors.TextMuted,
                                fontSize = 11.sp,
                                modifier = Modifier.weight(1f),
                            )
                            StudioChipButton(
                                text = "+ Create New Asset",
                                accent = StudioColors.BalancedGreen,
                                selected = true,
                                onClick = {
                                    controller.createNewCustomAssetInEditor()
                                    onDismiss()
                                },
                            )
                        }

                        if (controller.savedCustomForms.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(StudioColors.PanelElevated)
                                    .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(12.dp))
                                    .padding(20.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "No saved custom forms yet — tap \"+ Create New Asset\" above to open the full-screen Asset Editor!",
                                    color = StudioColors.TextMuted,
                                    fontSize = 12.sp,
                                )
                            }
                        } else {
                            controller.savedCustomForms.forEach { form ->
                                AssetRowCard(
                                    title = form.name,
                                    subtitle = "${form.nodes.size} custom joints · Reusable asset",
                                    accent = StudioColors.WarningAmber,
                                    onAdd = {
                                        controller.addCustomFormAssetToScene(form)
                                        onDismiss()
                                    },
                                    onEdit = {
                                        controller.openAssetInFullScreenEditor(form, targetLayerId = null)
                                        onDismiss()
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AssetRowCard(
    title: String,
    subtitle: String,
    accent: Color,
    onAdd: () -> Unit,
    onEdit: (() -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(StudioColors.PanelElevated)
            .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = StudioColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = StudioColors.TextMuted, fontSize = 10.sp)
        }
        if (onEdit != null) {
            StudioChipButton(text = "Edit Full-Screen", accent = StudioColors.WarningAmber, selected = false, onClick = onEdit)
        }
        StudioChipButton(text = "+ Add", accent = accent, selected = true, onClick = onAdd)
    }
}
