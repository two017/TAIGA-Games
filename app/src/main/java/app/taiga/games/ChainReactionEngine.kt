package app.taiga.games

import kotlin.math.abs

/**
 * Pure-Kotlin deterministic Chain Reaction engine for 2–5 players.
 * Zero Android dependencies so every explosion wave, capture, elimination, and win rule is unit-tested.
 */
object ChainReactionEngine {
    enum class BoardSize(val label: String, val cols: Int, val rows: Int) {
        BLITZ("5×7", 5, 7),
        CLASSIC("6×9", 6, 9),
        CHAOS("8×12", 8, 12),
    }

    data class Cell(val count: Int = 0, val owner: Int = -1)

    data class Burst(val x: Int, val y: Int, val owner: Int)

    /** One simultaneous explosion wave for smooth 60 fps canvas animation. */
    data class Wave(
        val bursts: List<Burst>,
        val gridAfter: List<Cell>,
    )

    data class MoveResult(
        val waves: List<Wave>,
        val finalGrid: List<Cell>,
        val eliminatedNow: List<Int>,
        val maxWaveSize: Int,
        val winnerIdx: Int?,
    )

    data class Match(
        val size: BoardSize = BoardSize.CLASSIC,
        val players: List<String> = listOf("ARYR", "ARYK"),
        val grid: List<Cell> = emptyGrid(size),
        val turnIdx: Int = 0,
        val moveCount: Int = 0,
        val eliminated: Set<Int> = emptySet(),
        val winnerIdx: Int? = null,
        val lastNote: String = "Tap any cell to place an orb.",
        val lastChainCount: Int = 0,
        val vsBot: Boolean = false,
    ) {
        val currentPlayer: String get() = players.getOrElse(turnIdx) { players.firstOrNull() ?: "ARYR" }
        fun orbCount(playerIdx: Int): Int = grid.sumOf { if (it.owner == playerIdx) it.count else 0 }
        fun cellAt(x: Int, y: Int): Cell = grid[y * size.cols + x]
    }

    fun emptyGrid(size: BoardSize): List<Cell> = List(size.cols * size.rows) { Cell() }

    fun criticalMass(size: BoardSize, x: Int, y: Int): Int {
        val edgeX = (x == 0 || x == size.cols - 1)
        val edgeY = (y == 0 || y == size.rows - 1)
        return when {
            edgeX && edgeY -> 2
            edgeX || edgeY -> 3
            else -> 4
        }
    }

    fun neighbors(size: BoardSize, x: Int, y: Int): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>(4)
        if (x > 0) out.add(x - 1 to y)
        if (x < size.cols - 1) out.add(x + 1 to y)
        if (y > 0) out.add(x to y - 1)
        if (y < size.rows - 1) out.add(x to y + 1)
        return out
    }

    fun isLegalMove(match: Match, x: Int, y: Int): Boolean {
        if (match.winnerIdx != null) return false
        if (x !in 0 until match.size.cols || y !in 0 until match.size.rows) return false
        val c = match.cellAt(x, y)
        return c.owner == -1 || c.owner == match.turnIdx
    }

    fun newMatch(size: BoardSize, players: List<String>, vsBot: Boolean = false): Match {
        val cleaned = players.distinct().take(5).ifEmpty { listOf("ARYR", "ARYK") }
        return Match(
            size = size,
            players = cleaned,
            grid = emptyGrid(size),
            turnIdx = 0,
            lastNote = "${cleaned[0]} starts",
            vsBot = vsBot,
        )
    }

    /** Executes one move and records every simultaneous explosion wave for animation. */
    fun simulateMove(match: Match, x: Int, y: Int): MoveResult? {
        if (!isLegalMove(match, x, y)) return null
        val s = match.size
        val actor = match.turnIdx
        val work = match.grid.toMutableList()
        val startIdx = y * s.cols + x
        val cur = work[startIdx]
        work[startIdx] = Cell(cur.count + 1, actor)

        val waves = ArrayList<Wave>()
        val nextElim = match.eliminated.toMutableSet()
        var winner: Int? = null
        var maxWave = 0
        val canEliminate = match.moveCount + 1 >= match.players.size

        var safety = 0
        while (safety < 200) {
            safety++
            val exploding = ArrayList<Burst>()
            for (cy in 0 until s.rows) {
                for (cx in 0 until s.cols) {
                    val idx = cy * s.cols + cx
                    val cell = work[idx]
                    if (cell.count >= criticalMass(s, cx, cy)) {
                        exploding.add(Burst(cx, cy, cell.owner))
                    }
                }
            }
            if (exploding.isEmpty()) break
            maxWave = maxOf(maxWave, exploding.size)

            // Simultaneous wave detonation
            for (b in exploding) {
                val idx = b.y * s.cols + b.x
                val rem = work[idx].count - criticalMass(s, b.x, b.y)
                work[idx] = if (rem > 0) Cell(rem, b.owner) else Cell()
            }
            for (b in exploding) {
                for ((nx, ny) in neighbors(s, b.x, b.y)) {
                    val ni = ny * s.cols + nx
                    work[ni] = Cell(work[ni].count + 1, b.owner)
                }
            }
            waves.add(Wave(exploding, work.toList()))

            // Stop immediately once only one player remains with orbs on the board!
            if (canEliminate) {
                val alive = (0 until match.players.size).filter { p -> work.any { it.owner == p && it.count > 0 } }
                if (alive.size <= 1) {
                    winner = alive.firstOrNull() ?: actor
                    for (p in 0 until match.players.size) {
                        if (p != winner) nextElim.add(p)
                    }
                    break
                }
            }
        }

        val eliminatedNow = ArrayList<Int>()
        if (canEliminate && winner == null) {
            for (p in 0 until match.players.size) {
                if (p !in match.eliminated && work.none { it.owner == p && it.count > 0 }) {
                    eliminatedNow.add(p)
                    nextElim.add(p)
                }
            }
            val alive = (0 until match.players.size).filter { it !in nextElim }
            if (alive.size == 1) winner = alive.first()
        } else if (winner != null) {
            for (p in 0 until match.players.size) {
                if (p != winner && p !in match.eliminated) eliminatedNow.add(p)
            }
        }

        return MoveResult(
            waves = waves,
            finalGrid = work.toList(),
            eliminatedNow = eliminatedNow,
            maxWaveSize = maxWave,
            winnerIdx = winner,
        )
    }

    fun applyResult(match: Match, res: MoveResult): Match {
        val nextElim = match.eliminated + res.eliminatedNow
        val totalWaves = res.waves.size
        var nextTurn = match.turnIdx
        if (res.winnerIdx == null) {
            for (step in 1..match.players.size) {
                val cand = (match.turnIdx + step) % match.players.size
                if (cand !in nextElim) {
                    nextTurn = cand
                    break
                }
            }
        }
        val note = when {
            res.winnerIdx != null -> "${match.players[res.winnerIdx]} DOMINATES!"
            res.eliminatedNow.isNotEmpty() -> {
                val names = res.eliminatedNow.joinToString(", ") { match.players[it] }
                "$names ELIMINATED!"
            }
            totalWaves >= 4 -> "MEGA CHAIN ×$totalWaves!"
            totalWaves >= 2 -> "CHAIN ×$totalWaves · ${match.players[nextTurn]}"
            else -> "${match.players[nextTurn]}'S TURN"
        }
        return match.copy(
            grid = res.finalGrid,
            turnIdx = nextTurn,
            moveCount = match.moveCount + 1,
            eliminated = nextElim,
            winnerIdx = res.winnerIdx,
            lastNote = note,
            lastChainCount = totalWaves,
        )
    }

    /** Smart greedy AI move selector for solo warmup games (prefers imminent captures & safe critical cells). */
    fun pickBotMove(match: Match): Pair<Int, Int>? {
        val s = match.size
        val me = match.turnIdx
        var best: Pair<Int, Int>? = null
        var bestScore = Int.MIN_VALUE
        for (y in 0 until s.rows) {
            for (x in 0 until s.cols) {
                if (!isLegalMove(match, x, y)) continue
                val cell = match.cellAt(x, y)
                val crit = criticalMass(s, x, y)
                val nearEnemy = neighbors(s, x, y).count { (nx, ny) ->
                    val nc = match.cellAt(nx, ny)
                    nc.owner != -1 && nc.owner != me
                }
                val nearEnemyCrit = neighbors(s, x, y).count { (nx, ny) ->
                    val nc = match.cellAt(nx, ny)
                    nc.owner != -1 && nc.owner != me && nc.count >= criticalMass(s, nx, ny) - 1
                }
                var score = 0
                if (cell.count == crit - 1 && nearEnemy > 0) score += 60 + nearEnemy * 15
                else if (cell.count == crit - 1) score += 18
                if (nearEnemyCrit > 0 && cell.count < crit - 1) score -= 40 * nearEnemyCrit
                // Prefer corners & edges early for easy explosive leverage
                score += (4 - crit) * 10
                score += cell.count * 6
                // Small deterministic tie-break
                score += ((x * 31 + y * 17 + match.moveCount * 7) % 5)
                if (score > bestScore) {
                    bestScore = score
                    best = x to y
                }
            }
        }
        return best
    }

    /** Compact string encoding for Firestore `chainrx/{id}` ("owner:count,..." per cell). */
    fun encodeGrid(grid: List<Cell>): String = grid.joinToString(",") { c ->
        if (c.owner == -1 || c.count == 0) "." else "${c.owner}:${c.count}"
    }

    fun decodeGrid(raw: String, size: BoardSize): List<Cell> {
        val parts = raw.split(',')
        if (parts.size != size.cols * size.rows) return emptyGrid(size)
        return parts.map { tok ->
            if (tok == "." || !tok.contains(':')) Cell()
            else {
                val (o, cnt) = tok.split(':')
                Cell(count = cnt.toIntOrNull()?.coerceIn(0, 8) ?: 0, owner = o.toIntOrNull() ?: -1)
            }
        }
    }

    fun countAlive(match: Match): Int = (0 until match.players.size).count { it !in match.eliminated }

    /** Helper for tests: finds a corner cell coordinates. */
    fun cornerCell(which: Int, size: BoardSize): Pair<Int, Int> = when (abs(which) % 4) {
        0 -> 0 to 0
        1 -> size.cols - 1 to 0
        2 -> size.cols - 1 to size.rows - 1
        else -> 0 to size.rows - 1
    }
}
