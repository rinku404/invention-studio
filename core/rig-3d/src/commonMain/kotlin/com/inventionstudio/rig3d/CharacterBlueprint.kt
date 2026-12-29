package com.inventionstudio.rig3d

import kotlinx.serialization.Serializable

/**
 * 25 Hampton anatomical joints forming a single tree rooted at [PELVIS_ROOT].
 * Coordinate convention: right-handed Y-up, character facing +Z, character's left is +X.
 */
@Serializable
enum class JointId(
    val parent: JointId?,
    val isLeftSide: Boolean = false,
    val isRightSide: Boolean = false
) {
    PELVIS_ROOT(null),
    LUMBAR(PELVIS_ROOT),
    THORACIC(LUMBAR),
    NECK_BASE_C7(THORACIC),
    PIT_OF_NECK(THORACIC),
    CRANIUM(NECK_BASE_C7),
    JAW_TIP(CRANIUM),

    CLAVICLE_L(PIT_OF_NECK, isLeftSide = true),
    CLAVICLE_R(PIT_OF_NECK, isRightSide = true),
    SHOULDER_L(CLAVICLE_L, isLeftSide = true),
    SHOULDER_R(CLAVICLE_R, isRightSide = true),
    ELBOW_L(SHOULDER_L, isLeftSide = true),
    ELBOW_R(SHOULDER_R, isRightSide = true),
    WRIST_L(ELBOW_L, isLeftSide = true),
    WRIST_R(ELBOW_R, isRightSide = true),
    HAND_TIP_L(WRIST_L, isLeftSide = true),
    HAND_TIP_R(WRIST_R, isRightSide = true),

    HIP_L(PELVIS_ROOT, isLeftSide = true),
    HIP_R(PELVIS_ROOT, isRightSide = true),
    KNEE_L(HIP_L, isLeftSide = true),
    KNEE_R(HIP_R, isRightSide = true),
    ANKLE_L(KNEE_L, isLeftSide = true),
    ANKLE_R(KNEE_R, isRightSide = true),
    FOOT_TIP_L(ANKLE_L, isLeftSide = true),
    FOOT_TIP_R(ANKLE_R, isRightSide = true);

    val isRoot: Boolean get() = parent == null
}

/**
 * Anatomical bones connecting parent -> child joints.
 */
@Serializable
enum class BoneId(
    val parent: JointId,
    val child: JointId,
    val isStructuralOffset: Boolean = false
) {
    SPINE_LUMBAR(JointId.PELVIS_ROOT, JointId.LUMBAR),
    SPINE_THORACIC(JointId.LUMBAR, JointId.THORACIC),
    THORAX_TO_C7(JointId.THORACIC, JointId.NECK_BASE_C7, isStructuralOffset = true),
    THORAX_TO_PIT(JointId.THORACIC, JointId.PIT_OF_NECK, isStructuralOffset = true),
    NECK(JointId.NECK_BASE_C7, JointId.CRANIUM),
    HEAD_JAW(JointId.CRANIUM, JointId.JAW_TIP, isStructuralOffset = true),

    CLAVICLE_INNER_L(JointId.PIT_OF_NECK, JointId.CLAVICLE_L, isStructuralOffset = true),
    CLAVICLE_L(JointId.CLAVICLE_L, JointId.SHOULDER_L),
    UPPER_ARM_L(JointId.SHOULDER_L, JointId.ELBOW_L),
    FOREARM_L(JointId.ELBOW_L, JointId.WRIST_L),
    HAND_L(JointId.WRIST_L, JointId.HAND_TIP_L),

    CLAVICLE_INNER_R(JointId.PIT_OF_NECK, JointId.CLAVICLE_R, isStructuralOffset = true),
    CLAVICLE_R(JointId.CLAVICLE_R, JointId.SHOULDER_R),
    UPPER_ARM_R(JointId.SHOULDER_R, JointId.ELBOW_R),
    FOREARM_R(JointId.ELBOW_R, JointId.WRIST_R),
    HAND_R(JointId.WRIST_R, JointId.HAND_TIP_R),

    PELVIS_HIP_L(JointId.PELVIS_ROOT, JointId.HIP_L, isStructuralOffset = true),
    THIGH_L(JointId.HIP_L, JointId.KNEE_L),
    SHIN_L(JointId.KNEE_L, JointId.ANKLE_L),
    FOOT_L(JointId.ANKLE_L, JointId.FOOT_TIP_L),

    PELVIS_HIP_R(JointId.PELVIS_ROOT, JointId.HIP_R, isStructuralOffset = true),
    THIGH_R(JointId.HIP_R, JointId.KNEE_R),
    SHIN_R(JointId.KNEE_R, JointId.ANKLE_R),
    FOOT_R(JointId.ANKLE_R, JointId.FOOT_TIP_R);

    companion object {
        private val byChild: Map<JointId, BoneId> = entries.associateBy { it.child }

        fun forChild(jointId: JointId): BoneId? = byChild[jointId]
    }
}

/**
 * Parametric Hampton figure proportions in head-height units (1.0f = 1 cranial head height).
 */
@Serializable
data class CharacterDimensions(
    val headHeightUnits: Float = 7.5f,
    val shoulderWidthHeads: Float = 1.95f,
    val ribcageHeight: Float = 1.40f,
    val ribcageWidth: Float = 1.25f,
    val ribcageDepth: Float = 0.85f,
    val waistGap: Float = 0.40f,
    val pelvisHeight: Float = 0.85f,
    val pelvisWidth: Float = 1.15f,
    val pelvisDepth: Float = 0.78f,
    val upperArm: Float = 1.35f,
    val forearm: Float = 1.10f,
    val hand: Float = 0.72f,
    val thigh: Float = 1.65f,
    val shin: Float = 1.60f,
    val foot: Float = 1.00f,
    val deltoidMass: Float = 0.50f,
    val pectoralMass: Float = 0.45f,
    val trapeziusMass: Float = 0.40f,
    val gluteMass: Float = 0.45f,
    val calfMass: Float = 0.45f,
    val jawTaper: Float = 0.50f
) {
    fun coerced(): CharacterDimensions = copy(
        headHeightUnits = headHeightUnits.coerceIn(6.0f, 8.5f),
        shoulderWidthHeads = shoulderWidthHeads.coerceIn(1.3f, 2.8f),
        ribcageHeight = ribcageHeight.coerceIn(0.9f, 2.0f),
        ribcageWidth = ribcageWidth.coerceIn(0.8f, 1.9f),
        ribcageDepth = ribcageDepth.coerceIn(0.55f, 1.3f),
        waistGap = waistGap.coerceIn(0.15f, 0.8f),
        pelvisHeight = pelvisHeight.coerceIn(0.55f, 1.3f),
        pelvisWidth = pelvisWidth.coerceIn(0.8f, 1.6f),
        pelvisDepth = pelvisDepth.coerceIn(0.5f, 1.2f),
        upperArm = upperArm.coerceIn(0.9f, 1.8f),
        forearm = forearm.coerceIn(0.75f, 1.5f),
        hand = hand.coerceIn(0.5f, 1.0f),
        thigh = thigh.coerceIn(1.0f, 2.4f),
        shin = shin.coerceIn(1.0f, 2.4f),
        foot = foot.coerceIn(0.65f, 1.3f),
        deltoidMass = deltoidMass.coerceIn(0f, 1f),
        pectoralMass = pectoralMass.coerceIn(0f, 1f),
        trapeziusMass = trapeziusMass.coerceIn(0f, 1f),
        gluteMass = gluteMass.coerceIn(0f, 1f),
        calfMass = calfMass.coerceIn(0f, 1f),
        jawTaper = jawTaper.coerceIn(0f, 1f)
    )
}

@Serializable
data class CharacterBlueprint(
    val id: String,
    val name: String,
    val dimensions: CharacterDimensions
)

object CharacterPresets {
    val Natural75 = CharacterBlueprint(
        id = "natural_75",
        name = "Natural (7.5 Heads)",
        dimensions = CharacterDimensions(
            headHeightUnits = 7.5f,
            shoulderWidthHeads = 1.95f,
            ribcageHeight = 1.40f,
            ribcageWidth = 1.25f,
            ribcageDepth = 0.85f,
            waistGap = 0.40f,
            pelvisHeight = 0.85f,
            pelvisWidth = 1.15f,
            pelvisDepth = 0.78f,
            upperArm = 1.35f,
            forearm = 1.10f,
            hand = 0.72f,
            thigh = 1.65f,
            shin = 1.60f,
            foot = 1.00f,
            deltoidMass = 0.45f,
            pectoralMass = 0.40f,
            trapeziusMass = 0.35f,
            gluteMass = 0.45f,
            calfMass = 0.45f,
            jawTaper = 0.50f
        )
    )

    val Heroic80 = CharacterBlueprint(
        id = "heroic_80",
        name = "Heroic (8.0 Heads)",
        dimensions = CharacterDimensions(
            headHeightUnits = 8.0f,
            shoulderWidthHeads = 2.25f,
            ribcageHeight = 1.48f,
            ribcageWidth = 1.42f,
            ribcageDepth = 0.94f,
            waistGap = 0.40f,
            pelvisHeight = 0.88f,
            pelvisWidth = 1.18f,
            pelvisDepth = 0.82f,
            upperArm = 1.45f,
            forearm = 1.18f,
            hand = 0.76f,
            thigh = 1.85f,
            shin = 1.78f,
            foot = 1.05f,
            deltoidMass = 0.80f,
            pectoralMass = 0.78f,
            trapeziusMass = 0.72f,
            gluteMass = 0.65f,
            calfMass = 0.68f,
            jawTaper = 0.30f
        )
    )

    val Stylized65 = CharacterBlueprint(
        id = "stylized_65",
        name = "Stylized (6.5 Heads)",
        dimensions = CharacterDimensions(
            headHeightUnits = 6.5f,
            shoulderWidthHeads = 1.75f,
            ribcageHeight = 1.22f,
            ribcageWidth = 1.12f,
            ribcageDepth = 0.78f,
            waistGap = 0.32f,
            pelvisHeight = 0.75f,
            pelvisWidth = 1.08f,
            pelvisDepth = 0.74f,
            upperArm = 1.18f,
            forearm = 0.96f,
            hand = 0.68f,
            thigh = 1.38f,
            shin = 1.32f,
            foot = 0.90f,
            deltoidMass = 0.30f,
            pectoralMass = 0.30f,
            trapeziusMass = 0.25f,
            gluteMass = 0.45f,
            calfMass = 0.38f,
            jawTaper = 0.72f
        )
    )

    val all: List<CharacterBlueprint> = listOf(Natural75, Heroic80, Stylized65)

    fun byId(id: String): CharacterBlueprint? = all.firstOrNull { it.id == id }
}
