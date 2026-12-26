package app.taiga.games

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin 3D rigid-body billiard physics engine (zero Android imports).
 *
 * Units: meters, seconds, radians.
 * Coordinate system: table center is (0, 0), slate surface is z = 0.
 *   x in [-HALF_W, +HALF_W]   (2.24 m playing length)
 *   y in [-HALF_H, +HALF_H]   (1.12 m playing width)
 *   z >= BALL_R when resting on the slate; z > BALL_R when airborne.
 */
object Pool3D {
    // Compact bar-box pool proportions (2:1 aspect, ~13.8 ball diameters wide — legible & punchy)
    const val HALF_W = 0.88
    const val HALF_H = 0.44
    const val BALL_R = 0.032            // chunky pool ball relative to table width
    const val SNOOKER_BALL_R = 0.0215   // smaller snooker ball gives authentic spacious table ratio
    const val SNOOKER_RED_BASE = 101    // 101..115 = 15 crimson snooker reds
    const val SNOOKER_YELLOW = 202
    const val SNOOKER_GREEN = 203
    const val SNOOKER_BROWN = 204
    const val SNOOKER_BLUE = 205
    const val SNOOKER_PINK = 206
    const val SNOOKER_BLACK = 207
    const val RAIL_H = 0.041            // K66 cushion nose height above slate
    const val RAIL_W = 0.092            // walnut rail width outside cushion nose
    const val POCKET_R = 0.068          // corner/side capture radius
    const val SNOOKER_POCKET_R = 0.052  // tighter rounded snooker pockets
    const val RAIL_TOP_Z = 0.062        // outer wood rail height for cue clearance
    const val SNOOKER_HEAD_X = -HALF_W * 0.52
    const val D_RADIUS = 0.15           // Snooker D semicircle radius (matches yellow/green spots)
    const val GRAVITY = 9.81
    const val DT = 1.0 / 300.0          // fixed 300 Hz substep for determinism & zero tunneling
    const val MAX_STEPS = 3600          // up to 12 s safety ceiling per shot

    // Physical coefficients (tuned for real club/bar worsted cloth & K66 cushions)
    const val MU_SLIDE = 0.24           // cloth sliding friction
    const val MU_ROLL = 0.038           // cloth rolling resistance (stops 100% power in ~5–6 s)
    const val MU_SPIN_Z = 0.018         // vertical-axis pivot drag
    const val MU_BALL = 0.055           // ball-to-ball tangent throw friction
    const val E_BALL = 0.94             // ball-to-ball restitution
    const val E_RAIL = 0.74             // cushion restitution
    const val E_SLATE = 0.45            // slate/cloth vertical restitution (realistic jump rebound)
    const val RAIL_TANGENT_KEEP = 0.965 // subtle cloth/rubber drag parallel to cushion

    fun railHeightFor(ballR: Double): Double =
        if (ballR < 0.025) ballR * 1.28 else RAIL_H

    fun isInSnookerD(x: Double, y: Double): Boolean =
        x <= SNOOKER_HEAD_X + 1e-6 && hypot(x - SNOOKER_HEAD_X, y) <= D_RADIUS + 1e-6

    val POCKETS = listOf(
        -HALF_W to -HALF_H,
        0.0 to -HALF_H - 0.008,
        HALF_W to -HALF_H,
        -HALF_W to HALF_H,
        0.0 to HALF_H + 0.008,
        HALF_W to HALF_H,
    )

    enum class BallStatus { ON_TABLE, POCKETED, OFF_TABLE }

    data class Ball(
        val id: Int,                    // 0 = cue, 1..15 = pool, 101..115 = reds, 202..207 = snooker colors
        val x: Double,
        val y: Double,
        val z: Double = BALL_R,
        val vx: Double = 0.0,
        val vy: Double = 0.0,
        val vz: Double = 0.0,
        val wx: Double = 0.0,
        val wy: Double = 0.0,
        val wz: Double = 0.0,
        val qx: Double = 0.0,
        val qy: Double = 0.0,
        val qz: Double = 0.0,
        val qw: Double = 1.0,
        val status: BallStatus = BallStatus.ON_TABLE,
    )

    data class ShotInput(
        val aimYaw: Double,             // radians, 0 = +X, PI/2 = +Y
        val elevationDeg: Double,       // 0..75 deg cue butt pitch above horizontal
        val tipX: Double = 0.0,         // -0.75..0.75 fraction of R (right = +)
        val tipY: Double = 0.0,         // -0.75..0.75 fraction of R (top = +, bottom = -)
        val power: Double = 0.6,        // 0..1
    )

    data class CueConstraint(
        val minElevationDeg: Double,    // forced minimum pitch to clear an obstructing ball behind cue
        val minTipY: Double,            // forced minimum tip height fraction when near rail or jacked up
        val reason: String?,            // "RAIL", "BALL", or null
    )

    data class BallSnap(
        val id: Int,
        val x: Float,
        val y: Float,
        val z: Float,
        val status: BallStatus,
        val qx: Float = 0f,
        val qy: Float = 0f,
        val qz: Float = 0f,
        val qw: Float = 1f,
    )

    sealed class ShotEvent {
        data class BallHit(val otherId: Int) : ShotEvent()
        data class RailHit(val ballId: Int) : ShotEvent()
        data class Pocketed(val ballId: Int, val pocketIdx: Int) : ShotEvent()
        data class OffTable(val ballId: Int) : ShotEvent()
        data class ClearedBall(val overId: Int) : ShotEvent()
        data class Jumped(val maxHeightMm: Int) : ShotEvent()
        data class Foul(val reason: String) : ShotEvent()
    }

    data class ShotResult(
        val frames: List<List<BallSnap>>,
        val finalBalls: List<Ball>,
        val events: List<ShotEvent>,
        val maxCueHeight: Double,
        val clearedIds: Set<Int>,
        val firstHitId: Int?,
        val breakRailIds: Set<Int> = emptySet(),
        val railAfterContactIds: Set<Int> = emptySet(),
    )

    // ───────── Setup presets ─────────

    enum class Preset(val id: String, val label: String, val hint: String) {
        RACK("rack", "RACK", "Full 15-ball randomized rack"),
        JUMP("jump", "JUMP", "Elevate 38–50° to clear the blocker"),
        RAIL("rail", "RAIL", "Frozen to cushion — forced upper hit"),
        FLY("fly", "FLY", "Steep jump near the rail to hop off table");
    }

    fun presetBalls(preset: Preset): List<Ball> = when (preset) {
        Preset.RACK -> buildEightBallRack()
        Preset.JUMP -> listOf(
            Ball(0, -0.48, 0.0),
            Ball(7, -0.22, 0.0),   // blocking ball close ahead
            Ball(12, 0.30, 0.0),   // target ball behind blocker
            Ball(3, 0.58, -0.15),
        )
        Preset.RAIL -> listOf(
            // Cue ball frozen against the left rail (x = -HALF_W + BALL_R)
            Ball(0, -HALF_W + BALL_R + 0.002, 0.04),
            Ball(4, 0.26, 0.04),
            Ball(9, 0.58, -0.14),
            Ball(14, 0.58, 0.18),
        )
        Preset.FLY -> listOf(
            Ball(0, 0.24, 0.0),
            Ball(8, 0.56, 0.0),
            Ball(2, -0.32, 0.18),
        )
    }

    /**
     * Builds a regulation 15-ball triangle:
     * - 8-ball is always in the exact center (row 2, col 1; slot 4)
     * - One solid (1..7) on one back corner vertex and one stripe (9..15) on the other (slots 10 & 14)
     * - Remaining 12 balls shuffled randomly with [seed]
     */
    fun buildEightBallRack(seed: Long = System.nanoTime()): List<Ball> {
        val rng = kotlin.random.Random(seed)
        val solids = (1..7).shuffled(rng).toMutableList()
        val stripes = (9..15).shuffled(rng).toMutableList()

        val cornerSolid = solids.removeAt(0)
        val cornerStripe = stripes.removeAt(0)
        val swapCorners = rng.nextBoolean()

        val pool = (solids + stripes).shuffled(rng).toMutableList()
        val order = IntArray(15)
        order[4] = 8 // center of row 2
        order[10] = if (swapCorners) cornerStripe else cornerSolid
        order[14] = if (swapCorners) cornerSolid else cornerStripe
        for (idx in 0 until 15) {
            if (idx == 4 || idx == 10 || idx == 14) continue
            order[idx] = pool.removeAt(0)
        }

        val out = mutableListOf(Ball(0, -HALF_W * 0.50, 0.0))
        val apexX = HALF_W * 0.36
        val sp = BALL_R * 2.02
        val rowStep = sp * sqrt(3.0) / 2.0
        var slot = 0
        for (row in 0 until 5) {
            for (col in 0..row) {
                val x = apexX + row * rowStep
                val y = (col - row * 0.5) * sp
                out.add(Ball(order[slot++], x, y))
            }
        }
        return out
    }

    fun buildCutthroatRack(seed: Long = System.nanoTime()): List<Ball> = buildEightBallRack(seed)

    /** Classic 9-ball diamond: #1 on the apex spot, #9 in the exact center, others shuffled. */
    fun buildNineBallRack(seed: Long = System.nanoTime()): List<Ball> {
        val rng = kotlin.random.Random(seed)
        val others = listOf(2, 3, 4, 5, 6, 7, 8).shuffled(rng).toMutableList()
        val sp = BALL_R * 2.02
        val rowStep = sp * sqrt(3.0) / 2.0
        val apexX = HALF_W * 0.36
        val positions = listOf(
            apexX to 0.0,
            (apexX + rowStep) to (-sp * 0.5),
            (apexX + rowStep) to (sp * 0.5),
            (apexX + 2 * rowStep) to (-sp),
            (apexX + 2 * rowStep) to 0.0,        // #9 center
            (apexX + 2 * rowStep) to sp,
            (apexX + 3 * rowStep) to (-sp * 0.5),
            (apexX + 3 * rowStep) to (sp * 0.5),
            (apexX + 4 * rowStep) to 0.0,
        )
        val out = mutableListOf(Ball(0, -HALF_W * 0.50, 0.0))
        positions.forEachIndexed { idx, (x, y) ->
            val id = when (idx) {
                0 -> 1
                4 -> 9
                else -> others.removeAt(0)
            }
            out.add(Ball(id, x, y))
        }
        return out
    }

    /** Regulation 22-ball Snooker rack with smaller SNOOKER_BALL_R for spacious table ratio. */
    fun buildSnookerRack(): List<Ball> {
        val r = SNOOKER_BALL_R
        val sp = r * 2.04
        val rowStep = sp * sqrt(3.0) / 2.0
        val headX = -HALF_W * 0.52
        val out = mutableListOf(
            Ball(0, headX - 0.04, 0.07, z = r),                    // cue inside D
            Ball(SNOOKER_YELLOW, headX, -0.15, z = r),             // yellow
            Ball(SNOOKER_GREEN, headX, 0.15, z = r),               // green
            Ball(SNOOKER_BROWN, headX, 0.0, z = r),                // brown (baulk spot)
            Ball(SNOOKER_BLUE, 0.0, 0.0, z = r),                   // blue (center spot)
            Ball(SNOOKER_PINK, HALF_W * 0.44, 0.0, z = r),         // pink (pyramid spot)
            Ball(SNOOKER_BLACK, HALF_W * 0.80, 0.0, z = r),        // black spot
        )
        val apexX = HALF_W * 0.44 + sp * 1.05
        var redId = SNOOKER_RED_BASE
        for (row in 0 until 5) {
            for (col in 0..row) {
                out.add(Ball(redId++, apexX + row * rowStep, (col - row * 0.5) * sp, z = r))
            }
        }
        return out
    }

    fun snookerSpot(id: Int): Pair<Double, Double> = when (id) {
        SNOOKER_YELLOW -> (-HALF_W * 0.52) to -0.15
        SNOOKER_GREEN -> (-HALF_W * 0.52) to 0.15
        SNOOKER_BROWN -> (-HALF_W * 0.52) to 0.0
        SNOOKER_BLUE -> 0.0 to 0.0
        SNOOKER_PINK -> (HALF_W * 0.44) to 0.0
        SNOOKER_BLACK -> (HALF_W * 0.80) to 0.0
        else -> 0.0 to 0.0
    }

    // ───────── Cue obstruction solver (rail & blocking balls) ─────────

    private fun isPocketGapOnRail(x: Double, y: Double): Boolean {
        val cornerGap = 0.068
        val sideGap = 0.056
        val nearCorner = (abs(abs(x) - HALF_W) < 0.025 && abs(abs(y) - HALF_H) < cornerGap) ||
            (abs(abs(y) - HALF_H) < 0.025 && abs(abs(x) - HALF_W) < cornerGap)
        val nearSide = abs(abs(y) - HALF_H) < 0.025 && abs(x) < sideGap
        return nearCorner || nearSide
    }

    /**
     * Ray-casts the cue shaft backwards from the cue ball along aimYaw:
     * - Near a solid rail (not over a pocket mouth): forces enough pitch so the shaft physically clears
     *   [RAIL_TOP_Z] without phasing through the wooden rail, while allowing a slightly lower pitch if
     *   the player strikes higher on the cue ball.
     * - Blocking ball behind the cue ball: forces high enough pitch to clear the blocker.
     */
    fun cueConstraint(
        balls: List<Ball>,
        aimYaw: Double,
        ballR: Double = BALL_R,
        tipYHint: Double = 0.0,
    ): CueConstraint {
        val cue = balls.firstOrNull { it.id == 0 && it.status == BallStatus.ON_TABLE }
            ?: return CueConstraint(0.0, -0.75, null)
        // Shaft extends backwards from cue ball
        val bx = -cos(aimYaw)
        val by = -sin(aimYaw)
        var minElevRad = 0.0
        var minTipY = -0.75
        var reason: String? = null

        // Check rail intersection behind cue ball: NEVER allow shaft to phase through wood rail!
        val tx = when {
            bx > 1e-6 -> (HALF_W - cue.x) / bx
            bx < -1e-6 -> (-HALF_W - cue.x) / bx
            else -> Double.POSITIVE_INFINITY
        }
        val ty = when {
            by > 1e-6 -> (HALF_H - cue.y) / by
            by < -1e-6 -> (-HALF_H - cue.y) / by
            else -> Double.POSITIVE_INFINITY
        }
        val dRail = min(tx, ty)
        val hx = cue.x + bx * dRail
        val hy = cue.y + by * dRail
        if (dRail in 0.001..0.85 && !isPocketGapOnRail(hx, hy)) {
            val shaftR = 0.007
            val clampedTip = tipYHint.coerceIn(-0.75, 0.72)
            // Compute clearance height from the actual strike point on the cue ball up to rail lip
            val tipZ = (ballR + clampedTip * ballR * 0.65).coerceIn(ballR * 0.35, ballR * 1.65)
            val clearanceZ = (RAIL_TOP_Z + shaftR - tipZ).coerceAtLeast(0.0)
            if (clearanceZ > 0.001) {
                val railElev = atan2(clearanceZ, dRail.coerceAtLeast(0.045))
                if (railElev > minElevRad) {
                    minElevRad = railElev
                    reason = "RAIL"
                }
            }
            if (dRail < 0.24) {
                // Close to cushion: bias unreachable bottom area upward as well
                val frac = ((0.24 - dRail) / 0.22).coerceIn(0.0, 1.0)
                minTipY = maxOf(minTipY, -0.75 + frac * 1.02).coerceAtMost(0.36)
                if (reason == null) reason = "RAIL"
            }
        }

        // Check blocking balls sitting behind the cue ball along the shaft — these DO force high pitch
        balls.forEach { other ->
            if (other.id == 0 || other.status != BallStatus.ON_TABLE) return@forEach
            val dx = other.x - cue.x
            val dy = other.y - cue.y
            val proj = dx * bx + dy * by
            if (proj <= ballR * 0.8 || proj > 0.85) return@forEach
            val perp = abs(dx * (-by) + dy * bx)
            if (perp < ballR * 1.65) {
                val clearDist = (proj - ballR * 0.35).coerceAtLeast(0.025)
                val elev = atan2(ballR * 1.55 + 0.010, clearDist)
                if (elev > minElevRad) {
                    minElevRad = elev
                    reason = "BALL"
                }
            }
        }

        val minDeg = Math.toDegrees(minElevRad).coerceIn(0.0, 68.0)
        if (minDeg > 14.0) {
            minTipY = maxOf(minTipY, ((minDeg - 14.0) / 48.0 * 0.48).coerceIn(0.0, 0.45))
        }
        return CueConstraint(minDeg, minTipY, reason)
    }

    // ───────── Deterministic 3D simulation ─────────

    fun simulate(
        initial: List<Ball>,
        rawShot: ShotInput,
        frameStride: Int = 5,
        ballR: Double = BALL_R,
        pocketR: Double = POCKET_R,
    ): ShotResult {
        val state = initial.map { it.copy() }.toMutableList()
        val cue = state.firstOrNull { it.id == 0 && it.status == BallStatus.ON_TABLE }
            ?: return ShotResult(listOf(snap(state)), state, emptyList(), ballR, emptySet(), null)

        val constraint = cueConstraint(state, rawShot.aimYaw, ballR, rawShot.tipY)
        val elevDeg = rawShot.elevationDeg.coerceIn(constraint.minElevationDeg, 75.0)
        val tipY = rawShot.tipY.coerceIn(constraint.minTipY, 0.75)
        val tipX = rawShot.tipX.coerceIn(-0.75, 0.75)
        val power = rawShot.power.coerceIn(0.05, 1.0)

        val phi = rawShot.aimYaw
        val theta = Math.toRadians(elevDeg)
        val speed = 0.45 + power * 4.35 // 0.45 .. 4.80 m/s

        // Forward direction along cue stick (points downward when elevated)
        val fx = cos(theta) * cos(phi)
        val fy = cos(theta) * sin(phi)
        val fz = -sin(theta)

        // Cue local right (f x up) & up vectors in right-handed Z-up coordinates
        val rx = sin(phi)
        val ry = -cos(phi)
        val rz = 0.0
        val ux = sin(theta) * cos(phi)
        val uy = sin(theta) * sin(phi)
        val uz = cos(theta)

        // Tip contact offset from ball center
        val ox = tipX * ballR
        val oy = tipY * ballR
        val off2 = ox * ox + oy * oy
        val backLen = sqrt((ballR * ballR - off2).coerceAtLeast(0.0))
        val px = rx * ox + ux * oy - fx * backLen
        val py = ry * ox + uy * oy - fy * backLen
        val pz = rz * ox + uz * oy - fz * backLen

        // Slightly attenuate linear velocity for extreme off-center english
        val offRatio = sqrt(off2) / ballR
        val linScale = 1.0 - 0.14 * offRatio * offRatio
        val vx0 = fx * speed * linScale
        val vy0 = fy * speed * linScale
        val vz0 = fz * speed * linScale

        // Solid-sphere angular impulse: w = (r x J) / (0.4 * R^2)
        val invI = 1.0 / (0.4 * ballR * ballR)
        val jx = fx * speed
        val jy = fy * speed
        val jz = fz * speed
        val wx0 = (py * jz - pz * jy) * invI
        val wy0 = (pz * jx - px * jz) * invI
        val wz0 = (px * jy - py * jx) * invI

        val cueIdx = state.indexOfFirst { it.id == 0 }
        state[cueIdx] = cue.copy(vx = vx0, vy = vy0, vz = vz0, wx = wx0, wy = wy0, wz = wz0)

        val frames = mutableListOf<List<BallSnap>>()
        val events = mutableListOf<ShotEvent>()
        val clearedIds = mutableSetOf<Int>()
        val breakRailIds = mutableSetOf<Int>()
        val railAfterContactIds = mutableSetOf<Int>()
        var firstHitId: Int? = null
        var maxCueZ = ballR

        frames.add(snap(state))

        for (step in 1..MAX_STEPS) {
            var anyMoving = false

            // 1. Integrate positions, gravity, and slate/air forces
            for (i in state.indices) {
                var b = state[i]
                if (b.status != BallStatus.ON_TABLE) continue

                var vx = b.vx
                var vy = b.vy
                var vz = b.vz
                var wx = b.wx
                var wy = b.wy
                var wz = b.wz

                // Immediate rebound off slate for downward cue strikes / impacts
                if (b.z <= ballR + 1e-4 && vz < -0.18) {
                    vz = -vz * E_SLATE
                }
                val onSlate = b.z <= ballR + 1e-4 && vz <= 0.05

                if (onSlate) {
                    val cx = vx - wy * ballR
                    val cy = vy + wx * ballR
                    val slip = hypot(cx, cy)
                    if (slip > 0.025) {
                        val dec = MU_SLIDE * GRAVITY * DT
                        val k = min(dec, slip) / slip
                        val ax = -cx * k
                        val ay = -cy * k
                        vx += ax
                        vy += ay
                        val spinK = 2.5 / ballR
                        wx += ay * spinK
                        wy += -ax * spinK
                    } else {
                        val vMag = hypot(vx, vy)
                        if (vMag > 0.008) {
                            val dec = MU_ROLL * GRAVITY * DT
                            val f = ((vMag - dec).coerceAtLeast(0.0)) / vMag
                            vx *= f
                            vy *= f
                            wx = -vy / ballR
                            wy = vx / ballR
                        } else {
                            vx = 0.0; vy = 0.0; wx = 0.0; wy = 0.0
                        }
                    }
                    val spinDec = MU_SPIN_Z * GRAVITY / ballR * DT
                    wz = when {
                        wz > spinDec -> wz - spinDec
                        wz < -spinDec -> wz + spinDec
                        else -> 0.0
                    }
                    vz = 0.0
                } else {
                    vz -= GRAVITY * DT
                }

                var x = b.x + vx * DT
                var y = b.y + vy * DT
                var z = b.z + vz * DT

                if (z < ballR) {
                    z = ballR
                    vz = if (vz < -0.18) -vz * E_SLATE else 0.0
                }

                if (b.id == 0 && z > maxCueZ) maxCueZ = z

                // 2. Check pocket capture (only when low enough to actually drop into the pocket well,
                //    not while jumping/flying across the cushion lip!)
                val railH = railHeightFor(ballR)
                var status = b.status
                if (z < railH * 0.96 + ballR * 0.28) {
                    val pIdx = POCKETS.indexOfFirst { (px0, py0) -> hypot(x - px0, y - py0) < pocketR }
                    if (pIdx >= 0) {
                        status = BallStatus.POCKETED
                        events.add(ShotEvent.Pocketed(b.id, pIdx))
                        if (b.id == 0) events.add(ShotEvent.Foul("SCRATCH"))
                    }
                }

                // 3. Cushion bounce, wooden rail-top rebound, OR fly cleanly off the outer table edge!
                if (status == BallStatus.ON_TABLE) {
                    val xLimit = HALF_W - ballR
                    val yLimit = HALF_H - ballR
                    val offX = HALF_W + RAIL_W + ballR * 0.55
                    val offY = HALF_H + RAIL_W + ballR * 0.55
                    val clearsRail = z > railH + ballR * 0.35
                    val overWoodRail = (abs(x) > HALF_W && abs(x) <= HALF_W + RAIL_W) ||
                        (abs(y) > HALF_H && abs(y) <= HALF_H + RAIL_W)
                    val overPocketMouth = POCKETS.any { (px0, py0) -> hypot(x - px0, y - py0) < pocketR * 1.12 }

                    if (abs(x) > offX || abs(y) > offY) {
                        status = BallStatus.OFF_TABLE
                        events.add(ShotEvent.OffTable(b.id))
                        events.add(ShotEvent.Foul(if (b.id == 0) "CUE OFF TABLE" else "BALL #${b.id} OFF TABLE"))
                    } else if (overWoodRail && !overPocketMouth && z <= RAIL_TOP_Z + ballR && z >= RAIL_TOP_Z - ballR * 0.35 && vz < 0.0) {
                        // Landing on top of the walnut rail: bounce off the wood instead of clipping through!
                        z = RAIL_TOP_Z + ballR
                        vz = -vz * 0.56
                        vx *= 0.96
                        vy *= 0.96
                        // Gently nudge inward if near the inner bevel lip so rail skims can drop back onto felt
                        if (abs(x) in HALF_W..(HALF_W + 0.032)) vx -= (if (x > 0) 0.45 else -0.45)
                        if (abs(y) in HALF_H..(HALF_H + 0.032)) vy -= (if (y > 0) 0.45 else -0.45)
                        events.add(ShotEvent.RailHit(b.id))
                        if (b.id != 0) breakRailIds.add(b.id)
                        if (firstHitId != null) railAfterContactIds.add(b.id)
                    } else {
                        if (x < -xLimit || x > xLimit) {
                            if (!clearsRail && !overPocketMouth) {
                                val oldVx = vx
                                x = x.coerceIn(-xLimit, xLimit)
                                vx = -oldVx * E_RAIL
                                val dvx = vx - oldVx
                                val noseZ = (railH - ballR).coerceAtLeast(0.0)
                                wy += (noseZ * dvx) / (0.4 * ballR * ballR)
                                val targetWy = vx / ballR
                                wy = wy * 0.45 + targetWy * 0.55
                                val railSign = if (x > 0) 1.0 else -1.0
                                vy = vy * RAIL_TANGENT_KEEP - wz * ballR * 0.28 * railSign
                                wz *= 0.58
                                events.add(ShotEvent.RailHit(b.id))
                                if (b.id != 0) breakRailIds.add(b.id)
                                if (firstHitId != null) railAfterContactIds.add(b.id)
                            }
                        }
                        if (y < -yLimit || y > yLimit) {
                            if (!clearsRail && !overPocketMouth) {
                                val oldVy = vy
                                y = y.coerceIn(-yLimit, yLimit)
                                vy = -oldVy * E_RAIL
                                val dvy = vy - oldVy
                                val noseZ = (railH - ballR).coerceAtLeast(0.0)
                                wx += -(noseZ * dvy) / (0.4 * ballR * ballR)
                                val targetWx = -vy / ballR
                                wx = wx * 0.45 + targetWx * 0.55
                                val railSign = if (y > 0) 1.0 else -1.0
                                vx = vx * RAIL_TANGENT_KEEP + wz * ballR * 0.28 * railSign
                                wz *= 0.58
                                events.add(ShotEvent.RailHit(b.id))
                                if (b.id != 0) breakRailIds.add(b.id)
                                if (firstHitId != null) railAfterContactIds.add(b.id)
                            }
                        }
                    }
                }

                // Integrate 3D orientation quaternion from world angular velocity: dq = 0.5 * (0, w) * q * dt
                var qx = b.qx
                var qy = b.qy
                var qz = b.qz
                var qw = b.qw
                if (wx != 0.0 || wy != 0.0 || wz != 0.0) {
                    val halfDt = 0.5 * DT
                    val dqx = (wx * qw + wy * qz - wz * qy) * halfDt
                    val dqy = (-wx * qz + wy * qw + wz * qx) * halfDt
                    val dqz = (wx * qy - wy * qx + wz * qw) * halfDt
                    val dqw = (-wx * qx - wy * qy - wz * qz) * halfDt
                    val nqx = qx + dqx
                    val nqy = qy + dqy
                    val nqz = qz + dqz
                    val nqw = qw + dqw
                    val qLen = sqrt(nqx * nqx + nqy * nqy + nqz * nqz + nqw * nqw)
                    if (qLen > 1e-9) {
                        qx = nqx / qLen
                        qy = nqy / qLen
                        qz = nqz / qLen
                        qw = nqw / qLen
                    }
                }

                if (status == BallStatus.ON_TABLE && (hypot(vx, vy) > 0.015 || abs(vz) > 0.02 || z > ballR + 0.002 || abs(wz) > 0.25)) {
                    anyMoving = true
                }
                state[i] = b.copy(
                    x = x, y = y, z = z,
                    vx = vx, vy = vy, vz = vz,
                    wx = wx, wy = wy, wz = wz,
                    qx = qx, qy = qy, qz = qz, qw = qw,
                    status = status,
                )
            }

            // 4. Ball-to-ball 3D collisions + jump-clearance detection
            val curCue = state.firstOrNull { it.id == 0 && it.status == BallStatus.ON_TABLE }
            for (i in 0 until state.size) {
                var a = state[i]
                if (a.status != BallStatus.ON_TABLE) continue
                for (j in i + 1 until state.size) {
                    var b = state[j]
                    if (b.status != BallStatus.ON_TABLE) continue

                    val dx = b.x - a.x
                    val dy = b.y - a.y
                    val dz = b.z - a.z
                    val dXY = hypot(dx, dy)
                    val d3 = sqrt(dx * dx + dy * dy + dz * dz)

                    // Record clean jump clearance when the airborne cue ball sails over an object ball
                    if (a.id == 0 && curCue != null && dXY < ballR * 1.4 && (a.z - b.z) > ballR * 1.9 && b.id !in clearedIds) {
                        clearedIds.add(b.id)
                        events.add(ShotEvent.ClearedBall(b.id))
                    }

                    val minD = ballR * 2.0
                    if (d3 < minD && d3 > 1e-6) {
                        val nx = dx / d3
                        val ny = dy / d3
                        val nz = dz / d3

                        // Separate overlapping spheres
                        val overlap = (minD - d3) * 0.5
                        a = a.copy(x = a.x - nx * overlap, y = a.y - ny * overlap, z = max(ballR, a.z - nz * overlap))
                        b = b.copy(x = b.x + nx * overlap, y = b.y + ny * overlap, z = max(ballR, b.z + nz * overlap))

                        // Relative velocity along 3D normal
                        val rvx = b.vx - a.vx
                        val rvy = b.vy - a.vy
                        val rvz = b.vz - a.vz
                        val vn = rvx * nx + rvy * ny + rvz * nz

                        if (vn < 0.0) {
                            val jImpulse = -(1.0 + E_BALL) * vn * 0.5
                            val ix = nx * jImpulse
                            val iy = ny * jImpulse
                            val iz = nz * jImpulse
                            a = a.copy(vx = a.vx - ix, vy = a.vy - iy, vz = a.vz - iz)
                            b = b.copy(vx = b.vx + ix, vy = b.vy + iy, vz = b.vz + iz)

                            // Tangent throw friction (simplified gearing/spin transfer)
                            val tvx = rvx - vn * nx
                            val tvy = rvy - vn * ny
                            val tvz = rvz - vn * nz
                            val tMag = sqrt(tvx * tvx + tvy * tvy + tvz * tvz)
                            if (tMag > 1e-4) {
                                val jt = min(MU_BALL * abs(jImpulse), tMag * 0.20)
                                val tx = (tvx / tMag) * jt
                                val ty = (tvy / tMag) * jt
                                val tz = (tvz / tMag) * jt
                                a = a.copy(vx = a.vx + tx, vy = a.vy + ty, vz = a.vz + tz, wz = a.wz * 0.90)
                                b = b.copy(vx = b.vx - tx, vy = b.vy - ty, vz = b.vz - tz, wz = b.wz * 0.90)
                            }

                            if (a.id == 0 || b.id == 0) {
                                val other = if (a.id == 0) b.id else a.id
                                if (firstHitId == null) firstHitId = other
                                events.add(ShotEvent.BallHit(other))
                            }
                            anyMoving = true
                        }
                        state[i] = a
                        state[j] = b
                    }
                }
            }

            if (step % frameStride == 0 || !anyMoving) {
                frames.add(snap(state))
            }
            if (!anyMoving && step > 10) break
        }

        // Report notable jump height if the cue ball clearly lifted off the slate
        if (maxCueZ > ballR * 1.45) {
            val hopMm = ((maxCueZ - ballR) * 1000.0).toInt()
            events.add(0, ShotEvent.Jumped(hopMm))
        }
        // Legal jumps require a downward/elevated strike; low-tip flat scoop jumps are fouls
        if (tipY < -0.22 && elevDeg < 16.0 && maxCueZ > ballR + 0.014) {
            events.add(ShotEvent.Foul("ILLEGAL SCOOP"))
        }
        if (firstHitId == null) {
            events.add(ShotEvent.Foul("NO BALL HIT"))
        }

        return ShotResult(frames, state, events, maxCueZ, clearedIds, firstHitId, breakRailIds, railAfterContactIds)
    }

    private fun snap(balls: List<Ball>): List<BallSnap> =
        balls.map {
            BallSnap(
                id = it.id,
                x = it.x.toFloat(),
                y = it.y.toFloat(),
                z = it.z.toFloat(),
                status = it.status,
                qx = it.qx.toFloat(),
                qy = it.qy.toFloat(),
                qz = it.qz.toFloat(),
                qw = it.qw.toFloat(),
            )
        }
}
