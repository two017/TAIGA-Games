package app.taiga.games

import kotlin.random.Random

/**
 * Pure Kotlin Blackjack (21) engine — zero Android imports.
 *
 * Rules:
 * - 1- or 2-deck shoe (default 2 decks = 104 cards), auto-reshuffled at cut threshold.
 * - 1–4 players versus the Dealer.
 * - Standard Ace soft/hard evaluation; natural Blackjack pays 3:2.
 * - Hit, Stand, Double Down (2 cards, matching bet), Split pairs (1 split per seat; split Aces get 1 card each).
 * - Dealer peeks for natural Blackjack and stands on all 17 (including soft 17).
 * - Start bankroll 500 chips, bet pills 10 / 25 / 50 / 100.
 */
object BlackjackEngine {

    const val START_BANKROLL = 500
    const val MIN_BET = 10
    const val MAX_PLAYERS = 4
    val BET_CHIPS = listOf(10, 25, 50, 100)

    enum class Suit(val code: Char) {
        SPADES('S'),
        HEARTS('H'),
        DIAMONDS('D'),
        CLUBS('C');

        val isOrange: Boolean get() = this == HEARTS || this == DIAMONDS

        companion object {
            fun fromCode(c: Char): Suit? = entries.firstOrNull { it.code == c.uppercaseChar() }
        }
    }

    enum class Rank(val code: Char, val baseValue: Int, val label: String) {
        ACE('A', 11, "A"),
        TWO('2', 2, "2"),
        THREE('3', 3, "3"),
        FOUR('4', 4, "4"),
        FIVE('5', 5, "5"),
        SIX('6', 6, "6"),
        SEVEN('7', 7, "7"),
        EIGHT('8', 8, "8"),
        NINE('9', 9, "9"),
        TEN('T', 10, "10"),
        JACK('J', 10, "J"),
        QUEEN('Q', 10, "Q"),
        KING('K', 10, "K");

        companion object {
            fun fromCode(c: Char): Rank? = entries.firstOrNull { it.code == c.uppercaseChar() }
        }
    }

    data class Card(val suit: Suit, val rank: Rank) {
        fun encode(): String = "${rank.code}${suit.code}"

        companion object {
            fun decode(raw: String): Card? {
                val s = raw.trim()
                if (s.length != 2) return null
                val r = Rank.fromCode(s[0]) ?: return null
                val suit = Suit.fromCode(s[1]) ?: return null
                return Card(suit, r)
            }
        }
    }

    data class HandValue(
        val total: Int,
        val isSoft: Boolean,
        val isBust: Boolean,
        val isNaturalBlackjack: Boolean,
    )

    enum class Outcome { NONE, BLACKJACK, WIN, PUSH, LOSE, BUST }

    enum class Phase { BETTING, PLAYING, DEALER, ROUND_OVER }

    data class Hand(
        val cards: List<Card> = emptyList(),
        val bet: Int = 0,
        val stood: Boolean = false,
        val doubled: Boolean = false,
        val fromSplit: Boolean = false,
        val outcome: Outcome = Outcome.NONE,
        /** Total chips returned to bankroll when resolved (0 lose/bust, bet push, 2x win, bet + floor(bet*3/2) blackjack). */
        val payout: Int = 0,
    ) {
        val net: Int get() = if (outcome == Outcome.NONE) 0 else payout - bet
    }

    data class Seat(
        val name: String,
        val bankroll: Int = START_BANKROLL,
        val hands: List<Hand> = emptyList(),
        val pendingBet: Int = 25,
        val betLocked: Boolean = false,
        val lastNet: Int = 0,
    )

    data class Match(
        val deckCount: Int = 2,
        val players: List<String>,
        val seats: List<Seat>,
        val shoe: List<Card>,
        val dealerHand: List<Card> = emptyList(),
        val dealerRevealed: Boolean = false,
        val phase: Phase = Phase.BETTING,
        val activeSeatIdx: Int = 0,
        val activeHandIdx: Int = 0,
        val roundNumber: Int = 1,
        val lastEvent: String = "",
        val roundSummary: String = "",
        val lastActionSeq: Int = 0,
    ) {
        val activeSeat: Seat? get() = seats.getOrNull(activeSeatIdx)
        val activeHand: Hand? get() = activeSeat?.hands?.getOrNull(activeHandIdx)
        val totalShoeCards: Int get() = deckCount * 52
    }

    fun reshuffleThreshold(deckCount: Int): Int = if (deckCount <= 1) 14 else 26

    fun buildShoe(deckCount: Int = 2, rng: Random = Random.Default): List<Card> {
        val decks = deckCount.coerceIn(1, 2)
        val cards = ArrayList<Card>(decks * 52)
        repeat(decks) {
            for (suit in Suit.entries) {
                for (rank in Rank.entries) {
                    cards.add(Card(suit, rank))
                }
            }
        }
        cards.shuffle(rng)
        return cards
    }

    private fun drawOne(shoe: List<Card>, deckCount: Int, rng: Random): Pair<Card, List<Card>> {
        val source = if (shoe.isEmpty()) buildShoe(deckCount, rng) else shoe
        return source.first() to source.drop(1)
    }

    fun evaluateCards(cards: List<Card>, fromSplit: Boolean = false): HandValue {
        var total = 0
        var aces = 0
        for (c in cards) {
            total += c.rank.baseValue
            if (c.rank == Rank.ACE) aces++
        }
        while (total > 21 && aces > 0) {
            total -= 10
            aces--
        }
        val isBust = total > 21
        val isSoft = aces > 0 && !isBust
        val isNatural = !fromSplit && cards.size == 2 && total == 21
        return HandValue(
            total = total,
            isSoft = isSoft,
            isBust = isBust,
            isNaturalBlackjack = isNatural,
        )
    }

    fun evaluateHand(hand: Hand): HandValue = evaluateCards(hand.cards, hand.fromSplit)

    /** Natural Blackjack total payout (original bet returned + 3:2 profit). */
    fun blackjackPayout(bet: Int): Int = bet + (bet * 3) / 2

    fun newMatch(
        players: List<String>,
        deckCount: Int = 2,
        rng: Random = Random.Default,
    ): Match {
        val clean = players.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_PLAYERS)
            .ifEmpty { listOf("ARYR") }
        val decks = deckCount.coerceIn(1, 2)
        val seats = clean.map { name ->
            Seat(name = name, bankroll = START_BANKROLL, pendingBet = 25)
        }
        return Match(
            deckCount = decks,
            players = clean,
            seats = seats,
            shoe = buildShoe(decks, rng),
            phase = Phase.BETTING,
            lastEvent = "PLACE BET",
        )
    }

    fun addBet(m: Match, seatIdx: Int, chip: Int): Match {
        if (m.phase != Phase.BETTING) return m
        val seat = m.seats.getOrNull(seatIdx) ?: return m
        if (seat.bankroll <= 0 || chip <= 0) return m
        val nextBet = (seat.pendingBet + chip).coerceIn(0, seat.bankroll)
        val seats = m.seats.toMutableList()
        seats[seatIdx] = seat.copy(pendingBet = nextBet, betLocked = false)
        return m.copy(seats = seats, lastActionSeq = m.lastActionSeq + 1)
    }

    fun clearBet(m: Match, seatIdx: Int): Match {
        if (m.phase != Phase.BETTING) return m
        val seat = m.seats.getOrNull(seatIdx) ?: return m
        val seats = m.seats.toMutableList()
        seats[seatIdx] = seat.copy(pendingBet = 0, betLocked = false)
        return m.copy(seats = seats, lastActionSeq = m.lastActionSeq + 1)
    }

    fun setPendingBet(m: Match, seatIdx: Int, amount: Int): Match {
        if (m.phase != Phase.BETTING) return m
        val seat = m.seats.getOrNull(seatIdx) ?: return m
        val clamped = amount.coerceIn(0, seat.bankroll)
        val seats = m.seats.toMutableList()
        seats[seatIdx] = seat.copy(pendingBet = clamped, betLocked = false)
        return m.copy(seats = seats, lastActionSeq = m.lastActionSeq + 1)
    }

    fun rebuy(m: Match, seatIdx: Int, amount: Int = START_BANKROLL): Match {
        if (m.phase != Phase.BETTING && m.phase != Phase.ROUND_OVER) return m
        val seat = m.seats.getOrNull(seatIdx) ?: return m
        val newBank = seat.bankroll + amount.coerceAtLeast(MIN_BET)
        val seats = m.seats.toMutableList()
        seats[seatIdx] = seat.copy(
            bankroll = newBank,
            pendingBet = minOf(25, newBank),
            betLocked = false,
        )
        return m.copy(seats = seats, lastEvent = "${seat.name} REBUY", lastActionSeq = m.lastActionSeq + 1)
    }

    fun lockBet(m: Match, seatIdx: Int, rng: Random = Random.Default): Match {
        if (m.phase != Phase.BETTING) return m
        val seat = m.seats.getOrNull(seatIdx) ?: return m
        if (seat.bankroll <= 0) return m
        val bet = if (seat.pendingBet <= 0) minOf(MIN_BET, seat.bankroll) else seat.pendingBet.coerceAtMost(seat.bankroll)
        val seats = m.seats.toMutableList()
        seats[seatIdx] = seat.copy(pendingBet = bet, betLocked = true)
        val nextUnlocked = seats.indexOfFirst { it.bankroll > 0 && !it.betLocked }
        val updated = m.copy(
            seats = seats,
            activeSeatIdx = if (nextUnlocked >= 0) nextUnlocked else seatIdx,
            lastActionSeq = m.lastActionSeq + 1,
        )
        return if (nextUnlocked < 0) deal(updated, rng) else updated
    }

    fun deal(m: Match, rng: Random = Random.Default): Match {
        if (m.phase != Phase.BETTING) return m
        val hasFundedSeat = m.seats.any { it.bankroll > 0 }
        if (!hasFundedSeat) return m

        var shoe = if (m.shoe.size < reshuffleThreshold(m.deckCount)) buildShoe(m.deckCount, rng) else m.shoe
        val seats = m.seats.map { seat ->
            if (seat.bankroll <= 0) {
                seat.copy(hands = emptyList(), betLocked = true, lastNet = 0)
            } else {
                val bet = if (seat.pendingBet <= 0) minOf(MIN_BET, seat.bankroll) else seat.pendingBet.coerceAtMost(seat.bankroll)
                seat.copy(
                    bankroll = seat.bankroll - bet,
                    pendingBet = bet,
                    betLocked = true,
                    hands = listOf(Hand(cards = emptyList(), bet = bet)),
                    lastNet = 0,
                )
            }
        }.toMutableList()

        val dealerCards = mutableListOf<Card>()
        // Standard alternating two-pass deal
        repeat(2) {
            for (i in seats.indices) {
                if (seats[i].hands.isEmpty()) continue
                val (card, rest) = drawOne(shoe, m.deckCount, rng)
                shoe = rest
                val h = seats[i].hands[0]
                seats[i] = seats[i].copy(hands = listOf(h.copy(cards = h.cards + card)))
            }
            val (dc, rest) = drawOne(shoe, m.deckCount, rng)
            shoe = rest
            dealerCards.add(dc)
        }

        val dealerVal = evaluateCards(dealerCards)
        var dealt = m.copy(
            seats = seats,
            shoe = shoe,
            dealerHand = dealerCards,
            dealerRevealed = dealerVal.isNaturalBlackjack,
            phase = Phase.PLAYING,
            activeSeatIdx = 0,
            activeHandIdx = 0,
            lastEvent = if (dealerVal.isNaturalBlackjack) "DEALER BLACKJACK" else "YOUR TURN",
            roundSummary = "",
            lastActionSeq = m.lastActionSeq + 1,
        )

        if (dealerVal.isNaturalBlackjack) {
            return resolveAll(dealt, eventOverride = "DEALER BLACKJACK")
        }

        // Auto-stand natural player blackjacks
        val afterBj = dealt.seats.map { seat ->
            val hs = seat.hands.map { h ->
                if (evaluateHand(h).isNaturalBlackjack) h.copy(stood = true) else h
            }
            seat.copy(hands = hs)
        }
        val anyBj = afterBj.any { s -> s.hands.any { evaluateHand(it).isNaturalBlackjack } }
        dealt = dealt.copy(
            seats = afterBj,
            lastEvent = if (anyBj) "BLACKJACK" else "DEAL",
        )
        return advanceToNextPlayable(dealt, startSeat = 0, startHand = 0)
    }

    fun canHit(m: Match): Boolean {
        if (m.phase != Phase.PLAYING) return false
        val h = m.activeHand ?: return false
        val v = evaluateHand(h)
        return !h.stood && !v.isBust && v.total < 21
    }

    fun canStand(m: Match): Boolean {
        if (m.phase != Phase.PLAYING) return false
        val h = m.activeHand ?: return false
        return !h.stood
    }

    fun canDouble(m: Match): Boolean {
        if (m.phase != Phase.PLAYING) return false
        val seat = m.activeSeat ?: return false
        val h = m.activeHand ?: return false
        val v = evaluateHand(h)
        return !h.stood && !h.doubled && h.cards.size == 2 && !v.isBust && v.total < 21 && seat.bankroll >= h.bet
    }

    fun canSplit(m: Match): Boolean {
        if (m.phase != Phase.PLAYING) return false
        val seat = m.activeSeat ?: return false
        val h = m.activeHand ?: return false
        return seat.hands.size == 1 &&
            !h.stood &&
            h.cards.size == 2 &&
            h.cards[0].rank == h.cards[1].rank &&
            seat.bankroll >= h.bet
    }

    fun hit(m: Match, rng: Random = Random.Default): Match {
        if (!canHit(m)) return m
        val seat = m.seats[m.activeSeatIdx]
        val hand = seat.hands[m.activeHandIdx]
        val (card, shoe) = drawOne(m.shoe, m.deckCount, rng)
        val newCards = hand.cards + card
        val v = evaluateCards(newCards, hand.fromSplit)
        val updatedHand = when {
            v.isBust -> hand.copy(cards = newCards, stood = true, outcome = Outcome.BUST, payout = 0)
            v.total == 21 -> hand.copy(cards = newCards, stood = true)
            else -> hand.copy(cards = newCards)
        }
        val seats = m.seats.toMutableList()
        val hands = seat.hands.toMutableList()
        hands[m.activeHandIdx] = updatedHand
        seats[m.activeSeatIdx] = seat.copy(hands = hands)

        val event = when {
            v.isBust -> "BUST"
            v.total == 21 -> "21"
            else -> "HIT"
        }
        val updated = m.copy(
            seats = seats,
            shoe = shoe,
            lastEvent = event,
            lastActionSeq = m.lastActionSeq + 1,
        )
        return if (updatedHand.stood) advanceToNextPlayable(updated, m.activeSeatIdx, m.activeHandIdx + 1) else updated
    }

    fun stand(m: Match): Match {
        if (!canStand(m)) return m
        val seat = m.seats[m.activeSeatIdx]
        val hand = seat.hands[m.activeHandIdx]
        val seats = m.seats.toMutableList()
        val hands = seat.hands.toMutableList()
        hands[m.activeHandIdx] = hand.copy(stood = true)
        seats[m.activeSeatIdx] = seat.copy(hands = hands)
        val updated = m.copy(
            seats = seats,
            lastEvent = "STAND",
            lastActionSeq = m.lastActionSeq + 1,
        )
        return advanceToNextPlayable(updated, m.activeSeatIdx, m.activeHandIdx + 1)
    }

    fun doubleDown(m: Match, rng: Random = Random.Default): Match {
        if (!canDouble(m)) return m
        val seat = m.seats[m.activeSeatIdx]
        val hand = seat.hands[m.activeHandIdx]
        val (card, shoe) = drawOne(m.shoe, m.deckCount, rng)
        val newCards = hand.cards + card
        val v = evaluateCards(newCards, hand.fromSplit)
        val doubledBet = hand.bet * 2
        val updatedHand = hand.copy(
            cards = newCards,
            bet = doubledBet,
            doubled = true,
            stood = true,
            outcome = if (v.isBust) Outcome.BUST else Outcome.NONE,
            payout = 0,
        )
        val seats = m.seats.toMutableList()
        val hands = seat.hands.toMutableList()
        hands[m.activeHandIdx] = updatedHand
        seats[m.activeSeatIdx] = seat.copy(
            bankroll = seat.bankroll - hand.bet,
            hands = hands,
        )
        val updated = m.copy(
            seats = seats,
            shoe = shoe,
            lastEvent = if (v.isBust) "BUST" else "DOUBLE",
            lastActionSeq = m.lastActionSeq + 1,
        )
        return advanceToNextPlayable(updated, m.activeSeatIdx, m.activeHandIdx + 1)
    }

    fun split(m: Match, rng: Random = Random.Default): Match {
        if (!canSplit(m)) return m
        val seat = m.seats[m.activeSeatIdx]
        val hand = seat.hands[0]
        val isAces = hand.cards[0].rank == Rank.ACE
        val (c1, shoe1) = drawOne(m.shoe, m.deckCount, rng)
        val (c2, shoe2) = drawOne(shoe1, m.deckCount, rng)
        val cardsA = listOf(hand.cards[0], c1)
        val cardsB = listOf(hand.cards[1], c2)
        val valA = evaluateCards(cardsA, fromSplit = true)
        val valB = evaluateCards(cardsB, fromSplit = true)
        val handA = Hand(
            cards = cardsA,
            bet = hand.bet,
            stood = isAces || valA.total == 21,
            fromSplit = true,
        )
        val handB = Hand(
            cards = cardsB,
            bet = hand.bet,
            stood = isAces || valB.total == 21,
            fromSplit = true,
        )
        val seats = m.seats.toMutableList()
        seats[m.activeSeatIdx] = seat.copy(
            bankroll = seat.bankroll - hand.bet,
            hands = listOf(handA, handB),
        )
        val updated = m.copy(
            seats = seats,
            shoe = shoe2,
            lastEvent = if (isAces) "SPLIT ACES" else "SPLIT",
            lastActionSeq = m.lastActionSeq + 1,
        )
        return advanceToNextPlayable(updated, m.activeSeatIdx, 0)
    }

    private fun advanceToNextPlayable(m: Match, startSeat: Int, startHand: Int): Match {
        for (s in startSeat until m.seats.size) {
            val hStart = if (s == startSeat) startHand else 0
            val seat = m.seats[s]
            for (h in hStart until seat.hands.size) {
                val hand = seat.hands[h]
                if (!hand.stood && !evaluateHand(hand).isBust) {
                    return m.copy(
                        phase = Phase.PLAYING,
                        activeSeatIdx = s,
                        activeHandIdx = h,
                    )
                }
            }
        }
        // All player hands finished. Dealer only needs to draw if at least one non-BJ, non-bust hand remains.
        val needsDealer = m.seats.any { seat ->
            seat.hands.any { h ->
                val v = evaluateHand(h)
                !v.isBust && !v.isNaturalBlackjack
            }
        }
        return if (!needsDealer) {
            resolveAll(m.copy(dealerRevealed = true))
        } else {
            m.copy(
                phase = Phase.DEALER,
                dealerRevealed = true,
                lastEvent = "DEALER TURN",
            )
        }
    }

    /**
     * Advances the dealer by one card (or resolves immediately if already 17+).
     * Dealer stands on all 17 (including soft 17).
     */
    fun dealerStep(m: Match, rng: Random = Random.Default): Match {
        if (m.phase != Phase.DEALER) return m
        val current = evaluateCards(m.dealerHand)
        if (current.total >= 17) {
            return resolveAll(m.copy(dealerRevealed = true))
        }
        val (card, shoe) = drawOne(m.shoe, m.deckCount, rng)
        val nextCards = m.dealerHand + card
        val nextVal = evaluateCards(nextCards)
        val updated = m.copy(
            dealerHand = nextCards,
            dealerRevealed = true,
            shoe = shoe,
            lastActionSeq = m.lastActionSeq + 1,
        )
        return when {
            nextVal.isBust -> resolveAll(updated, eventOverride = "DEALER BUST")
            nextVal.total >= 17 -> resolveAll(updated)
            else -> updated.copy(lastEvent = "DEALER ${nextVal.total}")
        }
    }

    fun resolveDealer(m: Match, rng: Random = Random.Default): Match {
        var cur = m
        var safety = 0
        while (cur.phase == Phase.DEALER && safety < 32) {
            cur = dealerStep(cur, rng)
            safety++
        }
        return cur
    }

    private fun resolveAll(m: Match, eventOverride: String? = null): Match {
        val dVal = evaluateCards(m.dealerHand)
        val summaryParts = mutableListOf<String>()
        var anyBj = false
        var anyWin = false
        var anyBust = false

        val resolvedSeats = m.seats.map { seat ->
            if (seat.hands.isEmpty()) return@map seat
            var totalPayout = 0
            var totalBet = 0
            val resolvedHands = seat.hands.map { h ->
                totalBet += h.bet
                val v = evaluateHand(h)
                val (outcome, payout) = when {
                    v.isBust -> Outcome.BUST to 0
                    v.isNaturalBlackjack && dVal.isNaturalBlackjack -> Outcome.PUSH to h.bet
                    v.isNaturalBlackjack -> Outcome.BLACKJACK to blackjackPayout(h.bet)
                    dVal.isNaturalBlackjack -> Outcome.LOSE to 0
                    dVal.isBust -> Outcome.WIN to (h.bet * 2)
                    v.total > dVal.total -> Outcome.WIN to (h.bet * 2)
                    v.total == dVal.total -> Outcome.PUSH to h.bet
                    else -> Outcome.LOSE to 0
                }
                when (outcome) {
                    Outcome.BLACKJACK -> anyBj = true
                    Outcome.WIN -> anyWin = true
                    Outcome.BUST -> anyBust = true
                    else -> {}
                }
                totalPayout += payout
                h.copy(stood = true, outcome = outcome, payout = payout)
            }
            val net = totalPayout - totalBet
            val sign = if (net > 0) "+$net" else "$net"
            summaryParts.add("${seat.name} $sign")
            seat.copy(
                bankroll = seat.bankroll + totalPayout,
                hands = resolvedHands,
                lastNet = net,
            )
        }

        val event = eventOverride ?: when {
            anyBj -> "BLACKJACK"
            dVal.isBust -> "DEALER BUST"
            anyWin -> "YOU WIN"
            anyBust -> "BUST"
            resolvedSeats.all { s -> s.hands.all { it.outcome == Outcome.PUSH } } -> "PUSH"
            else -> "DEALER WINS"
        }

        return m.copy(
            seats = resolvedSeats,
            dealerRevealed = true,
            phase = Phase.ROUND_OVER,
            lastEvent = event,
            roundSummary = summaryParts.joinToString("  "),
            lastActionSeq = m.lastActionSeq + 1,
        )
    }

    fun nextRound(m: Match, rng: Random = Random.Default): Match {
        if (m.phase != Phase.ROUND_OVER) return m
        val shoe = if (m.shoe.size < reshuffleThreshold(m.deckCount)) buildShoe(m.deckCount, rng) else m.shoe
        val seats = m.seats.map { seat ->
            val nextBet = when {
                seat.bankroll <= 0 -> 0
                seat.pendingBet <= 0 -> minOf(25, seat.bankroll)
                else -> seat.pendingBet.coerceAtMost(seat.bankroll)
            }
            seat.copy(
                hands = emptyList(),
                pendingBet = nextBet,
                betLocked = false,
                lastNet = 0,
            )
        }
        val firstFunded = seats.indexOfFirst { it.bankroll > 0 }.coerceAtLeast(0)
        return m.copy(
            seats = seats,
            shoe = shoe,
            dealerHand = emptyList(),
            dealerRevealed = false,
            phase = Phase.BETTING,
            activeSeatIdx = firstFunded,
            activeHandIdx = 0,
            roundNumber = m.roundNumber + 1,
            lastEvent = "PLACE BET",
            roundSummary = "",
            lastActionSeq = m.lastActionSeq + 1,
        )
    }

    // ---- Compact lossless encode/decode for Firestore ----

    fun encodeCards(cards: List<Card>): String = cards.joinToString(",") { it.encode() }

    fun decodeCards(raw: String): List<Card> {
        if (raw.isBlank()) return emptyList()
        return raw.split(",").mapNotNull { Card.decode(it) }
    }

    private fun cleanToken(s: String): String = s.replace("\n", " ").replace("~", " ").replace("|", " ").replace(";", " ")

    fun encodeHand(h: Hand): String = listOf(
        encodeCards(h.cards),
        h.bet.toString(),
        if (h.stood) "1" else "0",
        if (h.doubled) "1" else "0",
        if (h.fromSplit) "1" else "0",
        h.outcome.name,
        h.payout.toString(),
    ).joinToString("|")

    fun decodeHand(raw: String): Hand? {
        if (raw.isBlank()) return null
        val p = raw.split("|")
        if (p.size < 7) return null
        return Hand(
            cards = decodeCards(p[0]),
            bet = p[1].toIntOrNull() ?: 0,
            stood = p[2] == "1",
            doubled = p[3] == "1",
            fromSplit = p[4] == "1",
            outcome = runCatching { Outcome.valueOf(p[5]) }.getOrDefault(Outcome.NONE),
            payout = p[6].toIntOrNull() ?: 0,
        )
    }

    fun encodeMatch(m: Match): String {
        val seatsLine = m.seats.joinToString("`") { s ->
            val handsEnc = s.hands.joinToString(";") { encodeHand(it) }
            listOf(
                cleanToken(s.name),
                s.bankroll.toString(),
                s.pendingBet.toString(),
                if (s.betLocked) "1" else "0",
                s.lastNet.toString(),
                handsEnc,
            ).joinToString("~")
        }
        return listOf(
            "1", // schema version
            m.deckCount.toString(),
            m.players.joinToString(",") { cleanToken(it) },
            seatsLine,
            encodeCards(m.shoe),
            encodeCards(m.dealerHand),
            if (m.dealerRevealed) "1" else "0",
            m.phase.name,
            m.activeSeatIdx.toString(),
            m.activeHandIdx.toString(),
            m.roundNumber.toString(),
            cleanToken(m.lastEvent),
            cleanToken(m.roundSummary),
            m.lastActionSeq.toString(),
        ).joinToString("\n")
    }

    fun decodeMatch(raw: String): Match? {
        if (raw.isBlank()) return null
        val lines = raw.split("\n")
        if (lines.size < 14 || lines[0] != "1") return null
        val deckCount = lines[1].toIntOrNull()?.coerceIn(1, 2) ?: 2
        val players = lines[2].split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (players.isEmpty()) return null
        val seats = lines[3].split("`").mapNotNull { seg ->
            val p = seg.split("~")
            if (p.size < 6) return@mapNotNull null
            val hands = if (p[5].isBlank()) emptyList() else p[5].split(";").mapNotNull { decodeHand(it) }
            Seat(
                name = p[0],
                bankroll = p[1].toIntOrNull() ?: START_BANKROLL,
                pendingBet = p[2].toIntOrNull() ?: 25,
                betLocked = p[3] == "1",
                lastNet = p[4].toIntOrNull() ?: 0,
                hands = hands,
            )
        }
        if (seats.isEmpty()) return null
        val phase = runCatching { Phase.valueOf(lines[7]) }.getOrDefault(Phase.BETTING)
        return Match(
            deckCount = deckCount,
            players = players,
            seats = seats,
            shoe = decodeCards(lines[4]),
            dealerHand = decodeCards(lines[5]),
            dealerRevealed = lines[6] == "1",
            phase = phase,
            activeSeatIdx = (lines[8].toIntOrNull() ?: 0).coerceIn(0, (seats.size - 1).coerceAtLeast(0)),
            activeHandIdx = (lines[9].toIntOrNull() ?: 0).coerceAtLeast(0),
            roundNumber = (lines[10].toIntOrNull() ?: 1).coerceAtLeast(1),
            lastEvent = lines[11],
            roundSummary = lines[12],
            lastActionSeq = lines[13].toIntOrNull() ?: 0,
        )
    }

    fun toFirestoreMap(
        m: Match,
        host: String,
        status: String = "open",
        at: Long = 0L,
    ): Map<String, Any> = mapOf(
        "host" to host,
        "players" to m.players,
        "status" to status,
        "at" to at,
        "deckCount" to m.deckCount,
        "roundNumber" to m.roundNumber,
        "phase" to m.phase.name,
        "summary" to m.roundSummary,
        "state" to encodeMatch(m),
    )

    fun fromFirestoreMap(d: Map<String, Any?>): Match? {
        val stateRaw = d["state"]?.toString() ?: return null
        return decodeMatch(stateRaw)
    }
}
