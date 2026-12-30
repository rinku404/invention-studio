package com.inventionstudio.rig3d

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

const val DEG_TO_RAD: Float = (PI / 180.0).toFloat()
const val RAD_TO_DEG: Float = (180.0 / PI).toFloat()

@Serializable
data class Vec2(
    val x: Float = 0f,
    val y: Float = 0f
) {
    operator fun plus(other: Vec2): Vec2 = Vec2(x + other.x, y + other.y)
    operator fun minus(other: Vec2): Vec2 = Vec2(x - other.x, y - other.y)
    operator fun times(scalar: Float): Vec2 = Vec2(x * scalar, y * scalar)
    operator fun div(scalar: Float): Vec2 = Vec2(x / scalar, y / scalar)
    operator fun unaryMinus(): Vec2 = Vec2(-x, -y)

    fun dot(other: Vec2): Float = x * other.x + y * other.y
    fun cross(other: Vec2): Float = x * other.y - y * other.x
    fun lengthSquared(): Float = x * x + y * y
    fun length(): Float = sqrt(lengthSquared())

    fun normalized(): Vec2 {
        val len = length()
        return if (len > 1e-6f) Vec2(x / len, y / len) else ZERO
    }

    fun distanceTo(other: Vec2): Float = (other - this).length()

    fun lerp(other: Vec2, t: Float): Vec2 = Vec2(
        x + (other.x - x) * t,
        y + (other.y - y) * t
    )

    fun isFinite(): Boolean = x.isFinite() && y.isFinite()

    companion object {
        val ZERO = Vec2(0f, 0f)
        val UNIT_X = Vec2(1f, 0f)
        val UNIT_Y = Vec2(0f, 1f)
    }
}

@Serializable
data class Vec3(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f
) {
    operator fun plus(other: Vec3): Vec3 = Vec3(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: Vec3): Vec3 = Vec3(x - other.x, y - other.y, z - other.z)
    operator fun times(scalar: Float): Vec3 = Vec3(x * scalar, y * scalar, z * scalar)
    operator fun div(scalar: Float): Vec3 = Vec3(x / scalar, y / scalar, z / scalar)
    operator fun unaryMinus(): Vec3 = Vec3(-x, -y, -z)

    fun dot(other: Vec3): Float = x * other.x + y * other.y + z * other.z

    fun cross(other: Vec3): Vec3 = Vec3(
        y * other.z - z * other.y,
        z * other.x - x * other.z,
        x * other.y - y * other.x
    )

    fun lengthSquared(): Float = x * x + y * y + z * z
    fun length(): Float = sqrt(lengthSquared())

    fun normalized(): Vec3 {
        val len = length()
        return if (len > 1e-6f) Vec3(x / len, y / len, z / len) else ZERO
    }

    fun normalizedOr(fallback: Vec3): Vec3 {
        val len = length()
        return if (len > 1e-6f) Vec3(x / len, y / len, z / len) else fallback
    }

    fun distanceTo(other: Vec3): Float = (other - this).length()

    fun lerp(other: Vec3, t: Float): Vec3 = Vec3(
        x + (other.x - x) * t,
        y + (other.y - y) * t,
        z + (other.z - z) * t
    )

    fun projectOnPlane(planeNormal: Vec3): Vec3 {
        val n = planeNormal.normalized()
        return this - n * this.dot(n)
    }

    fun isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()

    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val UNIT_X = Vec3(1f, 0f, 0f)
        val UNIT_Y = Vec3(0f, 1f, 0f)
        val UNIT_Z = Vec3(0f, 0f, 1f)
        val UP = UNIT_Y
        val RIGHT = UNIT_X
        val FORWARD = UNIT_Z
    }
}

/**
 * Intrinsic Y-X-Z Euler angles in degrees:
 * - [pitchDeg]: rotation around X axis
 * - [yawDeg]: rotation around Y axis
 * - [rollDeg]: rotation around Z axis
 */
@Serializable
data class EulerAngles(
    val pitchDeg: Float = 0f,
    val yawDeg: Float = 0f,
    val rollDeg: Float = 0f
) {
    fun toQuat(): Quat = Quat.fromEuler(this)

    companion object {
        val ZERO = EulerAngles(0f, 0f, 0f)
    }
}

@Serializable
data class Quat(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val w: Float = 1f
) {
    operator fun times(other: Quat): Quat = Quat(
        x = w * other.x + x * other.w + y * other.z - z * other.y,
        y = w * other.y - x * other.z + y * other.w + z * other.x,
        z = w * other.z + x * other.y - y * other.x + z * other.w,
        w = w * other.w - x * other.x - y * other.y - z * other.z
    )

    fun conjugate(): Quat = Quat(-x, -y, -z, w)

    fun dot(other: Quat): Float = x * other.x + y * other.y + z * other.z + w * other.w

    fun normalized(): Quat {
        val len = sqrt(x * x + y * y + z * z + w * w)
        return if (len > 1e-6f) Quat(x / len, y / len, z / len, w / len) else IDENTITY
    }

    fun rotate(v: Vec3): Vec3 {
        // q * (v, 0) * q^-1 optimized without allocating intermediate Quats
        val qx = x
        val qy = y
        val qz = z
        val qw = w
        val tx = 2f * (qy * v.z - qz * v.y)
        val ty = 2f * (qz * v.x - qx * v.z)
        val tz = 2f * (qx * v.y - qy * v.x)
        return Vec3(
            v.x + qw * tx + (qy * tz - qz * ty),
            v.y + qw * ty + (qz * tx - qx * tz),
            v.z + qw * tz + (qx * ty - qy * tx)
        )
    }

    fun slerp(other: Quat, t: Float): Quat {
        var dot = this.dot(other)
        var target = other
        if (dot < 0f) {
            dot = -dot
            target = Quat(-other.x, -other.y, -other.z, -other.w)
        }
        if (dot > 0.9995f) {
            return Quat(
                x + (target.x - x) * t,
                y + (target.y - y) * t,
                z + (target.z - z) * t,
                w + (target.w - w) * t
            ).normalized()
        }
        val theta0 = acos(dot.coerceIn(-1f, 1f))
        val theta = theta0 * t
        val sinTheta = sin(theta)
        val sinTheta0 = sin(theta0)
        val s0 = cos(theta) - dot * sinTheta / sinTheta0
        val s1 = sinTheta / sinTheta0
        return Quat(
            s0 * x + s1 * target.x,
            s0 * y + s1 * target.y,
            s0 * z + s1 * target.z,
            s0 * w + s1 * target.w
        ).normalized()
    }

    /**
     * Converts quaternion back to intrinsic Y-X-Z EulerAngles in degrees.
     */
    fun toEuler(): EulerAngles {
        val n = normalized()
        val nx = n.x
        val ny = n.y
        val nz = n.z
        val nw = n.w

        val sinPitch = (-2f * (ny * nz - nw * nx)).coerceIn(-1f, 1f)
        val pitchRad = asin(sinPitch)
        val yawRad: Float
        val rollRad: Float

        if (abs(sinPitch) < 0.9999f) {
            yawRad = atan2(2f * (nx * nz + nw * ny), 1f - 2f * (nx * nx + ny * ny))
            rollRad = atan2(2f * (nx * ny + nw * nz), 1f - 2f * (nx * nx + nz * nz))
        } else {
            rollRad = 0f
            yawRad = atan2(-2f * (nx * nz - nw * ny), 1f - 2f * (ny * ny + nz * nz))
        }

        return EulerAngles(
            pitchDeg = pitchRad * RAD_TO_DEG,
            yawDeg = yawRad * RAD_TO_DEG,
            rollDeg = rollRad * RAD_TO_DEG
        )
    }

    fun toMat4(): Mat4 {
        val n = normalized()
        val xx = n.x * n.x
        val yy = n.y * n.y
        val zz = n.z * n.z
        val xy = n.x * n.y
        val xz = n.x * n.z
        val yz = n.y * n.z
        val wx = n.w * n.x
        val wy = n.w * n.y
        val wz = n.w * n.z

        return Mat4(
            floatArrayOf(
                1f - 2f * (yy + zz), 2f * (xy + wz), 2f * (xz - wy), 0f,
                2f * (xy - wz), 1f - 2f * (xx + zz), 2f * (yz + wx), 0f,
                2f * (xz + wy), 2f * (yz - wx), 1f - 2f * (xx + yy), 0f,
                0f, 0f, 0f, 1f
            )
        )
    }

    companion object {
        val IDENTITY = Quat(0f, 0f, 0f, 1f)

        fun fromAxisAngle(axis: Vec3, angleDeg: Float): Quat {
            val n = axis.normalized()
            if (n.lengthSquared() < 1e-8f) return IDENTITY
            val half = angleDeg * DEG_TO_RAD * 0.5f
            val s = sin(half)
            return Quat(n.x * s, n.y * s, n.z * s, cos(half)).normalized()
        }

        fun fromEuler(euler: EulerAngles): Quat {
            val hy = euler.yawDeg * DEG_TO_RAD * 0.5f
            val hx = euler.pitchDeg * DEG_TO_RAD * 0.5f
            val hz = euler.rollDeg * DEG_TO_RAD * 0.5f

            val cy = cos(hy)
            val sy = sin(hy)
            val cx = cos(hx)
            val sx = sin(hx)
            val cz = cos(hz)
            val sz = sin(hz)

            return Quat(
                x = cy * sx * cz + sy * cx * sz,
                y = -cy * sx * sz + sy * cx * cz,
                z = cy * cx * sz - sy * sx * cz,
                w = cy * cx * cz + sy * sx * sz
            ).normalized()
        }

        fun fromToRotation(from: Vec3, to: Vec3): Quat {
            val f = from.normalized()
            val t = to.normalized()
            if (f.lengthSquared() < 1e-8f || t.lengthSquared() < 1e-8f) return IDENTITY
            val d = f.dot(t)
            if (d > 0.99999f) return IDENTITY
            if (d < -0.99999f) {
                var ortho = Vec3.UNIT_X.cross(f)
                if (ortho.lengthSquared() < 1e-5f) ortho = Vec3.UNIT_Y.cross(f)
                return fromAxisAngle(ortho.normalized(), 180f)
            }
            val c = f.cross(t)
            val s = sqrt((1f + d) * 2f)
            val invS = 1f / s
            return Quat(c.x * invS, c.y * invS, c.z * invS, s * 0.5f).normalized()
        }

        /**
         * Creates a rotation whose local +Z aligns with [forward] and local +Y aligns closely with [up].
         */
        fun lookRotation(forward: Vec3, up: Vec3 = Vec3.UP): Quat {
            val f = forward.normalized()
            if (f.lengthSquared() < 1e-8f) return IDENTITY
            var r = up.cross(f)
            if (r.lengthSquared() < 1e-6f) {
                r = Vec3.UNIT_X.cross(f)
                if (r.lengthSquared() < 1e-6f) r = Vec3.UNIT_Z.cross(f)
            }
            r = r.normalized()
            val u = f.cross(r).normalized()

            val m00 = r.x; val m01 = u.x; val m02 = f.x
            val m10 = r.y; val m11 = u.y; val m12 = f.y
            val m20 = r.z; val m21 = u.z; val m22 = f.z

            val trace = m00 + m11 + m22
            return if (trace > 0f) {
                val s = sqrt(trace + 1f) * 2f
                Quat((m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s, 0.25f * s)
            } else if (m00 > m11 && m00 > m22) {
                val s = sqrt(1f + m00 - m11 - m22) * 2f
                Quat(0.25f * s, (m01 + m10) / s, (m02 + m20) / s, (m21 - m12) / s)
            } else if (m11 > m22) {
                val s = sqrt(1f + m11 - m00 - m22) * 2f
                Quat((m01 + m10) / s, 0.25f * s, (m12 + m21) / s, (m02 - m20) / s)
            } else {
                val s = sqrt(1f + m22 - m00 - m11) * 2f
                Quat((m02 + m20) / s, (m12 + m21) / s, 0.25f * s, (m10 - m01) / s)
            }.normalized()
        }
    }
}

/**
 * Column-major 4x4 transformation matrix.
 */
class Mat4 internal constructor(val m: FloatArray) {

    init {
        require(m.size == 16) { "Mat4 requires exactly 16 elements." }
    }

    operator fun get(row: Int, col: Int): Float = m[col * 4 + row]

    operator fun times(other: Mat4): Mat4 {
        val out = FloatArray(16)
        val a = this.m
        val b = other.m
        for (col in 0 until 4) {
            val c4 = col * 4
            val b0 = b[c4]
            val b1 = b[c4 + 1]
            val b2 = b[c4 + 2]
            val b3 = b[c4 + 3]
            out[c4] = a[0] * b0 + a[4] * b1 + a[8] * b2 + a[12] * b3
            out[c4 + 1] = a[1] * b0 + a[5] * b1 + a[9] * b2 + a[13] * b3
            out[c4 + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3
            out[c4 + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3
        }
        return Mat4(out)
    }

    fun transformPoint(p: Vec3): Vec3 {
        val x = m[0] * p.x + m[4] * p.y + m[8] * p.z + m[12]
        val y = m[1] * p.x + m[5] * p.y + m[9] * p.z + m[13]
        val z = m[2] * p.x + m[6] * p.y + m[10] * p.z + m[14]
        val w = m[3] * p.x + m[7] * p.y + m[11] * p.z + m[15]
        return if (abs(w) > 1e-6f && abs(w - 1f) > 1e-6f) {
            Vec3(x / w, y / w, z / w)
        } else {
            Vec3(x, y, z)
        }
    }

    fun transformDirection(d: Vec3): Vec3 = Vec3(
        m[0] * d.x + m[4] * d.y + m[8] * d.z,
        m[1] * d.x + m[5] * d.y + m[9] * d.z,
        m[2] * d.x + m[6] * d.y + m[10] * d.z
    )

    fun inverse(): Mat4 {
        val inv = FloatArray(16)
        inv[0] = m[5] * m[10] * m[15] - m[5] * m[11] * m[14] - m[9] * m[6] * m[15] + m[9] * m[7] * m[14] + m[13] * m[6] * m[11] - m[13] * m[7] * m[10]
        inv[4] = -m[4] * m[10] * m[15] + m[4] * m[11] * m[14] + m[8] * m[6] * m[15] - m[8] * m[7] * m[14] - m[12] * m[6] * m[11] + m[12] * m[7] * m[10]
        inv[8] = m[4] * m[9] * m[15] - m[4] * m[11] * m[13] - m[8] * m[5] * m[15] + m[8] * m[7] * m[13] + m[12] * m[5] * m[11] - m[12] * m[7] * m[9]
        inv[12] = -m[4] * m[9] * m[14] + m[4] * m[10] * m[13] + m[8] * m[5] * m[14] - m[8] * m[6] * m[13] - m[12] * m[5] * m[10] + m[12] * m[6] * m[9]

        inv[1] = -m[1] * m[10] * m[15] + m[1] * m[11] * m[14] + m[9] * m[2] * m[15] - m[9] * m[3] * m[14] - m[13] * m[2] * m[11] + m[13] * m[3] * m[10]
        inv[5] = m[0] * m[10] * m[15] - m[0] * m[11] * m[14] - m[8] * m[2] * m[15] + m[8] * m[3] * m[14] + m[12] * m[2] * m[11] - m[12] * m[3] * m[10]
        inv[9] = -m[0] * m[9] * m[15] + m[0] * m[11] * m[13] + m[8] * m[1] * m[15] - m[8] * m[3] * m[13] - m[12] * m[1] * m[11] + m[12] * m[3] * m[9]
        inv[13] = m[0] * m[9] * m[14] - m[0] * m[10] * m[13] - m[8] * m[1] * m[14] + m[8] * m[2] * m[13] + m[12] * m[1] * m[10] - m[12] * m[2] * m[9]

        inv[2] = m[1] * m[6] * m[15] - m[1] * m[7] * m[14] - m[5] * m[2] * m[15] + m[5] * m[3] * m[14] + m[13] * m[2] * m[7] - m[13] * m[3] * m[6]
        inv[6] = -m[0] * m[6] * m[15] + m[0] * m[7] * m[14] + m[4] * m[2] * m[15] - m[4] * m[3] * m[14] - m[12] * m[2] * m[7] + m[12] * m[3] * m[6]
        inv[10] = m[0] * m[5] * m[15] - m[0] * m[7] * m[13] - m[4] * m[1] * m[15] + m[4] * m[3] * m[13] + m[12] * m[1] * m[7] - m[12] * m[3] * m[5]
        inv[14] = -m[0] * m[5] * m[14] + m[0] * m[6] * m[13] + m[4] * m[1] * m[14] - m[4] * m[2] * m[13] - m[12] * m[1] * m[6] + m[12] * m[2] * m[5]

        inv[3] = -m[1] * m[6] * m[11] + m[1] * m[7] * m[10] + m[5] * m[2] * m[11] - m[5] * m[3] * m[10] - m[9] * m[2] * m[7] + m[9] * m[3] * m[6]
        inv[7] = m[0] * m[6] * m[11] - m[0] * m[7] * m[10] - m[4] * m[2] * m[11] + m[4] * m[3] * m[10] + m[8] * m[2] * m[7] - m[8] * m[3] * m[6]
        inv[11] = -m[0] * m[5] * m[11] + m[0] * m[7] * m[9] + m[4] * m[1] * m[11] - m[4] * m[3] * m[9] - m[8] * m[1] * m[7] + m[8] * m[3] * m[5]
        inv[15] = m[0] * m[5] * m[10] - m[0] * m[6] * m[9] - m[4] * m[1] * m[10] + m[4] * m[2] * m[9] + m[8] * m[1] * m[6] - m[8] * m[2] * m[5]

        var det = m[0] * inv[0] + m[1] * inv[4] + m[2] * inv[8] + m[3] * inv[12]
        if (abs(det) < 1e-10f) return IDENTITY
        det = 1f / det
        for (i in 0 until 16) inv[i] *= det
        return Mat4(inv)
    }

    companion object {
        val IDENTITY = Mat4(
            floatArrayOf(
                1f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, 1f, 0f,
                0f, 0f, 0f, 1f
            )
        )

        fun translation(t: Vec3): Mat4 = Mat4(
            floatArrayOf(
                1f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f,
                0f, 0f, 1f, 0f,
                t.x, t.y, t.z, 1f
            )
        )

        fun perspective(
            fovYDeg: Float,
            aspect: Float,
            near: Float = 0.1f,
            far: Float = 100f,
            horizonNormalizedY: Float = 0.5f
        ): Mat4 {
            val safeAspect = max(0.05f, aspect)
            val safeFov = fovYDeg.coerceIn(5f, 140f)
            val f = 1f / tan(safeFov * DEG_TO_RAD * 0.5f)
            val nf = 1f / (near - far)
            // Vertical principal-point shift so optical axis (y_view = 0) projects to horizonNormalizedY
            val shiftY = 2f * horizonNormalizedY - 1f
            return Mat4(
                floatArrayOf(
                    f / safeAspect, 0f, 0f, 0f,
                    0f, f, 0f, 0f,
                    0f, shiftY, (far + near) * nf, -1f,
                    0f, 0f, 2f * far * near * nf, 0f
                )
            )
        }

        fun lookAt(eye: Vec3, target: Vec3, up: Vec3 = Vec3.UP): Mat4 {
            val forward = (target - eye).normalized()
            if (forward.lengthSquared() < 1e-8f) return IDENTITY
            var right = forward.cross(up)
            if (right.lengthSquared() < 1e-6f) {
                right = forward.cross(Vec3.UNIT_Z)
            }
            right = right.normalized()
            val camUp = right.cross(forward).normalized()

            return Mat4(
                floatArrayOf(
                    right.x, camUp.x, -forward.x, 0f,
                    right.y, camUp.y, -forward.y, 0f,
                    right.z, camUp.z, -forward.z, 0f,
                    -right.dot(eye), -camUp.dot(eye), forward.dot(eye), 1f
                )
            )
        }
    }
}

data class ProjectedPoint(
    val normalized2D: Vec2,
    val cameraDepth: Float,
    val isInFrontOfCamera: Boolean
)

/**
 * Orbit camera projection/unprojection utility.
 * Normalized 2D coordinates map [0..1] x [0..1] with top-left origin (0,0).
 */
class OrbitCamera(
    val yawDeg: Float,
    val pitchDeg: Float,
    val distance: Float,
    val fovDeg: Float,
    val targetY: Float,
    val horizonNormalizedY: Float = 0.5f,
    val aspect: Float = 16f / 10f,
    val targetX: Float = 0f,
    val targetZ: Float = 0f,
    val rollDeg: Float = 0f
) {
    val target: Vec3 = Vec3(targetX, targetY, targetZ)
    val eye: Vec3
    val viewMatrix: Mat4
    val projMatrix: Mat4
    val viewProjMatrix: Mat4

    val camRight: Vec3
    val camUp: Vec3
    val camForward: Vec3

    private val fY: Float
    private val fX: Float

    init {
        val safeDist = max(0.5f, distance)
        val clampedPitch = pitchDeg.coerceIn(-85f, 85f)
        val yawRad = yawDeg * DEG_TO_RAD
        val pitchRad = clampedPitch * DEG_TO_RAD

        val cosPitch = cos(pitchRad)
        val offset = Vec3(
            x = sin(yawRad) * cosPitch * safeDist,
            y = sin(pitchRad) * safeDist,
            z = cos(yawRad) * cosPitch * safeDist
        )
        eye = target + offset
        val baseView = Mat4.lookAt(eye, target, Vec3.UP)
        val baseRight = Vec3(baseView.m[0], baseView.m[4], baseView.m[8]).normalized()
        val baseUp = Vec3(baseView.m[1], baseView.m[5], baseView.m[9]).normalized()
        val rolledUp = if (abs(rollDeg) > 1e-4f) {
            val rr = rollDeg * DEG_TO_RAD
            (baseUp * cos(rr) + baseRight * sin(rr)).normalized()
        } else {
            Vec3.UP
        }
        viewMatrix = if (abs(rollDeg) > 1e-4f) Mat4.lookAt(eye, target, rolledUp) else baseView
        projMatrix = Mat4.perspective(fovDeg, aspect, 0.1f, 100f, horizonNormalizedY)
        viewProjMatrix = projMatrix * viewMatrix

        camRight = Vec3(viewMatrix.m[0], viewMatrix.m[4], viewMatrix.m[8]).normalized()
        camUp = Vec3(viewMatrix.m[1], viewMatrix.m[5], viewMatrix.m[9]).normalized()
        camForward = Vec3(-viewMatrix.m[2], -viewMatrix.m[6], -viewMatrix.m[10]).normalized()

        fY = projMatrix.m[5]
        fX = projMatrix.m[0]
    }

    /**
     * Projects a 3D world point to normalized screen space [0..1] (top-left origin)
     * plus positive camera-space depth z.
     */
    fun project(worldPoint: Vec3): ProjectedPoint {
        val camSpace = viewMatrix.transformPoint(worldPoint)
        val depth = -camSpace.z
        val safeDepth = if (depth > 0.05f) depth else 0.05f

        val shiftY = projMatrix.m[9]
        val ndcX = (fX * camSpace.x) / safeDepth
        val ndcY = (fY * camSpace.y) / safeDepth - shiftY

        val sx = (ndcX + 1f) * 0.5f
        val sy = (1f - ndcY) * 0.5f
        return ProjectedPoint(
            normalized2D = Vec2(sx, sy),
            cameraDepth = depth,
            isInFrontOfCamera = depth > 0.05f
        )
    }

    /**
     * Clips a 3D world-space line segment [a]->[b] cleanly against the camera near plane
     * (`depth >= nearClip`) and projects both clipped endpoints to normalized 2D [0..1] screen coords.
     * Returns null if the entire segment lies behind the camera.
     */
    fun projectClippedSegment(a: Vec3, b: Vec3, nearClip: Float = 0.25f): Pair<Vec2, Vec2>? {
        var ca = viewMatrix.transformPoint(a)
        var cb = viewMatrix.transformPoint(b)
        var da = -ca.z
        var db = -cb.z
        if (da <= nearClip && db <= nearClip) return null
        if (da < nearClip) {
            val t = (nearClip - da) / (db - da)
            ca = Vec3(ca.x + (cb.x - ca.x) * t, ca.y + (cb.y - ca.y) * t, -nearClip)
            da = nearClip
        } else if (db < nearClip) {
            val t = (nearClip - db) / (da - db)
            cb = Vec3(cb.x + (ca.x - cb.x) * t, cb.y + (ca.y - cb.y) * t, -nearClip)
            db = nearClip
        }
        val shiftY = projMatrix.m[9]
        val ax = ((fX * ca.x) / da + 1f) * 0.5f
        val ay = (1f - ((fY * ca.y) / da - shiftY)) * 0.5f
        val bx = ((fX * cb.x) / db + 1f) * 0.5f
        val by = (1f - ((fY * cb.y) / db - shiftY)) * 0.5f
        if (!ax.isFinite() || !ay.isFinite() || !bx.isFinite() || !by.isFinite()) return null
        return Vec2(ax, ay) to Vec2(bx, by)
    }

    /**
     * Unprojects a normalized screen delta [dx, dy] at a given positive camera-space [depth]
     * into a 3D world-space displacement parallel to the camera image plane.
     */
    fun unprojectScreenDelta(deltaNormalized2D: Vec2, depth: Float): Vec3 {
        val safeDepth = max(0.05f, depth)
        val dxView = (2f * safeDepth / fX) * deltaNormalized2D.x
        val dyView = -(2f * safeDepth / fY) * deltaNormalized2D.y
        return camRight * dxView + camUp * dyView
    }

    /**
     * Unprojects a normalized 2D screen coordinate [0..1] at a specific positive camera-space [depth]
     * back to a 3D world position.
     */
    fun unprojectAtDepth(normalized2D: Vec2, depth: Float): Vec3 {
        val safeDepth = max(0.05f, depth)
        val ndcX = normalized2D.x * 2f - 1f
        val ndcY = 1f - normalized2D.y * 2f
        val shiftY = projMatrix.m[9]
        val xView = (ndcX * safeDepth) / fX
        val yView = ((ndcY + shiftY) * safeDepth) / fY
        return eye + camRight * xView + camUp * yView + camForward * safeDepth
    }

    /**
     * Returns the normalized screen Y [0..1] of the true 3D horizon (horizontal plane at eye level).
     */
    fun horizonScreenY(): Float {
        val horizDir = Vec3(camForward.x, 0f, camForward.z)
        if (horizDir.lengthSquared() < 1e-6f) return horizonNormalizedY
        val farHorizon = eye + horizDir.normalized() * 50f
        return project(farHorizon).normalized2D.y
    }

    /**
     * Returns the unit 3D world-space ray direction passing through normalized screen point [normalized2D].
     */
    fun screenRayDirection(normalized2D: Vec2): Vec3 {
        val ndcX = normalized2D.x * 2f - 1f
        val ndcY = 1f - normalized2D.y * 2f
        val shiftY = projMatrix.m[9]
        val xView = ndcX / fX
        val yView = (ndcY + shiftY) / fY
        return (camRight * xView + camUp * yView + camForward).normalized()
    }

    /**
     * Intersects the 3D ray through [normalized2D] with the plane defined by [planeOrigin] and [planeNormal].
     * Returns null when the ray is parallel to the plane or hits behind the camera.
     */
    fun intersectPlane(normalized2D: Vec2, planeOrigin: Vec3, planeNormal: Vec3): Vec3? {
        val dir = screenRayDirection(normalized2D)
        val n = planeNormal.normalized()
        val denom = dir.dot(n)
        if (abs(denom) < 1e-4f) return null
        val t = (planeOrigin - eye).dot(n) / denom
        if (!t.isFinite() || t <= 0.1f) return null
        return eye + dir * t
    }
}
