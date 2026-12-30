package app.taiga.games

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.random.Random

private const val COL_HIGH_LOW = "highlow"
private const val PREFS_HIGH_LOW = "taiga_highlow_bests"
private const val PREF_BEST_DAILY_PREFIX = "daily_best_"
private const val PREF_BEST_CLASSIC = "classic_best"

private enum class HighLowView { LOBBY, PLAY, LEADERBOARD }

private data class HighLowScoreEntry(
    val id: String,
    val day: String,
    val who: String,
    val streak: Int,
    val cards: Int,
    val seed: Long,
    val at: Long,
)

private fun parseHighLowScore(id: String, d: Map<String, Any?>): HighLowScoreEntry? {
    val day = d["day"]?.toString()?.trim().orEmpty()
    val who = d["who"]?.toString()?.trim().orEmpty().ifBlank { d["by"]?.toString()?.trim().orEmpty() }
    val streak = (d["streak"] as? Number)?.toInt() ?: return null
    val cards = (d["cards"] as? Number)?.toInt() ?: return null
    if (day.isEmpty() || who.isEmpty() || streak < 0 || cards < 1) return null
    return HighLowScoreEntry(
        id = id,
        day = day,
        who = who,
        streak = streak,
        cards = cards,
        seed = (d["seed"] as? Number)?.toLong() ?: 0L,
        at = (d["at"] as? Number)?.toLong() ?: 0L,
    )
}

private fun readBestStreak(ctx: Context, key: String): Int =
    ctx.getSharedPreferences(PREFS_HIGH_LOW, Context.MODE_PRIVATE).getInt(key, 0).coerceAtLeast(0)

private fun writeBestIfHigher(ctx: Context, key: String, streak: Int): Boolean {
    if (streak <= 0) return false
    val prefs = ctx.getSharedPreferences(PREFS_HIGH_LOW, Context.MODE_PRIVATE)
    val prev = prefs.getInt(key, 0)
    if (streak > prev) {
        prefs.edit().putInt(key, streak).apply()
        return true
    }
    return false
}

private fun shortPlayerName(id: String): String =
    (PLAYER_NAMES[id] ?: id).uppercase()

private fun DrawScope.drawSpade(cx: Float, cy: Float, r: Float, color: Color) {
    val path = Path().apply {
        moveTo(cx, cy - r * 0.96f)
        cubicTo(
            cx + r * 0.15f, cy - r * 0.55f,
            cx + r * 0.98f, cy - r * 0.22f,
            cx + r * 0.88f, cy + r * 0.30f,
        )
        cubicTo(
            cx + r * 0.80f, cy + r * 0.72f,
            cx + r * 0.26f, cy + r * 0.68f,
            cx + r * 0.12f, cy + r * 0.38f,
        )
        lineTo(cx + r * 0.34f, cy + r * 0.94f)
        lineTo(cx - r * 0.34f, cy + r * 0.94f)
        lineTo(cx - r * 0.12f, cy + r * 0.38f)
        cubicTo(
            cx - r * 0.26f, cy + r * 0.68f,
            cx - r * 0.80f, cy + r * 0.72f,
            cx - r * 0.88f, cy + r * 0.30f,
        )
        cubicTo(
            cx - r * 0.98f, cy - r * 0.22f,
            cx - r * 0.15f, cy - r * 0.55f,
            cx, cy - r * 0.96f,
        )
        close()
    }
    drawPath(path, color)
}

private fun DrawScope.drawHeart(cx: Float, cy: Float, r: Float, color: Color) {
    val path = Path().apply {
        moveTo(cx, cy + r * 0.92f)
        cubicTo(
            cx - r * 1.06f, cy + r * 0.16f,
            cx - r * 1.00f, cy - r * 0.86f,
            cx - r * 0.44f, cy - r * 0.86f,
        )
        cubicTo(
            cx - r * 0.16f, cy - r * 0.86f,
            cx - r * 0.04f, cy - r * 0.58f,
            cx, cy - r * 0.42f,
        )
        cubicTo(
            cx + r * 0.04f, cy - r * 0.58f,
            cx + r * 0.16f, cy - r * 0.86f,
            cx + r * 0.44f, cy - r * 0.86f,
        )
        cubicTo(
            cx + r * 1.00f, cy - r * 0.86f,
            cx + r * 1.06f, cy + r * 0.16f,
            cx, cy + r * 0.92f,
        )
        close()
    }
    drawPath(path, color)
}

private fun DrawScope.drawDiamond(cx: Float, cy: Float, r: Float, color: Color) {
    val path = Path().apply {
        moveTo(cx, cy - r * 0.96f)
        lineTo(cx + r * 0.78f, cy)
        lineTo(cx, cy + r * 0.96f)
        lineTo(cx - r * 0.78f, cy)
        close()
    }
    drawPath(path, color)
}

private fun DrawScope.drawClub(cx: Float, cy: Float, r: Float, color: Color) {
    val lobe = r * 0.40f
    drawCircle(color, radius = lobe, center = Offset(cx, cy - r * 0.42f))
    drawCircle(color, radius = lobe, center = Offset(cx - r * 0.44f, cy + r * 0.06f))
    drawCircle(color, radius = lobe, center = Offset(cx + r * 0.44f, cy + r * 0.06f))
    drawCircle(color, radius = r * 0.28f, center = Offset(cx, cy + r * 0.02f))
    val stem = Path().apply {
        moveTo(cx - r * 0.12f, cy + r * 0.18f)
        lineTo(cx + r * 0.12f, cy + r * 0.18f)
        lineTo(cx + r * 0.34f, cy + r * 0.94f)
        lineTo(cx - r * 0.34f, cy + r * 0.94f)
        close()
    }
    drawPath(stem, color)
}

@Composable
private fun SuitGlyph(suit: HighLowEngine.Suit, size: Dp, modifier: Modifier = Modifier) {
    val ink = if (suit.isOrange) Brand.Orange else Brand.Black
    Canvas(modifier.size(size)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val r = this.size.minDimension * 0.46f
        when (suit) {
            HighLowEngine.Suit.SPADES -> drawSpade(cx, cy, r, ink)
            HighLowEngine.Suit.HEARTS -> drawHeart(cx, cy, r, ink)
            HighLowEngine.Suit.DIAMONDS -> drawDiamond(cx, cy, r, ink)
            HighLowEngine.Suit.CLUBS -> drawClub(cx, cy, r, ink)
        }
    }
}

@Composable
private fun PlayingCardFace(
    card: HighLowEngine.Card,
    modifier: Modifier = Modifier,
    highlightOrange: Boolean = false,
) {
    val ink = if (card.isOrange) Brand.Orange else Brand.Black
    val borderColor = if (highlightOrange) Brand.Orange else Brand.Black
    val borderWidth = if (highlightOrange) 4.dp else 3.dp
    val shape = RoundedCornerShape(18.dp)

    Box(
        modifier
            .clip(shape)
            .background(Brand.White)
            .border(borderWidth, borderColor, shape)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .semantics { contentDescription = card.describe() },
    ) {
        // Top-left corner index
        Column(
            Modifier.align(Alignment.TopStart),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BasicText(
                card.rankLabel,
                style = brandType(900, 34.sp, ink).copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
                softWrap = false,
            )
            SuitGlyph(card.suit, 20.dp)
        }

        // Oversized center emblem
        SuitGlyph(card.suit, 92.dp, Modifier.align(Alignment.Center))

        // Bottom-right inverted corner index
        Column(
            Modifier
                .align(Alignment.BottomEnd)
                .graphicsLayer { rotationZ = 180f },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BasicText(
                card.rankLabel,
                style = brandType(900, 34.sp, ink).copy(fontFeatureSettings = "tnum"),
                maxLines = 1,
                softWrap = false,
            )
            SuitGlyph(card.suit, 20.dp)
        }
    }
}

@Composable
private fun PlayingCardBack(modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .clip(shape)
            .background(Brand.Black)
            .border(3.dp, Brand.White, shape)
            .padding(14.dp),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val step = 18.dp.toPx()
            val strokeW = 3.dp.toPx()
            var x = -size.height
            while (x < size.width + size.height) {
                drawLine(
                    color = Brand.Charcoal,
                    start = Offset(x, 0f),
                    end = Offset(x + size.height, size.height),
                    strokeWidth = strokeW,
                )
                x += step
            }
            val cx = size.width / 2f
            val cy = size.height / 2f
            val r = minOf(size.width, size.height) * 0.24f
            drawDiamond(cx, cy, r, Brand.Orange)
            drawRect(
                color = Brand.White,
                topLeft = Offset(0f, 0f),
                size = Size(size.width, size.height),
                style = Stroke(width = 2.dp.toPx()),
            )
        }
    }
}

@Composable
private fun MiniCardChip(card: HighLowEngine.Card) {
    val ink = if (card.isOrange) Brand.Orange else Brand.Black
    Row(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Brand.White)
            .padding(horizontal = 7.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        BasicText(
            card.rankLabel,
            style = brandType(900, 12.sp, ink).copy(fontFeatureSettings = "tnum"),
            maxLines = 1,
            softWrap = false,
        )
        SuitGlyph(card.suit, 10.dp)
    }
}

@Composable
fun HighLowScreen(
    who: String,
    onlineReady: Boolean,
    onRequestAuth: () -> Unit = {},
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val animate = motionEnabled()

    val dayKey = remember { LocalDate.now().toString() }
    val dailySeed = remember(dayKey) { HighLowEngine.dateSeed(dayKey) }
    val friendPool = remember(who) { EXTENDED_PLAYERS.filter { it != who } }

    var view by remember { mutableStateOf(HighLowView.LOBBY) }
    var modePick by remember { mutableStateOf(HighLowEngine.Mode.DAILY_DUEL) }
    var passFriends by remember { mutableStateOf(setOf(friendPool.firstOrNull() ?: "ARYK")) }
    var rankedRun by remember { mutableStateOf(false) }

    var game by remember { mutableStateOf(HighLowEngine.newDaily(dayKey)) }
    var displayedCard by remember { mutableStateOf(game.currentCard) }
    var showCardBack by remember { mutableStateOf(false) }
    var flipping by remember { mutableStateOf(false) }

    var menuOpen by remember { mutableStateOf(false) }
    var statusNote by remember { mutableStateOf("") }
    var newPbRun by remember { mutableStateOf(false) }
    var celebratedPb by remember { mutableStateOf(false) }
    var celebratedTen by remember { mutableStateOf(false) }
    var submitStatus by remember { mutableStateOf("") }

    var bestDaily by remember(dayKey) { mutableIntStateOf(readBestStreak(ctx, "$PREF_BEST_DAILY_PREFIX$dayKey")) }
    var bestClassic by remember { mutableIntStateOf(readBestStreak(ctx, PREF_BEST_CLASSIC)) }
    var scores by remember { mutableStateOf<List<HighLowScoreEntry>>(emptyList()) }

    // Pass & Play state
    var passOrder by remember { mutableStateOf<List<String>>(emptyList()) }
    var passTurnIdx by remember { mutableIntStateOf(0) }
    var passSeed by remember { mutableLongStateOf(0L) }
    var passResults by remember { mutableStateOf<List<HighLowEngine.PassPlayerResult>>(emptyList()) }
    var passWaitingHandoff by remember { mutableStateOf(false) }

    val flipScaleX = remember { Animatable(1f) }
    val cardShiftX = remember { Animatable(0f) }

    val passPlayers = remember(who, passFriends) {
        listOf(who) + friendPool.filter { it in passFriends }
    }
    val todayScores = remember(scores, dayKey) {
        scores
            .filter { it.day == dayKey }
            .sortedWith(
                compareByDescending<HighLowScoreEntry> { it.streak }
                    .thenByDescending { it.cards }
                    .thenBy { it.at },
            )
    }

    // Listen to live Daily Duel leaderboard in Firestore collection "highlow"
    DisposableEffect(onlineReady) {
        val stop = if (onlineReady) {
            GamesCloud.listenCollection(COL_HIGH_LOW) { docs ->
                scores = docs.mapNotNull { (id, d) -> parseHighLowScore(id, d) }
            }
        } else ({})
        onDispose { stop() }
    }

    fun submitDailyScore(finished: HighLowEngine.GameState) {
        if (!rankedRun) {
            submitStatus = "LOCAL RUN"
            return
        }
        if (!onlineReady || !GamesCloud.available(ctx)) {
            submitStatus = "SIGN IN TO RANK"
            return
        }
        if (finished.cardsSeen < 2) {
            submitStatus = "NO FLIP"
            return
        }
        val docId = "${dayKey}_$who"
        val prev = todayScores.firstOrNull { it.id == docId }
        if (!HighLowEngine.isBetterDailyScore(finished.streak, finished.cardsSeen, prev?.streak, prev?.cards)) {
            submitStatus = if (prev != null) "BEST ${prev.streak}" else ""
            return
        }
        submitStatus = "SAVING"
        val payload = mapOf<String, Any>(
            "day" to dayKey,
            "who" to who,
            "by" to who,
            "host" to who,
            "streak" to finished.streak,
            "cards" to finished.cardsSeen,
            "seed" to finished.seed,
            "at" to System.currentTimeMillis(),
        )
        GamesCloud.setDocument(COL_HIGH_LOW, docId, payload) { err ->
            submitStatus = if (err == null) "RANKED" else "OFFLINE"
        }
    }

    fun recordPb(state: HighLowEngine.GameState): Boolean {
        val key = when (state.mode) {
            HighLowEngine.Mode.DAILY_DUEL -> "$PREF_BEST_DAILY_PREFIX$dayKey"
            HighLowEngine.Mode.CLASSIC -> PREF_BEST_CLASSIC
            HighLowEngine.Mode.PASS_AND_PLAY -> return false
        }
        val improved = writeBestIfHigher(ctx, key, state.streak)
        if (improved) {
            if (state.mode == HighLowEngine.Mode.DAILY_DUEL) bestDaily = state.streak
            else bestClassic = state.streak
            newPbRun = true
        }
        return improved
    }

    fun snapCardTo(card: HighLowEngine.Card) {
        displayedCard = card
        showCardBack = false
        flipping = false
        scope.launch {
            flipScaleX.snapTo(1f)
            cardShiftX.snapTo(0f)
        }
    }

    fun startRun(mode: HighLowEngine.Mode, ranked: Boolean = false) {
        modePick = mode
        rankedRun = ranked && mode == HighLowEngine.Mode.DAILY_DUEL
        menuOpen = false
        newPbRun = false
        celebratedPb = false
        celebratedTen = false
        submitStatus = ""
        statusNote = "ACE HIGH, TIES PUSH"
        val nextGame = when (mode) {
            HighLowEngine.Mode.DAILY_DUEL -> HighLowEngine.newDaily(dayKey)
            HighLowEngine.Mode.CLASSIC -> HighLowEngine.newClassic(Random.nextLong())
            HighLowEngine.Mode.PASS_AND_PLAY -> {
                val seed = Random.nextLong()
                passSeed = seed
                passOrder = passPlayers.take(4)
                passTurnIdx = 0
                passResults = emptyList()
                passWaitingHandoff = false
                HighLowEngine.newPassAndPlay(seed)
            }
        }
        game = nextGame
        snapCardTo(nextGame.currentCard)
        view = HighLowView.PLAY
    }

    fun finishCurrentPassTurn(finished: HighLowEngine.GameState) {
        val player = passOrder.getOrElse(passTurnIdx) { who }
        val entry = HighLowEngine.PassPlayerResult(
            player = player,
            streak = finished.streak,
            cardsSeen = finished.cardsSeen,
            pushes = finished.pushCount,
            status = finished.status,
        )
        passResults = passResults + entry
        if (passTurnIdx + 1 < passOrder.size) {
            passWaitingHandoff = true
        }
    }

    fun beginNextPassPlayer() {
        passTurnIdx += 1
        passWaitingHandoff = false
        newPbRun = false
        celebratedPb = false
        celebratedTen = false
        statusNote = "ACE HIGH, TIES PUSH"
        val nextGame = HighLowEngine.newPassAndPlay(passSeed)
        game = nextGame
        snapCardTo(nextGame.currentCard)
    }

    fun applyGuess(guess: HighLowEngine.Guess) {
        if (flipping || game.isOver || menuOpen || passWaitingHandoff) return
        val res = HighLowEngine.predict(game, guess) ?: return
        flipping = true

        val updated = res.state
        val hitPb = if (res.outcome == HighLowEngine.GuessOutcome.CORRECT) recordPb(updated) else false
        val hitTen = res.outcome == HighLowEngine.GuessOutcome.CORRECT && updated.streak >= 10 && !celebratedTen
        if (hitTen) celebratedTen = true

        val note = when (res.outcome) {
            HighLowEngine.GuessOutcome.CORRECT ->
                if (updated.status == HighLowEngine.Status.CLEARED) "DECK CLEARED"
                else if (hitPb) "NEW BEST ${updated.streak}"
                else "${guess.label} HIT"
            HighLowEngine.GuessOutcome.PUSH ->
                if (updated.status == HighLowEngine.Status.CLEARED) "PUSH, DECK CLEARED"
                else "PUSH, STREAK HELD"
            HighLowEngine.GuessOutcome.BUST -> "BUST ON ${res.revealedCard.describe()}"
        }

        val settleEffects = {
            when (res.outcome) {
                HighLowEngine.GuessOutcome.BUST -> {
                    haptic.performHapticFeedback(Hx.hit)
                    MemeAudio.playTrigger("boom")
                }
                HighLowEngine.GuessOutcome.CORRECT -> {
                    haptic.performHapticFeedback(if (hitPb || hitTen) Hx.land else Hx.tick)
                    val firstPbWin = hitPb && !celebratedPb && updated.streak >= 3
                    if (firstPbWin) celebratedPb = true
                    if (hitTen || updated.status == HighLowEngine.Status.CLEARED || firstPbWin) {
                        MemeAudio.playTrigger("win")
                    }
                }
                HighLowEngine.GuessOutcome.PUSH -> {
                    haptic.performHapticFeedback(Hx.dock)
                }
            }
            if (updated.isOver) {
                if (updated.mode == HighLowEngine.Mode.DAILY_DUEL) {
                    recordPb(updated)
                    submitDailyScore(updated)
                } else if (updated.mode == HighLowEngine.Mode.CLASSIC) {
                    recordPb(updated)
                } else if (updated.mode == HighLowEngine.Mode.PASS_AND_PLAY) {
                    finishCurrentPassTurn(updated)
                }
            }
        }

        if (!animate) {
            game = updated
            displayedCard = res.revealedCard
            showCardBack = false
            statusNote = note
            flipping = false
            settleEffects()
            return
        }

        scope.launch {
            // Snappy zero-bounce card flip: edge-on swap then unfold.
            cardShiftX.animateTo(-26f, tween(85, easing = LinearEasing))
            flipScaleX.animateTo(0.02f, tween(90, easing = LinearEasing))
            showCardBack = true
            displayedCard = res.revealedCard
            flipScaleX.animateTo(1f, tween(70, easing = LinearEasing))
            flipScaleX.animateTo(0.02f, tween(70, easing = LinearEasing))
            showCardBack = false
            game = updated
            statusNote = note
            cardShiftX.snapTo(24f)
            launch { cardShiftX.animateTo(0f, tween(120, easing = LinearEasing)) }
            flipScaleX.animateTo(1f, tween(120, easing = LinearEasing))
            flipping = false
            settleEffects()
        }
    }

    fun applyCashOut() {
        if (flipping || !game.canCashOut || menuOpen) return
        val cashed = HighLowEngine.cashOut(game) ?: return
        game = cashed
        statusNote = "BANKED ${cashed.streak}"
        haptic.performHapticFeedback(Hx.open)
        val improved = recordPb(cashed)
        if (improved || cashed.streak >= 10) {
            MemeAudio.playTrigger("win")
        }
        if (cashed.mode == HighLowEngine.Mode.DAILY_DUEL) {
            submitDailyScore(cashed)
        } else if (cashed.mode == HighLowEngine.Mode.PASS_AND_PLAY) {
            finishCurrentPassTurn(cashed)
        }
    }

    fun continueClassicShoe() {
        val next = HighLowEngine.nextShoe(game, Random.nextLong())
        game = next
        statusNote = "SHOE ${next.shoe}"
        snapCardTo(next.currentCard)
    }

    BackHandler {
        when {
            view == HighLowView.LEADERBOARD -> view = HighLowView.LOBBY
            view == HighLowView.PLAY && menuOpen -> menuOpen = false
            view == HighLowView.PLAY -> menuOpen = true
            else -> onBack()
        }
    }

    when (view) {
        HighLowView.LOBBY -> {
            val validPass = passPlayers.size in 2..4
            val playersChoices = if (modePick == HighLowEngine.Mode.PASS_AND_PLAY) {
                friendPool.map { f ->
                    Choice(f, f in passFriends) {
                        passFriends = when {
                            f in passFriends && passFriends.size > 1 -> passFriends - f
                            f !in passFriends && passFriends.size < 3 -> passFriends + f
                            else -> passFriends
                        }
                    }
                }
            } else {
                listOf(Choice("THE DECK", true) {})
            }

            val setupNote = when (modePick) {
                HighLowEngine.Mode.DAILY_DUEL ->
                    "Seed #${HighLowEngine.seedBadge(dailySeed)}. Ace high, ties push. ${if (onlineReady) "Up-right ranks online." else "Up-right signs in to rank."}"
                HighLowEngine.Mode.CLASSIC ->
                    "Endless 52-card shoe. Best $bestClassic. Ace high, ties push."
                HighLowEngine.Mode.PASS_AND_PLAY ->
                    if (validPass) "${passPlayers.size} players, same deck order. Ace high, ties push."
                    else "Pick 1 to 3 friends for Pass & Play."
            }

            SetupPoster(
                who = who,
                word = "HIGH-LOW",
                players = playersChoices,
                modes = HighLowEngine.Mode.entries.map { m ->
                    Choice(m.label, m == modePick) {
                        modePick = m
                        if (m == HighLowEngine.Mode.PASS_AND_PLAY && passFriends.isEmpty()) {
                            friendPool.firstOrNull()?.let { passFriends = setOf(it) }
                        }
                    }
                },
                settings = emptyList(),
                onBack = onBack,
                offline = when (modePick) {
                    HighLowEngine.Mode.DAILY_DUEL -> ({ startRun(HighLowEngine.Mode.DAILY_DUEL, ranked = false) })
                    HighLowEngine.Mode.CLASSIC -> ({ startRun(HighLowEngine.Mode.CLASSIC, ranked = false) })
                    HighLowEngine.Mode.PASS_AND_PLAY -> if (validPass) ({ startRun(HighLowEngine.Mode.PASS_AND_PLAY, ranked = false) }) else null
                },
                online = if (modePick == HighLowEngine.Mode.DAILY_DUEL) {
                    { if (onlineReady) startRun(HighLowEngine.Mode.DAILY_DUEL, ranked = true) else onRequestAuth() }
                } else null,
                note = setupNote,
                look = CharcoalLook,
                action = "RANKING" to { view = HighLowView.LEADERBOARD },
            )
        }

        HighLowView.LEADERBOARD -> {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(Brand.Charcoal)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column {
                        BasicText("DAILY DUEL", style = brandType(900, 13.sp, Brand.Orange))
                        BasicText(
                            dayKey,
                            style = brandType(900, 28.sp, Brand.White).copy(fontFeatureSettings = "tnum"),
                        )
                    }
                    BasicText(
                        "#${HighLowEngine.seedBadge(dailySeed)}",
                        style = brandType(900, 16.sp, Brand.White).copy(fontFeatureSettings = "tnum"),
                    )
                }

                Spacer(Modifier.height(28.dp))

                if (!onlineReady) {
                    BasicText("Sign in to view today's streak ranking.", style = brandType(500, 14.sp, Brand.White))
                    Spacer(Modifier.height(14.dp))
                    BrandPill("SIGN IN", fill = Brand.Orange, ink = Brand.Black) { onRequestAuth() }
                } else if (todayScores.isEmpty()) {
                    BasicText("No Daily Duel runs posted yet today.", style = brandType(500, 14.sp, Brand.White))
                } else {
                    todayScores.forEachIndexed { i, entry ->
                        val isMe = entry.who == who
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                "${i + 1}",
                                Modifier.width(34.dp),
                                style = brandType(900, 22.sp, if (i == 0) Brand.Orange else Brand.White)
                                    .copy(fontFeatureSettings = "tnum"),
                            )
                            Column(Modifier.weight(1f)) {
                                BasicText(
                                    shortPlayerName(entry.who),
                                    style = brandType(900, 20.sp, if (isMe) Brand.Orange else Brand.White),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                BasicText(
                                    "${entry.cards} CARDS",
                                    style = brandType(700, 12.sp, Brand.White).copy(fontFeatureSettings = "tnum"),
                                )
                            }
                            BasicText(
                                "${entry.streak}",
                                style = brandType(900, 34.sp, if (i == 0 || isMe) Brand.Orange else Brand.White)
                                    .copy(fontFeatureSettings = "tnum"),
                            )
                        }
                    }
                }

                Spacer(Modifier.weight(1f))

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(68.dp)
                            .press("lb_back") { view = HighLowView.LOBBY }
                            .semantics { contentDescription = "Back" },
                    ) {
                        ArrowGlyph(68.dp, Brand.White, forward = false)
                    }
                    BrandPill("PLAY DAILY", fill = Brand.Orange, ink = Brand.Black) {
                        startRun(HighLowEngine.Mode.DAILY_DUEL, ranked = onlineReady)
                    }
                }
                FitText("RANKING", Brand.White, Modifier.fillMaxWidth().padding(top = 8.dp), maxSize = 64.sp)
            }
        }

        HighLowView.PLAY -> {
            val probs = HighLowEngine.probabilities(game)
            val activePlayerId = if (game.mode == HighLowEngine.Mode.PASS_AND_PLAY) {
                passOrder.getOrElse(passTurnIdx) { who }
            } else who
            val passAllDone = game.mode == HighLowEngine.Mode.PASS_AND_PLAY &&
                passOrder.isNotEmpty() &&
                passResults.size == passOrder.size
            val prevCard = game.previousCard

            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brand.Charcoal)
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                if (passAllDone) {
                    val ranked = HighLowEngine.rankPassResults(passResults)
                    val winners = HighLowEngine.passWinners(passResults).toSet()
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp, vertical = 18.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                if (winners.size > 1) "TIE" else "WINNER",
                                style = brandType(900, 13.sp, Brand.Orange),
                            )
                            BrandPill("MENU", fill = Brand.Black, ink = Brand.White) { menuOpen = true }
                        }
                        Spacer(Modifier.height(10.dp))
                        BasicText(
                            winners.joinToString(" & ") { shortPlayerName(it) },
                            style = brandType(900, 40.sp, Brand.White),
                            maxLines = 2,
                        )
                        Spacer(Modifier.height(28.dp))
                        ranked.forEachIndexed { idx, r ->
                            val isWin = r.player in winners
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BasicText(
                                    "${idx + 1}",
                                    Modifier.width(34.dp),
                                    style = brandType(900, 22.sp, if (isWin) Brand.Orange else Brand.White)
                                        .copy(fontFeatureSettings = "tnum"),
                                )
                                Column(Modifier.weight(1f)) {
                                    BasicText(
                                        shortPlayerName(r.player),
                                        style = brandType(900, 20.sp, if (isWin) Brand.Orange else Brand.White),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    BasicText(
                                        "${r.cardsSeen} CARDS, ${r.pushes} PUSH",
                                        style = brandType(700, 12.sp, Brand.White).copy(fontFeatureSettings = "tnum"),
                                    )
                                }
                                BasicText(
                                    "${r.streak}",
                                    style = brandType(900, 36.sp, if (isWin) Brand.Orange else Brand.White)
                                        .copy(fontFeatureSettings = "tnum"),
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            BrandPill(
                                "SETUP",
                                Modifier.weight(1f).height(52.dp),
                                fill = Brand.Black,
                                ink = Brand.White,
                            ) { view = HighLowView.LOBBY }
                            BrandPill(
                                "PLAY AGAIN",
                                Modifier.weight(1f).height(52.dp),
                                fill = Brand.Orange,
                                ink = Brand.Black,
                            ) { startRun(HighLowEngine.Mode.PASS_AND_PLAY, ranked = false) }
                        }
                    }
                } else if (passWaitingHandoff) {
                    val lastRes = passResults.lastOrNull()
                    val nextId = passOrder.getOrElse(passTurnIdx + 1) { who }
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            BrandPill("MENU", fill = Brand.Black, ink = Brand.White) { menuOpen = true }
                        }
                        Spacer(Modifier.weight(1f))
                        if (lastRes != null) {
                            BasicText(
                                "${shortPlayerName(lastRes.player)} FINISHED",
                                style = brandType(700, 14.sp, Brand.White),
                            )
                            BasicText(
                                "${lastRes.streak}",
                                style = brandType(900, 96.sp, Brand.Orange).copy(fontFeatureSettings = "tnum"),
                            )
                        }
                        Spacer(Modifier.height(28.dp))
                        BasicText("PASS TO", style = brandType(500, 20.sp, Brand.White))
                        Spacer(Modifier.height(4.dp))
                        BasicText(
                            shortPlayerName(nextId),
                            style = brandType(900, 40.sp, Brand.White),
                        )
                        Spacer(Modifier.height(28.dp))
                        BrandPill(
                            "START TURN",
                            Modifier.height(54.dp),
                            fill = Brand.Orange,
                            ink = Brand.Black,
                        ) { beginNextPassPlayer() }
                        Spacer(Modifier.weight(1f))
                    }
                } else {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // Top bar: no game title, no navigation arrows
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                BasicText(
                                    shortPlayerName(activePlayerId),
                                    style = brandType(900, 14.sp, Brand.Orange),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                val meta = when (game.mode) {
                                    HighLowEngine.Mode.DAILY_DUEL ->
                                        "PB $bestDaily  ${game.remainingCount} LEFT"
                                    HighLowEngine.Mode.CLASSIC ->
                                        if (game.shoe > 1) "SHOE ${game.shoe}  ${game.remainingCount} LEFT"
                                        else "PB $bestClassic  ${game.remainingCount} LEFT"
                                    HighLowEngine.Mode.PASS_AND_PLAY ->
                                        "TURN ${passTurnIdx + 1}/${passOrder.size}  ${game.remainingCount} LEFT"
                                }
                                BasicText(
                                    meta,
                                    style = brandType(700, 12.sp, Brand.White).copy(fontFeatureSettings = "tnum"),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            BrandPill("MENU", fill = Brand.Black, ink = Brand.White) { menuOpen = true }
                        }

                        // Oversized streak numeral sitting straight on the ground
                        val streakAccent = newPbRun || game.streak >= 10 || game.lastOutcome == HighLowEngine.GuessOutcome.BUST
                        Row(
                            Modifier.padding(top = 6.dp),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            BasicText(
                                "${game.streak}",
                                style = brandType(
                                    900,
                                    82.sp,
                                    if (newPbRun || game.streak >= 10) Brand.Orange else Brand.White,
                                ).copy(fontFeatureSettings = "tnum", lineHeight = 82.sp),
                                maxLines = 1,
                                softWrap = false,
                            )
                            Column(Modifier.padding(bottom = 14.dp)) {
                                BasicText(
                                    when {
                                        game.status == HighLowEngine.Status.BUSTED -> "BUST"
                                        game.status == HighLowEngine.Status.CLEARED -> "CLEAR"
                                        game.status == HighLowEngine.Status.CASHED_OUT -> "BANKED"
                                        game.lastOutcome == HighLowEngine.GuessOutcome.PUSH -> "PUSH"
                                        newPbRun -> "NEW PB"
                                        else -> "STREAK"
                                    },
                                    style = brandType(900, 16.sp, if (streakAccent) Brand.Orange else Brand.White),
                                )
                                BasicText(
                                    "${game.cardsSeen} CARDS",
                                    style = brandType(700, 12.sp, Brand.White).copy(fontFeatureSettings = "tnum"),
                                )
                            }
                        }

                        Spacer(Modifier.height(6.dp))

                        // Subtle recent cards strip
                        if (game.index > 0) {
                            val recent = game.revealedCards.dropLast(1).takeLast(5)
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                recent.forEach { c -> MiniCardChip(c) }
                            }
                        } else {
                            Spacer(Modifier.height(22.dp))
                        }

                        // Card stage
                        BoxWithConstraints(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            val cardHeight = minOf(maxHeight * 0.90f, 330.dp)
                            val cardWidth = minOf(cardHeight * 0.68f, maxWidth * 0.68f)

                            // Stacked deck silhouette offset slightly right
                            if (game.remainingCount > 0) {
                                PlayingCardBack(
                                    Modifier
                                        .size(cardWidth * 0.92f, cardHeight * 0.92f)
                                        .offset(x = 26.dp, y = 8.dp),
                                )
                            }

                            // Previous card peeking slightly left
                            if (prevCard != null && !showCardBack) {
                                Box(
                                    Modifier
                                        .size(cardWidth * 0.88f, cardHeight * 0.88f)
                                        .offset(x = (-30).dp, y = 8.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Brand.Black)
                                        .border(2.dp, Brand.White, RoundedCornerShape(16.dp)),
                                )
                            }

                            // Active card with crisp zero-bounce flip/slide transform
                            val flipMod = Modifier
                                .size(cardWidth, cardHeight)
                                .graphicsLayer {
                                    scaleX = flipScaleX.value
                                    translationX = cardShiftX.value * density.density
                                    cameraDistance = 12f * density.density
                                }

                            if (showCardBack) {
                                PlayingCardBack(flipMod)
                            } else {
                                PlayingCardFace(
                                    card = displayedCard,
                                    modifier = flipMod,
                                    highlightOrange = game.lastOutcome == HighLowEngine.GuessOutcome.BUST ||
                                        game.lastOutcome == HighLowEngine.GuessOutcome.PUSH,
                                )
                            }
                        }

                        // Crisp single-line callout
                        BasicText(
                            statusNote.ifBlank { "ACE HIGH, TIES PUSH" },
                            style = brandType(
                                900,
                                13.sp,
                                if (
                                    game.lastOutcome == HighLowEngine.GuessOutcome.BUST ||
                                    game.lastOutcome == HighLowEngine.GuessOutcome.PUSH ||
                                    game.status == HighLowEngine.Status.CLEARED
                                ) Brand.Orange else Brand.White,
                            ),
                            maxLines = 1,
                            softWrap = false,
                        )

                        Spacer(Modifier.height(10.dp))

                        if (!game.isOver) {
                            // Subtle & strategic exact remaining probability readout
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BasicText(
                                    "P(LO) ${HighLowEngine.formatPct(probs.pLower)}",
                                    style = brandType(700, 12.sp, Brand.White).copy(fontFeatureSettings = "tnum"),
                                )
                                if (probs.tieCount > 0) {
                                    BasicText(
                                        "PUSH ${HighLowEngine.formatPct(probs.pTie)}",
                                        style = brandType(500, 12.sp, Brand.White).copy(fontFeatureSettings = "tnum"),
                                    )
                                }
                                BasicText(
                                    "P(HI) ${HighLowEngine.formatPct(probs.pHigher)}",
                                    style = brandType(700, 12.sp, Brand.Orange).copy(fontFeatureSettings = "tnum"),
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            // Sharp pill proportion bar matching button colors
                            val loWeight = probs.loCount.coerceAtLeast(0).toFloat()
                            val tieWeight = probs.tieCount.coerceAtLeast(0).toFloat()
                            val hiWeight = probs.hiCount.coerceAtLeast(0).toFloat()
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(Brand.Black),
                            ) {
                                if (loWeight > 0f) {
                                    Box(Modifier.weight(loWeight).fillMaxHeight().background(Brand.Black))
                                }
                                if (tieWeight > 0f) {
                                    Box(Modifier.weight(tieWeight).fillMaxHeight().background(Brand.White))
                                }
                                if (hiWeight > 0f) {
                                    Box(Modifier.weight(hiWeight).fillMaxHeight().background(Brand.Orange))
                                }
                            }

                            Spacer(Modifier.height(14.dp))

                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                BrandPill(
                                    "LOWER",
                                    Modifier.weight(1f).height(56.dp),
                                    fill = Brand.Black,
                                    ink = Brand.White,
                                ) { applyGuess(HighLowEngine.Guess.LOWER) }
                                BrandPill(
                                    "HIGHER",
                                    Modifier.weight(1f).height(56.dp),
                                    fill = Brand.Orange,
                                    ink = Brand.Black,
                                ) { applyGuess(HighLowEngine.Guess.HIGHER) }
                            }

                            Spacer(Modifier.height(10.dp))

                            if (game.canCashOut) {
                                BrandPill(
                                    "CASH OUT",
                                    Modifier.height(42.dp),
                                    fill = Brand.White,
                                    ink = Brand.Black,
                                ) { applyCashOut() }
                            } else {
                                Spacer(Modifier.height(42.dp))
                            }
                        } else {
                            // Run finished footer (Daily Duel inline leaderboard or Classic Endless next shoe)
                            if (game.mode == HighLowEngine.Mode.DAILY_DUEL) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    BasicText(
                                        "TODAY #${HighLowEngine.seedBadge(dailySeed)}",
                                        style = brandType(900, 12.sp, Brand.White).copy(fontFeatureSettings = "tnum"),
                                    )
                                    if (submitStatus.isNotEmpty()) {
                                        BasicText(
                                            submitStatus,
                                            style = brandType(900, 12.sp, Brand.Orange),
                                        )
                                    }
                                }
                                if (todayScores.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    todayScores.take(3).forEachIndexed { i, entry ->
                                        val isMe = entry.who == who
                                        Row(
                                            Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            BasicText(
                                                "${i + 1}  ${shortPlayerName(entry.who)}",
                                                style = brandType(700, 13.sp, if (isMe) Brand.Orange else Brand.White)
                                                    .copy(fontFeatureSettings = "tnum"),
                                            )
                                            BasicText(
                                                "${entry.streak}",
                                                style = brandType(900, 13.sp, if (isMe || i == 0) Brand.Orange else Brand.White)
                                                    .copy(fontFeatureSettings = "tnum"),
                                            )
                                        }
                                    }
                                } else if (!onlineReady) {
                                    Spacer(Modifier.height(8.dp))
                                    BrandPill("SIGN IN TO RANK", fill = Brand.White, ink = Brand.Black) { onRequestAuth() }
                                }
                                Spacer(Modifier.height(12.dp))
                            } else {
                                Spacer(Modifier.height(12.dp))
                            }

                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (game.mode == HighLowEngine.Mode.CLASSIC && game.status == HighLowEngine.Status.CLEARED) {
                                    BrandPill(
                                        "PLAY AGAIN",
                                        Modifier.weight(1f).height(54.dp),
                                        fill = Brand.Black,
                                        ink = Brand.White,
                                    ) { startRun(HighLowEngine.Mode.CLASSIC, ranked = false) }
                                    BrandPill(
                                        "NEXT SHOE",
                                        Modifier.weight(1f).height(54.dp),
                                        fill = Brand.Orange,
                                        ink = Brand.Black,
                                    ) { continueClassicShoe() }
                                } else {
                                    BrandPill(
                                        "SETUP",
                                        Modifier.weight(1f).height(54.dp),
                                        fill = Brand.Black,
                                        ink = Brand.White,
                                    ) { view = HighLowView.LOBBY }
                                    BrandPill(
                                        "PLAY AGAIN",
                                        Modifier.weight(1f).height(54.dp),
                                        fill = Brand.Orange,
                                        ink = Brand.Black,
                                    ) { startRun(game.mode, ranked = rankedRun) }
                                }
                            }
                        }
                    }
                }

                // Minimal in-play MENU overlay (only place where back/exit lives during play)
                if (menuOpen) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Brand.Black)
                            .pointerInput(menuOpen) { detectTapGestures { } }
                            .padding(horizontal = 24.dp, vertical = 24.dp),
                    ) {
                        Column(
                            Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            BasicText(
                                game.mode.label,
                                style = brandType(900, 14.sp, Brand.Orange),
                            )
                            Spacer(Modifier.height(10.dp))
                            BasicText(
                                "STREAK ${game.streak}",
                                style = brandType(900, 44.sp, Brand.White).copy(fontFeatureSettings = "tnum"),
                            )
                            Spacer(Modifier.height(28.dp))
                            BrandPill(
                                "RESUME",
                                Modifier.fillMaxWidth().height(54.dp),
                                fill = Brand.Orange,
                                ink = Brand.Black,
                            ) { menuOpen = false }
                            Spacer(Modifier.height(12.dp))
                            BrandPill(
                                "RESTART",
                                Modifier.fillMaxWidth().height(54.dp),
                                fill = Brand.White,
                                ink = Brand.Black,
                            ) { startRun(game.mode, ranked = rankedRun) }
                            Spacer(Modifier.height(12.dp))
                            BrandPill(
                                "QUIT TO SETUP",
                                Modifier.fillMaxWidth().height(54.dp),
                                fill = Brand.Charcoal,
                                ink = Brand.White,
                            ) {
                                menuOpen = false
                                view = HighLowView.LOBBY
                            }
                        }
                    }
                }
            }
        }
    }
}
