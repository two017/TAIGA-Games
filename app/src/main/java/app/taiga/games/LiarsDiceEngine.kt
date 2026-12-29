package app.taiga.games

import kotlin.math.exp
import kotlin.math.ln
import kotlin.random.Random

/**
 * Pure-Kotlin deterministic Liar's Dice (Bluff / Perudo) engine for 2–5 players.
 * Zero Android dependencies so bid legality, wild 1s, Palifico, LIAR!/SPOT ON! resolution,
 * eliminations, bot AI probabilities, and Firestore codecs are fully unit-tested.
 */
object LiarsDiceEngine {
    const val INITIAL_DICE = 5
    const val MIN_PLAYERS = 2
    const val MAX_PLAYERS = 5

    enum class Phase { BIDDING, REVEAL, FINISHED }

    enum class CallKind { NONE, LIAR, SPOT_ON }

    data class Bid(val qty: Int, val face: Int)

    sealed class Action {
        data class Raise(val bid: Bid) : Action()
        data object CallLiar : Action()
        data object CallSpotOn : Action()
    }

    data class RevealOutcome(
        val callerIdx: Int,
        val bidderIdx: Int,
        val callKind: CallKind,
        val bid: Bid,
        val actualCount: Int,
        val wildOnesActive: Boolean,
        val losers: List<Int>,
        val eliminatedNow: List<Int>,
        val diceAfter: List<Int>,
        val nextStarterIdx: Int,
        val winnerIdx: Int?,
        val headline: String,
        val detail: String,
    )

    data class Match(
        val players: List<String> = listOf("ARYR", "ARYK"),
        val hands: List<List<Int>> = emptyList(),
        val turnIdx: Int = 0,
        val bidderIdx: Int = -1,
        val currentBid: Bid? = null,
        val phase: Phase = Phase.BIDDING,
        val wildOnes: Boolean = true,
        val palificoEnabled: Boolean = true,
        val palificoActive: Boolean = false,
        val palificoTriggered: Set<Int> = emptySet(),
        val roundNumber: Int = 1,
        val actionCount: Int = 0,
        val botSeats: Set<Int> = emptySet(),
        val lastReveal: RevealOutcome? = null,
        val winnerIdx: Int? = null,
        val lastNote: String = "",
    ) {
        val currentPlayer: String get() = players.getOrElse(turnIdx) { players.firstOrNull() ?: "ARYR" }
        val totalDice: Int get() = hands.sumOf { it.size }
        val aliveIndices: List<Int> get() = hands.indices.filter { hands[it].isNotEmpty() }
        val wildOnesActive: Boolean get() = wildOnes && !palificoActive
        fun diceCount(playerIdx: Int): Int = hands.getOrNull(playerIdx)?.size ?: 0
        fun isEliminated(playerIdx: Int): Boolean = diceCount(playerIdx) == 0
        fun isBot(playerIdx: Int): Boolean = playerIdx in botSeats
    }

    private val LIAR_CAUGHT_LINES = listOf(
        "BIG CAP.",
        "EXPOSED IN 4K.",
        "PANTS ON FIRE.",
        "CAUGHT BLUFFING!",
        "SHAMELESS LIE.",
        "STRAIGHT TO JAIL.",
    )

    private val LIAR_WRONG_LINES = listOf(
        "SKILL ISSUE.",
        "SELF REPORT.",
        "PLAYED YOURSELF.",
        "WRONG CALL, BOSS.",
        "CLOWN DETECTED.",
        "IT WAS REAL.",
    )

    private val SPOT_ON_HIT_LINES = listOf(
        "SPOT ON!!",
        "SNIPED THE TABLE!",
        "PSYCHIC BEHAVIOUR.",
        "ICE IN THE VEINS.",
        "READ LIKE A BOOK.",
    )

    private val SPOT_ON_MISS_LINES = listOf(
        "NOT EVEN CLOSE.",
        "DELUSIONAL.",
        "MATH AIN'T MATHING.",
        "BOLD & WRONG.",
        "TRUSTED THE VIBES.",
    )

    fun rollHand(count: Int, rng: Random = Random.Default): List<Int> {
        if (count <= 0) return emptyList()
        return List(count) { rng.nextInt(1, 7) }.sorted()
    }

    fun newMatch(
        players: List<String>,
        wildOnes: Boolean = true,
        palificoEnabled: Boolean = true,
        botSeats: Set<Int> = emptySet(),
        dicePerPlayer: Int = INITIAL_DICE,
        rng: Random = Random.Default,
    ): Match {
        val cleaned = players.map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_PLAYERS)
            .let { list ->
                if (list.size < MIN_PLAYERS) listOf("ARYR", "ARYK") else list
            }
        val dice = dicePerPlayer.coerceIn(1, INITIAL_DICE)
        val starter = rng.nextInt(cleaned.size)
        val hands = List(cleaned.size) { rollHand(dice, rng) }
        val bots = botSeats.filter { it in cleaned.indices }.toSet()
        return Match(
            players = cleaned,
            hands = hands,
            turnIdx = starter,
            bidderIdx = -1,
            currentBid = null,
            phase = Phase.BIDDING,
            wildOnes = wildOnes,
            palificoEnabled = palificoEnabled,
            palificoActive = false,
            palificoTriggered = emptySet(),
            roundNumber = 1,
            actionCount = 0,
            botSeats = bots,
            lastReveal = null,
            winnerIdx = null,
            lastNote = "${cleaned[starter]} opens the round",
        )
    }

    fun isDieMatch(die: Int, face: Int, wildOnesActive: Boolean): Boolean {
        if (die !in 1..6 || face !in 1..6) return false
        return die == face || (wildOnesActive && die == 1 && face != 1)
    }

    fun countMatching(hands: List<List<Int>>, face: Int, wildOnesActive: Boolean): Int =
        hands.sumOf { hand -> hand.count { isDieMatch(it, face, wildOnesActive) } }

    fun countMatchingInHand(hand: List<Int>, face: Int, wildOnesActive: Boolean): Int =
        hand.count { isDieMatch(it, face, wildOnesActive) }

    fun isLegalBid(match: Match, bid: Bid): Boolean {
        if (match.phase != Phase.BIDDING || match.winnerIdx != null) return false
        if (bid.face !in 1..6) return false
        val total = match.totalDice
        if (bid.qty < 1 || bid.qty > total) return false
        val cur = match.currentBid ?: return true
        return if (match.palificoActive) {
            bid.face == cur.face && bid.qty > cur.qty
        } else {
            bid.qty > cur.qty || (bid.qty == cur.qty && bid.face > cur.face)
        }
    }

    fun canCall(match: Match): Boolean =
        match.phase == Phase.BIDDING &&
            match.winnerIdx == null &&
            match.currentBid != null &&
            match.bidderIdx in match.players.indices

    /** Smallest strictly legal bid after the current table bid, or null if the table is maxed out. */
    fun minNextBid(match: Match): Bid? {
        if (match.phase != Phase.BIDDING || match.winnerIdx != null) return null
        val total = match.totalDice
        if (total <= 0) return null
        val cur = match.currentBid ?: return Bid(1, if (match.wildOnesActive) 2 else 1)
        val candidate = when {
            match.palificoActive -> Bid(cur.qty + 1, cur.face)
            cur.face < 6 -> Bid(cur.qty, cur.face + 1)
            else -> Bid(cur.qty + 1, 1)
        }
        return candidate.takeIf { it.qty <= total && isLegalBid(match, it) }
    }

    /** Allowed faces when raising from the current bid (locks to cur.face during Palifico). */
    fun allowedFaces(match: Match): List<Int> {
        val cur = match.currentBid
        return if (match.palificoActive && cur != null) listOf(cur.face) else (1..6).toList()
    }

    /** Minimum legal quantity for a given [face], or null if no legal bid exists for that face. */
    fun minQtyForFace(match: Match, face: Int): Int? {
        if (face !in 1..6 || match.phase != Phase.BIDDING || match.winnerIdx != null) return null
        val cur = match.currentBid ?: return 1.takeIf { match.totalDice >= 1 }
        if (match.palificoActive && face != cur.face) return null
        val qty = if (face > cur.face) cur.qty else cur.qty + 1
        return qty.takeIf { it <= match.totalDice && isLegalBid(match, Bid(it, face)) }
    }

    private fun nextAliveFrom(diceAfter: List<Int>, startIdx: Int): Int {
        if (diceAfter.isEmpty()) return 0
        for (offset in 0 until diceAfter.size) {
            val idx = (startIdx + offset).mod(diceAfter.size)
            if (diceAfter[idx] > 0) return idx
        }
        return 0
    }

    private fun nextAliveAfter(diceCounts: List<Int>, currentIdx: Int): Int {
        if (diceCounts.isEmpty()) return 0
        for (offset in 1..diceCounts.size) {
            val idx = (currentIdx + offset).mod(diceCounts.size)
            if (diceCounts[idx] > 0) return idx
        }
        return currentIdx
    }

    fun placeBid(match: Match, bid: Bid): Match? {
        if (!isLegalBid(match, bid)) return null
        val bidder = match.turnIdx
        val diceCounts = match.hands.map { it.size }
        val nextTurn = nextAliveAfter(diceCounts, bidder)
        val faceText = if (match.wildOnesActive && bid.face == 1) "1★" else "${bid.face}"
        return match.copy(
            turnIdx = nextTurn,
            bidderIdx = bidder,
            currentBid = bid,
            actionCount = match.actionCount + 1,
            lastNote = "${match.players[bidder]} bid ${bid.qty}×$faceText",
        )
    }

    fun callLiar(match: Match, rng: Random = Random.Default): Match? {
        if (!canCall(match)) return null
        val bid = match.currentBid ?: return null
        val caller = match.turnIdx
        val bidder = match.bidderIdx
        val wild = match.wildOnesActive
        val actual = countMatching(match.hands, bid.face, wild)
        val bidderLied = actual < bid.qty
        val losers = listOf(if (bidderLied) bidder else caller)
        val diceBefore = match.hands.map { it.size }
        val diceAfter = diceBefore.mapIndexed { idx, c -> if (idx in losers) (c - 1).coerceAtLeast(0) else c }
        val elimNow = losers.filter { diceBefore[it] > 0 && diceAfter[it] == 0 }
        val aliveAfter = diceAfter.indices.filter { diceAfter[it] > 0 }
        val winner = if (aliveAfter.size == 1) aliveAfter.first() else null
        val starter = winner ?: nextAliveFrom(diceAfter, losers.first())
        val linePool = if (bidderLied) LIAR_CAUGHT_LINES else LIAR_WRONG_LINES
        val headline = linePool[rng.nextInt(linePool.size)]
        val faceTag = if (wild && bid.face != 1) "${bid.face} (1s wild)" else "${bid.face}"
        val detail = "BID ${bid.qty}×$faceTag · ACTUAL $actual"
        val outcome = RevealOutcome(
            callerIdx = caller,
            bidderIdx = bidder,
            callKind = CallKind.LIAR,
            bid = bid,
            actualCount = actual,
            wildOnesActive = wild,
            losers = losers,
            eliminatedNow = elimNow,
            diceAfter = diceAfter,
            nextStarterIdx = starter,
            winnerIdx = winner,
            headline = headline,
            detail = detail,
        )
        return match.copy(
            phase = Phase.REVEAL,
            actionCount = match.actionCount + 1,
            lastReveal = outcome,
            winnerIdx = winner,
            lastNote = if (bidderLied) {
                "${match.players[caller]} exposed ${match.players[bidder]}!"
            } else {
                "${match.players[bidder]} wasn't bluffing!"
            },
        )
    }

    fun callSpotOn(match: Match, rng: Random = Random.Default): Match? {
        if (!canCall(match)) return null
        val bid = match.currentBid ?: return null
        val caller = match.turnIdx
        val bidder = match.bidderIdx
        val wild = match.wildOnesActive
        val actual = countMatching(match.hands, bid.face, wild)
        val exact = actual == bid.qty
        val diceBefore = match.hands.map { it.size }
        val losers = if (exact) {
            diceBefore.indices.filter { it != caller && diceBefore[it] > 0 }
        } else {
            listOf(caller)
        }
        val diceAfter = diceBefore.mapIndexed { idx, c -> if (idx in losers) (c - 1).coerceAtLeast(0) else c }
        val elimNow = losers.filter { diceBefore[it] > 0 && diceAfter[it] == 0 }
        val aliveAfter = diceAfter.indices.filter { diceAfter[it] > 0 }
        val winner = if (aliveAfter.size == 1) aliveAfter.first() else null
        val starter = winner ?: nextAliveFrom(diceAfter, caller)
        val linePool = if (exact) SPOT_ON_HIT_LINES else SPOT_ON_MISS_LINES
        val headline = linePool[rng.nextInt(linePool.size)]
        val faceTag = if (wild && bid.face != 1) "${bid.face} (1s wild)" else "${bid.face}"
        val detail = "EXACT ${bid.qty}×$faceTag · ACTUAL $actual"
        val outcome = RevealOutcome(
            callerIdx = caller,
            bidderIdx = bidder,
            callKind = CallKind.SPOT_ON,
            bid = bid,
            actualCount = actual,
            wildOnesActive = wild,
            losers = losers,
            eliminatedNow = elimNow,
            diceAfter = diceAfter,
            nextStarterIdx = starter,
            winnerIdx = winner,
            headline = headline,
            detail = detail,
        )
        return match.copy(
            phase = Phase.REVEAL,
            actionCount = match.actionCount + 1,
            lastReveal = outcome,
            winnerIdx = winner,
            lastNote = if (exact) {
                "${match.players[caller]} nailed it! Everyone else -1!"
            } else {
                "${match.players[caller]} missed SPOT ON!"
            },
        )
    }

    /** Advances from the reveal screen into the next re-rolled round (or FINISHED if a winner exists). */
    fun nextRound(match: Match, rng: Random = Random.Default): Match {
        val rev = match.lastReveal ?: return match
        if (match.phase != Phase.REVEAL) return match
        if (rev.winnerIdx != null) {
            return match.copy(
                phase = Phase.FINISHED,
                winnerIdx = rev.winnerIdx,
                actionCount = match.actionCount + 1,
                lastNote = "${match.players[rev.winnerIdx]} TAKES THE TABLE!",
            )
        }
        val nextHands = rev.diceAfter.map { rollHand(it, rng) }
        val newlyAtOne = rev.losers.filter { rev.diceAfter[it] == 1 && it !in match.palificoTriggered }
        val triggerPalifico = match.palificoEnabled && newlyAtOne.isNotEmpty()
        val nextTriggered = match.palificoTriggered + newlyAtOne
        val nextStarter = nextAliveFrom(rev.diceAfter, rev.nextStarterIdx)
        val note = if (triggerPalifico) {
            "PALIFICO! No wild 1s · ${match.players[nextStarter]} locks face"
        } else {
            "${match.players[nextStarter]} opens round ${match.roundNumber + 1}"
        }
        return match.copy(
            hands = nextHands,
            turnIdx = nextStarter,
            bidderIdx = -1,
            currentBid = null,
            phase = Phase.BIDDING,
            palificoActive = triggerPalifico,
            palificoTriggered = nextTriggered,
            roundNumber = match.roundNumber + 1,
            actionCount = match.actionCount + 1,
            lastReveal = null,
            winnerIdx = null,
            lastNote = note,
        )
    }

    fun applyAction(match: Match, action: Action, rng: Random = Random.Default): Match? = when (action) {
        is Action.Raise -> placeBid(match, action.bid)
        Action.CallLiar -> callLiar(match, rng)
        Action.CallSpotOn -> callSpotOn(match, rng)
    }

    // ───────────────────────── Smart Probabilistic Bot AI ─────────────────────────

    private fun logFactorial(n: Int): Double {
        var acc = 0.0
        for (i in 2..n) acc += ln(i.toDouble())
        return acc
    }

    private fun binomPmf(n: Int, k: Int, p: Double): Double {
        if (k < 0 || k > n) return 0.0
        if (p <= 0.0) return if (k == 0) 1.0 else 0.0
        if (p >= 1.0) return if (k == n) 1.0 else 0.0
        val logC = logFactorial(n) - logFactorial(k) - logFactorial(n - k)
        return exp(logC + k * ln(p) + (n - k) * ln(1.0 - p))
    }

    fun probAtLeast(myHand: List<Int>, totalDice: Int, bid: Bid, wildOnesActive: Boolean): Double {
        val own = countMatchingInHand(myHand, bid.face, wildOnesActive)
        val needed = bid.qty - own
        if (needed <= 0) return 1.0
        val unknown = (totalDice - myHand.size).coerceAtLeast(0)
        if (needed > unknown) return 0.0
        val p = if (wildOnesActive && bid.face != 1) 2.0 / 6.0 else 1.0 / 6.0
        var sum = 0.0
        for (k in needed..unknown) sum += binomPmf(unknown, k, p)
        return sum.coerceIn(0.0, 1.0)
    }

    fun probExact(myHand: List<Int>, totalDice: Int, bid: Bid, wildOnesActive: Boolean): Double {
        val own = countMatchingInHand(myHand, bid.face, wildOnesActive)
        val needed = bid.qty - own
        val unknown = (totalDice - myHand.size).coerceAtLeast(0)
        if (needed < 0 || needed > unknown) return 0.0
        val p = if (wildOnesActive && bid.face != 1) 2.0 / 6.0 else 1.0 / 6.0
        return binomPmf(unknown, needed, p).coerceIn(0.0, 1.0)
    }

    /** Picks a strictly legal probabilistic action using only the bot's own cup and public counts. */
    fun pickBotAction(match: Match, rng: Random = Random.Default): Action? {
        if (match.phase != Phase.BIDDING || match.winnerIdx != null) return null
        val botIdx = match.turnIdx
        val myHand = match.hands.getOrNull(botIdx) ?: return null
        if (myHand.isEmpty()) return null
        val total = match.totalDice
        val wild = match.wildOnesActive
        val unknown = (total - myHand.size).coerceAtLeast(0)

        // Opening bid
        val cur = match.currentBid
        if (cur == null) {
            val faces = if (wild) (2..6).toList() else (1..6).toList()
            val bestFace = faces.maxByOrNull { f ->
                countMatchingInHand(myHand, f, wild) * 10 + rng.nextInt(3)
            } ?: 6
            val own = countMatchingInHand(myHand, bestFace, wild)
            val p = if (wild && bestFace != 1) 2.0 / 6.0 else 1.0 / 6.0
            val expected = own + (unknown * p * 0.65).toInt()
            val qty = expected.coerceIn(1, total)
            return Action.Raise(Bid(qty, bestFace))
        }

        val pTrue = probAtLeast(myHand, total, cur, wild)
        val pExact = probExact(myHand, total, cur, wild)
        val next = minNextBid(match)

        // Forced call when no higher legal bid exists
        if (next == null) {
            return if (pExact >= 0.28) Action.CallSpotOn else Action.CallLiar
        }

        // Gather strong legal raise candidates
        val candidates = LinkedHashSet<Bid>()
        candidates.add(next)
        for (face in allowedFaces(match)) {
            val minQ = minQtyForFace(match, face) ?: continue
            candidates.add(Bid(minQ, face))
        }
        val bestRaise = candidates
            .filter { isLegalBid(match, it) }
            .maxByOrNull { cand ->
                val pCand = probAtLeast(myHand, total, cand, wild)
                val ownBonus = countMatchingInHand(myHand, cand.face, wild) * 0.035
                val lowQtyBias = -cand.qty * 0.015
                pCand + ownBonus + lowQtyBias + rng.nextDouble(0.0, 0.04)
            } ?: next

        val pRaise = probAtLeast(myHand, total, bestRaise, wild)

        if (pTrue < 0.16) return Action.CallLiar
        if (pExact >= 0.34 && pRaise < 0.42) return Action.CallSpotOn
        if (pTrue < 0.34 && pRaise < 0.24) return Action.CallLiar
        if (pRaise < 0.26) {
            // Mostly call LIAR on dubious raises, sprinkle occasional cheeky bluff
            return if (rng.nextDouble() < 0.18) Action.Raise(bestRaise) else Action.CallLiar
        }
        if (pTrue < 0.48 && pRaise < 0.36 && rng.nextDouble() < 0.35) {
            return Action.CallLiar
        }
        return Action.Raise(bestRaise)
    }

    // ───────────────────────── Compact Firestore Codecs ─────────────────────────

    /** Encodes all players' hands as `"12345|245|-|16"` (`"-"` = eliminated). */
    fun encodeHands(hands: List<List<Int>>): String = hands.joinToString("|") { hand ->
        if (hand.isEmpty()) "-" else hand.joinToString("") { it.coerceIn(1, 6).toString() }
    }

    fun decodeHands(raw: String, playerCount: Int): List<List<Int>> {
        val count = playerCount.coerceAtLeast(0)
        if (raw.isBlank()) return List(count) { emptyList() }
        val parts = raw.split('|')
        return List(count) { i ->
            val tok = parts.getOrNull(i)?.trim().orEmpty()
            if (tok.isEmpty() || tok == "-") emptyList()
            else tok.mapNotNull { ch -> ch.digitToIntOrNull()?.takeIf { it in 1..6 } }
        }
    }

    fun encodeBid(bid: Bid?): String = if (bid == null) "" else "${bid.qty}x${bid.face}"

    fun decodeBid(raw: String?): Bid? {
        if (raw.isNullOrBlank() || !raw.contains('x')) return null
        val (qStr, fStr) = raw.split('x', limit = 2)
        val q = qStr.toIntOrNull()?.takeIf { it >= 1 } ?: return null
        val f = fStr.toIntOrNull()?.takeIf { it in 1..6 } ?: return null
        return Bid(q, f)
    }

    fun encodeReveal(rev: RevealOutcome?): String {
        if (rev == null) return ""
        val fields = listOf(
            rev.callerIdx,
            rev.bidderIdx,
            rev.callKind.name,
            encodeBid(rev.bid),
            rev.actualCount,
            if (rev.wildOnesActive) 1 else 0,
            rev.losers.joinToString(","),
            rev.eliminatedNow.joinToString(","),
            rev.diceAfter.joinToString(","),
            rev.nextStarterIdx,
            rev.winnerIdx ?: -1,
            rev.headline.replace(";", ","),
            rev.detail.replace(";", ","),
        )
        return fields.joinToString(";")
    }

    fun decodeReveal(raw: String?): RevealOutcome? {
        if (raw.isNullOrBlank()) return null
        val f = raw.split(';', limit = 13)
        if (f.size < 13) return null
        val kind = runCatching { CallKind.valueOf(f[2]) }.getOrDefault(CallKind.NONE)
        val bid = decodeBid(f[3]) ?: return null
        val wRaw = f[10].toIntOrNull() ?: -1
        return RevealOutcome(
            callerIdx = f[0].toIntOrNull() ?: 0,
            bidderIdx = f[1].toIntOrNull() ?: 0,
            callKind = kind,
            bid = bid,
            actualCount = f[4].toIntOrNull() ?: 0,
            wildOnesActive = f[5] == "1",
            losers = f[6].split(',').mapNotNull { it.toIntOrNull() },
            eliminatedNow = f[7].split(',').mapNotNull { it.toIntOrNull() },
            diceAfter = f[8].split(',').mapNotNull { it.toIntOrNull() },
            nextStarterIdx = f[9].toIntOrNull() ?: 0,
            winnerIdx = if (wRaw >= 0) wRaw else null,
            headline = f[11],
            detail = f[12],
        )
    }

    fun encodeMatch(match: Match): Map<String, Any> = mapOf(
        "players" to match.players,
        "hands" to encodeHands(match.hands),
        "turnIdx" to match.turnIdx,
        "bidderIdx" to match.bidderIdx,
        "bid" to encodeBid(match.currentBid),
        "phase" to match.phase.name,
        "wildOnes" to match.wildOnes,
        "palificoEnabled" to match.palificoEnabled,
        "palificoActive" to match.palificoActive,
        "palificoTriggered" to match.palificoTriggered.sorted(),
        "round" to match.roundNumber,
        "actionCount" to match.actionCount,
        "botSeats" to match.botSeats.sorted(),
        "reveal" to encodeReveal(match.lastReveal),
        "winnerIdx" to (match.winnerIdx ?: -1),
        "lastNote" to match.lastNote,
    )

    fun decodeMatch(d: Map<String, Any?>): Match? {
        val players = (d["players"] as? List<*>)?.mapNotNull { it?.toString()?.takeIf { s -> s.isNotBlank() } } ?: return null
        if (players.size < MIN_PLAYERS) return null
        val hands = decodeHands(d["hands"]?.toString().orEmpty(), players.size)
        val phase = runCatching { Phase.valueOf(d["phase"]?.toString().orEmpty()) }.getOrDefault(Phase.BIDDING)
        val palTrig = (d["palificoTriggered"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() }?.toSet() ?: emptySet()
        val bots = (d["botSeats"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() }?.toSet() ?: emptySet()
        val wRaw = (d["winnerIdx"] as? Number)?.toInt() ?: -1
        val reveal = decodeReveal(d["reveal"]?.toString())
        return Match(
            players = players,
            hands = hands,
            turnIdx = ((d["turnIdx"] as? Number)?.toInt() ?: 0).coerceIn(0, players.lastIndex),
            bidderIdx = (d["bidderIdx"] as? Number)?.toInt() ?: -1,
            currentBid = decodeBid(d["bid"]?.toString()),
            phase = phase,
            wildOnes = (d["wildOnes"] as? Boolean) ?: true,
            palificoEnabled = (d["palificoEnabled"] as? Boolean) ?: true,
            palificoActive = (d["palificoActive"] as? Boolean) ?: false,
            palificoTriggered = palTrig,
            roundNumber = ((d["round"] as? Number)?.toInt() ?: 1).coerceAtLeast(1),
            actionCount = (d["actionCount"] as? Number)?.toInt() ?: 0,
            botSeats = bots,
            lastReveal = reveal,
            winnerIdx = if (wRaw >= 0 && wRaw in players.indices) wRaw else reveal?.winnerIdx,
            lastNote = d["lastNote"]?.toString().orEmpty(),
        )
    }
}
