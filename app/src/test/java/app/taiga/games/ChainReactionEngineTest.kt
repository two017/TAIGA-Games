package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChainReactionEngineTest {

    @Test
    fun criticalMassMatchesGeometry() {
        val s = ChainReactionEngine.BoardSize.CLASSIC
        assertEquals(2, ChainReactionEngine.criticalMass(s, 0, 0))
        assertEquals(2, ChainReactionEngine.criticalMass(s, s.cols - 1, s.rows - 1))
        assertEquals(3, ChainReactionEngine.criticalMass(s, 2, 0))
        assertEquals(3, ChainReactionEngine.criticalMass(s, 0, 4))
        assertEquals(4, ChainReactionEngine.criticalMass(s, 2, 4))
    }

    @Test
    fun cornerExplodesIntoTwoNeighborsAndClearsOrigin() {
        val m0 = ChainReactionEngine.newMatch(ChainReactionEngine.BoardSize.CLASSIC, listOf("ARYR", "ARYK"))
        val r1 = ChainReactionEngine.simulateMove(m0, 0, 0)!!
        assertTrue(r1.waves.isEmpty())
        val m1 = ChainReactionEngine.applyResult(m0, r1)
        assertEquals(1, m1.turnIdx)

        // Opponent taps elsewhere, then player 0 taps (0,0) again -> explodes!
        val m2 = ChainReactionEngine.applyResult(m1, ChainReactionEngine.simulateMove(m1, 5, 8)!!)
        val rBurst = ChainReactionEngine.simulateMove(m2, 0, 0)!!
        assertEquals(1, rBurst.waves.size)
        val after = ChainReactionEngine.applyResult(m2, rBurst)
        assertEquals(0, after.cellAt(0, 0).count)
        assertEquals(-1, after.cellAt(0, 0).owner)
        assertEquals(1, after.cellAt(1, 0).count)
        assertEquals(0, after.cellAt(1, 0).owner)
        assertEquals(1, after.cellAt(0, 1).count)
        assertEquals(0, after.cellAt(0, 1).owner)
    }

    @Test
    fun cannotPlaceOrbOnOpponentCell() {
        val m0 = ChainReactionEngine.newMatch(ChainReactionEngine.BoardSize.BLITZ, listOf("ARYR", "ARYK"))
        val m1 = ChainReactionEngine.applyResult(m0, ChainReactionEngine.simulateMove(m0, 1, 1)!!)
        assertFalse(ChainReactionEngine.isLegalMove(m1, 1, 1))
        assertNull(ChainReactionEngine.simulateMove(m1, 1, 1))
        assertTrue(ChainReactionEngine.isLegalMove(m1, 2, 2))
    }

    @Test
    fun cascadeCapturesOpponentAndEndsGameImmediately() {
        val s = ChainReactionEngine.BoardSize.BLITZ
        val grid = ChainReactionEngine.emptyGrid(s).toMutableList()
        // Player 0 ready to detonate corner (0,0); Player 1 holds neighbor (1,0)
        grid[0] = ChainReactionEngine.Cell(count = 1, owner = 0)
        grid[1] = ChainReactionEngine.Cell(count = 1, owner = 1)
        val m = ChainReactionEngine.Match(size = s, players = listOf("ARYR", "ARYK"), grid = grid, turnIdx = 0, moveCount = 2)
        val res = ChainReactionEngine.simulateMove(m, 0, 0)!!
        assertEquals(0, res.winnerIdx)
        assertTrue(res.eliminatedNow.contains(1))
        val done = ChainReactionEngine.applyResult(m, res)
        assertEquals(0, done.winnerIdx)
        assertEquals(1, ChainReactionEngine.countAlive(done))
    }

    @Test
    fun eliminatedPlayerTurnIsSkippedInThreePlayerGame() {
        val s = ChainReactionEngine.BoardSize.BLITZ
        val grid = ChainReactionEngine.emptyGrid(s).toMutableList()
        grid[0] = ChainReactionEngine.Cell(count = 1, owner = 0)
        grid[s.cols * s.rows - 1] = ChainReactionEngine.Cell(count = 1, owner = 2)
        val m = ChainReactionEngine.Match(
            size = s,
            players = listOf("ARYR", "ARYK", "NIKK"),
            grid = grid,
            turnIdx = 0,
            moveCount = 3,
            eliminated = setOf(1),
        )
        val next = ChainReactionEngine.applyResult(m, ChainReactionEngine.simulateMove(m, 1, 1)!!)
        assertEquals(2, next.turnIdx)
    }

    @Test
    fun gridEncodeDecodeRoundTripsCleanly() {
        val m = ChainReactionEngine.newMatch(ChainReactionEngine.BoardSize.BLITZ, listOf("ARYR", "ARYK"))
        val m1 = ChainReactionEngine.applyResult(m, ChainReactionEngine.simulateMove(m, 0, 0)!!)
        val encoded = ChainReactionEngine.encodeGrid(m1.grid)
        val decoded = ChainReactionEngine.decodeGrid(encoded, ChainReactionEngine.BoardSize.BLITZ)
        assertEquals(m1.grid, decoded)
    }

    @Test
    fun botPicksLegalMove() {
        val m = ChainReactionEngine.newMatch(ChainReactionEngine.BoardSize.CLASSIC, listOf("ARYR", "ARYK"), vsBot = true)
        val move = ChainReactionEngine.pickBotMove(m)
        assertNotNull(move)
        assertTrue(ChainReactionEngine.isLegalMove(m, move!!.first, move.second))
    }
}
