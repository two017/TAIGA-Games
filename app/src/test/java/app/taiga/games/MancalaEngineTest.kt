package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MancalaEngineTest {

    @Test
    fun initialBoardHasFourSeedsPerPitAndFortyEightTotal() {
        val m = MancalaEngine.newMatch(listOf("ARYR", "ARYK"))
        assertEquals(MancalaEngine.BOARD_SIZE, m.pits.size)
        assertEquals(MancalaEngine.TOTAL_SEEDS, m.totalSeeds())
        assertEquals(0, m.storeOf(0))
        assertEquals(0, m.storeOf(1))
        for (i in MancalaEngine.SIDE_0) assertEquals(4, m.pits[i])
        for (i in MancalaEngine.SIDE_1) assertEquals(4, m.pits[i])
        assertEquals(0, m.turnIdx)
        assertFalse(m.gameOver)
    }

    @Test
    fun oppositePitIsSymmetricAndRejectsStores() {
        for (i in MancalaEngine.SIDE_0) {
            val opp = MancalaEngine.oppositePit(i)
            assertTrue(opp in MancalaEngine.SIDE_1)
            assertEquals(i, MancalaEngine.oppositePit(opp))
        }
        assertEquals(12, MancalaEngine.oppositePit(0))
        assertEquals(7, MancalaEngine.oppositePit(5))
        assertEquals(-1, MancalaEngine.oppositePit(MancalaEngine.STORE_0))
        assertEquals(-1, MancalaEngine.oppositePit(MancalaEngine.STORE_1))
        assertEquals(-1, MancalaEngine.oppositePit(-1))
        assertEquals(-1, MancalaEngine.oppositePit(14))
    }

    @Test
    fun extraTurnWhenLastSeedLandsInOwnStore() {
        // Player 0 pit 2 has 4 seeds -> lands in 3, 4, 5, 6 (STORE_0) -> extra turn!
        val m0 = MancalaEngine.newMatch(listOf("ARYR", "ARYK"))
        val res0 = MancalaEngine.simulateMove(m0, 2)!!
        assertEquals(MancalaEngine.STORE_0, res0.lastIdx)
        assertTrue(res0.extraTurn)
        assertFalse(res0.gameOver)
        assertEquals(0, res0.capturedCount)
        assertTrue(res0.steps.last().landedInOwnStore)
        val after0 = MancalaEngine.applyResult(m0, res0)
        assertEquals(0, after0.turnIdx)
        assertEquals(1, after0.storeOf(0))
        assertEquals(MancalaEngine.TOTAL_SEEDS, after0.totalSeeds())

        // Player 1 pit 9 has 4 seeds -> lands in 10, 11, 12, 13 (STORE_1) -> extra turn!
        val m1 = m0.copy(turnIdx = 1)
        val res1 = MancalaEngine.simulateMove(m1, 9)!!
        assertEquals(MancalaEngine.STORE_1, res1.lastIdx)
        assertTrue(res1.extraTurn)
        val after1 = MancalaEngine.applyResult(m1, res1)
        assertEquals(1, after1.turnIdx)
        assertEquals(1, after1.storeOf(1))
        assertEquals(MancalaEngine.TOTAL_SEEDS, after1.totalSeeds())
    }

    @Test
    fun captureOppositePitWhenLandingInEmptyOwnPit() {
        // Set up P0 with 1 seed in pit 1, 0 in pit 2, and P1 with 6 seeds in opposite pit 10
        val pits = List(14) { 0 }.toMutableList()
        pits[1] = 1
        pits[10] = 6 // opposite of pit 2 (12 - 2 = 10)
        pits[0] = 3
        pits[8] = 5
        pits[MancalaEngine.STORE_0] = 16
        pits[MancalaEngine.STORE_1] = 17
        assertEquals(MancalaEngine.TOTAL_SEEDS, pits.sum())

        val m = MancalaEngine.Match(players = listOf("ARYR", "ARYK"), pits = pits, turnIdx = 0)
        val res = MancalaEngine.simulateMove(m, 1)!!
        assertEquals(2, res.lastIdx)
        assertEquals(10, res.capturedPit)
        assertEquals(7, res.capturedCount) // 6 opposite + 1 landed
        assertFalse(res.extraTurn)
        assertTrue(res.steps.any { it.isCapture && it.capturedFrom == 10 })

        val after = MancalaEngine.applyResult(m, res)
        assertEquals(0, after.pits[2])
        assertEquals(0, after.pits[10])
        assertEquals(23, after.storeOf(0)) // 16 + 7
        assertEquals(1, after.turnIdx)
        assertEquals(MancalaEngine.TOTAL_SEEDS, after.totalSeeds())
    }

    @Test
    fun noCaptureWhenOppositePitIsEmptyOrLandingOnOpponentSide() {
        // Case 1: Empty opposite pit -> NO capture
        val pits1 = List(14) { 0 }.toMutableList()
        pits1[0] = 1
        pits1[11] = 0 // opposite of 1 is empty
        pits1[4] = 2
        pits1[9] = 5
        pits1[MancalaEngine.STORE_0] = 20
        pits1[MancalaEngine.STORE_1] = 20
        val m1 = MancalaEngine.Match(pits = pits1, turnIdx = 0)
        val res1 = MancalaEngine.simulateMove(m1, 0)!!
        assertEquals(0, res1.capturedCount)
        assertEquals(1, res1.finalPits[1])
        assertEquals(MancalaEngine.TOTAL_SEEDS, res1.finalPits.sum())

        // Case 2: Landing in empty pit on opponent's side -> NO capture
        val pits2 = List(14) { 0 }.toMutableList()
        pits2[5] = 2 // lands in STORE_0 (6), then opponent pit 7 (empty!)
        pits2[7] = 0
        pits2[8] = 6
        pits2[0] = 4
        pits2[MancalaEngine.STORE_0] = 18
        pits2[MancalaEngine.STORE_1] = 18
        val m2 = MancalaEngine.Match(pits = pits2, turnIdx = 0)
        val res2 = MancalaEngine.simulateMove(m2, 5)!!
        assertEquals(7, res2.lastIdx)
        assertEquals(0, res2.capturedCount)
        assertEquals(1, res2.finalPits[7])
        assertEquals(MancalaEngine.TOTAL_SEEDS, res2.finalPits.sum())
    }

    @Test
    fun sowingSkipsOpponentStoreOnWrapAround() {
        // P0 pit 5 has 9 seeds: drops into 6(own), 7, 8, 9, 10, 11, 12, SKIP 13, 0, 1!
        // Pre-seed pit 1 so landing there does not trigger an unintended opposite capture from pit 11.
        val pits = List(14) { 0 }.toMutableList()
        pits[1] = 1
        pits[5] = 9
        pits[8] = 2
        pits[MancalaEngine.STORE_0] = 17
        pits[MancalaEngine.STORE_1] = 19
        assertEquals(MancalaEngine.TOTAL_SEEDS, pits.sum())

        val m0 = MancalaEngine.Match(pits = pits, turnIdx = 0)
        val res0 = MancalaEngine.simulateMove(m0, 5)!!
        assertEquals(9, res0.steps.count { !it.isCapture })
        assertTrue(res0.steps.none { it.index == MancalaEngine.STORE_1 })
        assertEquals(0, res0.capturedCount)
        assertEquals(19, res0.finalPits[MancalaEngine.STORE_1]) // untouched
        assertEquals(18, res0.finalPits[MancalaEngine.STORE_0]) // gained 1
        assertEquals(1, res0.finalPits[0])
        assertEquals(2, res0.finalPits[1])
        assertEquals(MancalaEngine.TOTAL_SEEDS, res0.finalPits.sum())

        // P1 pit 12 has 9 seeds: drops into 13(own), 0, 1, 2, 3, 4, 5, SKIP 6, 7, 8!
        // Pre-seed pit 8 so landing there does not trigger an unintended opposite capture from pit 4.
        val pits1 = List(14) { 0 }.toMutableList()
        pits1[2] = 2
        pits1[8] = 1
        pits1[12] = 9
        pits1[MancalaEngine.STORE_0] = 18
        pits1[MancalaEngine.STORE_1] = 18
        assertEquals(MancalaEngine.TOTAL_SEEDS, pits1.sum())

        val m1 = MancalaEngine.Match(pits = pits1, turnIdx = 1)
        val res1 = MancalaEngine.simulateMove(m1, 12)!!
        assertEquals(9, res1.steps.count { !it.isCapture })
        assertTrue(res1.steps.none { it.index == MancalaEngine.STORE_0 })
        assertEquals(0, res1.capturedCount)
        assertEquals(18, res1.finalPits[MancalaEngine.STORE_0]) // untouched
        assertEquals(19, res1.finalPits[MancalaEngine.STORE_1]) // gained 1
        assertEquals(1, res1.finalPits[7])
        assertEquals(2, res1.finalPits[8])
        assertEquals(MancalaEngine.TOTAL_SEEDS, res1.finalPits.sum())
    }

    @Test
    fun endOfGameSweepsRemainingSeedsAndDetectsWinner() {
        // P0 has only 1 seed in pit 5 -> lands in STORE_0 -> P0 side empties -> sweep P1 side!
        val pits = List(14) { 0 }.toMutableList()
        pits[5] = 1
        pits[MancalaEngine.STORE_0] = 26
        pits[7] = 3
        pits[10] = 4
        pits[MancalaEngine.STORE_1] = 14
        assertEquals(MancalaEngine.TOTAL_SEEDS, pits.sum())

        val m = MancalaEngine.Match(players = listOf("ARYR", "ARYK"), pits = pits, turnIdx = 0)
        val res = MancalaEngine.simulateMove(m, 5)!!
        assertTrue(res.swept)
        assertTrue(res.gameOver)
        assertFalse(res.extraTurn) // game over overrides extra turn
        assertEquals(0, res.winnerIdx) // 27 vs 21
        assertFalse(res.isDraw)
        assertEquals(27, res.finalPits[MancalaEngine.STORE_0])
        assertEquals(21, res.finalPits[MancalaEngine.STORE_1])
        assertEquals(0, MancalaEngine.SIDE_0.sumOf { res.finalPits[it] })
        assertEquals(0, MancalaEngine.SIDE_1.sumOf { res.finalPits[it] })
        assertEquals(MancalaEngine.TOTAL_SEEDS, res.finalPits.sum())
    }

    @Test
    fun exactDrawDetectedAfterSweep() {
        val pits = List(14) { 0 }.toMutableList()
        pits[5] = 1
        pits[MancalaEngine.STORE_0] = 23
        pits[9] = 4
        pits[MancalaEngine.STORE_1] = 20
        assertEquals(MancalaEngine.TOTAL_SEEDS, pits.sum())

        val m = MancalaEngine.Match(pits = pits, turnIdx = 0)
        val after = MancalaEngine.playMove(m, 5)!!
        assertTrue(after.gameOver)
        assertTrue(after.isDraw)
        assertNull(after.winnerIdx)
        assertEquals(24, after.storeOf(0))
        assertEquals(24, after.storeOf(1))
        assertEquals(MancalaEngine.TOTAL_SEEDS, after.totalSeeds())
    }

    @Test
    fun playerOneVictoryDetectedAfterSweep() {
        val pits = List(14) { 0 }.toMutableList()
        pits[12] = 1
        pits[MancalaEngine.STORE_1] = 29
        pits[2] = 5
        pits[MancalaEngine.STORE_0] = 13
        assertEquals(MancalaEngine.TOTAL_SEEDS, pits.sum())

        val m = MancalaEngine.Match(pits = pits, turnIdx = 1)
        val after = MancalaEngine.playMove(m, 12)!!
        assertTrue(after.gameOver)
        assertFalse(after.isDraw)
        assertEquals(1, after.winnerIdx)
        assertEquals(18, after.storeOf(0))
        assertEquals(30, after.storeOf(1))
        assertEquals(MancalaEngine.TOTAL_SEEDS, after.totalSeeds())
    }

    @Test
    fun encodeDecodeRoundTripsAndHandlesMalformedInput() {
        val pits = listOf(0, 3, 5, 2, 1, 0, 12, 4, 0, 2, 6, 3, 1, 9)
        assertEquals(MancalaEngine.TOTAL_SEEDS, pits.sum())
        val raw = MancalaEngine.encodePits(pits)
        assertEquals(pits, MancalaEngine.decodePits(raw))
        assertEquals(MancalaEngine.initialPits(), MancalaEngine.decodePits(""))
        assertEquals(MancalaEngine.initialPits(), MancalaEngine.decodePits("1,2,3"))
        assertEquals(MancalaEngine.initialPits(), MancalaEngine.decodePits("a,b,c,d,e,f,g,h,i,j,k,l,m,n"))
        assertEquals(
            MancalaEngine.initialPits(),
            MancalaEngine.decodePits("-1,4,4,4,4,4,0,4,4,4,4,4,4,0"),
        )
    }

    @Test
    fun rejectsIllegalMoves() {
        val m = MancalaEngine.newMatch(listOf("ARYR", "ARYK"))
        assertFalse(MancalaEngine.isLegalMove(m, -1))
        assertFalse(MancalaEngine.isLegalMove(m, 6)) // own store
        assertFalse(MancalaEngine.isLegalMove(m, 7)) // opponent pit
        assertFalse(MancalaEngine.isLegalMove(m, 13)) // opponent store
        assertNull(MancalaEngine.simulateMove(m, 7))
        assertNull(MancalaEngine.simulateMove(m, 6))

        // Empty pit rejection
        val after = MancalaEngine.playMove(m, 2)!! // extra turn, pit 2 is now 0
        assertFalse(MancalaEngine.isLegalMove(after, 2))
        assertNull(MancalaEngine.simulateMove(after, 2))
    }

    @Test
    fun botAlwaysPicksLegalMoveAndConservesSeedsAcrossFullGames() {
        for (opening in 0..5) {
            var m = MancalaEngine.newMatch(listOf("ARYR", "BOT"), vsBot = true)
            m = MancalaEngine.playMove(m, opening)!!
            var safety = 0
            while (!m.gameOver && safety < 400) {
                safety++
                val pick = MancalaEngine.pickBotMove(m)
                assertNotNull(pick)
                assertTrue(MancalaEngine.isLegalMove(m, pick!!))
                val res = MancalaEngine.simulateMove(m, pick)!!
                // Every single intermediate sowing step preserves 48 seeds except mid-step?
                // Hand holds un-dropped seeds, so step.pitsAfter.sum() <= 48 and finalPits.sum() == 48.
                assertEquals(MancalaEngine.TOTAL_SEEDS, res.finalPits.sum())
                m = MancalaEngine.applyResult(m, res)
                assertEquals(MancalaEngine.TOTAL_SEEDS, m.totalSeeds())
            }
            assertTrue("Game did not terminate for opening $opening", m.gameOver)
            assertEquals(MancalaEngine.TOTAL_SEEDS, m.storeOf(0) + m.storeOf(1))
            assertNull(MancalaEngine.pickBotMove(m))
        }
    }

    @Test
    fun botPrefersExtraTurnOrBigCapture() {
        // Opening turn for P0: pit 2 gives an immediate extra turn!
        val m = MancalaEngine.newMatch(listOf("BOT", "ARYK"), vsBot = true)
        assertEquals(2, MancalaEngine.pickBotMove(m))

        // Bot on P1 sees a massive 8-seed capture from pit 8 -> pit 9 (opposite pit 3 has 7 seeds)
        val pits = List(14) { 0 }.toMutableList()
        pits[7] = 1
        pits[8] = 1 // lands in empty pit 9 -> captures 7 from pit 3 + 1 = 8!
        pits[3] = 7
        pits[10] = 2 // lands in 12, no competing extra turn
        pits[2] = 4
        pits[MancalaEngine.STORE_0] = 17
        pits[MancalaEngine.STORE_1] = 16
        assertEquals(MancalaEngine.TOTAL_SEEDS, pits.sum())
        val capMatch = MancalaEngine.Match(pits = pits, turnIdx = 1, vsBot = true)
        assertEquals(8, MancalaEngine.pickBotMove(capMatch))

        // When pit 10 also grants an extra turn that chains into pit 8's 8-seed capture, bot chains it!
        val chainPits = pits.toMutableList()
        chainPits[10] = 3
        chainPits[MancalaEngine.STORE_0] = 16
        assertEquals(MancalaEngine.TOTAL_SEEDS, chainPits.sum())
        val chainMatch = MancalaEngine.Match(pits = chainPits, turnIdx = 1, vsBot = true)
        assertEquals(10, MancalaEngine.pickBotMove(chainMatch))
    }
}
