package app.taiga.games

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Pure-Kotlin deterministic 3D Marble Race physics engine (zero Android imports).
 * Shared seed + track preset produces the exact same geometry, obstacles, boost pads,
 * marble bumps, and podium finish order across every phone.
 */
object MarbleRaceEngine {
    const val TRACK_LEN = 42f
    const val MARBLE_R = 0.095f
    const val DT = 1f / 60f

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
            halfW = 0.86f,
            slope = 0.17f,
            bedRgbA = floatArrayOf(0.14f, 0.16f, 0.21f),
            bedRgbB = floatArrayOf(0.19f, 0.22f, 0.28f),
            railRgb = floatArrayOf(0.96f, 0.34f, 0.10f),
            accentRgb = floatArrayOf(0.98f, 0.78f, 0.18f),
        ),
        SPLIT_CANYON(
            "SPLIT CANYON",
            halfW = 1.12f,
            slope = 0.15f,
            bedRgbA = floatArrayOf(0.20f, 0.14f, 0.12f),
            bedRgbB = floatArrayOf(0.27f, 0.18f, 0.14f),
            railRgb = floatArrayOf(0.86f, 0.56f, 0.20f),
            accentRgb = floatArrayOf(0.24f, 0.86f, 0.74f),
        ),
        PINBALL(
            "PINBALL DROP",
            halfW = 1.02f,
            slope = 0.21f,
            bedRgbA = floatArrayOf(0.11f, 0.15f, 0.18f),
            bedRgbB = floatArrayOf(0.15f, 0.22f, 0.25f),
            railRgb = floatArrayOf(0.18f, 0.72f, 0.96f),
            accentRgb = floatArrayOf(1.0f, 0.30f, 0.52f),
        ),
        SPIRAL(
            "SERPENTINE",
            halfW = 0.78f,
            slope = 0.19f,
            bedRgbA = floatArrayOf(0.13f, 0.17f, 0.14f),
            bedRgbB = floatArrayOf(0.18f, 0.24f, 0.19f),
            railRgb = floatArrayOf(0.82f, 0.68f, 0.36f),
            accentRgb = floatArrayOf(0.98f, 0.42f, 0.14f),
        ),
    }

    enum class ObstacleKind { BUMPER, BOOST, DIVIDER, CHICANE_L, CHICANE_R }

    data class Obstacle(
        val s: Float,
        val lat: Float,
        val kind: ObstacleKind,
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
    )

    private val RACERS = listOf(
        Triple("ARYR", floatArrayOf(1.00f, 0.28f, 0.08f), 0),
        Triple("ARYK", floatArrayOf(0.16f, 0.62f, 0.96f), 1),
        Triple("NIKK", floatArrayOf(0.96f, 0.80f, 0.14f), 2),
        Triple("SAHA", floatArrayOf(0.24f, 0.86f, 0.52f), 3),
        Triple("KAVI", floatArrayOf(0.76f, 0.42f, 0.98f), 4),
    )

    fun trackPoint(s: Float, preset: TrackPreset = TrackPreset.HAIRPIN): TrackSample {
        val u = s.coerceIn(0f, TRACK_LEN)
        val x = u
        val y: Float
        val dyDs: Float
        val z: Float
        val halfW: Float
        when (preset) {
            TrackPreset.HAIRPIN -> {
                y = sin(u * 0.30f) * 2.5f + sin(u * 0.12f) * 1.4f
                dyDs = cos(u * 0.30f) * 2.5f * 0.30f + cos(u * 0.12f) * 1.4f * 0.12f
                z = -u * preset.slope + sin(u * 0.36f) * 0.32f
                halfW = preset.halfW
            }
            TrackPreset.SPLIT_CANYON -> {
                y = sin(u * 0.16f) * 1.8f
                dyDs = cos(u * 0.16f) * 1.8f * 0.16f
                z = -u * preset.slope + cos(u * 0.22f) * 0.25f
                halfW = preset.halfW + sin(u * 0.28f) * 0.22f
            }
            TrackPreset.PINBALL -> {
                y = sin(u * 0.22f) * 1.4f + cos(u * 0.42f) * 0.45f
                dyDs = cos(u * 0.22f) * 1.4f * 0.22f - sin(u * 0.42f) * 0.45f * 0.42f
                // Steeper roller-coaster drops
                z = -u * preset.slope + sin(u * 0.52f) * 0.44f
                halfW = preset.halfW
            }
            TrackPreset.SPIRAL -> {
                y = sin(u * 0.42f) * 3.1f
                dyDs = cos(u * 0.42f) * 3.1f * 0.42f
                z = -u * preset.slope + sin(u * 0.28f) * 0.26f
                halfW = preset.halfW
            }
        }
        val len = hypot(1f, dyDs).coerceAtLeast(1e-5f)
        val tx = 1f / len
        val ty = dyDs / len
        val rx = ty
        val ry = -tx
        return TrackSample(u, x, y, z, tx, ty, rx, ry, halfW)
    }

    fun buildTrackSamples(preset: TrackPreset, count: Int = 112): List<TrackSample> =
        List(count) { i -> trackPoint(TRACK_LEN * i / (count - 1).coerceAtLeast(1), preset) }

    fun generateObstacles(seed: Long, preset: TrackPreset): List<Obstacle> {
        val rng = Random(seed * 73L + preset.ordinal * 997L)
        val out = ArrayList<Obstacle>()
        var s = 4.2f
        while (s < TRACK_LEN - 4.5f) {
            when (preset) {
                TrackPreset.HAIRPIN -> {
                    val roll = rng.nextFloat()
                    when {
                        roll < 0.40f -> out.add(Obstacle(s, (rng.nextFloat() - 0.5f) * 0.8f, ObstacleKind.BUMPER))
                        roll < 0.65f -> out.add(Obstacle(s, (rng.nextFloat() - 0.5f) * 0.9f, ObstacleKind.BOOST))
                        roll < 0.82f -> out.add(Obstacle(s, -0.35f, ObstacleKind.CHICANE_L))
                        else -> out.add(Obstacle(s, 0.35f, ObstacleKind.CHICANE_R))
                    }
                    s += 3.6f + rng.nextFloat() * 1.4f
                }
                TrackPreset.SPLIT_CANYON -> {
                    out.add(Obstacle(s, 0f, ObstacleKind.DIVIDER))
                    out.add(Obstacle(s + 1.4f, if (rng.nextBoolean()) -0.62f else 0.62f, ObstacleKind.BOOST))
                    s += 5.4f
                }
                TrackPreset.PINBALL -> {
                    // Dense staggered pinball bumper rows + occasional boost strip
                    out.add(Obstacle(s, -0.45f, ObstacleKind.BUMPER))
                    out.add(Obstacle(s, 0.45f, ObstacleKind.BUMPER))
                    out.add(Obstacle(s + 1.4f, 0f, if (rng.nextFloat() < 0.35f) ObstacleKind.BOOST else ObstacleKind.BUMPER))
                    s += 3.4f
                }
                TrackPreset.SPIRAL -> {
                    val roll = rng.nextFloat()
                    if (roll < 0.5f) {
                        out.add(Obstacle(s, (rng.nextFloat() - 0.5f) * 0.55f, ObstacleKind.BOOST))
                    } else {
                        out.add(Obstacle(s, if (rng.nextBoolean()) -0.34f else 0.34f, ObstacleKind.CHICANE_L))
                    }
                    s += 3.8f + rng.nextFloat() * 1.2f
                }
            }
        }
        return out
    }

    fun startRace(seed: Long = 2026L, preset: TrackPreset = TrackPreset.HAIRPIN): RaceState {
        val rng = Random(seed)
        val startMarbles = RACERS.mapIndexed { idx, (name, rgb, id) ->
            val lat = (-0.52f + idx * 0.26f).coerceIn(-(preset.halfW - MARBLE_R * 2f), preset.halfW - MARBLE_R * 2f)
            val tp = trackPoint(0.2f, preset)
            MarbleState(
                id = id,
                name = name,
                r = rgb[0],
                g = rgb[1],
                b = rgb[2],
                s = 0.2f + rng.nextFloat() * 0.12f,
                lateral = lat,
                vS = 1.9f + rng.nextFloat() * 0.55f,
                vLat = (rng.nextFloat() - 0.5f) * 0.3f,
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
        val nextTime = state.time + dt
        val rng = Random(state.seed * 31L + preset.ordinal * 17L + (nextTime * 1000f).toLong())
        val updated = state.marbles.map { m ->
            if (m.finishTime != null) return@map m
            val slopeBoost = 2.6f + max(0f, -cos(m.s * 0.38f)) * 1.9f
            val weave = sin(m.s * 0.30f) * 0.9f
            val jitter = (rng.nextFloat() - 0.5f) * 1.7f

            var vS = (m.vS + (slopeBoost + jitter * 0.3f) * dt).coerceIn(2.0f, 8.2f)
            var vLat = (m.vLat + (weave + jitter) * dt).coerceIn(-2.8f, 2.8f)
            vS *= 0.995f
            vLat *= 0.985f

            var s = m.s + vS * dt
            var lat = m.lateral + vLat * dt

            // React to seeded track obstacles
            for (ob in state.obstacles) {
                val ds = abs(s - ob.s)
                if (ds > 0.55f) continue
                val dLat = lat - ob.lat
                when (ob.kind) {
                    ObstacleKind.BUMPER -> if (ds < 0.24f && abs(dLat) < 0.24f) {
                        val push = if (dLat >= 0f) 1f else -1f
                        vLat += push * 2.1f
                        vS = max(2.2f, vS * 0.91f)
                        lat += push * 0.08f
                    }
                    ObstacleKind.BOOST -> if (ds < 0.48f && abs(dLat) < 0.28f) {
                        vS = (vS + 3.8f * dt).coerceAtMost(8.8f)
                    }
                    ObstacleKind.DIVIDER -> if (ds < 0.52f && abs(dLat) < 0.19f) {
                        val push = if (dLat >= 0f) 1f else -1f
                        lat = ob.lat + push * 0.22f
                        vLat += push * 1.1f
                    }
                    ObstacleKind.CHICANE_L -> if (ds < 0.26f && lat < -0.10f) {
                        vLat = abs(vLat) + 1.4f
                        lat = -0.06f
                    }
                    ObstacleKind.CHICANE_R -> if (ds < 0.26f && lat > 0.10f) {
                        vLat = -abs(vLat) - 1.4f
                        lat = 0.06f
                    }
                }
            }

            val tp = trackPoint(s, preset)
            val maxLat = tp.halfW - MARBLE_R
            if (lat > maxLat) {
                lat = maxLat
                vLat = -abs(vLat) * 0.68f
                vS *= 0.97f
            } else if (lat < -maxLat) {
                lat = -maxLat
                vLat = abs(vLat) * 0.68f
                vS *= 0.97f
            }

            val finishTime = if (s >= TRACK_LEN - 0.7f) nextTime else null
            m.copy(
                s = s.coerceAtMost(TRACK_LEN),
                lateral = lat,
                vS = vS,
                vLat = vLat,
                x = tp.x + tp.rx * lat,
                y = tp.y + tp.ry * lat,
                z = tp.z + MARBLE_R,
                finishTime = finishTime,
            )
        }.toMutableList()

        // Pairwise marble bumping
        for (i in updated.indices) {
            for (j in i + 1 until updated.size) {
                val a = updated[i]
                val b = updated[j]
                if (a.finishTime != null || b.finishTime != null) continue
                val dx = b.x - a.x
                val dy = b.y - a.y
                val dist = sqrt(dx * dx + dy * dy)
                val minD = MARBLE_R * 2.08f
                if (dist in 1e-4f..minD) {
                    val push = (minD - dist) * 0.52f
                    val ny = if (b.lateral >= a.lateral) 1f else -1f
                    val maxLat = trackPoint(a.s, preset).halfW - MARBLE_R
                    updated[i] = a.copy(
                        lateral = (a.lateral - ny * push).coerceIn(-maxLat, maxLat),
                        vLat = a.vLat - ny * 0.55f,
                    )
                    updated[j] = b.copy(
                        lateral = (b.lateral + ny * push).coerceIn(-maxLat, maxLat),
                        vLat = b.vLat + ny * 0.55f,
                    )
                }
            }
        }

        val winner = state.winner ?: updated.filter { it.finishTime != null }.minByOrNull { it.finishTime!! }?.name
        val allDone = updated.all { it.finishTime != null } || nextTime > 26f
        return RaceState(
            seed = state.seed,
            preset = preset,
            time = nextTime,
            marbles = updated,
            obstacles = state.obstacles,
            finished = allDone,
            winner = winner,
        )
    }

    fun leaderboard(state: RaceState): List<MarbleState> =
        state.marbles.sortedWith(
            compareBy<MarbleState> { it.finishTime ?: Float.POSITIVE_INFINITY }
                .thenByDescending { it.s },
        )
}
