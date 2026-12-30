package app.taiga.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HighLowEngineTest {

    @Test
    fun standardDeckHas52UniqueCards() {
        val deck = HighLowEngine.standardDeck()
        assertEquals(52, deck.size)
        assertEquals(52, deck.toSet().size)
        assertEquals(13, deck.count { it.suit == HighLowEngine.Suit.SPADES })
        assertEquals(13, deck.count { it.suit == HighLowEngine.Suit.HEARTS })
        assertEquals(13, deck.count { it.suit == HighLowEngine.Suit.DIAMONDS })
        assertEquals(13, deck.count { it.suit == HighLowEngine.Suit.CLUBS })
        assertTrue(HighLowEngine.Card(14, HighLowEngine.Suit.HEARTS).isOrange)
        assertTrue(HighLowEngine.Card(7, HighLowEngine.Suit.DIAMONDS).isOrange)
        assertFalse(HighLowEngine.Card(14, HighLowEngine.Suit.SPADES).isOrange)
        assertFalse(HighLowEngine.Card(2, HighLowEngine.Suit.CLUBS).isOrange)
    }

    @Test
    fun dailySeedIsDeterministicAcrossRunsAndDiffersByDate() {
        val a = HighLowEngine.newDaily("2026-12-30")
        val b = HighLowEngine.newDaily("2026-12-30")
        val c = HighLowEngine.newDaily("2026-12-31")

        assertEquals(a.seed, b.seed)
        assertEquals(a.deck, b.deck)
        assertEquals(52, a.deck.size)
        assertEquals(52, a.deck.toSet().size)
        assertNotEquals(a.seed, c.seed)
        assertNotEquals(a.deck, c.deck)
        assertEquals(4, HighLowEngine.seedBadge(a.seed).length)
    }

    @Test
    fun higherLowerAndTiePushRulesWorkCorrectly() {
        val deck = listOf(
            HighLowEngine.Card(7, HighLowEngine.Suit.CLUBS),
            HighLowEngine.Card(10, HighLowEngine.Suit.HEARTS),   // HIGHER -> CORRECT (streak 1)
            HighLowEngine.Card(10, HighLowEngine.Suit.SPADES),   // tie -> PUSH (streak stays 1)
            HighLowEngine.Card(4, HighLowEngine.Suit.DIAMONDS),  // LOWER -> CORRECT (streak 2)
            HighLowEngine.Card(14, HighLowEngine.Suit.SPADES),   // HIGHER -> CORRECT (streak 3, Ace high)
            HighLowEngine.Card(2, HighLowEngine.Suit.CLUBS),     // LOWER -> CORRECT (streak 4, CLEARED)
        )
        var s = HighLowEngine.fromDeck(deck)

        val r1 = HighLowEngine.predict(s, HighLowEngine.Guess.HIGHER)!!
        assertEquals(HighLowEngine.GuessOutcome.CORRECT, r1.outcome)
        assertEquals(1, r1.state.streak)
        assertEquals(1, r1.state.correctCount)
        assertEquals(2, r1.state.cardsSeen)
        s = r1.state

        val r2 = HighLowEngine.predict(s, HighLowEngine.Guess.LOWER)!!
        assertEquals(HighLowEngine.GuessOutcome.PUSH, r2.outcome)
        assertEquals(1, r2.state.streak)
        assertEquals(1, r2.state.pushCount)
        assertEquals(3, r2.state.cardsSeen)
        assertEquals(HighLowEngine.Status.PLAYING, r2.state.status)
        s = r2.state

        val r3 = HighLowEngine.predict(s, HighLowEngine.Guess.LOWER)!!
        assertEquals(HighLowEngine.GuessOutcome.CORRECT, r3.outcome)
        assertEquals(2, r3.state.streak)
        s = r3.state

        val r4 = HighLowEngine.predict(s, HighLowEngine.Guess.HIGHER)!!
        assertEquals(HighLowEngine.GuessOutcome.CORRECT, r4.outcome)
        assertEquals(3, r4.state.streak)
        s = r4.state

        val r5 = HighLowEngine.predict(s, HighLowEngine.Guess.LOWER)!!
        assertEquals(HighLowEngine.GuessOutcome.CORRECT, r5.outcome)
        assertEquals(4, r5.state.streak)
        assertEquals(HighLowEngine.Status.CLEARED, r5.state.status)
        assertTrue(r5.state.isOver)
    }

    @Test
    fun bustEndsRunAndRevealsBustCardAndRejectsFurtherGuesses() {
        val deck = listOf(
            HighLowEngine.Card(5, HighLowEngine.Suit.CLUBS),
            HighLowEngine.Card(9, HighLowEngine.Suit.HEARTS),
            HighLowEngine.Card(3, HighLowEngine.Suit.SPADES),
            HighLowEngine.Card(12, HighLowEngine.Suit.DIAMONDS),
        )
        val start = HighLowEngine.fromDeck(deck)
        val hit = HighLowEngine.predict(start, HighLowEngine.Guess.HIGHER)!!
        assertEquals(1, hit.state.streak)

        val bust = HighLowEngine.predict(hit.state, HighLowEngine.Guess.HIGHER)!!
        assertEquals(HighLowEngine.GuessOutcome.BUST, bust.outcome)
        assertEquals(HighLowEngine.Status.BUSTED, bust.state.status)
        assertEquals(1, bust.state.streak) // preserves achieved streak
        assertEquals(HighLowEngine.Card(3, HighLowEngine.Suit.SPADES), bust.state.currentCard)
        assertEquals(3, bust.state.cardsSeen)
        assertTrue(bust.state.isOver)

        assertNull(HighLowEngine.predict(bust.state, HighLowEngine.Guess.HIGHER))
        assertNull(HighLowEngine.cashOut(bust.state))
    }

    @Test
    fun probabilitiesReflectExactRemainingCardsAndSumToAtMostOne() {
        var s = HighLowEngine.newDaily("2026-12-30")
        val p0 = HighLowEngine.probabilities(s)
        assertEquals(51, p0.total)
        assertEquals(51, p0.hiCount + p0.loCount + p0.tieCount)
        assertTrue(p0.pHigher + p0.pLower <= 1.0 + 1e-9)
        assertEquals(1.0, p0.pHigher + p0.pLower + p0.pTie, 1e-9)

        // Check extreme cards: Ace has zero higher, 2 has zero lower.
        val aceDeck = listOf(
            HighLowEngine.Card(14, HighLowEngine.Suit.SPADES),
            HighLowEngine.Card(14, HighLowEngine.Suit.HEARTS),
            HighLowEngine.Card(2, HighLowEngine.Suit.CLUBS),
            HighLowEngine.Card(7, HighLowEngine.Suit.DIAMONDS),
        )
        val pAce = HighLowEngine.probabilities(HighLowEngine.fromDeck(aceDeck))
        assertEquals(0, pAce.hiCount)
        assertEquals(1, pAce.tieCount)
        assertEquals(2, pAce.loCount)
        assertEquals(0.0, pAce.pHigher, 1e-9)
        assertTrue(pAce.pHigher + pAce.pLower <= 1.0 + 1e-9)

        val twoDeck = listOf(
            HighLowEngine.Card(2, HighLowEngine.Suit.CLUBS),
            HighLowEngine.Card(2, HighLowEngine.Suit.DIAMONDS),
            HighLowEngine.Card(9, HighLowEngine.Suit.SPADES),
        )
        val pTwo = HighLowEngine.probabilities(HighLowEngine.fromDeck(twoDeck))
        assertEquals(0, pTwo.loCount)
        assertEquals(1, pTwo.tieCount)
        assertEquals(1, pTwo.hiCount)
        assertEquals(0.5, pTwo.pHigher, 1e-9)
        assertEquals(0.5, pTwo.pTie, 1e-9)

        // Advance and verify total shrinks accurately
        val next = HighLowEngine.predict(s, HighLowEngine.Guess.HIGHER)
        assertNotNull(next)
        s = next!!.state
        if (!s.isOver) {
            val p1 = HighLowEngine.probabilities(s)
            assertEquals(50, p1.total)
            assertTrue(p1.pHigher + p1.pLower <= 1.0 + 1e-9)
        }
    }

    @Test
    fun deckExhaustionWinsOnFinalCardAndClassicNextShoePreservesStreak() {
        val deck = listOf(
            HighLowEngine.Card(2, HighLowEngine.Suit.CLUBS),
            HighLowEngine.Card(14, HighLowEngine.Suit.SPADES),
        )
        val start = HighLowEngine.fromDeck(deck, mode = HighLowEngine.Mode.CLASSIC)
        val cleared = HighLowEngine.predict(start, HighLowEngine.Guess.HIGHER)!!
        assertEquals(HighLowEngine.Status.CLEARED, cleared.state.status)
        assertEquals(1, cleared.state.streak)
        assertEquals(0, cleared.state.remainingCount)

        val pDone = HighLowEngine.probabilities(cleared.state)
        assertEquals(0, pDone.total)
        assertEquals(0.0, pDone.pHigher, 1e-9)
        assertEquals(0.0, pDone.pLower, 1e-9)

        val shoe2 = HighLowEngine.nextShoe(cleared.state, 9999L)
        assertEquals(HighLowEngine.Status.PLAYING, shoe2.status)
        assertEquals(2, shoe2.shoe)
        assertEquals(1, shoe2.streak)
        assertEquals(52, shoe2.deck.size)
        assertEquals(51, shoe2.remainingCount)
    }

    @Test
    fun cashOutRequiresAtLeastOneFlipAndBanksStreak() {
        val s0 = HighLowEngine.fromDeck(
            listOf(
                HighLowEngine.Card(4, HighLowEngine.Suit.CLUBS),
                HighLowEngine.Card(11, HighLowEngine.Suit.HEARTS),
                HighLowEngine.Card(3, HighLowEngine.Suit.SPADES),
            ),
        )
        assertFalse(s0.canCashOut)
        assertNull(HighLowEngine.cashOut(s0))

        val s1 = HighLowEngine.predict(s0, HighLowEngine.Guess.HIGHER)!!.state
        assertTrue(s1.canCashOut)
        val banked = HighLowEngine.cashOut(s1)!!
        assertEquals(HighLowEngine.Status.CASHED_OUT, banked.status)
        assertEquals(1, banked.streak)
        assertTrue(banked.isOver)
    }

    @Test
    fun cardAndDeckEncodeDecodeRoundTripsAndRejectsMalformedInput() {
        val deck = HighLowEngine.shuffledDeck(42L)
        val encoded = HighLowEngine.encodeDeck(deck)
        assertEquals(104, encoded.length)
        assertEquals(deck, HighLowEngine.decodeDeck(encoded))

        // Single card including 10 as both T and 10
        val tenHearts = HighLowEngine.Card(10, HighLowEngine.Suit.HEARTS)
        assertEquals("TH", HighLowEngine.encodeCard(tenHearts))
        assertEquals(tenHearts, HighLowEngine.decodeCard("TH"))
        assertEquals(tenHearts, HighLowEngine.decodeCard("10h"))
        assertEquals(
            HighLowEngine.Card(14, HighLowEngine.Suit.SPADES),
            HighLowEngine.decodeCard("as"),
        )

        // Malformed inputs fail safely
        assertNull(HighLowEngine.decodeCard(""))
        assertNull(HighLowEngine.decodeCard("1H"))
        assertNull(HighLowEngine.decodeCard("15S"))
        assertNull(HighLowEngine.decodeCard("AX"))
        assertTrue(HighLowEngine.decodeDeck("ABC").isEmpty())
        assertTrue(HighLowEngine.decodeDeck("AX2C").isEmpty())

        // Comma-separated tokens also decode cleanly
        val sample = listOf(
            HighLowEngine.Card(2, HighLowEngine.Suit.CLUBS),
            HighLowEngine.Card(10, HighLowEngine.Suit.DIAMONDS),
            HighLowEngine.Card(14, HighLowEngine.Suit.HEARTS),
        )
        assertEquals(sample, HighLowEngine.decodeDeck("2C,10D,AH"))
    }

    @Test
    fun dailyRankingAndPassAndPlayTieBreakWorkProperly() {
        assertTrue(HighLowEngine.isBetterDailyScore(0, 2, null, null))
        assertTrue(HighLowEngine.isBetterDailyScore(5, 7, 4, 10))
        assertTrue(HighLowEngine.isBetterDailyScore(5, 8, 5, 7))
        assertFalse(HighLowEngine.isBetterDailyScore(5, 7, 5, 7))
        assertFalse(HighLowEngine.isBetterDailyScore(4, 20, 5, 6))

        val results = listOf(
            HighLowEngine.PassPlayerResult("ARYR", streak = 5, cardsSeen = 7, pushes = 1, status = HighLowEngine.Status.BUSTED),
            HighLowEngine.PassPlayerResult("ARYK", streak = 5, cardsSeen = 8, pushes = 2, status = HighLowEngine.Status.BUSTED),
            HighLowEngine.PassPlayerResult("NIKK", streak = 5, cardsSeen = 8, pushes = 2, status = HighLowEngine.Status.CASHED_OUT),
            HighLowEngine.PassPlayerResult("AYUR", streak = 3, cardsSeen = 4, pushes = 0, status = HighLowEngine.Status.BUSTED),
        )
        val ranked = HighLowEngine.rankPassResults(results)
        assertEquals(listOf("ARYK", "NIKK", "ARYR", "AYUR"), ranked.map { it.player })
        assertEquals(listOf("ARYK", "NIKK"), HighLowEngine.passWinners(results))
    }
}
