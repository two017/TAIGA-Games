package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LudoTightTest {

    @Test
    fun `tight mode spawns one token on track and allows 5 to exit yard without bonus roll`() {
        val st = LudoEngine.newGame(LudoRules.TIGHT, starter = "ARYR")
        assertEquals(TokenPosition.Track(0), st.player("ARYR")!!.tokens[0].position)
        assertEquals(TokenPosition.Yard, st.player("ARYR")!!.tokens[1].position)

        // Rolling 5 allows bringing yard token out
        val r = LudoEngine.apply(st, LudoCommand.Roll("ARYR", 5, "r1", st.revision)) as LudoTransition.Accepted
        assertTrue("ARYR-2" in LudoEngine.legalMoves(r.state))
        val m = LudoEngine.apply(r.state, LudoCommand.MoveToken("ARYR", "ARYR-2", "m1", r.state.revision)) as LudoTransition.Accepted
        assertEquals(TokenPosition.Track(0), m.state.player("ARYR")!!.tokens[1].position)
        // Rolling 5 does NOT grant a bonus roll
        assertEquals("NIKK", m.state.currentPlayerId)
    }

    @Test
    fun `star square 8 is capturable in tight mode`() {
        assertFalse(8 in LudoRules.TIGHT.safeTrackIndices)
        assertTrue(0 in LudoRules.TIGHT.safeTrackIndices)
        var st = LudoEngine.newGame(LudoRules.TIGHT, starter = "ARYR")
        st = st.copy(
            players = st.players.map { p ->
                when (p.id) {
                    "ARYR" -> p.copy(tokens = listOf(LudoToken("ARYR-1", TokenPosition.Track(3))) + p.tokens.drop(1))
                    "NIKK" -> p.copy(tokens = listOf(LudoToken("NIKK-1", TokenPosition.Track(47))) + p.tokens.drop(1)) // 13+47=60%52=8
                    else -> p
                }
            },
        )
        val r = LudoEngine.apply(st, LudoCommand.Roll("ARYR", 5, "r1", st.revision)) as LudoTransition.Accepted
        val m = LudoEngine.apply(r.state, LudoCommand.MoveToken("ARYR", "ARYR-1", "m1", r.state.revision)) as LudoTransition.Accepted
        assertTrue(m.events.any { it is LudoEvent.TokenCaptured && it.ownerId == "NIKK" })
    }

    @Test
    fun `comeback roll activates when trapped in yard or trailing by 25 and codec round trips`() {
        var st = LudoEngine.newGame(LudoRules.TIGHT, starter = "ARYR")
        assertFalse(LudoEngine.needsComebackRoll(st))

        st = st.copy(
            players = st.players.map { p ->
                if (p.id == "NIKK") p.copy(tokens = listOf(LudoToken("NIKK-1", TokenPosition.Track(40))) + p.tokens.drop(1))
                else p
            },
        )
        assertTrue(LudoEngine.needsComebackRoll(st))

        val encoded = LudoStateCodec.encode(st)
        val decoded = LudoStateCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(LudoRules.TIGHT.id, decoded!!.rulesetId)

        val twoP = LudoEngine.newGame(LudoRules.forPlayers(listOf("ARYR", "NIKK"), LudoRules.TIGHT))
        assertNotNull(LudoStateCodec.decode(LudoStateCodec.encode(twoP)))
    }
}
