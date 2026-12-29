package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Connect4EngineTest {

    private fun boardFromRows(vararg rows: String): List<Int> {
        require(rows.size == Connect4Engine.ROWS) { "Expected ${Connect4Engine.ROWS} rows" }
        val out = ArrayList<Int>(Connect4Engine.CELL_COUNT)
        for (row in rows) {
            require(row.length == Connect4Engine.COLS) { "Expected ${Connect4Engine.COLS} cols in '$row'" }
            for (ch in row) {
                out.add(
                    when (ch) {
                        '0' -> 0
                        '1' -> 1
                        else -> Connect4Engine.EMPTY
                    },
                )
            }
        }
        return out
    }

    @Test
    fun detectsHorizontalWin() {
        var m = Connect4Engine.newMatch(Connect4Engine.Mode.CLASSIC)
        // P0 drops 0,1,2,3 while P1 drops 0,1,2 above them
        m = Connect4Engine.playMove(m, Connect4Engine.Move(0))!!.match
        m = Connect4Engine.playMove(m, Connect4Engine.Move(0))!!.match
        m = Connect4Engine.playMove(m, Connect4Engine.Move(1))!!.match
        m = Connect4Engine.playMove(m, Connect4Engine.Move(1))!!.match
        m = Connect4Engine.playMove(m, Connect4Engine.Move(2))!!.match
        m = Connect4Engine.playMove(m, Connect4Engine.Move(2))!!.match
        val winRes = Connect4Engine.playMove(m, Connect4Engine.Move(3))!!

        assertEquals(0, winRes.match.winnerIdx)
        assertTrue(winRes.match.winLine.size >= 4)
        assertTrue(winRes.match.winLine.all { it.row == Connect4Engine.ROWS - 1 })
    }

    @Test
    fun detectsVerticalWin() {
        var m = Connect4Engine.newMatch(Connect4Engine.Mode.CLASSIC)
        repeat(3) {
            m = Connect4Engine.playMove(m, Connect4Engine.Move(3))!!.match
            m = Connect4Engine.playMove(m, Connect4Engine.Move(4))!!.match
        }
        val winRes = Connect4Engine.playMove(m, Connect4Engine.Move(3))!!

        assertEquals(0, winRes.match.winnerIdx)
        assertEquals(4, winRes.match.winLine.size)
        assertTrue(winRes.match.winLine.all { it.col == 3 })
    }

    @Test
    fun detectsDiagonalUpRightAndDownRightWins() {
        // Diagonal up-right: (0,5) -> (3,2)
        val diagUpReady = boardFromRows(
            ".......",
            ".......",
            ".......",
            "..01...",
            ".011...",
            "0110...",
        )
        val resUp = Connect4Engine.playMove(
            Connect4Engine.Match(board = diagUpReady, turnIdx = 0),
            Connect4Engine.Move(3),
        )!!
        assertEquals(0, resUp.match.winnerIdx)
        assertEquals(4, resUp.match.winLine.size)
        assertTrue(resUp.match.winLine.contains(Connect4Engine.Pos(3, 2)))
        assertTrue(resUp.match.winLine.contains(Connect4Engine.Pos(0, 5)))

        // Diagonal down-right: (1,2) -> (4,5)
        val diagDownReady = boardFromRows(
            ".......",
            ".......",
            ".......",
            ".10....",
            ".100...",
            ".1100..",
        )
        val resDown = Connect4Engine.playMove(
            Connect4Engine.Match(board = diagDownReady, turnIdx = 0),
            Connect4Engine.Move(1),
        )!!
        assertEquals(0, resDown.match.winnerIdx)
        assertTrue(resDown.match.winLine.contains(Connect4Engine.Pos(1, 2)))
        assertTrue(resDown.match.winLine.contains(Connect4Engine.Pos(4, 5)))
    }

    @Test
    fun popOutShiftsColumnDownAndClearsTop() {
        val board = boardFromRows(
            ".......",
            ".......",
            ".......",
            "1......",
            "0......",
            "0......",
        )
        val m = Connect4Engine.Match(
            mode = Connect4Engine.Mode.POPOUT,
            board = board,
            turnIdx = 0,
        )
        assertTrue(Connect4Engine.canPop(m, 0))
        val res = Connect4Engine.playMove(m, Connect4Engine.Move(0, isPop = true))!!

        assertTrue(res.poppedDisc)
        assertEquals(0, res.match.cellAt(0, 5))
        assertEquals(1, res.match.cellAt(0, 4))
        assertEquals(Connect4Engine.EMPTY, res.match.cellAt(0, 3))
        assertEquals(1, res.match.turnIdx)
    }

    @Test
    fun popOutDoubleWinAwardsActivePlayer() {
        // After col 0 shifts down by 1: (0,4)->(0,5) completes P1 on row 5,
        // AND (0,3)->(0,4) completes P0 on row 4 simultaneously. Active player (P0) wins.
        val doubleWinBoard = boardFromRows(
            ".......",
            ".......",
            ".......",
            "0......",
            "1000...",
            "0111...",
        )
        val m = Connect4Engine.Match(
            mode = Connect4Engine.Mode.POPOUT,
            board = doubleWinBoard,
            turnIdx = 0,
        )
        val res = Connect4Engine.playMove(m, Connect4Engine.Move(0, isPop = true))!!

        assertTrue(res.isDoubleWin)
        assertEquals(0, res.match.winnerIdx)
        assertTrue(res.match.lastNote.contains("DOUBLE 4"))
    }

    @Test
    fun popOutGivingOnlyOpponentFourInARowAwardsOpponent() {
        val board = boardFromRows(
            ".......",
            ".......",
            ".......",
            ".......",
            "1......",
            "0111...",
        )
        val m = Connect4Engine.Match(
            mode = Connect4Engine.Mode.POPOUT,
            board = board,
            turnIdx = 0,
        )
        val res = Connect4Engine.playMove(m, Connect4Engine.Move(0, isPop = true))!!

        assertFalse(res.isDoubleWin)
        assertEquals(1, res.match.winnerIdx)
        assertEquals(4, res.match.winLine.size)
    }

    @Test
    fun detectsDrawOnFullClassicBoard() {
        // 41 filled cells, no 4-in-a-row; final drop in col 6 completes full board draw.
        val almostFull = boardFromRows(
            "010101.",
            "0101010",
            "0101010",
            "1010101",
            "1010101",
            "1010101",
        )
        val m = Connect4Engine.Match(
            mode = Connect4Engine.Mode.CLASSIC,
            board = almostFull,
            turnIdx = 1,
        )
        // Confirm no pre-existing win on board
        assertTrue(Connect4Engine.findWinLine(almostFull, 0).isEmpty())
        assertTrue(Connect4Engine.findWinLine(almostFull, 1).isEmpty())

        val res = Connect4Engine.playMove(m, Connect4Engine.Move(6))!!
        assertNull(res.match.winnerIdx)
        assertTrue(res.match.isDraw)
        assertTrue(Connect4Engine.legalMoves(res.match).isEmpty())
    }

    @Test
    fun rejectsIllegalMovesInBothModes() {
        val fullColBoard = boardFromRows(
            "0......",
            "1......",
            "0......",
            "1......",
            "0......",
            "1......",
        )
        val classic = Connect4Engine.Match(mode = Connect4Engine.Mode.CLASSIC, board = fullColBoard, turnIdx = 0)
        assertFalse(Connect4Engine.isLegalMove(classic, Connect4Engine.Move(-1)))
        assertFalse(Connect4Engine.isLegalMove(classic, Connect4Engine.Move(7)))
        assertFalse(Connect4Engine.isLegalMove(classic, Connect4Engine.Move(0))) // full column
        assertFalse(Connect4Engine.isLegalMove(classic, Connect4Engine.Move(0, isPop = true))) // pop disabled in classic

        val popout = Connect4Engine.Match(mode = Connect4Engine.Mode.POPOUT, board = fullColBoard, turnIdx = 0)
        assertFalse(Connect4Engine.canPop(popout, 0)) // opponent's disc on bottom
        assertFalse(Connect4Engine.canPop(popout, 1)) // empty column
        assertNull(Connect4Engine.playMove(popout, Connect4Engine.Move(0, isPop = true)))

        // Finished match rejects all moves
        val won = Connect4Engine.Match(winnerIdx = 0)
        assertNull(Connect4Engine.playMove(won, Connect4Engine.Move(3)))
    }

    @Test
    fun detectsBlockedImmediateThreat() {
        val board = boardFromRows(
            ".......",
            ".......",
            ".......",
            ".......",
            ".......",
            "111....",
        )
        val m = Connect4Engine.Match(mode = Connect4Engine.Mode.CLASSIC, board = board, turnIdx = 0)
        val res = Connect4Engine.playMove(m, Connect4Engine.Move(3))!!
        assertTrue(res.blockedThreat)
        assertNull(res.match.winnerIdx)
    }

    @Test
    fun botAlwaysPicksLegalMoveAndTakesWinningShot() {
        val board = boardFromRows(
            ".......",
            ".......",
            ".......",
            ".......",
            "11.....",
            "000....",
        )
        val m = Connect4Engine.Match(
            mode = Connect4Engine.Mode.CLASSIC,
            board = board,
            turnIdx = 0,
            vsBot = true,
        )
        val winPick = Connect4Engine.pickBotMove(m, depth = 3)
        assertNotNull(winPick)
        assertEquals(Connect4Engine.Move(3, isPop = false), winPick)

        // Blocks opponent's immediate win
        val blockBoard = boardFromRows(
            ".......",
            ".......",
            ".......",
            ".......",
            "00.....",
            "111....",
        )
        val mBlock = Connect4Engine.Match(mode = Connect4Engine.Mode.CLASSIC, board = blockBoard, turnIdx = 0)
        val blockPick = Connect4Engine.pickBotMove(mBlock, depth = 3)
        assertEquals(Connect4Engine.Move(3, isPop = false), blockPick)

        // Pop-out bot always returns a legal move
        val popMatch = Connect4Engine.newMatch(Connect4Engine.Mode.POPOUT, vsBot = true)
        val popPick = Connect4Engine.pickBotMove(popMatch, depth = 2)
        assertNotNull(popPick)
        assertTrue(Connect4Engine.isLegalMove(popMatch, popPick!!))
    }

    @Test
    fun boardEncodeDecodeRoundTripsAndHandlesMalformedInput() {
        var m = Connect4Engine.newMatch(Connect4Engine.Mode.POPOUT)
        m = Connect4Engine.playMove(m, Connect4Engine.Move(3))!!.match
        m = Connect4Engine.playMove(m, Connect4Engine.Move(2))!!.match
        m = Connect4Engine.playMove(m, Connect4Engine.Move(3))!!.match

        val encoded = Connect4Engine.encodeBoard(m.board)
        assertEquals(Connect4Engine.CELL_COUNT, encoded.length)
        assertEquals(m.board, Connect4Engine.decodeBoard(encoded))

        // Invalid length falls back to empty board
        assertEquals(Connect4Engine.emptyBoard(), Connect4Engine.decodeBoard("bad"))
    }
}
