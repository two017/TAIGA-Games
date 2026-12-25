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
 * Shared seed produces the exact same track, bumper impulses, and podium order.
 */
object MarbleRaceEngine {
    const val TRACK_LEN = 36f
    const val TRACK_HALF_W = 0.88f
    const val MARBLE_R = 0.095f
    const val DT = 1f / 60f

    data class TrackSample(
        val s: Float,       // progress along track [0..TRACK_LEN]
        val x: Float,
        val y: Float,
        val z: Float,
        val tx: Float,      // unit forward tangent
        val ty: Float,
        val rx: Float,      // unit right vector (perpendicular in XY)
        val ry: Float,
    )

    data class MarbleState(
        val id: Int,
        val name: String,
        val r: Float,
        val g: Float,
        val b: Float,
        val s: Float,       // progress along centerline
        val lateral: Float, // offset across track width [-TRACK_HALF_W..+TRACK_HALF_W]
        val vS: Float,      // speed along track
        val vLat: Float,    // lateral velocity
        val x: Float,
        val y: Float,
        val z: Float,
        val finishTime: Float? = null,
    )

    data class RaceState(
        val seed: Long,
        val time: Float,
        val marbles: List<MarbleState>,
        val finished: Boolean,
        val winner: String?,
    )

    private val RACERS = listOf(
        Triple("ARYR", floatArrayOf(1.00f, 0.28f, 0.08f), 0),
        Triple("ARYK", floatArrayOf(0.16f, 0.62f, 0.96f), 1),
        Triple("NIKK", floatArrayOf(0.95f, 0.80f, 0.14f), 2),
        Triple("SAHA", floatArrayOf(0.24f, 0.84f, 0.52f), 3),
        Triple("KAVI", floatArrayOf(0.76f, 0.42f, 0.98f), 4),
    )

    fun trackPoint(s: Float): TrackSample {
        val u = s.coerceIn(0f, TRACK_LEN)
        val x = u
        val y = sin(u * 0.28f) * 2.1f + sin(u * 0.11f) * 1.4f
        val z = -u * 0.16f + sin(u * 0.34f) * 0.28f

        val dyDs = cos(u * 0.28f) * 2.1f * 0.28f + cos(u * 0.11f) * 1.4f * 0.11f
        val len = hypot(1f, dyDs).coerceAtLeast(1e-5f)
        val tx = 1f / len
        val ty = dyDs / len
        val rx = ty
        val ry = -tx
        return TrackSample(u, x, y, z, tx, ty, rx, ry)
    }

    fun buildTrackSamples(count: Int = 96): List<TrackSample> =
        List(count) { i -> trackPoint(TRACK_LEN * i / (count - 1).coerceAtLeast(1)) }

    fun startRace(seed: Long = 2026L): RaceState {
        val rng = Random(seed)
        val startMarbles = RACERS.mapIndexed { idx, (name, rgb, id) ->
            val lat = -0.58f + idx * 0.29f
            val tp = trackPoint(0.2f)
            MarbleState(
                id = id,
                name = name,
                r = rgb[0],
                g = rgb[1],
                b = rgb[2],
                s = 0.2f + rng.nextFloat() * 0.08f,
                lateral = lat,
                vS = 1.6f + rng.nextFloat() * 0.6f,
                vLat = (rng.nextFloat() - 0.5f) * 0.25f,
                x = tp.x + tp.rx * lat,
                y = tp.y + tp.ry * lat,
                z = tp.z + MARBLE_R,
            )
        }
        return RaceState(seed = seed, time = 0f, marbles = startMarbles, finished = false, winner = null)
    }

    fun step(state: RaceState, dt: Float = DT): RaceState {
        if (state.finished) return state
        val nextTime = state.time + dt
        val rng = Random(state.seed * 31L + (nextTime * 1000f).toLong())
        val updated = state.marbles.map { m ->
            if (m.finishTime != null) return@map m
            val slopeBoost = 2.4f + max(0f, -cos(m.s * 0.34f)) * 1.4f
            val weave = sin(m.s * 0.28f) * 0.85f
            val jitter = (rng.nextFloat() - 0.5f) * 1.8f

            var vS = (m.vS + (slopeBoost + jitter * 0.35f) * dt).coerceIn(1.8f, 6.4f)
            var vLat = (m.vLat + (weave + jitter) * dt).coerceIn(-2.2f, 2.2f)
            vS *= 0.996f
            vLat *= 0.985f

            var s = m.s + vS * dt
            var lat = m.lateral + vLat * dt

            // Subtle chevron bumpers in the middle of the track for dramatic overtakes
            val bumperPhase = abs((s % 4.5f) - 2.25f)
            if (bumperPhase < 0.22f && abs(lat) < 0.24f) {
                vLat += if (lat >= 0f) 1.5f else -1.5f
                vS *= 0.92f
            }

            // Guardrail bounce
            val maxLat = TRACK_HALF_W - MARBLE_R
            if (lat > maxLat) {
                lat = maxLat
                vLat = -abs(vLat) * 0.65f
                vS *= 0.97f
            } else if (lat < -maxLat) {
                lat = -maxLat
                vLat = abs(vLat) * 0.65f
                vS *= 0.97f
            }

            val tp = trackPoint(s)
            val finishTime = if (s >= TRACK_LEN - 0.6f) nextTime else null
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

        // Simple pairwise marble bumping so pack battles feel physical
        for (i in updated.indices) {
            for (j in i + 1 until updated.size) {
                val a = updated[i]
                val b = updated[j]
                if (a.finishTime != null || b.finishTime != null) continue
                val dx = b.x - a.x
                val dy = b.y - a.y
                val dist = sqrt(dx * dx + dy * dy)
                val minD = MARBLE_R * 2.05f
                if (dist in 1e-4f..minD) {
                    val push = (minD - dist) * 0.5f
                    val ny = if (b.lateral >= a.lateral) 1f else -1f
                    updated[i] = a.copy(lateral = (a.lateral - ny * push).coerceIn(-(TRACK_HALF_W - MARBLE_R), TRACK_HALF_W - MARBLE_R), vLat = a.vLat - ny * 0.45f)
                    updated[j] = b.copy(lateral = (b.lateral + ny * push).coerceIn(-(TRACK_HALF_W - MARBLE_R), TRACK_HALF_W - MARBLE_R), vLat = b.vLat + ny * 0.45f)
                }
            }
        }

        val winner = state.winner ?: updated.filter { it.finishTime != null }.minByOrNull { it.finishTime!! }?.name
        val allDone = updated.all { it.finishTime != null } || nextTime > 25f
        return RaceState(
            seed = state.seed,
            time = nextTime,
            marbles = updated,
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
