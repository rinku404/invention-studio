package com.inventionstudio.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.inventionstudio.ai.ApiKeyProvider
import com.inventionstudio.canvas.SPenButtonAction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

private val InventionDarkColors = darkColorScheme(
    primary = StudioColors.ColEraseBlue,
    secondary = StudioColors.HamptonViolet,
    tertiary = StudioColors.HamptonTerracotta,
    background = StudioColors.StudioBg,
    surface = StudioColors.PanelBg,
    surfaceVariant = StudioColors.PanelElevated,
    onPrimary = StudioColors.TextPrimary,
    onSecondary = StudioColors.TextPrimary,
    onBackground = StudioColors.TextPrimary,
    onSurface = StudioColors.TextPrimary,
    outline = StudioColors.PanelBorder,
)

@Composable
fun InventionStudioApp(
    storageRootPath: String,
    apiKeyProvider: ApiKeyProvider,
    defaultStylusOnly: Boolean,
    externalSPenActions: Flow<SPenButtonAction> = emptyFlow(),
    appUpdater: AppUpdater = remember { NoOpAppUpdater() },
) {
    val scope = rememberCoroutineScope()
    val controller = remember(storageRootPath, apiKeyProvider, defaultStylusOnly) {
        StudioController(
            storageRootPath = storageRootPath,
            apiKeyProvider = apiKeyProvider,
            scope = scope,
            defaultStylusOnly = defaultStylusOnly,
        )
    }

    var showAssetsDialog by remember { mutableStateOf(false) }
    var editingCharLayerId by remember { mutableStateOf<String?>(null) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(appUpdater) {
        appUpdater.checkForUpdates(silent = true)
    }

    LaunchedEffect(externalSPenActions, controller) {
        externalSPenActions.collect { action ->
            controller.handleSPenAction(action)
        }
    }

    MaterialTheme(colorScheme = InventionDarkColors) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = StudioColors.StudioBg,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                StudioCanvasViewport(
                    controller = controller,
                    modifier = Modifier.fillMaxSize(),
                )

                StudioHudOverlay(
                    controller = controller,
                    appUpdater = appUpdater,
                    onOpenAssets = { showAssetsDialog = true },
                    onOpenCharacterEditor = { charLayerId -> editingCharLayerId = charLayerId },
                    onOpenSettings = { showSettingsDialog = true },
                    onOpenUpdates = { showUpdateDialog = true },
                    modifier = Modifier.fillMaxSize(),
                )

                if (showAssetsDialog) {
                    AssetsBrowserDialog(
                        controller = controller,
                        onDismiss = { showAssetsDialog = false },
                    )
                }

                editingCharLayerId?.let { targetCharId ->
                    CharacterEditorDialog(
                        controller = controller,
                        charLayerId = targetCharId,
                        onDismiss = { editingCharLayerId = null },
                    )
                }

                if (showSettingsDialog) {
                    SettingsDialog(
                        controller = controller,
                        onDismiss = { showSettingsDialog = false },
                    )
                }

                if (showUpdateDialog) {
                    AppUpdateDialog(
                        appUpdater = appUpdater,
                        onDismiss = { showUpdateDialog = false },
                    )
                }
            }
        }
    }
}
