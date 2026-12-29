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
 * Pure-Kotlin deterministic physics & ICF rules engine for Carrom 3D.
 * Zero Android dependencies so every shot, collision, foul, and Queen rule is unit-tested.
 */
object CarromEngine {
    // Regulation Carrom board dimensions (meters): 74 cm × 74 cm inner playing area
    const val HALF = 0.37f
    const val FRAME_W = 0.048f
    const val FRAME_H = 0.028f

    const val POCKET_R = 0.0265f
    const val POCKET_OFFSET = HALF - 0.011f

    const val COIN_R = 0.0158f
    const val COIN_H = 0.0072f
    const val COIN_MASS = 1.0f

    const val STRIKER_R = 0.0205f
    const val STRIKER_H = 0.0086f
    const val STRIKER_MASS = 2.85f

    const val BASELINE_OFF = 0.256f
    const val BASELINE_HALF_SPAN = 0.198f

    // Physics tuning (boric-powdered birch ply surface)
    const val SUB_DT = 1f / 240f
    const val MAX_SIM_SECONDS = 4.6f
    const val FRAME_STRIDE = 4 // 240 / 4 = 60 fps playback
    const val MAX_SPEED = 3.15f
    const val MIN_SPEED = 0.28f
    private const val FRICTION_DECEL = 0.72f // m/s² sliding Coulomb friction on powdered wood
    private const val RESTITUTION_DISC = 0.88f
    private const val RESTITUTION_WALL = 0.78f
    private const val STOP_SPEED = 0.008f
    private const val DROP_FRAMES = 16

    enum class DiscColor { WHITE, BLACK, QUEEN, STRIKER }
    enum class Mode { TWO_PLAYER, TWO_V_TWO }
    enum class QueenStatus { ON_BOARD, PENDING_COVER, COVERED }

    data class Disc(
        val id: Int,
        val color: DiscColor,
        val x: Float,
        val y: Float,
        val vx: Float = 0f,
        val vy: Float = 0f,
        val pocketed: Boolean = false,
        val dropProgress: Float = 0f,
    )

    data class ShotInput(
        val seat: Int,
        val strikerPos: Float, // [-BASELINE_HALF_SPAN .. +BASELINE_HALF_SPAN]
        val yawRad: Float,     // world angle in XY plane
        val power: Float,      // [0.05 .. 1.0]
    )

    data class ShotResult(
        val frames: List<List<Disc>>,
        val finalDiscs: List<Disc>,
        val pocketedIds: List<Int>,
        val strikerPocketed: Boolean,
        val hitCount: Int,
    )

    data class AimGuide(
        val startX: Float,
        val startY: Float,
        val hitX: Float,
        val hitY: Float,
        val hitDiscId: Int?,
        val hitIsWall: Boolean,
        val bounceEndX: Float?,
        val bounceEndY: Float?,
        val targetEndX: Float?,
        val targetEndY: Float?,
    )

    data class Match(
        val mode: Mode,
        val players: List<String>,          // size 2 or 4 (seat 0=bottom, 1=top in 2P; 0=bottom, 1=right, 2=top, 3=left in 2v2)
        val turnIdx: Int = 0,               // index into players
        val discs: List<Disc> = initialDiscs(),
        val queenStatus: QueenStatus = QueenStatus.ON_BOARD,
        val queenTeam: Int = -1,            // team 0 (WHITE) or team 1 (BLACK)
        val scores: List<Int> = listOf(0, 0),
        val fouls: List<Int> = listOf(0, 0),
        val strikerPos: Float = 0f,
        val shotCount: Int = 0,
        val winnerTeam: Int? = null,
        val lastNote: String = "Break the rack.",
        val lastEvents: List<String> = emptyList(),
    ) {
        val currentPlayer: String get() = players.getOrElse(turnIdx) { players.firstOrNull() ?: "ARYR" }
        val currentTeam: Int get() = teamForSeat(turnIdx, mode)
        val whiteLeft: Int get() = discs.count { it.color == DiscColor.WHITE && !it.pocketed }
        val blackLeft: Int get() = discs.count { it.color == DiscColor.BLACK && !it.pocketed }
    }

    val POCKETS: List<Pair<Float, Float>> = listOf(
        -POCKET_OFFSET to -POCKET_OFFSET,
        POCKET_OFFSET to -POCKET_OFFSET,
        POCKET_OFFSET to POCKET_OFFSET,
        -POCKET_OFFSET to POCKET_OFFSET,
    )

    fun teamForSeat(seat: Int, mode: Mode): Int = when (mode) {
        Mode.TWO_PLAYER -> seat.coerceIn(0, 1) % 2
        Mode.TWO_V_TWO -> seat.coerceIn(0, 3) % 2 // partners sit opposite: (0,2)=team 0 WHITE, (1,3)=team 1 BLACK
    }

    fun teamColor(team: Int): DiscColor = if (team == 0) DiscColor.WHITE else DiscColor.BLACK

    /** World seat index mapped to baseline angle: 0=bottom(-Y), 1=right(+X), 2=top(+Y), 3=left(-X). */
    fun visualSide(seat: Int, mode: Mode): Int = when (mode) {
        Mode.TWO_PLAYER -> if (seat % 2 == 0) 0 else 2
        Mode.TWO_V_TWO -> ((seat % 4) + 4) % 4
    }

    /** World XY coordinate for a striker sitting at [pos] along the baseline of [seat]. */
    fun strikerWorldPos(seat: Int, pos: Float, mode: Mode): Pair<Float, Float> {
        val clamped = pos.coerceIn(-BASELINE_HALF_SPAN, BASELINE_HALF_SPAN)
        return when (visualSide(seat, mode)) {
            0 -> clamped to -BASELINE_OFF       // bottom facing +Y
            1 -> BASELINE_OFF to clamped        // right facing -X
            2 -> -clamped to BASELINE_OFF       // top facing -Y
            else -> -BASELINE_OFF to -clamped   // left facing +X
        }
    }

    /** Default forward yaw pointing directly toward the center of the board for [seat]. */
    fun defaultYaw(seat: Int, mode: Mode): Float = when (visualSide(seat, mode)) {
        0 -> (PI * 0.5).toFloat()    // +Y
        1 -> PI.toFloat()            // -X
        2 -> (-PI * 0.5).toFloat()   // -Y
        else -> 0f                   // +X
    }

    /** Default camera yaw sitting directly behind [seat]'s baseline. */
    fun seatCameraYaw(seat: Int, mode: Mode): Float = when (visualSide(seat, mode)) {
        0 -> (-PI * 0.5).toFloat()
        1 -> 0f
        2 -> (PI * 0.5).toFloat()
        else -> PI.toFloat()
    }

    fun isStrikerValid(discs: List<Disc>, seat: Int, pos: Float, mode: Mode): Boolean {
        val (sx, sy) = strikerWorldPos(seat, pos, mode)
        val minGap = STRIKER_R + COIN_R + 0.0012f
        return discs.none { d ->
            !d.pocketed && d.color != DiscColor.STRIKER && hypot(d.x - sx, d.y - sy) < minGap
        }
    }

    /** Finds the nearest clear baseline position to [preferredPos], or [preferredPos] if the whole line is somehow packed. */
    fun nearestValidStrikerPos(discs: List<Disc>, seat: Int, preferredPos: Float, mode: Mode): Float {
        val pref = preferredPos.coerceIn(-BASELINE_HALF_SPAN, BASELINE_HALF_SPAN)
        if (isStrikerValid(discs, seat, pref, mode)) return pref
        for (step in 1..40) {
            val delta = step * 0.01f
            val r = (pref + delta).coerceAtMost(BASELINE_HALF_SPAN)
            if (isStrikerValid(discs, seat, r, mode)) return r
            val l = (pref - delta).coerceAtLeast(-BASELINE_HALF_SPAN)
            if (isStrikerValid(discs, seat, l, mode)) return l
        }
        return pref
    }

    /** Builds the classic hexagonal 19-coin Carrom rack (Queen center + alternating 6-ring + 12-ring) + striker. */
    fun initialDiscs(): List<Disc> {
        val list = ArrayList<Disc>(20)
        val gap = COIN_R * 2.02f
        // ID 0 = Queen at center
        list.add(Disc(0, DiscColor.QUEEN, 0f, 0f))
        var nextId = 1
        // Inner ring of 6 alternating WHITE / BLACK
        for (i in 0 until 6) {
            val a = Math.toRadians(i * 60.0 + 30.0)
            val color = if (i % 2 == 0) DiscColor.WHITE else DiscColor.BLACK
            list.add(Disc(nextId++, color, (cos(a) * gap).toFloat(), (sin(a) * gap).toFloat()))
        }
        // Outer ring of 12: 6 corners at 2*gap and 6 midpoints at sqrt(3)*gap
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0 + 30.0)
            val r = if (i % 2 == 0) gap * 2f else gap * sqrt(3f)
            // Classic star pattern: corners WHITE on even angles, BLACK on odd midpoints
            val color = if (i % 2 == 0) DiscColor.WHITE else DiscColor.BLACK
            list.add(Disc(nextId++, color, (cos(a) * r).toFloat(), (sin(a) * r).toFloat()))
        }
        // Striker (ID 99) resting on seat 0's baseline
        list.add(Disc(99, DiscColor.STRIKER, 0f, -BASELINE_OFF))
        return list
    }

    fun newMatch(mode: Mode, players: List<String>): Match {
        val normalized = when (mode) {
            Mode.TWO_PLAYER -> if (players.size >= 2) players.take(2) else listOf("ARYR", "ARYK")
            Mode.TWO_V_TWO -> if (players.size >= 4) players.take(4) else listOf("ARYR", "ARYK", "NIKK", "AYUR")
        }
        val discs = initialDiscs()
        return Match(
            mode = mode,
            players = normalized,
            turnIdx = 0,
            discs = discs,
            strikerPos = 0f,
            lastNote = "${normalized[0]} breaks · WHITE",
        )
    }

    fun radiusOf(color: DiscColor): Float = if (color == DiscColor.STRIKER) STRIKER_R else COIN_R
    fun massOf(color: DiscColor): Float = if (color == DiscColor.STRIKER) STRIKER_MASS else COIN_MASS

    fun withStrikerPlaced(discs: List<Disc>, seat: Int, pos: Float, mode: Mode): List<Disc> {
        val (sx, sy) = strikerWorldPos(seat, pos, mode)
        return discs.map { d ->
            if (d.color == DiscColor.STRIKER) d.copy(x = sx, y = sy, vx = 0f, vy = 0f, pocketed = false, dropProgress = 0f)
            else d
        }
    }

    /** Deterministic 240 Hz sliding-disc physics simulation producing 60 fps snapshot frames. */
    fun simulateShot(discs: List<Disc>, shot: ShotInput, mode: Mode): ShotResult {
        val (sx, sy) = strikerWorldPos(shot.seat, shot.strikerPos, mode)
        val p = shot.power.coerceIn(0.05f, 1.0f)
        val speed = MIN_SPEED + (MAX_SPEED - MIN_SPEED) * p * (0.45f + 0.55f * p)
        val work = discs.map { d ->
            if (d.color == DiscColor.STRIKER) {
                d.copy(
                    x = sx, y = sy,
                    vx = cos(shot.yawRad) * speed,
                    vy = sin(shot.yawRad) * speed,
                    pocketed = false,
                    dropProgress = 0f,
                )
            } else {
                d.copy(vx = 0f, vy = 0f)
            }
        }.toMutableList()

        val pocketedOrder = ArrayList<Int>()
        var strikerPocketed = false
        var hitCount = 0
        val frames = ArrayList<List<Disc>>(180)
        val dropTick = HashMap<Int, Int>()

        val maxSteps = (MAX_SIM_SECONDS / SUB_DT).toInt()
        for (step in 0 until maxSteps) {
            // 1. Advance positions and apply sliding friction
            for (i in work.indices) {
                val d = work[i]
                if (d.pocketed) {
                    val t = (dropTick[d.id] ?: 0) + 1
                    dropTick[d.id] = t
                    val dp = min(1f, t.toFloat() / (DROP_FRAMES * FRAME_STRIDE))
                    if (dp != d.dropProgress) work[i] = d.copy(dropProgress = dp)
                    continue
                }
                val sp = hypot(d.vx, d.vy)
                if (sp <= STOP_SPEED) {
                    if (d.vx != 0f || d.vy != 0f) work[i] = d.copy(vx = 0f, vy = 0f)
                    continue
                }
                val nx = d.x + d.vx * SUB_DT
                val ny = d.y + d.vy * SUB_DT
                val decel = FRICTION_DECEL * SUB_DT
                val newSp = max(0f, sp - decel)
                val scale = newSp / sp
                work[i] = d.copy(x = nx, y = ny, vx = d.vx * scale, vy = d.vy * scale)
            }

            // 2. Check corner pockets (capture smoothly as disc center enters pocket mouth)
            for (i in work.indices) {
                val d = work[i]
                if (d.pocketed) continue
                val r = radiusOf(d.color)
                val captureR = POCKET_R + if (d.color == DiscColor.STRIKER) 0.002f else 0.006f
                for ((px, py) in POCKETS) {
                    if (hypot(d.x - px, d.y - py) < captureR - r * 0.25f) {
                        work[i] = d.copy(x = px, y = py, vx = 0f, vy = 0f, pocketed = true, dropProgress = 0.01f)
                        dropTick[d.id] = 0
                        if (d.color == DiscColor.STRIKER) strikerPocketed = true
                        else pocketedOrder.add(d.id)
                        break
                    }
                }
            }

            // 3. Disc-disc elastic collisions (two relaxation passes for clean rack break)
            repeat(2) { pass ->
                for (i in 0 until work.size) {
                    if (work[i].pocketed) continue
                    for (j in i + 1 until work.size) {
                        val a = work[i]
                        if (a.pocketed) break
                        val ra = radiusOf(a.color)
                        val ma = massOf(a.color)
                        val b = work[j]
                        if (b.pocketed) continue
                        val rb = radiusOf(b.color)
                        val mb = massOf(b.color)
                        val dx = b.x - a.x
                        val dy = b.y - a.y
                        val distSq = dx * dx + dy * dy
                        val minDist = ra + rb
                        if (distSq >= minDist * minDist || distSq < 1e-10f) continue
                        val dist = sqrt(distSq)
                        val nx = dx / dist
                        val ny = dy / dist
                        val overlap = minDist - dist
                        val invA = 1f / ma
                        val invB = 1f / mb
                        val invSum = invA + invB
                        val corr = overlap / invSum
                        val ax = a.x - nx * corr * invA
                        val ay = a.y - ny * corr * invA
                        val bx = b.x + nx * corr * invB
                        val by = b.y + ny * corr * invB

                        var avx = a.vx; var avy = a.vy
                        var bvx = b.vx; var bvy = b.vy
                        if (pass == 0) {
                            val rvx = bvx - avx
                            val rvy = bvy - avy
                            val velAlong = rvx * nx + rvy * ny
                            if (velAlong < 0f) {
                                val impulse = -(1f + RESTITUTION_DISC) * velAlong / invSum
                                avx -= impulse * invA * nx
                                avy -= impulse * invA * ny
                                bvx += impulse * invB * nx
                                bvy += impulse * invB * ny
                                if (a.color == DiscColor.STRIKER || b.color == DiscColor.STRIKER) hitCount++
                            }
                        }
                        work[i] = a.copy(x = ax, y = ay, vx = avx, vy = avy)
                        work[j] = b.copy(x = bx, y = by, vx = bvx, vy = bvy)
                    }
                }
            }

            // 4. Inner hardwood frame wall bounces (ignore corner zones directly inside pocket mouth)
            for (i in work.indices) {
                val d = work[i]
                if (d.pocketed) continue
                val r = radiusOf(d.color)
                val limit = HALF - r
                var x = d.x; var y = d.y; var vx = d.vx; var vy = d.vy
                val nearCorner = abs(x) > HALF - POCKET_R * 1.45f && abs(y) > HALF - POCKET_R * 1.45f
                if (!nearCorner) {
                    if (x > limit) { x = limit; if (vx > 0f) vx = -vx * RESTITUTION_WALL }
                    else if (x < -limit) { x = -limit; if (vx < 0f) vx = -vx * RESTITUTION_WALL }
                    if (y > limit) { y = limit; if (vy > 0f) vy = -vy * RESTITUTION_WALL }
                    else if (y < -limit) { y = -limit; if (vy < 0f) vy = -vy * RESTITUTION_WALL }
                    if (x != d.x || y != d.y || vx != d.vx || vy != d.vy) {
                        work[i] = d.copy(x = x, y = y, vx = vx, vy = vy)
                    }
                } else {
                    // Hard backstop behind pocket mouth so nothing can ever escape off the board
                    val hard = HALF + 0.008f
                    if (x > hard) { x = hard; vx = -abs(vx) * 0.4f }
                    else if (x < -hard) { x = -hard; vx = abs(vx) * 0.4f }
                    if (y > hard) { y = hard; vy = -abs(vy) * 0.4f }
                    else if (y < -hard) { y = -hard; vy = abs(vy) * 0.4f }
                    work[i] = d.copy(x = x, y = y, vx = vx, vy = vy)
                }
            }

            if (step % FRAME_STRIDE == 0) {
                frames.add(work.toList())
            }

            val anyMoving = work.any { !it.pocketed && hypot(it.vx, it.vy) > STOP_SPEED }
            val anyDropping = work.any { it.pocketed && it.dropProgress < 1f }
            if (step > 8 && !anyMoving && !anyDropping) {
                if (frames.isEmpty() || frames.last() != work) frames.add(work.toList())
                break
            }
        }

        // Normalize resting discs
        val finalDiscs = work.map { d ->
            if (d.pocketed) d.copy(vx = 0f, vy = 0f, dropProgress = 1f)
            else d.copy(vx = 0f, vy = 0f, dropProgress = 0f)
        }
        if (frames.isEmpty()) frames.add(finalDiscs)

        return ShotResult(
            frames = frames,
            finalDiscs = finalDiscs,
            pocketedIds = pocketedOrder,
            strikerPocketed = strikerPocketed,
            hitCount = hitCount,
        )
    }

    /** Places a returned coin (Queen or foul due penalty) as close to center (0,0) as possible without overlap. */
    fun placeNearCenter(discs: List<Disc>, coinId: Int): List<Disc> {
        val target = discs.firstOrNull { it.id == coinId } ?: return discs
        val minGap = COIN_R * 2.08f
        var bestX = 0f
        var bestY = 0f
        var found = discs.none { !it.pocketed && it.id != coinId && it.color != DiscColor.STRIKER && hypot(it.x, it.y) < minGap }
        if (!found) {
            outer@ for (ring in 1..12) {
                val r = ring * COIN_R * 2.15f
                val samples = ring * 10
                for (k in 0 until samples) {
                    val a = (k.toFloat() / samples) * (2f * PI.toFloat())
                    val cx = cos(a) * r
                    val cy = sin(a) * r
                    if (abs(cx) > HALF - COIN_R * 2f || abs(cy) > HALF - COIN_R * 2f) continue
                    val ok = discs.none {
                        !it.pocketed && it.id != coinId && it.color != DiscColor.STRIKER && hypot(it.x - cx, it.y - cy) < minGap
                    }
                    if (ok) {
                        bestX = cx; bestY = cy; found = true
                        break@outer
                    }
                }
            }
        }
        return discs.map { d ->
            if (d.id == target.id) d.copy(x = bestX, y = bestY, vx = 0f, vy = 0f, pocketed = false, dropProgress = 0f)
            else d
        }
    }

    /** Applies full ICF Carrom rules after a shot finishes. */
    fun evaluateShot(match: Match, result: ShotResult): Match {
        if (match.winnerTeam != null) return match
        val team = match.currentTeam
        val myColor = teamColor(team)
        val oppTeam = 1 - team
        val events = ArrayList<String>()

        var discs = result.finalDiscs
        val pocketedCoins = result.pocketedIds.mapNotNull { id -> discs.firstOrNull { it.id == id } }
        val ownPots = pocketedCoins.filter { it.color == myColor }
        val oppPots = pocketedCoins.filter { it.color == teamColor(oppTeam) }
        val queenPottedNow = pocketedCoins.any { it.color == DiscColor.QUEEN }

        var qStatus = match.queenStatus
        var qTeam = match.queenTeam
        val fouls = match.fouls.toMutableList()
        var keepTurn = false

        // 1. Track Queen status
        if (queenPottedNow) {
            if (ownPots.isNotEmpty() && !result.strikerPocketed) {
                qStatus = QueenStatus.COVERED
                qTeam = team
                events.add("QUEEN COVERED")
            } else {
                qStatus = QueenStatus.PENDING_COVER
                qTeam = team
                events.add("QUEEN · COVER NEXT")
            }
        } else if (qStatus == QueenStatus.PENDING_COVER && qTeam == team) {
            if (ownPots.isNotEmpty() && !result.strikerPocketed) {
                qStatus = QueenStatus.COVERED
                events.add("QUEEN COVERED")
            } else {
                val queenId = discs.firstOrNull { it.color == DiscColor.QUEEN }?.id
                if (queenId != null) discs = placeNearCenter(discs, queenId)
                qStatus = QueenStatus.ON_BOARD
                qTeam = -1
                events.add("QUEEN RETURNED")
            }
        }

        // 2. Striker foul -> due penalty (return 1 own pocketed coin to center) + return pending Queen if held
        if (result.strikerPocketed) {
            fouls[team] = fouls[team] + 1
            events.add("STRIKER FOUL")
            if (qStatus == QueenStatus.PENDING_COVER && qTeam == team) {
                val queenId = discs.firstOrNull { it.color == DiscColor.QUEEN }?.id
                if (queenId != null) discs = placeNearCenter(discs, queenId)
                qStatus = QueenStatus.ON_BOARD
                qTeam = -1
                events.add("QUEEN RETURNED")
            }
            val penaltyCoin = discs.firstOrNull { it.color == myColor && it.pocketed }
            if (penaltyCoin != null) {
                discs = placeNearCenter(discs, penaltyCoin.id)
                events.add("DUE PENALTY")
            }
            keepTurn = false
        } else {
            if (ownPots.size >= 2) events.add("DOUBLE POT ×${ownPots.size}")
            else if (ownPots.size == 1 && !queenPottedNow && !(match.queenStatus == QueenStatus.PENDING_COVER && match.queenTeam == team)) {
                events.add("CLEAN POT")
            }
            if (oppPots.isNotEmpty()) events.add("OPPONENT COIN IN")
            keepTurn = ownPots.isNotEmpty() || queenPottedNow
        }

        // 3. Check win condition (all 9 of either team's coins cleared)
        val whiteLeft = discs.count { it.color == DiscColor.WHITE && !it.pocketed }
        val blackLeft = discs.count { it.color == DiscColor.BLACK && !it.pocketed }
        var winnerTeam: Int? = null
        val scores = match.scores.toMutableList()

        if (whiteLeft == 0 || blackLeft == 0) {
            winnerTeam = if (whiteLeft == 0 && blackLeft == 0) team
            else if (whiteLeft == 0) 0 else 1
            val loserLeft = if (winnerTeam == 0) blackLeft else whiteLeft
            val queenBonus = if (qStatus == QueenStatus.COVERED && qTeam == winnerTeam) 3 else 0
            scores[winnerTeam] = scores[winnerTeam] + loserLeft + queenBonus
            if (qStatus == QueenStatus.COVERED && qTeam == 1 - winnerTeam) {
                scores[1 - winnerTeam] = scores[1 - winnerTeam] + 3
            }
            events.add("${if (winnerTeam == 0) "WHITE" else "BLACK"} WINS · +${loserLeft + queenBonus}")
            keepTurn = false
        }

        val nextTurn = if (winnerTeam != null || keepTurn) match.turnIdx else (match.turnIdx + 1) % match.players.size
        val nextStrikerPos = nearestValidStrikerPos(discs, nextTurn, 0f, match.mode)
        val placedDiscs = withStrikerPlaced(discs, nextTurn, nextStrikerPos, match.mode)
        val note = when {
            events.isNotEmpty() -> events.joinToString(" · ")
            result.hitCount == 0 -> "MISS · ${match.players[nextTurn]}'S TURN"
            else -> "${match.players[nextTurn]}'S TURN"
        }

        return match.copy(
            turnIdx = nextTurn,
            discs = placedDiscs,
            queenStatus = qStatus,
            queenTeam = qTeam,
            scores = scores,
            fouls = fouls,
            strikerPos = nextStrikerPos,
            shotCount = match.shotCount + 1,
            winnerTeam = winnerTeam,
            lastNote = note,
            lastEvents = events,
        )
    }

    /** Fast analytic ray-circle & ray-wall cast for the 3D aim guide, ghost striker, and target arrow. */
    fun computeAimGuide(discs: List<Disc>, seat: Int, strikerPos: Float, yawRad: Float, mode: Mode): AimGuide {
        val (sx, sy) = strikerWorldPos(seat, strikerPos, mode)
        val dx = cos(yawRad)
        val dy = sin(yawRad)
        var bestT = 10f
        var hitId: Int? = null
        var hitWall = false

        // Intersect active coins with swept circle radius (STRIKER_R + COIN_R)
        val sumR = STRIKER_R + COIN_R
        for (d in discs) {
            if (d.pocketed || d.color == DiscColor.STRIKER) continue
            val ocX = sx - d.x
            val ocY = sy - d.y
            val b = ocX * dx + ocY * dy
            val c = ocX * ocX + ocY * ocY - sumR * sumR
            val discr = b * b - c
            if (discr < 0f) continue
            val t = -b - sqrt(discr)
            if (t > 0.002f && t < bestT) {
                bestT = t
                hitId = d.id
            }
        }

        // Intersect board walls at ±(HALF - STRIKER_R)
        val lim = HALF - STRIKER_R
        var wallNormalX = 0f
        var wallNormalY = 0f
        fun tryWall(t: Float, nx: Float, ny: Float) {
            if (t > 0.002f && t < bestT) {
                bestT = t; hitId = null; hitWall = true; wallNormalX = nx; wallNormalY = ny
            }
        }
        if (dx > 1e-5f) tryWall((lim - sx) / dx, -1f, 0f)
        if (dx < -1e-5f) tryWall((-lim - sx) / dx, 1f, 0f)
        if (dy > 1e-5f) tryWall((lim - sy) / dy, 0f, -1f)
        if (dy < -1e-5f) tryWall((-lim - sy) / dy, 0f, 1f)

        val hx = sx + dx * bestT
        val hy = sy + dy * bestT

        var bounceEndX: Float? = null
        var bounceEndY: Float? = null
        var targetEndX: Float? = null
        var targetEndY: Float? = null

        if (hitId != null) {
            val hitDisc = discs.first { it.id == hitId }
            val nx = hitDisc.x - hx
            val ny = hitDisc.y - hy
            val nLen = hypot(nx, ny).coerceAtLeast(1e-5f)
            val ux = nx / nLen
            val uy = ny / nLen
            targetEndX = hitDisc.x + ux * 0.19f
            targetEndY = hitDisc.y + uy * 0.19f
        } else if (hitWall) {
            val dot = dx * wallNormalX + dy * wallNormalY
            val rx = dx - 2f * dot * wallNormalX
            val ry = dy - 2f * dot * wallNormalY
            bounceEndX = (hx + rx * 0.24f).coerceIn(-lim, lim)
            bounceEndY = (hy + ry * 0.24f).coerceIn(-lim, lim)
        }

        return AimGuide(
            startX = sx,
            startY = sy,
            hitX = hx,
            hitY = hy,
            hitDiscId = hitId,
            hitIsWall = hitWall,
            bounceEndX = bounceEndX,
            bounceEndY = bounceEndY,
            targetEndX = targetEndX,
            targetEndY = targetEndY,
        )
    }
}
