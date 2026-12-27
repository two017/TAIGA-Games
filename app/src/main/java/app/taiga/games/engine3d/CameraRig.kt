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

    enum class DirectorEventKind { POCKET, SCRATCH, CLEAR, OFF_TABLE }

    data class DirectorEvent(
        val frameIdx: Int,
        val ballId: Int,
        val kind: DirectorEventKind,
        val x: Float,
        val y: Float,
    )

    data class DirectedFrame(
        val camera: OrbitCamera,
        val timeScale: Float,
    )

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
            lockedDistOverride: Float? = null,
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
            var dist = (lockedDistOverride ?: (baseDist * userDistScale.coerceIn(0.60f, 2.0f))).coerceIn(0.95f, 4.6f)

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
            if (lockedDistOverride == null) {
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
            } else {
                val bias = 0.042f * (dist / 1.9f)
                tx = (fx + rx * bias).coerceIn(-tableHalfW * 0.92f, tableHalfW * 0.92f)
                ty = (fy + ry * bias).coerceIn(-tableHalfH * 0.88f, tableHalfH * 0.88f)
            }

            return OrbitCamera(
                yawRad = yaw,
                pitchRad = clampedPitch,
                distance = dist,
                target = Vec3(tx, ty, 0.032f),
            )
        }

        /** Centres on [points] and pulls back just far enough that every one is inside the clear part of the screen. */
        fun frameShot(points: List<Vec3>, yawRad: Float, pitchRad: Float, userZoom: Float, aspect: Float): OrbitCamera {
            val target = Vec3(
                (points.minOf { it.x } + points.maxOf { it.x }) / 2f,
                (points.minOf { it.y } + points.maxOf { it.y }) / 2f,
                0.032f,
            )
            fun cam(d: Float) = OrbitCamera(yawRad = yawRad, pitchRad = pitchRad.coerceIn(0.24f, 1.44f), distance = d, target = target)
            val w = 1000f * aspect
            var lo = 1.18f
            var hi = 6f
            repeat(14) {
                val mid = (lo + hi) / 2f
                val c = cam(mid)
                val fits = points.all { p ->
                    val s = c.projectToScreen(p, w, 1000f)
                    s != null && s.first / w in 0.18f..0.80f && s.second / 1000f in 0.18f..0.74f
                }
                if (fits) hi = mid else lo = mid
            }
            return cam((hi * userZoom).coerceIn(0.95f, 6f))
        }

        /** Whole table upright (long side up the screen), clear of the HUD. */
        fun fitTable(aspect: Float): OrbitCamera {
            fun cam(d: Float) = OrbitCamera(yawRad = Math.PI.toFloat(), pitchRad = 1.53f, distance = d, target = Vec3(0f, 0f, 0.02f))
            var lo = 1.2f
            var hi = 9f
            repeat(16) {
                val mid = (lo + hi) / 2f
                val c = cam(mid)
                val fits = listOf(-1f, 1f).all { sx ->
                    listOf(-1f, 1f).all { sy ->
                        val p = c.projectToScreen(Vec3(sx * 0.98f, sy * 0.54f, 0.06f), 1000f * aspect, 1000f)
                        p != null && p.first / (1000f * aspect) in 0.03f..0.97f && p.second / 1000f in 0.19f..0.83f
                    }
                }
                if (fits) hi = mid else lo = mid
            }
            return cam(hi)
        }

        // ───────── Trajectory-aware cinematic shot director ─────────

        /**
         * Directs the live shot or replay camera from the precomputed simulation trajectory:
         * - Single ball dropping in a pocket -> tracks that ball & pocket cleanly
         * - Scratch / cue off table -> focuses on the cue ball
         * - Jump clearance -> low side glide highlighting the cue ball sailing over the blocker
         * - 2+ concurrent events within ~0.67 s -> top-down overview of the full table
         * - Automatically slows playback around clearances, pockets, and scratches!
         */
        fun directActionShot(
            events: List<DirectorEvent>,
            curFrameIdx: Int,
            positionsById: Map<Int, Vec3>,
            speedsById: Map<Int, Float>,
            baseYawRad: Float,
            isReplay: Boolean,
            replayProgress: Float,
            tableHalfW: Float,
            tableHalfH: Float,
        ): DirectedFrame {
            // Look ahead slightly (~0.45 s) and behind (~0.35 s) so camera anticipates action smoothly
            val window = events.filter { it.frameIdx in (curFrameIdx - 22)..(curFrameIdx + 34) }
            val distinctBeats = window.distinctBy { it.kind to it.ballId }

            // Compute smooth automatic slow-motion scale inside key moments
            var timeScale = 1.0f
            for (ev in events) {
                val df = kotlin.math.abs(ev.frameIdx - curFrameIdx)
                val radius = when (ev.kind) {
                    DirectorEventKind.CLEAR -> 20
                    DirectorEventKind.POCKET, DirectorEventKind.SCRATCH -> 22
                    DirectorEventKind.OFF_TABLE -> 18
                }
                if (df < radius) {
                    val targetMin = when (ev.kind) {
                        DirectorEventKind.CLEAR -> 0.34f
                        DirectorEventKind.SCRATCH -> 0.40f
                        DirectorEventKind.POCKET -> 0.44f
                        DirectorEventKind.OFF_TABLE -> 0.48f
                    }
                    val t = df.toFloat() / radius.toFloat()
                    // Smoothstep ease out of slow-mo back to 1.0x
                    val ease = t * t * (3f - 2f * t)
                    val s = targetMin + (1f - targetMin) * ease
                    if (s < timeScale) timeScale = s
                }
            }

            // Multiple simultaneous notable events -> crisp top-down overview of the entire table
            if (distinctBeats.size >= 2) {
                val cam = OrbitCamera(
                    yawRad = (-PI / 2.0).toFloat(),
                    pitchRad = 1.44f,
                    distance = 2.24f,
                    target = Vec3(0f, 0f, 0.02f),
                )
                return DirectedFrame(cam, timeScale)
            }

            // Single high-drama beat -> frame the star of the moment directly!
            val primary = distinctBeats.firstOrNull()
            if (primary != null) {
                val pNow = positionsById[primary.ballId] ?: Vec3(primary.x, primary.y, 0.032f)
                val targetPt = Vec3(
                    pNow.x * 0.55f + primary.x * 0.45f,
                    pNow.y * 0.55f + primary.y * 0.45f,
                    pNow.z.coerceIn(0.02f, 0.16f),
                )
                val cam = when (primary.kind) {
                    DirectorEventKind.CLEAR -> OrbitCamera(
                        // Low side-angle sweep so clearing the obstacle ball pops visually in 3D
                        yawRad = baseYawRad + (PI / 2.0).toFloat() * 0.72f,
                        pitchRad = 0.32f,
                        distance = 1.18f,
                        target = targetPt,
                    )
                    DirectorEventKind.SCRATCH -> OrbitCamera(
                        yawRad = baseYawRad + 0.34f,
                        pitchRad = 0.64f,
                        distance = 1.32f,
                        target = targetPt,
                    )
                    DirectorEventKind.POCKET -> OrbitCamera(
                        yawRad = baseYawRad + 0.42f,
                        pitchRad = 0.62f,
                        distance = 1.28f,
                        target = targetPt,
                    )
                    DirectorEventKind.OFF_TABLE -> OrbitCamera(
                        yawRad = baseYawRad + 0.50f,
                        pitchRad = 0.46f,
                        distance = 1.56f,
                        target = targetPt,
                    )
                }
                return DirectedFrame(cam, timeScale)
            }

            // Default flowing speed-weighted action tracking
            val posList = ArrayList<Vec3>(positionsById.size)
            val speedList = ArrayList<Float>(positionsById.size)
            positionsById.forEach { (id, pos) ->
                posList.add(pos)
                speedList.add(speedsById[id] ?: 0f)
            }
            val cam = computeActionShot(
                positions = posList,
                speeds = speedList,
                baseYawRad = baseYawRad,
                isReplay = isReplay,
                replayProgress = replayProgress,
                tableHalfW = tableHalfW,
                tableHalfH = tableHalfH,
            )
            return DirectedFrame(cam, timeScale)
        }
    }
}
