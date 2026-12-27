package app.taiga.games.engine3d

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

data class Vec3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    fun cross(o: Vec3) = Vec3(
        y * o.z - z * o.y,
        z * o.x - x * o.z,
        x * o.y - y * o.x,
    )
    fun length(): Float = sqrt(x * x + y * y + z * z)
    fun normalized(): Vec3 {
        val len = length()
        return if (len < 1e-6f) Vec3(0f, 0f, 0f) else Vec3(x / len, y / len, z / len)
    }
}

/** Column-major 4x4 matrix helpers for OpenGL ES 3.0. */
object Mat4 {
    fun identity(): FloatArray = FloatArray(16).also {
        it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f
    }

    fun multiply(a: FloatArray, b: FloatArray, out: FloatArray = FloatArray(16)): FloatArray {
        val r = FloatArray(16)
        for (col in 0..3) {
            val c4 = col * 4
            val b0 = b[c4]
            val b1 = b[c4 + 1]
            val b2 = b[c4 + 2]
            val b3 = b[c4 + 3]
            r[c4] = a[0] * b0 + a[4] * b1 + a[8] * b2 + a[12] * b3
            r[c4 + 1] = a[1] * b0 + a[5] * b1 + a[9] * b2 + a[13] * b3
            r[c4 + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3
            r[c4 + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3
        }
        r.copyInto(out)
        return out
    }

    fun translate(tx: Float, ty: Float, tz: Float): FloatArray = identity().also {
        it[12] = tx; it[13] = ty; it[14] = tz
    }

    fun scale(sx: Float, sy: Float, sz: Float): FloatArray = FloatArray(16).also {
        it[0] = sx; it[5] = sy; it[10] = sz; it[15] = 1f
    }

    /** Converts a unit quaternion (x, y, z, w) into a column-major 4x4 rotation matrix. */
    fun fromQuat(qx: Float, qy: Float, qz: Float, qw: Float): FloatArray {
        val n = sqrt(qx * qx + qy * qy + qz * qz + qw * qw)
        val x = if (n > 1e-6f) qx / n else 0f
        val y = if (n > 1e-6f) qy / n else 0f
        val z = if (n > 1e-6f) qz / n else 0f
        val w = if (n > 1e-6f) qw / n else 1f
        val xx = x * x; val yy = y * y; val zz = z * z
        val xy = x * y; val xz = x * z; val yz = y * z
        val wx = w * x; val wy = w * y; val wz = w * z
        return floatArrayOf(
            1f - 2f * (yy + zz), 2f * (xy + wz), 2f * (xz - wy), 0f,
            2f * (xy - wz), 1f - 2f * (xx + zz), 2f * (yz + wx), 0f,
            2f * (xz + wy), 2f * (yz - wx), 1f - 2f * (xx + yy), 0f,
            0f, 0f, 0f, 1f,
        )
    }

    fun perspective(fovYRad: Float, aspect: Float, near: Float, far: Float): FloatArray {
        val f = 1f / tan(fovYRad * 0.5f)
        val nf = 1f / (near - far)
        return FloatArray(16).also {
            it[0] = f / aspect.coerceAtLeast(0.01f)
            it[5] = f
            it[10] = (far + near) * nf
            it[11] = -1f
            it[14] = (2f * far * near) * nf
        }
    }

    fun lookAt(eye: Vec3, target: Vec3, up: Vec3 = Vec3(0f, 0f, 1f)): FloatArray {
        val f = (target - eye).normalized()
        val s = f.cross(up).normalized()
        val u = s.cross(f)
        return floatArrayOf(
            s.x, u.x, -f.x, 0f,
            s.y, u.y, -f.y, 0f,
            s.z, u.z, -f.z, 0f,
            -s.dot(eye), -u.dot(eye), f.dot(eye), 1f,
        )
    }

    fun rotateX(rad: Float): FloatArray {
        val c = cos(rad); val s = sin(rad)
        return floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, c, s, 0f,
            0f, -s, c, 0f,
            0f, 0f, 0f, 1f,
        )
    }

    fun rotateZ(rad: Float): FloatArray {
        val c = cos(rad); val s = sin(rad)
        return floatArrayOf(
            c, s, 0f, 0f,
            -s, c, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f,
        )
    }

    fun rotateY(rad: Float): FloatArray {
        val c = cos(rad); val s = sin(rad)
        return floatArrayOf(
            c, 0f, -s, 0f,
            0f, 1f, 0f, 0f,
            s, 0f, c, 0f,
            0f, 0f, 0f, 1f,
        )
    }

    /** Inverts a general 4x4 matrix; returns identity if singular. */
    fun invert(m: FloatArray): FloatArray {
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
        if (abs(det) < 1e-8f) return identity()
        det = 1f / det
        for (i in 0..15) inv[i] *= det
        return inv
    }

    fun transformPoint(m: FloatArray, x: Float, y: Float, z: Float): Vec3 {
        val rx = m[0] * x + m[4] * y + m[8] * z + m[12]
        val ry = m[1] * x + m[5] * y + m[9] * z + m[13]
        val rz = m[2] * x + m[6] * y + m[10] * z + m[14]
        val rw = m[3] * x + m[7] * y + m[11] * z + m[15]
        val invW = if (abs(rw) < 1e-6f) 1f else 1f / rw
        return Vec3(rx * invW, ry * invW, rz * invW)
    }
}

/** Smooth orbit camera using Z-up pool-table coordinates. */
data class OrbitCamera(
    val yawRad: Float = (-Math.PI / 2.0).toFloat(),
    val pitchRad: Float = 0.72f,
    val distance: Float = 2.05f,
    val target: Vec3 = Vec3(0f, 0f, 0.03f),
    val fovYRad: Float = Math.toRadians(44.0).toFloat(),
) {
    fun eye(): Vec3 {
        val cp = cos(pitchRad)
        return Vec3(
            target.x + distance * cp * cos(yawRad),
            target.y + distance * cp * sin(yawRad),
            target.z + distance * sin(pitchRad).coerceAtLeast(0.08f),
        )
    }

    fun viewMatrix(): FloatArray {
        val up = if (pitchRad > 1.48f) Vec3(-cos(yawRad), -sin(yawRad), 0f) else Vec3(0f, 0f, 1f)
        return Mat4.lookAt(eye(), target, up)
    }

    fun viewProjMatrix(aspect: Float): FloatArray {
        val proj = Mat4.perspective(fovYRad, aspect, 0.05f, 12f)
        return Mat4.multiply(proj, viewMatrix())
    }

    /** Intersects a screen touch (px, py) with a horizontal world plane at Z = [planeZ]. */
    fun intersectPlaneZ(
        screenX: Float,
        screenY: Float,
        width: Float,
        height: Float,
        planeZ: Float,
    ): Vec3? {
        if (width <= 1f || height <= 1f) return null
        val ndcX = (2f * screenX / width) - 1f
        val ndcY = 1f - (2f * screenY / height)
        val invVP = Mat4.invert(viewProjMatrix(width / height))
        val pNear = Mat4.transformPoint(invVP, ndcX, ndcY, -1f)
        val pFar = Mat4.transformPoint(invVP, ndcX, ndcY, 1f)
        val dir = pFar - pNear
        if (abs(dir.z) < 1e-5f) return null
        val t = (planeZ - pNear.z) / dir.z
        if (t < 0f) return null
        return pNear + dir * t
    }

    /** Projects a 3D world point onto screen pixel coordinates (x, y), or null if behind the camera. */
    fun projectToScreen(point: Vec3, width: Float, height: Float): Pair<Float, Float>? {
        if (width <= 1f || height <= 1f) return null
        val vp = viewProjMatrix(width / height)
        val rx = vp[0] * point.x + vp[4] * point.y + vp[8] * point.z + vp[12]
        val ry = vp[1] * point.x + vp[5] * point.y + vp[9] * point.z + vp[13]
        val rw = vp[3] * point.x + vp[7] * point.y + vp[11] * point.z + vp[15]
        if (rw <= 1e-4f) return null
        val ndcX = rx / rw
        val ndcY = ry / rw
        val sx = (ndcX + 1f) * 0.5f * width
        val sy = (1f - ndcY) * 0.5f * height
        return sx to sy
    }
}
