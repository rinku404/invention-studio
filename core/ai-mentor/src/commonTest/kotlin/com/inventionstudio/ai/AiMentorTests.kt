package com.inventionstudio.ai

import com.inventionstudio.canvas.BrushPreset
import com.inventionstudio.canvas.DrawingLayer
import com.inventionstudio.canvas.LayerKind
import com.inventionstudio.canvas.VectorStroke
import com.inventionstudio.geometry.HamptonRole
import com.inventionstudio.rig3d.CameraSpec
import com.inventionstudio.rig3d.CharacterPresets
import com.inventionstudio.rig3d.EulerAngles
import com.inventionstudio.rig3d.JointId
import com.inventionstudio.rig3d.JointRomConstraints
import com.inventionstudio.rig3d.PoseRig3D
import com.inventionstudio.rig3d.Vec2
import com.inventionstudio.rig3d.Vec3
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AiMentorTests {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Test
    fun clampPoseToRomEnforcesJointCameraAndLightBounds() {
        val outOfRangePose = PoseRig3D(
            characterId = CharacterPresets.Natural75.id,
            rootPosition = Vec3(Float.NaN, 120f, -50f),
            jointRotations = mapOf(
                // Left elbow hyperextension (+90 yaw) -> clamped to 0
                JointId.ELBOW_L to EulerAngles(pitchDeg = 40f, yawDeg = 90f, rollDeg = 120f),
                // Right elbow hyperextension (-90 yaw) -> clamped to 0
                JointId.ELBOW_R to EulerAngles(pitchDeg = -30f, yawDeg = -90f, rollDeg = -110f),
                // Left knee hyperextension (-60 pitch) -> clamped to 0
                JointId.KNEE_L to EulerAngles(pitchDeg = -60f, yawDeg = 35f, rollDeg = 20f),
                // Pit of neck is rigid -> clamped to 0,0,0
                JointId.PIT_OF_NECK to EulerAngles(pitchDeg = 45f, yawDeg = 45f, rollDeg = 45f),
            ),
            camera = CameraSpec(
                yawDeg = 385f,
                pitchDeg = -85f,
                distance = 1.5f,
                fovDeg = 115f,
                targetY = Float.POSITIVE_INFINITY,
                horizonNormalizedY = 0.02f,
            ),
            lockedDrawingCamera = CameraSpec(
                yawDeg = -200f,
                pitchDeg = 80f,
                distance = 50f,
                fovDeg = 5f,
                targetY = 3.5f,
                horizonNormalizedY = 0.99f,
            ),
            lightDirection = Vec3(0f, 0f, 0f),
        )

        val clamped = AiSanitizer.clampPoseToRom(outOfRangePose)

        assertEquals(0f, clamped.jointRotations.getValue(JointId.ELBOW_L).yawDeg, 1e-4f)
        assertEquals(5f, clamped.jointRotations.getValue(JointId.ELBOW_L).pitchDeg, 1e-4f)
        assertEquals(85f, clamped.jointRotations.getValue(JointId.ELBOW_L).rollDeg, 1e-4f)

        assertEquals(0f, clamped.jointRotations.getValue(JointId.ELBOW_R).yawDeg, 1e-4f)
        assertEquals(0f, clamped.jointRotations.getValue(JointId.KNEE_L).pitchDeg, 1e-4f)
        assertEquals(EulerAngles.ZERO, clamped.jointRotations.getValue(JointId.PIT_OF_NECK))

        assertTrue(clamped.rootPosition.isFinite())
        assertEquals(0f, clamped.rootPosition.x, 1e-4f)

        assertEquals(25f, clamped.camera.yawDeg, 1e-4f)
        assertEquals(-65f, clamped.camera.pitchDeg, 1e-4f)
        assertEquals(4f, clamped.camera.distance, 1e-4f)
        assertEquals(70f, clamped.camera.fovDeg, 1e-4f)
        assertEquals(0.1f, clamped.camera.horizonNormalizedY, 1e-4f)
        assertTrue(clamped.camera.targetY.isFinite())

        val lockedCam = clamped.lockedDrawingCamera!!
        assertEquals(65f, lockedCam.pitchDeg, 1e-4f)
        assertEquals(25f, lockedCam.distance, 1e-4f)
        assertEquals(20f, lockedCam.fovDeg, 1e-4f)
        assertEquals(0.9f, lockedCam.horizonNormalizedY, 1e-4f)

        assertEquals(1f, clamped.lightDirection.length(), 1e-4f)
    }

    @Test
    fun extractJsonFromModelTextStripsMarkdownFences() {
        val fenced = """
            ```json
            {
              "targetLayerRole": "GESTURE",
              "overallRead": "Good flow",
              "coachingCards": []
            }
            ```
        """.trimIndent()
        val extracted1 = AiSanitizer.extractJsonFromModelText(fenced)
        assertTrue(extracted1.startsWith("{") && extracted1.endsWith("}"))
        assertFalse(extracted1.contains("```"))

        val withProse = "Here is your critique:\n```\n{\"ok\":true}\n```\nDone."
        assertEquals("{\"ok\":true}", AiSanitizer.extractJsonFromModelText(withProse))

        val raw = "{\"ok\":true}"
        assertEquals(raw, AiSanitizer.extractJsonFromModelText(raw))
    }

    @Test
    fun critiqueAndInventionJsonDeserializationAndSanitization() {
        val rawCritiqueJson = """
            ```json
            {
              "targetLayerRole": "LANDMARKS",
              "overallRead": "Clear tilt between shoulders and pelvis.",
              "coachingCards": [
                {"title": "Card 1", "hamptonPrinciple": "P1", "fix": "F1", "severity": "high"},
                {"title": "Card 2", "hamptonPrinciple": "P2", "fix": "F2", "severity": "medium"},
                {"title": "Card 3", "hamptonPrinciple": "P3", "fix": "F3", "severity": "low"},
                {"title": "Card 4", "hamptonPrinciple": "P4", "fix": "F4", "severity": "low"}
              ],
              "redlinePaths": [
                {
                  "p0": {"x": -0.5, "y": 0.2},
                  "p1": {"x": 0.4, "y": 1.8},
                  "p2": {"x": 0.5, "y": 0.5},
                  "p3": {"x": 2.0, "y": -1.0},
                  "label": "Spine arc"
                }
              ],
              "landmarkPins": [
                {"label": "ASIS_L", "pos": {"x": 1.4, "y": -0.2}, "note": "Check height"}
              ],
              "plumbLineX": 1.25
            }
            ```
        """.trimIndent()

        val cleaned = AiSanitizer.extractJsonFromModelText(rawCritiqueJson)
        val parsed = json.decodeFromString<HamptonCritiqueResponse>(cleaned)
        val sanitized = AiSanitizer.sanitizeCritique(parsed)

        assertEquals(HamptonRole.LANDMARKS, sanitized.targetLayerRole)
        assertEquals(3, sanitized.coachingCards.size)
        assertEquals(listOf("Card 1", "Card 2", "Card 3"), sanitized.coachingCards.map { it.title })

        val path = sanitized.redlinePaths.single()
        assertEquals(0f, path.p0.x, 1e-4f)
        assertEquals(1f, path.p1.y, 1e-4f)
        assertEquals(1f, path.p3.x, 1e-4f)
        assertEquals(0f, path.p3.y, 1e-4f)

        val pin = sanitized.landmarkPins.single()
        assertEquals(1f, pin.pos.x, 1e-4f)
        assertEquals(0f, pin.pos.y, 1e-4f)
        assertEquals(1f, sanitized.plumbLineX!!, 1e-4f)

        val rawInventionJson = """
            {
              "promptCard": {
                "title": "Archer Draw",
                "actionVerb": "Drawing bowstring",
                "weightShift": "60/40 back leg",
                "anticipationCue": "Scapulae pinch before release",
                "cameraHint": "3/4 front",
                "lightHint": "Upper right key"
              },
              "pose": {
                "characterId": "heroic_80",
                "rootPosition": {"x": 0.0, "y": 0.0, "z": 0.0},
                "jointRotations": {
                  "ELBOW_L": {"pitchDeg": 0.0, "yawDeg": -75.0, "rollDeg": 0.0},
                  "ELBOW_R": {"pitchDeg": 0.0, "yawDeg": -40.0, "rollDeg": 0.0}
                },
                "camera": {"yawDeg": 25.0, "pitchDeg": 5.0, "distance": 12.0, "fovDeg": 38.0, "targetY": 4.0, "horizonNormalizedY": 0.5},
                "lightDirection": {"x": 3.0, "y": 4.0, "z": 0.0}
              },
              "contrappostoNotes": "Opposing shoulder and hip angles."
            }
        """.trimIndent()

        val invDecoded = json.decodeFromString<InventionPoseResponse>(rawInventionJson)
        val invClamped = invDecoded.copy(pose = AiSanitizer.clampPoseToRom(invDecoded.pose))
        assertEquals("Archer Draw", invClamped.promptCard.title)
        assertEquals(0f, invClamped.pose.jointRotations.getValue(JointId.ELBOW_R).yawDeg, 1e-4f)
        assertEquals(1f, invClamped.pose.lightDirection.length(), 1e-4f)
    }

    @Test
    fun pureKotlinPngRasterizerProducesValidBase64PngHeader() {
        val stroke = VectorStroke(
            id = "s1",
            layerId = "gesture",
            brush = BrushPreset.COL_ERASE_BLUE,
            xs = floatArrayOf(100f, 350f, 600f),
            ys = floatArrayOf(150f, 500f, 900f),
            pressures = floatArrayOf(0.4f, 0.8f, 0.5f),
            tilts = floatArrayOf(0f, 0f, 0f),
            timestampsMs = floatArrayOf(10f, 20f, 30f).map { it.toLong() }.toLongArray(),
        )
        val layers = listOf(
            DrawingLayer(
                id = "gesture",
                name = "1. Gesture",
                kind = LayerKind.HAND_DRAWN,
                role = HamptonRole.GESTURE,
                visible = true,
                opacity = 0.9f,
                strokes = listOf(stroke),
            ),
        )

        val base64 = encodeLayersToPngBase64(layers, canvasWidth = 2000, canvasHeight = 1400, maxLongEdge = 256)
        assertTrue(base64.isNotEmpty())

        val bytes = decodeBase64(base64)
        assertTrue(bytes.size > 60)

        // PNG magic header: 89 50 4E 47 0D 0A 1A 0A
        val expectedMagic = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        )
        for (i in expectedMagic.indices) {
            assertEquals(expectedMagic[i], bytes[i], "PNG magic mismatch at byte $i")
        }

        // Verify IHDR chunk type and scaled dimensions (2000x1400 -> 256x179)
        assertEquals('I'.code.toByte(), bytes[12])
        assertEquals('H'.code.toByte(), bytes[13])
        assertEquals('D'.code.toByte(), bytes[14])
        assertEquals('R'.code.toByte(), bytes[15])
        val width = readIntBE(bytes, 16)
        val height = readIntBE(bytes, 20)
        assertEquals(256, width)
        assertEquals(179, height)

        // Verify IEND trailer at end of file
        val endTagStart = bytes.size - 8
        assertEquals('I'.code.toByte(), bytes[endTagStart])
        assertEquals('E'.code.toByte(), bytes[endTagStart + 1])
        assertEquals('N'.code.toByte(), bytes[endTagStart + 2])
        assertEquals('D'.code.toByte(), bytes[endTagStart + 3])
    }

    @Test
    fun offlineMockRepositoryReturnsValidRomClampedPosesAndRedlines() = runTest {
        val repo = OfflineMockAiMentorRepository()
        val blueprint = CharacterPresets.Heroic80

        val conn = repo.testConnection()
        assertTrue(conn.isSuccess)

        val hints = listOf("Coiled Spear Throw", "Balanced Contrapposto Reach", "Low-Angle Leap")
        for (hint in hints) {
            val res = repo.generateInventionPose(blueprint, hint)
            assertTrue(res.isSuccess)
            val value = res.getOrThrow()
            assertEquals(blueprint.id, value.pose.characterId)
            assertEquals(1f, value.pose.lightDirection.length(), 1e-4f)
            for ((jointId, euler) in value.pose.jointRotations) {
                val clamped = JointRomConstraints.clamp(jointId, euler)
                assertTrue(abs(clamped.pitchDeg - euler.pitchDeg) < 1e-3f)
                assertTrue(abs(clamped.yawDeg - euler.yawDeg) < 1e-3f)
                assertTrue(abs(clamped.rollDeg - euler.rollDeg) < 1e-3f)
            }
        }

        val payload = LayerExportPayload(
            targetLayerPngBase64 = "iVBORw0KGgo=",
            targetRole = HamptonRole.GESTURE,
            includedLayerNames = listOf("1. Gesture"),
        )
        val fit = repo.fitWireframeToGesture(blueprint, payload).getOrThrow()
        assertEquals(blueprint.id, fit.pose.characterId)
        assertTrue(fit.storyRead.isNotBlank())

        for (role in listOf(HamptonRole.GESTURE, HamptonRole.LANDMARKS, HamptonRole.SIMPLE_FORMS, HamptonRole.LIGHT_SHADOW)) {
            val critique = repo.critiqueSelectedLayers(
                payload = payload.copy(targetRole = role),
                scaffolding = ScaffoldingLevel.REDLINE,
            ).getOrThrow()
            assertEquals(role, critique.targetLayerRole)
            assertTrue(critique.coachingCards.size in 1..3)
            for (path in critique.redlinePaths) {
                assertTrue(path.p0.x in 0f..1f && path.p0.y in 0f..1f)
                assertTrue(path.p3.x in 0f..1f && path.p3.y in 0f..1f)
            }
        }
    }

    @Test
    fun geminiRepositoryBuildsMultimodalRequestAndFailsCleanlyWithoutApiKey() = runTest {
        val keyProvider = InMemoryApiKeyProvider(null)
        val repo = GeminiAiMentorRepository(apiKeyProvider = keyProvider)

        val missingKeyResult = repo.generateInventionPose(CharacterPresets.Natural75, "Sword lunge")
        assertTrue(missingKeyResult.isFailure)
        assertNull(keyProvider.getApiKey())

        val reqJson = repo.buildGenerateContentRequestJson(
            userPrompt = HamptonPrompts.critiqueLayersPrompt(
                LayerExportPayload(
                    targetLayerPngBase64 = "AAAA",
                    contextLayersPngBase64 = "BBBB",
                    targetRole = HamptonRole.ANATOMY_SHAPE,
                    includedLayerNames = listOf("4. Anatomy Shape"),
                ),
                ScaffoldingLevel.GUIDED,
            ),
            responseSchema = HamptonPrompts.critiqueResponseSchema(),
            inlinePngsBase64 = listOf("AAAA", "BBBB"),
        )
        assertTrue(reqJson.contains("\"responseMimeType\":\"application/json\""))
        assertTrue(reqJson.contains("\"inlineData\""))
        assertTrue(reqJson.contains("\"responseSchema\""))

        val fakeEnvelope = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "text": "{\"targetLayerRole\":\"GESTURE\",\"overallRead\":\"Strong C-curve\",\"coachingCards\":[]}" }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val extracted = repo.extractCandidateText(fakeEnvelope)
        val critique = json.decodeFromString<HamptonCritiqueResponse>(extracted)
        assertEquals(HamptonRole.GESTURE, critique.targetLayerRole)
        assertEquals("Strong C-curve", critique.overallRead)
    }

    private fun readIntBE(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)

    private fun decodeBase64(b64: String): ByteArray {
        val lookup = IntArray(256) { -1 }
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        for (i in alphabet.indices) lookup[alphabet[i].code] = i

        val out = ArrayList<Byte>((b64.length * 3) / 4)
        var i = 0
        while (i < b64.length) {
            val c0 = lookup[b64[i].code]
            val c1 = lookup[b64[i + 1].code]
            val c2Char = b64[i + 2]
            val c3Char = b64[i + 3]
            val c2 = if (c2Char == '=') 0 else lookup[c2Char.code]
            val c3 = if (c3Char == '=') 0 else lookup[c3Char.code]
            val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
            out.add(((triple ushr 16) and 0xFF).toByte())
            if (c2Char != '=') out.add(((triple ushr 8) and 0xFF).toByte())
            if (c3Char != '=') out.add((triple and 0xFF).toByte())
            i += 4
        }
        return out.toByteArray()
    }
}
