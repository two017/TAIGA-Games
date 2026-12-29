package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class LiarsDiceEngineTest {

    @Test
    fun newMatchDealsFiveSortedDicePerPlayer() {
        val m = LiarsDiceEngine.newMatch(
            players = listOf("ARYR", "ARYK", "NIKK", "AYUR", "ANON"),
            wildOnes = true,
            palificoEnabled = true,
            rng = Random(42),
        )
        assertEquals(5, m.players.size)
        assertEquals(25, m.totalDice)
        assertEquals(LiarsDiceEngine.Phase.BIDDING, m.phase)
        assertNull(m.currentBid)
        assertTrue(m.turnIdx in m.players.indices)
        m.hands.forEach { hand ->
            assertEquals(5, hand.size)
            assertEquals(hand.sorted(), hand)
            assertTrue(hand.all { it in 1..6 })
        }
    }

    @Test
    fun bidLegalityEnforcesRaiseAndBounds() {
        val m0 = LiarsDiceEngine.Match(
            players = listOf("ARYR", "ARYK"),
            hands = listOf(listOf(2, 3, 4, 5, 6), listOf(1, 2, 3, 4, 5)),
            turnIdx = 0,
            wildOnes = true,
        )
        // Opening bids
        assertTrue(LiarsDiceEngine.isLegalBid(m0, LiarsDiceEngine.Bid(1, 2)))
        assertTrue(LiarsDiceEngine.isLegalBid(m0, LiarsDiceEngine.Bid(10, 6)))
        assertFalse(LiarsDiceEngine.isLegalBid(m0, LiarsDiceEngine.Bid(0, 3)))
        assertFalse(LiarsDiceEngine.isLegalBid(m0, LiarsDiceEngine.Bid(11, 1)))
        assertFalse(LiarsDiceEngine.isLegalBid(m0, LiarsDiceEngine.Bid(2, 7)))
        assertFalse(LiarsDiceEngine.isLegalBid(m0, LiarsDiceEngine.Bid(2, 0)))

        val m1 = LiarsDiceEngine.placeBid(m0, LiarsDiceEngine.Bid(3, 4))!!
        assertEquals(1, m1.turnIdx)
        assertEquals(0, m1.bidderIdx)
        // Same qty, higher face -> legal
        assertTrue(LiarsDiceEngine.isLegalBid(m1, LiarsDiceEngine.Bid(3, 5)))
        // Higher qty, lower face -> legal
        assertTrue(LiarsDiceEngine.isLegalBid(m1, LiarsDiceEngine.Bid(4, 1)))
        // Equal or lower -> illegal
        assertFalse(LiarsDiceEngine.isLegalBid(m1, LiarsDiceEngine.Bid(3, 4)))
        assertFalse(LiarsDiceEngine.isLegalBid(m1, LiarsDiceEngine.Bid(3, 3)))
        assertFalse(LiarsDiceEngine.isLegalBid(m1, LiarsDiceEngine.Bid(2, 6)))
        assertNull(LiarsDiceEngine.placeBid(m1, LiarsDiceEngine.Bid(3, 4)))
    }

    @Test
    fun minNextBidReturnsNullWhenTableMaxedOut() {
        val m = LiarsDiceEngine.Match(
            players = listOf("ARYR", "ARYK"),
            hands = listOf(listOf(6, 6), listOf(6)),
            turnIdx = 1,
            bidderIdx = 0,
            currentBid = LiarsDiceEngine.Bid(3, 6),
        )
        assertNull(LiarsDiceEngine.minNextBid(m))
        assertNull(LiarsDiceEngine.minQtyForFace(m, 6))
        assertNull(LiarsDiceEngine.minQtyForFace(m, 1))
    }

    @Test
    fun wildOnesCountingWorksAndDoesNotDoubleCountOnes() {
        val hands = listOf(
            listOf(1, 1, 4, 5),
            listOf(1, 4, 6),
        )
        // Wild ON: bidding 4 matches three 1s + two 4s = 5
        assertEquals(5, LiarsDiceEngine.countMatching(hands, 4, wildOnesActive = true))
        // Wild ON: bidding 1 counts ONLY 1s = 3 (no double count)
        assertEquals(3, LiarsDiceEngine.countMatching(hands, 1, wildOnesActive = true))
        // Wild OFF: bidding 4 counts ONLY 4s = 2
        assertEquals(2, LiarsDiceEngine.countMatching(hands, 4, wildOnesActive = false))
    }

    @Test
    fun callLiarPunishesBidderWhenCountIsShort() {
        val m = LiarsDiceEngine.Match(
            players = listOf("ARYR", "ARYK", "NIKK"),
            hands = listOf(listOf(1, 4, 5), listOf(2, 3, 6), listOf(2, 2, 5)),
            turnIdx = 1, // ARYK calls LIAR!
            bidderIdx = 0, // ARYR bid 4x4 (only 2 exist with wild 1s)
            currentBid = LiarsDiceEngine.Bid(4, 4),
            wildOnes = true,
        )
        val after = LiarsDiceEngine.callLiar(m, Random(1))!!
        assertEquals(LiarsDiceEngine.Phase.REVEAL, after.phase)
        val rev = after.lastReveal!!
        assertEquals(LiarsDiceEngine.CallKind.LIAR, rev.callKind)
        assertEquals(2, rev.actualCount)
        assertEquals(listOf(0), rev.losers)
        assertEquals(listOf(2, 3, 3), rev.diceAfter)
        assertEquals(0, rev.nextStarterIdx)
        assertNull(rev.winnerIdx)
    }

    @Test
    fun callLiarPunishesCallerWhenBidIsMetExactlyOrExceeded() {
        val m = LiarsDiceEngine.Match(
            players = listOf("ARYR", "ARYK"),
            hands = listOf(listOf(1, 4, 5), listOf(1, 4, 6)),
            turnIdx = 1, // ARYK doubts 4x4, but there are 2x4 + 2x1 = 4!
            bidderIdx = 0,
            currentBid = LiarsDiceEngine.Bid(4, 4),
            wildOnes = true,
        )
        val after = LiarsDiceEngine.callLiar(m, Random(1))!!
        val rev = after.lastReveal!!
        assertEquals(4, rev.actualCount)
        assertEquals(listOf(1), rev.losers)
        assertEquals(listOf(3, 2), rev.diceAfter)
        assertEquals(1, rev.nextStarterIdx)
    }

    @Test
    fun callSpotOnPunishesEveryoneElseOnExactMatchAndCallerOnMiss() {
        val mHit = LiarsDiceEngine.Match(
            players = listOf("ARYR", "ARYK", "NIKK"),
            hands = listOf(listOf(1, 4, 5), listOf(2, 3, 6), listOf(4, 2, 5)),
            turnIdx = 2, // NIKK calls SPOT ON! on 3x4 -> 1(wild)+4+4 = 3 EXACT!
            bidderIdx = 1,
            currentBid = LiarsDiceEngine.Bid(3, 4),
            wildOnes = true,
        )
        val afterHit = LiarsDiceEngine.callSpotOn(mHit, Random(3))!!
        val revHit = afterHit.lastReveal!!
        assertEquals(LiarsDiceEngine.CallKind.SPOT_ON, revHit.callKind)
        assertEquals(3, revHit.actualCount)
        assertEquals(listOf(0, 1), revHit.losers)
        assertEquals(listOf(2, 2, 3), revHit.diceAfter)
        assertEquals(2, revHit.nextStarterIdx)

        // Miss case: caller alone loses 1 die
        val mMiss = mHit.copy(currentBid = LiarsDiceEngine.Bid(4, 4))
        val afterMiss = LiarsDiceEngine.callSpotOn(mMiss, Random(3))!!
        val revMiss = afterMiss.lastReveal!!
        assertEquals(listOf(2), revMiss.losers)
        assertEquals(listOf(3, 3, 2), revMiss.diceAfter)
    }

    @Test
    fun eliminationSkipsOutPlayerAndCrowningWinnerWorks() {
        val m = LiarsDiceEngine.Match(
            players = listOf("ARYR", "ARYK", "NIKK"),
            hands = listOf(listOf(5, 6), emptyList(), listOf(2)),
            turnIdx = 0,
            bidderIdx = 2,
            currentBid = LiarsDiceEngine.Bid(2, 2),
            wildOnes = true,
        )
        // ARYR calls LIAR on NIKK's 2x2 (actual = 1). NIKK is eliminated, ARYR wins!
        val reveal = LiarsDiceEngine.callLiar(m, Random(2))!!
        val rev = reveal.lastReveal!!
        assertEquals(listOf(2), rev.eliminatedNow)
        assertEquals(0, rev.winnerIdx)
        assertEquals(0, reveal.winnerIdx)

        val finished = LiarsDiceEngine.nextRound(reveal, Random(2))
        assertEquals(LiarsDiceEngine.Phase.FINISHED, finished.phase)
        assertEquals(0, finished.winnerIdx)

        // Verify turn rotation skips eliminated seat 1 when bidding
        val mAlive = LiarsDiceEngine.Match(
            players = listOf("ARYR", "ARYK", "NIKK"),
            hands = listOf(listOf(3, 4), emptyList(), listOf(5, 6)),
            turnIdx = 0,
        )
        val afterBid = LiarsDiceEngine.placeBid(mAlive, LiarsDiceEngine.Bid(1, 3))!!
        assertEquals(2, afterBid.turnIdx)
    }

    @Test
    fun spotOnCanWinImmediatelyWhenAllOthersAreOnLastDie() {
        val m = LiarsDiceEngine.Match(
            players = listOf("ARYR", "ARYK", "NIKK"),
            hands = listOf(listOf(5), listOf(3), listOf(1, 5)),
            turnIdx = 2, // NIKK calls SPOT ON on 3x5 -> 5 + 1(wild) + 5 = 3!
            bidderIdx = 1,
            currentBid = LiarsDiceEngine.Bid(3, 5),
            wildOnes = true,
        )
        val after = LiarsDiceEngine.callSpotOn(m, Random(7))!!
        assertEquals(2, after.lastReveal!!.winnerIdx)
        assertEquals(listOf(0, 1), after.lastReveal!!.eliminatedNow)
        assertEquals(listOf(0, 0, 2), after.lastReveal!!.diceAfter)
    }

    @Test
    fun palificoActivatesOnceDisablesWildsAndLocksFace() {
        val m = LiarsDiceEngine.Match(
            players = listOf("ARYR", "ARYK"),
            hands = listOf(listOf(2, 3), listOf(4, 5)),
            turnIdx = 1,
            bidderIdx = 0,
            currentBid = LiarsDiceEngine.Bid(3, 6),
            wildOnes = true,
            palificoEnabled = true,
        )
        val reveal = LiarsDiceEngine.callLiar(m, Random(5))!!
        assertEquals(listOf(1, 2), reveal.lastReveal!!.diceAfter)
        val palRound = LiarsDiceEngine.nextRound(reveal, Random(9))
        assertTrue(palRound.palificoActive)
        assertFalse(palRound.wildOnesActive)
        assertTrue(0 in palRound.palificoTriggered)

        val opened = LiarsDiceEngine.placeBid(palRound, LiarsDiceEngine.Bid(1, 3))!!
        assertEquals(listOf(3), LiarsDiceEngine.allowedFaces(opened))
        assertFalse(LiarsDiceEngine.isLegalBid(opened, LiarsDiceEngine.Bid(1, 4)))
        assertFalse(LiarsDiceEngine.isLegalBid(opened, LiarsDiceEngine.Bid(2, 4)))
        assertTrue(LiarsDiceEngine.isLegalBid(opened, LiarsDiceEngine.Bid(2, 3)))
    }

    @Test
    fun handsBidRevealAndMatchEncodeDecodeRoundTrip() {
        val hands = listOf(listOf(1, 2, 3, 4, 5), emptyList(), listOf(2, 6))
        assertEquals("12345|-|26", LiarsDiceEngine.encodeHands(hands))
        assertEquals(hands, LiarsDiceEngine.decodeHands("12345|-|26", 3))
        assertEquals(listOf(emptyList<Int>(), emptyList()), LiarsDiceEngine.decodeHands("", 2))

        val bid = LiarsDiceEngine.Bid(7, 5)
        assertEquals(bid, LiarsDiceEngine.decodeBid(LiarsDiceEngine.encodeBid(bid)))
        assertNull(LiarsDiceEngine.decodeBid("bad"))

        val m0 = LiarsDiceEngine.newMatch(listOf("ARYR", "ARYK", "NIKK"), wildOnes = true, rng = Random(11))
        val m1 = LiarsDiceEngine.placeBid(m0, LiarsDiceEngine.Bid(3, 4))!!
        val m2 = LiarsDiceEngine.callLiar(m1, Random(11))!!

        val encoded = LiarsDiceEngine.encodeMatch(m2)
        // Simulate Firestore returning Long for integer fields
        val firestoreLike = encoded.mapValues { (_, v) ->
            when (v) {
                is Int -> v.toLong()
                is List<*> -> v.map { item -> if (item is Int) item.toLong() else item }
                else -> v
            }
        }
        val decoded = LiarsDiceEngine.decodeMatch(firestoreLike)
        assertNotNull(decoded)
        assertEquals(m2.players, decoded!!.players)
        assertEquals(m2.hands, decoded.hands)
        assertEquals(m2.currentBid, decoded.currentBid)
        assertEquals(m2.phase, decoded.phase)
        assertEquals(m2.lastReveal, decoded.lastReveal)
        assertEquals(m2.wildOnes, decoded.wildOnes)
        assertEquals(m2.palificoEnabled, decoded.palificoEnabled)
        assertNull(LiarsDiceEngine.decodeMatch(mapOf("players" to listOf("ONLY_ONE"))))
    }

    @Test
    fun botCallsLiarOnImpossibleOrMaxedBidsAndFinishesFullMatchesLegally() {
        // Impossible bid -> bot must call LIAR!
        val impossible = LiarsDiceEngine.Match(
            players = listOf("ARYR", "BOT1"),
            hands = listOf(listOf(2, 2, 2, 2, 2), listOf(3, 4, 5, 6, 6)),
            turnIdx = 1,
            bidderIdx = 0,
            currentBid = LiarsDiceEngine.Bid(9, 2), // bot holds 0 matching dice and only 5 unknown
            wildOnes = true,
            botSeats = setOf(1),
        )
        assertEquals(LiarsDiceEngine.Action.CallLiar, LiarsDiceEngine.pickBotAction(impossible, Random(1)))

        // Maxed out table -> bot calls LIAR or SPOT ON (never illegal raise)
        val maxed = LiarsDiceEngine.Match(
            players = listOf("ARYR", "BOT1"),
            hands = listOf(listOf(6, 6), listOf(6)),
            turnIdx = 1,
            bidderIdx = 0,
            currentBid = LiarsDiceEngine.Bid(3, 6),
            botSeats = setOf(1),
        )
        val maxedAct = LiarsDiceEngine.pickBotAction(maxed, Random(2))
        assertTrue(maxedAct == LiarsDiceEngine.Action.CallLiar || maxedAct == LiarsDiceEngine.Action.CallSpotOn)

        // Full simulated 5-player bot match must stay strictly legal and terminate with a winner
        val rng = Random(2026)
        var match = LiarsDiceEngine.newMatch(
            players = listOf("ARYR", "ARYK", "NIKK", "AYUR", "ANON"),
            wildOnes = true,
            palificoEnabled = true,
            botSeats = setOf(0, 1, 2, 3, 4),
            rng = rng,
        )
        var steps = 0
        while (match.phase != LiarsDiceEngine.Phase.FINISHED && steps < 400) {
            steps++
            if (match.phase == LiarsDiceEngine.Phase.BIDDING) {
                val act = LiarsDiceEngine.pickBotAction(match, rng)
                assertNotNull(act)
                val next = LiarsDiceEngine.applyAction(match, act!!, rng)
                assertNotNull("Bot produced illegal action: $act on $match", next)
                match = next!!
            } else {
                match = LiarsDiceEngine.nextRound(match, rng)
            }
        }
        assertEquals(LiarsDiceEngine.Phase.FINISHED, match.phase)
        assertNotNull(match.winnerIdx)
    }
}
