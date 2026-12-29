package app.taiga.games

import kotlin.math.abs

/**
 * Pure-Kotlin deterministic Connect 4 engine supporting Classic 7×6 and Pop-Out modes.
 * Zero Android dependencies so every win rule, pop-out gravity shift, double-win,
 * draw condition, bot search, and Firestore codec is unit-tested.
 */
object Connect4Engine {
    const val COLS = 7
    const val ROWS = 6
    const val CELL_COUNT = COLS * ROWS
    const val EMPTY = -1

    enum class Mode(val label: String, val subtitle: String) {
        CLASSIC("CLASSIC", "7×6 DROP"),
        POPOUT("POP-OUT", "DROP OR POP"),
    }

    enum class BotLevel(val label: String, val classicDepth: Int, val popDepth: Int) {
        CHILL("CHILL", 2, 2),
        SHARP("SHARP", 4, 3),
        FIEND("FIEND", 6, 4),
    }

    data class Pos(val col: Int, val row: Int)

    data class Move(val col: Int, val isPop: Boolean = false)

    data class Match(
        val mode: Mode = Mode.CLASSIC,
        val players: List<String> = listOf("ARYR", "ARYK"),
        val board: List<Int> = emptyBoard(),
        val turnIdx: Int = 0,
        val moveCount: Int = 0,
        val winnerIdx: Int? = null,
        val isDraw: Boolean = false,
        val winLine: List<Pos> = emptyList(),
        val lastMoveCol: Int = -1,
        val lastMoveRow: Int = -1,
        val lastMovePop: Boolean = false,
        val lastBlocked: Boolean = false,
        val lastDoubleWin: Boolean = false,
        val lastNote: String = "Drop a disc.",
        val vsBot: Boolean = false,
        val botLevel: BotLevel = BotLevel.SHARP,
    ) {
        val currentPlayer: String get() = players.getOrElse(turnIdx) { players.firstOrNull() ?: "ARYR" }
        val isOver: Boolean get() = winnerIdx != null || isDraw
        fun cellAt(col: Int, row: Int): Int = board[row * COLS + col]
        fun discCount(playerIdx: Int): Int = board.count { it == playerIdx }
    }

    data class MoveResult(
        val match: Match,
        val move: Move,
        val landingRow: Int,
        val poppedDisc: Boolean,
        val blockedThreat: Boolean,
        val isDoubleWin: Boolean,
    )

    private val DIRECTIONS = arrayOf(
        1 to 0,  // horizontal
        0 to 1,  // vertical
        1 to 1,  // diagonal down-right
        1 to -1, // diagonal up-right
    )

    private val CENTER_ORDER = intArrayOf(3, 2, 4, 1, 5, 0, 6)
    private const val WIN_SCORE = 100_000

    fun emptyBoard(): List<Int> = List(CELL_COUNT) { EMPTY }

    fun newMatch(
        mode: Mode = Mode.CLASSIC,
        players: List<String> = listOf("ARYR", "ARYK"),
        vsBot: Boolean = false,
        botLevel: BotLevel = BotLevel.SHARP,
    ): Match {
        val cleaned = players.distinct().take(2).let {
            if (it.size == 2) it else listOf(it.firstOrNull() ?: "ARYR", if (it.firstOrNull() == "ARYK") "ARYR" else "ARYK")
        }
        return Match(
            mode = mode,
            players = cleaned,
            board = emptyBoard(),
            turnIdx = 0,
            moveCount = 0,
            lastNote = "${cleaned[0]}'S TURN",
            vsBot = vsBot,
            botLevel = botLevel,
        )
    }

    /** Returns the row index (0 = top, ROWS - 1 = bottom) where a dropped disc lands, or -1 if full/invalid. */
    fun dropRow(board: List<Int>, col: Int): Int {
        if (col !in 0 until COLS) return -1
        for (r in ROWS - 1 downTo 0) {
            if (board[r * COLS + col] == EMPTY) return r
        }
        return -1
    }

    fun canDrop(match: Match, col: Int): Boolean {
        if (match.isOver) return false
        return dropRow(match.board, col) >= 0
    }

    fun canPop(board: List<Int>, col: Int, playerIdx: Int, mode: Mode): Boolean {
        if (mode != Mode.POPOUT) return false
        if (col !in 0 until COLS) return false
        return board[(ROWS - 1) * COLS + col] == playerIdx
    }

    fun canPop(match: Match, col: Int): Boolean {
        if (match.isOver) return false
        return canPop(match.board, col, match.turnIdx, match.mode)
    }

    fun isLegalMove(match: Match, move: Move): Boolean =
        if (move.isPop) canPop(match, move.col) else canDrop(match, move.col)

    fun legalMoves(board: List<Int>, playerIdx: Int, mode: Mode): List<Move> {
        val out = ArrayList<Move>(COLS * 2)
        for (c in CENTER_ORDER) {
            if (dropRow(board, c) >= 0) out.add(Move(c, isPop = false))
        }
        if (mode == Mode.POPOUT) {
            for (c in CENTER_ORDER) {
                if (canPop(board, c, playerIdx, mode)) out.add(Move(c, isPop = true))
            }
        }
        return out
    }

    fun legalMoves(match: Match): List<Move> {
        if (match.isOver) return emptyList()
        return legalMoves(match.board, match.turnIdx, match.mode)
    }

    /**
     * Finds the longest contiguous winning run (>= 4 discs) for [playerIdx], or empty if none.
     * Returned cells are sorted along the winning direction so UI can draw a single continuous line.
     */
    fun findWinLine(board: List<Int>, playerIdx: Int): List<Pos> {
        if (playerIdx < 0) return emptyList()
        for (r in 0 until ROWS) {
            for (c in 0 until COLS) {
                if (board[r * COLS + c] != playerIdx) continue
                for ((dc, dr) in DIRECTIONS) {
                    val pr = r - dr
                    val pc = c - dc
                    if (pc in 0 until COLS && pr in 0 until ROWS && board[pr * COLS + pc] == playerIdx) {
                        continue
                    }
                    val run = ArrayList<Pos>(6)
                    var cc = c
                    var cr = r
                    while (cc in 0 until COLS && cr in 0 until ROWS && board[cr * COLS + cc] == playerIdx) {
                        run.add(Pos(cc, cr))
                        cc += dc
                        cr += dr
                    }
                    if (run.size >= 4) return run
                }
            }
        }
        return emptyList()
    }

    /** Returns true if [playerIdx] would win immediately by dropping a disc into any column. */
    fun hasImmediateDropWin(board: List<Int>, playerIdx: Int): Boolean {
        for (c in 0 until COLS) {
            val r = dropRow(board, c)
            if (r < 0) continue
            val test = board.toMutableList()
            test[r * COLS + c] = playerIdx
            if (findWinLine(test, playerIdx).isNotEmpty()) return true
        }
        return false
    }

    /** Applies a drop or pop-out move and returns full transition metadata, or null if illegal. */
    fun playMove(match: Match, move: Move): MoveResult? {
        if (!isLegalMove(match, move)) return null
        val actor = match.turnIdx
        val opp = 1 - actor
        val nextBoard = match.board.toMutableList()

        val landingRow: Int
        val blockedThreat: Boolean

        if (!move.isPop) {
            landingRow = dropRow(match.board, move.col)
            // Detect whether this drop occupied an immediate winning square for the opponent.
            val oppTest = match.board.toMutableList()
            oppTest[landingRow * COLS + move.col] = opp
            blockedThreat = findWinLine(oppTest, opp).isNotEmpty()
            nextBoard[landingRow * COLS + move.col] = actor
        } else {
            landingRow = ROWS - 1
            val oppThreatBefore = hasImmediateDropWin(match.board, opp)
            for (r in ROWS - 1 downTo 1) {
                nextBoard[r * COLS + move.col] = nextBoard[(r - 1) * COLS + move.col]
            }
            nextBoard[move.col] = EMPTY
            val oppThreatAfter = hasImmediateDropWin(nextBoard, opp)
            blockedThreat = oppThreatBefore && !oppThreatAfter
        }

        val actorLine = findWinLine(nextBoard, actor)
        val oppLine = if (move.isPop) findWinLine(nextBoard, opp) else emptyList()

        // Official Pop-Out double-win rule: if both players get 4-in-a-row simultaneously,
        // the player who made the pop wins.
        val isDoubleWin = actorLine.isNotEmpty() && oppLine.isNotEmpty()
        val winnerIdx: Int?
        val winLine: List<Pos>
        when {
            actorLine.isNotEmpty() -> {
                winnerIdx = actor
                winLine = actorLine
            }
            oppLine.isNotEmpty() -> {
                winnerIdx = opp
                winLine = oppLine
            }
            else -> {
                winnerIdx = null
                winLine = emptyList()
            }
        }

        val nextTurn = if (winnerIdx == null) opp else actor
        val isDraw = winnerIdx == null && legalMoves(nextBoard, nextTurn, match.mode).isEmpty()

        val actorName = match.players.getOrElse(actor) { "P${actor + 1}" }
        val nextName = match.players.getOrElse(nextTurn) { "P${nextTurn + 1}" }
        val note = when {
            isDoubleWin -> "DOUBLE 4 · $actorName WINS!"
            winnerIdx != null -> "${match.players.getOrElse(winnerIdx) { "P${winnerIdx + 1}" }} WINS!"
            isDraw -> "DRAW · BOARD FULL"
            move.isPop && blockedThreat -> "POP BLOCK!"
            move.isPop -> "$actorName POPPED COL ${move.col + 1}"
            blockedThreat -> "BLOCKED! · $nextName'S TURN"
            else -> "$nextName'S TURN"
        }

        val updated = match.copy(
            board = nextBoard.toList(),
            turnIdx = nextTurn,
            moveCount = match.moveCount + 1,
            winnerIdx = winnerIdx,
            isDraw = isDraw,
            winLine = winLine,
            lastMoveCol = move.col,
            lastMoveRow = landingRow,
            lastMovePop = move.isPop,
            lastBlocked = blockedThreat,
            lastDoubleWin = isDoubleWin,
            lastNote = note,
        )

        return MoveResult(
            match = updated,
            move = move,
            landingRow = landingRow,
            poppedDisc = move.isPop,
            blockedThreat = blockedThreat,
            isDoubleWin = isDoubleWin,
        )
    }

    /** Picks the strongest legal move via alpha-beta negamax search. */
    fun pickBotMove(match: Match, depth: Int? = null): Move? {
        if (match.isOver) return null
        val moves = legalMoves(match)
        if (moves.isEmpty()) return null
        if (moves.size == 1) return moves[0]

        val searchDepth = (depth ?: if (match.mode == Mode.POPOUT) match.botLevel.popDepth else match.botLevel.classicDepth)
            .coerceIn(1, 7)
        val boardArr = match.board.toIntArray()
        val me = match.turnIdx

        // Fast path: take an immediate winning move (prefers drops over pops on ties).
        for (m in moves) {
            if (isImmediateWin(boardArr, m, me)) return m
        }

        var bestMove = moves[0]
        var bestScore = Int.MIN_VALUE + 1
        var alpha = Int.MIN_VALUE + 1
        val beta = Int.MAX_VALUE

        for (m in moves) {
            val saved = applyInPlace(boardArr, m, me)
            val opponentWonOnPop = m.isPop && hasWinFast(boardArr, 1 - me)
            val score = if (opponentWonOnPop) {
                -(WIN_SCORE - 1)
            } else {
                -negamax(
                    board = boardArr,
                    player = 1 - me,
                    depth = searchDepth - 1,
                    ply = 1,
                    alphaInit = -beta,
                    beta = -alpha,
                    mode = match.mode,
                )
            }
            undoInPlace(boardArr, m, saved)

            // Small deterministic jitter on exact ties so bot games stay lively.
            val tieBias = if (!m.isPop) 1 else 0
            val total = score * 2 + tieBias
            if (total > bestScore) {
                bestScore = total
                bestMove = m
            }
            if (score > alpha) alpha = score
        }
        return bestMove
    }

    private fun negamax(
        board: IntArray,
        player: Int,
        depth: Int,
        ply: Int,
        alphaInit: Int,
        beta: Int,
        mode: Mode,
    ): Int {
        val opp = 1 - player
        if (depth <= 0) {
            return evaluateBoard(board, player, mode)
        }

        var alpha = alphaInit
        var moved = false
        var best = Int.MIN_VALUE + 1

        // 1. Check drops first (center-outward for stronger pruning)
        for (c in CENTER_ORDER) {
            val r = dropRowFast(board, c)
            if (r < 0) continue
            moved = true
            board[r * COLS + c] = player
            val score = if (hasWinFast(board, player)) {
                WIN_SCORE - ply
            } else {
                -negamax(board, opp, depth - 1, ply + 1, -beta, -alpha, mode)
            }
            board[r * COLS + c] = EMPTY

            if (score > best) best = score
            if (score > alpha) alpha = score
            if (alpha >= beta) return best
        }

        // 2. Check pops in Pop-Out mode
        if (mode == Mode.POPOUT) {
            for (c in CENTER_ORDER) {
                if (board[(ROWS - 1) * COLS + c] != player) continue
                moved = true
                val savedCol = popColInPlace(board, c)
                val actorWin = hasWinFast(board, player)
                val oppWin = if (!actorWin) hasWinFast(board, opp) else false
                val score = when {
                    actorWin -> WIN_SCORE - ply
                    oppWin -> -(WIN_SCORE - ply)
                    else -> -negamax(board, opp, depth - 1, ply + 1, -beta, -alpha, mode)
                }
                restoreColInPlace(board, c, savedCol)

                if (score > best) best = score
                if (score > alpha) alpha = score
                if (alpha >= beta) return best
            }
        }

        return if (!moved) 0 else best
    }

    private fun isImmediateWin(board: IntArray, move: Move, player: Int): Boolean {
        val saved = applyInPlace(board, move, player)
        val won = hasWinFast(board, player)
        undoInPlace(board, move, saved)
        return won
    }

    private fun applyInPlace(board: IntArray, move: Move, player: Int): IntArray {
        if (!move.isPop) {
            val r = dropRowFast(board, move.col)
            board[r * COLS + move.col] = player
            return intArrayOf(r)
        }
        return popColInPlace(board, move.col)
    }

    private fun undoInPlace(board: IntArray, move: Move, saved: IntArray) {
        if (!move.isPop) {
            board[saved[0] * COLS + move.col] = EMPTY
        } else {
            restoreColInPlace(board, move.col, saved)
        }
    }

    private fun dropRowFast(board: IntArray, col: Int): Int {
        for (r in ROWS - 1 downTo 0) {
            if (board[r * COLS + col] == EMPTY) return r
        }
        return -1
    }

    private fun popColInPlace(board: IntArray, col: Int): IntArray {
        val saved = IntArray(ROWS) { r -> board[r * COLS + col] }
        for (r in ROWS - 1 downTo 1) {
            board[r * COLS + col] = board[(r - 1) * COLS + col]
        }
        board[col] = EMPTY
        return saved
    }

    private fun restoreColInPlace(board: IntArray, col: Int, saved: IntArray) {
        for (r in 0 until ROWS) {
            board[r * COLS + col] = saved[r]
        }
    }

    private fun hasWinFast(board: IntArray, player: Int): Boolean {
        // Horizontal
        for (r in 0 until ROWS) {
            val base = r * COLS
            for (c in 0..COLS - 4) {
                if (board[base + c] == player &&
                    board[base + c + 1] == player &&
                    board[base + c + 2] == player &&
                    board[base + c + 3] == player
                ) return true
            }
        }
        // Vertical
        for (c in 0 until COLS) {
            for (r in 0..ROWS - 4) {
                if (board[r * COLS + c] == player &&
                    board[(r + 1) * COLS + c] == player &&
                    board[(r + 2) * COLS + c] == player &&
                    board[(r + 3) * COLS + c] == player
                ) return true
            }
        }
        // Diagonal down-right
        for (r in 0..ROWS - 4) {
            for (c in 0..COLS - 4) {
                if (board[r * COLS + c] == player &&
                    board[(r + 1) * COLS + c + 1] == player &&
                    board[(r + 2) * COLS + c + 2] == player &&
                    board[(r + 3) * COLS + c + 3] == player
                ) return true
            }
        }
        // Diagonal up-right
        for (r in 3 until ROWS) {
            for (c in 0..COLS - 4) {
                if (board[r * COLS + c] == player &&
                    board[(r - 1) * COLS + c + 1] == player &&
                    board[(r - 2) * COLS + c + 2] == player &&
                    board[(r - 3) * COLS + c + 3] == player
                ) return true
            }
        }
        return false
    }

    private fun evaluateBoard(board: IntArray, player: Int, mode: Mode): Int {
        val opp = 1 - player
        var score = 0

        // Center column preference
        for (r in 0 until ROWS) {
            for (c in 0 until COLS) {
                val cell = board[r * COLS + c]
                if (cell == EMPTY) continue
                val w = 3 - abs(3 - c) // 0..3
                if (cell == player) score += w * 2 else score -= w * 2
            }
        }

        // In Pop-Out mode, bottom-row discs give tactical pop flexibility.
        if (mode == Mode.POPOUT) {
            val bottom = (ROWS - 1) * COLS
            for (c in 0 until COLS) {
                val cell = board[bottom + c]
                if (cell == player) score += 3 else if (cell == opp) score -= 3
            }
        }

        // Score all 4-cell windows
        for (r in 0 until ROWS) {
            for (c in 0..COLS - 4) {
                score += scoreWindow(board, c, r, 1, 0, player, opp)
            }
        }
        for (c in 0 until COLS) {
            for (r in 0..ROWS - 4) {
                score += scoreWindow(board, c, r, 0, 1, player, opp)
            }
        }
        for (r in 0..ROWS - 4) {
            for (c in 0..COLS - 4) {
                score += scoreWindow(board, c, r, 1, 1, player, opp)
            }
        }
        for (r in 3 until ROWS) {
            for (c in 0..COLS - 4) {
                score += scoreWindow(board, c, r, 1, -1, player, opp)
            }
        }

        return score
    }

    private fun scoreWindow(
        board: IntArray,
        startCol: Int,
        startRow: Int,
        dc: Int,
        dr: Int,
        player: Int,
        opp: Int,
    ): Int {
        var myCount = 0
        var oppCount = 0
        var emptyCount = 0
        var playableEmpty = false
        for (k in 0..3) {
            val c = startCol + k * dc
            val r = startRow + k * dr
            val v = board[r * COLS + c]
            when (v) {
                player -> myCount++
                opp -> oppCount++
                else -> {
                    emptyCount++
                    if (r == ROWS - 1 || board[(r + 1) * COLS + c] != EMPTY) {
                        playableEmpty = true
                    }
                }
            }
        }
        return when {
            myCount == 3 && emptyCount == 1 -> if (playableEmpty) 28 else 14
            myCount == 2 && emptyCount == 2 -> 4
            oppCount == 3 && emptyCount == 1 -> if (playableEmpty) -34 else -16
            oppCount == 2 && emptyCount == 2 -> -4
            else -> 0
        }
    }

    /** Compact 42-char encoding for Firestore `connect4/{id}` ('.' = empty, '0'/'1' = player). */
    fun encodeBoard(board: List<Int>): String = buildString(CELL_COUNT) {
        for (i in 0 until CELL_COUNT) {
            when (board.getOrElse(i) { EMPTY }) {
                0 -> append('0')
                1 -> append('1')
                else -> append('.')
            }
        }
    }

    fun decodeBoard(raw: String): List<Int> {
        if (raw.length != CELL_COUNT) return emptyBoard()
        return List(CELL_COUNT) { i ->
            when (raw[i]) {
                '0' -> 0
                '1' -> 1
                else -> EMPTY
            }
        }
    }
}
