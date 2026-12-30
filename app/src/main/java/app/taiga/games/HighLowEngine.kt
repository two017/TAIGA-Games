package app.taiga.games

import kotlin.math.roundToInt

/**
 * Pure-Kotlin deterministic High-Low streak card engine.
 * Zero Android dependencies so seeded Daily Duel decks, higher/lower/tie-push rules,
 * exact remaining probabilities, Classic Endless shoes, Pass & Play ranking,
 * deck exhaustion wins, and card encode/decode are unit-tested directly.
 */
object HighLowEngine {

    const val DECK_SIZE = 52
    const val MIN_RANK = 2
    const val MAX_RANK = 14 // Ace high

    enum class Mode(val label: String) {
        DAILY_DUEL("DAILY DUEL"),
        CLASSIC("CLASSIC"),
        PASS_AND_PLAY("PASS & PLAY"),
    }

    enum class Suit(val code: Char, val isOrange: Boolean, val label: String) {
        SPADES('S', false, "SPADES"),
        HEARTS('H', true, "HEARTS"),
        DIAMONDS('D', true, "DIAMONDS"),
        CLUBS('C', false, "CLUBS");

        companion object {
            fun fromCode(ch: Char): Suit? = when (ch.uppercaseChar()) {
                'S' -> SPADES
                'H' -> HEARTS
                'D' -> DIAMONDS
                'C' -> CLUBS
                else -> null
            }
        }
    }

    data class Card(val rank: Int, val suit: Suit) {
        init {
            require(rank in MIN_RANK..MAX_RANK) { "Card rank must be in $MIN_RANK..$MAX_RANK, got $rank" }
        }

        val rankLabel: String
            get() = when (rank) {
                11 -> "J"
                12 -> "Q"
                13 -> "K"
                14 -> "A"
                else -> rank.toString()
            }

        val isOrange: Boolean get() = suit.isOrange

        fun describe(): String = "$rankLabel ${suit.label}"
    }

    enum class Guess(val label: String) {
        HIGHER("HIGHER"),
        LOWER("LOWER"),
    }

    enum class GuessOutcome(val label: String) {
        CORRECT("STREAK"),
        PUSH("PUSH"),
        BUST("BUST"),
    }

    enum class Status {
        PLAYING,
        BUSTED,
        CASHED_OUT,
        CLEARED,
    }

    data class Probabilities(
        val hiCount: Int,
        val loCount: Int,
        val tieCount: Int,
        val total: Int,
    ) {
        val pHigher: Double get() = if (total > 0) hiCount.toDouble() / total.toDouble() else 0.0
        val pLower: Double get() = if (total > 0) loCount.toDouble() / total.toDouble() else 0.0
        val pTie: Double get() = if (total > 0) tieCount.toDouble() / total.toDouble() else 0.0
    }

    data class GameState(
        val mode: Mode = Mode.DAILY_DUEL,
        val deck: List<Card> = standardDeck(),
        val index: Int = 0,
        val streak: Int = 0,
        val correctCount: Int = 0,
        val pushCount: Int = 0,
        val cardsSeen: Int = 1,
        val shoe: Int = 1,
        val seed: Long = 0L,
        val dayKey: String = "",
        val status: Status = Status.PLAYING,
        val lastGuess: Guess? = null,
        val lastOutcome: GuessOutcome? = null,
    ) {
        init {
            require(deck.isNotEmpty()) { "Deck must not be empty" }
            require(index in deck.indices) { "Index $index out of bounds for deck size ${deck.size}" }
        }

        val currentCard: Card get() = deck[index]
        val previousCard: Card? get() = if (index > 0) deck[index - 1] else null
        val remainingCount: Int get() = (deck.size - index - 1).coerceAtLeast(0)
        val isOver: Boolean get() = status != Status.PLAYING
        val canCashOut: Boolean get() = status == Status.PLAYING && cardsSeen >= 2
        val revealedCards: List<Card> get() = deck.subList(0, index + 1)
    }

    data class GuessResult(
        val state: GameState,
        val outcome: GuessOutcome,
        val previousCard: Card,
        val revealedCard: Card,
    )

    data class PassPlayerResult(
        val player: String,
        val streak: Int,
        val cardsSeen: Int,
        val pushes: Int,
        val status: Status,
    )

    /** Deterministic SplitMix64 PRNG so Daily Duel decks match identically on every device. */
    private class SplitMix64(private var state: Long) {
        fun nextLong(): Long {
            state += -0x61c8864680b583ebL
            var z = state
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            return z xor (z ushr 31)
        }

        fun nextInt(bound: Int): Int {
            require(bound > 0) { "bound must be positive" }
            val raw = nextLong() ushr 1
            return (raw % bound.toLong()).toInt()
        }
    }

    /** Canonical ordered 52-card deck. */
    fun standardDeck(): List<Card> = buildList(DECK_SIZE) {
        for (suit in Suit.entries) {
            for (rank in MIN_RANK..MAX_RANK) {
                add(Card(rank, suit))
            }
        }
    }

    /** Deterministic FNV-1a 64-bit seed from YYYY-MM-DD. */
    fun dateSeed(dayKey: String): Long {
        val input = "TAIGA-HIGHLOW:${dayKey.trim()}"
        var hash = -0x340d631b7bdddcdbL
        for (ch in input) {
            hash = hash xor ch.code.toLong()
            hash *= 0x100000001b3L
        }
        return hash
    }

    /** Short uppercase 4-char hex badge for displaying a seed. */
    fun seedBadge(seed: Long): String {
        val short = (seed xor (seed ushr 32)) and 0xFFFFL
        return short.toString(16).uppercase().padStart(4, '0')
    }

    /** Fisher-Yates shuffle backed by SplitMix64. */
    fun shuffledDeck(seed: Long): List<Card> {
        val rng = SplitMix64(seed)
        val out = standardDeck().toMutableList()
        for (i in out.lastIndex downTo 1) {
            val j = rng.nextInt(i + 1)
            val tmp = out[i]
            out[i] = out[j]
            out[j] = tmp
        }
        return out
    }

    fun newDaily(dayKey: String): GameState {
        val seed = dateSeed(dayKey)
        return GameState(
            mode = Mode.DAILY_DUEL,
            deck = shuffledDeck(seed),
            seed = seed,
            dayKey = dayKey.trim(),
        )
    }

    fun newClassic(seed: Long): GameState = GameState(
        mode = Mode.CLASSIC,
        deck = shuffledDeck(seed),
        seed = seed,
    )

    fun newPassAndPlay(seed: Long): GameState = GameState(
        mode = Mode.PASS_AND_PLAY,
        deck = shuffledDeck(seed),
        seed = seed,
    )

    fun fromDeck(
        deck: List<Card>,
        mode: Mode = Mode.CLASSIC,
        seed: Long = 0L,
        dayKey: String = "",
    ): GameState = GameState(
        mode = mode,
        deck = deck,
        seed = seed,
        dayKey = dayKey,
    )

    /** Deals a fresh 52-card shoe in Classic Endless while preserving streak and counts. */
    fun nextShoe(state: GameState, newSeed: Long): GameState {
        val nextDeck = shuffledDeck(newSeed)
        return state.copy(
            deck = nextDeck,
            index = 0,
            cardsSeen = state.cardsSeen + 1,
            shoe = state.shoe + 1,
            seed = newSeed,
            status = Status.PLAYING,
            lastGuess = null,
            lastOutcome = null,
        )
    }

    /** Exact probabilities calculated strictly against the remaining unseen cards in [state]. */
    fun probabilities(state: GameState): Probabilities {
        if (state.isOver || state.index >= state.deck.lastIndex) {
            return Probabilities(hiCount = 0, loCount = 0, tieCount = 0, total = 0)
        }
        val curRank = state.currentCard.rank
        var hi = 0
        var lo = 0
        var tie = 0
        for (i in (state.index + 1) until state.deck.size) {
            val r = state.deck[i].rank
            when {
                r > curRank -> hi++
                r < curRank -> lo++
                else -> tie++
            }
        }
        return Probabilities(hiCount = hi, loCount = lo, tieCount = tie, total = hi + lo + tie)
    }

    fun formatPct(probability: Double): String =
        "${(probability.coerceIn(0.0, 1.0) * 100.0).roundToInt()}%"

    /**
     * Resolves a single HIGHER or LOWER prediction.
     * Ties push (keep streak alive and continue). Clearing the last card ends with [Status.CLEARED].
     */
    fun predict(state: GameState, guess: Guess): GuessResult? {
        if (state.isOver) return null
        val nextIdx = state.index + 1
        if (nextIdx >= state.deck.size) return null

        val prev = state.currentCard
        val next = state.deck[nextIdx]
        val outcome = when {
            next.rank == prev.rank -> GuessOutcome.PUSH
            guess == Guess.HIGHER && next.rank > prev.rank -> GuessOutcome.CORRECT
            guess == Guess.LOWER && next.rank < prev.rank -> GuessOutcome.CORRECT
            else -> GuessOutcome.BUST
        }

        val deckDone = nextIdx == state.deck.lastIndex
        val newStatus = when {
            outcome == GuessOutcome.BUST -> Status.BUSTED
            deckDone -> Status.CLEARED
            else -> Status.PLAYING
        }

        val updated = state.copy(
            index = nextIdx,
            streak = if (outcome == GuessOutcome.CORRECT) state.streak + 1 else state.streak,
            correctCount = if (outcome == GuessOutcome.CORRECT) state.correctCount + 1 else state.correctCount,
            pushCount = if (outcome == GuessOutcome.PUSH) state.pushCount + 1 else state.pushCount,
            cardsSeen = state.cardsSeen + 1,
            status = newStatus,
            lastGuess = guess,
            lastOutcome = outcome,
        )
        return GuessResult(
            state = updated,
            outcome = outcome,
            previousCard = prev,
            revealedCard = next,
        )
    }

    /** Banks the current streak and ends the run cleanly. */
    fun cashOut(state: GameState): GameState? {
        if (!state.canCashOut) return null
        return state.copy(status = Status.CASHED_OUT)
    }

    /** Encodes a single card into a 2-character ASCII token (e.g., "AS", "TH", "2C", "KD"). */
    fun encodeCard(card: Card): String {
        val rankChar = when (card.rank) {
            10 -> 'T'
            11 -> 'J'
            12 -> 'Q'
            13 -> 'K'
            14 -> 'A'
            else -> ('0' + card.rank)
        }
        return "$rankChar${card.suit.code}"
    }

    /** Decodes a card token ("AS", "TH", or "10H"). Returns null if malformed. */
    fun decodeCard(raw: String): Card? {
        val token = raw.trim().uppercase()
        if (token.length !in 2..3) return null
        val suitChar = token.last()
        val suit = Suit.fromCode(suitChar) ?: return null
        val rankPart = token.dropLast(1)
        val rank = when (rankPart) {
            "T", "10" -> 10
            "J" -> 11
            "Q" -> 12
            "K" -> 13
            "A" -> 14
            else -> {
                if (rankPart.length == 1 && rankPart[0] in '2'..'9') {
                    rankPart[0] - '0'
                } else {
                    return null
                }
            }
        }
        return Card(rank, suit)
    }

    /** Encodes a card sequence into a compact uppercase string (2 chars per card). */
    fun encodeDeck(deck: List<Card>): String = buildString(deck.size * 2) {
        for (card in deck) append(encodeCard(card))
    }

    /** Decodes a compact 2-char stream (or comma-separated tokens). Returns emptyList if malformed. */
    fun decodeDeck(raw: String): List<Card> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (',' in trimmed || ' ' in trimmed) {
            val tokens = trimmed.split(',', ' ', '\t', '\n').filter { it.isNotBlank() }
            val parsed = ArrayList<Card>(tokens.size)
            for (tok in tokens) {
                parsed.add(decodeCard(tok) ?: return emptyList())
            }
            return parsed
        }
        if (trimmed.length % 2 != 0) return emptyList()
        val parsed = ArrayList<Card>(trimmed.length / 2)
        var i = 0
        while (i < trimmed.length) {
            parsed.add(decodeCard(trimmed.substring(i, i + 2)) ?: return emptyList())
            i += 2
        }
        return parsed
    }

    /** True when the candidate Daily Duel result strictly beats the previous ranked entry. */
    fun isBetterDailyScore(
        streak: Int,
        cards: Int,
        prevStreak: Int?,
        prevCards: Int?,
    ): Boolean {
        if (streak < 0 || cards < 1) return false
        if (prevStreak == null) return true
        if (streak > prevStreak) return true
        if (streak == prevStreak && cards > (prevCards ?: 0)) return true
        return false
    }

    /** Orders Pass & Play results from best to worst: streak desc, cardsSeen desc, pushes desc. */
    fun rankPassResults(results: List<PassPlayerResult>): List<PassPlayerResult> =
        results.sortedWith(
            compareByDescending<PassPlayerResult> { it.streak }
                .thenByDescending { it.cardsSeen }
                .thenByDescending { it.pushes },
        )

    /** Returns every player tied for first place in Pass & Play. */
    fun passWinners(results: List<PassPlayerResult>): List<String> {
        if (results.isEmpty()) return emptyList()
        val ranked = rankPassResults(results)
        val top = ranked.first()
        return ranked.filter { it.streak == top.streak && it.cardsSeen == top.cardsSeen }.map { it.player }
    }
}
