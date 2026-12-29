package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UltimateTttEngineTest {

    @Test
    fun firstMoveHasFreeChoiceAndRoutesOpponentToMatchingSubBoard() {
        val m0 = UltimateTttEngine.newMatch(listOf("ARYR", "ARYK"))
        assertEquals(UltimateTttEngine.FREE_BOARD, m0.activeBoard)
        assertEquals(81, UltimateTttEngine.legalMoves(m0).size)

        val r1 = UltimateTttEngine.playMove(m0, boardIdx = 4, cellIdx = 7)!!
        assertEquals(7, r1.nextActiveBoard)
        assertEquals(7, r1.match.activeBoard)
        assertEquals(UltimateTttEngine.O, r1.match.turn)
        assertTrue(UltimateTttEngine.isLegalMove(r1.match, 7, 0))
        assertFalse(UltimateTttEngine.isLegalMove(r1.match, 4, 0))
    }

    @Test
    fun illegalMovesAreRejected() {
        val m0 = UltimateTttEngine.newMatch(listOf("ARYR", "ARYK"))
        assertNull(UltimateTttEngine.playMove(m0, -1, 0))
        assertNull(UltimateTttEngine.playMove(m0, 0, 9))

        val m1 = UltimateTttEngine.playMove(m0, 0, 4)!!.match
        // Wrong sub-board (forced to board 4)
        assertFalse(UltimateTttEngine.isLegalMove(m1, 0, 1))
        assertNull(UltimateTttEngine.playMove(m1, 0, 1))

        // Occupied cell rejection once routed back to board 0
        val m2 = UltimateTttEngine.playMove(m1, 4, 0)!!.match
        assertEquals(0, m2.activeBoard)
        assertFalse(UltimateTttEngine.isLegalMove(m2, 0, 4))
        assertNull(UltimateTttEngine.playMove(m2, 0, 4))
    }

    @Test
    fun subBoardWinAndFreeChoiceWhenRoutedToFinishedBoard() {
        val cells = UltimateTttEngine.emptyCells().toMutableList()
        // X holds two cells on board 2 (0,1); playing cell 2 wins board 2 and sends O to board 2!
        cells[2 * 9 + 0] = UltimateTttEngine.X
        cells[2 * 9 + 1] = UltimateTttEngine.X
        val m = UltimateTttEngine.Match(
            cells = cells,
            subStatus = UltimateTttEngine.emptySubStatus(),
            players = listOf("ARYR", "ARYK"),
            turn = UltimateTttEngine.X,
            activeBoard = 2,
        )

        val res = UltimateTttEngine.playMove(m, boardIdx = 2, cellIdx = 2)!!
        assertEquals(2, res.claimedBoard)
        assertEquals(UltimateTttEngine.X, res.match.subStatus[2])
        // Because board 2 is now won, O must get free choice instead of being sent into board 2.
        assertEquals(UltimateTttEngine.FREE_BOARD, res.nextActiveBoard)
        assertEquals(UltimateTttEngine.FREE_BOARD, res.match.activeBoard)
        assertFalse(UltimateTttEngine.isLegalMove(res.match, 2, 5))
        assertTrue(UltimateTttEngine.isLegalMove(res.match, 0, 0))
        assertTrue(UltimateTttEngine.isLegalMove(res.match, 8, 8))
    }

    @Test
    fun subBoardDrawGrantsFreeChoiceWhenTargeted() {
        val cells = UltimateTttEngine.emptyCells().toMutableList()
        // Fill board 1 except cell 8 so placing X yields a draw (no 3-in-a-row):
        // X O X
        // X O O
        // O X .
        val b = 1 * 9
        cells[b + 0] = UltimateTttEngine.X
        cells[b + 1] = UltimateTttEngine.O
        cells[b + 2] = UltimateTttEngine.X
        cells[b + 3] = UltimateTttEngine.X
        cells[b + 4] = UltimateTttEngine.O
        cells[b + 5] = UltimateTttEngine.O
        cells[b + 6] = UltimateTttEngine.O
        cells[b + 7] = UltimateTttEngine.X
        val m = UltimateTttEngine.Match(
            cells = cells,
            subStatus = UltimateTttEngine.emptySubStatus(),
            players = listOf("ARYR", "ARYK"),
            turn = UltimateTttEngine.X,
            activeBoard = 1,
        )

        val res = UltimateTttEngine.playMove(m, boardIdx = 1, cellIdx = 8)!!
        assertTrue(res.drewSubBoard)
        assertEquals(-1, res.claimedBoard)
        assertEquals(UltimateTttEngine.DRAW, res.match.subStatus[1])
        // Cell 8 routes O to open board 8 (9 legal moves)
        assertEquals(8, res.nextActiveBoard)
        assertEquals(9, UltimateTttEngine.legalMoves(res.match).size)
        // Playing cell 1 in board 8 routes X to drawn board 1 -> FREE_BOARD (71 legal moves)
        val m2 = UltimateTttEngine.playMove(res.match, boardIdx = 8, cellIdx = 1)!!
        assertEquals(UltimateTttEngine.FREE_BOARD, m2.nextActiveBoard)
        assertEquals(71, UltimateTttEngine.legalMoves(m2.match).size)
    }

    @Test
    fun macroBoardWinEndsMatchAndRejectsFurtherMoves() {
        val cells = UltimateTttEngine.emptyCells().toMutableList()
        val sub = UltimateTttEngine.emptySubStatus().toMutableList()
        sub[0] = UltimateTttEngine.X
        sub[4] = UltimateTttEngine.X
        // Board 8 ready for X to finish diagonal 0-4-8
        cells[8 * 9 + 0] = UltimateTttEngine.X
        cells[8 * 9 + 4] = UltimateTttEngine.X
        val m = UltimateTttEngine.Match(
            cells = cells,
            subStatus = sub,
            players = listOf("ARYR", "ARYK"),
            turn = UltimateTttEngine.X,
            activeBoard = 8,
        )

        val res = UltimateTttEngine.playMove(m, boardIdx = 8, cellIdx = 8)!!
        assertTrue(res.wonMatch)
        assertEquals(UltimateTttEngine.X, res.match.winner)
        assertEquals("ARYR", res.match.winnerName)
        assertTrue(UltimateTttEngine.legalMoves(res.match).isEmpty())
        assertNull(UltimateTttEngine.playMove(res.match, 1, 0))
    }

    @Test
    fun macroBoardDrawDetectedWhenAllSubBoardsResolvedWithoutWinner() {
        val cells = UltimateTttEngine.emptyCells().toMutableList()
        // X O X
        // X O O
        // O X .
        val sub = listOf(
            UltimateTttEngine.X, UltimateTttEngine.O, UltimateTttEngine.X,
            UltimateTttEngine.X, UltimateTttEngine.O, UltimateTttEngine.O,
            UltimateTttEngine.O, UltimateTttEngine.X, UltimateTttEngine.OPEN,
        )
        // Finish board 8 in a draw when X plays cell 8
        val b = 8 * 9
        cells[b + 0] = UltimateTttEngine.X
        cells[b + 1] = UltimateTttEngine.O
        cells[b + 2] = UltimateTttEngine.X
        cells[b + 3] = UltimateTttEngine.X
        cells[b + 4] = UltimateTttEngine.O
        cells[b + 5] = UltimateTttEngine.O
        cells[b + 6] = UltimateTttEngine.O
        cells[b + 7] = UltimateTttEngine.X
        val m = UltimateTttEngine.Match(
            cells = cells,
            subStatus = sub,
            players = listOf("ARYR", "ARYK"),
            turn = UltimateTttEngine.X,
            activeBoard = 8,
        )

        val res = UltimateTttEngine.playMove(m, boardIdx = 8, cellIdx = 8)!!
        assertTrue(res.drewMatch)
        assertFalse(res.wonMatch)
        assertEquals(UltimateTttEngine.DRAW, res.match.winner)
        assertTrue(UltimateTttEngine.legalMoves(res.match).isEmpty())
    }

    @Test
    fun encodeAndDecodeRoundTripCleanly() {
        var m = UltimateTttEngine.newMatch(listOf("ARYR", "ARYK"))
        m = UltimateTttEngine.playMove(m, 4, 0)!!.match
        m = UltimateTttEngine.playMove(m, 0, 8)!!.match
        m = UltimateTttEngine.playMove(m, 8, 4)!!.match

        val encCells = UltimateTttEngine.encodeCells(m.cells)
        val encSub = UltimateTttEngine.encodeSubStatus(
            listOf(1, 2, 3, 0, 0, 1, 2, 0, 3),
        )
        assertEquals(81, encCells.length)
        assertEquals(9, encSub.length)
        assertEquals(m.cells, UltimateTttEngine.decodeCells(encCells))
        assertEquals(
            listOf(1, 2, 3, 0, 0, 1, 2, 0, 3),
            UltimateTttEngine.decodeSubStatus(encSub),
        )
    }

    @Test
    fun botAlwaysPicksLegalMoveAndTakesWinningMacroMove() {
        var m = UltimateTttEngine.newMatch(listOf("ARYR", "BOT"), vsBot = true)
        repeat(10) {
            val pick = UltimateTttEngine.pickBotMove(m)
            assertNotNull(pick)
            assertTrue(UltimateTttEngine.isLegalMove(m, pick!!.first, pick.second))
            m = UltimateTttEngine.playMove(m, pick.first, pick.second)!!.match
            if (m.winner != UltimateTttEngine.OPEN) return@repeat
        }

        // Verify bot immediately takes a winning macro move when available
        val cells = UltimateTttEngine.emptyCells().toMutableList()
        val sub = UltimateTttEngine.emptySubStatus().toMutableList()
        sub[0] = UltimateTttEngine.O
        sub[1] = UltimateTttEngine.O
        cells[2 * 9 + 0] = UltimateTttEngine.O
        cells[2 * 9 + 3] = UltimateTttEngine.O
        val winSetup = UltimateTttEngine.Match(
            cells = cells,
            subStatus = sub,
            players = listOf("ARYR", "BOT"),
            turn = UltimateTttEngine.O,
            activeBoard = 2,
            vsBot = true,
        )
        assertEquals(2 to 6, UltimateTttEngine.pickBotMove(winSetup))
    }

    @Test
    fun winningLineIdentifiesHorizontalVerticalAndDiagonal() {
        assertEquals(listOf(3, 4, 5), UltimateTttEngine.winningLine(listOf(0, 0, 0, 1, 1, 1, 2, 0, 2), UltimateTttEngine.X))
        assertEquals(listOf(2, 4, 6), UltimateTttEngine.winningLine(listOf(1, 0, 2, 0, 2, 1, 2, 0, 0), UltimateTttEngine.O))
        assertNull(UltimateTttEngine.winningLine(listOf(1, 2, 1, 2, 1, 2, 2, 1, 2), UltimateTttEngine.X))
    }
}
