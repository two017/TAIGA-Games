package app.taiga.games

import app.taiga.games.BlackjackEngine.Card
import app.taiga.games.BlackjackEngine.Hand
import app.taiga.games.BlackjackEngine.Outcome
import app.taiga.games.BlackjackEngine.Phase
import app.taiga.games.BlackjackEngine.Rank
import app.taiga.games.BlackjackEngine.Seat
import app.taiga.games.BlackjackEngine.Suit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class BlackjackEngineTest {

    private fun c(rank: Rank, suit: Suit = Suit.SPADES) = Card(suit, rank)

    private fun scriptedShoe(vararg cards: Card): List<Card> {
        val minSize = BlackjackEngine.reshuffleThreshold(1) + 4
        val list = cards.toMutableList()
        while (list.size < minSize) list.add(c(Rank.TWO, Suit.CLUBS))
        return list
    }

    @Test
    fun shoeCountsMatchDeckSelection() {
        val oneDeck = BlackjackEngine.buildShoe(deckCount = 1, rng = Random(7))
        assertEquals(52, oneDeck.size)
        assertEquals(52, oneDeck.toSet().size)

        val twoDeck = BlackjackEngine.buildShoe(deckCount = 2, rng = Random(7))
        assertEquals(104, twoDeck.size)
        assertEquals(52, twoDeck.toSet().size)
        val counts = twoDeck.groupingBy { it }.eachCount()
        assertTrue(counts.values.all { it == 2 })
    }

    @Test
    fun softAndHardAceEvaluation() {
        val soft17 = BlackjackEngine.evaluateCards(listOf(c(Rank.ACE), c(Rank.SIX)))
        assertEquals(17, soft17.total)
        assertTrue(soft17.isSoft)
        assertFalse(soft17.isBust)
        assertFalse(soft17.isNaturalBlackjack)

        val hard17 = BlackjackEngine.evaluateCards(listOf(c(Rank.ACE), c(Rank.SIX), c(Rank.KING)))
        assertEquals(17, hard17.total)
        assertFalse(hard17.isSoft)
        assertFalse(hard17.isBust)

        val pairAces = BlackjackEngine.evaluateCards(listOf(c(Rank.ACE), c(Rank.ACE, Suit.HEARTS)))
        assertEquals(12, pairAces.total)
        assertTrue(pairAces.isSoft)

        val soft21ThreeCards = BlackjackEngine.evaluateCards(listOf(c(Rank.ACE), c(Rank.ACE, Suit.HEARTS), c(Rank.NINE)))
        assertEquals(21, soft21ThreeCards.total)
        assertTrue(soft21ThreeCards.isSoft)
        assertFalse(soft21ThreeCards.isNaturalBlackjack)

        val hard21FourCards = BlackjackEngine.evaluateCards(
            listOf(c(Rank.ACE), c(Rank.ACE, Suit.HEARTS), c(Rank.NINE), c(Rank.KING)),
        )
        assertEquals(21, hard21FourCards.total)
        assertFalse(hard21FourCards.isSoft)
        assertFalse(hard21FourCards.isBust)

        val bust = BlackjackEngine.evaluateCards(listOf(c(Rank.KING), c(Rank.QUEEN), c(Rank.TWO)))
        assertEquals(22, bust.total)
        assertFalse(bust.isSoft)
        assertTrue(bust.isBust)
    }

    @Test
    fun naturalBlackjackDetectionAndThreeToTwoPayout() {
        val nat = BlackjackEngine.evaluateCards(listOf(c(Rank.ACE), c(Rank.JACK)))
        assertTrue(nat.isNaturalBlackjack)
        assertEquals(21, nat.total)

        val split21 = BlackjackEngine.evaluateCards(listOf(c(Rank.ACE), c(Rank.KING)), fromSplit = true)
        assertFalse(split21.isNaturalBlackjack)
        assertEquals(21, split21.total)

        val threeCard21 = BlackjackEngine.evaluateCards(listOf(c(Rank.SEVEN), c(Rank.SEVEN, Suit.HEARTS), c(Rank.SEVEN, Suit.CLUBS)))
        assertFalse(threeCard21.isNaturalBlackjack)

        // Exact 3:2 total payouts (original bet + profit)
        assertEquals(25, BlackjackEngine.blackjackPayout(10))
        assertEquals(62, BlackjackEngine.blackjackPayout(25))
        assertEquals(125, BlackjackEngine.blackjackPayout(50))
        assertEquals(250, BlackjackEngine.blackjackPayout(100))

        // Deal player natural BJ (A, K) vs dealer (9, 8) -> resolves immediately with 3:2!
        val shoe = scriptedShoe(
            c(Rank.ACE, Suit.SPADES),   // P0 c1
            c(Rank.NINE, Suit.CLUBS),   // D c1
            c(Rank.KING, Suit.HEARTS),  // P0 c2
            c(Rank.EIGHT, Suit.DIAMONDS), // D c2
            c(Rank.TWO, Suit.SPADES),
        )
        val m0 = BlackjackEngine.newMatch(listOf("ARYR"), deckCount = 1).copy(shoe = shoe)
        val m1 = BlackjackEngine.setPendingBet(m0, 0, 100)
        val dealt = BlackjackEngine.deal(m1)
        assertEquals(Phase.ROUND_OVER, dealt.phase)
        assertTrue(dealt.dealerRevealed)
        val hand = dealt.seats[0].hands[0]
        assertEquals(Outcome.BLACKJACK, hand.outcome)
        assertEquals(250, hand.payout)
        assertEquals(150, hand.net)
        assertEquals(650, dealt.seats[0].bankroll)
    }

    @Test
    fun bothNaturalBlackjackResultsInPush() {
        val shoe = scriptedShoe(
            c(Rank.ACE, Suit.SPADES),   // P0 c1
            c(Rank.ACE, Suit.HEARTS),   // D c1
            c(Rank.QUEEN, Suit.CLUBS),  // P0 c2
            c(Rank.KING, Suit.DIAMONDS), // D c2
        )
        val m0 = BlackjackEngine.newMatch(listOf("ARYR"), deckCount = 1).copy(shoe = shoe)
        val dealt = BlackjackEngine.deal(BlackjackEngine.setPendingBet(m0, 0, 50))
        assertEquals(Phase.ROUND_OVER, dealt.phase)
        assertEquals(Outcome.PUSH, dealt.seats[0].hands[0].outcome)
        assertEquals(50, dealt.seats[0].hands[0].payout)
        assertEquals(500, dealt.seats[0].bankroll)
    }

    @Test
    fun dealerNaturalBlackjackBeatsRegularHandImmediately() {
        val shoe = scriptedShoe(
            c(Rank.TEN, Suit.SPADES),   // P0 c1
            c(Rank.ACE, Suit.HEARTS),   // D c1
            c(Rank.TEN, Suit.CLUBS),    // P0 c2
            c(Rank.TEN, Suit.DIAMONDS), // D c2
        )
        val m0 = BlackjackEngine.newMatch(listOf("ARYR"), deckCount = 1).copy(shoe = shoe)
        val dealt = BlackjackEngine.deal(BlackjackEngine.setPendingBet(m0, 0, 50))
        assertEquals(Phase.ROUND_OVER, dealt.phase)
        assertEquals(Outcome.LOSE, dealt.seats[0].hands[0].outcome)
        assertEquals(450, dealt.seats[0].bankroll)
        assertEquals("DEALER BLACKJACK", dealt.lastEvent)
    }

    @Test
    fun hitBustEndsSoloRoundAndLossesBet() {
        val shoe = scriptedShoe(
            c(Rank.TEN, Suit.SPADES),   // P0 c1
            c(Rank.SIX, Suit.CLUBS),    // D c1
            c(Rank.SIX, Suit.HEARTS),   // P0 c2
            c(Rank.TEN, Suit.DIAMONDS), // D c2
            c(Rank.KING, Suit.CLUBS),   // Hit -> 26 bust!
        )
        val m0 = BlackjackEngine.newMatch(listOf("ARYR"), deckCount = 1).copy(shoe = shoe)
        val dealt = BlackjackEngine.deal(BlackjackEngine.setPendingBet(m0, 0, 50))
        assertEquals(Phase.PLAYING, dealt.phase)
        val after = BlackjackEngine.hit(dealt)
        assertEquals(Phase.ROUND_OVER, after.phase)
        assertEquals(Outcome.BUST, after.seats[0].hands[0].outcome)
        assertEquals(0, after.seats[0].hands[0].payout)
        assertEquals(450, after.seats[0].bankroll)
        assertEquals(2, after.dealerHand.size) // dealer didn't need to draw
    }

    @Test
    fun dealerStandsOnHardAndSoft17() {
        // Soft 17: A + 6 -> must stand!
        val mSoft = BlackjackEngine.Match(
            deckCount = 1,
            players = listOf("ARYR"),
            seats = listOf(
                Seat(
                    name = "ARYR",
                    bankroll = 450,
                    hands = listOf(Hand(cards = listOf(c(Rank.TEN), c(Rank.EIGHT)), bet = 50, stood = true)),
                    pendingBet = 50,
                    betLocked = true,
                ),
            ),
            shoe = listOf(c(Rank.THREE, Suit.HEARTS)), // would improve if dealer hit, must NOT be drawn
            dealerHand = listOf(c(Rank.ACE, Suit.SPADES), c(Rank.SIX, Suit.DIAMONDS)),
            dealerRevealed = true,
            phase = Phase.DEALER,
        )
        val resSoft = BlackjackEngine.dealerStep(mSoft)
        assertEquals(Phase.ROUND_OVER, resSoft.phase)
        assertEquals(2, resSoft.dealerHand.size)
        assertEquals(Outcome.WIN, resSoft.seats[0].hands[0].outcome)
        assertEquals(550, resSoft.seats[0].bankroll)

        // Hard 16: 10 + 6 -> must hit!
        val m16 = mSoft.copy(
            dealerHand = listOf(c(Rank.TEN, Suit.SPADES), c(Rank.SIX, Suit.DIAMONDS)),
            shoe = listOf(c(Rank.FIVE, Suit.HEARTS)), // draws to 21
        )
        val res16 = BlackjackEngine.dealerStep(m16)
        assertEquals(Phase.ROUND_OVER, res16.phase)
        assertEquals(3, res16.dealerHand.size)
        assertEquals(21, BlackjackEngine.evaluateCards(res16.dealerHand).total)
        assertEquals(Outcome.LOSE, res16.seats[0].hands[0].outcome)
    }

    @Test
    fun dealerBustPaysSurvivingPlayers() {
        val m = BlackjackEngine.Match(
            deckCount = 1,
            players = listOf("ARYR"),
            seats = listOf(
                Seat(
                    name = "ARYR",
                    bankroll = 475,
                    hands = listOf(Hand(cards = listOf(c(Rank.SEVEN), c(Rank.FIVE)), bet = 25, stood = true)),
                    pendingBet = 25,
                    betLocked = true,
                ),
            ),
            shoe = listOf(c(Rank.NINE, Suit.HEARTS)), // 15 + 9 = 24 bust
            dealerHand = listOf(c(Rank.TEN), c(Rank.FIVE)),
            dealerRevealed = true,
            phase = Phase.DEALER,
        )
        val res = BlackjackEngine.resolveDealer(m)
        assertEquals(Phase.ROUND_OVER, res.phase)
        assertEquals(Outcome.WIN, res.seats[0].hands[0].outcome)
        assertEquals(50, res.seats[0].hands[0].payout)
        assertEquals(525, res.seats[0].bankroll)
        assertEquals("DEALER BUST", res.lastEvent)
    }

    @Test
    fun pushOnEqualTotalsReturnsBet() {
        val shoe = scriptedShoe(
            c(Rank.TEN, Suit.SPADES),   // P0 c1
            c(Rank.NINE, Suit.CLUBS),   // D c1
            c(Rank.EIGHT, Suit.HEARTS), // P0 c2 (18)
            c(Rank.NINE, Suit.DIAMONDS), // D c2 (18)
        )
        val m0 = BlackjackEngine.newMatch(listOf("ARYR"), deckCount = 1).copy(shoe = shoe)
        val dealt = BlackjackEngine.deal(BlackjackEngine.setPendingBet(m0, 0, 50))
        val stood = BlackjackEngine.stand(dealt)
        val done = BlackjackEngine.resolveDealer(stood)
        assertEquals(Phase.ROUND_OVER, done.phase)
        assertEquals(Outcome.PUSH, done.seats[0].hands[0].outcome)
        assertEquals(50, done.seats[0].hands[0].payout)
        assertEquals(0, done.seats[0].hands[0].net)
        assertEquals(500, done.seats[0].bankroll)
    }

    @Test
    fun doubleDownDoublesBetDrawsOneCardAndStands() {
        val shoe = scriptedShoe(
            c(Rank.FIVE, Suit.SPADES),   // P0 c1
            c(Rank.SEVEN, Suit.CLUBS),   // D c1
            c(Rank.SIX, Suit.HEARTS),    // P0 c2 (11)
            c(Rank.TEN, Suit.DIAMONDS),  // D c2 (17)
            c(Rank.NINE, Suit.CLUBS),    // Double draw -> 20
        )
        val m0 = BlackjackEngine.newMatch(listOf("ARYR"), deckCount = 1).copy(shoe = shoe)
        val dealt = BlackjackEngine.deal(BlackjackEngine.setPendingBet(m0, 0, 50))
        assertTrue(BlackjackEngine.canDouble(dealt))
        val doubled = BlackjackEngine.doubleDown(dealt)
        assertEquals(Phase.DEALER, doubled.phase)
        assertEquals(100, doubled.seats[0].hands[0].bet)
        assertEquals(3, doubled.seats[0].hands[0].cards.size)
        assertTrue(doubled.seats[0].hands[0].doubled)
        assertEquals(400, doubled.seats[0].bankroll)

        val done = BlackjackEngine.resolveDealer(doubled)
        assertEquals(Phase.ROUND_OVER, done.phase)
        assertEquals(Outcome.WIN, done.seats[0].hands[0].outcome)
        assertEquals(200, done.seats[0].hands[0].payout)
        assertEquals(600, done.seats[0].bankroll)
    }

    @Test
    fun cannotDoubleOrSplitWithoutFundsOrInvalidHand() {
        val m = BlackjackEngine.Match(
            deckCount = 1,
            players = listOf("ARYR"),
            seats = listOf(
                Seat(
                    name = "ARYR",
                    bankroll = 20, // less than bet 50
                    hands = listOf(Hand(cards = listOf(c(Rank.EIGHT), c(Rank.EIGHT, Suit.HEARTS)), bet = 50)),
                ),
            ),
            shoe = listOf(c(Rank.TWO)),
            dealerHand = listOf(c(Rank.NINE), c(Rank.SEVEN)),
            phase = Phase.PLAYING,
        )
        assertFalse(BlackjackEngine.canDouble(m))
        assertFalse(BlackjackEngine.canSplit(m))
    }

    @Test
    fun splitPairsAndSplitAcesWorkProperly() {
        // Split 8s -> play both hands independently
        val shoe = scriptedShoe(
            c(Rank.EIGHT, Suit.SPADES),   // P0 c1
            c(Rank.SEVEN, Suit.CLUBS),    // D c1
            c(Rank.EIGHT, Suit.HEARTS),   // P0 c2
            c(Rank.TEN, Suit.DIAMONDS),   // D c2 (17)
            c(Rank.TEN, Suit.CLUBS),      // Split hand 0 draw -> 18
            c(Rank.SIX, Suit.DIAMONDS),   // Split hand 1 draw -> 14
            c(Rank.SEVEN, Suit.SPADES),   // Hit on hand 1 -> 21
        )
        val m0 = BlackjackEngine.newMatch(listOf("ARYR"), deckCount = 1).copy(shoe = shoe)
        val dealt = BlackjackEngine.deal(BlackjackEngine.setPendingBet(m0, 0, 50))
        assertTrue(BlackjackEngine.canSplit(dealt))
        val split = BlackjackEngine.split(dealt)
        assertEquals(Phase.PLAYING, split.phase)
        assertEquals(2, split.seats[0].hands.size)
        assertEquals(400, split.seats[0].bankroll) // deducted second 50
        assertFalse(BlackjackEngine.canSplit(split)) // only 1 split per seat

        // Stand hand 0 (18) -> advances to hand 1 (14)
        val afterH0 = BlackjackEngine.stand(split)
        assertEquals(Phase.PLAYING, afterH0.phase)
        assertEquals(1, afterH0.activeHandIdx)

        // Hit hand 1 (14 + 7 = 21) -> auto-stands -> dealer turn
        val afterH1 = BlackjackEngine.hit(afterH0)
        assertEquals(Phase.DEALER, afterH1.phase)
        val done = BlackjackEngine.resolveDealer(afterH1)
        assertEquals(Outcome.WIN, done.seats[0].hands[0].outcome)
        assertEquals(Outcome.WIN, done.seats[0].hands[1].outcome)
        assertEquals(600, done.seats[0].bankroll)

        // Split Aces: each gets 1 card and auto-stands; A+K is 21 (2x payout), NOT natural BJ (3:2)!
        val aceShoe = scriptedShoe(
            c(Rank.ACE, Suit.SPADES),
            c(Rank.SEVEN, Suit.CLUBS),
            c(Rank.ACE, Suit.HEARTS),
            c(Rank.TEN, Suit.DIAMONDS), // Dealer 17
            c(Rank.KING, Suit.CLUBS),   // Hand 0 -> 21 (from split -> WIN 2x, NOT BJ 3:2)
            c(Rank.FIVE, Suit.DIAMONDS), // Hand 1 -> 16 (LOSE)
        )
        val a0 = BlackjackEngine.newMatch(listOf("ARYR"), deckCount = 1).copy(shoe = aceShoe)
        val aDealt = BlackjackEngine.deal(BlackjackEngine.setPendingBet(a0, 0, 50))
        val aSplit = BlackjackEngine.split(aDealt)
        assertEquals(Phase.DEALER, aSplit.phase)
        val aDone = BlackjackEngine.resolveDealer(aSplit)
        assertEquals(Outcome.WIN, aDone.seats[0].hands[0].outcome)
        assertEquals(100, aDone.seats[0].hands[0].payout)
        assertEquals(Outcome.LOSE, aDone.seats[0].hands[1].outcome)
        assertEquals(0, aDone.seats[0].hands[1].payout)
        assertEquals(500, aDone.seats[0].bankroll)
    }

    @Test
    fun multiPlayerTurnOrderAndBetting() {
        val shoe = scriptedShoe(
            c(Rank.TEN, Suit.SPADES),    // P0 c1
            c(Rank.NINE, Suit.SPADES),   // P1 c1
            c(Rank.SEVEN, Suit.CLUBS),   // D c1
            c(Rank.NINE, Suit.HEARTS),   // P0 c2 (19)
            c(Rank.SEVEN, Suit.HEARTS),  // P1 c2 (16)
            c(Rank.TEN, Suit.DIAMONDS),  // D c2 (17)
        )
        val m0 = BlackjackEngine.newMatch(listOf("ARYR", "ARYK"), deckCount = 1).copy(shoe = shoe)
        val b0 = BlackjackEngine.lockBet(BlackjackEngine.setPendingBet(m0, 0, 50), 0)
        assertEquals(Phase.BETTING, b0.phase)
        assertEquals(1, b0.activeSeatIdx)
        val b1 = BlackjackEngine.lockBet(BlackjackEngine.setPendingBet(b0, 1, 25), 1)
        assertEquals(Phase.PLAYING, b1.phase)
        assertEquals(0, b1.activeSeatIdx)

        val p0Done = BlackjackEngine.stand(b1)
        assertEquals(Phase.PLAYING, p0Done.phase)
        assertEquals(1, p0Done.activeSeatIdx)

        val p1Done = BlackjackEngine.stand(p0Done)
        assertEquals(Phase.DEALER, p1Done.phase)

        val done = BlackjackEngine.resolveDealer(p1Done)
        assertEquals(Phase.ROUND_OVER, done.phase)
        assertEquals(Outcome.WIN, done.seats[0].hands[0].outcome)
        assertEquals(550, done.seats[0].bankroll)
        assertEquals(Outcome.LOSE, done.seats[1].hands[0].outcome)
        assertEquals(475, done.seats[1].bankroll)
        assertTrue(done.roundSummary.contains("ARYR +50"))
        assertTrue(done.roundSummary.contains("ARYK -25"))
    }

    @Test
    fun bettingHelpersAndRebuy() {
        val m0 = BlackjackEngine.newMatch(listOf("ARYR"), deckCount = 2)
        val m1 = BlackjackEngine.clearBet(m0, 0)
        assertEquals(0, m1.seats[0].pendingBet)
        val m2 = BlackjackEngine.addBet(m1, 0, 100)
        assertEquals(100, m2.seats[0].pendingBet)
        val m3 = BlackjackEngine.addBet(m2, 0, 999)
        assertEquals(500, m3.seats[0].pendingBet) // clamped to bankroll

        val broke = m0.copy(seats = listOf(Seat("ARYR", bankroll = 0, pendingBet = 0)))
        val rebought = BlackjackEngine.rebuy(broke, 0)
        assertEquals(500, rebought.seats[0].bankroll)
        assertEquals(25, rebought.seats[0].pendingBet)
    }

    @Test
    fun encodeDecodeAndFirestoreRoundTrip() {
        // Card encode/decode
        for (s in Suit.entries) {
            for (r in Rank.entries) {
                val card = Card(s, r)
                assertEquals(card, Card.decode(card.encode()))
            }
        }
        assertNull(Card.decode("ZZ"))
        assertNull(Card.decode("A"))

        // Full match round-trip including split hands
        val m0 = BlackjackEngine.newMatch(listOf("ARYR", "ARYK"), deckCount = 2, rng = Random(42))
        val m1 = BlackjackEngine.deal(m0, rng = Random(42)).copy(
            seats = listOf(
                Seat(
                    name = "ARYR",
                    bankroll = 425,
                    pendingBet = 50,
                    betLocked = true,
                    lastNet = 75,
                    hands = listOf(
                        Hand(listOf(c(Rank.EIGHT, Suit.SPADES), c(Rank.TEN, Suit.HEARTS)), bet = 50, stood = true, fromSplit = true, outcome = Outcome.WIN, payout = 100),
                        Hand(listOf(c(Rank.EIGHT, Suit.CLUBS), c(Rank.ACE, Suit.DIAMONDS)), bet = 50, stood = false, doubled = false, fromSplit = true),
                    ),
                ),
                Seat(
                    name = "ARYK",
                    bankroll = 475,
                    pendingBet = 25,
                    betLocked = true,
                    lastNet = -25,
                    hands = listOf(
                        Hand(listOf(c(Rank.TEN, Suit.CLUBS), c(Rank.FIVE, Suit.SPADES)), bet = 25, stood = true, doubled = true, outcome = Outcome.LOSE, payout = 0),
                    ),
                ),
            ),
            dealerHand = listOf(c(Rank.SEVEN, Suit.HEARTS), c(Rank.TEN, Suit.SPADES)),
            dealerRevealed = true,
            phase = Phase.PLAYING,
            activeSeatIdx = 0,
            activeHandIdx = 1,
            roundNumber = 4,
            lastEvent = "SPLIT",
            roundSummary = "ARYR +75  ARYK -25",
            lastActionSeq = 12,
        )

        val encoded = BlackjackEngine.encodeMatch(m1)
        val decoded = BlackjackEngine.decodeMatch(encoded)
        assertNotNull(decoded)
        assertEquals(m1, decoded)

        val fsMap = BlackjackEngine.toFirestoreMap(m1, host = "ARYR", status = "open", at = 123456L)
        assertEquals("ARYR", fsMap["host"])
        assertEquals(listOf("ARYR", "ARYK"), fsMap["players"])
        assertEquals(m1, BlackjackEngine.fromFirestoreMap(fsMap))
    }

    @Test
    fun nextRoundReshufflesLowShoe() {
        val m0 = BlackjackEngine.newMatch(listOf("ARYR"), deckCount = 2).copy(
            phase = Phase.ROUND_OVER,
            shoe = listOf(c(Rank.TWO), c(Rank.THREE)), // below 26 cut threshold
        )
        val next = BlackjackEngine.nextRound(m0, rng = Random(99))
        assertEquals(Phase.BETTING, next.phase)
        assertEquals(2, next.roundNumber)
        assertEquals(104, next.shoe.size)
    }
}
