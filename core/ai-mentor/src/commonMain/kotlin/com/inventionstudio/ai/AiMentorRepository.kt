package com.inventionstudio.ai

import com.inventionstudio.geometry.HamptonRole
import com.inventionstudio.rig3d.CameraSpec
import com.inventionstudio.rig3d.CharacterBlueprint
import com.inventionstudio.rig3d.EulerAngles
import com.inventionstudio.rig3d.JointId
import com.inventionstudio.rig3d.PoseRig3D
import com.inventionstudio.rig3d.Vec2
import com.inventionstudio.rig3d.Vec3
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

@Serializable
data class GeminiModelOption(
    val id: String,
    val displayName: String,
    val description: String = "",
)

/**
 * Provides and updates the Gemini API key and preferred model without coupling core networking to platform storage.
 */
interface ApiKeyProvider {
    fun getApiKey(): String?
    fun setApiKey(key: String)
    fun getSelectedModelId(): String? = null
    fun setSelectedModelId(modelId: String) {}
}

/**
 * Simple in-memory [ApiKeyProvider] for tests and ephemeral sessions.
 */
class InMemoryApiKeyProvider(
    initialKey: String? = null,
    initialModelId: String? = null,
) : ApiKeyProvider {
    private var apiKey: String? = initialKey?.trim()?.takeIf { it.isNotEmpty() }
    private var selectedModelId: String? = initialModelId?.trim()?.takeIf { it.isNotEmpty() }

    override fun getApiKey(): String? = apiKey

    override fun setApiKey(key: String) {
        apiKey = key.trim().takeIf { it.isNotEmpty() }
    }

    override fun getSelectedModelId(): String? = selectedModelId

    override fun setSelectedModelId(modelId: String) {
        selectedModelId = modelId.trim().takeIf { it.isNotEmpty() }
    }
}

/**
 * Swappable repository contract for AI figure invention, wireframe fitting, and Hampton critique.
 */
interface AiMentorRepository {
    suspend fun generateInventionPose(
        blueprint: CharacterBlueprint,
        userHint: String? = null,
    ): Result<InventionPoseResponse>

    suspend fun fitWireframeToGesture(
        blueprint: CharacterBlueprint,
        payload: LayerExportPayload,
    ): Result<FitWireframeResponse>

    suspend fun detectSketchKeypoints(
        blueprint: CharacterBlueprint,
        payload: LayerExportPayload,
    ): Result<SketchKeypointsResponse>

    suspend fun critiqueSelectedLayers(
        payload: LayerExportPayload,
        scaffolding: ScaffoldingLevel,
    ): Result<HamptonCritiqueResponse>

    suspend fun listAvailableModels(): Result<List<GeminiModelOption>>

    suspend fun testConnection(): Result<String>
}

expect fun createDefaultHttpClient(): HttpClient

/**
 * Gemini REST API implementation using Ktor + kotlinx-serialization-json directly.
 */
class GeminiAiMentorRepository(
    private val apiKeyProvider: ApiKeyProvider,
    private val modelId: String = DEFAULT_MODEL_ID,
    private val httpClient: HttpClient = createDefaultHttpClient(),
) : AiMentorRepository {

    private var activeModelId: String = modelId

    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    override suspend fun generateInventionPose(
        blueprint: CharacterBlueprint,
        userHint: String?,
    ): Result<InventionPoseResponse> = runCatchingSuspend {
        val requestJson = buildGenerateContentRequestJson(
            userPrompt = HamptonPrompts.inventionPosePrompt(blueprint, userHint),
            responseSchema = HamptonPrompts.inventionPoseSchema(),
        )
        val rawBody = postGenerateContent(requestJson)
        val modelText = extractCandidateText(rawBody)
        val cleanJson = AiSanitizer.extractJsonFromModelText(modelText)
        val decoded = json.decodeFromString<InventionPoseResponse>(cleanJson)
        val safePose = AiSanitizer.clampPoseToRom(
            if (decoded.pose.characterId.isBlank()) {
                decoded.pose.copy(characterId = blueprint.id)
            } else {
                decoded.pose
            },
        )
        decoded.copy(pose = safePose)
    }

    override suspend fun fitWireframeToGesture(
        blueprint: CharacterBlueprint,
        payload: LayerExportPayload,
    ): Result<FitWireframeResponse> = runCatchingSuspend {
        val requestJson = buildGenerateContentRequestJson(
            userPrompt = HamptonPrompts.fitWireframePrompt(blueprint, payload.gestureTelemetryJson),
            responseSchema = HamptonPrompts.fitWireframeSchema(),
            inlinePngsBase64 = collectPayloadImages(payload),
        )
        val rawBody = postGenerateContent(requestJson)
        val modelText = extractCandidateText(rawBody)
        val cleanJson = AiSanitizer.extractJsonFromModelText(modelText)
        val decoded = json.decodeFromString<FitWireframeResponse>(cleanJson)
        val safePose = AiSanitizer.clampPoseToRom(
            if (decoded.pose.characterId.isBlank()) {
                decoded.pose.copy(characterId = blueprint.id)
            } else {
                decoded.pose
            },
        )
        decoded.copy(pose = safePose)
    }

    override suspend fun detectSketchKeypoints(
        blueprint: CharacterBlueprint,
        payload: LayerExportPayload,
    ): Result<SketchKeypointsResponse> = runCatchingSuspend {
        val requestJson = buildGenerateContentRequestJson(
            userPrompt = HamptonPrompts.detectSketchKeypointsPrompt(blueprint),
            responseSchema = HamptonPrompts.sketchKeypointsSchema(),
            inlinePngsBase64 = collectPayloadImages(payload),
        )
        val rawBody = postGenerateContent(requestJson)
        val modelText = extractCandidateText(rawBody)
        val cleanJson = AiSanitizer.extractJsonFromModelText(modelText)
        val decoded = json.decodeFromString<SketchKeypointsResponse>(cleanJson)
        val cleanPoints = decoded.keypoints.mapValues { (_, kp) ->
            DetectedKeypoint(
                x = if (kp.x.isFinite()) kp.x.coerceIn(0f, 1f) else 0.5f,
                y = if (kp.y.isFinite()) kp.y.coerceIn(0f, 1f) else 0.5f,
                depthHint = if (kp.depthHint.isFinite()) kp.depthHint.coerceIn(-1f, 1f) else 0f,
                confidence = if (kp.confidence.isFinite()) kp.confidence.coerceIn(0f, 1f) else 0.8f,
            )
        }
        decoded.copy(
            cameraYawDeg = if (decoded.cameraYawDeg.isFinite()) (((decoded.cameraYawDeg + 540f) % 360f) - 180f) else 0f,
            cameraPitchDeg = if (decoded.cameraPitchDeg.isFinite()) decoded.cameraPitchDeg.coerceIn(-65f, 65f) else 0f,
            horizonNormalizedY = if (decoded.horizonNormalizedY.isFinite()) decoded.horizonNormalizedY.coerceIn(0.1f, 0.9f) else 0.5f,
            keypoints = cleanPoints,
        )
    }

    override suspend fun critiqueSelectedLayers(
        payload: LayerExportPayload,
        scaffolding: ScaffoldingLevel,
    ): Result<HamptonCritiqueResponse> = runCatchingSuspend {
        val requestJson = buildGenerateContentRequestJson(
            userPrompt = HamptonPrompts.critiqueLayersPrompt(payload, scaffolding),
            responseSchema = HamptonPrompts.critiqueResponseSchema(),
            inlinePngsBase64 = collectPayloadImages(payload),
        )
        val rawBody = postGenerateContent(requestJson)
        val modelText = extractCandidateText(rawBody)
        val cleanJson = AiSanitizer.extractJsonFromModelText(modelText)
        val decoded = json.decodeFromString<HamptonCritiqueResponse>(cleanJson)
        AiSanitizer.sanitizeCritique(decoded)
    }

    private fun resolvedPrimaryModelId(): String =
        apiKeyProvider.getSelectedModelId()?.trim()?.takeIf { it.isNotEmpty() } ?: activeModelId

    override suspend fun listAvailableModels(): Result<List<GeminiModelOption>> = runCatchingSuspend {
        val apiKey = apiKeyProvider.getApiKey()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: throw IllegalStateException("Gemini API key is not configured.")

        val url = "$GEMINI_V1BETA_BASE/models?key=$apiKey&pageSize=100"
        val response = httpClient.get(url)
        val responseText = response.bodyAsText()
        if (!response.status.isSuccess()) {
            val apiMsg = runCatching {
                json.parseToJsonElement(responseText)
                    .jsonObject["error"]
                    ?.jsonObject
                    ?.get("message")
                    ?.jsonPrimitive
                    ?.content
            }.getOrNull()
            throw IllegalStateException("ListModels HTTP ${response.status.value}: ${apiMsg ?: responseText.take(250)}")
        }

        val root = json.parseToJsonElement(responseText).jsonObject
        val modelsArr = root["models"]?.jsonArray ?: return@runCatchingSuspend emptyList()
        val excludedTokens = listOf("embedding", "imagen", "veo", "tts", "audio", "transcribe", "live", "aqa", "robotics", "learnlm")

        val options = modelsArr.mapNotNull { elem ->
            val obj = runCatching { elem.jsonObject }.getOrNull() ?: return@mapNotNull null
            val rawName = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val id = rawName.removePrefix("models/").trim()
            if (!id.startsWith("gemini", ignoreCase = true)) return@mapNotNull null
            val lower = id.lowercase()
            if (excludedTokens.any { it in lower }) return@mapNotNull null

            val methods = obj["supportedGenerationMethods"]?.jsonArray
                ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                .orEmpty()
            if ("generateContent" !in methods) return@mapNotNull null

            val displayName = obj["displayName"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: id
            val description = obj["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
            GeminiModelOption(id = id, displayName = displayName, description = description)
        }

        options.sortedWith(
            compareByDescending<GeminiModelOption> { "flash" in it.id.lowercase() && "image" !in it.id.lowercase() }
                .thenByDescending { it.id },
        )
    }

    override suspend fun testConnection(): Result<String> = runCatchingSuspend {
        val pingSchema = buildJsonObject {
            put("type", "OBJECT")
            put(
                "properties",
                buildJsonObject {
                    put("status", buildJsonObject { put("type", "STRING") })
                },
            )
            put("required", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("status")) })
        }
        val requestJson = buildGenerateContentRequestJson(
            userPrompt = "Connection health check. Respond with {\"status\":\"ok\"}.",
            responseSchema = pingSchema,
            temperature = 0.0,
        )
        val rawBody = postGenerateContent(requestJson)
        val modelText = extractCandidateText(rawBody)
        val cleanJson = AiSanitizer.extractJsonFromModelText(modelText)
        val obj = json.parseToJsonElement(cleanJson).jsonObject
        val status = obj["status"]?.jsonPrimitive?.content ?: "ok"
        "Connected to ${resolvedPrimaryModelId()} ($status)"
    }

    internal fun buildGenerateContentRequestJson(
        userPrompt: String,
        responseSchema: JsonObject? = null,
        inlinePngsBase64: List<String> = emptyList(),
        temperature: Double = DEFAULT_TEMPERATURE,
    ): String {
        val payload = buildJsonObject {
            put(
                "systemInstruction",
                buildJsonObject {
                    put(
                        "parts",
                        buildJsonArray {
                            add(buildJsonObject { put("text", HamptonPrompts.SYSTEM_PROMPT) })
                        },
                    )
                },
            )
            put(
                "contents",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put(
                                "parts",
                                buildJsonArray {
                                    add(buildJsonObject { put("text", userPrompt) })
                                    for (pngBase64 in inlinePngsBase64) {
                                        val trimmed = pngBase64.trim()
                                        if (trimmed.isNotEmpty()) {
                                            add(
                                                buildJsonObject {
                                                    put(
                                                        "inlineData",
                                                        buildJsonObject {
                                                            put("mimeType", "image/png")
                                                            put("data", trimmed)
                                                        },
                                                    )
                                                },
                                            )
                                        }
                                    }
                                },
                            )
                        },
                    )
                },
            )
            put(
                "generationConfig",
                buildJsonObject {
                    put("responseMimeType", "application/json")
                    val currentModel = resolvedPrimaryModelId()
                    if (!currentModel.startsWith("gemini-3") && !currentModel.startsWith("gemini-4")) {
                        put("temperature", temperature)
                    }
                    if (responseSchema != null) {
                        put("responseSchema", responseSchema)
                    }
                },
            )
        }
        return json.encodeToString(JsonObject.serializer(), payload)
    }

    internal fun extractCandidateText(rawResponseJson: String): String {
        val root = json.parseToJsonElement(rawResponseJson).jsonObject
        val errorObj = root["error"]?.jsonObject
        if (errorObj != null) {
            val message = errorObj["message"]?.jsonPrimitive?.content ?: "Unknown Gemini API error"
            throw IllegalStateException("Gemini API error: $message")
        }
        val candidates = root["candidates"]?.jsonArray
            ?: throw IllegalStateException("Gemini response missing 'candidates'.")
        if (candidates.isEmpty()) {
            throw IllegalStateException("Gemini returned empty candidates list.")
        }
        val parts = candidates[0].jsonObject["content"]?.jsonObject?.get("parts")?.jsonArray
            ?: throw IllegalStateException("Gemini candidate missing 'content.parts'.")
        val text = parts.mapNotNull { part ->
            part.jsonObject["text"]?.jsonPrimitive?.content
        }.joinToString("\n").trim()
        if (text.isEmpty()) {
            throw IllegalStateException("Gemini candidate contained no text parts.")
        }
        return text
    }

    private suspend fun postGenerateContent(requestBodyJson: String): String {
        val apiKey = apiKeyProvider.getApiKey()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: throw IllegalStateException("Gemini API key is not configured.")

        val primary = resolvedPrimaryModelId()
        val candidates = ArrayList<String>()
        candidates.add(primary)
        for (fallback in FALLBACK_MODEL_IDS) {
            if (fallback !in candidates) candidates.add(fallback)
        }

        var lastErrorMessage = "Unknown Gemini API error"
        var triedDynamicList = false
        var idx = 0
        while (idx < candidates.size) {
            val candidateModel = candidates[idx++]
            val url = "$GEMINI_V1BETA_BASE/models/$candidateModel:generateContent?key=$apiKey"
            val response = httpClient.post(url) {
                contentType(ContentType.Application.Json)
                setBody(requestBodyJson)
            }
            val responseText = response.bodyAsText()
            if (response.status.isSuccess()) {
                activeModelId = candidateModel
                if (candidateModel != primary) {
                    apiKeyProvider.setSelectedModelId(candidateModel)
                }
                return responseText
            }
            val apiMsg = runCatching {
                json.parseToJsonElement(responseText)
                    .jsonObject["error"]
                    ?.jsonObject
                    ?.get("message")
                    ?.jsonPrimitive
                    ?.content
            }.getOrNull()
            lastErrorMessage = "Gemini HTTP ${response.status.value} ($candidateModel): ${apiMsg ?: responseText.take(300)}"
            if (response.status.value != 404) {
                throw IllegalStateException(lastErrorMessage)
            }
            if (!triedDynamicList) {
                triedDynamicList = true
                listAvailableModels().getOrNull()?.forEach { opt ->
                    if (opt.id !in candidates) candidates.add(opt.id)
                }
            }
        }
        throw IllegalStateException(lastErrorMessage)
    }

    private fun collectPayloadImages(payload: LayerExportPayload): List<String> = buildList {
        if (payload.targetLayerPngBase64.isNotBlank()) {
            add(payload.targetLayerPngBase64)
        }
        val ctx = payload.contextLayersPngBase64
        if (!ctx.isNullOrBlank()) {
            add(ctx)
        }
    }

    private inline fun <T> runCatchingSuspend(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (t: Throwable) {
        Result.failure(t)
    }

    companion object {
        const val DEFAULT_MODEL_ID: String = "gemini-3.8-flash"
        val FALLBACK_MODEL_IDS: List<String> = listOf(
            "gemini-3.8-flash",
            "gemini-3.6-flash",
            "gemini-3.5-flash-lite",
            "gemini-3-flash-preview",
            "gemini-2.5-flash-lite",
        )
        private const val GEMINI_V1BETA_BASE: String = "https://generativelanguage.googleapis.com/v1beta"
        private const val DEFAULT_TEMPERATURE: Double = 0.4
    }
}

/**
 * Offline deterministic fallback mentor returning authentic dynamic Michael Hampton poses
 * ("Coiled Spear Throw", "Balanced Contrapposto Reach", "Low-Angle Leap") and realistic redlines.
 */
class OfflineMockAiMentorRepository : AiMentorRepository {

    private var poseCycleIndex = 0

    override suspend fun generateInventionPose(
        blueprint: CharacterBlueprint,
        userHint: String?,
    ): Result<InventionPoseResponse> {
        val hintLower = userHint?.lowercase().orEmpty()
        val chosenIndex = when {
            "spear" in hintLower || "throw" in hintLower || "coil" in hintLower -> 0
            "reach" in hintLower || "contrapposto" in hintLower || "balance" in hintLower -> 1
            "leap" in hintLower || "jump" in hintLower || "low" in hintLower -> 2
            else -> {
                val idx = poseCycleIndex % 3
                poseCycleIndex++
                idx
            }
        }

        val targetY = blueprint.dimensions.coerced().headHeightUnits * 0.5f
        val response = when (chosenIndex) {
            0 -> coiledSpearThrow(blueprint.id, targetY)
            1 -> balancedContrappostoReach(blueprint.id, targetY)
            else -> lowAngleLeap(blueprint.id, targetY)
        }
        return Result.success(response.copy(pose = AiSanitizer.clampPoseToRom(response.pose)))
    }

    override suspend fun fitWireframeToGesture(
        blueprint: CharacterBlueprint,
        payload: LayerExportPayload,
    ): Result<FitWireframeResponse> {
        val targetY = blueprint.dimensions.coerced().headHeightUnits * 0.5f
        val rawPose = PoseRig3D(
            characterId = blueprint.id,
            rootPosition = Vec3(0f, -0.15f, 0f),
            jointRotations = mapOf(
                JointId.PELVIS_ROOT to EulerAngles(pitchDeg = 6f, yawDeg = -18f, rollDeg = -8f),
                JointId.LUMBAR to EulerAngles(pitchDeg = -8f, yawDeg = 14f, rollDeg = 10f),
                JointId.THORACIC to EulerAngles(pitchDeg = 10f, yawDeg = 18f, rollDeg = 6f),
                JointId.NECK_BASE_C7 to EulerAngles(pitchDeg = -6f, yawDeg = -22f, rollDeg = -4f),
                JointId.CLAVICLE_L to EulerAngles(0f, -8f, 14f),
                JointId.CLAVICLE_R to EulerAngles(0f, 10f, 10f),
                JointId.SHOULDER_L to EulerAngles(pitchDeg = -28f, yawDeg = 22f, rollDeg = -42f),
                JointId.ELBOW_L to EulerAngles(pitchDeg = 0f, yawDeg = -64f, rollDeg = -15f),
                JointId.SHOULDER_R to EulerAngles(pitchDeg = 18f, yawDeg = -34f, rollDeg = 55f),
                JointId.ELBOW_R to EulerAngles(pitchDeg = 0f, yawDeg = 52f, rollDeg = 10f),
                JointId.HIP_L to EulerAngles(pitchDeg = -24f, yawDeg = 12f, rollDeg = 14f),
                JointId.KNEE_L to EulerAngles(pitchDeg = 32f, yawDeg = 0f, rollDeg = 0f),
                JointId.HIP_R to EulerAngles(pitchDeg = 10f, yawDeg = -8f, rollDeg = -6f),
                JointId.KNEE_R to EulerAngles(pitchDeg = 8f, yawDeg = 0f, rollDeg = 0f),
            ),
            camera = CameraSpec(
                yawDeg = 24f,
                pitchDeg = 6f,
                distance = 11.2f,
                fovDeg = 36f,
                targetY = targetY,
                horizonNormalizedY = 0.48f,
            ),
            lightDirection = Vec3(-0.6f, 0.7f, 0.38f).normalized(),
        )
        return Result.success(
            FitWireframeResponse(
                pose = AiSanitizer.clampPoseToRom(rawPose),
                storyRead = "Fitted a dynamic 3/4 contrapposto stance with clear S-curve spine rhythm.",
                contrappostoNotes = "Pelvis drops toward the relaxed left leg (-8 deg roll) while the ribcage counter-tilts (+16 deg combined lumbar/thoracic roll) over the planted right leg.",
            ),
        )
    }

    override suspend fun detectSketchKeypoints(
        blueprint: CharacterBlueprint,
        payload: LayerExportPayload,
    ): Result<SketchKeypointsResponse> = Result.success(
        SketchKeypointsResponse(
            cameraYawDeg = 0f,
            cameraPitchDeg = 0f,
            horizonNormalizedY = 0.5f,
            keypoints = emptyMap(),
            storyRead = "Offline mode uses local stroke fitting.",
            proportionNotes = "Connect a Gemini API key in Settings for AI vision keypoint detection.",
        ),
    )

    override suspend fun critiqueSelectedLayers(
        payload: LayerExportPayload,
        scaffolding: ScaffoldingLevel,
    ): Result<HamptonCritiqueResponse> {
        val role = payload.targetRole
        val cards = when (role) {
            HamptonRole.GESTURE -> listOf(
                CoachingCard(
                    title = "Unify the Primary Line of Action",
                    hamptonPrinciple = "C / S / I Economy of Line",
                    fix = "Sweep one continuous C-curve from C7 through the ribcage into the weight-bearing hip before breaking into limb rhythms.",
                    severity = "high",
                ),
                CoachingCard(
                    title = "Sharpen Pinch & Stretch Opposition",
                    hamptonPrinciple = "Asymmetrical Torso Tension",
                    fix = "Compress the active flank between the 10th rib and iliac crest while lengthening the opposite stretch side.",
                    severity = "medium",
                ),
            )
            HamptonRole.LANDMARKS -> listOf(
                CoachingCard(
                    title = "Drop the Plumb Line to the Support Foot",
                    hamptonPrinciple = "Center of Gravity & Balance",
                    fix = "Verify that a vertical plumb line from the pit of the neck falls inside the planted foot's medial malleolus.",
                    severity = "high",
                ),
                CoachingCard(
                    title = "Opposing Shoulder & Pelvis Tilts",
                    hamptonPrinciple = "Contrapposto Alignment",
                    fix = "Tilt the acromion line opposite to the ASIS line so the torso reads active weight transfer rather than stiff symmetry.",
                    severity = "medium",
                ),
            )
            HamptonRole.SIMPLE_FORMS -> listOf(
                CoachingCard(
                    title = "Wrap Cross-Contour Ellipses",
                    hamptonPrinciple = "Cylindrical Volume & Foreshortening",
                    fix = "Curve the cross-contour rings around the ribcage egg and forearm cylinders to show whether they angle toward or away from the lens.",
                    severity = "high",
                ),
                CoachingCard(
                    title = "Lock the Pelvic Wedge Planes",
                    hamptonPrinciple = "Box/Wedge Orientation",
                    fix = "Separate the front plane of the pelvis between the ASIS landmarks from the side plane over the greater trochanter.",
                    severity = "medium",
                ),
            )
            HamptonRole.LIGHT_SHADOW -> listOf(
                CoachingCard(
                    title = "Commit to a 2-Value Shadow Separation",
                    hamptonPrinciple = "Core Shadow Terminator",
                    fix = "Group all shadow planes into one unified value and sharpen the core shadow along the ribcage and deltoid form turns.",
                    severity = "high",
                ),
                CoachingCard(
                    title = "Subdue Reflected Light",
                    hamptonPrinciple = "Value Hierarchy",
                    fix = "Keep bounce light inside the shadow family visibly darker than the darkest halftone on the lit side.",
                    severity = "low",
                ),
            )
            else -> listOf(
                CoachingCard(
                    title = "Anchor Forms to Bony Landmarks",
                    hamptonPrinciple = "3-Pass Anatomy (Gesture -> Shape -> Volume)",
                    fix = "Establish muscle flow first, anchor origin/insertion shapes to acromion/ASIS/patella landmarks, then turn planar volume.",
                    severity = "high",
                ),
                CoachingCard(
                    title = "Contrast Hard Bone vs. Soft Flesh Edges",
                    hamptonPrinciple = "H/S Organic Line Quality",
                    fix = "Use crisp angular strokes over the clavicle, elbow, and knee, reserving softer curved strokes for relaxed muscle bellies.",
                    severity = "medium",
                ),
            )
        }

        val response = HamptonCritiqueResponse(
            targetLayerRole = role,
            overallRead = "Offline mentor (${scaffolding.name.lowercase()} mode) reviewed ${payload.includedLayerNames.joinToString(", ").ifBlank { role.displayName }}: strong rhythmic foundation with room to clarify contrapposto tilt and planar turns.",
            coachingCards = cards,
            redlinePaths = listOf(
                RedlineCubicBezier(
                    p0 = Vec2(0.48f, 0.22f),
                    p1 = Vec2(0.55f, 0.36f),
                    p2 = Vec2(0.43f, 0.50f),
                    p3 = Vec2(0.50f, 0.66f),
                    label = "Torso S-rhythm line of action",
                    colorHex = "#E53E3E",
                ),
                RedlineCubicBezier(
                    p0 = Vec2(0.40f, 0.26f),
                    p1 = Vec2(0.47f, 0.24f),
                    p2 = Vec2(0.53f, 0.23f),
                    p3 = Vec2(0.60f, 0.21f),
                    label = "Shoulder girdle counter-tilt",
                    colorHex = "#DD6B20",
                ),
            ),
            landmarkPins = listOf(
                LandmarkPin(label = "Pit of Neck", pos = Vec2(0.49f, 0.24f), note = "Plumb line anchor"),
                LandmarkPin(label = "ASIS (L)", pos = Vec2(0.54f, 0.49f), note = "Check pelvic tilt"),
            ),
            plumbLineX = 0.49f,
            suggestedDrillId = "drill_${role.name.lowercase()}_01",
        )
        return Result.success(AiSanitizer.sanitizeCritique(response))
    }

    override suspend fun listAvailableModels(): Result<List<GeminiModelOption>> =
        Result.success(
            listOf(
                GeminiModelOption(
                    id = "offline-mock",
                    displayName = "Offline On-Device Fitter",
                    description = "Works without a Gemini API key.",
                ),
            ),
        )

    override suspend fun testConnection(): Result<String> =
        Result.success("Offline mock mentor ready (no network call).")

    private fun coiledSpearThrow(characterId: String, targetY: Float): InventionPoseResponse =
        InventionPoseResponse(
            promptCard = InventionPromptCard(
                title = "Coiled Spear Throw",
                actionVerb = "Coiling to hurl",
                weightShift = "85% loaded onto back right leg with front left foot poised to step forward",
                anticipationCue = "Torso winds counter-clockwise against planted hips just before release",
                cameraHint = "3/4 front low-medium angle (28 deg yaw, -6 deg pitch) to dramatize shoulder twist",
                lightHint = "High upper-left key light carving pectoral and serratus form turns",
            ),
            pose = PoseRig3D(
                characterId = characterId,
                rootPosition = Vec3(0f, -0.25f, 0f),
                jointRotations = mapOf(
                    JointId.PELVIS_ROOT to EulerAngles(pitchDeg = 10f, yawDeg = 22f, rollDeg = 6f),
                    JointId.LUMBAR to EulerAngles(pitchDeg = -6f, yawDeg = -28f, rollDeg = -10f),
                    JointId.THORACIC to EulerAngles(pitchDeg = 8f, yawDeg = -32f, rollDeg = -12f),
                    JointId.NECK_BASE_C7 to EulerAngles(pitchDeg = 6f, yawDeg = 42f, rollDeg = 6f),
                    JointId.CLAVICLE_L to EulerAngles(0f, 15f, 18f),
                    JointId.CLAVICLE_R to EulerAngles(0f, -18f, -22f),
                    JointId.SHOULDER_L to EulerAngles(pitchDeg = -55f, yawDeg = 40f, rollDeg = -30f),
                    JointId.ELBOW_L to EulerAngles(0f, -72f, -20f),
                    JointId.SHOULDER_R to EulerAngles(pitchDeg = -85f, yawDeg = -80f, rollDeg = 70f),
                    JointId.ELBOW_R to EulerAngles(0f, 95f, 25f),
                    JointId.HIP_L to EulerAngles(pitchDeg = -45f, yawDeg = 16f, rollDeg = 18f),
                    JointId.KNEE_L to EulerAngles(pitchDeg = 48f, yawDeg = 0f, rollDeg = 0f),
                    JointId.HIP_R to EulerAngles(pitchDeg = 18f, yawDeg = -14f, rollDeg = -14f),
                    JointId.KNEE_R to EulerAngles(pitchDeg = 28f, yawDeg = 0f, rollDeg = 0f),
                ),
                camera = CameraSpec(
                    yawDeg = 28f,
                    pitchDeg = -6f,
                    distance = 11.0f,
                    fovDeg = 42f,
                    targetY = targetY,
                    horizonNormalizedY = 0.56f,
                ),
                lightDirection = Vec3(-0.65f, 0.65f, 0.39f).normalized(),
            ),
            contrappostoNotes = "Strong helical coil: pelvis rotates +22 deg while thoracic ribcage winds -32 deg in opposition, compressing the right flank and stretching the left latissimus.",
        )

    private fun balancedContrappostoReach(characterId: String, targetY: Float): InventionPoseResponse =
        InventionPoseResponse(
            promptCard = InventionPromptCard(
                title = "Balanced Contrapposto Reach",
                actionVerb = "Reaching upward",
                weightShift = "Full weight stacked over planted right hip and ankle; left heel lifted",
                anticipationCue = "Fingertips stretch toward a high ledge right before pulling up",
                cameraHint = "Classic 3/4 view (yaw -22 deg, pitch 4 deg) showing S-curve spine",
                lightHint = "Side-top key light emphasizing deltoid and ribcage planes",
            ),
            pose = PoseRig3D(
                characterId = characterId,
                rootPosition = Vec3(-0.15f, -0.05f, 0f),
                jointRotations = mapOf(
                    JointId.PELVIS_ROOT to EulerAngles(pitchDeg = -4f, yawDeg = -12f, rollDeg = -11f),
                    JointId.LUMBAR to EulerAngles(pitchDeg = 6f, yawDeg = 10f, rollDeg = 14f),
                    JointId.THORACIC to EulerAngles(pitchDeg = -8f, yawDeg = 12f, rollDeg = 12f),
                    JointId.NECK_BASE_C7 to EulerAngles(pitchDeg = -18f, yawDeg = -14f, rollDeg = -8f),
                    JointId.CLAVICLE_L to EulerAngles(0f, 5f, 28f),
                    JointId.CLAVICLE_R to EulerAngles(0f, 0f, 8f),
                    JointId.SHOULDER_L to EulerAngles(pitchDeg = -120f, yawDeg = 20f, rollDeg = -50f),
                    JointId.ELBOW_L to EulerAngles(0f, -35f, 0f),
                    JointId.SHOULDER_R to EulerAngles(pitchDeg = 14f, yawDeg = -15f, rollDeg = 68f),
                    JointId.ELBOW_R to EulerAngles(0f, 40f, 0f),
                    JointId.HIP_L to EulerAngles(pitchDeg = -18f, yawDeg = 12f, rollDeg = 12f),
                    JointId.KNEE_L to EulerAngles(pitchDeg = 34f, yawDeg = 0f, rollDeg = 0f),
                    JointId.ANKLE_L to EulerAngles(pitchDeg = 28f, yawDeg = 0f, rollDeg = 0f),
                    JointId.HIP_R to EulerAngles(pitchDeg = 6f, yawDeg = -6f, rollDeg = -4f),
                    JointId.KNEE_R to EulerAngles(pitchDeg = 6f, yawDeg = 0f, rollDeg = 0f),
                ),
                camera = CameraSpec(
                    yawDeg = -22f,
                    pitchDeg = 4f,
                    distance = 11.8f,
                    fovDeg = 36f,
                    targetY = targetY,
                    horizonNormalizedY = 0.50f,
                ),
                lightDirection = Vec3(0.55f, 0.72f, 0.42f).normalized(),
            ),
            contrappostoNotes = "Textbook contrapposto: right hip rises (+11 deg roll drop on left) while elevated left clavicle drives a continuous stretch from right ankle through left fingertips.",
        )

    private fun lowAngleLeap(characterId: String, targetY: Float): InventionPoseResponse =
        InventionPoseResponse(
            promptCard = InventionPromptCard(
                title = "Low-Angle Leap",
                actionVerb = "Launching mid-stride",
                weightShift = "Driving forward off rear toe-off into an airborne front knee lift",
                anticipationCue = "Apex before footstrike with trailing arm counterbalancing leading knee",
                cameraHint = "Heroic worm's-eye horizon (horizonNormalizedY 0.72, fovDeg 48) for dramatic foreshortening",
                lightHint = "Rim-accented upper-front light separating overlapping cylinder volumes",
            ),
            pose = PoseRig3D(
                characterId = characterId,
                rootPosition = Vec3(0f, 0.35f, 0f),
                jointRotations = mapOf(
                    JointId.PELVIS_ROOT to EulerAngles(pitchDeg = 14f, yawDeg = -18f, rollDeg = 8f),
                    JointId.LUMBAR to EulerAngles(pitchDeg = 12f, yawDeg = 20f, rollDeg = -6f),
                    JointId.THORACIC to EulerAngles(pitchDeg = 14f, yawDeg = 24f, rollDeg = -8f),
                    JointId.NECK_BASE_C7 to EulerAngles(pitchDeg = -18f, yawDeg = -22f, rollDeg = 4f),
                    JointId.CLAVICLE_L to EulerAngles(0f, 12f, 14f),
                    JointId.CLAVICLE_R to EulerAngles(0f, -15f, -16f),
                    JointId.SHOULDER_L to EulerAngles(pitchDeg = 35f, yawDeg = 30f, rollDeg = -65f),
                    JointId.ELBOW_L to EulerAngles(0f, -88f, -10f),
                    JointId.SHOULDER_R to EulerAngles(pitchDeg = -68f, yawDeg = -25f, rollDeg = 55f),
                    JointId.ELBOW_R to EulerAngles(0f, 75f, 15f),
                    JointId.HIP_L to EulerAngles(pitchDeg = -82f, yawDeg = 8f, rollDeg = 10f),
                    JointId.KNEE_L to EulerAngles(pitchDeg = 96f, yawDeg = 0f, rollDeg = 0f),
                    JointId.ANKLE_L to EulerAngles(pitchDeg = 25f, yawDeg = 0f, rollDeg = 0f),
                    JointId.HIP_R to EulerAngles(pitchDeg = 28f, yawDeg = -10f, rollDeg = -8f),
                    JointId.KNEE_R to EulerAngles(pitchDeg = 38f, yawDeg = 0f, rollDeg = 0f),
                    JointId.ANKLE_R to EulerAngles(pitchDeg = 35f, yawDeg = 0f, rollDeg = 0f),
                ),
                camera = CameraSpec(
                    yawDeg = 34f,
                    pitchDeg = -18f,
                    distance = 9.8f,
                    fovDeg = 48f,
                    targetY = targetY,
                    horizonNormalizedY = 0.72f,
                ),
                lightDirection = Vec3(-0.45f, 0.78f, 0.43f).normalized(),
            ),
            contrappostoNotes = "Cross-body athletic balance: left hip flexes sharply (-82 deg pitch) while right shoulder drives forward (-68 deg pitch), creating an unmistakable diagonal X-rhythm.",
        )
}
