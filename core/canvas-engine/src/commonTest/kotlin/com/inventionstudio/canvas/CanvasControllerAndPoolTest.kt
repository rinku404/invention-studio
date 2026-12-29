package com.inventionstudio.canvas

import com.inventionstudio.geometry.HamptonRole
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanvasControllerAndPoolTest {

    private fun makeStroke(
        id: String,
        layerId: String = "gesture",
        x0: Float = 0f,
        y0: Float = 0f,
        x1: Float = 100f,
        y1: Float = 0f,
        brush: BrushPreset = BrushPreset.COL_ERASE_BLUE,
    ): VectorStroke = VectorStroke(
        id = id,
        layerId = layerId,
        brush = brush,
        xs = floatArrayOf(x0, (x0 + x1) * 0.5f, x1),
        ys = floatArrayOf(y0, (y0 + y1) * 0.5f, y1),
        pressures = floatArrayOf(0.3f, 0.7f, 0.5f),
        tilts = floatArrayOf(0.1f, 0.1f, 0.1f),
        timestampsMs = longArrayOf(10L, 20L, 30L),
    )

    @Test
    fun undoAndRedoRestoreStrokesAndLayerCommands() {
        val controller = CanvasController()
        assertEquals("gesture", controller.state.activeLayerId)
        assertEquals(BrushPreset.COL_ERASE_BLUE, controller.state.activeBrush)

        val s1 = makeStroke("s1", "gesture", 0f, 0f, 100f, 0f)
        val s2 = makeStroke("s2", "gesture", 0f, 50f, 100f, 50f)
        assertTrue(controller.addStroke(s1))
        assertTrue(controller.addStroke(s2))
        assertEquals(2, controller.activeLayer()!!.strokes.size)
        assertTrue(controller.state.canUndo)

        // Erase only s1 near (50, 4) with radius 10
        assertTrue(controller.eraseNearPoint(50f, 4f, 10f))
        assertEquals(listOf("s2"), controller.activeLayer()!!.strokes.map { it.id })

        // Undo erase restores s1 at exact original index 0
        assertTrue(controller.undo())
        assertEquals(listOf("s1", "s2"), controller.activeLayer()!!.strokes.map { it.id })
        assertTrue(controller.state.canRedo)

        // Redo erase removes s1 again
        assertTrue(controller.redo())
        assertEquals(listOf("s2"), controller.activeLayer()!!.strokes.map { it.id })

        // Undo erase, undo add s2, undo add s1
        assertTrue(controller.undo())
        assertTrue(controller.undo())
        assertTrue(controller.undo())
        assertTrue(controller.activeLayer()!!.strokes.isEmpty())
        assertFalse(controller.state.canUndo)
    }

    @Test
    fun selectActiveLayerAutoDimsUnderdrawingAndSwitchesBrush() {
        val controller = CanvasController()
        assertEquals(0.85f, controller.activeLayer()!!.opacity)

        assertTrue(controller.selectActiveLayer("anatomy_shape"))
        assertEquals("anatomy_shape", controller.state.activeLayerId)
        assertEquals(BrushPreset.TERRACOTTA_ANATOMY, controller.state.activeBrush)

        // Earlier hand-drawn layers should be dimmed to <= 0.35f
        val gestureLayer = controller.state.layers.first { it.id == "gesture" }
        assertEquals(CanvasController.AUTO_DIM_OPACITY, gestureLayer.opacity)

        // Selecting back restores pre-dim opacity and switches back to blue Col-Erase
        assertTrue(controller.selectActiveLayer("gesture"))
        assertEquals(BrushPreset.COL_ERASE_BLUE, controller.state.activeBrush)
        assertEquals(0.85f, controller.activeLayer()!!.opacity)
    }

    @Test
    fun selectiveAiLayerSubmissionIncludesActiveAndCheckedVisibleLayers() {
        val controller = CanvasController()
        controller.selectActiveLayer("simple_forms")
        // Turn off sendToAi on gesture and drapery, keep simple_forms (active) and landmarks (checked)
        controller.toggleSendToAi("gesture")
        controller.toggleSendToAi("drapery")
        controller.toggleSendToAi("anatomy_shape")
        controller.toggleSendToAi("anatomy_volume")
        controller.toggleSendToAi("organic_contour")
        controller.toggleSendToAi("light_shadow")

        val selectedIds = controller.getSelectedAiLayers().map { it.id }
        assertEquals(listOf("landmarks", "simple_forms"), selectedIds)

        // Even if active layer's sendToAi is toggled off, active layer remains included as target
        controller.toggleSendToAi("simple_forms")
        assertEquals(listOf("landmarks", "simple_forms"), controller.getSelectedAiLayers().map { it.id })
    }

    @Test
    fun threeSurfacePoolPlanPartitionsLayersAndRespects35MbVramCap() {
        val controller = CanvasController(
            initialLayers = LayerTemplates.fullFigureHamptonStack(),
            initialActiveLayerId = "simple_forms",
        )
        val plan = controller.state.surfacePlan

        // 2000 * 1400 * 4 * 3 = 33_600_000 bytes (<= 35 MB)
        assertEquals(2000, plan.canvasWidth)
        assertEquals(1400, plan.canvasHeight)
        assertEquals(33_600_000L, plan.estimatedVramBytes)
        assertTrue(plan.estimatedVramBytes <= 35L * 1024L * 1024L)
        assertTrue(plan.estimatedVramBytes <= 35_000_000L)
        assertEquals(3, plan.activeSurfaceCount)

        // wireframe_3d is invisible by default, so underdrawing has base_forms_3d, gesture, landmarks
        assertEquals(
            listOf("base_forms_3d", "gesture", "landmarks"),
            plan.partition.underdrawingLayerIds,
        )
        assertEquals("simple_forms", plan.partition.activeLayerId)
        assertEquals(
            listOf("anatomy_shape", "anatomy_volume", "organic_contour", "drapery", "light_shadow"),
            plan.partition.overdrawingLayerIds,
        )

        // Adding a stroke to active layer bumps only activeLayerVersion
        val prevUnder = plan.underdrawingVersion
        val prevActive = plan.activeLayerVersion
        val prevOver = plan.overdrawingVersion
        controller.addStroke(makeStroke("s_form", "simple_forms"))
        val updatedPlan = controller.state.surfacePlan
        assertEquals(prevUnder, updatedPlan.underdrawingVersion)
        assertEquals(prevActive + 1, updatedPlan.activeLayerVersion)
        assertEquals(prevOver, updatedPlan.overdrawingVersion)
    }

    @Test
    fun strokeSmootherAndVectorStrokeSerializationWorkCleanly() {
        val stroke = makeStroke("s_smooth", "gesture", 0f, 0f, 120f, 60f)
        val vertices = StrokeSmoother.smooth(stroke, subdivisionsPerSegment = 4)
        assertEquals(9, vertices.size)
        assertTrue(vertices.all { it.halfWidth >= 0.25f })

        val json = Json.encodeToString(stroke)
        val decoded = Json.decodeFromString<VectorStroke>(json)
        assertEquals(stroke, decoded)
    }

    @Test
    fun layerTemplatesCreateExpectedHamptonStacks() {
        assertEquals(10, LayerTemplates.fullFigureHamptonStack().size)
        assertEquals(3, LayerTemplates.timedGestureSprintStack().size)
        assertEquals(5, LayerTemplates.anatomyGsvStudyStack().size)
        assertEquals(6, LayerTemplates.headNineStepStack().size)

        val customLayer = DrawingLayer(
            id = "custom_1",
            name = "Notes",
            kind = LayerKind.HAND_DRAWN,
            role = HamptonRole.CUSTOM,
        )
        val controller = CanvasController()
        assertTrue(controller.addLayer(customLayer))
        assertTrue(controller.state.layers.any { it.id == "custom_1" })
        assertTrue(controller.undo())
        assertFalse(controller.state.layers.any { it.id == "custom_1" })
    }
}
