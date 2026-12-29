package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PoolHudTest {

    private fun snap(id: Int, x: Float, y: Float, z: Float = 0.0285f, status: Pool3D.BallStatus = Pool3D.BallStatus.ON_TABLE) =
        Pool3D.BallSnap(id = id, x = x, y = y, z = z, status = status)

    private fun frames(
        cueStart: Pair<Float, Float> = -0.5f to 0f,
        objId: Int = 3,
        objPath: List<Pair<Float, Float>> = listOf(0.0f to 0f, 0.2f to 0f, 0.4f to 0f, 0.6f to 0f),
        pocketLast: Boolean = true,
    ): List<List<Pool3D.BallSnap>> = objPath.mapIndexed { idx, (ox, oy) ->
        val st = if (pocketLast && idx == objPath.lastIndex) Pool3D.BallStatus.POCKETED else Pool3D.BallStatus.ON_TABLE
        listOf(
            snap(0, cueStart.first + idx * 0.05f, cueStart.second),
            snap(objId, ox, oy, status = st),
        )
    }

    @Test
    fun winningShotTakesTopPriority() {
        val res = Pool3D.ShotResult(
            frames = frames(objId = 8),
            finalBalls = emptyList(),
            events = listOf(
                Pool3D.ShotEvent.BallHit(8),
                Pool3D.ShotEvent.RailHit(8),
                Pool3D.ShotEvent.Pocketed(8, 0),
            ),
            maxCueHeight = 0.09,
            clearedIds = setOf(2),
            firstHitId = 8,
        )
        val r = findSmartReplay(res, winnerName = "NIKK")
        assertNotNull(r)
        assertEquals(ReplayKind.WIN, r!!.kind)
        assertEquals("WINNING SHOT", r.title)
    }

    @Test
    fun jumpClearanceBeatsBankAndKick() {
        val arcFrames = listOf(
            listOf(snap(0, -0.4f, 0f, 0.0285f), snap(3, 0.3f, 0f)),
            listOf(snap(0, -0.2f, 0f, 0.075f), snap(3, 0.3f, 0f)),
            listOf(snap(0, 0.0f, 0f, 0.095f), snap(3, 0.3f, 0f)),
            listOf(snap(0, 0.2f, 0f, 0.0285f), snap(3, 0.5f, 0f, status = Pool3D.BallStatus.POCKETED)),
        )
        val res = Pool3D.ShotResult(
            frames = arcFrames,
            finalBalls = emptyList(),
            events = listOf(
                Pool3D.ShotEvent.RailHit(3),
                Pool3D.ShotEvent.Pocketed(3, 1),
            ),
            maxCueHeight = 0.095,
            clearedIds = setOf(1),
            firstHitId = 3,
        )
        val r = findSmartReplay(res)
        assertNotNull(r)
        assertEquals(ReplayKind.JUMP, r!!.kind)
        assertEquals(4, r.arc.size)
    }

    @Test
    fun bankPotDetectedWhenObjectBallHitsRailBeforePocketing() {
        val res = Pool3D.ShotResult(
            frames = frames(objId = 5),
            finalBalls = emptyList(),
            events = listOf(
                Pool3D.ShotEvent.BallHit(5),
                Pool3D.ShotEvent.RailHit(5),
                Pool3D.ShotEvent.Pocketed(5, 2),
            ),
            maxCueHeight = 0.0285,
            clearedIds = emptySet(),
            firstHitId = 5,
        )
        val r = findSmartReplay(res)
        assertNotNull(r)
        assertEquals(ReplayKind.BANK, r!!.kind)
        assertEquals("BALL #5", r.subtitle)
    }

    @Test
    fun kickShotDetectedWhenCueHitsRailBeforeFirstBall() {
        val res = Pool3D.ShotResult(
            frames = frames(objId = 4),
            finalBalls = emptyList(),
            events = listOf(
                Pool3D.ShotEvent.RailHit(0),
                Pool3D.ShotEvent.BallHit(4),
                Pool3D.ShotEvent.Pocketed(4, 3),
            ),
            maxCueHeight = 0.0285,
            clearedIds = emptySet(),
            firstHitId = 4,
        )
        val r = findSmartReplay(res)
        assertNotNull(r)
        assertEquals(ReplayKind.KICK, r!!.kind)
    }

    @Test
    fun comboPotDetectedWhenPottedBallDiffersFromFirstHit() {
        val res = Pool3D.ShotResult(
            frames = frames(objId = 9),
            finalBalls = emptyList(),
            events = listOf(
                Pool3D.ShotEvent.BallHit(2),
                Pool3D.ShotEvent.Pocketed(9, 4),
            ),
            maxCueHeight = 0.0285,
            clearedIds = emptySet(),
            firstHitId = 2,
        )
        val r = findSmartReplay(res)
        assertNotNull(r)
        assertEquals(ReplayKind.COMBO, r!!.kind)
        assertEquals("#2 → #9", r.subtitle)
    }

    @Test
    fun longPotTriggersOverEightyFiveCm() {
        val res = Pool3D.ShotResult(
            frames = frames(objId = 7, objPath = listOf(-0.45f to 0f, 0.0f to 0f, 0.50f to 0f, 0.55f to 0f)),
            finalBalls = emptyList(),
            events = listOf(
                Pool3D.ShotEvent.BallHit(7),
                Pool3D.ShotEvent.Pocketed(7, 5),
            ),
            maxCueHeight = 0.0285,
            clearedIds = emptySet(),
            firstHitId = 7,
        )
        val r = findSmartReplay(res)
        assertNotNull(r)
        assertEquals(ReplayKind.LONG, r!!.kind)
    }

    @Test
    fun scratchSuppressesHighlightReplay() {
        val res = Pool3D.ShotResult(
            frames = frames(objId = 8),
            finalBalls = emptyList(),
            events = listOf(
                Pool3D.ShotEvent.BallHit(8),
                Pool3D.ShotEvent.Pocketed(8, 0),
                Pool3D.ShotEvent.Pocketed(0, 1),
            ),
            maxCueHeight = 0.0285,
            clearedIds = emptySet(),
            firstHitId = 8,
        )
        assertNull(findSmartReplay(res, winnerName = "ARYR"))
    }

    @Test
    fun poolRoomClosesWhenFinishedOrAbandoned() {
        val t0 = 1_000_000L
        val g = newOnlinePool3DGame(Pool3DRules.GameMode.EIGHT_BALL, listOf("ARYR", "ANON"), nowMs = t0)
        assertEquals(true, g.isRoomAlive(t0 + 60_000L))
        assertEquals(false, g.isRoomAlive(t0 + 95_000L))
        val mid = g.copy(match = g.match.copy(shotCount = 3), seen = mapOf("ARYR" to t0 + 100_000L))
        assertEquals(true, mid.isRoomAlive(t0 + 180_000L))
        assertEquals(false, mid.isRoomAlive(t0 + 230_000L))
        assertEquals(false, mid.copy(status = "closed").isRoomAlive(t0 + 110_000L))
        assertEquals(false, mid.copy(match = mid.match.copy(winner = "ANON")).isRoomAlive(t0 + 110_000L))
    }

    @Test
    fun smartReplayEndsShortlyAfterPot() {
        val longFrames = (0..400).map { i ->
            val objStatus = if (i >= 40) Pool3D.BallStatus.POCKETED else Pool3D.BallStatus.ON_TABLE
            listOf(
                snap(0, -0.5f + i * 0.001f, 0f),
                snap(5, (i * 0.01f).coerceAtMost(0.4f), 0f, status = objStatus),
            )
        }
        val res = Pool3D.ShotResult(
            frames = longFrames,
            finalBalls = emptyList(),
            events = listOf(
                Pool3D.ShotEvent.BallHit(5),
                Pool3D.ShotEvent.RailHit(5),
                Pool3D.ShotEvent.Pocketed(5, 1),
            ),
            maxCueHeight = 0.0285,
            clearedIds = emptySet(),
            firstHitId = 5,
        )
        val r = findSmartReplay(res)
        assertNotNull(r)
        assertEquals(64, r!!.to)
    }
}
