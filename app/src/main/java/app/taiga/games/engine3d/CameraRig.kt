package app.taiga.games.engine3d

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Reusable smooth 3D camera rig with frame-rate-independent damping.
 * Shared foundation for Pool 3D and future physics games like Marble Race.
 */
class CameraRig(
    initial: OrbitCamera = OrbitCamera(),
) {
    enum class Mode(val label: String) {
        FOLLOW("FOLLOW"),
        ORBIT("3D"),
        TOP("TOP"),
    }

    var current: OrbitCamera = initial
        private set

    fun snapTo(target: OrbitCamera) {
        current = target
    }

    /**
     * Smoothly steps the camera toward [desired] using exponential damping.
     * [responsiveness] ~ 4..10 gives silky broadcast motion without lag or jitter.
     */
    fun update(desired: OrbitCamera, dtSec: Float, responsiveness: Float = 6.5f): OrbitCamera {
        val dt = dtSec.coerceIn(0f, 0.1f)
        val alpha = (1f - exp(-responsiveness * dt)).coerceIn(0f, 1f)
        val dYaw = wrapAngle(desired.yawRad - current.yawRad)
        current = OrbitCamera(
            yawRad = current.yawRad + dYaw * alpha,
            pitchRad = current.pitchRad + (desired.pitchRad - current.pitchRad) * alpha,
            distance = current.distance + (desired.distance - current.distance) * alpha,
            target = Vec3(
                current.target.x + (desired.target.x - current.target.x) * alpha,
                current.target.y + (desired.target.y - current.target.y) * alpha,
                current.target.z + (desired.target.z - current.target.z) * alpha,
            ),
            fovYRad = current.fovYRad + (desired.fovYRad - current.fovYRad) * alpha,
        )
        return current
    }

    companion object {
        /** Shortest signed angular delta in [-PI, PI]. */
        fun wrapAngle(rad: Float): Float {
            var a = rad
            val twoPi = (2.0 * PI).toFloat()
            while (a > PI.toFloat()) a -= twoPi
            while (a < -PI.toFloat()) a += twoPi
            return a
        }

        /**
         * Computes a broadcast action-following target from a set of moving points.
         * Weights points by speed (and optionally biases toward [focusIndex]) and widens
         * distance gracefully so fast spread-out collisions stay comfortably framed.
         */
        fun computeActionShot(
            positions: List<Vec3>,
            speeds: List<Float>,
            baseYawRad: Float,
            isReplay: Boolean,
            replayProgress: Float,
            tableHalfW: Float,
            tableHalfH: Float,
        ): OrbitCamera {
            if (positions.isEmpty()) {
                return OrbitCamera(yawRad = baseYawRad, pitchRad = 0.78f, distance = 2.0f)
            }
            var wx = 0f; var wy = 0f; var wz = 0f; var wSum = 0f
            var maxSpread = 0f
            for (i in positions.indices) {
                val p = positions[i]
                val sp = speeds.getOrElse(i) { 0f }.coerceAtLeast(0.05f)
                val w = sp * sp
                wx += p.x * w; wy += p.y * w; wz += p.z * w; wSum += w
            }
            val cx = if (wSum > 1e-4f) (wx / wSum).coerceIn(-tableHalfW * 0.65f, tableHalfW * 0.65f) else 0f
            val cy = if (wSum > 1e-4f) (wy / wSum).coerceIn(-tableHalfH * 0.55f, tableHalfH * 0.55f) else 0f
            val cz = if (wSum > 1e-4f) (wz / wSum).coerceIn(0.02f, 0.25f) else 0.03f

            for (i in positions.indices) {
                val sp = speeds.getOrElse(i) { 0f }
                if (sp > 0.12f) {
                    val d = hypot(positions[i].x - cx, positions[i].y - cy)
                    if (d > maxSpread) maxSpread = d
                }
            }

            // Broadcast side-elevated glide: sweeps gently during replay so jumps/curves pop clearly
            val sweep = if (isReplay) sin(replayProgress * PI.toFloat()) * 0.52f + 0.35f else 0.38f
            val yaw = baseYawRad + sweep
            val dist = (1.58f + maxSpread * 1.15f).coerceIn(1.52f, 2.55f)
            val pitch = if (isReplay) 0.62f else 0.76f
            return OrbitCamera(
                yawRad = yaw,
                pitchRad = pitch,
                distance = dist,
                target = Vec3(cx, cy, cz),
            )
        }

        /** Computes a side-on follow camera heading along the dominant velocity vector (great for Marble Race). */
        fun followHeading(velX: Float, velY: Float, fallbackYaw: Float): Float =
            if (hypot(velX, velY) > 0.08f) atan2(velY, velX) + PI.toFloat() else fallbackYaw

        /**
         * Frames the aiming camera along the shot line so the cue ball, the target ball
         * (if any), and the nearest pocket along the object ball's path are all clearly visible
         * instead of leaving the camera glued to the center of the table.
         */
        fun computeAimShot(
            cuePos: Vec3,
            aimYawRad: Float,
            targetPos: Vec3?,
            pocketPos: Vec3?,
            yawOffsetRad: Float,
            pitchRad: Float,
            userDistScale: Float,
            tableHalfW: Float,
            tableHalfH: Float,
            viewportAspect: Float = 0.46f,
        ): OrbitCamera {
            // Focus point travels from the cue ball toward what it is aiming at (and the pocket when lined up)
            val fx: Float
            val fy: Float
            var span: Float
            when {
                targetPos != null && pocketPos != null -> {
                    fx = cuePos.x * 0.36f + targetPos.x * 0.34f + pocketPos.x * 0.30f
                    fy = cuePos.y * 0.36f + targetPos.y * 0.34f + pocketPos.y * 0.30f
                    val d1 = hypot(cuePos.x - fx, cuePos.y - fy)
                    val d2 = hypot(targetPos.x - fx, targetPos.y - fy)
                    val d3 = hypot(pocketPos.x - fx, pocketPos.y - fy)
                    span = maxOf(d1, d2, d3)
                }
                targetPos != null -> {
                    fx = cuePos.x * 0.54f + targetPos.x * 0.46f
                    fy = cuePos.y * 0.54f + targetPos.y * 0.46f
                    span = hypot(targetPos.x - cuePos.x, targetPos.y - cuePos.y) * 0.55f
                }
                else -> {
                    val dirX = cos(aimYawRad)
                    val dirY = sin(aimYawRad)
                    fx = (cuePos.x + dirX * 0.36f).coerceIn(-tableHalfW * 0.85f, tableHalfW * 0.85f)
                    fy = (cuePos.y + dirY * 0.36f).coerceIn(-tableHalfH * 0.80f, tableHalfH * 0.80f)
                    span = 0.44f
                }
            }
            val yaw = aimYawRad + PI.toFloat() + yawOffsetRad
            val clampedPitch = pitchRad.coerceIn(0.24f, 1.44f)
            // Slight right-hand shift moves the cue ball slightly left of the vertical power slider
            val rx = sin(aimYawRad)
            val ry = -cos(aimYawRad)
            val baseDist = (1.08f + span * 1.65f).coerceIn(1.18f, 3.25f)
            var dist = (baseDist * userDistScale.coerceIn(0.60f, 2.0f)).coerceIn(0.95f, 4.6f)

            // Guarantee cue ball, target ball, and pocket all project inside the safe screen rectangle
            val mustSee = buildList {
                add(cuePos)
                if (targetPos != null) add(targetPos)
                if (pocketPos != null) add(pocketPos)
            }
            val testW = 1000f * viewportAspect.coerceIn(0.35f, 2.2f)
            val testH = 1000f
            var tx = fx
            var ty = fy
            for (step in 0 until 12) {
                val bias = 0.042f * (dist / 1.9f)
                tx = (fx + rx * bias).coerceIn(-tableHalfW * 0.92f, tableHalfW * 0.92f)
                ty = (fy + ry * bias).coerceIn(-tableHalfH * 0.88f, tableHalfH * 0.88f)
                val probe = OrbitCamera(yawRad = yaw, pitchRad = clampedPitch, distance = dist, target = Vec3(tx, ty, 0.032f))
                val allVisible = mustSee.all { pt ->
                    val s = probe.projectToScreen(pt, testW, testH) ?: return@all false
                    val u = s.first / testW
                    val v = s.second / testH
                    u in 0.11f..0.82f && v in 0.17f..0.77f
                }
                if (allVisible || dist >= 4.55f) break
                dist = (dist + 0.28f).coerceAtMost(4.6f)
            }

            return OrbitCamera(
                yawRad = yaw,
                pitchRad = clampedPitch,
                distance = dist,
                target = Vec3(tx, ty, 0.032f),
            )
        }
    }
}
