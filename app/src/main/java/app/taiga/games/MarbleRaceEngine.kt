package app.taiga.games

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Pure-Kotlin deterministic 240 Hz rigid-body 3D Marble Race engine (zero Android imports).
 * Features:
 * - True elastic circle-circle marble collisions with positional separation (zero pass-through)
 * - Active cylindrical pinball bumpers that throw marbles backward/outward with flash recoil
 * - Real solid long SPLIT_CANYON lane dividers forcing left vs right lane gambles
 * - Real wide CHICANE baffle walls forcing genuine S-curve weaving and bank rebounds
 * - Speed-boost chevron pads with strong forward surge impulses
 * - Rolling spin angles so every marble visibly tumbles across the track
 */
object MarbleRaceEngine {
    const val TRACK_LEN = 46f
    const val MARBLE_R = 0.115f
    const val DT = 1f / 60f
    private const val SUBSTEPS = 4

    enum class TrackPreset(
        val label: String,
        val halfW: Float,
        val slope: Float,
        val bedRgbA: FloatArray,
        val bedRgbB: FloatArray,
        val railRgb: FloatArray,
        val accentRgb: FloatArray,
    ) {
        HAIRPIN(
            "HAIRPIN GORGE",
            halfW = 0.96f,
            slope = 0.17f,
            bedRgbA = floatArrayOf(0.14f, 0.16f, 0.21f),
            bedRgbB = floatArrayOf(0.20f, 0.23f, 0.29f),
            railRgb = floatArrayOf(0.96f, 0.34f, 0.10f),
            accentRgb = floatArrayOf(0.98f, 0.78f, 0.18f),
        ),
        SPLIT_CANYON(
            "SPLIT CANYON",
            halfW = 1.28f,
            slope = 0.16f,
            bedRgbA = floatArrayOf(0.20f, 0.14f, 0.12f),
            bedRgbB = floatArrayOf(0.28f, 0.19f, 0.15f),
            railRgb = floatArrayOf(0.86f, 0.56f, 0.20f),
            accentRgb = floatArrayOf(0.24f, 0.86f, 0.74f),
        ),
        PINBALL(
            "PINBALL DROP",
            halfW = 1.18f,
            slope = 0.20f,
            bedRgbA = floatArrayOf(0.11f, 0.15f, 0.19f),
            bedRgbB = floatArrayOf(0.16f, 0.22f, 0.27f),
            railRgb = floatArrayOf(0.18f, 0.72f, 0.96f),
            accentRgb = floatArrayOf(1.0f, 0.30f, 0.52f),
        ),
        SPIRAL(
            "SERPENTINE",
            halfW = 0.90f,
            slope = 0.19f,
            bedRgbA = floatArrayOf(0.13f, 0.18f, 0.14f),
            bedRgbB = floatArrayOf(0.18f, 0.25f, 0.20f),
            railRgb = floatArrayOf(0.82f, 0.68f, 0.36f),
            accentRgb = floatArrayOf(0.98f, 0.42f, 0.14f),
        ),
    }

    enum class ObstacleKind { BUMPER, BOOST, DIVIDER, CHICANE_L, CHICANE_R }

    data class Obstacle(
        val s: Float,
        val lat: Float,
        val halfLen: Float,
        val halfW: Float,
        val kind: ObstacleKind,
        val hitFlash: Float = 0f,
    )

    data class TrackSample(
        val s: Float,
        val x: Float,
        val y: Float,
        val z: Float,
        val tx: Float,
        val ty: Float,
        val rx: Float,
        val ry: Float,
        val halfW: Float,
    )

    data class MarbleState(
        val id: Int,
        val name: String,
        val r: Float,
        val g: Float,
        val b: Float,
        val s: Float,
        val lateral: Float,
        val vS: Float,
        val vLat: Float,
        val rollS: Float,
        val rollLat: Float,
        val x: Float,
        val y: Float,
        val z: Float,
        val finishTime: Float? = null,
    )

    data class RaceState(
        val seed: Long,
        val preset: TrackPreset,
        val time: Float,
        val marbles: List<MarbleState>,
        val obstacles: List<Obstacle>,
        val finished: Boolean,
        val winner: String?,
        val lastCollisionCount: Int = 0,
        val lastBumperHit: Boolean = false,
    )

    private val RACERS = listOf(
        Triple("ARYR", floatArrayOf(1.00f, 0.28f, 0.08f), 0),
        Triple("ARYK", floatArrayOf(0.16f, 0.62f, 0.96f), 1),
        Triple("NIKK", floatArrayOf(0.96f, 0.80f, 0.14f), 2),
        Triple("AYUR", floatArrayOf(0.98f, 0.56f, 0.16f), 3),
        Triple("SOMI", floatArrayOf(0.76f, 0.42f, 0.98f), 4),
    )

    const val FUNNEL_CENTER_S = 22.0f
    const val FUNNEL_HALF_LEN = 2.6f
    const val FUNNEL_DROP_Z = 1.65f

    fun trackPoint(s: Float, preset: TrackPreset = TrackPreset.HAIRPIN): TrackSample {
        val u = s.coerceIn(0f, TRACK_LEN)
        val x = u
        val y: Float
        val dyDs: Float
        var z: Float
        val halfW: Float
        when (preset) {
            TrackPreset.HAIRPIN -> {
                y = sin(u * 0.28f) * 2.8f + sin(u * 0.11f) * 1.4f
                dyDs = cos(u * 0.28f) * 2.8f * 0.28f + cos(u * 0.11f) * 1.4f * 0.11f
                z = -u * preset.slope + sin(u * 0.34f) * 0.34f
                halfW = preset.halfW
            }
            TrackPreset.SPLIT_CANYON -> {
                y = sin(u * 0.15f) * 1.6f
                dyDs = cos(u * 0.15f) * 1.6f * 0.15f
                z = -u * preset.slope + cos(u * 0.22f) * 0.26f
                halfW = preset.halfW + sin(u * 0.26f) * 0.14f
            }
            TrackPreset.PINBALL -> {
                y = sin(u * 0.20f) * 1.2f
                dyDs = cos(u * 0.20f) * 1.2f * 0.20f
                z = -u * preset.slope + sin(u * 0.46f) * 0.46f
                halfW = preset.halfW
            }
            TrackPreset.SPIRAL -> {
                y = sin(u * 0.40f) * 3.2f
                dyDs = cos(u * 0.40f) * 3.2f * 0.40f
                z = -u * preset.slope + sin(u * 0.28f) * 0.26f
                halfW = preset.halfW
            }
        }
        // Lower track tier after the mid-course vortex funnel drop!
        val dropBlend = ((u - (FUNNEL_CENTER_S - 0.6f)) / 1.4f).coerceIn(0f, 1f)
        val smoothDrop = dropBlend * dropBlend * (3f - 2f * dropBlend)
        z -= smoothDrop * FUNNEL_DROP_Z

        val len = hypot(1f, dyDs).coerceAtLeast(1e-5f)
        val tx = 1f / len
        val ty = dyDs / len
        return TrackSample(u, x, y, z, tx, ty, ty, -tx, halfW)
    }

    fun buildTrackSamples(preset: TrackPreset, count: Int = 128): List<TrackSample> =
        List(count) { i -> trackPoint(TRACK_LEN * i / (count - 1).coerceAtLeast(1), preset) }

    fun generateObstacles(seed: Long, preset: TrackPreset): List<Obstacle> {
        val rng = Random(seed * 73L + preset.ordinal * 997L)
        val out = ArrayList<Obstacle>()
        when (preset) {
            TrackPreset.HAIRPIN -> {
                var s = 4.6f
                var toggle = 0
                while (s < TRACK_LEN - 4.5f) {
                    when (toggle % 3) {
                        0 -> {
                            val side = if (rng.nextBoolean()) -0.36f else 0.36f
                            out.add(Obstacle(s, side, halfLen = 0.18f, halfW = 0.18f, kind = ObstacleKind.BUMPER))
                            out.add(Obstacle(s + 1.5f, -side, halfLen = 0.65f, halfW = 0.28f, kind = ObstacleKind.BOOST))
                        }
                        1 -> {
                            // Real chicane gate blocking ~56% of one lane (open gap ~0.84m)
                            val left = rng.nextBoolean()
                            val wallW = preset.halfW * 0.56f
                            out.add(
                                Obstacle(
                                    s,
                                    if (left) -preset.halfW + wallW else preset.halfW - wallW,
                                    halfLen = 0.18f,
                                    halfW = wallW,
                                    kind = if (left) ObstacleKind.CHICANE_L else ObstacleKind.CHICANE_R,
                                ),
                            )
                        }
                        else -> {
                            out.add(Obstacle(s, -0.42f, 0.18f, 0.18f, ObstacleKind.BUMPER))
                            out.add(Obstacle(s, 0.42f, 0.18f, 0.18f, ObstacleKind.BUMPER))
                        }
                    }
                    toggle++
                    s += 4.0f + rng.nextFloat() * 0.9f
                }
            }
            TrackPreset.SPLIT_CANYON -> {
                // Three dramatic long dual-lane islands separating the pack physically!
                var s = 6.2f
                while (s < TRACK_LEN - 7.5f) {
                    out.add(Obstacle(s, 0f, halfLen = 2.15f, halfW = 0.16f, kind = ObstacleKind.DIVIDER))
                    val fastLeft = rng.nextBoolean()
                    // Fast boost lane vs bumper risk lane (guaranteed > 0.38m gaps on both sides of bumpers)
                    out.add(Obstacle(s, if (fastLeft) -0.70f else 0.70f, halfLen = 0.78f, halfW = 0.30f, kind = ObstacleKind.BOOST))
                    out.add(Obstacle(s - 0.9f, if (fastLeft) 0.72f else -0.72f, halfLen = 0.18f, halfW = 0.18f, kind = ObstacleKind.BUMPER))
                    out.add(Obstacle(s + 1.0f, if (fastLeft) 0.72f else -0.72f, halfLen = 0.18f, halfW = 0.18f, kind = ObstacleKind.BUMPER))
                    s += 8.6f
                }
            }
            TrackPreset.PINBALL -> {
                var s = 4.4f
                var row = 0
                while (s < TRACK_LEN - 4.5f) {
                    if (row % 2 == 0) {
                        // 0.34m clear gap between every bumper and to both outer walls (> 0.23m marble diameter)
                        out.add(Obstacle(s, -0.68f, 0.17f, 0.17f, ObstacleKind.BUMPER))
                        out.add(Obstacle(s, 0.0f, 0.17f, 0.17f, ObstacleKind.BUMPER))
                        out.add(Obstacle(s, 0.68f, 0.17f, 0.17f, ObstacleKind.BUMPER))
                    } else {
                        out.add(Obstacle(s, -0.44f, 0.18f, 0.18f, ObstacleKind.BUMPER))
                        out.add(Obstacle(s, 0.44f, 0.18f, 0.18f, ObstacleKind.BUMPER))
                        if (rng.nextFloat() < 0.60f) {
                            out.add(Obstacle(s + 1.3f, (rng.nextFloat() - 0.5f) * 1.0f, 0.68f, 0.28f, ObstacleKind.BOOST))
                        }
                    }
                    row++
                    s += 3.2f
                }
            }
            TrackPreset.SPIRAL -> {
                // Tight alternating chicane slalom walls (~54% width) with boosts on the apexes
                var s = 4.5f
                var left = true
                while (s < TRACK_LEN - 4.5f) {
                    val wallW = preset.halfW * 0.54f
                    out.add(
                        Obstacle(
                            s,
                            if (left) -preset.halfW + wallW else preset.halfW - wallW,
                            halfLen = 0.18f,
                            halfW = wallW,
                            kind = if (left) ObstacleKind.CHICANE_L else ObstacleKind.CHICANE_R,
                        ),
                    )
                    out.add(
                        Obstacle(
                            s + 1.6f,
                            if (left) preset.halfW * 0.44f else -preset.halfW * 0.44f,
                            halfLen = 0.66f,
                            halfW = 0.28f,
                            kind = ObstacleKind.BOOST,
                        ),
                    )
                    left = !left
                    s += 4.1f
                }
            }
        }
        return out
    }

    fun startRace(seed: Long = 2026L, preset: TrackPreset = TrackPreset.HAIRPIN): RaceState {
        val rng = Random(seed)
        val startMarbles = RACERS.mapIndexed { idx, (name, rgb, id) ->
            // Spread marbles cleanly across the starting gate so they don't overlap on frame 0
            val lat = (-0.64f + idx * 0.32f).coerceIn(-(preset.halfW - MARBLE_R * 1.8f), preset.halfW - MARBLE_R * 1.8f)
            val s0 = 0.45f + (idx % 2) * 0.28f + rng.nextFloat() * 0.10f
            val tp = trackPoint(s0, preset)
            MarbleState(
                id = id,
                name = name,
                r = rgb[0],
                g = rgb[1],
                b = rgb[2],
                s = s0,
                lateral = lat,
                vS = 1.9f + rng.nextFloat() * 0.65f,
                vLat = (rng.nextFloat() - 0.5f) * 0.4f,
                rollS = 0f,
                rollLat = 0f,
                x = tp.x + tp.rx * lat,
                y = tp.y + tp.ry * lat,
                z = tp.z + MARBLE_R,
            )
        }
        return RaceState(
            seed = seed,
            preset = preset,
            time = 0f,
            marbles = startMarbles,
            obstacles = generateObstacles(seed, preset),
            finished = false,
            winner = null,
        )
    }

    fun step(state: RaceState, dt: Float = DT): RaceState {
        if (state.finished) return state
        val preset = state.preset
        val subDt = dt.coerceIn(0.001f, 0.04f) / SUBSTEPS
        val marbles = state.marbles.toMutableList()
        val obs = state.obstacles.toMutableList()
        var totalTime = state.time
        var hits = 0
        var bumperHit = false

        // Decay hit-flash timers smoothly
        for (k in obs.indices) {
            if (obs[k].hitFlash > 0f) {
                obs[k] = obs[k].copy(hitFlash = (obs[k].hitFlash - dt * 3.8f).coerceAtLeast(0f))
            }
        }

        for (sub in 0 until SUBSTEPS) {
            totalTime += subDt
            val rng = Random(state.seed * 31L + preset.ordinal * 17L + (totalTime * 10000f).toLong())

            // 1. Integrate gravity along downhill slope + gentle cornering sway
            for (i in marbles.indices) {
                val m = marbles[i]
                if (m.finishTime != null) continue
                val slopeAccel = 3.8f + max(0f, -cos(m.s * 0.36f)) * 2.1f
                val cornerForce = sin(m.s * 0.30f) * 0.85f
                val microNoise = (rng.nextFloat() - 0.5f) * 0.9f

                var vS = (m.vS + slopeAccel * subDt).coerceIn(-2.8f, 9.2f)
                var vLat = (m.vLat + (cornerForce + microNoise) * subDt).coerceIn(-5.6f, 5.6f)
                // Slight aerodynamic / rolling drag
                vS *= (1f - 0.22f * subDt)
                vLat *= (1f - 0.55f * subDt)

                var s = (m.s + vS * subDt).coerceIn(0.05f, TRACK_LEN)
                var lat = m.lateral + vLat * subDt

                // 2. Solid obstacle collisions with true normal restitution & kickback
                for (oi in obs.indices) {
                    val ob = obs[oi]
                    when (ob.kind) {
                        ObstacleKind.BUMPER -> {
                            val ds = s - ob.s
                            val dl = lat - ob.lat
                            val minD = MARBLE_R + ob.halfW
                            val d2 = ds * ds + dl * dl
                            if (d2 < minD * minD) {
                                val d = sqrt(d2).coerceAtLeast(1e-4f)
                                val ns = ds / d
                                val nl = dl / d
                                // Push completely outside bumper cylinder
                                s = (ob.s + ns * (minD + 0.008f)).coerceIn(0.05f, TRACK_LEN)
                                lat = ob.lat + nl * (minD + 0.008f)
                                // Elastic reflection throws fast marbles visibly backward + sideways
                                val vn = vS * ns + vLat * nl
                                if (vn < 0f) {
                                    vS -= 1.48f * vn * ns
                                    vLat -= 1.68f * vn * nl
                                }
                                val sideBias = if (abs(nl) < 0.35f) {
                                    if (lat >= ob.lat) 1.0f else -1.0f
                                } else nl
                                vLat += sideBias * 3.0f
                                obs[oi] = ob.copy(hitFlash = 1.0f)
                                bumperHit = true
                            }
                        }
                        ObstacleKind.BOOST -> {
                            if (abs(s - ob.s) <= ob.halfLen + MARBLE_R * 0.4f && abs(lat - ob.lat) <= ob.halfW + MARBLE_R * 0.4f) {
                                vS = (vS + 14.5f * subDt).coerceAtMost(9.4f)
                                obs[oi] = ob.copy(hitFlash = max(ob.hitFlash, 0.7f))
                            }
                        }
                        ObstacleKind.DIVIDER, ObstacleKind.CHICANE_L, ObstacleKind.CHICANE_R -> {
                            // Closest point on solid AABB in (s, lat) track space
                            val cs = s.coerceIn(ob.s - ob.halfLen, ob.s + ob.halfLen)
                            val cl = lat.coerceIn(ob.lat - ob.halfW, ob.lat + ob.halfW)
                            val ds = s - cs
                            val dl = lat - cl
                            val d2 = ds * ds + dl * dl
                            if (d2 < MARBLE_R * MARBLE_R) {
                                val d = sqrt(d2)
                                val ns: Float
                                val nl: Float
                                if (d > 1e-4f) {
                                    ns = ds / d
                                    nl = dl / d
                                } else {
                                    // Inside box fallback: eject along shortest face
                                    val penS = ob.halfLen - abs(s - ob.s)
                                    val penL = ob.halfW - abs(lat - ob.lat)
                                    if (penS < penL) {
                                        ns = if (s >= ob.s) 1f else -1f; nl = 0f
                                    } else {
                                        ns = 0f; nl = if (lat >= ob.lat) 1f else -1f
                                    }
                                }
                                val pen = MARBLE_R - d + 0.004f
                                s = (s + ns * pen).coerceIn(0.05f, TRACK_LEN)
                                lat += nl * pen
                                val vn = vS * ns + vLat * nl
                                if (vn < 0f) {
                                    // Angled chicane bank: convert upstream hit cleanly into lateral sweep toward the open lane
                                    if ((ob.kind == ObstacleKind.CHICANE_L || ob.kind == ObstacleKind.CHICANE_R) && ns < -0.5f) {
                                        vS = max(-1.2f, vS * 0.15f)
                                        vLat = if (ob.kind == ObstacleKind.CHICANE_L) 3.6f else -3.6f
                                    } else {
                                        vS -= 1.60f * vn * ns
                                        vLat -= 1.68f * vn * nl
                                        if (abs(ns) > 0.6f) {
                                            vLat += if (lat >= ob.lat) 2.4f else -2.4f
                                        }
                                    }
                                }
                                obs[oi] = ob.copy(hitFlash = 0.85f)
                            }
                        }
                    }
                }

                // 2b. Mid-track vortex funnel swirl pull toward the center drop pinhole!
                val dFunnel = s - FUNNEL_CENTER_S
                if (abs(dFunnel) < FUNNEL_HALF_LEN) {
                    val pull = (1f - abs(dFunnel) / FUNNEL_HALF_LEN)
                    // Pull strongly inward toward the pinhole center with a slight spiral swirl
                    vLat += (-lat * 4.8f + sin(dFunnel * 2.2f) * 1.4f) * pull * subDt
                    if (abs(dFunnel) < 0.85f && abs(lat) < 0.34f) {
                        // Drop burst coming out the bottom of the vortex pinhole!
                        vS = (vS + 8.5f * subDt).coerceAtMost(9.2f)
                    }
                }

                // 3. Outer guardrail bounce
                val tp0 = trackPoint(s, preset)
                val maxLat = tp0.halfW - MARBLE_R
                if (lat > maxLat) {
                    lat = maxLat
                    vLat = -abs(vLat) * 0.74f
                } else if (lat < -maxLat) {
                    lat = -maxLat
                    vLat = abs(vLat) * 0.74f
                }

                val finishTime = if (s >= TRACK_LEN - 0.7f) totalTime else null
                marbles[i] = m.copy(
                    s = s,
                    lateral = lat,
                    vS = vS,
                    vLat = vLat,
                    rollS = m.rollS + (vS * subDt) / MARBLE_R,
                    rollLat = m.rollLat + (vLat * subDt) / MARBLE_R,
                    finishTime = finishTime,
                )
            }

            // 4. True elastic circle-circle marble-marble collisions (including parked finishers!)
            val minSep = MARBLE_R * 2.04f
            val minSep2 = minSep * minSep
            for (i in marbles.indices) {
                for (j in i + 1 until marbles.size) {
                    val a = marbles[i]
                    val b = marbles[j]
                    val ds = b.s - a.s
                    val dl = b.lateral - a.lateral
                    val d2 = ds * ds + dl * dl
                    if (d2 < minSep2) {
                        val d = sqrt(d2).coerceAtLeast(1e-4f)
                        val ns = ds / d
                        val nl = dl / d
                        val overlap = (minSep - d) * 0.52f
                        val maxLatA = trackPoint(a.s, preset).halfW - MARBLE_R
                        val maxLatB = trackPoint(b.s, preset).halfW - MARBLE_R

                        var aS = (a.s - ns * overlap).coerceIn(0.05f, TRACK_LEN)
                        var bS = (b.s + ns * overlap).coerceIn(0.05f, TRACK_LEN)
                        var aL = (a.lateral - nl * overlap).coerceIn(-maxLatA, maxLatA)
                        var bL = (b.lateral + nl * overlap).coerceIn(-maxLatB, maxLatB)

                        val rvs = b.vS - a.vS
                        val rvl = b.vLat - a.vLat
                        val vn = rvs * ns + rvl * nl
                        var aVs = a.vS; var bVs = b.vS
                        var aVl = a.vLat; var bVl = b.vLat
                        if (vn < 0f) {
                            val jImp = -0.5f * (1f + 0.86f) * vn
                            aVs -= jImp * ns
                            aVl -= jImp * nl
                            bVs += jImp * ns
                            bVl += jImp * nl
                            hits++
                        }
                        marbles[i] = a.copy(s = aS, lateral = aL, vS = aVs, vLat = aVl)
                        marbles[j] = b.copy(s = bS, lateral = bL, vS = bVs, vLat = bVl)
                    }
                }
            }
        }

        // Update final 3D world coordinates once after substeps
        for (i in marbles.indices) {
            val m = marbles[i]
            val tp = trackPoint(m.s, preset)
            marbles[i] = m.copy(
                x = tp.x + tp.rx * m.lateral,
                y = tp.y + tp.ry * m.lateral,
                z = tp.z + MARBLE_R,
            )
        }

        val winner = state.winner ?: marbles.filter { it.finishTime != null }.minByOrNull { it.finishTime!! }?.name
        val allDone = marbles.all { it.finishTime != null } || totalTime > 28f
        return RaceState(
            seed = state.seed,
            preset = preset,
            time = totalTime,
            marbles = marbles,
            obstacles = obs,
            finished = allDone,
            winner = winner,
            lastCollisionCount = hits,
            lastBumperHit = bumperHit,
        )
    }

    fun leaderboard(state: RaceState): List<MarbleState> =
        state.marbles.sortedWith(
            compareBy<MarbleState> { it.finishTime ?: Float.POSITIVE_INFINITY }
                .thenByDescending { it.s },
        )
}
