package app.taiga.games

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Pure-Kotlin match rules engine for Pool 3D (zero Android imports).
 * Complete regulation rule coverage across 6 variants:
 * - 8-BALL (2P): break 4-rail / pot rule, no-rail foul, wrong ball, early 8, scratch, scoop foul
 * - CUTTHROAT (2–5P): equal ball split + discarded remainders, choose group to defend on first pot,
 *   forbidden to hit your OWN group's ball first (opposite of 8-ball!), last surviving group wins
 * - 9-BALL (2P): diamond rack, lowest-ball-first, break 4-rail / pot rule, #9 wins legally
 * - SNOOKER (2P): 22-ball smaller radius ratio, Red->Color alternation, respotting colors, point fouls
 * - ROTATION (2P): 15-ball lowest-ball-first, ball-number points, first to 61 wins
 * - KILLER (2–5P): 3 lives each, pot any ball to stay safe, miss/foul loses a life, last alive wins
 */
/** Balls that may legally be struck first this turn. Empty means anything goes. */
fun legalTargets(state: Pool3DRules.MatchState, balls: List<Pool3D.Ball>): Set<Int> {
    val on = balls.filter { it.id != 0 && it.status == Pool3D.BallStatus.ON_TABLE }.map { it.id }.toSet()
    val me = state.currentPlayer
    return when (state.mode) {
        Pool3DRules.GameMode.EIGHT_BALL, Pool3DRules.GameMode.EIGHT_BALL_2V2 -> {
            val mine = when (state.groups[me]) {
                Pool3DRules.Group.SOLIDS -> on.filter { it in 1..7 }
                Pool3DRules.Group.STRIPES -> on.filter { it in 9..15 }
                else -> return on - 8
            }.toSet()
            mine.ifEmpty { on intersect setOf(8) }
        }
        Pool3DRules.GameMode.CUTTHROAT -> on - state.assignedBalls[me].orEmpty().toSet()
        Pool3DRules.GameMode.NINE_BALL, Pool3DRules.GameMode.ROTATION -> setOfNotNull(on.minOrNull())
        Pool3DRules.GameMode.SNOOKER -> {
            val colours = on.filter { it in 202..207 }.toSet()
            val reds = on.filter { it in 101..115 }.toSet()
            if (state.snookerNeedColor) colours else reds.ifEmpty { setOfNotNull(colours.minOrNull()) }
        }
        Pool3DRules.GameMode.KILLER -> emptySet()
    }
}

object Pool3DRules {
    enum class GameMode(val label: String, val playerCount: Int, val minPlayers: Int = playerCount, val maxPlayers: Int = playerCount) {
        EIGHT_BALL("8-BALL", 2, 2, 2),
        EIGHT_BALL_2V2("8-BALL 2V2", 4, 4, 4),
        CUTTHROAT("CUTTHROAT", 3, 2, 5),
        NINE_BALL("9-BALL", 2, 2, 2),
        SNOOKER("SNOOKER", 2, 2, 2),
        ROTATION("ROTATION", 2, 2, 5),
        KILLER("KILLER", 3, 2, 5),
    }

    enum class BreakChoice { ACCEPT, SELF_REBREAK, OPP_REBREAK }

    enum class Group(val label: String) {
        OPEN("OPEN"),
        SOLIDS("SOLIDS"),
        STRIPES("STRIPES"),
        LOW("1–5"),
        MID("6–10"),
        HIGH("11–15"),
    }

    data class MatchState(
        val mode: GameMode,
        val players: List<String>,
        val turnIdx: Int = 0,
        val groups: Map<String, Group> = emptyMap(),
        val assignedBalls: Map<String, List<Int>> = emptyMap(),
        val unassignedGroups: List<List<Int>> = emptyList(),
        val discardedBalls: List<Int> = emptyList(),
        val pendingGroupPicker: String? = null,
        val pendingBreakChoiceFor: String? = null,
        val lastBreaker: String? = null,
        val scores: Map<String, Int> = emptyMap(),
        val lives: Map<String, Int> = emptyMap(),
        val snookerNeedColor: Boolean = false,
        val isBreak: Boolean = true,
        val ballInHand: Boolean = true,
        val kitchenOnly: Boolean = true,
        val foulStreak: Map<String, Int> = emptyMap(),
        val winner: String? = null,
        val lastCall: String = "BREAK SHOT",
        val lastFoul: Boolean = false,
        val shotCount: Int = 0,
        val isLag: Boolean = false,
        val lagPlayers: List<String> = emptyList(),
        val lagIdx: Int = 0,
        val lagResults: Map<String, Double> = emptyMap(),
        val lagLabels: Map<String, String> = emptyMap(),
    ) {
        val currentPlayer: String
            get() = if (isLag && lagPlayers.isNotEmpty()) {
                lagPlayers.getOrElse(lagIdx % lagPlayers.size) { lagPlayers.first() }
            } else {
                players.getOrElse(turnIdx % players.size) { players.first() }
            }
    }

    fun isTeamEightBall(mode: GameMode): Boolean = mode == GameMode.EIGHT_BALL || mode == GameMode.EIGHT_BALL_2V2

    fun teamIndices(playerCount: Int, idx: Int): Pair<List<Int>, List<Int>> =
        if (playerCount == 4) {
            val myTeam = if (idx % 2 == 0) listOf(0, 2) else listOf(1, 3)
            val oppTeam = if (idx % 2 == 0) listOf(1, 3) else listOf(0, 2)
            myTeam to oppTeam
        } else {
            listOf(idx) to listOf((idx + 1) % playerCount.coerceAtLeast(1))
        }

    fun teamLabel(players: List<String>, indices: List<Int>): String =
        indices.mapNotNull { players.getOrNull(it) }.joinToString(" & ")

    fun ballRadiusFor(mode: GameMode): Double =
        if (mode == GameMode.SNOOKER) Pool3D.SNOOKER_BALL_R else Pool3D.BALL_R

    fun pocketRadiusFor(mode: GameMode): Double =
        if (mode == GameMode.SNOOKER) Pool3D.SNOOKER_POCKET_R else Pool3D.POCKET_R

    /** Who shoots in the lag: captains for 2v2, every player otherwise. */
    fun lagPlayersFor(mode: GameMode, players: List<String>): List<String> =
        if (mode == GameMode.EIGHT_BALL_2V2 && players.size >= 2) players.take(2) else players

    fun startMatch(
        mode: GameMode,
        players: List<String>,
        starter: Int = 0,
        useLag: Boolean = false,
    ): MatchState {
        val clean = players.take(mode.maxPlayers).let {
            if (it.size >= mode.minPlayers) it
            else if (mode == GameMode.EIGHT_BALL_2V2) listOf("ARYR", "ARYK", "NIKK", "AYUR")
            else if (mode == GameMode.CUTTHROAT || mode == GameMode.KILLER) listOf("ARYR", "ARYK", "NIKK")
            else listOf("ARYR", "ARYK")
        }
        val assigned = LinkedHashMap<String, List<Int>>()
        val unassigned = mutableListOf<List<Int>>()
        val discarded = mutableListOf<Int>()
        val initGroups = LinkedHashMap<String, Group>()
        val initScores = clean.associateWith { 0 }
        val initLives = clean.associateWith { if (mode == GameMode.KILLER) 3 else 0 }

        when (mode) {
            GameMode.EIGHT_BALL, GameMode.EIGHT_BALL_2V2 -> {
                clean.forEach { initGroups[it] = Group.OPEN }
            }
            GameMode.CUTTHROAT -> {
                val perPlayer = 15 / clean.size
                val usedCount = perPlayer * clean.size
                for (idx in clean.indices) {
                    val start = idx * perPlayer + 1
                    val grp = (start until start + perPlayer).toList()
                    unassigned.add(grp)
                    // Start OPEN — players choose which group to defend after the first legal pot!
                    initGroups[clean[idx]] = Group.OPEN
                }
                for (b in (usedCount + 1)..15) discarded.add(b)
            }
            GameMode.NINE_BALL, GameMode.SNOOKER, GameMode.ROTATION, GameMode.KILLER -> {
                clean.forEach { initGroups[it] = Group.OPEN }
            }
        }
        val discardNote = if (discarded.isNotEmpty()) " (DISC. #${discarded.joinToString(",")})" else ""
        val laggers = if (useLag && clean.size >= 2) lagPlayersFor(mode, clean) else emptyList()
        val lagOn = laggers.size >= 2
        return MatchState(
            mode = mode,
            players = clean,
            turnIdx = starter.mod(clean.size),
            groups = initGroups,
            assignedBalls = assigned,
            unassignedGroups = unassigned,
            discardedBalls = discarded,
            scores = initScores,
            lives = initLives,
            isBreak = !lagOn,
            ballInHand = true,
            kitchenOnly = true,
            lastCall = if (lagOn) "LAG · ${laggers.first()} TO SHOOT" else "${clean[starter.mod(clean.size)]} TO BREAK$discardNote",
            isLag = lagOn,
            lagPlayers = laggers,
            lagIdx = 0,
        )
    }

    /** Single cue ball behind the head string for a Lag shot down to the foot rail and back. */
    fun lagBalls(mode: GameMode): List<Pool3D.Ball> {
        val r = ballRadiusFor(mode)
        val x = if (mode == GameMode.SNOOKER) Pool3D.SNOOKER_HEAD_X - r * 2.0 else -Pool3D.HALF_W * 0.56
        return listOf(Pool3D.Ball(id = 0, x = x, y = 0.0, z = r))
    }

    /** Returns the starting rack (or single lag cue ball when lagging), omitting discarded Cutthroat balls. */
    fun startingBallsFor(match: MatchState, seed: Long = System.nanoTime()): List<Pool3D.Ball> {
        if (match.isLag) return lagBalls(match.mode)
        return when (match.mode) {
            GameMode.EIGHT_BALL, GameMode.EIGHT_BALL_2V2, GameMode.KILLER -> Pool3D.buildEightBallRack(seed)
            GameMode.ROTATION -> Pool3D.buildRotationRack(seed)
            GameMode.NINE_BALL -> Pool3D.buildNineBallRack(seed)
            GameMode.SNOOKER -> Pool3D.buildSnookerRack()
            GameMode.CUTTHROAT -> {
                val rack = Pool3D.buildEightBallRack(seed)
                if (match.discardedBalls.isEmpty()) rack
                else rack.filterNot { it.id in match.discardedBalls.toSet() }
            }
        }
    }

    /** Skips the lag immediately and racks the match for the current turn player. */
    fun skipLag(state: MatchState, seed: Long = System.nanoTime()): Pair<MatchState, List<Pool3D.Ball>> {
        val next = state.copy(
            isLag = false,
            lagPlayers = emptyList(),
            lagIdx = 0,
            lagResults = emptyMap(),
            lagLabels = emptyMap(),
            isBreak = true,
            ballInHand = true,
            kitchenOnly = true,
            lastCall = "${state.players[state.turnIdx.mod(state.players.size)]} TO BREAK",
        )
        return next to startingBallsFor(next, seed)
    }

    /**
     * Evaluates one Lag shot against authentic rules:
     * must strike the foot rail (+HALF_W), must not touch either side rail (±HALF_H),
     * and must stay on the table. Closest to the head rail (-HALF_W) wins the break!
     * Ties within 5 mm or all fouls trigger a re-lag.
     */
    fun evaluateLagShot(
        state: MatchState,
        res: Pool3D.ShotResult,
        seed: Long = System.nanoTime(),
    ): Pair<MatchState, List<Pool3D.Ball>> {
        val shooter = state.currentPlayer
        val r = ballRadiusFor(state.mode)
        val cueFinal = res.finalBalls.firstOrNull { it.id == 0 }
        var hitFootRail = false
        var hitSideRail = false
        for (frame in res.frames) {
            val c = frame.firstOrNull { it.id == 0 } ?: continue
            if (c.status != Pool3D.BallStatus.ON_TABLE) continue
            if (c.x >= Pool3D.HALF_W - r - 0.008f) hitFootRail = true
            if (abs(c.y) >= Pool3D.HALF_H - r - 0.008f) hitSideRail = true
        }
        val foulReason: String? = when {
            cueFinal == null || cueFinal.status != Pool3D.BallStatus.ON_TABLE -> "SCRATCH"
            !hitFootRail -> "SHORT"
            hitSideRail -> "SIDE RAIL"
            else -> null
        }
        val distMeters = if (foulReason != null) {
            -1.0
        } else {
            (cueFinal!!.x - (-Pool3D.HALF_W + r)).coerceAtLeast(0.0)
        }
        val label = foulReason ?: String.format(java.util.Locale.US, "%.1f cm", distMeters * 100.0)
        val nextResults = state.lagResults + (shooter to distMeters)
        val nextLabels = state.lagLabels + (shooter to label)
        val nextIdx = state.lagIdx + 1

        if (nextIdx < state.lagPlayers.size) {
            val nextShooter = state.lagPlayers[nextIdx]
            val mid = state.copy(
                lagIdx = nextIdx,
                lagResults = nextResults,
                lagLabels = nextLabels,
                ballInHand = true,
                kitchenOnly = true,
                lastFoul = foulReason != null,
                lastCall = "$shooter: $label • $nextShooter TO LAG",
                shotCount = state.shotCount + 1,
            )
            return mid to lagBalls(state.mode)
        }

        val valid = nextResults.filterValues { it >= 0.0 }.entries.sortedBy { it.value }
        val tied = valid.size >= 2 && (valid[1].value - valid[0].value) < 0.005
        if (valid.isEmpty() || tied) {
            val retry = state.copy(
                lagIdx = 0,
                lagResults = emptyMap(),
                lagLabels = emptyMap(),
                ballInHand = true,
                kitchenOnly = true,
                lastFoul = valid.isEmpty(),
                lastCall = if (valid.isEmpty()) "ALL FOULED • RE-LAG" else "TIE • RE-LAG",
                shotCount = state.shotCount + 1,
            )
            return retry to lagBalls(state.mode)
        }

        val winner = valid.first().key
        val winLabel = nextLabels[winner] ?: ""
        val winIdx = state.players.indexOf(winner).coerceAtLeast(0)
        val started = state.copy(
            turnIdx = winIdx,
            isLag = false,
            lagPlayers = emptyList(),
            lagIdx = 0,
            lagResults = emptyMap(),
            lagLabels = nextLabels,
            isBreak = true,
            ballInHand = true,
            kitchenOnly = true,
            lastFoul = false,
            lastCall = "$winner WON LAG ($winLabel) • BREAK SHOT",
            shotCount = state.shotCount + 1,
        )
        return started to startingBallsFor(started, seed)
    }

    /** Applies the opponent's decision after an illegal/soft break (accept, self re-break, or breaker re-break). */
    fun resolveBreakChoice(
        state: MatchState,
        balls: List<Pool3D.Ball>,
        choice: BreakChoice,
        seed: Long = System.nanoTime(),
    ): Pair<MatchState, List<Pool3D.Ball>> {
        val decider = state.pendingBreakChoiceFor ?: return state to balls
        val breaker = state.lastBreaker ?: state.players.first()
        val deciderIdx = state.players.indexOf(decider).coerceAtLeast(0)
        val breakerIdx = state.players.indexOf(breaker).coerceAtLeast(0)
        return when (choice) {
            BreakChoice.ACCEPT -> state.copy(
                turnIdx = deciderIdx,
                isBreak = false,
                ballInHand = false,
                kitchenOnly = false,
                pendingBreakChoiceFor = null,
                lastFoul = false,
                lastCall = "$decider ACCEPTS · TO SHOOT",
            ) to balls
            BreakChoice.SELF_REBREAK -> {
                val fresh = startingBallsFor(state, seed)
                state.copy(
                    turnIdx = deciderIdx,
                    isBreak = true,
                    ballInHand = true,
                    kitchenOnly = true,
                    pendingBreakChoiceFor = null,
                    lastBreaker = null,
                    lastFoul = false,
                    lastCall = "$decider TO RE-BREAK",
                ) to fresh
            }
            BreakChoice.OPP_REBREAK -> {
                val fresh = startingBallsFor(state, seed)
                state.copy(
                    turnIdx = breakerIdx,
                    isBreak = true,
                    ballInHand = true,
                    kitchenOnly = true,
                    pendingBreakChoiceFor = null,
                    lastBreaker = null,
                    lastFoul = false,
                    lastCall = "$breaker TO RE-BREAK",
                ) to fresh
            }
        }
    }

    /** Lets a Cutthroat player claim one of the open groups to defend. */
    fun pickCutthroatGroup(state: MatchState, player: String, groupIndex: Int, balls: List<Pool3D.Ball> = emptyList()): MatchState {
        if (state.mode != GameMode.CUTTHROAT) return state
        val picked = state.unassignedGroups.getOrNull(groupIndex) ?: return state
        if (balls.isNotEmpty() && picked.none { id -> balls.any { it.id == id && it.status == Pool3D.BallStatus.ON_TABLE } }) {
            return state
        }
        val nextAssigned = state.assignedBalls.toMutableMap().apply { put(player, picked) }
        val nextUnassigned = state.unassignedGroups.filterIndexed { idx, _ -> idx != groupIndex }.toMutableList()
        val label = if (picked.size == 1) "#${picked.first()}" else "${picked.first()}–${picked.last()}"
        val nextGroups = state.groups.toMutableMap().apply { put(player, groupEnumForList(picked)) }
        // If only 1 unassigned group and 1 player without a group remain, auto-assign cleanly!
        val unassignedPlayers = state.players.filter { it !in nextAssigned }
        if (unassignedPlayers.size == 1 && nextUnassigned.size == 1) {
            val lastP = unassignedPlayers.first()
            val lastG = nextUnassigned.removeAt(0)
            nextAssigned[lastP] = lastG
            nextGroups[lastP] = groupEnumForList(lastG)
        }
        return state.copy(
            assignedBalls = nextAssigned,
            unassignedGroups = nextUnassigned,
            groups = nextGroups,
            pendingGroupPicker = null,
            lastCall = "$player DEFENDS $label · ${state.currentPlayer} TO SHOOT",
        )
    }

    private fun groupEnumForList(balls: List<Int>): Group = when {
        balls.isEmpty() -> Group.OPEN
        balls.first() <= 5 -> Group.LOW
        balls.first() <= 10 -> Group.MID
        else -> Group.HIGH
    }

    fun ballIdsForPlayer(state: MatchState, player: String): Set<Int> {
        val explicit = state.assignedBalls[player]
        if (!explicit.isNullOrEmpty()) return explicit.toSet()
        if (state.mode == GameMode.CUTTHROAT) return emptySet()
        return ballIdsForGroup(state.groups[player] ?: Group.OPEN)
    }

    fun labelForPlayer(state: MatchState, player: String): String {
        if (state.mode == GameMode.SNOOKER || state.mode == GameMode.ROTATION) {
            return "${state.scores[player] ?: 0} PT"
        }
        if (state.mode == GameMode.KILLER) {
            return "${state.lives[player] ?: 0} ♥"
        }
        val explicit = state.assignedBalls[player]
        if (!explicit.isNullOrEmpty()) {
            return if (explicit.size == 1) "#${explicit.first()}" else "${explicit.first()}–${explicit.last()}"
        }
        if (state.mode == GameMode.NINE_BALL) return "LOWEST"
        return (state.groups[player] ?: Group.OPEN).label
    }

    fun ballIdsForGroup(group: Group): Set<Int> = when (group) {
        Group.SOLIDS -> (1..7).toSet()
        Group.STRIPES -> (9..15).toSet()
        Group.LOW -> (1..5).toSet()
        Group.MID -> (6..10).toSet()
        Group.HIGH -> (11..15).toSet()
        Group.OPEN -> ((1..7) + (9..15)).toSet()
    }

    fun remainingBalls(balls: List<Pool3D.Ball>, group: Group): Int {
        val ids = ballIdsForGroup(group)
        return balls.count { it.id in ids && it.status == Pool3D.BallStatus.ON_TABLE }
    }

    fun remainingForPlayer(state: MatchState, balls: List<Pool3D.Ball>, player: String): Int {
        val ids = ballIdsForPlayer(state, player)
        if (ids.isEmpty()) {
            // While Cutthroat group selection is still open, player is still alive
            return if (state.mode == GameMode.CUTTHROAT) 1 else 0
        }
        return balls.count { it.id in ids && it.status == Pool3D.BallStatus.ON_TABLE }
    }

    fun groupLabel(state: MatchState, player: String): String = labelForPlayer(state, player)

    fun isValidCuePlacement(
        balls: List<Pool3D.Ball>,
        x: Double,
        y: Double,
        kitchenOnly: Boolean,
        ballR: Double = Pool3D.BALL_R,
        isSnookerD: Boolean = false,
    ): Boolean {
        val xLim = Pool3D.HALF_W - ballR - 0.004
        val yLim = Pool3D.HALF_H - ballR - 0.004
        if (abs(x) > xLim || abs(y) > yLim) return false
        if (kitchenOnly) {
            if (isSnookerD) {
                if (!Pool3D.isInSnookerD(x, y)) return false
            } else if (x > -Pool3D.HALF_W * 0.50) {
                return false
            }
        }
        if (Pool3D.POCKETS.indices.any {
                hypot(x - Pool3D.POCKETS[it].first, y - Pool3D.POCKETS[it].second) < Pool3D.captureRadius(it, ballR) + 0.006
            }
        ) return false
        return balls.none {
            it.id != 0 && it.status == Pool3D.BallStatus.ON_TABLE && hypot(it.x - x, it.y - y) < ballR * 2.08
        }
    }

    fun findLegalCueSpot(
        balls: List<Pool3D.Ball>,
        kitchenOnly: Boolean,
        ballR: Double = Pool3D.BALL_R,
        isSnookerD: Boolean = false,
    ): Pair<Double, Double> {
        val candidates = if (kitchenOnly && isSnookerD) {
            val hx = Pool3D.SNOOKER_HEAD_X
            listOf(
                hx - 0.06 to 0.0,
                hx - 0.06 to 0.06,
                hx - 0.06 to -0.06,
                hx - 0.10 to 0.0,
                hx - 0.10 to 0.06,
                hx - 0.10 to -0.06,
                hx - 0.04 to 0.10,
                hx - 0.04 to -0.10,
            )
        } else buildList {
            add(-Pool3D.HALF_W * 0.50 to 0.0)
            for (dy in listOf(0.14, -0.14, 0.28, -0.28, 0.40, -0.40)) add(-Pool3D.HALF_W * 0.50 to dy)
            for (dx in listOf(-Pool3D.HALF_W * 0.68, -Pool3D.HALF_W * 0.32, 0.0, Pool3D.HALF_W * 0.32)) {
                if (kitchenOnly && dx > -Pool3D.HALF_W * 0.50) continue
                for (dy in listOf(0.0, 0.18, -0.18, 0.34, -0.34)) add(dx to dy)
            }
        }
        return candidates.firstOrNull { (x, y) -> isValidCuePlacement(balls, x, y, kitchenOnly, ballR, isSnookerD) }
            ?: if (isSnookerD) (Pool3D.SNOOKER_HEAD_X - 0.06 to 0.0) else (-Pool3D.HALF_W * 0.50 to 0.0)
    }

    /** Finds a non-overlapping spot on the table starting from (prefX, prefY), nudging toward +X (foot cushion). */
    private fun findFreeSpot(
        balls: List<Pool3D.Ball>,
        prefX: Double,
        prefY: Double,
        ballR: Double,
        ignoreId: Int,
    ): Pair<Double, Double> {
        val xLim = Pool3D.HALF_W - ballR - 0.01
        val yLim = Pool3D.HALF_H - ballR - 0.01
        fun free(x: Double, y: Double): Boolean {
            if (abs(x) > xLim || abs(y) > yLim) return false
            return balls.none {
                it.id != ignoreId && it.status == Pool3D.BallStatus.ON_TABLE && hypot(it.x - x, it.y - y) < ballR * 2.08
            }
        }
        if (free(prefX, prefY)) return prefX to prefY
        val step = ballR * 1.15
        for (k in 1..24) {
            val candX = prefX + k * step
            if (free(candX, prefY)) return candX to prefY
        }
        for (k in 1..24) {
            val candX = prefX - k * step
            if (free(candX, prefY)) return candX to prefY
        }
        for (dy in listOf(ballR * 2.2, -ballR * 2.2, ballR * 4.4, -ballR * 4.4)) {
            if (free(prefX, prefY + dy)) return prefX to (prefY + dy)
        }
        return prefX.coerceIn(-xLim, xLim) to prefY.coerceIn(-yLim, yLim)
    }

    private fun respotSnookerColor(balls: List<Pool3D.Ball>, colorId: Int, ballR: Double): Pool3D.Ball {
        val (ox, oy) = Pool3D.snookerSpot(colorId)
        val occupiedOwn = balls.any {
            it.id != colorId && it.status == Pool3D.BallStatus.ON_TABLE && hypot(it.x - ox, it.y - oy) < ballR * 2.08
        }
        if (!occupiedOwn) return Pool3D.Ball(colorId, ox, oy, z = ballR)
        // Standard Snooker rule: highest-value vacant color spot (Black -> Pink -> Blue -> Brown -> Green -> Yellow)
        val order = listOf(
            Pool3D.SNOOKER_BLACK, Pool3D.SNOOKER_PINK, Pool3D.SNOOKER_BLUE,
            Pool3D.SNOOKER_BROWN, Pool3D.SNOOKER_GREEN, Pool3D.SNOOKER_YELLOW,
        )
        for (candId in order) {
            val (sx, sy) = Pool3D.snookerSpot(candId)
            val occ = balls.any {
                it.id != colorId && it.status == Pool3D.BallStatus.ON_TABLE && hypot(it.x - sx, it.y - sy) < ballR * 2.08
            }
            if (!occ) return Pool3D.Ball(colorId, sx, sy, z = ballR)
        }
        val (fx, fy) = findFreeSpot(balls, ox, oy, ballR, colorId)
        return Pool3D.Ball(colorId, fx, fy, z = ballR)
    }

    fun snookerColorName(id: Int): String = when (id) {
        Pool3D.SNOOKER_YELLOW -> "YELLOW"
        Pool3D.SNOOKER_GREEN -> "GREEN"
        Pool3D.SNOOKER_BROWN -> "BROWN"
        Pool3D.SNOOKER_BLUE -> "BLUE"
        Pool3D.SNOOKER_PINK -> "PINK"
        Pool3D.SNOOKER_BLACK -> "BLACK"
        else -> "COLOR"
    }

    /** Evaluates a completed shot against match rules and returns the updated state + final balls. */
    fun evaluateShot(
        state: MatchState,
        result: Pool3D.ShotResult,
    ): Pair<MatchState, List<Pool3D.Ball>> {
        if (state.winner != null) return state to result.finalBalls
        return when (state.mode) {
            GameMode.EIGHT_BALL, GameMode.EIGHT_BALL_2V2 -> evalEightBall(state, result)
            GameMode.CUTTHROAT -> evalCutthroat(state, result)
            GameMode.NINE_BALL -> evalNineBall(state, result)
            GameMode.SNOOKER -> evalSnooker(state, result)
            GameMode.ROTATION -> evalRotation(state, result)
            GameMode.KILLER -> evalKiller(state, result)
        }
    }

    private fun checkCommonBreakAndRail(
        state: MatchState,
        result: Pool3D.ShotResult,
        objPotted: List<Int>,
    ): String? {
        if (state.isBreak) {
            // Break requires either 1 object ball pocketed OR >= 4 distinct object balls hitting a rail
            if (objPotted.isEmpty() && result.breakRailIds.size < 4 && result.firstHitId != null) {
                return "SOFT BREAK"
            }
        } else {
            // Normal shot requires either a ball pocketed OR >= 1 ball touching a rail after contact
            if (objPotted.isEmpty() && result.railAfterContactIds.isEmpty() && result.firstHitId != null) {
                return "NO RAIL"
            }
        }
        return null
    }

    private fun evalEightBall(state: MatchState, result: Pool3D.ShotResult): Pair<MatchState, List<Pool3D.Ball>> {
        val shooter = state.currentPlayer
        val (myTeamIdx, oppTeamIdx) = teamIndices(state.players.size, state.turnIdx)
        val oppIdx = (state.turnIdx + 1) % state.players.size
        val opp = state.players[oppIdx]
        val myWinLabel = if (state.mode == GameMode.EIGHT_BALL_2V2) teamLabel(state.players, myTeamIdx) else shooter
        val oppWinLabel = if (state.mode == GameMode.EIGHT_BALL_2V2) teamLabel(state.players, oppTeamIdx) else opp
        val finalBalls = result.finalBalls

        val pocketed = result.events.filterIsInstance<Pool3D.ShotEvent.Pocketed>().map { it.ballId }.distinct()
        val offTable = result.events.filterIsInstance<Pool3D.ShotEvent.OffTable>().map { it.ballId }.distinct()
        val scratch = 0 in pocketed || 0 in offTable
        val eightPotted = 8 in pocketed
        val eightOff = 8 in offTable
        val objPotted = pocketed.filter { it in 1..15 && it != 8 }

        var groups = state.groups
        val myGroup = groups[shooter] ?: Group.OPEN
        val myRemainingBefore = if (myGroup == Group.OPEN) 7 else remainingBalls(
            finalBalls.map { if (it.id in pocketed || it.id in offTable) it.copy(status = Pool3D.BallStatus.ON_TABLE) else it },
            myGroup,
        )
        val shootingForEight = myGroup != Group.OPEN && myRemainingBefore == 0

        val engineFoul = result.events.filterIsInstance<Pool3D.ShotEvent.Foul>()
            .firstOrNull { it.reason != "NO BALL HIT" }?.reason
        var foulReason: String? = null
        if (scratch) foulReason = if (0 in offTable) "CUE OFF TABLE" else "SCRATCH"
        else if (offTable.any { it != 0 && it != 8 }) foulReason = "BALL OFF TABLE"
        else if (engineFoul != null) foulReason = engineFoul
        else if (result.firstHitId == null) foulReason = "NO BALL HIT"
        else if (!state.isBreak) {
            val first = result.firstHitId
            if (myGroup == Group.OPEN) {
                if (first == 8) foulReason = "HIT 8 FIRST"
            } else if (shootingForEight) {
                if (first != 8) foulReason = "MISS 8-BALL"
            } else if (first !in ballIdsForGroup(myGroup)) {
                foulReason = "WRONG BALL FIRST"
            }
        }
        if (foulReason == null && !eightPotted) {
            foulReason = checkCommonBreakAndRail(state, result, objPotted)
        }

        if (eightOff) {
            return state.copy(winner = oppWinLabel, lastCall = "8 OFF TABLE · $oppWinLabel WINS", lastFoul = true, isBreak = false, ballInHand = false, kitchenOnly = false, shotCount = state.shotCount + 1) to respotCueIfGone(finalBalls, false)
        }
        var ballsOut = finalBalls
        var eightBreakRespot = false
        if (eightPotted) {
            if (state.isBreak && foulReason == null) {
                // Standard WPA 8-ball: 8-ball pocketed on a clean break is re-spotted, shooter continues!
                val (sx, sy) = findFreeSpot(ballsOut, Pool3D.HALF_W * 0.44, 0.0, Pool3D.BALL_R, 8)
                ballsOut = ballsOut.map { if (it.id == 8) Pool3D.Ball(8, sx, sy) else it }
                eightBreakRespot = true
            } else {
                val legalWin = shootingForEight && foulReason == null && !state.isBreak
                val winner = if (legalWin) myWinLabel else oppWinLabel
                val call = when {
                    legalWin -> "$myWinLabel POTS 8 · WINS"
                    foulReason != null -> "FOUL ON 8 · $oppWinLabel WINS"
                    else -> "EARLY 8 · $oppWinLabel WINS"
                }
                return state.copy(winner = winner, lastCall = call, lastFoul = !legalWin, isBreak = false, ballInHand = false, kitchenOnly = false, shotCount = state.shotCount + 1) to respotCueIfGone(ballsOut, false)
            }
        }

        // Illegal/soft break (no scratch): opponent gets the real 3 choices (accept / self re-break / breaker re-break)!
        if (state.isBreak && foulReason == "SOFT BREAK" && !scratch) {
            return state.copy(
                turnIdx = oppIdx,
                isBreak = false,
                ballInHand = false,
                kitchenOnly = false,
                pendingBreakChoiceFor = opp,
                lastBreaker = shooter,
                lastCall = "ILLEGAL BREAK · $opp DECIDES",
                lastFoul = true,
                shotCount = state.shotCount + 1,
            ) to respotCueIfGone(ballsOut, false)
        }

        var assignedNote: String? = null
        if (myGroup == Group.OPEN && foulReason == null && objPotted.isNotEmpty() && !state.isBreak) {
            val firstPot = objPotted.first()
            val shooterGroup = if (firstPot in 1..7) Group.SOLIDS else Group.STRIPES
            val oppGroup = if (shooterGroup == Group.SOLIDS) Group.STRIPES else Group.SOLIDS
            val nextG = LinkedHashMap<String, Group>()
            myTeamIdx.forEach { idx -> nextG[state.players[idx]] = shooterGroup }
            oppTeamIdx.forEach { idx -> nextG[state.players[idx]] = oppGroup }
            groups = nextG
            assignedNote = "$myWinLabel → ${shooterGroup.label}"
        }

        val updatedMyGroup = groups[shooter] ?: Group.OPEN
        val keptTurn = eightBreakRespot || (foulReason == null && objPotted.any {
            if (updatedMyGroup == Group.OPEN) true else it in ballIdsForGroup(updatedMyGroup)
        })
        val nextTurn = if (keptTurn) state.turnIdx else oppIdx
        val nextPlayer = state.players[nextTurn]
        val kitchen = scratch && state.isBreak
        val nextStreaks = state.foulStreak.toMutableMap().apply {
            put(shooter, if (foulReason != null) (get(shooter) ?: 0) + 1 else 0)
        }
        val hopMm = ((result.maxCueHeight - Pool3D.BALL_R) * 1000.0).toInt()
        val notes = buildList {
            if (hopMm >= 12) add("HOP ${hopMm}MM")
            if (result.clearedIds.isNotEmpty()) add("CLEARED #${result.clearedIds.sorted().joinToString(",")}")
            if (eightBreakRespot) add("8 RESPOTTED")
            when {
                foulReason != null -> add("$foulReason · BALL IN HAND ($nextPlayer)")
                assignedNote != null -> add(assignedNote)
                keptTurn -> add("$shooter CONTINUES")
                else -> add("$nextPlayer TO SHOOT")
            }
        }
        return state.copy(
            turnIdx = nextTurn, groups = groups, isBreak = false,
            ballInHand = foulReason != null, kitchenOnly = kitchen,
            pendingBreakChoiceFor = null,
            foulStreak = nextStreaks,
            lastCall = notes.joinToString(" · "), lastFoul = foulReason != null,
            shotCount = state.shotCount + 1,
        ) to respotCueIfGone(ballsOut, kitchen)
    }

    private fun evalCutthroat(state: MatchState, result: Pool3D.ShotResult): Pair<MatchState, List<Pool3D.Ball>> {
        val shooter = state.currentPlayer
        val finalBalls = result.finalBalls
        val pocketed = result.events.filterIsInstance<Pool3D.ShotEvent.Pocketed>().map { it.ballId }.distinct()
        val offTable = result.events.filterIsInstance<Pool3D.ShotEvent.OffTable>().map { it.ballId }.distinct()
        val scratch = 0 in pocketed || 0 in offTable
        val objPotted = pocketed.filter { it in 1..15 }
        val myOwnIds = state.assignedBalls[shooter]?.toSet().orEmpty()

        val engineFoul = result.events.filterIsInstance<Pool3D.ShotEvent.Foul>()
            .firstOrNull { it.reason != "NO BALL HIT" }?.reason
        var foulReason: String? = null
        if (scratch) foulReason = if (0 in offTable) "CUE OFF TABLE" else "SCRATCH"
        else if (offTable.any { it != 0 }) foulReason = "BALL OFF TABLE"
        else if (engineFoul != null) foulReason = engineFoul
        else if (result.firstHitId == null) foulReason = "NO BALL HIT"
        else if (!state.isBreak && myOwnIds.isNotEmpty() && result.firstHitId in myOwnIds) {
            // Exact Cutthroat rule: forbidden to strike your OWN group's ball first (rebounds are fine)
            foulReason = "HIT OWN GROUP"
        }
        if (foulReason == null) {
            foulReason = checkCommonBreakAndRail(state, result, objPotted)
        }

        // Open Cutthroat selection: only offer non-empty groups still on the table
        val liveUnassigned = state.unassignedGroups.filter { grp ->
            grp.any { id -> finalBalls.any { it.id == id && it.status == Pool3D.BallStatus.ON_TABLE } }
        }
        val needsPick = foulReason == null && !state.isBreak && objPotted.isNotEmpty() &&
            myOwnIds.isEmpty() && liveUnassigned.isNotEmpty()

        val alive = if (state.assignedBalls.size >= state.players.size) {
            state.players.filter { p -> remainingForPlayer(state, finalBalls, p) > 0 }
        } else state.players

        if (alive.size == 1 && state.assignedBalls.size >= state.players.size) {
            val w = alive.first()
            return state.copy(winner = w, lastCall = "$w STANDS ALONE · WINS", lastFoul = false, isBreak = false, ballInHand = false, kitchenOnly = false, pendingGroupPicker = null, shotCount = state.shotCount + 1) to respotCueIfGone(finalBalls, false)
        }

        val keptTurn = foulReason == null && objPotted.isNotEmpty() && objPotted.any { it !in myOwnIds }
        if (alive.isEmpty()) {
            val w = if (foulReason == null) shooter else state.players[(state.turnIdx + 1) % state.players.size]
            return state.copy(winner = w, lastCall = "TABLE CLEARED · $w WINS", isBreak = false, ballInHand = false, kitchenOnly = false, pendingGroupPicker = null, shotCount = state.shotCount + 1) to respotCueIfGone(finalBalls, false)
        }

        var nextTurn = state.turnIdx
        if (!keptTurn || state.players[nextTurn] !in alive) {
            for (step in 1..state.players.size) {
                val cand = (state.turnIdx + step) % state.players.size
                if (state.players[cand] in alive) { nextTurn = cand; break }
            }
        }
        val nextPlayer = state.players[nextTurn]
        if (state.isBreak && foulReason == "SOFT BREAK" && !scratch) {
            return state.copy(
                turnIdx = nextTurn,
                isBreak = false,
                ballInHand = false,
                kitchenOnly = false,
                pendingBreakChoiceFor = nextPlayer,
                lastBreaker = shooter,
                lastCall = "ILLEGAL BREAK · $nextPlayer DECIDES",
                lastFoul = true,
                shotCount = state.shotCount + 1,
            ) to respotCueIfGone(finalBalls, false)
        }
        val kitchen = scratch && state.isBreak
        val hopMm = ((result.maxCueHeight - Pool3D.BALL_R) * 1000.0).toInt()
        val notes = buildList {
            if (hopMm >= 12) add("HOP ${hopMm}MM")
            when {
                foulReason != null -> add("$foulReason · BALL IN HAND ($nextPlayer)")
                needsPick -> add("$shooter CHOOSE GROUP")
                keptTurn -> add("$shooter CONTINUES")
                else -> add("$nextPlayer TO SHOOT")
            }
        }
        return state.copy(
            turnIdx = nextTurn, isBreak = false,
            pendingGroupPicker = if (needsPick) shooter else null,
            ballInHand = foulReason != null, kitchenOnly = kitchen,
            lastCall = notes.joinToString(" · "), lastFoul = foulReason != null,
            shotCount = state.shotCount + 1,
        ) to respotCueIfGone(finalBalls, kitchen)
    }

    private fun evalNineBall(state: MatchState, result: Pool3D.ShotResult): Pair<MatchState, List<Pool3D.Ball>> {
        val shooter = state.currentPlayer
        val oppIdx = (state.turnIdx + 1) % state.players.size
        val opp = state.players[oppIdx]
        val finalBalls = result.finalBalls
        val pocketed = result.events.filterIsInstance<Pool3D.ShotEvent.Pocketed>().map { it.ballId }.distinct()
        val offTable = result.events.filterIsInstance<Pool3D.ShotEvent.OffTable>().map { it.ballId }.distinct()
        val scratch = 0 in pocketed || 0 in offTable
        val objPotted = pocketed.filter { it in 1..9 }
        val lowestBefore = finalBalls
            .map { if (it.id in pocketed || it.id in offTable) it.copy(status = Pool3D.BallStatus.ON_TABLE) else it }
            .filter { it.id in 1..9 && it.status == Pool3D.BallStatus.ON_TABLE }
            .minOfOrNull { it.id }

        val engineFoul = result.events.filterIsInstance<Pool3D.ShotEvent.Foul>()
            .firstOrNull { it.reason != "NO BALL HIT" }?.reason
        var foulReason: String? = null
        if (scratch) foulReason = if (0 in offTable) "CUE OFF TABLE" else "SCRATCH"
        else if (offTable.any { it != 0 }) foulReason = "BALL OFF TABLE"
        else if (engineFoul != null) foulReason = engineFoul
        else if (result.firstHitId == null) foulReason = "NO BALL HIT"
        else if (lowestBefore != null && result.firstHitId != lowestBefore) foulReason = "HIT #$lowestBefore FIRST"
        if (foulReason == null) {
            foulReason = checkCommonBreakAndRail(state, result, objPotted)
        }

        val nextStreaks = state.foulStreak.toMutableMap()
        val shooterStreak = if (foulReason != null) (nextStreaks[shooter] ?: 0) + 1 else 0
        nextStreaks[shooter] = shooterStreak

        // Standard 9-ball 3-consecutive-foul rule
        if (shooterStreak >= 3) {
            return state.copy(
                winner = opp, foulStreak = nextStreaks,
                lastCall = "3 FOULS · $opp WINS", lastFoul = true,
                isBreak = false, ballInHand = false, kitchenOnly = false,
                shotCount = state.shotCount + 1,
            ) to respotCueIfGone(finalBalls, false)
        }

        if (9 in pocketed && foulReason == null) {
            return state.copy(winner = shooter, foulStreak = nextStreaks, lastCall = "$shooter POTS #9 · WINS", lastFoul = false, isBreak = false, ballInHand = false, kitchenOnly = false, shotCount = state.shotCount + 1) to respotCueIfGone(finalBalls, false)
        }
        // On foul (or off-table #9), respot the 9-ball on foot spot (occupancy-aware!)
        var respotted = finalBalls
        if (9 in pocketed || 9 in offTable) {
            val (sx, sy) = findFreeSpot(respotted, Pool3D.HALF_W * 0.44, 0.0, Pool3D.BALL_R, 9)
            respotted = respotted.map { if (it.id == 9) Pool3D.Ball(9, sx, sy) else it }
        }
        // Illegal/soft break (no scratch): opponent gets accept / self re-break / breaker re-break!
        if (state.isBreak && foulReason == "SOFT BREAK" && !scratch) {
            return state.copy(
                turnIdx = oppIdx, foulStreak = nextStreaks,
                isBreak = false, ballInHand = false, kitchenOnly = false,
                pendingBreakChoiceFor = opp, lastBreaker = shooter,
                lastCall = "ILLEGAL BREAK · $opp DECIDES",
                lastFoul = true, shotCount = state.shotCount + 1,
            ) to respotCueIfGone(respotted, false)
        }
        val keptTurn = foulReason == null && objPotted.isNotEmpty()
        val nextTurn = if (keptTurn) state.turnIdx else oppIdx
        val nextPlayer = state.players[nextTurn]
        val kitchen = scratch && state.isBreak
        val streakNote = if (shooterStreak == 2) " (2 FOULS)" else ""
        val call = when {
            foulReason != null -> "$foulReason$streakNote · BALL IN HAND ($nextPlayer)"
            keptTurn -> "$shooter CONTINUES"
            else -> "$nextPlayer TO SHOOT"
        }
        return state.copy(turnIdx = nextTurn, foulStreak = nextStreaks, isBreak = false, ballInHand = foulReason != null, kitchenOnly = kitchen, lastCall = call, lastFoul = foulReason != null, shotCount = state.shotCount + 1) to respotCueIfGone(respotted, kitchen)
    }

    private fun snookerPointValue(id: Int): Int = when (id) {
        in 101..115 -> 1
        Pool3D.SNOOKER_YELLOW -> 2
        Pool3D.SNOOKER_GREEN -> 3
        Pool3D.SNOOKER_BROWN -> 4
        Pool3D.SNOOKER_BLUE -> 5
        Pool3D.SNOOKER_PINK -> 6
        Pool3D.SNOOKER_BLACK -> 7
        else -> 0
    }

    private fun evalSnooker(state: MatchState, result: Pool3D.ShotResult): Pair<MatchState, List<Pool3D.Ball>> {
        val shooter = state.currentPlayer
        val oppIdx = (state.turnIdx + 1) % state.players.size
        val opp = state.players[oppIdx]
        val pocketed = result.events.filterIsInstance<Pool3D.ShotEvent.Pocketed>().map { it.ballId }.distinct()
        val offTable = result.events.filterIsInstance<Pool3D.ShotEvent.OffTable>().map { it.ballId }.distinct()
        val scratch = 0 in pocketed || 0 in offTable
        val r = Pool3D.SNOOKER_BALL_R
        val beforeBalls = result.finalBalls.map {
            if (it.id in pocketed || it.id in offTable) it.copy(status = Pool3D.BallStatus.ON_TABLE) else it
        }
        val redsBefore = beforeBalls.count { it.id in 101..115 && it.status == Pool3D.BallStatus.ON_TABLE }

        // Crucial Snooker rule: after potting the FINAL red, snookerNeedColor is true,
        // granting ONE free choice of ANY color (respotted!) before clearing Yellow -> Black!
        val freeColorAfterLastRed = redsBefore == 0 && state.snookerNeedColor
        val targetIsRed = redsBefore > 0 && !state.snookerNeedColor
        val targetAnyColor = state.snookerNeedColor && (redsBefore > 0 || freeColorAfterLastRed)
        val lowestColor = beforeBalls
            .filter { it.id in 202..207 && it.status == Pool3D.BallStatus.ON_TABLE }
            .minOfOrNull { it.id }

        val hit = result.firstHitId
        val engineFoul = result.events.filterIsInstance<Pool3D.ShotEvent.Foul>()
            .firstOrNull { it.reason != "NO BALL HIT" }?.reason
        var foulReason: String? = null
        if (scratch) foulReason = if (0 in offTable) "CUE OFF TABLE" else "SCRATCH"
        else if (offTable.any { it != 0 }) foulReason = "BALL OFF TABLE"
        else if (engineFoul != null) foulReason = engineFoul
        else if (hit == null) foulReason = "NO BALL HIT"
        else if (targetIsRed && hit !in 101..115) foulReason = "HIT RED FIRST"
        else if (targetAnyColor && hit !in 202..207) foulReason = "HIT COLOR FIRST"
        else if (!targetIsRed && !targetAnyColor && lowestColor != null && hit != lowestColor) {
            foulReason = "HIT ${snookerColorName(lowestColor)}"
        }

        val objPotted = pocketed.filter { it >= 101 }
        // Check wrong ball potted on a legal initial contact
        if (foulReason == null && objPotted.isNotEmpty()) {
            val illegalPot = when {
                targetIsRed -> objPotted.any { it !in 101..115 }
                targetAnyColor -> objPotted.size > 1 || objPotted.any { it !in 202..207 }
                lowestColor != null -> objPotted.any { it != lowestColor }
                else -> false
            }
            if (illegalPot) foulReason = "WRONG BALL POTTED"
        }

        val nextScores = state.scores.toMutableMap()
        var keptTurn = false
        var nextNeedColor = false
        var ballsOut = result.finalBalls

        val ballOnValue = when {
            targetIsRed -> 1
            targetAnyColor -> 4
            lowestColor != null -> snookerPointValue(lowestColor)
            else -> 4
        }
        val foulPenalty = maxOf(
            4,
            ballOnValue,
            snookerPointValue(hit ?: 0),
            (pocketed + offTable).maxOfOrNull { snookerPointValue(it) } ?: 0,
        )

        if (foulReason != null) {
            nextScores[opp] = (nextScores[opp] ?: 0) + foulPenalty
        } else if (objPotted.isNotEmpty()) {
            val pts = objPotted.sumOf { snookerPointValue(it) }
            nextScores[shooter] = (nextScores[shooter] ?: 0) + pts
            keptTurn = true
            // After potting red(s) — including the final red! — player shoots a color next
            nextNeedColor = targetIsRed && objPotted.any { it in 101..115 }
        }

        // Respot colors (occupancy-aware!) when reds still remain, after the final-red bonus color, or on a foul
        val shouldRespotColors = redsBefore > 0 || freeColorAfterLastRed || foulReason != null
        if (shouldRespotColors) {
            val colorsOut = (pocketed + offTable).filter { it in 202..207 }.distinct().sortedDescending()
            for (cid in colorsOut) {
                val resp = respotSnookerColor(ballsOut, cid, r)
                ballsOut = ballsOut.map { if (it.id == cid) resp else it }
            }
        }

        val redsAfter = ballsOut.count { it.id in 101..115 && it.status == Pool3D.BallStatus.ON_TABLE }
        val colorsAfter = ballsOut.count { it.id in 202..207 && it.status == Pool3D.BallStatus.ON_TABLE }
        if (redsAfter == 0 && colorsAfter == 0) {
            val sA = nextScores[shooter] ?: 0
            val sB = nextScores[opp] ?: 0
            if (sA == sB) {
                // Tie-break respotted black! Sudden death from the D.
                val black = respotSnookerColor(ballsOut, Pool3D.SNOOKER_BLACK, r)
                ballsOut = ballsOut.map { if (it.id == Pool3D.SNOOKER_BLACK) black else it }
                val nextTurn = if (keptTurn) state.turnIdx else oppIdx
                val nextPlayer = state.players[nextTurn]
                return state.copy(
                    turnIdx = nextTurn, scores = nextScores, snookerNeedColor = false,
                    isBreak = false, ballInHand = true, kitchenOnly = true,
                    lastCall = "TIE · RESPOTTED BLACK · $nextPlayer",
                    lastFoul = false, shotCount = state.shotCount + 1,
                ) to respotCueIfGone(ballsOut, kitchenOnly = true, ballR = r, isSnookerD = true)
            }
            val winner = if (sA > sB) shooter else opp
            return state.copy(winner = winner, scores = nextScores, lastCall = "$winner WINS ${nextScores[winner]} PTS", lastFoul = false, isBreak = false, ballInHand = false, kitchenOnly = false, shotCount = state.shotCount + 1) to respotCueIfGone(ballsOut, false, r, isSnookerD = true)
        }

        val nextTurn = if (keptTurn) state.turnIdx else oppIdx
        val nextPlayer = state.players[nextTurn]
        val nextLowestColor = ballsOut.filter { it.id in 202..207 && it.status == Pool3D.BallStatus.ON_TABLE }.minOfOrNull { it.id }
        val targetLabel = when {
            nextNeedColor -> "ON COLOR"
            redsAfter > 0 -> "ON RED"
            nextLowestColor != null -> "ON ${snookerColorName(nextLowestColor)}"
            else -> "ON COLOR"
        }
        val call = when {
            foulReason != null -> "$foulReason (+$foulPenalty $opp) · $nextPlayer $targetLabel"
            keptTurn -> "$shooter · $targetLabel"
            else -> "$nextPlayer · $targetLabel"
        }
        return state.copy(
            turnIdx = nextTurn, scores = nextScores, snookerNeedColor = nextNeedColor,
            isBreak = false, ballInHand = scratch, kitchenOnly = scratch,
            lastCall = call, lastFoul = foulReason != null, shotCount = state.shotCount + 1,
        ) to respotCueIfGone(ballsOut, scratch, r, isSnookerD = true)
    }

    private fun evalRotation(state: MatchState, result: Pool3D.ShotResult): Pair<MatchState, List<Pool3D.Ball>> {
        val shooter = state.currentPlayer
        val nextIdx = (state.turnIdx + 1) % state.players.size
        var ballsOut = result.finalBalls
        val pocketed = result.events.filterIsInstance<Pool3D.ShotEvent.Pocketed>().map { it.ballId }.distinct()
        val offTable = result.events.filterIsInstance<Pool3D.ShotEvent.OffTable>().map { it.ballId }.distinct()
        val scratch = 0 in pocketed || 0 in offTable
        val objPotted = pocketed.filter { it in 1..15 }
        val lowestBefore = ballsOut
            .map { if (it.id in pocketed || it.id in offTable) it.copy(status = Pool3D.BallStatus.ON_TABLE) else it }
            .filter { it.id in 1..15 && it.status == Pool3D.BallStatus.ON_TABLE }
            .minOfOrNull { it.id }

        val engineFoul = result.events.filterIsInstance<Pool3D.ShotEvent.Foul>()
            .firstOrNull { it.reason != "NO BALL HIT" }?.reason
        var foulReason: String? = null
        if (scratch) foulReason = if (0 in offTable) "CUE OFF TABLE" else "SCRATCH"
        else if (offTable.any { it != 0 }) foulReason = "BALL OFF TABLE"
        else if (engineFoul != null) foulReason = engineFoul
        else if (result.firstHitId == null) foulReason = "NO BALL HIT"
        else if (lowestBefore != null && result.firstHitId != lowestBefore) foulReason = "HIT #$lowestBefore FIRST"
        if (foulReason == null) foulReason = checkCommonBreakAndRail(state, result, objPotted)

        // Respot any object ball knocked off the table
        for (oid in (offTable + if (foulReason != null) pocketed else emptyList()).filter { it in 1..15 }.distinct()) {
            val (sx, sy) = findFreeSpot(ballsOut, Pool3D.HALF_W * 0.44, 0.0, Pool3D.BALL_R, oid)
            ballsOut = ballsOut.map { if (it.id == oid) Pool3D.Ball(oid, sx, sy) else it }
        }

        val nextScores = state.scores.toMutableMap()
        if (foulReason == null && objPotted.isNotEmpty()) {
            nextScores[shooter] = (nextScores[shooter] ?: 0) + objPotted.sum()
        }

        val remainingPts = ballsOut.filter { it.id in 1..15 && it.status == Pool3D.BallStatus.ON_TABLE }.sumOf { it.id }
        val ranked = state.players.sortedByDescending { nextScores[it] ?: 0 }
        val leader = ranked.first()
        val leaderPts = nextScores[leader] ?: 0
        val secondPts = ranked.getOrNull(1)?.let { nextScores[it] ?: 0 } ?: 0
        // Clinches automatically (in 2P this is exact >= 61; in 3–5P it scales mathematically to any player count!)
        if (leaderPts > secondPts + remainingPts || remainingPts == 0) {
            return state.copy(
                winner = leader, scores = nextScores,
                lastCall = "$leader · $leaderPts PTS · WINS",
                lastFoul = false, isBreak = false, ballInHand = false, kitchenOnly = false,
                shotCount = state.shotCount + 1,
            ) to respotCueIfGone(ballsOut, false)
        }

        if (state.isBreak && foulReason == "SOFT BREAK" && !scratch) {
            val nextPlayer = state.players[nextIdx]
            return state.copy(
                turnIdx = nextIdx, scores = nextScores,
                isBreak = false, ballInHand = false, kitchenOnly = false,
                pendingBreakChoiceFor = nextPlayer, lastBreaker = shooter,
                lastCall = "ILLEGAL BREAK · $nextPlayer DECIDES",
                lastFoul = true, shotCount = state.shotCount + 1,
            ) to respotCueIfGone(ballsOut, false)
        }
        val keptTurn = foulReason == null && objPotted.isNotEmpty()
        val nextTurn = if (keptTurn) state.turnIdx else nextIdx
        val nextPlayer = state.players[nextTurn]
        val kitchen = scratch && state.isBreak
        val call = if (foulReason != null) "$foulReason · BALL IN HAND ($nextPlayer)" else if (keptTurn) "$shooter · ${nextScores[shooter]} PTS" else "$nextPlayer TO SHOOT"
        return state.copy(turnIdx = nextTurn, scores = nextScores, isBreak = false, ballInHand = foulReason != null, kitchenOnly = kitchen, lastCall = call, lastFoul = foulReason != null, shotCount = state.shotCount + 1) to respotCueIfGone(ballsOut, kitchen)
    }

    private fun evalKiller(state: MatchState, result: Pool3D.ShotResult): Pair<MatchState, List<Pool3D.Ball>> {
        val shooter = state.currentPlayer
        var ballsOut = result.finalBalls
        val pocketed = result.events.filterIsInstance<Pool3D.ShotEvent.Pocketed>().map { it.ballId }.distinct()
        val offTable = result.events.filterIsInstance<Pool3D.ShotEvent.OffTable>().map { it.ballId }.distinct()
        val scratch = 0 in pocketed || 0 in offTable
        val engineFoul = result.events.filterIsInstance<Pool3D.ShotEvent.Foul>()
            .firstOrNull { it.reason != "NO BALL HIT" }?.reason
        val foulReason = when {
            scratch -> if (0 in offTable) "CUE OFF TABLE" else "SCRATCH"
            offTable.any { it != 0 } -> "BALL OFF TABLE"
            engineFoul != null -> engineFoul
            else -> null
        }
        val objPotted = pocketed.filter { it in 1..15 }
        val nextLives = state.lives.toMutableMap()
        val safe = foulReason == null && objPotted.isNotEmpty()
        // Lose a life on any foul (including scratch on break) or any non-break miss
        if (foulReason != null || (!safe && !state.isBreak)) {
            nextLives[shooter] = ((nextLives[shooter] ?: 3) - 1).coerceAtLeast(0)
        }
        val alive = state.players.filter { (nextLives[it] ?: 0) > 0 }
        if (alive.size == 1) {
            val w = alive.first()
            return state.copy(winner = w, lives = nextLives, lastCall = "$w SURVIVES · WINS", lastFoul = foulReason != null, isBreak = false, ballInHand = false, kitchenOnly = false, shotCount = state.shotCount + 1) to respotCueIfGone(ballsOut, false)
        }
        var nextTurn = state.turnIdx
        for (step in 1..state.players.size) {
            val cand = (state.turnIdx + step) % state.players.size
            if (state.players[cand] in alive) { nextTurn = cand; break }
        }
        val nextPlayer = state.players[nextTurn]

        // Critical Killer rule fix: if all 15 object balls are cleared while >= 2 players live, RE-RACK!
        val remainingObjs = ballsOut.count { it.id in 1..15 && it.status == Pool3D.BallStatus.ON_TABLE }
        if (remainingObjs == 0 && alive.size >= 2) {
            val freshRack = Pool3D.buildEightBallRack(state.shotCount.toLong() * 131L + 17L)
            return state.copy(
                turnIdx = nextTurn, lives = nextLives, isBreak = true,
                ballInHand = true, kitchenOnly = true,
                lastCall = "RACK CLEARED · RE-RACK · $nextPlayer BREAKS",
                lastFoul = foulReason != null, shotCount = state.shotCount + 1,
            ) to freshRack
        }

        val call = when {
            safe -> "$shooter SAFE · $nextPlayer NEXT"
            foulReason != null -> "$foulReason · -1♥ · $nextPlayer"
            state.isBreak -> "BREAK · $nextPlayer NEXT"
            else -> "$shooter -1♥ · $nextPlayer NEXT"
        }
        val kitchen = scratch && state.isBreak
        return state.copy(turnIdx = nextTurn, lives = nextLives, isBreak = false, ballInHand = foulReason != null, kitchenOnly = kitchen, lastCall = call, lastFoul = foulReason != null, shotCount = state.shotCount + 1) to respotCueIfGone(ballsOut, kitchen)
    }

    private fun respotCueIfGone(
        balls: List<Pool3D.Ball>,
        kitchenOnly: Boolean,
        ballR: Double = Pool3D.BALL_R,
        isSnookerD: Boolean = false,
    ): List<Pool3D.Ball> {
        val cue = balls.firstOrNull { it.id == 0 } ?: return balls
        if (cue.status == Pool3D.BallStatus.ON_TABLE) return balls
        val (sx, sy) = findLegalCueSpot(balls, kitchenOnly, ballR, isSnookerD)
        return balls.map { if (it.id == 0) Pool3D.Ball(0, sx, sy, z = ballR) else it }
    }
}
