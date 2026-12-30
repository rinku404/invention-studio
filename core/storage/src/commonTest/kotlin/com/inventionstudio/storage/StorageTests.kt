package com.inventionstudio.storage

import com.inventionstudio.canvas.BrushPreset
import com.inventionstudio.canvas.LayerTemplates
import com.inventionstudio.canvas.VectorStroke
import com.inventionstudio.rig3d.CameraSpec
import com.inventionstudio.rig3d.CharacterBlueprint
import com.inventionstudio.rig3d.CharacterDimensions
import com.inventionstudio.rig3d.CharacterPresets
import com.inventionstudio.rig3d.CustomFormPresets
import com.inventionstudio.rig3d.EulerAngles
import com.inventionstudio.rig3d.JointId
import com.inventionstudio.rig3d.PoseRig3D
import com.inventionstudio.rig3d.Vec3
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal expect fun createTempTestDir(prefix: String): String
internal expect fun deleteTempTestDir(path: String)

class StorageTests {

    @Test
    fun characterBlueprintRoundTripSeedsPresetsAndSupportsCrud() = runTest {
        val tempDir = createTempTestDir("storage-char-test")
        try {
            val repo = FileStudioStorageRepository(tempDir)

            // First launch seeds all 3 CharacterPresets
            val seeded = repo.listCharacters()
            assertEquals(CharacterPresets.all.map { it.id }, seeded.map { it.id })

            // Save custom character
            val custom = CharacterBlueprint(
                id = "custom_heavy_82",
                name = "Heavy Brawler (8.2 Heads)",
                dimensions = CharacterDimensions(
                    headHeightUnits = 8.2f,
                    shoulderWidthHeads = 2.45f,
                    deltoidMass = 0.92f,
                ),
            )
            repo.saveCharacter(custom)

            val afterSave = repo.listCharacters()
            assertEquals(4, afterSave.size)
            assertEquals(custom, afterSave.first { it.id == custom.id })

            // Delete custom character and one preset; verify persistence across fresh repo instance
            repo.deleteCharacter(custom.id)
            repo.deleteCharacter(CharacterPresets.Stylized65.id)

            val freshRepo = FileStudioStorageRepository(tempDir)
            val remaining = freshRepo.listCharacters()
            assertEquals(
                listOf(CharacterPresets.Natural75.id, CharacterPresets.Heroic80.id),
                remaining.map { it.id },
            )
        } finally {
            deleteTempTestDir(tempDir)
        }
    }

    @Test
    fun hamptonProjectRoundTripSavesLoadsListsAndDeletes() = runTest {
        val tempDir = createTempTestDir("storage-proj-test")
        try {
            val repo = FileStudioStorageRepository(tempDir)
            assertTrue(repo.listProjects().isEmpty())
            assertNull(repo.loadProject("missing_id"))

            val baseLayers = LayerTemplates.fullFigureHamptonStack()
            val stroke = VectorStroke(
                id = "stroke_01",
                layerId = "gesture",
                brush = BrushPreset.COL_ERASE_BLUE,
                xs = floatArrayOf(120f, 185f, 240f),
                ys = floatArrayOf(80f, 210f, 360f),
                pressures = floatArrayOf(0.35f, 0.72f, 0.50f),
                tilts = floatArrayOf(0.1f, 0.15f, 0.12f),
                timestampsMs = longArrayOf(1000L, 1016L, 1032L),
            )
            val layersWithStrokes = baseLayers.map { layer ->
                if (layer.id == "gesture") layer.copy(strokes = listOf(stroke)) else layer
            }

            val pose = PoseRig3D(
                characterId = CharacterPresets.Heroic80.id,
                rootPosition = Vec3(0.2f, -0.1f, 0.05f),
                jointRotations = mapOf(
                    JointId.LUMBAR to EulerAngles(8f, -15f, 10f),
                    JointId.ELBOW_L to EulerAngles(0f, -68f, -12f),
                ),
                camera = CameraSpec(yawDeg = 32f, pitchDeg = -8f, distance = 10.5f, fovDeg = 42f, targetY = 4.0f, horizonNormalizedY = 0.58f),
                lightDirection = Vec3(-0.5f, 0.75f, 0.43f).normalized(),
                lockedDrawingCamera = CameraSpec(yawDeg = 32f, pitchDeg = -8f, distance = 10.5f, fovDeg = 42f, targetY = 4.0f, horizonNormalizedY = 0.58f),
            )

            val projectOld = HamptonProject(
                id = "proj_001",
                title = "Coiled Spear Study",
                updatedAtMs = 1_700_000_000_000L,
                characterId = CharacterPresets.Heroic80.id,
                pose = pose,
                layers = layersWithStrokes,
                activeLayerId = "gesture",
                activePrompt = "Coiled Spear Throw",
            )
            val projectNew = HamptonProject(
                id = "proj_002",
                title = "Contrapposto Reach",
                updatedAtMs = 1_700_000_500_000L,
                characterId = CharacterPresets.Natural75.id,
                pose = PoseRig3D.neutral(CharacterPresets.Natural75),
                layers = LayerTemplates.timedGestureSprintStack(),
                activeLayerId = "gesture",
                activePrompt = null,
            )

            repo.saveProject(projectOld)
            repo.saveProject(projectNew)

            val summaries = repo.listProjects()
            assertEquals(2, summaries.size)
            // Most recently updated first
            assertEquals("proj_002", summaries[0].id)
            assertEquals(3, summaries[0].layerCount)
            assertEquals("proj_001", summaries[1].id)
            assertEquals(baseLayers.size, summaries[1].layerCount)

            val loaded = repo.loadProject("proj_001")
            assertNotNull(loaded)
            assertEquals(projectOld, loaded)
            assertEquals(1, loaded.layers.first { it.id == "gesture" }.strokes.size)
            assertEquals(stroke, loaded.layers.first { it.id == "gesture" }.strokes.single())

            repo.deleteProject("proj_001")
            assertNull(repo.loadProject("proj_001"))
            assertEquals(listOf("proj_002"), repo.listProjects().map { it.id })
        } finally {
            deleteTempTestDir(tempDir)
        }
    }

    @Test
    fun customFormAssetStorageSavesListsAndDeletes() = runTest {
        val tempDir = createTempTestDir("storage-asset-test")
        try {
            val repo = FileStudioStorageRepository(tempDir)
            assertTrue(repo.listCustomForms().isEmpty())

            val wing = CustomFormPresets.DragonWing.copy(id = "custom_wing_1", name = "My Dragon Wing")
            repo.saveCustomForm(wing)

            val freshRepo = FileStudioStorageRepository(tempDir)
            val listed = freshRepo.listCustomForms()
            assertEquals(1, listed.size)
            assertEquals(wing, listed.first())

            freshRepo.deleteCustomForm(wing.id)
            assertTrue(freshRepo.listCustomForms().isEmpty())
        } finally {
            deleteTempTestDir(tempDir)
        }
    }
}
