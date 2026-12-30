package com.inventionstudio.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.inventionstudio.rig3d.CharacterBlueprint
import com.inventionstudio.rig3d.CharacterDimensions
import com.inventionstudio.rig3d.CharacterPresets
import kotlin.math.roundToInt

@Composable
fun CharacterEditorDialog(
    controller: StudioController,
    charLayerId: String,
    onDismiss: () -> Unit,
) {
    val charLayer = LayerTreeOps.findById(controller.layerTree, charLayerId) as? Character3DLayerItem
    val initialBlueprint = controller.blueprintForId(charLayer?.blueprintId ?: CharacterPresets.Natural75.id)
    var editingId by remember(charLayerId) { mutableStateOf(initialBlueprint.id) }
    var editingName by remember(charLayerId) { mutableStateOf(initialBlueprint.name) }
    var dims by remember(charLayerId) { mutableStateOf(initialBlueprint.dimensions) }

    fun applyLivePreview(newDims: CharacterDimensions) {
        dims = newDims.coerced()
        controller.previewCharacterDimensions(
            charLayerId = charLayerId,
            blueprint = CharacterBlueprint(id = editingId, name = editingName.ifBlank { "Custom Character" }, dimensions = dims),
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 520.dp, max = 760.dp)
                .heightIn(max = 560.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(StudioColors.PanelBg)
                .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Character Blueprint & Parametric Form Editor",
                    color = StudioColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                StudioChipButton(
                    text = "Close",
                    accent = StudioColors.TextMuted,
                    selected = false,
                    onClick = onDismiss,
                )
            }

            // Preset & Saved Character Chips
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val allChars = (CharacterPresets.all + controller.savedCharacters)
                    .distinctBy { it.id }
                allChars.forEach { bp ->
                    StudioChipButton(
                        text = bp.name,
                        accent = StudioColors.HamptonTerracotta,
                        selected = editingId == bp.id,
                        onClick = {
                            editingId = bp.id
                            editingName = bp.name
                            dims = bp.dimensions
                            controller.setCharacterLayerBlueprint(charLayerId, bp)
                        },
                    )
                }
                StudioChipButton(
                    text = "+ New Custom",
                    accent = StudioColors.ColEraseBlue,
                    selected = false,
                    onClick = {
                        editingId = "custom_${currentEpochMillis()}"
                        editingName = "Custom Figure"
                        applyLivePreview(dims)
                    },
                )
            }

            // Name & Save Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = editingName,
                    onValueChange = { editingName = it },
                    label = { Text("Character Name", fontSize = 11.sp) },
                    singleLine = true,
                    colors = studioTextFieldColors(),
                    modifier = Modifier.weight(1f),
                )
                StudioChipButton(
                    text = "Save Character",
                    accent = StudioColors.BalancedGreen,
                    selected = true,
                    onClick = {
                        val saved = CharacterBlueprint(
                            id = editingId,
                            name = editingName.trim().ifEmpty { "Custom Figure" },
                            dimensions = dims.coerced(),
                        )
                        controller.saveCharacter(charLayerId, saved)
                        onDismiss()
                    },
                )
            }

            HorizontalDivider(color = StudioColors.PanelBorder)

            // Parametric Sliders in a 2-column scrollable grid
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SliderPairRow(
                    left = SliderSpec("Head Height Units", dims.headHeightUnits, 6.0f..8.5f, "h") {
                        applyLivePreview(dims.copy(headHeightUnits = it))
                    },
                    right = SliderSpec("Shoulder Width", dims.shoulderWidthHeads, 1.3f..2.8f, "h") {
                        applyLivePreview(dims.copy(shoulderWidthHeads = it))
                    },
                )
                SliderPairRow(
                    left = SliderSpec("Ribcage Width", dims.ribcageWidth, 0.8f..1.9f, "h") {
                        applyLivePreview(dims.copy(ribcageWidth = it))
                    },
                    right = SliderSpec("Ribcage Height", dims.ribcageHeight, 0.9f..2.0f, "h") {
                        applyLivePreview(dims.copy(ribcageHeight = it))
                    },
                )
                SliderPairRow(
                    left = SliderSpec("Ribcage Depth", dims.ribcageDepth, 0.55f..1.3f, "h") {
                        applyLivePreview(dims.copy(ribcageDepth = it))
                    },
                    right = SliderSpec("Waist Gap", dims.waistGap, 0.15f..0.8f, "h") {
                        applyLivePreview(dims.copy(waistGap = it))
                    },
                )
                SliderPairRow(
                    left = SliderSpec("Pelvis Width", dims.pelvisWidth, 0.8f..1.6f, "h") {
                        applyLivePreview(dims.copy(pelvisWidth = it))
                    },
                    right = SliderSpec("Pelvis Height", dims.pelvisHeight, 0.55f..1.3f, "h") {
                        applyLivePreview(dims.copy(pelvisHeight = it))
                    },
                )
                SliderPairRow(
                    left = SliderSpec("Pelvis Depth", dims.pelvisDepth, 0.5f..1.2f, "h") {
                        applyLivePreview(dims.copy(pelvisDepth = it))
                    },
                    right = SliderSpec("Upper Arm", dims.upperArm, 0.9f..1.8f, "h") {
                        applyLivePreview(dims.copy(upperArm = it))
                    },
                )
                SliderPairRow(
                    left = SliderSpec("Forearm", dims.forearm, 0.75f..1.5f, "h") {
                        applyLivePreview(dims.copy(forearm = it))
                    },
                    right = SliderSpec("Hand", dims.hand, 0.5f..1.0f, "h") {
                        applyLivePreview(dims.copy(hand = it))
                    },
                )
                SliderPairRow(
                    left = SliderSpec("Thigh", dims.thigh, 1.0f..2.4f, "h") {
                        applyLivePreview(dims.copy(thigh = it))
                    },
                    right = SliderSpec("Shin", dims.shin, 1.0f..2.4f, "h") {
                        applyLivePreview(dims.copy(shin = it))
                    },
                )
                SliderPairRow(
                    left = SliderSpec("Foot", dims.foot, 0.65f..1.3f, "h") {
                        applyLivePreview(dims.copy(foot = it))
                    },
                    right = SliderSpec("Deltoid Mass", dims.deltoidMass, 0f..1f, "") {
                        applyLivePreview(dims.copy(deltoidMass = it))
                    },
                )
                SliderPairRow(
                    left = SliderSpec("Pectoral Mass", dims.pectoralMass, 0f..1f, "") {
                        applyLivePreview(dims.copy(pectoralMass = it))
                    },
                    right = SliderSpec("Trapezius Mass", dims.trapeziusMass, 0f..1f, "") {
                        applyLivePreview(dims.copy(trapeziusMass = it))
                    },
                )
                SliderPairRow(
                    left = SliderSpec("Glute Mass", dims.gluteMass, 0f..1f, "") {
                        applyLivePreview(dims.copy(gluteMass = it))
                    },
                    right = SliderSpec("Calf Mass", dims.calfMass, 0f..1f, "") {
                        applyLivePreview(dims.copy(calfMass = it))
                    },
                )
                SliderPairRow(
                    left = SliderSpec("Jaw Taper", dims.jawTaper, 0f..1f, "") {
                        applyLivePreview(dims.copy(jawTaper = it))
                    },
                    right = null,
                )
            }
        }
    }
}

@Composable
fun SettingsDialog(
    controller: StudioController,
    onDismiss: () -> Unit,
) {
    var apiKeyInput by remember { mutableStateOf(controller.getCurrentApiKey()) }

    LaunchedEffect(controller.apiKeyConfigured) {
        if (controller.apiKeyConfigured && controller.availableModels.isEmpty()) {
            controller.fetchAvailableModels()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 460.dp, max = 640.dp)
                .heightIn(max = 560.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(StudioColors.PanelBg)
                .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(16.dp))
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Settings & Tab S6 Lite Setup",
                    color = StudioColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                StudioChipButton(
                    text = "Done",
                    accent = StudioColors.ColEraseBlue,
                    selected = true,
                    onClick = onDismiss,
                )
            }

            // BYOK Gemini API Key
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(StudioColors.PanelElevated)
                    .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Gemini AI Mentor (BYOK — Bring Your Own Key)",
                    color = StudioColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Offline Mock Mode runs automatically without a key (providing dynamic Hampton poses, wireframe fitting, and critiques). Enter a Gemini API key below for live multimodal vision analysis.",
                    color = StudioColors.TextMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                )
                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    label = { Text("Gemini API Key (stored locally)", fontSize = 11.sp) },
                    singleLine = true,
                    colors = studioTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StudioChipButton(
                        text = "Save Key",
                        accent = StudioColors.BalancedGreen,
                        selected = true,
                        onClick = { controller.saveApiKey(apiKeyInput) },
                    )
                    StudioChipButton(
                        text = if (controller.isTestingApi) "Testing..." else "Test Connection",
                        accent = StudioColors.ColEraseBlue,
                        selected = false,
                        onClick = {
                            controller.saveApiKey(apiKeyInput)
                            controller.testApiKey()
                        },
                    )
                    if (apiKeyInput.isNotBlank()) {
                        StudioChipButton(
                            text = "Clear",
                            accent = StudioColors.HamptonRed,
                            selected = false,
                            onClick = {
                                apiKeyInput = ""
                                controller.saveApiKey("")
                            },
                        )
                    }
                }
                controller.apiTestStatus?.let { status ->
                    Text(
                        text = status,
                        color = if (status.startsWith("Error")) StudioColors.HamptonRed else StudioColors.BalancedGreen,
                        fontSize = 11.sp,
                    )
                }

                // Live Gemini Model Picker (populated directly from Google's /v1beta/models for your key!)
                if (controller.apiKeyConfigured) {
                    HorizontalDivider(color = StudioColors.PanelBorder)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Active Model: ${controller.selectedModelId}",
                                color = StudioColors.TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Pick any generateContent model available to your API key.",
                                color = StudioColors.TextMuted,
                                fontSize = 10.sp,
                            )
                        }
                        StudioChipButton(
                            text = if (controller.isLoadingModels) "Loading..." else "Refresh Models",
                            accent = StudioColors.HamptonViolet,
                            selected = false,
                            onClick = { controller.fetchAvailableModels() },
                        )
                    }

                    if (controller.availableModels.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 170.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            controller.availableModels.forEach { model ->
                                val isChosen = model.id == controller.selectedModelId
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isChosen) StudioColors.ColEraseBlue.copy(alpha = 0.25f) else StudioColors.StudioBg)
                                        .border(
                                            width = 1.dp,
                                            color = if (isChosen) StudioColors.ColEraseBlue else StudioColors.PanelBorder,
                                            shape = RoundedCornerShape(8.dp),
                                        )
                                        .clickable { controller.selectModel(model.id) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = model.displayName,
                                            color = StudioColors.TextPrimary,
                                            fontSize = 11.sp,
                                            fontWeight = if (isChosen) FontWeight.Bold else FontWeight.Medium,
                                        )
                                        Text(
                                            text = model.id,
                                            color = StudioColors.TextMuted,
                                            fontSize = 9.sp,
                                        )
                                    }
                                    if (isChosen) {
                                        Text(
                                            text = "Active",
                                            color = StudioColors.BalancedGreen,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Palm Rejection
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(StudioColors.PanelElevated)
                    .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Stylus-Only Palm Rejection",
                        color = StudioColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Only S-Pen / Stylus draws & edits joints; 2-finger touch still pans, zooms & rotates.",
                        color = StudioColors.TextMuted,
                        fontSize = 10.sp,
                    )
                }
                Switch(
                    checked = controller.stylusOnlyMode,
                    onCheckedChange = { controller.stylusOnlyMode = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = StudioColors.ColEraseBlue,
                    ),
                )
            }

            // S-Pen Side-Button Legend + Tab S6 Lite Air Command Tip
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(StudioColors.PanelElevated)
                    .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Passive Wacom EMR S-Pen Side-Button Controls",
                    color = StudioColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text("• 1 Tap = Toggle Eraser / Previous Brush", color = Color(0xFFCBD5E1), fontSize = 11.sp)
                Text("• 2 Fast Taps = Undo Last Stroke", color = Color(0xFFCBD5E1), fontSize = 11.sp)
                Text("• Long Press = Toggle AI Redline & Rig Overlay", color = Color(0xFFCBD5E1), fontSize = 11.sp)

                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(StudioColors.HamptonTerracotta.copy(alpha = 0.16f))
                        .border(1.dp, StudioColors.HamptonTerracotta.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                        .padding(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "Samsung Galaxy Tab S6 Lite Tip (Air Command)",
                            color = StudioColors.HamptonTerracotta,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Settings -> Advanced Features -> S Pen -> Air Command -> Turn off \"Open Air Command with pen button\" so hover button clicks trigger eraser & undo directly.",
                            color = StudioColors.TextPrimary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        )
                    }
                }
            }
        }
    }
}

private data class SliderSpec(
    val label: String,
    val value: Float,
    val range: ClosedFloatingPointRange<Float>,
    val suffix: String,
    val onValueChange: (Float) -> Unit,
)

@Composable
private fun SliderPairRow(left: SliderSpec, right: SliderSpec?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ParametricSliderItem(left, modifier = Modifier.weight(1f))
        if (right != null) {
            ParametricSliderItem(right, modifier = Modifier.weight(1f))
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun ParametricSliderItem(spec: SliderSpec, modifier: Modifier = Modifier) {
    val formatted = ((spec.value * 100f).roundToInt() / 100f).toString()
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(spec.label, color = StudioColors.TextMuted, fontSize = 11.sp)
            Text(
                text = "$formatted${spec.suffix}",
                color = StudioColors.TextPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Slider(
            value = spec.value.coerceIn(spec.range.start, spec.range.endInclusive),
            onValueChange = spec.onValueChange,
            valueRange = spec.range,
            modifier = Modifier.fillMaxWidth().height(24.dp),
            colors = SliderDefaults.colors(
                thumbColor = StudioColors.HamptonTerracotta,
                activeTrackColor = StudioColors.HamptonTerracotta,
            ),
        )
    }
}

@Composable
fun AppUpdateDialog(
    appUpdater: AppUpdater,
    onDismiss: () -> Unit,
) {
    val updateState by appUpdater.state.collectAsState()
    val scope = rememberCoroutineScope()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 430.dp, max = 560.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(StudioColors.PanelBg)
                .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "GitHub Self-Updater",
                        color = StudioColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Installed: v${appUpdater.currentVersionName} (build ${appUpdater.currentVersionCode}) · ${appUpdater.repoSlug}",
                        color = StudioColors.TextMuted,
                        fontSize = 11.sp,
                    )
                }
                StudioChipButton(
                    text = "Close",
                    accent = StudioColors.TextMuted,
                    selected = false,
                    onClick = onDismiss,
                )
            }

            HorizontalDivider(color = StudioColors.PanelBorder)

            when (val st = updateState) {
                is UpdateState.Idle -> {
                    Text(
                        text = "Tap below to fetch the latest signed APK from GitHub Releases without connecting to Android Studio.",
                        color = StudioColors.TextPrimary,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                    )
                }
                is UpdateState.Checking -> {
                    Text(
                        text = "Checking GitHub Releases for newer builds...",
                        color = StudioColors.ColEraseBlue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = StudioColors.ColEraseBlue,
                        trackColor = StudioColors.PanelElevated,
                    )
                }
                is UpdateState.UpToDate -> {
                    Text(
                        text = if (st.latest != null) {
                            "You are on the latest build (${st.latest.tagName})."
                        } else {
                            "No published GitHub Release APK found yet."
                        },
                        color = StudioColors.BalancedGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    st.latest?.let { latest ->
                        Text(
                            text = latest.releaseNotes,
                            color = StudioColors.TextMuted,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        )
                    }
                }
                is UpdateState.Available -> {
                    Text(
                        text = "New build ready: ${st.latest.tagName} (build ${st.latest.versionCode})",
                        color = StudioColors.BalancedGreen,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = st.latest.releaseNotes,
                        color = StudioColors.TextPrimary,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                }
                is UpdateState.Downloading -> {
                    val mbDone = ((st.downloadedBytes / (1024f * 1024f)) * 10f).roundToInt() / 10f
                    val mbTotal = ((st.totalBytes / (1024f * 1024f)) * 10f).roundToInt() / 10f
                    Text(
                        text = "Downloading ${st.latest.tagName}... ${(st.progress * 100).toInt()}% ($mbDone / $mbTotal MB)",
                        color = StudioColors.ColEraseBlue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    LinearProgressIndicator(
                        progress = { st.progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = StudioColors.BalancedGreen,
                        trackColor = StudioColors.PanelElevated,
                    )
                }
                is UpdateState.ReadyToInstall -> {
                    Text(
                        text = "Downloaded ${st.latest.tagName}! Confirm the Android installer prompt to apply the update.",
                        color = StudioColors.BalancedGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                is UpdateState.NeedsInstallPermission -> {
                    Text(
                        text = "First-time setup: allow \"Install unknown apps\" for Invention Studio so it can install downloaded GitHub APKs automatically.",
                        color = StudioColors.WarningAmber,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                    )
                }
                is UpdateState.Error -> {
                    Text(
                        text = st.message,
                        color = StudioColors.HamptonRed,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StudioChipButton(
                    text = "Check Now",
                    accent = StudioColors.ColEraseBlue,
                    selected = false,
                    onClick = { scope.launch { appUpdater.checkForUpdates(silent = false) } },
                )

                val latestRelease = when (val st = updateState) {
                    is UpdateState.Available -> st.latest
                    is UpdateState.UpToDate -> st.latest
                    is UpdateState.ReadyToInstall -> st.latest
                    is UpdateState.NeedsInstallPermission -> st.latest
                    else -> null
                }

                if (updateState is UpdateState.NeedsInstallPermission) {
                    StudioChipButton(
                        text = "Open Install Permission",
                        accent = StudioColors.WarningAmber,
                        selected = true,
                        onClick = { appUpdater.openUnknownSourcesSettings() },
                    )
                } else if (latestRelease != null && appUpdater.supportsAutoInstall && updateState !is UpdateState.Downloading) {
                    StudioChipButton(
                        text = if (updateState is UpdateState.Available) "Download & Install" else "Re-download Latest",
                        accent = StudioColors.BalancedGreen,
                        selected = true,
                        onClick = { scope.launch { appUpdater.downloadAndInstall(latestRelease) } },
                    )
                }
            }
        }
    }
}

@Composable
fun ConfirmFolderCameraDialog(
    pending: PendingFolderCameraChange,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 380.dp, max = 500.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(StudioColors.PanelBg)
                .border(1.dp, StudioColors.WarningAmber, RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Change Saved Camera for \"${pending.folderName}\"?",
                color = StudioColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Are you sure you want to overwrite the saved camera coordinates stored on this folder?",
                color = StudioColors.TextMuted,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(StudioColors.PanelElevated)
                    .border(1.dp, StudioColors.PanelBorder, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val cur = pending.currentCamera
                val next = pending.proposedCamera
                Text(
                    text = "Current: Yaw ${cur.yawDeg.toInt()}° · Pitch ${cur.pitchDeg.toInt()}° · Dist ${((cur.distance * 10f).roundToInt() / 10f)} · Pos (${((cur.targetX * 10f).roundToInt() / 10f)}, ${((cur.targetY * 10f).roundToInt() / 10f)})",
                    color = StudioColors.TextMuted,
                    fontSize = 11.sp,
                )
                Text(
                    text = "New:     Yaw ${next.yawDeg.toInt()}° · Pitch ${next.pitchDeg.toInt()}° · Dist ${((next.distance * 10f).roundToInt() / 10f)} · Pos (${((next.targetX * 10f).roundToInt() / 10f)}, ${((next.targetY * 10f).roundToInt() / 10f)})",
                    color = StudioColors.BalancedGreen,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StudioChipButton(
                    text = "Cancel",
                    accent = StudioColors.TextMuted,
                    selected = false,
                    onClick = onDismiss,
                )
                Spacer(Modifier.width(8.dp))
                StudioChipButton(
                    text = "Yes, Update Camera",
                    accent = StudioColors.BalancedGreen,
                    selected = true,
                    onClick = onConfirm,
                )
            }
        }
    }
}

@Composable
private fun studioTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = StudioColors.TextPrimary,
    unfocusedTextColor = StudioColors.TextPrimary,
    focusedBorderColor = StudioColors.ColEraseBlue,
    unfocusedBorderColor = StudioColors.PanelBorder,
    focusedLabelColor = StudioColors.ColEraseBlue,
    unfocusedLabelColor = StudioColors.TextMuted,
    cursorColor = StudioColors.ColEraseBlue,
)
