package com.inventionstudio.storage

import com.inventionstudio.canvas.DrawingLayer
import com.inventionstudio.rig3d.PoseRig3D
import kotlinx.serialization.Serializable

/**
 * Full persisted studio project containing character reference, 3D pose/camera/light state,
 * and packed vector stroke layers.
 */
@Serializable
data class HamptonProject(
    val id: String,
    val title: String,
    val updatedAtMs: Long,
    val characterId: String,
    val pose: PoseRig3D,
    val layers: List<DrawingLayer>,
    val activeLayerId: String,
    val activePrompt: String? = null,
) {
    fun toSummary(): ProjectSummary = ProjectSummary(
        id = id,
        title = title,
        updatedAtMs = updatedAtMs,
        characterId = characterId,
        layerCount = layers.size,
    )
}

/**
 * Lightweight project metadata for gallery/browser listings without loading full stroke arrays.
 */
@Serializable
data class ProjectSummary(
    val id: String,
    val title: String,
    val updatedAtMs: Long,
    val characterId: String,
    val layerCount: Int,
)
