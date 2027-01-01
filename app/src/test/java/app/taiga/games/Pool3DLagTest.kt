package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Pool3DLagTest {

    private fun lagResult(
        finalX: Double,
        finalY: Double = 0.0,
        status: Pool3D.BallStatus = Pool3D.BallStatus.ON_TABLE,
        hitFoot: Boolean = true,
        hitSide: Boolean = false,
    ): Pool3D.ShotResult {
        val r = Pool3D.BALL_R
        val peakX = if (hitFoot) Pool3D.HALF_W - r else 0.2
        val sideY = if (hitSide) Pool3D.HALF_H - r else 0.0
        val start = listOf(Pool3D.BallSnap(0, (-Pool3D.HALF_W * 0.56).toFloat(), 0f, r.toFloat(), Pool3D.BallStatus.ON_TABLE))
        val mid = listOf(Pool3D.BallSnap(0, peakX.toFloat(), sideY.toFloat(), r.toFloat(), Pool3D.BallStatus.ON_TABLE))
        val end = listOf(Pool3D.BallSnap(0, finalX.toFloat(), finalY.toFloat(), r.toFloat(), status))
        val rest = listOf(Pool3D.Ball(0, finalX, finalY, r, status = status))
        return Pool3D.ShotResult(
            frames = listOf(start, mid, end),
            finalBalls = rest,
            events = emptyList(),
            maxCueHeight = r,
            clearedIds = emptySet(),
            firstHitId = null,
        )
    }

    @Test
    fun `2v2 uses team captains for lag and skipLag starts break`() {
        val m = Pool3DRules.startMatch(
            Pool3DRules.GameMode.EIGHT_BALL_2V2,
            listOf("ARYR", "ARYK", "NIKK", "AYUR"),
            useLag = true,
        )
        assertTrue(m.isLag)
        assertFalse(m.isBreak)
        assertEquals(listOf("ARYR", "ARYK"), m.lagPlayers)
        assertEquals(1, Pool3DRules.startingBallsFor(m).size)

        val (skipped, balls) = Pool3DRules.skipLag(m, seed = 42L)
        assertFalse(skipped.isLag)
        assertTrue(skipped.isBreak)
        assertEquals(16, balls.size)
    }

    @Test
    fun `closest legal lag shot wins the break and fouls lose`() {
        val start = Pool3DRules.startMatch(Pool3DRules.GameMode.EIGHT_BALL, listOf("ARYR", "ARYK"), useLag = true)
        val (afterP1, _) = Pool3DRules.evaluateLagShot(start, lagResult(finalX = -0.60, hitFoot = true), seed = 1L)
        assertTrue(afterP1.isLag)
        assertEquals("ARYK", afterP1.currentPlayer)

        val (afterP2, rack) = Pool3DRules.evaluateLagShot(afterP1, lagResult(finalX = -0.78, hitFoot = true), seed = 2L)
        assertFalse(afterP2.isLag)
        assertTrue(afterP2.isBreak)
        assertEquals("ARYK", afterP2.currentPlayer)
        assertEquals(16, rack.size)

        // Short shot vs side rail foul -> both fouled -> re-lag
        val (f1, _) = Pool3DRules.evaluateLagShot(start, lagResult(finalX = -0.70, hitFoot = false), seed = 1L)
        assertEquals("SHORT", f1.lagLabels["ARYR"])
        val (f2, lagAgain) = Pool3DRules.evaluateLagShot(f1, lagResult(finalX = -0.75, hitFoot = true, hitSide = true), seed = 2L)
        assertTrue(f2.isLag)
        assertEquals(1, lagAgain.size)
        assertTrue(f2.lastCall.contains("RE-LAG"))
    }

    @Test
    fun `online serialization round trips lag state`() {
        val og = newOnlinePool3DGame(Pool3DRules.GameMode.NINE_BALL, listOf("ARYR", "ARYK"), nowMs = 555L, useLag = true)
        val decoded = pool3dOnlineFrom(og.id, pool3dOnlineToMap(og))
        assertNotNull(decoded)
        assertTrue(decoded!!.match.isLag)
        assertEquals(listOf("ARYR", "ARYK"), decoded.match.lagPlayers)
        assertEquals(1, decoded.balls.size)
    }
}
