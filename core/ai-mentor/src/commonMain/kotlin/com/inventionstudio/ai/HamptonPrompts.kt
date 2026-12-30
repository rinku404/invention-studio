package com.inventionstudio.ai

import com.inventionstudio.geometry.HamptonRole
import com.inventionstudio.rig3d.CharacterBlueprint
import com.inventionstudio.rig3d.JointId
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Michael Hampton (*Figure Drawing: Design and Invention*) system prompts, task prompts,
 * and strict Gemini `responseSchema` definitions.
 */
object HamptonPrompts {

    val SYSTEM_PROMPT: String = """
        You are an expert figure-drawing mentor grounded in Michael Hampton's *Figure Drawing: Design and Invention*.
        Core pedagogical tenets:
        1. GESTURE & INVENTION: Every pose captures an "About To..." moment of anticipation, rhythm, and story.
           Use C, S, and I curves with economy of line; avoid chicken-scratch fragmentation and stiff parallel symmetry.
           Seek asymmetrical pinch-and-stretch opposition between the ribcage and pelvis.
        2. LANDMARKS & CONTRAPPOSTO: Anchor construction on subcutaneous bony landmarks (pit of the neck, C7,
           acromion processes, 10th rib arch, ASIS, greater trochanters, patellae, medial/lateral malleoli, sacrum).
           Track the plumb line from center of gravity over the weight-bearing base of support and verify opposing
           pelvis and shoulder girdle tilts.
        3. SIMPLE FORMS: Translate volumes into an egg-like ribcage, wedge pelvis, cranial sphere + jaw wedge,
           and tapered cylinders with wrapping cross-contour ellipses showing whether limbs tilt toward or away from the viewer.
        4. ANATOMY (3-PASS): Pass 1 (Gesture: muscular rhythm across joints), Pass 2 (Shape: 2D silhouette design
           anchored from bony origin to insertion), Pass 3 (Volume: planar cross-sections and interlocking overlap).
        5. ORGANIC CONTOUR (H/S): Vary edges between Hard/crisp over bony landmarks and Soft/flowing over relaxed flesh,
           using overlapping T-junctions to assert depth.
        6. DRAPERY: Analyze the 7 Hampton folds (pipe, zigzag, spiral, half-lock, diaper, drop, inert) driven by
           anatomical tension points and gravity.
        7. LIGHT & SHADOW: Separate light and shadow into 2 clear values first, placing a crisp core shadow terminator
           along form turns perpendicular to lightDirection, keeping reflected light darker than halftones.

        3D Rig Coordinate & Camera Orientation Convention (CRITICAL when outputting PoseRig3D JSON):
        - Right-handed Y-up world. Character's front/face points toward +Z, character's anatomical left side is +X, anatomical right side is -X.
        - Intrinsic Y-X-Z Euler angles in degrees (`pitchDeg` around X, `yawDeg` around Y, `rollDeg` around Z).
        - CAMERA VIEWING ORIENTATION (`pose.camera.yawDeg` & `pitchDeg`) — ALWAYS express which way the drawn character is facing on screen EXCLUSIVELY through `pose.camera.yawDeg`, and keep `PELVIS_ROOT.yawDeg` near 0 (within -25..+25 for subtle contrapposto ONLY — NEVER double-rotate both PELVIS_ROOT.yawDeg and camera.yawDeg!):
          * `camera.yawDeg = 0`   -> FRONT view (character faces viewer; char right -X is screen-left, char left +X is screen-right).
          * `camera.yawDeg = +45` -> 3/4 FRONT view, character facing SCREEN-LEFT.
          * `camera.yawDeg = +90` -> SIDE PROFILE, character facing SCREEN-LEFT.
          * `camera.yawDeg = +135`-> 3/4 BACK view, character facing away toward SCREEN-LEFT.
          * `camera.yawDeg = 180` -> BACK view (character faces away from viewer).
          * `camera.yawDeg = -135`-> 3/4 BACK view, character facing away toward SCREEN-RIGHT.
          * `camera.yawDeg = -90` -> SIDE PROFILE, character facing SCREEN-RIGHT.
          * `camera.yawDeg = -45` -> 3/4 FRONT view, character facing SCREEN-RIGHT.
          * `camera.pitchDeg > 0` -> High-angle looking DOWN from above; `camera.pitchDeg < 0` -> Low-angle looking UP from below.
        - Spine (`LUMBAR`, `THORACIC`, `NECK_BASE_C7`): positive `pitchDeg` leans forward (+Z), `yawDeg` twists, `rollDeg` tilts laterally.
        - Left arm extends along +X (`ELBOW_L` forward flexion toward +Z uses NEGATIVE `yawDeg` in [-145..0]; `SHOULDER_L` pitch/yaw/roll swings arm).
        - Right arm extends along -X (`ELBOW_R` forward flexion toward +Z uses POSITIVE `yawDeg` in [0..145]).
        - Legs extend along -Y (`HIP_L`/`HIP_R` forward swing toward +Z uses NEGATIVE `pitchDeg`; `KNEE_L`/`KNEE_R` backward bend uses POSITIVE `pitchDeg` in [0..145]).
        - Keep camera `fovDeg` in [20..70], `distance` in [4..25], `pitchDeg` in [-65..65], `horizonNormalizedY` in [0.1..0.9], and `targetY` near half the figure's headHeightUnits.
        Always respond with valid JSON strictly matching the requested schema.
    """.trimIndent()

    fun inventionPosePrompt(
        blueprint: CharacterBlueprint,
        userHint: String? = null,
    ): String {
        val d = blueprint.dimensions.coerced()
        val hintClause = userHint?.takeIf { it.isNotBlank() }
            ?.let { "Artist hint / theme: \"$it\"." }
            ?: "Invent a fresh, expressive athletic or narrative \"About To...\" anticipation pose."

        return """
            Task: Invent a dynamic, three-dimensional figure pose for character "${blueprint.name}" (characterId: "${blueprint.id}").
            Character proportions (in head units):
            - Total height: ${d.headHeightUnits} heads (suggested camera targetY: ${d.headHeightUnits * 0.5f})
            - Shoulder width: ${d.shoulderWidthHeads}, Ribcage H/W/D: ${d.ribcageHeight}/${d.ribcageWidth}/${d.ribcageDepth}
            - Pelvis H/W/D: ${d.pelvisHeight}/${d.pelvisWidth}/${d.pelvisDepth}
            - Upper arm/forearm/hand: ${d.upperArm}/${d.forearm}/${d.hand}; Thigh/shin/foot: ${d.thigh}/${d.shin}/${d.foot}
            $hintClause

            Requirements:
            - Create a compelling "About To..." anticipation moment (coil, counterbalance, reach, pivot, or launch) with clear contrapposto (opposing PELVIS_ROOT / LUMBAR / THORACIC tilts and twists).
            - Populate `pose.characterId` with "${blueprint.id}" and supply meaningful Euler angles for the active joints across spine, shoulders, elbows, hips, knees, and ankles.
            - Choose a dramatic `pose.camera` (`yawDeg`, `pitchDeg`, `distance`, `fovDeg`, `targetY`, `horizonNormalizedY`) and normalized `pose.lightDirection` that enhance foreshortening and 2-value light/shadow separation.
            - Return JSON matching `InventionPoseResponse`.
        """.trimIndent()
    }

    fun detectSketchKeypointsPrompt(
        blueprint: CharacterBlueprint,
    ): String {
        val d = blueprint.dimensions.coerced()
        return """
            Task: Analyze the attached hand-drawn figure sketch (`targetLayerPng`) and extract the EXACT 2D anatomical landmark positions of the figure as drawn, plus its 3D viewing angle and depth foreshortening cues.
            Do NOT try to output raw Euler angles—our deterministic 3D IK solver will translate your detected 2D landmarks onto character "${blueprint.name}" (${d.headHeightUnits} heads tall).

            Coordinate System for `keypoints`:
            - `x` in [0.0..1.0] from LEFT edge (0.0) to RIGHT edge (1.0) of the image.
            - `y` in [0.0..1.0] from TOP edge (0.0) to BOTTOM edge (1.0) of the image.
            - `depthHint` in [-1.0..+1.0]: negative = limb/joint coming CLOSER toward the viewer, 0.0 = neutral torso plane, positive = receding FARTHER away from the viewer.
            - `confidence` in [0.0..1.0]: how clearly that joint is drawn or strongly implied (use < 0.3 if completely absent/off-canvas).
            - Be careful with anatomical Left (`_L`) vs Right (`_R`) of the CHARACTER'S OWN BODY:
              * In a FRONT view (`cameraYawDeg = 0`), the character's RIGHT side (`_R`) is on screen-LEFT (smaller x) and character's LEFT side (`_L`) is on screen-RIGHT (larger x).
              * In a BACK view (`cameraYawDeg = 180`), the character's LEFT side (`_L`) is on screen-LEFT and RIGHT side (`_R`) is on screen-RIGHT.

            Camera Viewing Orientation (`cameraYawDeg`, `cameraPitchDeg`):
            - `cameraYawDeg = 0`   -> Front view (character faces viewer).
            - `cameraYawDeg = +45` -> 3/4 front view, character facing SCREEN-LEFT.
            - `cameraYawDeg = +90` -> Side profile, character facing SCREEN-LEFT.
            - `cameraYawDeg = 180` -> Back view (character faces away).
            - `cameraYawDeg = -45` -> 3/4 front view, character facing SCREEN-RIGHT.
            - `cameraYawDeg = -90` -> Side profile, character facing SCREEN-RIGHT.
            - `cameraPitchDeg > 0` -> High-angle looking down; `< 0` -> Low-angle looking up.

            Locate all visible/implied joints among: CRANIUM, NECK_BASE_C7, THORACIC, PELVIS_ROOT, SHOULDER_L, SHOULDER_R, ELBOW_L, ELBOW_R, WRIST_L, WRIST_R, HIP_L, HIP_R, KNEE_L, KNEE_R, ANKLE_L, ANKLE_R.
            Also note in `proportionNotes` how the sketch's drawn proportions compare to ${d.headHeightUnits} heads (e.g. head size, leg length, torso ratio).
            Return JSON strictly matching `SketchKeypointsResponse`.
        """.trimIndent()
    }

    fun fitWireframePrompt(
        blueprint: CharacterBlueprint,
        gestureTelemetryJson: String? = null,
    ): String {
        val d = blueprint.dimensions.coerced()
        val telemetryBlock = gestureTelemetryJson?.takeIf { it.isNotBlank() }
            ?.let { "Local gesture telemetry JSON:\n$it" }
            ?: "No local gesture telemetry provided; infer rhythm and line of action directly from the attached drawing."

        return """
            Task: Inspect the attached blue Gesture drawing (`targetLayerPng`) and fit a 3D `PoseRig3D` wireframe to match the artist's pose, camera angle, foreshortening, and weight shift.
            Character "${blueprint.name}" (characterId: "${blueprint.id}") dimensions:
            - Total height: ${d.headHeightUnits} heads (neutral camera targetY: ${d.headHeightUnits * 0.5f})
            - Shoulder width: ${d.shoulderWidthHeads}, Thigh: ${d.thigh}, Shin: ${d.shin}, UpperArm: ${d.upperArm}, Forearm: ${d.forearm}

            $telemetryBlock

            Requirements:
            - FIRST identify which direction the drawn character is facing on the page (front, back, 3/4 facing screen-left, 3/4 facing screen-right, profile facing screen-left, profile facing screen-right, looking from above/below) and set `pose.camera.yawDeg` & `pose.camera.pitchDeg` to match that exact viewing orientation using the Camera Viewing Orientation table!
            - Keep `PELVIS_ROOT.yawDeg` close to 0 (-25..+25 contrapposto only) so it NEVER cancels out `pose.camera.yawDeg`.
            - Match the 2D silhouette's line of action, pelvic/ribcage tilt, limb angles, foreshortening, and head-to-foot perspective.
            - Set `pose.characterId` to "${blueprint.id}".
            - Keep all joint Euler angles anatomically plausible (no hyperextension) and provide `storyRead` + `contrappostoNotes` explaining the viewing orientation and how the 3D rig captures the gesture.
            - Return JSON matching `FitWireframeResponse`.
        """.trimIndent()
    }

    fun critiqueLayersPrompt(
        payload: LayerExportPayload,
        scaffolding: ScaffoldingLevel,
    ): String {
        val roleGuidance = when (payload.targetRole) {
            HamptonRole.GESTURE ->
                "Focus on Gesture: C/S/I economy of line, eliminating chicken-scratch fragmentation, asymmetrical pinch-and-stretch between ribcage and pelvis, and unifying the primary line of action."
            HamptonRole.LANDMARKS ->
                "Focus on Bony Landmarks & Balance: pit of neck, C7, acromion, 10th rib, ASIS, greater trochanters, patellae, malleoli, sacrum; verify the plumb line falls cleanly over the weight-bearing foot and check contrapposto opposing tilts."
            HamptonRole.SIMPLE_FORMS ->
                "Focus on Simple Forms & Perspective: egg ribcage, wedge pelvis, cylindrical limb volumes, and wrapping cross-contour ellipses that accurately turn away or toward the camera."
            HamptonRole.ANATOMY_GESTURE ->
                "Focus on Anatomy Pass 1 (Gesture): rhythmic flow of muscle groups across joints (e.g., deltoid-to-brachioradialis chain) before locking down outlines."
            HamptonRole.ANATOMY_SHAPE ->
                "Focus on Anatomy Pass 2 (Shape): crisp 2D silhouette design, clear straight-vs-curve pairing, and accurate muscle origin and insertion points anchored on bony landmarks."
            HamptonRole.ANATOMY_VOLUME ->
                "Focus on Anatomy Pass 3 (Volume): 3D planar cross-sections, overlapping muscle bellies, and interlocking thickness in perspective."
            HamptonRole.ORGANIC_CONTOUR ->
                "Focus on Organic Contour (H/S): Hard crisp edges on bone/tension sides vs Soft curved edges on relaxed flesh, plus clean overlapping T-junctions."
            HamptonRole.DRAPERY ->
                "Focus on Drapery: identify tension points anchored on underlying anatomy and evaluate Hampton's 7 folds (pipe, zigzag, spiral, half-lock, diaper, drop, inert)."
            HamptonRole.LIGHT_SHADOW ->
                "Focus on Light & Shadow: strong 2-value separation, crisp core shadow terminator along the form turn perpendicular to lightDirection, and keeping reflected light darker than halftones."
            HamptonRole.CUSTOM ->
                "Provide a holistic Michael Hampton critique spanning gesture rhythm, landmark alignment, simple 3D forms, and edge/light clarity."
        }

        val scaffoldingGuidance = when (scaffolding) {
            ScaffoldingLevel.GUIDED ->
                "Scaffolding = GUIDED: Be encouraging and step-by-step. Explain the underlying Hampton principle clearly in each card and give concrete observational cues."
            ScaffoldingLevel.REDLINE ->
                "Scaffolding = REDLINE: Be surgical and visual. Supply accurate normalized [0..1] cubic Bezier `redlinePaths` and `landmarkPins` pinpointing exact structural corrections on the canvas."
            ScaffoldingLevel.INVENTION ->
                "Scaffolding = INVENTION: Challenge the artist to push exaggeration, foreshortening, asymmetry, and narrative anticipation without hand-holding."
        }

        val rigGroundTruth = payload.projectedRigJson?.takeIf { it.isNotBlank() }
            ?.let { "Ground-truth projected 3D rig coordinates (normalized [0..1], top-left origin):\n$it" }
            ?: "No projected 3D rig ground-truth JSON attached; estimate normalized [0..1] coordinates directly from the image."

        val telemetryBlock = payload.gestureTelemetryJson?.takeIf { it.isNotBlank() }
            ?.let { "Local stroke telemetry JSON:\n$it" }
            ?: "No local stroke telemetry attached."

        val layerList = payload.includedLayerNames.joinToString(", ").ifBlank { payload.targetRole.displayName }

        return """
            Task: Critique the artist's attached drawing layers (target role: ${payload.targetRole.name}, included layers: [$layerList]).
            The primary image (`targetLayerPng`) shows the target layer(s) to critique; if a second image (`contextLayersPng`) is attached, it provides underlying construction context.

            $roleGuidance
            $scaffoldingGuidance

            $rigGroundTruth
            $telemetryBlock

            Requirements:
            - Set `targetLayerRole` to "${payload.targetRole.name}".
            - Provide at most 3 high-impact `coachingCards` (ordered highest severity first: "high", "medium", or "low").
            - All `redlinePaths` control points (`p0`, `p1`, `p2`, `p3`), `landmarkPins` (`pos`), and `plumbLineX` MUST be normalized [0.0 .. 1.0] with (0, 0) at top-left and (1, 1) at bottom-right, aligned with the ground-truth rig coordinates when provided.
            - Return JSON matching `HamptonCritiqueResponse`.
        """.trimIndent()
    }

    fun inventionPoseSchema(): JsonObject = buildJsonObject {
        put("type", "OBJECT")
        put(
            "properties",
            buildJsonObject {
                put("promptCard", inventionPromptCardSchema())
                put("pose", poseRig3DSchema())
                put("contrappostoNotes", stringSchema())
            },
        )
        put("required", jsonArrayOf("promptCard", "pose", "contrappostoNotes"))
    }

    fun fitWireframeSchema(): JsonObject = buildJsonObject {
        put("type", "OBJECT")
        put(
            "properties",
            buildJsonObject {
                put("pose", poseRig3DSchema())
                put("storyRead", stringSchema())
                put("contrappostoNotes", stringSchema())
            },
        )
        put("required", jsonArrayOf("pose", "storyRead", "contrappostoNotes"))
    }

    fun critiqueResponseSchema(): JsonObject = buildJsonObject {
        put("type", "OBJECT")
        put(
            "properties",
            buildJsonObject {
                put(
                    "targetLayerRole",
                    buildJsonObject {
                        put("type", "STRING")
                        put("enum", JsonArray(HamptonRole.entries.map { JsonPrimitive(it.name) }))
                    },
                )
                put("overallRead", stringSchema())
                put(
                    "coachingCards",
                    buildJsonObject {
                        put("type", "ARRAY")
                        put(
                            "items",
                            buildJsonObject {
                                put("type", "OBJECT")
                                put(
                                    "properties",
                                    buildJsonObject {
                                        put("title", stringSchema())
                                        put("hamptonPrinciple", stringSchema())
                                        put("fix", stringSchema())
                                        put(
                                            "severity",
                                            buildJsonObject {
                                                put("type", "STRING")
                                                put("enum", jsonArrayOf("high", "medium", "low"))
                                            },
                                        )
                                    },
                                )
                                put("required", jsonArrayOf("title", "hamptonPrinciple", "fix", "severity"))
                            },
                        )
                    },
                )
                put(
                    "redlinePaths",
                    buildJsonObject {
                        put("type", "ARRAY")
                        put(
                            "items",
                            buildJsonObject {
                                put("type", "OBJECT")
                                put(
                                    "properties",
                                    buildJsonObject {
                                        put("p0", vec2Schema())
                                        put("p1", vec2Schema())
                                        put("p2", vec2Schema())
                                        put("p3", vec2Schema())
                                        put("label", nullableStringSchema())
                                        put("colorHex", stringSchema())
                                    },
                                )
                                put("required", jsonArrayOf("p0", "p1", "p2", "p3", "colorHex"))
                            },
                        )
                    },
                )
                put(
                    "landmarkPins",
                    buildJsonObject {
                        put("type", "ARRAY")
                        put(
                            "items",
                            buildJsonObject {
                                put("type", "OBJECT")
                                put(
                                    "properties",
                                    buildJsonObject {
                                        put("label", stringSchema())
                                        put("pos", vec2Schema())
                                        put("note", nullableStringSchema())
                                    },
                                )
                                put("required", jsonArrayOf("label", "pos"))
                            },
                        )
                    },
                )
                put(
                    "plumbLineX",
                    buildJsonObject {
                        put("type", "NUMBER")
                        put("nullable", true)
                    },
                )
                put("suggestedDrillId", nullableStringSchema())
            },
        )
        put("required", jsonArrayOf("targetLayerRole", "overallRead", "coachingCards", "redlinePaths", "landmarkPins"))
    }

    fun sketchKeypointsSchema(): JsonObject = buildJsonObject {
        val coreJoints = listOf(
            JointId.CRANIUM,
            JointId.NECK_BASE_C7,
            JointId.THORACIC,
            JointId.PELVIS_ROOT,
            JointId.SHOULDER_L,
            JointId.SHOULDER_R,
            JointId.ELBOW_L,
            JointId.ELBOW_R,
            JointId.WRIST_L,
            JointId.WRIST_R,
            JointId.HIP_L,
            JointId.HIP_R,
            JointId.KNEE_L,
            JointId.KNEE_R,
            JointId.ANKLE_L,
            JointId.ANKLE_R,
        )
        put("type", "OBJECT")
        put(
            "properties",
            buildJsonObject {
                put("cameraYawDeg", numberSchema())
                put("cameraPitchDeg", numberSchema())
                put("horizonNormalizedY", numberSchema())
                put(
                    "keypoints",
                    buildJsonObject {
                        put("type", "OBJECT")
                        put(
                            "properties",
                            buildJsonObject {
                                for (joint in coreJoints) {
                                    put(joint.name, detectedKeypointSchema())
                                }
                            },
                        )
                    },
                )
                put("storyRead", stringSchema())
                put("proportionNotes", stringSchema())
            },
        )
        put("required", jsonArrayOf("cameraYawDeg", "cameraPitchDeg", "horizonNormalizedY", "keypoints", "storyRead", "proportionNotes"))
    }

    private fun detectedKeypointSchema(): JsonObject = buildJsonObject {
        put("type", "OBJECT")
        put(
            "properties",
            buildJsonObject {
                put("x", numberSchema())
                put("y", numberSchema())
                put("depthHint", numberSchema())
                put("confidence", numberSchema())
            },
        )
        put("required", jsonArrayOf("x", "y", "depthHint", "confidence"))
    }

    private fun inventionPromptCardSchema(): JsonObject = buildJsonObject {
        put("type", "OBJECT")
        put(
            "properties",
            buildJsonObject {
                put("title", stringSchema())
                put("actionVerb", stringSchema())
                put("weightShift", stringSchema())
                put("anticipationCue", stringSchema())
                put("cameraHint", stringSchema())
                put("lightHint", stringSchema())
            },
        )
        put("required", jsonArrayOf("title", "actionVerb", "weightShift", "anticipationCue", "cameraHint", "lightHint"))
    }

    private fun poseRig3DSchema(): JsonObject = buildJsonObject {
        put("type", "OBJECT")
        put(
            "properties",
            buildJsonObject {
                put("characterId", stringSchema())
                put("rootPosition", vec3Schema())
                put(
                    "jointRotations",
                    buildJsonObject {
                        put("type", "OBJECT")
                        put(
                            "properties",
                            buildJsonObject {
                                for (joint in JointId.entries) {
                                    put(joint.name, eulerAnglesSchema())
                                }
                            },
                        )
                    },
                )
                put(
                    "camera",
                    buildJsonObject {
                        put("type", "OBJECT")
                        put(
                            "properties",
                            buildJsonObject {
                                put("yawDeg", numberSchema())
                                put("pitchDeg", numberSchema())
                                put("distance", numberSchema())
                                put("fovDeg", numberSchema())
                                put("targetY", numberSchema())
                                put("horizonNormalizedY", numberSchema())
                            },
                        )
                        put("required", jsonArrayOf("yawDeg", "pitchDeg", "distance", "fovDeg", "targetY", "horizonNormalizedY"))
                    },
                )
                put("lightDirection", vec3Schema())
            },
        )
        put("required", jsonArrayOf("characterId", "rootPosition", "jointRotations", "camera", "lightDirection"))
    }

    private fun eulerAnglesSchema(): JsonObject = buildJsonObject {
        put("type", "OBJECT")
        put(
            "properties",
            buildJsonObject {
                put("pitchDeg", numberSchema())
                put("yawDeg", numberSchema())
                put("rollDeg", numberSchema())
            },
        )
        put("required", jsonArrayOf("pitchDeg", "yawDeg", "rollDeg"))
    }

    private fun vec2Schema(): JsonObject = buildJsonObject {
        put("type", "OBJECT")
        put(
            "properties",
            buildJsonObject {
                put("x", numberSchema())
                put("y", numberSchema())
            },
        )
        put("required", jsonArrayOf("x", "y"))
    }

    private fun vec3Schema(): JsonObject = buildJsonObject {
        put("type", "OBJECT")
        put(
            "properties",
            buildJsonObject {
                put("x", numberSchema())
                put("y", numberSchema())
                put("z", numberSchema())
            },
        )
        put("required", jsonArrayOf("x", "y", "z"))
    }

    private fun stringSchema(): JsonObject = buildJsonObject { put("type", "STRING") }

    private fun nullableStringSchema(): JsonObject = buildJsonObject {
        put("type", "STRING")
        put("nullable", true)
    }

    private fun numberSchema(): JsonObject = buildJsonObject { put("type", "NUMBER") }

    private fun jsonArrayOf(vararg items: String): JsonArray =
        JsonArray(items.map { JsonPrimitive(it) })
}
