package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class MarbleRaceEngineTest {

    @Test
    fun sameSeedProducesIdenticalRaceResults() {
        var a = MarbleRaceEngine.startRace(4242L, MarbleRaceEngine.TrackPreset.PINBALL)
        var b = MarbleRaceEngine.startRace(4242L, MarbleRaceEngine.TrackPreset.PINBALL)
        repeat(600) {
            a = MarbleRaceEngine.step(a)
            b = MarbleRaceEngine.step(b)
        }
        assertEquals(a.winner, b.winner)
        for (i in a.marbles.indices) {
            assertEquals(a.marbles[i].s, b.marbles[i].s, 1e-5f)
            assertEquals(a.marbles[i].lateral, b.marbles[i].lateral, 1e-5f)
        }
    }

    @Test
    fun marblesNeverPassThroughEachOtherAndBumperThrowsBack() {
        val m0 = MarbleRaceEngine.MarbleState(0, "A", 1f, 0f, 0f, s = 2.0f, lateral = 0.0f, vS = 6.0f, vLat = 0f, rollS = 0f, rollLat = 0f, x = 0f, y = 0f, z = 0f)
        val m1 = MarbleRaceEngine.MarbleState(1, "B", 0f, 1f, 0f, s = 2.28f, lateral = 0.0f, vS = 1.0f, vLat = 0f, rollS = 0f, rollLat = 0f, x = 0f, y = 0f, z = 0f)
        val headOnBumper = MarbleRaceEngine.Obstacle(s = 2.6f, lat = 0.0f, halfLen = 0.22f, halfW = 0.22f, kind = MarbleRaceEngine.ObstacleKind.BUMPER)
        var state = MarbleRaceEngine.RaceState(
            seed = 7L,
            preset = MarbleRaceEngine.TrackPreset.PINBALL,
            time = 0f,
            marbles = listOf(m0, m1),
            obstacles = listOf(headOnBumper),
            finished = false,
            winner = null,
        )
        var sawBumperFlash = false
        repeat(20) {
            state = MarbleRaceEngine.step(state)
            val a = state.marbles[0]
            val b = state.marbles[1]
            val sep = hypot(b.s - a.s, b.lateral - a.lateral)
            assertTrue("Marbles overlapped: sep=$sep", sep >= MarbleRaceEngine.MARBLE_R * 1.92f)
            if (state.obstacles[0].hitFlash > 0f) sawBumperFlash = true
        }
        assertTrue("Expected bumper hit-flash to trigger on collision", sawBumperFlash)
    }

    @Test
    fun splitAndChicaneTracksHaveRealFullLengthWallsAndFinish() {
        val split = MarbleRaceEngine.startRace(99L, MarbleRaceEngine.TrackPreset.SPLIT_CANYON)
        assertTrue(split.obstacles.any { it.kind == MarbleRaceEngine.ObstacleKind.DIVIDER && it.halfLen >= 1.8f })

        val spiral = MarbleRaceEngine.startRace(99L, MarbleRaceEngine.TrackPreset.SPIRAL)
        assertTrue(
            spiral.obstacles.any {
                (it.kind == MarbleRaceEngine.ObstacleKind.CHICANE_L || it.kind == MarbleRaceEngine.ObstacleKind.CHICANE_R) &&
                    it.halfW >= 0.45f
            },
        )

        MarbleRaceEngine.TrackPreset.entries.forEach { preset ->
            var state = MarbleRaceEngine.startRace(99L, preset)
            assertTrue("Expected obstacles for ${preset.label}", state.obstacles.isNotEmpty())
            var sawFunnelOrbit = false
            var steps = 0
            while (!state.finished && steps < 2600) {
                state = MarbleRaceEngine.step(state)
                if (state.marbles.any { it.inFunnel }) sawFunnelOrbit = true
                steps++
            }
            if (preset == MarbleRaceEngine.TrackPreset.PINBALL) {
                assertTrue("Expected PINBALL to capture marbles in orbital vortex funnel", sawFunnelOrbit)
            } else {
                assertTrue("Only PINBALL should have the vortex funnel (not ${preset.label})", !sawFunnelOrbit)
            }
            assertTrue("Expected ${preset.label} to finish within 2600 frames", state.finished)
            assertNotNull("Expected a winner name for ${preset.label}", state.winner)
        }
    }
}
