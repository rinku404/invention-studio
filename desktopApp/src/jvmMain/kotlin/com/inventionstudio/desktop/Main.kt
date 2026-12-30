package com.inventionstudio.desktop

import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.inventionstudio.ai.ApiKeyProvider
import com.inventionstudio.canvas.SPenButtonAction
import com.inventionstudio.compose.InventionStudioApp
import kotlinx.coroutines.flow.MutableSharedFlow
import java.io.File

private class DesktopApiKeyProvider(storageDir: File) : ApiKeyProvider {
    private val keyFile = File(storageDir, ".gemini_api_key")
    private val modelFile = File(storageDir, ".gemini_model_id")
    private var cached: String? = null
    private var loaded = false

    override fun getSelectedModelId(): String? =
        if (modelFile.exists() && modelFile.isFile) {
            runCatching { modelFile.readText(Charsets.UTF_8).trim().takeIf { it.isNotEmpty() } }.getOrNull()
        } else {
            null
        }

    override fun setSelectedModelId(modelId: String) {
        val trimmed = modelId.trim().takeIf { it.isNotEmpty() }
        runCatching {
            if (!modelFile.parentFile.exists()) modelFile.parentFile.mkdirs()
            if (trimmed == null) {
                if (modelFile.exists()) modelFile.delete()
            } else {
                modelFile.writeText(trimmed, Charsets.UTF_8)
            }
        }
    }

    override fun getApiKey(): String? {
        if (loaded) return cached
        cached = if (keyFile.exists() && keyFile.isFile) {
            runCatching { keyFile.readText(Charsets.UTF_8).trim().takeIf { it.isNotEmpty() } }.getOrNull()
        } else {
            null
        }
        loaded = true
        return cached
    }

    override fun setApiKey(key: String) {
        val trimmed = key.trim().takeIf { it.isNotEmpty() }
        cached = trimmed
        loaded = true
        runCatching {
            if (!keyFile.parentFile.exists()) {
                keyFile.parentFile.mkdirs()
            }
            if (trimmed == null) {
                if (keyFile.exists()) keyFile.delete()
            } else {
                keyFile.writeText(trimmed, Charsets.UTF_8)
            }
        }
    }
}

fun main() = application {
    val storageDir = remember {
        File(System.getProperty("user.home"), ".invention-studio").apply {
            if (!exists()) mkdirs()
        }
    }
    val apiKeyProvider = remember(storageDir) { DesktopApiKeyProvider(storageDir) }
    val sPenActions = remember { MutableSharedFlow<SPenButtonAction>(extraBufferCapacity = 16) }

    Window(
        onCloseRequest = ::exitApplication,
        title = "Invention Studio — Hampton KMP",
        state = rememberWindowState(width = 1280.dp, height = 800.dp),
        onKeyEvent = { event ->
            if (event.type == KeyEventType.KeyDown) {
                when {
                    event.key == Key.E && !event.isCtrlPressed && !event.isMetaPressed -> {
                        sPenActions.tryEmit(SPenButtonAction.TOGGLE_ERASER)
                        true
                    }

                    event.key == Key.Z && (event.isCtrlPressed || event.isMetaPressed) -> {
                        sPenActions.tryEmit(SPenButtonAction.UNDO)
                        true
                    }

                    event.key == Key.Tab -> {
                        sPenActions.tryEmit(SPenButtonAction.TOGGLE_AI_OVERLAY)
                        true
                    }

                    else -> false
                }
            } else {
                false
            }
        },
    ) {
        InventionStudioApp(
            storageRootPath = storageDir.absolutePath,
            apiKeyProvider = apiKeyProvider,
            defaultStylusOnly = false,
            externalSPenActions = sPenActions,
        )
    }
}
