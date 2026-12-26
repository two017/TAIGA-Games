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
object Pool3DRules {
    enum class GameMode(val label: String, val playerCount: Int, val minPlayers: Int = playerCount, val maxPlayers: Int = playerCount) {
        EIGHT_BALL("8-BALL", 2, 2, 2),
        CUTTHROAT("CUTTHROAT", 3, 2, 5),
        NINE_BALL("9-BALL", 2, 2, 2),
        SNOOKER("SNOOKER", 2, 2, 2),
        ROTATION("ROTATION", 2, 2, 2),
        KILLER("KILLER", 3, 2, 5),
    }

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
    ) {
        val currentPlayer: String get() = players.getOrElse(turnIdx % players.size) { players.first() }
    }

    fun ballRadiusFor(mode: GameMode): Double =
        if (mode == GameMode.SNOOKER) Pool3D.SNOOKER_BALL_R else Pool3D.BALL_R

    fun pocketRadiusFor(mode: GameMode): Double =
        if (mode == GameMode.SNOOKER) Pool3D.SNOOKER_POCKET_R else Pool3D.POCKET_R

    fun startMatch(mode: GameMode, players: List<String>): MatchState {
        val clean = players.take(mode.maxPlayers).let {
            if (it.size >= mode.minPlayers) it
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
            GameMode.EIGHT_BALL -> {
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
        return MatchState(
            mode = mode,
            players = clean,
            turnIdx = 0,
            groups = initGroups,
            assignedBalls = assigned,
            unassignedGroups = unassigned,
            discardedBalls = discarded,
            scores = initScores,
            lives = initLives,
            isBreak = true,
            ballInHand = true,
            kitchenOnly = true,
            lastCall = "${clean.first()} TO BREAK$discardNote",
        )
    }

    /** Returns the starting rack for a match, omitting any discarded Cutthroat balls. */
    fun startingBallsFor(match: MatchState, seed: Long = System.nanoTime()): List<Pool3D.Ball> = when (match.mode) {
        GameMode.EIGHT_BALL, GameMode.ROTATION, GameMode.KILLER -> Pool3D.buildEightBallRack(seed)
        GameMode.NINE_BALL -> Pool3D.buildNineBallRack(seed)
        GameMode.SNOOKER -> Pool3D.buildSnookerRack()
        GameMode.CUTTHROAT -> {
            val rack = Pool3D.buildEightBallRack(seed)
            if (match.discardedBalls.isEmpty()) rack
            else rack.filterNot { it.id in match.discardedBalls.toSet() }
        }
    }

    /** Lets a Cutthroat player claim one of the open groups to defend. */
    fun pickCutthroatGroup(state: MatchState, player: String, groupIndex: Int): MatchState {
        if (state.mode != GameMode.CUTTHROAT) return state
        val picked = state.unassignedGroups.getOrNull(groupIndex) ?: return state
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
    ): Boolean {
        val xLim = Pool3D.HALF_W - ballR - 0.004
        val yLim = Pool3D.HALF_H - ballR - 0.004
        if (abs(x) > xLim || abs(y) > yLim) return false
        if (kitchenOnly && x > -Pool3D.HALF_W * 0.50) return false
        return balls.none {
            it.id != 0 && it.status == Pool3D.BallStatus.ON_TABLE && hypot(it.x - x, it.y - y) < ballR * 2.08
        }
    }

    fun findLegalCueSpot(
        balls: List<Pool3D.Ball>,
        kitchenOnly: Boolean,
        ballR: Double = Pool3D.BALL_R,
    ): Pair<Double, Double> {
        val candidates = buildList {
            add(-Pool3D.HALF_W * 0.50 to 0.0)
            for (dy in listOf(0.14, -0.14, 0.28, -0.28, 0.40, -0.40)) add(-Pool3D.HALF_W * 0.50 to dy)
            for (dx in listOf(-Pool3D.HALF_W * 0.68, -Pool3D.HALF_W * 0.32, 0.0, Pool3D.HALF_W * 0.32)) {
                if (kitchenOnly && dx > -Pool3D.HALF_W * 0.50) continue
                for (dy in listOf(0.0, 0.18, -0.18, 0.34, -0.34)) add(dx to dy)
            }
        }
        return candidates.firstOrNull { (x, y) -> isValidCuePlacement(balls, x, y, kitchenOnly, ballR) }
            ?: (-Pool3D.HALF_W * 0.50 to 0.0)
    }

    /** Evaluates a completed shot against match rules and returns the updated state + final balls. */
    fun evaluateShot(
        state: MatchState,
        result: Pool3D.ShotResult,
    ): Pair<MatchState, List<Pool3D.Ball>> {
        if (state.winner != null) return state to result.finalBalls
        return when (state.mode) {
            GameMode.EIGHT_BALL -> evalEightBall(state, result)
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
        val oppIdx = (state.turnIdx + 1) % state.players.size
        val opp = state.players[oppIdx]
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
            return state.copy(winner = opp, lastCall = "8 OFF TABLE · $opp WINS", lastFoul = true, isBreak = false, ballInHand = false, kitchenOnly = false, shotCount = state.shotCount + 1) to respotCueIfGone(finalBalls, false)
        }
        if (eightPotted) {
            val legalWin = shootingForEight && foulReason == null && !state.isBreak
            val winner = if (legalWin) shooter else opp
            val call = when {
                legalWin -> "$shooter POTS 8 · WINS"
                foulReason != null -> "FOUL ON 8 · $opp WINS"
                else -> "EARLY 8 · $opp WINS"
            }
            return state.copy(winner = winner, lastCall = call, lastFoul = !legalWin, isBreak = false, ballInHand = false, kitchenOnly = false, shotCount = state.shotCount + 1) to respotCueIfGone(finalBalls, false)
        }

        var assignedNote: String? = null
        if (myGroup == Group.OPEN && foulReason == null && objPotted.isNotEmpty() && !state.isBreak) {
            val firstPot = objPotted.first()
            val shooterGroup = if (firstPot in 1..7) Group.SOLIDS else Group.STRIPES
            val oppGroup = if (shooterGroup == Group.SOLIDS) Group.STRIPES else Group.SOLIDS
            groups = mapOf(shooter to shooterGroup, opp to oppGroup)
            assignedNote = "$shooter → ${shooterGroup.label}"
        }

        val updatedMyGroup = groups[shooter] ?: Group.OPEN
        val keptTurn = foulReason == null && objPotted.any {
            if (updatedMyGroup == Group.OPEN) true else it in ballIdsForGroup(updatedMyGroup)
        }
        val nextTurn = if (keptTurn) state.turnIdx else oppIdx
        val nextPlayer = state.players[nextTurn]
        val kitchen = (scratch || foulReason == "SOFT BREAK") && state.isBreak
        val hopMm = ((result.maxCueHeight - Pool3D.BALL_R) * 1000.0).toInt()
        val notes = buildList {
            if (hopMm >= 12) add("HOP ${hopMm}MM")
            if (result.clearedIds.isNotEmpty()) add("CLEARED #${result.clearedIds.sorted().joinToString(",")}")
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
            lastCall = notes.joinToString(" · "), lastFoul = foulReason != null,
            shotCount = state.shotCount + 1,
        ) to respotCueIfGone(finalBalls, kitchen)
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

        // Open Cutthroat selection: if shooter legally pots a ball and hasn't chosen a group yet, prompt them!
        val needsPick = foulReason == null && !state.isBreak && objPotted.isNotEmpty() &&
            myOwnIds.isEmpty() && state.unassignedGroups.isNotEmpty()

        val alive = if (state.assignedBalls.size >= state.players.size) {
            state.players.filter { p -> remainingForPlayer(state, finalBalls, p) > 0 }
        } else state.players

        if (alive.size == 1 && state.assignedBalls.size >= state.players.size) {
            val w = alive.first()
            return state.copy(winner = w, lastCall = "$w STANDS ALONE · WINS", lastFoul = false, isBreak = false, ballInHand = false, kitchenOnly = false, pendingGroupPicker = null, shotCount = state.shotCount + 1) to respotCueIfGone(finalBalls, false)
        }

        val keptTurn = foulReason == null && objPotted.isNotEmpty() && objPotted.any { it !in myOwnIds }
        var nextTurn = state.turnIdx
        if (!keptTurn || state.players[nextTurn] !in alive) {
            for (step in 1..state.players.size) {
                val cand = (state.turnIdx + step) % state.players.size
                if (state.players[cand] in alive) { nextTurn = cand; break }
            }
        }
        val nextPlayer = state.players[nextTurn]
        val kitchen = (scratch || foulReason == "SOFT BREAK") && state.isBreak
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

        if (9 in pocketed && foulReason == null) {
            return state.copy(winner = shooter, lastCall = "$shooter POTS #9 · WINS", lastFoul = false, isBreak = false, ballInHand = false, kitchenOnly = false, shotCount = state.shotCount + 1) to respotCueIfGone(finalBalls, false)
        }
        // On foul, respot the 9-ball if it went down
        val respotted = if (9 in pocketed && foulReason != null) {
            finalBalls.map { if (it.id == 9) Pool3D.Ball(9, Pool3D.HALF_W * 0.44, 0.0) else it }
        } else finalBalls
        val keptTurn = foulReason == null && objPotted.isNotEmpty()
        val nextTurn = if (keptTurn) state.turnIdx else oppIdx
        val nextPlayer = state.players[nextTurn]
        val kitchen = (scratch || foulReason == "SOFT BREAK") && state.isBreak
        val call = when {
            foulReason != null -> "$foulReason · BALL IN HAND ($nextPlayer)"
            keptTurn -> "$shooter CONTINUES"
            else -> "$nextPlayer TO SHOOT"
        }
        return state.copy(turnIdx = nextTurn, isBreak = false, ballInHand = foulReason != null, kitchenOnly = kitchen, lastCall = call, lastFoul = foulReason != null, shotCount = state.shotCount + 1) to respotCueIfGone(respotted, kitchen)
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
        val redsBefore = result.finalBalls
            .map { if (it.id in pocketed || it.id in offTable) it.copy(status = Pool3D.BallStatus.ON_TABLE) else it }
            .count { it.id in 101..115 && it.status == Pool3D.BallStatus.ON_TABLE }

        val targetIsRed = redsBefore > 0 && !state.snookerNeedColor
        val lowestColor = result.finalBalls
            .map { if (it.id in pocketed || it.id in offTable) it.copy(status = Pool3D.BallStatus.ON_TABLE) else it }
            .filter { it.id in 202..207 && it.status == Pool3D.BallStatus.ON_TABLE }
            .minOfOrNull { it.id }

        val hit = result.firstHitId
        val engineFoul = result.events.filterIsInstance<Pool3D.ShotEvent.Foul>()
            .firstOrNull { it.reason != "NO BALL HIT" }?.reason
        var foulReason: String? = null
        if (scratch) foulReason = "SCRATCH"
        else if (engineFoul != null) foulReason = engineFoul
        else if (hit == null) foulReason = "NO BALL HIT"
        else if (targetIsRed && hit !in 101..115) foulReason = "HIT RED FIRST"
        else if (!targetIsRed && redsBefore == 0 && lowestColor != null && hit != lowestColor) foulReason = "WRONG COLOR"
        else if (!targetIsRed && redsBefore > 0 && hit !in 202..207) foulReason = "HIT COLOR FIRST"

        val nextScores = state.scores.toMutableMap()
        val objPotted = pocketed.filter { it >= 101 }
        var keptTurn = false
        var nextNeedColor = false
        var ballsOut = result.finalBalls

        if (foulReason != null) {
            val penalty = maxOf(4, snookerPointValue(hit ?: 0))
            nextScores[opp] = (nextScores[opp] ?: 0) + penalty
        } else if (objPotted.isNotEmpty()) {
            val pts = objPotted.sumOf { snookerPointValue(it) }
            nextScores[shooter] = (nextScores[shooter] ?: 0) + pts
            keptTurn = true
            nextNeedColor = redsBefore > 0 && objPotted.any { it in 101..115 }
        }

        // Respot colors while reds still remain (or if a color was potted on a foul)
        if (redsBefore > 0 || foulReason != null) {
            ballsOut = ballsOut.map { b ->
                if (b.id in 202..207 && b.id in pocketed) {
                    val (sx, sy) = Pool3D.snookerSpot(b.id)
                    Pool3D.Ball(b.id, sx, sy, z = r)
                } else b
            }
        }

        val redsAfter = ballsOut.count { it.id in 101..115 && it.status == Pool3D.BallStatus.ON_TABLE }
        val colorsAfter = ballsOut.count { it.id in 202..207 && it.status == Pool3D.BallStatus.ON_TABLE }
        if (redsAfter == 0 && colorsAfter == 0) {
            val winner = nextScores.entries.maxByOrNull { it.value }?.key ?: shooter
            return state.copy(winner = winner, scores = nextScores, lastCall = "$winner WINS ${nextScores[winner]} PTS", lastFoul = false, isBreak = false, ballInHand = false, kitchenOnly = false, shotCount = state.shotCount + 1) to respotCueIfGone(ballsOut, false, r)
        }

        val nextTurn = if (keptTurn) state.turnIdx else oppIdx
        val nextPlayer = state.players[nextTurn]
        val call = when {
            foulReason != null -> "$foulReason (+${maxOf(4, snookerPointValue(hit ?: 0))} $opp)"
            keptTurn -> if (nextNeedColor) "$shooter · ON COLOR" else "$shooter · ON RED"
            else -> "$nextPlayer · ${if (redsAfter > 0) "RED" else "COLOR"}"
        }
        return state.copy(
            turnIdx = nextTurn, scores = nextScores, snookerNeedColor = nextNeedColor,
            isBreak = false, ballInHand = scratch, kitchenOnly = scratch,
            lastCall = call, lastFoul = foulReason != null, shotCount = state.shotCount + 1,
        ) to respotCueIfGone(ballsOut, scratch, r)
    }

    private fun evalRotation(state: MatchState, result: Pool3D.ShotResult): Pair<MatchState, List<Pool3D.Ball>> {
        val shooter = state.currentPlayer
        val oppIdx = (state.turnIdx + 1) % state.players.size
        val opp = state.players[oppIdx]
        val finalBalls = result.finalBalls
        val pocketed = result.events.filterIsInstance<Pool3D.ShotEvent.Pocketed>().map { it.ballId }.distinct()
        val offTable = result.events.filterIsInstance<Pool3D.ShotEvent.OffTable>().map { it.ballId }.distinct()
        val scratch = 0 in pocketed || 0 in offTable
        val objPotted = pocketed.filter { it in 1..15 }
        val lowestBefore = finalBalls
            .map { if (it.id in pocketed || it.id in offTable) it.copy(status = Pool3D.BallStatus.ON_TABLE) else it }
            .filter { it.id in 1..15 && it.status == Pool3D.BallStatus.ON_TABLE }
            .minOfOrNull { it.id }

        var foulReason: String? = null
        if (scratch) foulReason = "SCRATCH"
        else if (result.firstHitId == null) foulReason = "NO BALL HIT"
        else if (lowestBefore != null && result.firstHitId != lowestBefore) foulReason = "HIT #$lowestBefore FIRST"
        if (foulReason == null) foulReason = checkCommonBreakAndRail(state, result, objPotted)

        val nextScores = state.scores.toMutableMap()
        if (foulReason == null && objPotted.isNotEmpty()) {
            nextScores[shooter] = (nextScores[shooter] ?: 0) + objPotted.sum()
        }
        if ((nextScores[shooter] ?: 0) >= 61) {
            return state.copy(winner = shooter, scores = nextScores, lastCall = "$shooter · ${nextScores[shooter]} PTS · WINS", lastFoul = false, isBreak = false, ballInHand = false, kitchenOnly = false, shotCount = state.shotCount + 1) to respotCueIfGone(finalBalls, false)
        }
        val keptTurn = foulReason == null && objPotted.isNotEmpty()
        val nextTurn = if (keptTurn) state.turnIdx else oppIdx
        val nextPlayer = state.players[nextTurn]
        val call = if (foulReason != null) "$foulReason · BALL IN HAND ($nextPlayer)" else if (keptTurn) "$shooter · ${nextScores[shooter]} PTS" else "$nextPlayer TO SHOOT"
        return state.copy(turnIdx = nextTurn, scores = nextScores, isBreak = false, ballInHand = foulReason != null, kitchenOnly = scratch && state.isBreak, lastCall = call, lastFoul = foulReason != null, shotCount = state.shotCount + 1) to respotCueIfGone(finalBalls, scratch && state.isBreak)
    }

    private fun evalKiller(state: MatchState, result: Pool3D.ShotResult): Pair<MatchState, List<Pool3D.Ball>> {
        val shooter = state.currentPlayer
        val finalBalls = result.finalBalls
        val pocketed = result.events.filterIsInstance<Pool3D.ShotEvent.Pocketed>().map { it.ballId }.distinct()
        val scratch = 0 in pocketed || result.events.any { it is Pool3D.ShotEvent.OffTable && it.ballId == 0 }
        val objPotted = pocketed.filter { it in 1..15 }
        val nextLives = state.lives.toMutableMap()
        val safe = !scratch && objPotted.isNotEmpty()
        if (!safe && !state.isBreak) {
            nextLives[shooter] = ((nextLives[shooter] ?: 3) - 1).coerceAtLeast(0)
        }
        val alive = state.players.filter { (nextLives[it] ?: 0) > 0 }
        if (alive.size == 1) {
            val w = alive.first()
            return state.copy(winner = w, lives = nextLives, lastCall = "$w SURVIVES · WINS", lastFoul = false, isBreak = false, ballInHand = false, kitchenOnly = false, shotCount = state.shotCount + 1) to respotCueIfGone(finalBalls, false)
        }
        var nextTurn = state.turnIdx
        for (step in 1..state.players.size) {
            val cand = (state.turnIdx + step) % state.players.size
            if (state.players[cand] in alive) { nextTurn = cand; break }
        }
        val nextPlayer = state.players[nextTurn]
        val call = when {
            safe -> "$shooter SAFE · $nextPlayer NEXT"
            scratch -> "SCRATCH · -1♥ · $nextPlayer"
            state.isBreak -> "BREAK · $nextPlayer NEXT"
            else -> "$shooter -1♥ · $nextPlayer NEXT"
        }
        return state.copy(turnIdx = nextTurn, lives = nextLives, isBreak = false, ballInHand = scratch, kitchenOnly = scratch && state.isBreak, lastCall = call, lastFoul = scratch, shotCount = state.shotCount + 1) to respotCueIfGone(finalBalls, scratch && state.isBreak)
    }

    private fun respotCueIfGone(balls: List<Pool3D.Ball>, kitchenOnly: Boolean, ballR: Double = Pool3D.BALL_R): List<Pool3D.Ball> {
        val cue = balls.firstOrNull { it.id == 0 } ?: return balls
        if (cue.status == Pool3D.BallStatus.ON_TABLE) return balls
        val (sx, sy) = findLegalCueSpot(balls, kitchenOnly, ballR)
        return balls.map { if (it.id == 0) Pool3D.Ball(0, sx, sy, z = ballR) else it }
    }
}
