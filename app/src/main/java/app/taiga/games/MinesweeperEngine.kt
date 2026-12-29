package app.taiga.games

import kotlin.math.abs

/**
 * Pure-Kotlin deterministic Minesweeper Duel engine.
 * Zero Android dependencies so mine generation, daily seeds, guaranteed safe first-click,
 * neighbor counts, flood-fill reveal, flags, chording, and win/loss are unit-tested.
 */
object MinesweeperEngine {

    enum class Difficulty(
        val label: String,
        val cols: Int,
        val rows: Int,
        val mines: Int,
    ) {
        EASY("8×10", 8, 10, 12),
        MED("10×14", 10, 14, 24),
        HARD("12×16", 12, 16, 42);

        val cellCount: Int get() = cols * rows
        val safeCount: Int get() = cellCount - mines
    }

    enum class GameStatus { READY, PLAYING, WON, LOST }

    data class Cell(
        val isMine: Boolean = false,
        val adjacent: Int = 0,
        val isRevealed: Boolean = false,
        val isFlagged: Boolean = false,
        val isDetonated: Boolean = false,
        val isWrongFlag: Boolean = false,
    )

    data class RevealOutcome(
        val state: GameState,
        val revealedCoords: List<Pair<Int, Int>>,
        val hitMine: Boolean,
        val won: Boolean,
        val changed: Boolean,
    )

    data class GameState(
        val difficulty: Difficulty = Difficulty.EASY,
        val cells: List<Cell> = emptyCells(difficulty),
        val status: GameStatus = GameStatus.READY,
        val seed: Long? = null,
        val isDaily: Boolean = false,
        val dayKey: String = "",
        val minesPlaced: Boolean = false,
        val startCell: Pair<Int, Int>? = null,
        val moveCount: Int = 0,
        val revealedCount: Int = 0,
        val flaggedCount: Int = 0,
        val boomAt: Pair<Int, Int>? = null,
    ) {
        val remainingMines: Int get() = difficulty.mines - flaggedCount
        fun cellAt(x: Int, y: Int): Cell = cells[y * difficulty.cols + x]
        fun inBounds(x: Int, y: Int): Boolean = x in 0 until difficulty.cols && y in 0 until difficulty.rows
    }

    /** Small deterministic SplitMix64 PRNG so seeded Daily Duel boards match on every JVM/device. */
    private class SplitMix64(private var state: Long) {
        fun nextLong(): Long {
            state += -0x61c8864680b583ebL
            var z = state
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            return z xor (z ushr 31)
        }

        fun nextInt(bound: Int): Int {
            require(bound > 0) { "bound must be positive" }
            val raw = nextLong() ushr 1
            return (raw % bound.toLong()).toInt()
        }
    }

    fun emptyCells(difficulty: Difficulty): List<Cell> = List(difficulty.cellCount) { Cell() }

    /** Deterministic FNV-1a 64-bit seed from YYYY-MM-DD and board size. */
    fun dateSeed(dayKey: String, difficulty: Difficulty): Long {
        val input = "TAIGA-MINES:$dayKey:${difficulty.name}"
        var hash = -0x340d631b7bdddcdbL
        for (ch in input) {
            hash = hash xor ch.code.toLong()
            hash *= 0x100000001b3L
        }
        return hash
    }

    /** Short uppercase hex code for displaying the daily seed badge. */
    fun seedBadge(seed: Long): String {
        val short = (seed xor (seed ushr 32)) and 0xFFFFL
        return short.toString(16).uppercase().padStart(4, '0')
    }

    /** All 8 surrounding in-bounds neighbor coordinates around (x, y). */
    fun neighbors8(difficulty: Difficulty, x: Int, y: Int): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>(8)
        for (dy in -1..1) {
            for (dx in -1..1) {
                if (dx == 0 && dy == 0) continue
                val nx = x + dx
                val ny = y + dy
                if (nx in 0 until difficulty.cols && ny in 0 until difficulty.rows) {
                    out.add(nx to ny)
                }
            }
        }
        return out
    }

    /** Creates a fresh unseeded/classic game. Mines are placed on first click with a safe 3×3 pocket. */
    fun newClassic(difficulty: Difficulty, seed: Long? = null): GameState = GameState(
        difficulty = difficulty,
        cells = emptyCells(difficulty),
        status = GameStatus.READY,
        seed = seed,
        isDaily = false,
        minesPlaced = false,
    )

    /**
     * Creates today's seeded Daily Duel board.
     * Every player with the same (dayKey, difficulty) gets the exact same mine layout
     * and the exact same guaranteed safe 3×3 opening pocket at [GameState.startCell].
     */
    fun newDaily(dayKey: String, difficulty: Difficulty): GameState {
        val seed = dateSeed(dayKey, difficulty)
        val rng = SplitMix64(seed xor 0x51A7BEEF1234L)
        val minX = 2.coerceAtMost(difficulty.cols - 1)
        val maxX = (difficulty.cols - 3).coerceAtLeast(minX)
        val minY = 2.coerceAtMost(difficulty.rows - 1)
        val maxY = (difficulty.rows - 3).coerceAtLeast(minY)
        val startX = minX + rng.nextInt(maxX - minX + 1)
        val startY = minY + rng.nextInt(maxY - minY + 1)
        val cells = placeMines(difficulty, seed, startX, startY)
        return GameState(
            difficulty = difficulty,
            cells = cells,
            status = GameStatus.READY,
            seed = seed,
            isDaily = true,
            dayKey = dayKey,
            minesPlaced = true,
            startCell = startX to startY,
        )
    }

    /** Places exact mine count deterministically, guaranteeing a safe 3×3 pocket around (safeX, safeY). */
    fun placeMines(
        difficulty: Difficulty,
        seed: Long,
        safeX: Int,
        safeY: Int,
    ): List<Cell> {
        val total = difficulty.cellCount
        val candidates = ArrayList<Int>(total)
        for (y in 0 until difficulty.rows) {
            for (x in 0 until difficulty.cols) {
                if (abs(x - safeX) <= 1 && abs(y - safeY) <= 1) continue
                candidates.add(y * difficulty.cols + x)
            }
        }
        // Fallback only if board were ever too tiny for a 3x3 exclusion zone
        val pool = if (candidates.size >= difficulty.mines) {
            candidates
        } else {
            val safeIdx = safeY * difficulty.cols + safeX
            (0 until total).filter { it != safeIdx }.toMutableList()
        }

        val rng = SplitMix64(seed)
        val mineCount = difficulty.mines.coerceAtMost(pool.size)
        for (i in 0 until mineCount) {
            val j = i + rng.nextInt(pool.size - i)
            val tmp = pool[i]
            pool[i] = pool[j]
            pool[j] = tmp
        }

        val mines = BooleanArray(total)
        for (i in 0 until mineCount) {
            mines[pool[i]] = true
        }

        return List(total) { idx ->
            val x = idx % difficulty.cols
            val y = idx / difficulty.cols
            val isMine = mines[idx]
            val adj = if (isMine) {
                0
            } else {
                var count = 0
                for ((nx, ny) in neighbors8(difficulty, x, y)) {
                    if (mines[ny * difficulty.cols + nx]) count++
                }
                count
            }
            Cell(isMine = isMine, adjacent = adj)
        }
    }

    /** Convenience for opening a Daily Duel's guaranteed safe starting pocket. */
    fun startDaily(state: GameState): RevealOutcome {
        val start = state.startCell ?: (state.difficulty.cols / 2 to state.difficulty.rows / 2)
        return reveal(state, start.first, start.second)
    }

    /** Builds a state from an explicit set of mine coordinates (useful for unit tests). */
    fun fromMineSet(difficulty: Difficulty, mineCoords: Set<Pair<Int, Int>>): GameState {
        val total = difficulty.cellCount
        val cells = List(total) { idx ->
            val x = idx % difficulty.cols
            val y = idx / difficulty.cols
            val isMine = (x to y) in mineCoords
            val adj = if (isMine) {
                0
            } else {
                neighbors8(difficulty, x, y).count { it in mineCoords }
            }
            Cell(isMine = isMine, adjacent = adj)
        }
        return GameState(
            difficulty = difficulty,
            cells = cells,
            status = GameStatus.PLAYING,
            minesPlaced = true,
        )
    }

    /** Reveals cell (x, y), generating mines on first click if needed and flood-filling zero cells. */
    fun reveal(state: GameState, x: Int, y: Int): RevealOutcome {
        if (state.status == GameStatus.WON || state.status == GameStatus.LOST) {
            return RevealOutcome(state, emptyList(), hitMine = false, won = false, changed = false)
        }
        if (!state.inBounds(x, y)) {
            return RevealOutcome(state, emptyList(), hitMine = false, won = false, changed = false)
        }
        val idx = y * state.difficulty.cols + x
        val initialCell = state.cells[idx]
        if (initialCell.isRevealed || initialCell.isFlagged) {
            return RevealOutcome(state, emptyList(), hitMine = false, won = false, changed = false)
        }

        val work = if (!state.minesPlaced) {
            val useSeed = state.seed ?: ((x.toLong() * 73856093L) xor (y.toLong() * 19349663L) xor (state.difficulty.mines.toLong() * 83492791L))
            val placed = placeMines(state.difficulty, useSeed, x, y).toMutableList()
            // Preserve any flags placed before the first click
            for (i in placed.indices) {
                if (state.cells[i].isFlagged) {
                    placed[i] = placed[i].copy(isFlagged = true)
                }
            }
            placed
        } else {
            state.cells.toMutableList()
        }

        val target = work[idx]
        val baseMove = state.moveCount + 1
        if (target.isMine) {
            val lostState = detonate(state, work, x, y, baseMove)
            return RevealOutcome(lostState, listOf(x to y), hitMine = true, won = false, changed = true)
        }

        val revealedNow = floodReveal(state.difficulty, work, x, y)
        val totalRevealed = state.revealedCount + revealedNow.size
        val won = totalRevealed >= state.difficulty.safeCount
        var flaggedCount = state.flaggedCount
        if (won) {
            for (i in work.indices) {
                val c = work[i]
                if (c.isMine && !c.isFlagged) {
                    work[i] = c.copy(isFlagged = true)
                    flaggedCount++
                }
            }
        }
        val next = state.copy(
            cells = work,
            status = if (won) GameStatus.WON else GameStatus.PLAYING,
            minesPlaced = true,
            moveCount = baseMove,
            revealedCount = totalRevealed,
            flaggedCount = flaggedCount,
        )
        return RevealOutcome(next, revealedNow, hitMine = false, won = won, changed = true)
    }

    /** Toggles a flag on an unrevealed cell. Does not trigger mine placement or start the clock. */
    fun toggleFlag(state: GameState, x: Int, y: Int): GameState {
        if (state.status == GameStatus.WON || state.status == GameStatus.LOST) return state
        if (!state.inBounds(x, y)) return state
        val idx = y * state.difficulty.cols + x
        val cell = state.cells[idx]
        if (cell.isRevealed) return state
        val nextFlag = !cell.isFlagged
        val work = state.cells.toMutableList()
        work[idx] = cell.copy(isFlagged = nextFlag)
        return state.copy(
            cells = work,
            flaggedCount = state.flaggedCount + if (nextFlag) 1 else -1,
        )
    }

    /** Returns true when a revealed numbered cell has exactly as many adjacent flags as its number and hidden unflagged neighbors remain. */
    fun isChordReady(state: GameState, x: Int, y: Int): Boolean {
        if (state.status != GameStatus.PLAYING || !state.inBounds(x, y)) return false
        val cell = state.cellAt(x, y)
        if (!cell.isRevealed || cell.isMine || cell.adjacent <= 0) return false
        val nbs = neighbors8(state.difficulty, x, y)
        var flags = 0
        var hiddenUnflagged = 0
        for ((nx, ny) in nbs) {
            val nc = state.cellAt(nx, ny)
            if (nc.isFlagged) flags++
            else if (!nc.isRevealed) hiddenUnflagged++
        }
        return flags == cell.adjacent && hiddenUnflagged > 0
    }

    /** Chord-reveals all unflagged hidden neighbors of a satisfied revealed number tile. */
    fun chord(state: GameState, x: Int, y: Int): RevealOutcome {
        if (!isChordReady(state, x, y)) {
            return RevealOutcome(state, emptyList(), hitMine = false, won = false, changed = false)
        }
        val work = state.cells.toMutableList()
        val revealedNow = ArrayList<Pair<Int, Int>>()
        var boomCoord: Pair<Int, Int>? = null
        val nbs = neighbors8(state.difficulty, x, y)

        for ((nx, ny) in nbs) {
            val ni = ny * state.difficulty.cols + nx
            val nc = work[ni]
            if (nc.isRevealed || nc.isFlagged) continue
            if (nc.isMine) {
                boomCoord = nx to ny
                break
            }
            revealedNow.addAll(floodReveal(state.difficulty, work, nx, ny))
        }

        val nextMove = state.moveCount + 1
        if (boomCoord != null) {
            val lostState = detonate(state, work, boomCoord.first, boomCoord.second, nextMove)
            return RevealOutcome(
                state = lostState,
                revealedCoords = revealedNow + boomCoord,
                hitMine = true,
                won = false,
                changed = true,
            )
        }

        if (revealedNow.isEmpty()) {
            return RevealOutcome(state, emptyList(), hitMine = false, won = false, changed = false)
        }

        val totalRevealed = state.revealedCount + revealedNow.size
        val won = totalRevealed >= state.difficulty.safeCount
        var flaggedCount = state.flaggedCount
        if (won) {
            for (i in work.indices) {
                val c = work[i]
                if (c.isMine && !c.isFlagged) {
                    work[i] = c.copy(isFlagged = true)
                    flaggedCount++
                }
            }
        }
        val next = state.copy(
            cells = work,
            status = if (won) GameStatus.WON else GameStatus.PLAYING,
            moveCount = nextMove,
            revealedCount = totalRevealed,
            flaggedCount = flaggedCount,
        )
        return RevealOutcome(next, revealedNow, hitMine = false, won = won, changed = true)
    }

    private fun floodReveal(
        difficulty: Difficulty,
        work: MutableList<Cell>,
        startX: Int,
        startY: Int,
    ): List<Pair<Int, Int>> {
        val revealed = ArrayList<Pair<Int, Int>>()
        val queue = ArrayDeque<Pair<Int, Int>>()
        val startIdx = startY * difficulty.cols + startX
        if (work[startIdx].isRevealed || work[startIdx].isFlagged || work[startIdx].isMine) {
            return emptyList()
        }
        work[startIdx] = work[startIdx].copy(isRevealed = true)
        revealed.add(startX to startY)
        if (work[startIdx].adjacent == 0) {
            queue.addLast(startX to startY)
        }

        while (queue.isNotEmpty()) {
            val (cx, cy) = queue.removeFirst()
            for ((nx, ny) in neighbors8(difficulty, cx, cy)) {
                val ni = ny * difficulty.cols + nx
                val nc = work[ni]
                if (nc.isRevealed || nc.isFlagged || nc.isMine) continue
                work[ni] = nc.copy(isRevealed = true)
                revealed.add(nx to ny)
                if (nc.adjacent == 0) {
                    queue.addLast(nx to ny)
                }
            }
        }
        return revealed
    }

    private fun detonate(
        state: GameState,
        work: MutableList<Cell>,
        boomX: Int,
        boomY: Int,
        nextMove: Int,
    ): GameState {
        for (i in work.indices) {
            val c = work[i]
            val cx = i % state.difficulty.cols
            val cy = i / state.difficulty.cols
            when {
                cx == boomX && cy == boomY -> {
                    work[i] = c.copy(isRevealed = true, isDetonated = true)
                }
                c.isMine && !c.isFlagged -> {
                    work[i] = c.copy(isRevealed = true)
                }
                !c.isMine && c.isFlagged -> {
                    work[i] = c.copy(isWrongFlag = true)
                }
            }
        }
        return state.copy(
            cells = work,
            status = GameStatus.LOST,
            minesPlaced = true,
            moveCount = nextMove,
            boomAt = boomX to boomY,
        )
    }

    /** Exact fixed-width stopwatch formatting: "MM:SS.mmm". */
    fun formatClock(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val minutes = clamped / 60_000L
        val seconds = (clamped % 60_000L) / 1_000L
        val millis = clamped % 1_000L
        val mm = minutes.toString().padStart(2, '0')
        val ss = seconds.toString().padStart(2, '0')
        val mmm = millis.toString().padStart(3, '0')
        return "$mm:$ss.$mmm"
    }

    /** Compact leaderboard formatting: "14.238s" or "1:12.405". */
    fun formatShortTime(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val minutes = clamped / 60_000L
        val seconds = (clamped % 60_000L) / 1_000L
        val millis = (clamped % 1_000L).toString().padStart(3, '0')
        return if (minutes > 0L) {
            "$minutes:${seconds.toString().padStart(2, '0')}.$millis"
        } else {
            "$seconds.${millis}s"
        }
    }
}
