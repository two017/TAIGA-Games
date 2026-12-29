package app.taiga.games

/**
 * Pure-Kotlin deterministic Ultimate Tic-Tac-Toe (9×9 fractal meta-board) engine.
 * Zero Android dependencies so routing, free-move rules, sub-board/macro win & draw detection,
 * illegal move rejection, serialization, and bot AI are fully unit-tested.
 */
object UltimateTttEngine {
    const val OPEN = 0
    const val X = 1
    const val O = 2
    const val DRAW = 3
    const val FREE_BOARD = -1
    const val CELL_COUNT = 81
    const val BOARD_COUNT = 9

    val WIN_LINES: List<List<Int>> = listOf(
        listOf(0, 1, 2),
        listOf(3, 4, 5),
        listOf(6, 7, 8),
        listOf(0, 3, 6),
        listOf(1, 4, 7),
        listOf(2, 5, 8),
        listOf(0, 4, 8),
        listOf(2, 4, 6),
    )

    private val CORNERS = setOf(0, 2, 6, 8)

    data class Match(
        val cells: List<Int> = emptyCells(),
        val subStatus: List<Int> = emptySubStatus(),
        val players: List<String> = listOf("ARYR", "ARYK"),
        val turn: Int = X,
        val activeBoard: Int = FREE_BOARD,
        val lastBoard: Int = -1,
        val lastCell: Int = -1,
        val lastClaimedBoard: Int = -1,
        val moveCount: Int = 0,
        val winner: Int = OPEN,
        val vsBot: Boolean = false,
        val lastNote: String = "X starts · free choice",
    ) {
        val currentPlayer: String
            get() = players.getOrElse(turn - 1) { players.firstOrNull() ?: "ARYR" }

        val winnerName: String?
            get() = when (winner) {
                X -> players.getOrNull(0) ?: "X"
                O -> players.getOrNull(1) ?: "O"
                else -> null
            }

        val xCount: Int get() = subStatus.count { it == X }
        val oCount: Int get() = subStatus.count { it == O }

        fun cellAt(boardIdx: Int, cellIdx: Int): Int = cells[boardIdx * 9 + cellIdx]

        fun subBoard(boardIdx: Int): List<Int> = cells.subList(boardIdx * 9, boardIdx * 9 + 9)

        fun isBoardOpen(boardIdx: Int): Boolean =
            boardIdx in 0 until BOARD_COUNT && subStatus[boardIdx] == OPEN

        fun isPlayableBoard(boardIdx: Int): Boolean =
            winner == OPEN &&
                isBoardOpen(boardIdx) &&
                (activeBoard == FREE_BOARD || activeBoard == boardIdx)
    }

    data class MoveResult(
        val match: Match,
        val claimedBoard: Int,
        val drewSubBoard: Boolean,
        val wonMatch: Boolean,
        val drewMatch: Boolean,
        val nextActiveBoard: Int,
    )

    fun emptyCells(): List<Int> = List(CELL_COUNT) { OPEN }

    fun emptySubStatus(): List<Int> = List(BOARD_COUNT) { OPEN }

    fun opponent(mark: Int): Int = if (mark == X) O else X

    fun markLabel(mark: Int): String = when (mark) {
        X -> "X"
        O -> "O"
        DRAW -> "D"
        else -> ""
    }

    fun newMatch(players: List<String>, vsBot: Boolean = false): Match {
        val cleaned = players.distinct().take(2).let {
            when (it.size) {
                2 -> it
                1 -> listOf(it[0], if (vsBot) "BOT" else "ARYK")
                else -> listOf("ARYR", if (vsBot) "BOT" else "ARYK")
            }
        }
        return Match(
            cells = emptyCells(),
            subStatus = emptySubStatus(),
            players = cleaned,
            turn = X,
            activeBoard = FREE_BOARD,
            lastBoard = -1,
            lastCell = -1,
            lastClaimedBoard = -1,
            moveCount = 0,
            winner = OPEN,
            vsBot = vsBot,
            lastNote = "${cleaned[0]} (X) · FREE CHOICE",
        )
    }

    /** Returns the winning 3-index triplet if [player] has 3-in-a-row in [nine], else null. */
    fun winningLine(nine: List<Int>, player: Int): List<Int>? {
        if (nine.size < 9 || (player != X && player != O)) return null
        return WIN_LINES.firstOrNull { line ->
            nine[line[0]] == player && nine[line[1]] == player && nine[line[2]] == player
        }
    }

    /** Evaluates a 9-cell sub-board or 9-entry macro-board status: OPEN, X, O, or DRAW. */
    fun evaluateBoard(nine: List<Int>): Int {
        if (winningLine(nine, X) != null) return X
        if (winningLine(nine, O) != null) return O
        return if (nine.size >= 9 && nine.take(9).all { it != OPEN }) DRAW else OPEN
    }

    fun computeSubStatus(cells: List<Int>): List<Int> =
        if (cells.size != CELL_COUNT) emptySubStatus()
        else List(BOARD_COUNT) { b -> evaluateBoard(cells.subList(b * 9, b * 9 + 9)) }

    fun isLegalMove(match: Match, boardIdx: Int, cellIdx: Int): Boolean {
        if (match.winner != OPEN) return false
        if (boardIdx !in 0 until BOARD_COUNT || cellIdx !in 0 until BOARD_COUNT) return false
        if (match.subStatus[boardIdx] != OPEN) return false
        if (match.activeBoard != FREE_BOARD && match.activeBoard != boardIdx) return false
        return match.cellAt(boardIdx, cellIdx) == OPEN
    }

    fun legalMoves(match: Match): List<Pair<Int, Int>> {
        if (match.winner != OPEN) return emptyList()
        val boards = if (match.activeBoard == FREE_BOARD) {
            (0 until BOARD_COUNT).filter { match.subStatus[it] == OPEN }
        } else {
            listOf(match.activeBoard).filter { it in 0 until BOARD_COUNT && match.subStatus[it] == OPEN }
        }
        val out = ArrayList<Pair<Int, Int>>()
        for (b in boards) {
            for (c in 0 until BOARD_COUNT) {
                if (match.cellAt(b, c) == OPEN) out.add(b to c)
            }
        }
        return out
    }

    /** Applies a move and returns a [MoveResult], or null if the move is illegal. */
    fun playMove(match: Match, boardIdx: Int, cellIdx: Int): MoveResult? {
        if (!isLegalMove(match, boardIdx, cellIdx)) return null

        val actor = match.turn
        val nextCells = match.cells.toMutableList()
        nextCells[boardIdx * 9 + cellIdx] = actor

        val nextSub = match.subStatus.toMutableList()
        val subSlice = nextCells.subList(boardIdx * 9, boardIdx * 9 + 9)
        val subEval = evaluateBoard(subSlice)
        var claimedBoard = -1
        var drewSubBoard = false
        if (subEval == actor) {
            nextSub[boardIdx] = actor
            claimedBoard = boardIdx
        } else if (subEval == DRAW) {
            nextSub[boardIdx] = DRAW
            drewSubBoard = true
        }

        val macroWinner = evaluateBoard(nextSub)
        val wonMatch = macroWinner == actor
        val drewMatch = macroWinner == DRAW

        // Opponent is routed to the sub-board matching cellIdx, or gets free choice if finished.
        val nextActive = when {
            macroWinner != OPEN -> FREE_BOARD
            nextSub[cellIdx] == OPEN -> cellIdx
            else -> FREE_BOARD
        }
        val nextTurn = if (macroWinner != OPEN) actor else opponent(actor)
        val actorName = match.players.getOrElse(actor - 1) { markLabel(actor) }
        val nextName = match.players.getOrElse(nextTurn - 1) { markLabel(nextTurn) }

        val note = when {
            wonMatch -> "$actorName WINS!"
            drewMatch -> "MACRO DRAW!"
            claimedBoard != -1 && nextActive == FREE_BOARD ->
                "$actorName TAKES #${claimedBoard + 1} · FREE"
            claimedBoard != -1 ->
                "$actorName TAKES #${claimedBoard + 1} → #${nextActive + 1}"
            drewSubBoard && nextActive == FREE_BOARD ->
                "BOARD #${boardIdx + 1} DRAWN · FREE"
            drewSubBoard ->
                "BOARD #${boardIdx + 1} DRAWN → #${nextActive + 1}"
            nextActive == FREE_BOARD ->
                "$nextName · FREE CHOICE"
            else ->
                "$nextName → BOARD #${nextActive + 1}"
        }

        val nextMatch = match.copy(
            cells = nextCells,
            subStatus = nextSub,
            turn = nextTurn,
            activeBoard = nextActive,
            lastBoard = boardIdx,
            lastCell = cellIdx,
            lastClaimedBoard = claimedBoard,
            moveCount = match.moveCount + 1,
            winner = macroWinner,
            lastNote = note,
        )
        return MoveResult(
            match = nextMatch,
            claimedBoard = claimedBoard,
            drewSubBoard = drewSubBoard,
            wonMatch = wonMatch,
            drewMatch = drewMatch,
            nextActiveBoard = nextActive,
        )
    }

    /** Returns true if placing [player] on any single empty cell in [nine] wins that board. */
    private fun hasImmediateWin(nine: List<Int>, player: Int): Boolean {
        for (line in WIN_LINES) {
            var mine = 0
            var empty = 0
            for (idx in line) {
                when (nine[idx]) {
                    player -> mine++
                    OPEN -> empty++
                }
            }
            if (mine == 2 && empty == 1) return true
        }
        return false
    }

    private fun countImmediateWins(nine: List<Int>, player: Int): Int {
        var count = 0
        for (line in WIN_LINES) {
            var mine = 0
            var empty = 0
            for (idx in line) {
                when (nine[idx]) {
                    player -> mine++
                    OPEN -> empty++
                }
            }
            if (mine == 2 && empty == 1) count++
        }
        return count
    }

    private fun lineCreatesThreat(nine: List<Int>, cellIdx: Int, player: Int): Int {
        var threats = 0
        for (line in WIN_LINES) {
            if (cellIdx !in line) continue
            var mine = 0
            var opp = 0
            for (idx in line) {
                if (idx == cellIdx) continue
                when (nine[idx]) {
                    player -> mine++
                    OPEN -> Unit
                    else -> opp++
                }
            }
            if (opp == 0) {
                threats += when (mine) {
                    1 -> 2
                    0 -> 1
                    else -> 0
                }
            }
        }
        return threats
    }

    private fun lineBlocksOpponentPair(nine: List<Int>, cellIdx: Int, opp: Int): Boolean =
        WIN_LINES.any { line ->
            cellIdx in line && line.count { it != cellIdx && nine[it] == opp } == 2
        }

    /**
     * Smart heuristic Ultimate Tic-Tac-Toe AI.
     * Prioritizes immediate macro wins, sub-board claims & macro blocks, local tactics,
     * and crucially penalizes routing the opponent into a winnable or free-choice board.
     */
    fun pickBotMove(match: Match): Pair<Int, Int>? {
        val moves = legalMoves(match)
        if (moves.isEmpty()) return null
        if (moves.size == 1) return moves[0]

        val me = match.turn
        val opp = opponent(me)
        var bestMove = moves[0]
        var bestScore = Int.MIN_VALUE

        for ((b, c) in moves) {
            val res = playMove(match, b, c) ?: continue
            if (res.wonMatch) return b to c

            val beforeSub = match.subBoard(b)
            var score = 0

            // 1. Sub-board claim & macro synergy
            if (res.claimedBoard == b) {
                score += 240
                if (b == 4) score += 95
                else if (b in CORNERS) score += 55
                else score += 25

                if (lineBlocksOpponentPair(match.subStatus, b, opp)) score += 220
                score += countImmediateWins(res.match.subStatus, me) * 140
            } else if (res.drewSubBoard) {
                // Drawing a board the opponent was close to winning is valuable
                if (hasImmediateWin(beforeSub, opp)) score += 110
                if (lineBlocksOpponentPair(match.subStatus, b, opp)) score += 90
            }

            // 2. Local sub-board tactics
            if (res.claimedBoard != b && lineBlocksOpponentPair(beforeSub, c, opp)) {
                score += 120
                if (lineBlocksOpponentPair(match.subStatus, b, opp)) score += 90
                if (b == 4) score += 35
            }
            score += lineCreatesThreat(beforeSub, c, me) * 18
            if (c == 4) score += 20 else if (c in CORNERS) score += 12
            if (b == 4) score += 14 else if (b in CORNERS) score += 8

            // 3. Routing awareness: punish giving opponent free choice or winning replies
            val dest = res.nextActiveBoard
            if (dest == FREE_BOARD) {
                score -= 160
                val openBoards = (0 until BOARD_COUNT).filter { res.match.subStatus[it] == OPEN }
                var oppCanMacroWin = false
                var oppWinBoards = 0
                for (ob in openBoards) {
                    if (hasImmediateWin(res.match.subBoard(ob), opp)) {
                        oppWinBoards++
                        val simMacro = res.match.subStatus.toMutableList()
                        simMacro[ob] = opp
                        if (evaluateBoard(simMacro) == opp) oppCanMacroWin = true
                    }
                }
                if (oppCanMacroWin) score -= 90_000
                else if (oppWinBoards > 0) score -= 220 + oppWinBoards * 50
            } else {
                val destBoard = res.match.subBoard(dest)
                if (hasImmediateWin(destBoard, opp)) {
                    val simMacro = res.match.subStatus.toMutableList()
                    simMacro[dest] = opp
                    if (evaluateBoard(simMacro) == opp) {
                        score -= 100_000
                    } else {
                        score -= 260
                        if (dest == 4) score -= 110
                        else if (dest in CORNERS) score -= 60
                        if (lineBlocksOpponentPair(res.match.subStatus, dest, me)) score -= 80
                    }
                } else {
                    // Reward sending opponent to a board with few threats for them
                    val oppThreats = countImmediateWins(destBoard, opp)
                    score -= oppThreats * 25
                    val myMarks = destBoard.count { it == me }
                    val oppMarks = destBoard.count { it == opp }
                    score += (myMarks - oppMarks) * 10
                    if (dest !in CORNERS && dest != 4) score += 10
                }
            }

            // Deterministic tie-break for lively varied openings
            score += (b * 13 + c * 7 + match.moveCount * 3) % 5

            if (score > bestScore) {
                bestScore = score
                bestMove = b to c
            }
        }

        return bestMove
    }

    /** Compact 81-char encoding for Firestore `uttt/{id}` ('.', 'X', 'O'). */
    fun encodeCells(cells: List<Int>): String =
        if (cells.size != CELL_COUNT) ".".repeat(CELL_COUNT)
        else buildString(CELL_COUNT) {
            for (v in cells) {
                append(
                    when (v) {
                        X -> 'X'
                        O -> 'O'
                        else -> '.'
                    },
                )
            }
        }

    fun decodeCells(raw: String): List<Int> {
        if (raw.length != CELL_COUNT) return emptyCells()
        return List(CELL_COUNT) { idx ->
            when (raw[idx]) {
                'X' -> X
                'O' -> O
                else -> OPEN
            }
        }
    }

    /** Compact 9-char encoding for sub-board winners ('.', 'X', 'O', 'D'). */
    fun encodeSubStatus(subStatus: List<Int>): String =
        if (subStatus.size != BOARD_COUNT) ".".repeat(BOARD_COUNT)
        else buildString(BOARD_COUNT) {
            for (v in subStatus) {
                append(
                    when (v) {
                        X -> 'X'
                        O -> 'O'
                        DRAW -> 'D'
                        else -> '.'
                    },
                )
            }
        }

    fun decodeSubStatus(raw: String): List<Int> {
        if (raw.length != BOARD_COUNT) return emptySubStatus()
        return List(BOARD_COUNT) { idx ->
            when (raw[idx]) {
                'X' -> X
                'O' -> O
                'D' -> DRAW
                else -> OPEN
            }
        }
    }
}
