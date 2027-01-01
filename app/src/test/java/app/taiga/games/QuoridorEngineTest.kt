package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuoridorEngineTest {

    @Test
    fun `initial spawns and wall counts match player count`() {
        val g2 = QuoridorEngine.newGame(listOf("ARYR", "ARYK"))
        assertEquals(10, g2.pawns[0].wallsLeft)
        assertEquals(10, g2.pawns[1].wallsLeft)
        assertEquals(QuoridorEngine.GoalMode.OPPOSITE, g2.goalMode)

        val g3 = QuoridorEngine.newGame(listOf("ARYR", "ARYK", "NIKK"), QuoridorEngine.GoalMode.CENTER)
        assertEquals(7, g3.pawns[0].wallsLeft)
        assertEquals(QuoridorEngine.GoalMode.CENTER, g3.goalMode)
        assertTrue(g3.pawns.all { it.goal == QuoridorEngine.GoalSide.CENTER_CELL })

        val g4 = QuoridorEngine.newGame(listOf("ARYR", "ARYK", "NIKK", "AYUR"))
        assertEquals(5, g4.pawns[0].wallsLeft)
    }

    @Test
    fun `wall spans two squares and prevents overlap and crossing`() {
        val s0 = QuoridorEngine.newGame(listOf("ARYR", "ARYK"))
        val w1 = QuoridorEngine.Wall(4, 4, QuoridorEngine.WallDir.H)
        val s1 = QuoridorEngine.apply(s0, QuoridorEngine.Action.PlaceWall(w1))
        assertNotNull(s1)
        assertEquals(9, s1!!.pawns[0].wallsLeft)
        assertTrue(QuoridorEngine.isBlocked(s1.walls, 4, 4, 5, 4))
        assertTrue(QuoridorEngine.isBlocked(s1.walls, 4, 5, 5, 5))
        assertFalse(QuoridorEngine.isBlocked(s1.walls, 4, 6, 5, 6))

        // Crossing at exact same intersection rejected
        assertEquals("CROSSES WALL", QuoridorEngine.wallError(s1, QuoridorEngine.Wall(4, 4, QuoridorEngine.WallDir.V)))
        // Overlapping neighbor rejected
        assertEquals("OVERLAPS", QuoridorEngine.wallError(s1, QuoridorEngine.Wall(4, 5, QuoridorEngine.WallDir.H)))
        assertEquals("OVERLAPS", QuoridorEngine.wallError(s1, QuoridorEngine.Wall(4, 3, QuoridorEngine.WallDir.H)))
        // Non-overlapping adjacent segment allowed
        assertNull(QuoridorEngine.wallError(s1, QuoridorEngine.Wall(4, 6, QuoridorEngine.WallDir.H)))
    }

    @Test
    fun `anti-trap rule blocks sealing any player off`() {
        // Box pawn 1 (top spawn 0,4) with walls on bottom & left, then try sealing right
        val wLeft = QuoridorEngine.Wall(0, 3, QuoridorEngine.WallDir.V)
        val wBottom = QuoridorEngine.Wall(0, 4, QuoridorEngine.WallDir.H)
        val wRight = QuoridorEngine.Wall(0, 4, QuoridorEngine.WallDir.V)
        var s = QuoridorEngine.newGame(listOf("ARYR", "ARYK"))
        s = QuoridorEngine.apply(s, QuoridorEngine.Action.PlaceWall(wLeft))!!
        // Move P1 out of the way? Keep P1 on (0,4) by placing valid walls on P0/P1 turns
        s = s.copy(turnIdx = 0, walls = listOf(wLeft, wBottom))
        assertEquals("BLOCKS PATH", QuoridorEngine.wallError(s, wRight))
    }

    @Test
    fun `straight jump and diagonal jump when blocked behind`() {
        var s = QuoridorEngine.newGame(listOf("ARYR", "ARYK"))
        s = s.copy(
            pawns = listOf(
                s.pawns[0].copy(r = 4, c = 4),
                s.pawns[1].copy(r = 3, c = 4),
            ),
            turnIdx = 0,
        )
        val straight = QuoridorEngine.legalMoves(s, 0)
        assertTrue(QuoridorEngine.Cell(2, 4) in straight)
        assertFalse(QuoridorEngine.Cell(3, 4) in straight)

        // Place horizontal wall behind opponent (between row 2 and row 3) -> diagonal moves unlocked
        val sBlocked = s.copy(walls = listOf(QuoridorEngine.Wall(2, 4, QuoridorEngine.WallDir.H)))
        val diag = QuoridorEngine.legalMoves(sBlocked, 0)
        assertFalse(QuoridorEngine.Cell(2, 4) in diag)
        assertTrue(QuoridorEngine.Cell(3, 3) in diag)
        assertTrue(QuoridorEngine.Cell(3, 5) in diag)
    }

    @Test
    fun `opposite and center win conditions work and bot returns legal move`() {
        var opp = QuoridorEngine.newGame(listOf("ARYR", "ARYK"))
        opp = opp.copy(pawns = listOf(opp.pawns[0].copy(r = 1, c = 4), opp.pawns[1]))
        val wonOpp = QuoridorEngine.apply(opp, QuoridorEngine.Action.Move(0, 4))
        assertEquals("ARYR", wonOpp?.winner)

        var ctr = QuoridorEngine.newGame(listOf("ARYR", "ARYK", "NIKK"), QuoridorEngine.GoalMode.CENTER)
        ctr = ctr.copy(pawns = listOf(ctr.pawns[0].copy(r = 5, c = 4), ctr.pawns[1], ctr.pawns[2]))
        val wonCtr = QuoridorEngine.apply(ctr, QuoridorEngine.Action.Move(4, 4))
        assertEquals("ARYR", wonCtr?.winner)

        val start = QuoridorEngine.newGame(listOf("ARYR", "BOT"), botIds = setOf("BOT")).copy(turnIdx = 1)
        val botAct = QuoridorEngine.botAction(start)
        assertNotNull(botAct)
        assertNotNull(QuoridorEngine.apply(start, botAct!!))
    }

    @Test
    fun `firestore doc serialization round trips state and walls`() {
        var s = QuoridorEngine.newGame(listOf("ARYR", "ARYK", "NIKK"), QuoridorEngine.GoalMode.CENTER)
        s = QuoridorEngine.apply(s, QuoridorEngine.Action.PlaceWall(QuoridorEngine.Wall(2, 3, QuoridorEngine.WallDir.V)))!!
        val doc = QuoridorEngine.toDoc("ARYR", s, nowMs = 1000L)
        val decoded = QuoridorEngine.fromDoc("q_1000", doc)
        assertNotNull(decoded)
        assertEquals(QuoridorEngine.GoalMode.CENTER, decoded!!.state.goalMode)
        assertEquals(listOf(QuoridorEngine.Wall(2, 3, QuoridorEngine.WallDir.V)), decoded.state.walls)
        assertEquals(1, decoded.state.turnIdx)
        assertEquals(6, decoded.state.pawns[0].wallsLeft)
    }
}
