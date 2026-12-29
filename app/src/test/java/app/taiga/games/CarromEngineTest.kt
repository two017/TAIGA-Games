package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot

class CarromEngineTest {

    @Test
    fun initialRackHas19CoinsPlusStrikerWithNoOverlap() {
        val discs = CarromEngine.initialDiscs()
        assertEquals(20, discs.size)
        assertEquals(1, discs.count { it.color == CarromEngine.DiscColor.QUEEN })
        assertEquals(9, discs.count { it.color == CarromEngine.DiscColor.WHITE })
        assertEquals(9, discs.count { it.color == CarromEngine.DiscColor.BLACK })
        assertEquals(1, discs.count { it.color == CarromEngine.DiscColor.STRIKER })

        for (i in discs.indices) {
            for (j in i + 1 until discs.size) {
                val a = discs[i]; val b = discs[j]
                val minGap = CarromEngine.radiusOf(a.color) + CarromEngine.radiusOf(b.color)
                val dist = hypot(a.x - b.x, a.y - b.y)
                assertTrue("Discs ${a.id} & ${b.id} overlap: $dist < $minGap", dist >= minGap * 0.99f)
            }
        }
    }

    @Test
    fun strikerBaselineValidationBlocksOverlappingCoin() {
        val discs = listOf(
            CarromEngine.Disc(1, CarromEngine.DiscColor.WHITE, 0f, -CarromEngine.BASELINE_OFF),
            CarromEngine.Disc(99, CarromEngine.DiscColor.STRIKER, 0f, -CarromEngine.BASELINE_OFF),
        )
        assertFalse(CarromEngine.isStrikerValid(discs, 0, 0f, CarromEngine.Mode.TWO_PLAYER))
        assertTrue(CarromEngine.isStrikerValid(discs, 0, 0.12f, CarromEngine.Mode.TWO_PLAYER))
        val safe = CarromEngine.nearestValidStrikerPos(discs, 0, 0f, CarromEngine.Mode.TWO_PLAYER)
        assertTrue(CarromEngine.isStrikerValid(discs, 0, safe, CarromEngine.Mode.TWO_PLAYER))
    }

    @Test
    fun straightBreakTransfersMomentumAndIsDeterministic() {
        val discs = CarromEngine.initialDiscs()
        val shot = CarromEngine.ShotInput(0, 0f, (PI * 0.5).toFloat(), 0.9f)
        val r1 = CarromEngine.simulateShot(discs, shot, CarromEngine.Mode.TWO_PLAYER)
        val r2 = CarromEngine.simulateShot(discs, shot, CarromEngine.Mode.TWO_PLAYER)
        assertTrue("Break shot must strike coins", r1.hitCount > 0)
        assertEquals(r1.finalDiscs.size, r2.finalDiscs.size)
        for (i in r1.finalDiscs.indices) {
            assertEquals(r1.finalDiscs[i].x, r2.finalDiscs[i].x, 1e-6f)
            assertEquals(r1.finalDiscs[i].y, r2.finalDiscs[i].y, 1e-6f)
            assertEquals(r1.finalDiscs[i].pocketed, r2.finalDiscs[i].pocketed)
        }
        // Every active non-pocketed disc must remain inside the playing surface
        r1.finalDiscs.filter { !it.pocketed }.forEach { d ->
            assertTrue("Disc ${d.id} escaped X: ${d.x}", abs(d.x) <= CarromEngine.HALF + 0.01f)
            assertTrue("Disc ${d.id} escaped Y: ${d.y}", abs(d.y) <= CarromEngine.HALF + 0.01f)
        }
    }

    @Test
    fun queenCoverAndReturnRulesWorkAccurately() {
        val base = CarromEngine.newMatch(CarromEngine.Mode.TWO_PLAYER, listOf("ARYR", "ARYK"))
        val queenId = base.discs.first { it.color == CarromEngine.DiscColor.QUEEN }.id
        val whiteId = base.discs.first { it.color == CarromEngine.DiscColor.WHITE }.id

        // 1. Pocket Queen alone -> PENDING_COVER, keep turn
        val afterQueen = base.discs.map {
            if (it.id == queenId) it.copy(pocketed = true, dropProgress = 1f) else it
        }
        val m1 = CarromEngine.evaluateShot(base, CarromEngine.ShotResult(listOf(afterQueen), afterQueen, listOf(queenId), false, 1))
        assertEquals(CarromEngine.QueenStatus.PENDING_COVER, m1.queenStatus)
        assertEquals(0, m1.queenTeam)
        assertEquals(0, m1.turnIdx)

        // 2. Miss next shot -> Queen returns to board, turn passes to player 1
        val mMiss = CarromEngine.evaluateShot(m1, CarromEngine.ShotResult(listOf(m1.discs), m1.discs, emptyList(), false, 1))
        assertEquals(CarromEngine.QueenStatus.ON_BOARD, mMiss.queenStatus)
        assertFalse(mMiss.discs.first { it.id == queenId }.pocketed)
        assertEquals(1, mMiss.turnIdx)

        // 3. Cover Queen with own coin -> COVERED, keep turn
        val afterCover = m1.discs.map {
            if (it.id == whiteId) it.copy(pocketed = true, dropProgress = 1f) else it
        }
        val mCov = CarromEngine.evaluateShot(m1, CarromEngine.ShotResult(listOf(afterCover), afterCover, listOf(whiteId), false, 1))
        assertEquals(CarromEngine.QueenStatus.COVERED, mCov.queenStatus)
        assertEquals(0, mCov.queenTeam)
        assertEquals(0, mCov.turnIdx)
    }

    @Test
    fun strikerFoulTriggersDuePenaltyAndSwitchesTurn() {
        val base = CarromEngine.newMatch(CarromEngine.Mode.TWO_PLAYER, listOf("ARYR", "ARYK"))
        val whiteId = base.discs.first { it.color == CarromEngine.DiscColor.WHITE }.id
        val withOnePotted = base.discs.map {
            if (it.id == whiteId) it.copy(pocketed = true, dropProgress = 1f) else it
        }
        val m0 = base.copy(discs = withOnePotted)
        val afterFoul = CarromEngine.evaluateShot(
            m0,
            CarromEngine.ShotResult(listOf(withOnePotted), withOnePotted, emptyList(), strikerPocketed = true, hitCount = 0),
        )
        assertEquals(1, afterFoul.turnIdx)
        assertEquals(1, afterFoul.fouls[0])
        assertEquals("Returned coin must be back on the board", 9, afterFoul.whiteLeft)
        assertTrue(afterFoul.lastEvents.contains("DUE PENALTY"))
    }

    @Test
    fun clearingLastCoinScoresOpponentRemainingPlusQueenBonus() {
        val base = CarromEngine.newMatch(CarromEngine.Mode.TWO_PLAYER, listOf("ARYR", "ARYK"))
        val queen = base.discs.first { it.color == CarromEngine.DiscColor.QUEEN }
        val lastWhite = base.discs.first { it.color == CarromEngine.DiscColor.WHITE }
        val allCleared = base.discs.map { d ->
            when {
                d.color == CarromEngine.DiscColor.WHITE -> d.copy(pocketed = true, dropProgress = 1f)
                d.id == queen.id -> d.copy(pocketed = true, dropProgress = 1f)
                else -> d
            }
        }
        val m0 = base.copy(queenStatus = CarromEngine.QueenStatus.COVERED, queenTeam = 0, discs = allCleared)
        val res = CarromEngine.evaluateShot(m0, CarromEngine.ShotResult(listOf(allCleared), allCleared, listOf(lastWhite.id), false, 1))
        assertNotNull(res.winnerTeam)
        assertEquals(0, res.winnerTeam)
        assertEquals(9 + 3, res.scores[0]) // 9 black remaining + 3 Queen bonus
    }

    @Test
    fun aimGuideHitsRackAndProducesTargetArrow() {
        val discs = CarromEngine.initialDiscs()
        val guide = CarromEngine.computeAimGuide(discs, 0, 0f, (PI * 0.5).toFloat(), CarromEngine.Mode.TWO_PLAYER)
        assertNotNull("Straight shot at center must hit a disc", guide.hitDiscId)
        assertNotNull("Hit disc must project a target direction vector", guide.targetEndX)
    }
}
