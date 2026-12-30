package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TourneyTest {
    private fun checkRoundRobin(players: List<String>, meet: Int = 1) {
        val raw = Tourney.league(players, meet)
        val games = Tourney.parse(raw)
        val expectedPairs = players.size * (players.size - 1) / 2
        assertEquals(expectedPairs * meet, games.size)

        // No self-plays and every player appears at most once per round
        games.forEach { g ->
            assertTrue("${g.a} vs ${g.b} should differ", g.a != g.b)
            assertTrue(g.a in players && g.b in players)
        }
        games.groupBy { it.round }.forEach { (round, rs) ->
            val seen = mutableSetOf<String>()
            rs.forEach { g ->
                assertTrue("Duplicate ${g.a} in round $round", seen.add(g.a))
                assertTrue("Duplicate ${g.b} in round $round", seen.add(g.b))
            }
        }

        // Exact unordered pair count
        val counts = mutableMapOf<Set<String>, Int>()
        games.forEach { g ->
            val key = setOf(g.a, g.b)
            counts[key] = (counts[key] ?: 0) + 1
        }
        assertEquals(expectedPairs, counts.size)
        counts.values.forEach { assertEquals(meet, it) }
    }

    @Test
    fun roundRobinWorksForThreeToSixPlayers() {
        checkRoundRobin(listOf("ARYR", "ARYK", "NIKK"), meet = 1)
        checkRoundRobin(listOf("ARYR", "ARYK", "NIKK"), meet = 2)
        checkRoundRobin(listOf("ARYR", "ARYK", "NIKK", "AYUR"), meet = 1)
        checkRoundRobin(listOf("ARYR", "ARYK", "NIKK", "AYUR"), meet = 2)
        checkRoundRobin(listOf("ARYR", "ARYK", "NIKK", "AYUR", "BOT 1"), meet = 1)
        checkRoundRobin(listOf("ARYR", "ARYK", "NIKK", "AYUR", "BOT 1"), meet = 2)
        checkRoundRobin(listOf("ARYR", "ARYK", "NIKK", "AYUR", "BOT 1", "BOT 2"), meet = 1)
        checkRoundRobin(listOf("ARYR", "ARYK", "NIKK", "AYUR", "BOT 1", "BOT 2"), meet = 2)
    }

    @Test
    fun maxCapsAllowFourHumansPlusTwoBots() {
        assertEquals(4, Tourney.MAX_HUMANS)
        assertEquals(2, Tourney.MAX_BOTS)
        assertEquals(6, Tourney.MAX_TOTAL)
    }

    @Test
    fun completedChampionExcludesBotsFromMajorityAndWinner() {
        val docWithBotChamp = mapOf(
            "status" to "done",
            "players" to listOf("ARYR", "ARYK", "NIKK", "BOT 1"),
            "champion" to "BOT 1",
        )
        assertNull(Tourney.completedChampion(docWithBotChamp))

        val docValid = mapOf(
            "status" to "done",
            "players" to listOf("ARYR", "ARYK", "NIKK", "AYUR", "BOT 1", "BOT 2"),
            "champion" to "ARYR",
        )
        assertEquals("ARYR", Tourney.completedChampion(docValid))
    }
}
