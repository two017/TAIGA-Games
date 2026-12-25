package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarbleRaceEngineTest {

    @Test
    fun sameSeedProducesIdenticalRaceResults() {
        var a = MarbleRaceEngine.startRace(4242L)
        var b = MarbleRaceEngine.startRace(4242L)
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
    fun raceFinishesWithinTimeLimit() {
        var state = MarbleRaceEngine.startRace(99L)
        var steps = 0
        while (!state.finished && steps < 1600) {
            state = MarbleRaceEngine.step(state)
            steps++
        }
        assertTrue("Expected race to finish within 1600 frames", state.finished)
        assertNotNull("Expected a winner name", state.winner)
    }
}
