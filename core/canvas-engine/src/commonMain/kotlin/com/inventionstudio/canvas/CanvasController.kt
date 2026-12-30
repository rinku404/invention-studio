package com.inventionstudio.canvas

import com.inventionstudio.geometry.HamptonRole
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.min

data class CanvasState(
    val layers: List<DrawingLayer>,
    val activeLayerId: String,
    val activeBrush: BrushPreset,
    val activeColorArgb: Long,
    val isEraserActive: Boolean = false,
    val previousNonEraserBrush: BrushPreset = BrushPreset.COL_ERASE_BLUE,
    val showAiOverlay: Boolean = false,
    val autoDimUnderdrawing: Boolean = true,
    val surfacePlan: ThreeSurfacePoolPlan = ThreeSurfacePoolPlan.fromLayers(layers, activeLayerId),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
)

data class IndexedStroke(
    val index: Int,
    val stroke: VectorStroke,
)

sealed interface CanvasCommand {
    data class AddStroke(
        val layerId: String,
        val stroke: VectorStroke,
    ) : CanvasCommand

    data class EraseStrokes(
        val layerId: String,
        val removedStrokes: List<IndexedStroke>,
    ) : CanvasCommand

    data class ToggleLayerVisibility(
        val layerId: String,
        val previousVisible: Boolean,
        val newVisible: Boolean,
    ) : CanvasCommand

    data class SetLayerOpacity(
        val layerId: String,
        val previousOpacity: Float,
        val newOpacity: Float,
    ) : CanvasCommand

    data class ToggleSendToAi(
        val layerId: String,
        val previousSendToAi: Boolean,
        val newSendToAi: Boolean,
    ) : CanvasCommand

    data class ClearLayer(
        val layerId: String,
        val previousStrokes: List<VectorStroke>,
    ) : CanvasCommand

    data class ReplaceLayerStrokes(
        val layerId: String,
        val previousStrokes: List<VectorStroke>,
        val newStrokes: List<VectorStroke>,
    ) : CanvasCommand

    data class AddLayer(
        val layer: DrawingLayer,
        val index: Int,
    ) : CanvasCommand

    data class DeleteLayer(
        val layer: DrawingLayer,
        val index: Int,
        val previousActiveLayerId: String,
    ) : CanvasCommand
}

/**
 * Command-diff canvas controller managing immutable [CanvasState], undo/redo history (zero bitmap snapshots),
 * vector erasing, Hampton role brush auto-switching, selective AI layer export, and 3-surface partition state.
 */
class CanvasController(
    initialLayers: List<DrawingLayer> = LayerTemplates.fullFigureHamptonStack(),
    initialActiveLayerId: String? = null,
    autoDimUnderdrawing: Boolean = true,
    private val maxUndoDepth: Int = 100,
) {
    private val undoStack = ArrayDeque<CanvasCommand>()
    private val redoStack = ArrayDeque<CanvasCommand>()
    private val preAutoDimOpacities = mutableMapOf<String, Float>()

    private val _stateFlow: MutableStateFlow<CanvasState>
    val stateFlow: StateFlow<CanvasState>
        get() = _stateFlow.asStateFlow()

    val state: CanvasState
        get() = _stateFlow.value

    init {
        require(initialLayers.isNotEmpty()) { "CanvasController requires at least one layer." }
        val resolvedActiveLayer = initialActiveLayerId
            ?.let { id -> initialLayers.firstOrNull { it.id == id } }
            ?: initialLayers.firstOrNull { it.kind == LayerKind.HAND_DRAWN && !it.locked }
            ?: initialLayers.first()
        val initialBrush = defaultBrushForRole(resolvedActiveLayer.role)
        _stateFlow = MutableStateFlow(
            CanvasState(
                layers = initialLayers,
                activeLayerId = resolvedActiveLayer.id,
                activeBrush = initialBrush,
                activeColorArgb = initialBrush.colorArgb,
                isEraserActive = false,
                previousNonEraserBrush = initialBrush,
                autoDimUnderdrawing = autoDimUnderdrawing,
                surfacePlan = ThreeSurfacePoolPlan.fromLayers(initialLayers, resolvedActiveLayer.id),
            ),
        )
    }

    fun activeLayer(): DrawingLayer? =
        state.layers.firstOrNull { it.id == state.activeLayerId }

    fun addStroke(stroke: VectorStroke): Boolean {
        val target = state.layers.firstOrNull { it.id == stroke.layerId } ?: return false
        if (target.locked) return false
        executeCommand(CanvasCommand.AddStroke(layerId = stroke.layerId, stroke = stroke))
        return true
    }

    fun eraseNearPoint(x: Float, y: Float, radiusPx: Float): Boolean {
        val layer = activeLayer() ?: return false
        if (layer.locked || layer.strokes.isEmpty()) return false
        val r = radiusPx.coerceAtLeast(0f)
        val radiusSq = r * r

        val matched = ArrayList<IndexedStroke>()
        layer.strokes.forEachIndexed { index, stroke ->
            if (stroke.minDistanceSqToPoint(x, y) <= radiusSq) {
                matched.add(IndexedStroke(index = index, stroke = stroke))
            }
        }
        if (matched.isEmpty()) return false

        executeCommand(CanvasCommand.EraseStrokes(layerId = layer.id, removedStrokes = matched))
        return true
    }

    fun toggleLayerVisibility(layerId: String): Boolean {
        val layer = state.layers.firstOrNull { it.id == layerId } ?: return false
        executeCommand(
            CanvasCommand.ToggleLayerVisibility(
                layerId = layerId,
                previousVisible = layer.visible,
                newVisible = !layer.visible,
            ),
        )
        return true
    }

    fun setLayerOpacity(layerId: String, opacity: Float): Boolean {
        val layer = state.layers.firstOrNull { it.id == layerId } ?: return false
        val clamped = opacity.coerceIn(0f, 1f)
        preAutoDimOpacities.remove(layerId)
        if (clamped == layer.opacity) return false
        executeCommand(
            CanvasCommand.SetLayerOpacity(
                layerId = layerId,
                previousOpacity = layer.opacity,
                newOpacity = clamped,
            ),
        )
        return true
    }

    fun toggleSendToAi(layerId: String): Boolean {
        val layer = state.layers.firstOrNull { it.id == layerId } ?: return false
        executeCommand(
            CanvasCommand.ToggleSendToAi(
                layerId = layerId,
                previousSendToAi = layer.sendToAi,
                newSendToAi = !layer.sendToAi,
            ),
        )
        return true
    }

    fun clearLayer(layerId: String = state.activeLayerId): Boolean {
        val layer = state.layers.firstOrNull { it.id == layerId } ?: return false
        if (layer.locked || layer.strokes.isEmpty()) return false
        executeCommand(CanvasCommand.ClearLayer(layerId = layerId, previousStrokes = layer.strokes))
        return true
    }

    fun replaceLayerStrokes(layerId: String = state.activeLayerId, newStrokes: List<VectorStroke>): Boolean {
        val layer = state.layers.firstOrNull { it.id == layerId } ?: return false
        if (layer.locked) return false
        executeCommand(
            CanvasCommand.ReplaceLayerStrokes(
                layerId = layerId,
                previousStrokes = layer.strokes,
                newStrokes = newStrokes,
            ),
        )
        return true
    }

    fun addLayer(layer: DrawingLayer, index: Int = state.layers.size): Boolean {
        if (state.layers.any { it.id == layer.id }) return false
        val clampedIndex = index.coerceIn(0, state.layers.size)
        executeCommand(CanvasCommand.AddLayer(layer = layer, index = clampedIndex))
        return true
    }

    fun deleteLayer(layerId: String): Boolean {
        if (state.layers.size <= 1) return false
        val index = state.layers.indexOfFirst { it.id == layerId }
        if (index < 0) return false
        val layer = state.layers[index]
        preAutoDimOpacities.remove(layerId)
        executeCommand(
            CanvasCommand.DeleteLayer(
                layer = layer,
                index = index,
                previousActiveLayerId = state.activeLayerId,
            ),
        )
        return true
    }

    fun selectActiveLayer(layerId: String): Boolean {
        val current = state
        val targetIndex = current.layers.indexOfFirst { it.id == layerId }
        if (targetIndex < 0) return false
        val targetLayer = current.layers[targetIndex]

        val updatedLayers = if (current.autoDimUnderdrawing) {
            current.layers.mapIndexed { idx, layer ->
                when {
                    idx < targetIndex && layer.kind == LayerKind.HAND_DRAWN -> {
                        if (layer.opacity > AUTO_DIM_OPACITY) {
                            preAutoDimOpacities.putIfAbsent(layer.id, layer.opacity)
                            layer.copy(opacity = min(layer.opacity, AUTO_DIM_OPACITY))
                        } else {
                            layer
                        }
                    }
                    layer.id == layerId -> {
                        val restoredOpacity = preAutoDimOpacities.remove(layer.id)
                        if (restoredOpacity != null) {
                            layer.copy(opacity = restoredOpacity)
                        } else {
                            layer
                        }
                    }
                    else -> layer
                }
            }
        } else {
            current.layers
        }

        val roleBrush = defaultBrushForRole(targetLayer.role)
        _stateFlow.value = current.copy(
            layers = updatedLayers,
            activeLayerId = layerId,
            activeBrush = roleBrush,
            activeColorArgb = roleBrush.colorArgb,
            isEraserActive = false,
            previousNonEraserBrush = roleBrush,
            surfacePlan = current.surfacePlan.withRecomputedPartition(
                layers = updatedLayers,
                activeLayerId = layerId,
                bumpUnderdrawing = true,
                bumpActive = true,
                bumpOverdrawing = true,
            ),
        )
        return true
    }

    fun selectBrush(brush: BrushPreset) {
        val current = state
        if (brush == BrushPreset.ERASER) {
            _stateFlow.value = current.copy(
                activeBrush = BrushPreset.ERASER,
                isEraserActive = true,
            )
        } else {
            _stateFlow.value = current.copy(
                activeBrush = brush,
                activeColorArgb = brush.colorArgb,
                isEraserActive = false,
                previousNonEraserBrush = brush,
            )
        }
    }

    fun toggleEraser() {
        val current = state
        if (current.isEraserActive) {
            val restored = current.previousNonEraserBrush
            _stateFlow.value = current.copy(
                activeBrush = restored,
                activeColorArgb = restored.colorArgb,
                isEraserActive = false,
            )
        } else {
            val savedBrush = if (current.activeBrush == BrushPreset.ERASER) {
                current.previousNonEraserBrush
            } else {
                current.activeBrush
            }
            _stateFlow.value = current.copy(
                activeBrush = BrushPreset.ERASER,
                isEraserActive = true,
                previousNonEraserBrush = savedBrush,
            )
        }
    }

    fun toggleAiOverlay() {
        val current = state
        _stateFlow.value = current.copy(showAiOverlay = !current.showAiOverlay)
    }

    fun setAutoDimUnderdrawing(enabled: Boolean) {
        val current = state
        _stateFlow.value = current.copy(autoDimUnderdrawing = enabled)
    }

    fun undo(): Boolean {
        if (undoStack.isEmpty()) return false
        val command = undoStack.removeLast()
        redoStack.addLast(command)
        _stateFlow.value = applyUndo(state, command).copy(
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
        )
        return true
    }

    fun redo(): Boolean {
        if (redoStack.isEmpty()) return false
        val command = redoStack.removeLast()
        undoStack.addLast(command)
        _stateFlow.value = applyForward(state, command).copy(
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
        )
        return true
    }

    /**
     * Returns the active target layer plus any visible context layers marked [DrawingLayer.sendToAi]
     * in stack order for selective AI submission.
     */
    fun getSelectedAiLayers(): List<DrawingLayer> {
        val current = state
        return current.layers.filter { layer ->
            layer.id == current.activeLayerId || (layer.sendToAi && layer.visible)
        }
    }

    private fun executeCommand(command: CanvasCommand) {
        if (undoStack.size >= maxUndoDepth) {
            undoStack.removeFirst()
        }
        undoStack.addLast(command)
        redoStack.clear()
        _stateFlow.value = applyForward(state, command).copy(
            canUndo = undoStack.isNotEmpty(),
            canRedo = false,
        )
    }

    private fun applyForward(current: CanvasState, command: CanvasCommand): CanvasState {
        return when (command) {
            is CanvasCommand.AddStroke -> {
                val updatedLayers = current.layers.map { layer ->
                    if (layer.id == command.layerId) {
                        layer.copy(strokes = layer.strokes + command.stroke)
                    } else {
                        layer
                    }
                }
                current.copy(
                    layers = updatedLayers,
                    surfacePlan = current.surfacePlan.invalidatedForLayer(
                        changedLayerId = command.layerId,
                        layers = updatedLayers,
                        activeLayerId = current.activeLayerId,
                    ),
                )
            }

            is CanvasCommand.EraseStrokes -> {
                val removedIndices = command.removedStrokes.mapTo(HashSet()) { it.index }
                val updatedLayers = current.layers.map { layer ->
                    if (layer.id == command.layerId) {
                        val remaining = layer.strokes.filterIndexed { idx, _ -> idx !in removedIndices }
                        layer.copy(strokes = remaining)
                    } else {
                        layer
                    }
                }
                current.copy(
                    layers = updatedLayers,
                    surfacePlan = current.surfacePlan.invalidatedForLayer(
                        changedLayerId = command.layerId,
                        layers = updatedLayers,
                        activeLayerId = current.activeLayerId,
                    ),
                )
            }

            is CanvasCommand.ToggleLayerVisibility -> {
                val updatedLayers = current.layers.map { layer ->
                    if (layer.id == command.layerId) layer.copy(visible = command.newVisible) else layer
                }
                current.copy(
                    layers = updatedLayers,
                    surfacePlan = current.surfacePlan.invalidatedForLayer(
                        changedLayerId = command.layerId,
                        layers = updatedLayers,
                        activeLayerId = current.activeLayerId,
                    ),
                )
            }

            is CanvasCommand.SetLayerOpacity -> {
                val updatedLayers = current.layers.map { layer ->
                    if (layer.id == command.layerId) layer.copy(opacity = command.newOpacity) else layer
                }
                current.copy(
                    layers = updatedLayers,
                    surfacePlan = current.surfacePlan.invalidatedForLayer(
                        changedLayerId = command.layerId,
                        layers = updatedLayers,
                        activeLayerId = current.activeLayerId,
                    ),
                )
            }

            is CanvasCommand.ToggleSendToAi -> {
                val updatedLayers = current.layers.map { layer ->
                    if (layer.id == command.layerId) layer.copy(sendToAi = command.newSendToAi) else layer
                }
                current.copy(layers = updatedLayers)
            }

            is CanvasCommand.ClearLayer -> {
                val updatedLayers = current.layers.map { layer ->
                    if (layer.id == command.layerId) layer.copy(strokes = emptyList()) else layer
                }
                current.copy(
                    layers = updatedLayers,
                    surfacePlan = current.surfacePlan.invalidatedForLayer(
                        changedLayerId = command.layerId,
                        layers = updatedLayers,
                        activeLayerId = current.activeLayerId,
                    ),
                )
            }

            is CanvasCommand.ReplaceLayerStrokes -> {
                val updatedLayers = current.layers.map { layer ->
                    if (layer.id == command.layerId) layer.copy(strokes = command.newStrokes) else layer
                }
                current.copy(
                    layers = updatedLayers,
                    surfacePlan = current.surfacePlan.invalidatedForLayer(
                        changedLayerId = command.layerId,
                        layers = updatedLayers,
                        activeLayerId = current.activeLayerId,
                    ),
                )
            }

            is CanvasCommand.AddLayer -> {
                val mutable = current.layers.toMutableList()
                val idx = command.index.coerceIn(0, mutable.size)
                mutable.add(idx, command.layer)
                val updatedLayers = mutable.toList()
                current.copy(
                    layers = updatedLayers,
                    surfacePlan = current.surfacePlan.invalidatedForLayer(
                        changedLayerId = command.layer.id,
                        layers = updatedLayers,
                        activeLayerId = current.activeLayerId,
                    ),
                )
            }

            is CanvasCommand.DeleteLayer -> {
                val updatedLayers = current.layers.filterNot { it.id == command.layer.id }
                val nextActiveId = if (current.activeLayerId == command.layer.id) {
                    val fallbackIndex = command.index.coerceIn(0, updatedLayers.lastIndex)
                    updatedLayers[fallbackIndex].id
                } else {
                    current.activeLayerId
                }
                current.copy(
                    layers = updatedLayers,
                    activeLayerId = nextActiveId,
                    surfacePlan = current.surfacePlan.withRecomputedPartition(
                        layers = updatedLayers,
                        activeLayerId = nextActiveId,
                        bumpUnderdrawing = true,
                        bumpActive = true,
                        bumpOverdrawing = true,
                    ),
                )
            }
        }
    }

    private fun applyUndo(current: CanvasState, command: CanvasCommand): CanvasState {
        return when (command) {
            is CanvasCommand.AddStroke -> {
                val updatedLayers = current.layers.map { layer ->
                    if (layer.id == command.layerId && layer.strokes.isNotEmpty()) {
                        val dropIndex = layer.strokes.indexOfLast { it.id == command.stroke.id }
                        val nextStrokes = if (dropIndex >= 0) {
                            layer.strokes.toMutableList().apply { removeAt(dropIndex) }
                        } else {
                            layer.strokes.dropLast(1)
                        }
                        layer.copy(strokes = nextStrokes)
                    } else {
                        layer
                    }
                }
                current.copy(
                    layers = updatedLayers,
                    surfacePlan = current.surfacePlan.invalidatedForLayer(
                        changedLayerId = command.layerId,
                        layers = updatedLayers,
                        activeLayerId = current.activeLayerId,
                    ),
                )
            }

            is CanvasCommand.EraseStrokes -> {
                val sorted = command.removedStrokes.sortedBy { it.index }
                val updatedLayers = current.layers.map { layer ->
                    if (layer.id == command.layerId) {
                        val restored = layer.strokes.toMutableList()
                        for (item in sorted) {
                            val insertIdx = item.index.coerceIn(0, restored.size)
                            restored.add(insertIdx, item.stroke)
                        }
                        layer.copy(strokes = restored)
                    } else {
                        layer
                    }
                }
                current.copy(
                    layers = updatedLayers,
                    surfacePlan = current.surfacePlan.invalidatedForLayer(
                        changedLayerId = command.layerId,
                        layers = updatedLayers,
                        activeLayerId = current.activeLayerId,
                    ),
                )
            }

            is CanvasCommand.ToggleLayerVisibility -> {
                val updatedLayers = current.layers.map { layer ->
                    if (layer.id == command.layerId) layer.copy(visible = command.previousVisible) else layer
                }
                current.copy(
                    layers = updatedLayers,
                    surfacePlan = current.surfacePlan.invalidatedForLayer(
                        changedLayerId = command.layerId,
                        layers = updatedLayers,
                        activeLayerId = current.activeLayerId,
                    ),
                )
            }

            is CanvasCommand.SetLayerOpacity -> {
                val updatedLayers = current.layers.map { layer ->
                    if (layer.id == command.layerId) layer.copy(opacity = command.previousOpacity) else layer
                }
                current.copy(
                    layers = updatedLayers,
                    surfacePlan = current.surfacePlan.invalidatedForLayer(
                        changedLayerId = command.layerId,
                        layers = updatedLayers,
                        activeLayerId = current.activeLayerId,
                    ),
                )
            }

            is CanvasCommand.ToggleSendToAi -> {
                val updatedLayers = current.layers.map { layer ->
                    if (layer.id == command.layerId) layer.copy(sendToAi = command.previousSendToAi) else layer
                }
                current.copy(layers = updatedLayers)
            }

            is CanvasCommand.ClearLayer -> {
                val updatedLayers = current.layers.map { layer ->
                    if (layer.id == command.layerId) layer.copy(strokes = command.previousStrokes) else layer
                }
                current.copy(
                    layers = updatedLayers,
                    surfacePlan = current.surfacePlan.invalidatedForLayer(
                        changedLayerId = command.layerId,
                        layers = updatedLayers,
                        activeLayerId = current.activeLayerId,
                    ),
                )
            }

            is CanvasCommand.ReplaceLayerStrokes -> {
                val updatedLayers = current.layers.map { layer ->
                    if (layer.id == command.layerId) layer.copy(strokes = command.previousStrokes) else layer
                }
                current.copy(
                    layers = updatedLayers,
                    surfacePlan = current.surfacePlan.invalidatedForLayer(
                        changedLayerId = command.layerId,
                        layers = updatedLayers,
                        activeLayerId = current.activeLayerId,
                    ),
                )
            }

            is CanvasCommand.AddLayer -> {
                val updatedLayers = current.layers.filterNot { it.id == command.layer.id }
                val nextActiveId = if (current.activeLayerId == command.layer.id && updatedLayers.isNotEmpty()) {
                    updatedLayers.first().id
                } else {
                    current.activeLayerId
                }
                current.copy(
                    layers = updatedLayers,
                    activeLayerId = nextActiveId,
                    surfacePlan = current.surfacePlan.withRecomputedPartition(
                        layers = updatedLayers,
                        activeLayerId = nextActiveId,
                        bumpUnderdrawing = true,
                        bumpActive = true,
                        bumpOverdrawing = true,
                    ),
                )
            }

            is CanvasCommand.DeleteLayer -> {
                val mutable = current.layers.toMutableList()
                val idx = command.index.coerceIn(0, mutable.size)
                mutable.add(idx, command.layer)
                val updatedLayers = mutable.toList()
                current.copy(
                    layers = updatedLayers,
                    activeLayerId = command.previousActiveLayerId,
                    surfacePlan = current.surfacePlan.withRecomputedPartition(
                        layers = updatedLayers,
                        activeLayerId = command.previousActiveLayerId,
                        bumpUnderdrawing = true,
                        bumpActive = true,
                        bumpOverdrawing = true,
                    ),
                )
            }
        }
    }

    companion object {
        const val AUTO_DIM_OPACITY: Float = 0.35f

        fun defaultBrushForRole(role: HamptonRole): BrushPreset = when (role) {
            HamptonRole.GESTURE, HamptonRole.CUSTOM -> BrushPreset.COL_ERASE_BLUE
            HamptonRole.LANDMARKS, HamptonRole.ANATOMY_GESTURE -> BrushPreset.COL_ERASE_RED
            HamptonRole.SIMPLE_FORMS -> BrushPreset.VIOLET_FORM
            HamptonRole.ANATOMY_SHAPE, HamptonRole.ANATOMY_VOLUME -> BrushPreset.TERRACOTTA_ANATOMY
            HamptonRole.ORGANIC_CONTOUR, HamptonRole.DRAPERY, HamptonRole.LIGHT_SHADOW -> BrushPreset.GRAPHITE_HS
        }
    }
}
