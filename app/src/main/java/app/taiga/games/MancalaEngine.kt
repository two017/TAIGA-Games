package app.taiga.games

/**
 * Pure-Kotlin deterministic Mancala (Kalah / Pallanguzhi 2×6) engine.
 * Zero Android dependencies so every sowing rule, capture, store skip, sweep,
 * seed-conservation invariant, encoding, and bot move is directly unit-tested.
 *
 * Board slot layout (14 slots, counter-clockwise):
 * - 0..5   : Player 0 pits (side 0)
 * - 6      : Player 0 store (STORE_0)
 * - 7..12  : Player 1 pits (side 1)
 * - 13     : Player 1 store (STORE_1)
 *
 * Opposite pit mapping: pit i (in 0..5 or 7..12) is directly across from (12 - i).
 * Total seeds across all 14 slots is strictly conserved at TOTAL_SEEDS = 48.
 */
object MancalaEngine {
    const val PITS_PER_SIDE = 6
    const val SEEDS_PER_PIT = 4
    const val STORE_0 = 6
    const val STORE_1 = 13
    const val BOARD_SIZE = 14
    const val TOTAL_SEEDS = PITS_PER_SIDE * 2 * SEEDS_PER_PIT // 48

    val SIDE_0: IntRange = 0..5
    val SIDE_1: IntRange = 7..12

    /** One step of seed-by-seed sowing (or end-of-move capture) for UI animation. */
    data class SowStep(
        val index: Int,
        val pitsAfter: List<Int>,
        val isCapture: Boolean = false,
        val capturedFrom: Int = -1,
        val landedInOwnStore: Boolean = false,
    )

    data class MoveResult(
        val pitIdx: Int,
        val actorIdx: Int,
        val steps: List<SowStep>,
        val finalPits: List<Int>,
        val lastIdx: Int,
        val extraTurn: Boolean,
        val capturedCount: Int,
        val capturedPit: Int,
        val swept: Boolean,
        val gameOver: Boolean,
        val winnerIdx: Int?,
        val isDraw: Boolean,
    )

    data class Match(
        val players: List<String> = listOf("ARYR", "ARYK"),
        val pits: List<Int> = initialPits(),
        val turnIdx: Int = 0,
        val moveCount: Int = 0,
        val winnerIdx: Int? = null,
        val isDraw: Boolean = false,
        val lastNote: String = "SOW A PIT TO START",
        val lastCapturedCount: Int = 0,
        val lastPit: Int = -1,
        val lastExtraTurn: Boolean = false,
        val vsBot: Boolean = false,
    ) {
        val currentPlayer: String get() = players.getOrElse(turnIdx) { players.firstOrNull() ?: "ARYR" }
        val gameOver: Boolean get() = winnerIdx != null || isDraw
        fun storeOf(playerIdx: Int): Int = if (playerIdx == 0) pits[STORE_0] else pits[STORE_1]
        fun sideSum(playerIdx: Int): Int = sideRange(playerIdx).sumOf { pits[it] }
        fun totalSeeds(): Int = pits.sum()
    }

    fun initialPits(): List<Int> = List(BOARD_SIZE) { i ->
        if (i == STORE_0 || i == STORE_1) 0 else SEEDS_PER_PIT
    }

    fun newMatch(players: List<String>, vsBot: Boolean = false): Match {
        val cleaned = players.map { it.trim().uppercase() }.filter { it.isNotEmpty() }.distinct().take(2)
        val seats = when {
            cleaned.size >= 2 -> cleaned
            cleaned.size == 1 -> listOf(cleaned[0], if (vsBot) "BOT" else "ARYK")
            else -> listOf("ARYR", if (vsBot) "BOT" else "ARYK")
        }
        return Match(
            players = seats,
            pits = initialPits(),
            turnIdx = 0,
            lastNote = "${seats[0]} TO SOW",
            vsBot = vsBot,
        )
    }

    fun sideRange(playerIdx: Int): IntRange = if (playerIdx == 0) SIDE_0 else SIDE_1

    fun storeIndex(playerIdx: Int): Int = if (playerIdx == 0) STORE_0 else STORE_1

    fun isStore(idx: Int): Boolean = idx == STORE_0 || idx == STORE_1

    fun isPitOnSide(idx: Int, playerIdx: Int): Boolean = idx in sideRange(playerIdx)

    /** Returns the pit directly opposite [idx], or -1 for stores/out-of-range indices. */
    fun oppositePit(idx: Int): Int = when (idx) {
        in SIDE_0, in SIDE_1 -> 12 - idx
        else -> -1
    }

    fun isLegalMove(match: Match, pitIdx: Int): Boolean {
        if (match.gameOver) return false
        if (pitIdx !in sideRange(match.turnIdx)) return false
        return match.pits.getOrNull(pitIdx)?.let { it > 0 } == true
    }

    fun legalMoves(match: Match): List<Int> {
        if (match.gameOver) return emptyList()
        return sideRange(match.turnIdx).filter { match.pits[it] > 0 }
    }

    /**
     * Simulates sowing from [pitIdx] for the current player, returning every intermediate step
     * for smooth animated playback plus exact capture/extra-turn/sweep/winner outcomes.
     */
    fun simulateMove(match: Match, pitIdx: Int): MoveResult? {
        if (!isLegalMove(match, pitIdx)) return null
        val actor = match.turnIdx
        val ownStore = storeIndex(actor)
        val oppStore = storeIndex(1 - actor)
        val work = match.pits.toMutableList()
        var hand = work[pitIdx]
        work[pitIdx] = 0

        val steps = ArrayList<SowStep>(hand + 2)
        var cursor = pitIdx
        while (hand > 0) {
            cursor = (cursor + 1) % BOARD_SIZE
            if (cursor == oppStore) continue
            work[cursor] = work[cursor] + 1
            hand--
            steps.add(
                SowStep(
                    index = cursor,
                    pitsAfter = work.toList(),
                    landedInOwnStore = (hand == 0 && cursor == ownStore),
                ),
            )
        }

        val lastIdx = cursor
        var capturedCount = 0
        var capturedPit = -1

        // Classic capture: last seed landed in an empty pit on own side and opposite pit is non-empty.
        if (isPitOnSide(lastIdx, actor) && work[lastIdx] == 1) {
            val opp = oppositePit(lastIdx)
            if (opp >= 0 && work[opp] > 0) {
                capturedPit = opp
                capturedCount = work[opp] + 1
                work[ownStore] = work[ownStore] + capturedCount
                work[opp] = 0
                work[lastIdx] = 0
                steps.add(
                    SowStep(
                        index = lastIdx,
                        pitsAfter = work.toList(),
                        isCapture = true,
                        capturedFrom = opp,
                    ),
                )
            }
        }

        // End-of-game sweep: if either side is empty, sweep remaining seeds into their owner's store.
        val side0Empty = SIDE_0.all { work[it] == 0 }
        val side1Empty = SIDE_1.all { work[it] == 0 }
        val swept = side0Empty || side1Empty
        if (swept) {
            if (!side0Empty) {
                val rem0 = SIDE_0.sumOf { work[it] }
                for (i in SIDE_0) work[i] = 0
                work[STORE_0] = work[STORE_0] + rem0
            }
            if (!side1Empty) {
                val rem1 = SIDE_1.sumOf { work[it] }
                for (i in SIDE_1) work[i] = 0
                work[STORE_1] = work[STORE_1] + rem1
            }
        }

        val gameOver = swept
        val extraTurn = !gameOver && lastIdx == ownStore
        val winnerIdx: Int?
        val isDraw: Boolean
        if (gameOver) {
            val s0 = work[STORE_0]
            val s1 = work[STORE_1]
            when {
                s0 > s1 -> {
                    winnerIdx = 0
                    isDraw = false
                }
                s1 > s0 -> {
                    winnerIdx = 1
                    isDraw = false
                }
                else -> {
                    winnerIdx = null
                    isDraw = true
                }
            }
        } else {
            winnerIdx = null
            isDraw = false
        }

        return MoveResult(
            pitIdx = pitIdx,
            actorIdx = actor,
            steps = steps,
            finalPits = work.toList(),
            lastIdx = lastIdx,
            extraTurn = extraTurn,
            capturedCount = capturedCount,
            capturedPit = capturedPit,
            swept = swept,
            gameOver = gameOver,
            winnerIdx = winnerIdx,
            isDraw = isDraw,
        )
    }

    fun applyResult(match: Match, res: MoveResult): Match {
        val nextTurn = if (res.gameOver || res.extraTurn) match.turnIdx else 1 - match.turnIdx
        val actorName = match.players.getOrElse(res.actorIdx) { "P${res.actorIdx + 1}" }
        val nextName = match.players.getOrElse(nextTurn) { "P${nextTurn + 1}" }
        val note = when {
            res.isDraw -> "DRAW · ${res.finalPits[STORE_0]}–${res.finalPits[STORE_1]}"
            res.winnerIdx != null -> {
                val winName = match.players.getOrElse(res.winnerIdx) { "P${res.winnerIdx + 1}" }
                val s0 = res.finalPits[STORE_0]
                val s1 = res.finalPits[STORE_1]
                "$winName WINS · ${maxOf(s0, s1)}–${minOf(s0, s1)}"
            }
            res.capturedCount >= 5 -> "MASSIVE CAPTURE ×${res.capturedCount}! $nextName"
            res.capturedCount > 0 -> "$actorName CAPTURED ${res.capturedCount}! $nextName"
            res.extraTurn -> "$actorName EXTRA TURN!"
            else -> "$nextName TO SOW"
        }
        return match.copy(
            pits = res.finalPits,
            turnIdx = nextTurn,
            moveCount = match.moveCount + 1,
            winnerIdx = res.winnerIdx,
            isDraw = res.isDraw,
            lastNote = note,
            lastCapturedCount = res.capturedCount,
            lastPit = res.pitIdx,
            lastExtraTurn = res.extraTurn,
        )
    }

    /** Convenience helper: simulate and apply in one call, or return null if illegal. */
    fun playMove(match: Match, pitIdx: Int): Match? {
        val res = simulateMove(match, pitIdx) ?: return null
        return applyResult(match, res)
    }

    /**
     * Smart greedy / 1-ply Bot AI:
     * - Takes immediate wins
     * - Strongly favors extra turns and large captures
     * - Avoids handing the opponent an immediate big capture or easy extra turn
     */
    fun pickBotMove(match: Match): Int? {
        val legal = legalMoves(match)
        if (legal.isEmpty()) return null
        val bot = match.turnIdx
        val botStore = storeIndex(bot)
        val oppStore = storeIndex(1 - bot)
        var bestPit = legal.first()
        var bestScore = Int.MIN_VALUE

        for (pit in legal) {
            val res = simulateMove(match, pit) ?: continue
            var score = when {
                res.winnerIdx == bot -> 100_000
                res.winnerIdx == 1 - bot -> -100_000
                res.isDraw -> (res.finalPits[botStore] - match.pits[oppStore])
                else -> 0
            }

            val storeGain = res.finalPits[botStore] - match.pits[botStore]
            score += storeGain * 28
            if (res.capturedCount > 0) score += res.capturedCount * 38
            if (res.extraTurn) score += 240

            // Peek 1-ply ahead for opponent's best immediate counter (if turn passes)
            if (!res.gameOver && !res.extraTurn) {
                val after = applyResult(match, res)
                val oppMoves = legalMoves(after)
                var maxOppThreat = 0
                for (oppPit in oppMoves) {
                    val oppRes = simulateMove(after, oppPit) ?: continue
                    val oppGain = oppRes.finalPits[oppStore] - after.pits[oppStore]
                    val threat = oppGain * 22 +
                        oppRes.capturedCount * 28 +
                        (if (oppRes.extraTurn) 90 else 0) +
                        (if (oppRes.winnerIdx == 1 - bot) 50_000 else 0)
                    if (threat > maxOppThreat) maxOppThreat = threat
                }
                score -= maxOppThreat
            } else if (!res.gameOver && res.extraTurn) {
                // Slight bonus if another extra turn or capture is lined up right after
                val after = applyResult(match, res)
                var followUpBest = 0
                for (fp in legalMoves(after)) {
                    val fRes = simulateMove(after, fp) ?: continue
                    val bonus = fRes.capturedCount * 22 + (if (fRes.extraTurn) 80 else 0)
                    if (bonus > followUpBest) followUpBest = bonus
                }
                score += followUpBest
            }

            // Slight positional preference: keep seeds flowing toward own store (closer pits first on ties)
            score += (pit - sideRange(bot).first) * 3

            if (score > bestScore) {
                bestScore = score
                bestPit = pit
            }
        }
        return bestPit
    }

    /** Compact comma-separated encoding for Firestore `mancala/{id}`. */
    fun encodePits(pits: List<Int>): String = pits.joinToString(",")

    /** Decodes 14 non-negative pit integers, falling back to [initialPits] if malformed. */
    fun decodePits(raw: String): List<Int> {
        if (raw.isBlank()) return initialPits()
        val parts = raw.split(',')
        if (parts.size != BOARD_SIZE) return initialPits()
        val parsed = parts.map { it.trim().toIntOrNull() }
        if (parsed.any { it == null || it < 0 }) return initialPits()
        return parsed.map { it!! }
    }
}
