package com.inventionstudio.compose

import com.inventionstudio.rig3d.CameraSpec
import com.inventionstudio.rig3d.EulerAngles
import com.inventionstudio.rig3d.JointWorldFrame
import com.inventionstudio.rig3d.OrbitCamera
import com.inventionstudio.rig3d.RAD_TO_DEG
import com.inventionstudio.rig3d.Vec2
import com.inventionstudio.rig3d.Vec3
import kotlin.math.asin
import kotlin.math.atan2

/**
 * Resolved 3D world-space coordinate frame of a Fusion 360-style Child Sketch Plane.
 * Every stroke `(u, v)` stored on the plane lives at:
 * `origin + (right * u + up * v) * scale`.
 */
data class SketchPlaneWorldFrame(
    val jointPosition: Vec3,
    val origin: Vec3,
    val right: Vec3,
    val up: Vec3,
    val normal: Vec3,
    val scale: Float,
) {
    fun uvToWorld(u: Float, v: Float): Vec3 =
        origin + right * (u * scale) + up * (v * scale)

    fun worldToUV(worldPoint: Vec3): Vec2 {
        val delta = worldPoint - origin
        val invS = if (scale > 1e-4f) 1f / scale else 1f
        return Vec2(
            x = delta.dot(right) * invS,
            y = delta.dot(up) * invS,
        )
    }
}

object SketchPlaneEngine {

    /** Half-width and half-height of the visual Fusion 360 construction plane guide frame (in plane UV units). */
    const val PLANE_GUIDE_HALF_W = 0.85f
    const val PLANE_GUIDE_HALF_H = 0.85f

    fun computePlaneWorldFrame(
        sketch: ChildSketchPlaneItem,
        jointFrame: JointWorldFrame,
    ): SketchPlaneWorldFrame {
        val relQuat = sketch.relRot.toQuat()
        fun localToWorldDir(v: Vec3): Vec3 {
            val r = relQuat.rotate(v)
            return jointFrame.localDirToWorld(r)
        }
        val origin = jointFrame.localPointToWorld(sketch.relPos)
        val right = localToWorldDir(Vec3.RIGHT)
        val up = localToWorldDir(Vec3.UP)
        val normal = localToWorldDir(Vec3.FORWARD)
        return SketchPlaneWorldFrame(
            jointPosition = jointFrame.position,
            origin = origin,
            right = right,
            up = up,
            normal = normal,
            scale = (sketch.relScale * jointFrame.scale).coerceIn(0.15f, 5f),
        )
    }

    /**
     * Intersects the 3D ray through normalized screen coordinate [normalized2D] with the sketch plane
     * and returns flat local `(u, v)` coordinates on that plane.
     */
    fun screenToPlaneUV(
        normalized2D: Vec2,
        plane: SketchPlaneWorldFrame,
        camera: OrbitCamera,
    ): Vec2? {
        val hitWorld = camera.intersectPlane(normalized2D, plane.origin, plane.normal) ?: return null
        return plane.worldToUV(hitWorld)
    }

    /**
     * Fusion 360 "Look At Plane": computes the exact [CameraSpec] (including `rollDeg`!)
     * looking perpendicular & upright head-on at [plane], so the sketch snaps 100% flat for drawing!
     */
    fun computeLookAtPlaneCamera(plane: SketchPlaneWorldFrame): CameraSpec {
        val n = plane.normal.normalized()
        val yawDeg = atan2(n.x, n.z) * RAD_TO_DEG
        val pitchDeg = asin(n.y.coerceIn(-0.98f, 0.98f)) * RAD_TO_DEG

        // Compute camera roll so plane.up aligns vertically upright on screen even for tilted heads/limbs!
        val unrolledCam = OrbitCamera(
            yawDeg = yawDeg,
            pitchDeg = pitchDeg,
            distance = (5.0f * plane.scale).coerceIn(2.6f, 14f),
            fovDeg = 38f,
            targetY = plane.origin.y,
            targetX = plane.origin.x,
            targetZ = plane.origin.z,
            rollDeg = 0f,
        )
        val upDotUp = plane.up.dot(unrolledCam.camUp)
        val upDotRight = plane.up.dot(unrolledCam.camRight)
        val rollDeg = atan2(upDotRight, upDotUp) * RAD_TO_DEG

        return CameraSpec(
            yawDeg = yawDeg,
            pitchDeg = pitchDeg,
            distance = (5.0f * plane.scale).coerceIn(2.6f, 14f),
            fovDeg = 38f,
            targetX = plane.origin.x,
            targetY = plane.origin.y,
            targetZ = plane.origin.z,
            horizonNormalizedY = 0.5f,
            rollDeg = rollDeg,
        )
    }

    /**
     * "From View" Custom Plane Orientation: converts the current [camera] viewing direction
     * into custom relative [EulerAngles] inside [jointFrame]'s local coordinate space.
     */
    fun alignPlaneRotationToCamera(
        jointFrame: JointWorldFrame,
        camera: OrbitCamera,
    ): EulerAngles {
        // Plane normal should face back toward the camera eye (-camForward)
        val targetNormalWorld = (-camera.camForward).normalized()
        val lx = targetNormalWorld.dot(jointFrame.right)
        val ly = targetNormalWorld.dot(jointFrame.up)
        val lz = targetNormalWorld.dot(jointFrame.forward)
        val yawDeg = atan2(lx, lz) * RAD_TO_DEG
        val pitchDeg = -asin(ly.coerceIn(-0.98f, 0.98f)) * RAD_TO_DEG
        return EulerAngles(
            pitchDeg = pitchDeg.coerceIn(-85f, 85f),
            yawDeg = yawDeg,
            rollDeg = 0f,
        )
    }
}
