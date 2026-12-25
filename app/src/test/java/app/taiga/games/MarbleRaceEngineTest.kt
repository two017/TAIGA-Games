package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun allTrackPresetsGenerateObstaclesAndFinish() {
        MarbleRaceEngine.TrackPreset.entries.forEach { preset ->
            var state = MarbleRaceEngine.startRace(99L, preset)
            assertTrue("Expected obstacles for ${preset.label}", state.obstacles.isNotEmpty())
            var steps = 0
            while (!state.finished && steps < 1800) {
                state = MarbleRaceEngine.step(state)
                steps++
            }
            assertTrue("Expected ${preset.label} to finish within 1800 frames", state.finished)
            assertNotNull("Expected a winner name for ${preset.label}", state.winner)
        }
    }
}
