package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Test

class DotsBoxesTest {

    @Test
    fun closingBoxAwardsPointAndKeepsTurn() {
        val g = DbGame(
            id = "t1",
            players = listOf("ARYR", "ARYK", "NIKK"),
            turn = 0,
            h = List(20) { if (it == 0 || it == 4) "ARYK" else "" },
            v = List(20) { if (it == 0) "NIKK" else "" },
            boxes = List(16) { "" },
            status = "active",
            updatedAt = 0L,
            size = 4,
        )
        // Close right edge of box (0,0) -> vertical index 1
        val next = applyDbMove(g, isH = false, idx = 1, who = "ARYR")
        assertEquals("ARYR", next.boxes[0])
        assertEquals(0, next.turn)
        assertEquals(1, next.scores()["ARYR"])
    }

    @Test
    fun deleteVoteRequiresTwoVotesForMultiplayer() {
        val g = DbGame(
            id = "t2",
            players = listOf("ARYR", "ARYK"),
            turn = 0,
            h = emptyList(),
            v = emptyList(),
            boxes = emptyList(),
            status = "active",
            updatedAt = 0L,
            size = 4,
        )
        assertEquals(2, g.neededDeleteVotes())
    }
}
