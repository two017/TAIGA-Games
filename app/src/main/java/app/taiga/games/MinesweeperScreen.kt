package app.taiga.games

import android.content.Context
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

private const val COL_MINESWEEPER = "minesweeper"
private const val PREFS_MINESWEEPER = "taiga_minesweeper_bests"

// Board game-art colours (strictly scoped to the canvas grid).
private val HazardYellow = Color(0xFFFFD60A)
private val BrightMint = Color(0xFF28E09B)
private val TileClosed = Color(0xFF1A1A1E)
private val TileClosedEdge = Color(0xFF2F2F35)
private val TileOpen = Color(0xFF0B0B0D)
private val TileOpenBorder = Color(0xFF1D1D22)
private val TileMineBg = Color(0xFF1C1010)
private val WrongRed = Color(0xFFFF2D55)
private val BoardSurface = Color(0xFF101012)

private fun numberColor(n: Int): Color = when (n) {
    1 -> Color(0xFF38BDF8)
    2 -> BrightMint
    3 -> Brand.Orange
    4 -> Color(0xFF818CF8)
    5 -> Color(0xFFFB7185)
    6 -> Color(0xFF14D9C4)
    7 -> Brand.White
    else -> Color(0xFFA0A0A8)
}

private enum class MinesView { LOBBY, PLAY }

private data class MineScoreEntry(
    val id: String,
    val day: String,
    val size: String,
    val who: String,
    val timeMs: Long,
    val moves: Int,
    val at: Long,
)

private fun parseMineScore(id: String, d: Map<String, Any?>): MineScoreEntry? {
    val day = d["day"]?.toString()?.trim().orEmpty()
    val size = d["size"]?.toString()?.trim().orEmpty()
    val who = d["who"]?.toString()?.trim().orEmpty().ifBlank { d["by"]?.toString()?.trim().orEmpty() }
    val timeMs = (d["timeMs"] as? Number)?.toLong() ?: return null
    if (day.isEmpty() || size.isEmpty() || who.isEmpty() || timeMs <= 0L) return null
    return MineScoreEntry(
        id = id,
        day = day,
        size = size,
        who = who,
        timeMs = timeMs,
        moves = (d["moves"] as? Number)?.toInt() ?: 0,
        at = (d["at"] as? Number)?.toLong() ?: 0L,
    )
}

private fun localBestKey(isDaily: Boolean, dayKey: String, difficulty: MinesweeperEngine.Difficulty): String =
    if (isDaily) "daily_${dayKey}_${difficulty.name}" else "classic_${difficulty.name}"

private fun readLocalBest(ctx: Context, key: String): Long {
    val v = ctx.getSharedPreferences(PREFS_MINESWEEPER, Context.MODE_PRIVATE).getLong(key, 0L)
    return if (v > 0L) v else 0L
}

private fun writeLocalBestIfFaster(ctx: Context, key: String, timeMs: Long): Boolean {
    if (timeMs <= 0L) return false
    val prefs = ctx.getSharedPreferences(PREFS_MINESWEEPER, Context.MODE_PRIVATE)
    val prev = prefs.getLong(key, 0L)
    if (prev == 0L || timeMs < prev) {
        prefs.edit().putLong(key, timeMs).apply()
        return true
    }
    return false
}

private fun DrawScope.drawMineGlyph(center: Offset, radius: Float, bodyColor: Color, coreColor: Color) {
    val spikeLen = radius * 1.38f
    val strokeW = (radius * 0.24f).coerceAtLeast(1.5f)
    for (i in 0 until 8) {
        val a = i * (PI.toFloat() / 4f)
        val dx = cos(a)
        val dy = sin(a)
        drawLine(
            color = bodyColor,
            start = Offset(center.x + dx * radius * 0.45f, center.y + dy * radius * 0.45f),
            end = Offset(center.x + dx * spikeLen, center.y + dy * spikeLen),
            strokeWidth = strokeW,
        )
    }
    drawCircle(color = bodyColor, radius = radius * 0.86f, center = center)
    drawCircle(
        color = coreColor,
        radius = radius * 0.28f,
        center = Offset(center.x - radius * 0.22f, center.y - radius * 0.22f),
    )
}

private fun DrawScope.drawFlagGlyph(
    origin: Offset,
    tileSize: Float,
    color: Color,
    mastColor: Color = Brand.White,
) {
    val cx = origin.x + tileSize * 0.5f
    val top = origin.y + tileSize * 0.20f
    val bottom = origin.y + tileSize * 0.80f
    val poleX = cx - tileSize * 0.14f
    val strokeW = (tileSize * 0.08f).coerceAtLeast(1.8f)

    val pennant = Path().apply {
        moveTo(poleX, top)
        lineTo(poleX + tileSize * 0.40f, top + tileSize * 0.18f)
        lineTo(poleX, top + tileSize * 0.36f)
        close()
    }
    drawPath(pennant, color = color)
    drawLine(mastColor, Offset(poleX, top), Offset(poleX, bottom - tileSize * 0.06f), strokeWidth = strokeW)
    drawRect(
        color = mastColor,
        topLeft = Offset(poleX - tileSize * 0.14f, bottom - tileSize * 0.08f),
        size = Size(tileSize * 0.42f, strokeW * 1.15f),
    )
}

@Composable
fun MinesweeperScreen(
    who: String,
    onlineReady: Boolean,
    onRequestAuth: () -> Unit = {},
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current

    val dayKey = remember { LocalDate.now().toString() }
    var view by remember { mutableStateOf(MinesView.LOBBY) }
    var showLeaderboard by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var difficulty by remember { mutableStateOf(MinesweeperEngine.Difficulty.EASY) }
    var dailyMode by remember { mutableStateOf(true) }
    var flagMode by remember { mutableStateOf(false) }

    var game by remember { mutableStateOf(MinesweeperEngine.newDaily(dayKey, MinesweeperEngine.Difficulty.EASY)) }
    var elapsedMs by remember { mutableLongStateOf(0L) }
    var startElapsedMs by remember { mutableLongStateOf(0L) }
    var newBestFlag by remember { mutableStateOf(false) }
    var submitStatus by remember { mutableStateOf("") }

    var clock by remember { mutableFloatStateOf(0f) }
    var shakePx by remember { mutableFloatStateOf(0f) }
    var boomFlash by remember { mutableFloatStateOf(0f) }
    var boomProgress by remember { mutableFloatStateOf(0f) }
    var boomActive by remember { mutableStateOf(false) }
    var winProgress by remember { mutableFloatStateOf(0f) }
    var winOrigin by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var winActive by remember { mutableStateOf(false) }
    var recentRevealSet by remember { mutableStateOf<Set<Pair<Int, Int>>>(emptySet()) }
    var recentRevealAlpha by remember { mutableFloatStateOf(0f) }

    var scores by remember { mutableStateOf<List<MineScoreEntry>>(emptyList()) }
    var localBestVersion by remember { mutableLongStateOf(0L) }

    BackHandler {
        when {
            view == MinesView.PLAY -> {
                menuOpen = false
                view = MinesView.LOBBY
            }
            showLeaderboard -> showLeaderboard = false
            else -> onBack()
        }
    }

    // Listen to Firestore collection "minesweeper" for Daily Duel leaderboard
    DisposableEffect(onlineReady) {
        val stop = if (onlineReady) {
            GamesCloud.listenCollection(COL_MINESWEEPER) { docs ->
                scores = docs.mapNotNull { (id, d) -> parseMineScore(id, d) }
            }
        } else ({})
        onDispose { stop() }
    }

    // Reset board cleanly for either Daily Duel or Classic mode
    fun resetBoard(targetDiff: MinesweeperEngine.Difficulty = difficulty, isDaily: Boolean = dailyMode) {
        difficulty = targetDiff
        dailyMode = isDaily
        flagMode = false
        menuOpen = false
        elapsedMs = 0L
        startElapsedMs = 0L
        newBestFlag = false
        submitStatus = ""
        shakePx = 0f
        boomFlash = 0f
        boomProgress = 0f
        boomActive = false
        winProgress = 0f
        winOrigin = null
        winActive = false
        recentRevealSet = emptySet()
        recentRevealAlpha = 0f
        game = if (isDaily) {
            MinesweeperEngine.newDaily(dayKey, targetDiff)
        } else {
            MinesweeperEngine.newClassic(targetDiff, Random.nextLong())
        }
    }

    // 60fps animation & live millisecond timer loop
    LaunchedEffect(view, game.status) {
        var prevNs = 0L
        while (true) {
            withFrameNanos { ns ->
                if (prevNs == 0L) prevNs = ns
                val dt = ((ns - prevNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                prevNs = ns
                clock += dt

                if (view == MinesView.PLAY && game.status == MinesweeperEngine.GameStatus.PLAYING && startElapsedMs > 0L) {
                    elapsedMs = (SystemClock.elapsedRealtime() - startElapsedMs).coerceAtLeast(0L)
                }

                if (shakePx > 0.15f) shakePx *= 0.85f else shakePx = 0f
                if (boomFlash > 0.01f) boomFlash = (boomFlash - dt * 2.8f).coerceAtLeast(0f) else boomFlash = 0f
                if (boomActive) {
                    boomProgress += dt * 1.65f
                    if (boomProgress >= 1f) {
                        boomProgress = 1f
                        boomActive = false
                    }
                }
                if (winActive) {
                    winProgress += dt * 1.45f
                    if (winProgress >= 1f) {
                        winProgress = 1f
                        winActive = false
                    }
                }
                if (recentRevealAlpha > 0.01f) {
                    recentRevealAlpha = (recentRevealAlpha - dt * 4.2f).coerceAtLeast(0f)
                } else if (recentRevealSet.isNotEmpty()) {
                    recentRevealSet = emptySet()
                }
            }
        }
    }

    fun submitDailyScore(diff: MinesweeperEngine.Difficulty, timeMs: Long, moves: Int, seed: Long) {
        if (!onlineReady || !GamesCloud.available(ctx)) {
            submitStatus = "SIGN IN TO RANK"
            return
        }
        val docId = "${dayKey}_${diff.name}_$who"
        val prevRemote = scores.firstOrNull { it.id == docId }?.timeMs
        if (prevRemote != null && prevRemote <= timeMs) {
            submitStatus = "PB ${MinesweeperEngine.formatShortTime(prevRemote)}"
            return
        }
        submitStatus = "SAVING"
        val payload = mapOf<String, Any>(
            "day" to dayKey,
            "size" to diff.name,
            "who" to who,
            "by" to who,
            "host" to who,
            "timeMs" to timeMs,
            "moves" to moves,
            "seed" to seed,
            "at" to System.currentTimeMillis(),
        )
        GamesCloud.setDocument(COL_MINESWEEPER, docId, payload) { err ->
            submitStatus = if (err == null) "RANKED" else "OFFLINE"
        }
    }

    fun handleOutcome(outcome: MinesweeperEngine.RevealOutcome, fallbackOrigin: Pair<Int, Int>) {
        if (!outcome.changed) return
        val wasReady = game.status == MinesweeperEngine.GameStatus.READY
        val nowMs = SystemClock.elapsedRealtime()
        if (wasReady) {
            startElapsedMs = nowMs
            elapsedMs = 0L
        }
        val finalMs = if (outcome.won || outcome.hitMine) {
            (if (startElapsedMs > 0L) nowMs - startElapsedMs else 1L).coerceAtLeast(1L)
        } else {
            elapsedMs
        }
        game = outcome.state

        if (outcome.hitMine) {
            elapsedMs = finalMs
            shakePx = 24f
            boomFlash = 0.72f
            boomProgress = 0f
            boomActive = true
            haptic.performHapticFeedback(Hx.hit)
            MemeAudio.playTrigger("boom")
            return
        }

        if (outcome.revealedCoords.isNotEmpty()) {
            recentRevealSet = outcome.revealedCoords.toSet()
            recentRevealAlpha = 1f
        }

        if (outcome.won) {
            elapsedMs = finalMs
            winOrigin = outcome.revealedCoords.lastOrNull() ?: fallbackOrigin
            winProgress = 0f
            winActive = true
            haptic.performHapticFeedback(Hx.open)
            MemeAudio.playTrigger("win")
            val key = localBestKey(game.isDaily, dayKey, game.difficulty)
            newBestFlag = writeLocalBestIfFaster(ctx, key, finalMs)
            localBestVersion++
            if (game.isDaily) {
                val dailySeed = game.seed ?: MinesweeperEngine.dateSeed(dayKey, game.difficulty)
                submitDailyScore(game.difficulty, finalMs, game.moveCount, dailySeed)
            }
        } else {
            haptic.performHapticFeedback(if (outcome.revealedCoords.size >= 4) Hx.land else Hx.tick)
        }
    }

    fun onTileTap(x: Int, y: Int) {
        val cur = game
        if (cur.status == MinesweeperEngine.GameStatus.WON || cur.status == MinesweeperEngine.GameStatus.LOST) return
        if (!cur.inBounds(x, y)) return

        // Daily Duel first dig tap always opens the deterministic safe 3×3 starting pocket
        if (cur.isDaily && cur.status == MinesweeperEngine.GameStatus.READY && !flagMode) {
            val outcome = MinesweeperEngine.startDaily(cur)
            handleOutcome(outcome, cur.startCell ?: (x to y))
            return
        }

        val cell = cur.cellAt(x, y)
        if (cell.isRevealed) {
            val outcome = MinesweeperEngine.chord(cur, x, y)
            if (outcome.changed) {
                handleOutcome(outcome, x to y)
            } else if (cell.adjacent > 0) {
                haptic.performHapticFeedback(Hx.deny)
            }
            return
        }

        if (flagMode) {
            game = MinesweeperEngine.toggleFlag(cur, x, y)
            haptic.performHapticFeedback(Hx.tick)
        } else {
            val outcome = MinesweeperEngine.reveal(cur, x, y)
            handleOutcome(outcome, x to y)
        }
    }

    fun onTileLongPress(x: Int, y: Int) {
        val cur = game
        if (cur.status == MinesweeperEngine.GameStatus.WON || cur.status == MinesweeperEngine.GameStatus.LOST) return
        if (!cur.inBounds(x, y)) return
        val cell = cur.cellAt(x, y)
        if (cell.isRevealed) return
        game = MinesweeperEngine.toggleFlag(cur, x, y)
        haptic.performHapticFeedback(Hx.hit)
    }

    val todayBoardScores = remember(scores, dayKey, difficulty) {
        scores.filter { it.day == dayKey && it.size == difficulty.name }
            .sortedBy { it.timeMs }
    }
    val myDailyEntry = todayBoardScores.firstOrNull { it.who == who }
    val selectedLocalBest = remember(dailyMode, dayKey, difficulty, localBestVersion) {
        readLocalBest(ctx, localBestKey(dailyMode, dayKey, difficulty))
    }

    // ───────────────────────── LOBBY VIEW ─────────────────────────
    if (view == MinesView.LOBBY) {
        val seedPreview = MinesweeperEngine.dateSeed(dayKey, difficulty)
        val badge = MinesweeperEngine.seedBadge(seedPreview)

        if (showLeaderboard) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(Brand.Charcoal)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 10.dp),
            ) {
                BasicText("Daily duel", style = brandType(900, 36.sp, Brand.White), maxLines = 1)
                BasicText(
                    "Seed #$badge · $dayKey · ${difficulty.label} · ${difficulty.mines} mines",
                    Modifier.padding(top = 4.dp),
                    style = brandType(500, 14.sp, Brand.White),
                    maxLines = 1,
                )

                Row(
                    Modifier.fillMaxWidth().padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MinesweeperEngine.Difficulty.entries.forEach { d ->
                        val on = d == difficulty
                        BrandPill(
                            label = d.name,
                            fill = if (on) Brand.Orange else Brand.Black,
                            ink = if (on) Brand.Black else Brand.White,
                        ) { difficulty = d }
                    }
                }

                if (selectedLocalBest > 0L) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText("Your best", style = brandType(700, 13.sp, Brand.White))
                        BasicText(
                            MinesweeperEngine.formatShortTime(selectedLocalBest),
                            style = brandType(900, 22.sp, Brand.Orange).copy(fontFeatureSettings = "tnum"),
                        )
                    }
                }

                Column(
                    Modifier.weight(1f).fillMaxWidth().padding(top = 18.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (todayBoardScores.isEmpty()) {
                        BasicText(
                            if (onlineReady) "No clears yet today. Set the mark." else "Sign in to rank on today's seed.",
                            style = brandType(500, 14.sp, Brand.White),
                        )
                    } else {
                        todayBoardScores.take(12).forEachIndexed { idx, entry ->
                            val isMe = entry.who == who
                            val ink = if (idx == 0 || isMe) Brand.Orange else Brand.White
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    BasicText("#${idx + 1}", style = brandType(900, 14.sp, ink))
                                    Column {
                                        BasicText(
                                            PLAYER_NAMES[entry.who] ?: entry.who,
                                            style = brandType(900, 14.sp, ink),
                                            maxLines = 1,
                                        )
                                        BasicText(
                                            "${entry.moves} moves",
                                            style = brandType(500, 13.sp, Brand.White),
                                        )
                                    }
                                }
                                BasicText(
                                    MinesweeperEngine.formatShortTime(entry.timeMs),
                                    style = brandType(900, 22.sp, ink).copy(fontFeatureSettings = "tnum"),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    BasicText("How to play", style = brandType(900, 14.sp, Brand.Orange))
                    BasicText("First tap opens a safe 3×3 pocket.", style = brandType(500, 14.sp, Brand.White))
                    BasicText("Long-press or tap Flag to mark mines.", style = brandType(500, 14.sp, Brand.White))
                    BasicText("Tap a satisfied number to chord neighbors.", style = brandType(500, 14.sp, Brand.White))
                    BasicText("Daily Duel gives everyone the same seed.", style = brandType(500, 14.sp, Brand.White))
                }

                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(68.dp)
                            .press("ms_lb_back") { showLeaderboard = false }
                            .semantics { contentDescription = "Back" },
                    ) {
                        ArrowGlyph(68.dp, Brand.White, forward = false)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!onlineReady) {
                            BrandPill("Sign in", fill = Brand.Black, ink = Brand.White) { onRequestAuth() }
                        }
                        BrandPill("Play", fill = Brand.Orange, ink = Brand.Black) {
                            showLeaderboard = false
                            resetBoard(difficulty, dailyMode)
                            view = MinesView.PLAY
                        }
                    }
                }
                FitText("MINESWEEPER", Brand.White, Modifier.fillMaxWidth().padding(top = 8.dp), maxSize = 64.sp)
            }
            return
        }

        val pbNote = if (selectedLocalBest > 0L) " · PB ${MinesweeperEngine.formatShortTime(selectedLocalBest)}" else ""
        val posterNote = if (dailyMode) {
            "Seed #$badge · $dayKey$pbNote"
        } else {
            "${difficulty.label} · ${difficulty.mines} mines$pbNote"
        }
        val launch = {
            resetBoard(difficulty, dailyMode)
            view = MinesView.PLAY
        }

        SetupPoster(
            who = who,
            word = "MINESWEEPER",
            players = listOf(Choice("CLOCK", true) {}),
            modes = listOf(
                Choice("Easy", !dailyMode && difficulty == MinesweeperEngine.Difficulty.EASY) {
                    dailyMode = false
                    difficulty = MinesweeperEngine.Difficulty.EASY
                },
                Choice("Med", !dailyMode && difficulty == MinesweeperEngine.Difficulty.MED) {
                    dailyMode = false
                    difficulty = MinesweeperEngine.Difficulty.MED
                },
                Choice("Daily Duel", dailyMode) { dailyMode = true },
                Choice("Hard", !dailyMode && difficulty == MinesweeperEngine.Difficulty.HARD) {
                    dailyMode = false
                    difficulty = MinesweeperEngine.Difficulty.HARD
                },
            ),
            settings = if (dailyMode) {
                MinesweeperEngine.Difficulty.entries.map { d ->
                    Choice(d.name, d == difficulty) { difficulty = d }
                }
            } else {
                emptyList()
            },
            onBack = onBack,
            offline = if (!dailyMode) launch else null,
            online = if (dailyMode) launch else null,
            note = posterNote,
            look = CharcoalLook,
            action = "Leaderboard" to { showLeaderboard = true },
        )
        return
    }

    // ───────────────────────── ACTIVE PLAY VIEW ─────────────────────────
    val cur = game
    val isLost = cur.status == MinesweeperEngine.GameStatus.LOST
    val isWon = cur.status == MinesweeperEngine.GameStatus.WON
    val isReady = cur.status == MinesweeperEngine.GameStatus.READY

    Box(
        Modifier
            .fillMaxSize()
            .background(Brand.Black)
            .graphicsLayer {
                translationX = sin(clock * 74f) * shakePx
                translationY = cos(clock * 58f) * shakePx * 0.72f
            },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Bare telemetry row directly on the ground — no title, no nav arrows, no tiles.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Column {
                    BasicText("MINES", style = brandType(700, 13.sp, Brand.White))
                    BasicText(
                        cur.remainingMines.toString().padStart(2, '0'),
                        style = brandType(
                            900,
                            26.sp,
                            if (cur.remainingMines == 0) Brand.White else Brand.Orange,
                        ).copy(fontFeatureSettings = "tnum"),
                    )
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    BasicText(
                        when {
                            isWon -> "CLEARED"
                            isLost -> "BOOM"
                            isReady -> "READY"
                            else -> "TIME"
                        },
                        style = brandType(
                            700,
                            13.sp,
                            if (isWon || isLost || isReady) Brand.Orange else Brand.White,
                        ),
                    )
                    BasicText(
                        MinesweeperEngine.formatClock(elapsedMs),
                        style = brandType(
                            900,
                            26.sp,
                            if (isWon) Brand.Orange else Brand.White,
                        ).copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    BasicText("SAFE", style = brandType(700, 13.sp, Brand.White))
                    BasicText(
                        "${cur.revealedCount}/${cur.difficulty.safeCount}",
                        style = brandType(900, 22.sp, Brand.White).copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                    )
                }
            }

            // Board Area — game art with rounded corners, scaled to fit without scroll or clip.
            BoxWithConstraints(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(BoardSurface)
                    .padding(6.dp),
                contentAlignment = Alignment.Center,
            ) {
                val cols = cur.difficulty.cols
                val rows = cur.difficulty.rows
                val maxWpx = with(density) { maxWidth.toPx() }
                val maxHpx = with(density) { maxHeight.toPx() }
                val gapPx = with(density) { 2.dp.toPx() }
                val tileW = (maxWpx - gapPx * (cols - 1)) / cols
                val tileH = (maxHpx - gapPx * (rows - 1)) / rows
                val tilePx = min(tileW, tileH).coerceAtLeast(8f)
                val gridW = tilePx * cols + gapPx * (cols - 1)
                val gridH = tilePx * rows + gapPx * (rows - 1)
                val originX = (maxWpx - gridW) * 0.5f
                val originY = (maxHpx - gridH) * 0.5f

                val latestOnTap = rememberUpdatedState(::onTileTap)
                val latestOnLongPress = rememberUpdatedState(::onTileLongPress)
                val latestGeom = rememberUpdatedState(floatArrayOf(originX, originY, tilePx, gapPx, cols.toFloat(), rows.toFloat()))

                val numberFontSize = with(density) { (tilePx * 0.56f).toSp() }
                val measuredDigits = remember(numberFontSize, textMeasurer) {
                    (1..8).associateWith { n ->
                        textMeasurer.measure(
                            text = n.toString(),
                            style = brandType(900, numberFontSize, numberColor(n)),
                        )
                    }
                }

                Canvas(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(cols, rows) {
                            detectTapGestures(
                                onTap = { offset ->
                                    val g = latestGeom.value
                                    val step = g[2] + g[3]
                                    val gx = floor((offset.x - g[0]) / step).toInt()
                                    val gy = floor((offset.y - g[1]) / step).toInt()
                                    if (gx in 0 until g[4].toInt() && gy in 0 until g[5].toInt()) {
                                        latestOnTap.value(gx, gy)
                                    }
                                },
                                onLongPress = { offset ->
                                    val g = latestGeom.value
                                    val step = g[2] + g[3]
                                    val gx = floor((offset.x - g[0]) / step).toInt()
                                    val gy = floor((offset.y - g[1]) / step).toInt()
                                    if (gx in 0 until g[4].toInt() && gy in 0 until g[5].toInt()) {
                                        latestOnLongPress.value(gx, gy)
                                    }
                                },
                            )
                        },
                ) {
                    val step = tilePx + gapPx
                    val startTarget = if (cur.isDaily && isReady) cur.startCell else null
                    val pulse = 0.5f + 0.5f * sin(clock * 6.5f)

                    for (y in 0 until rows) {
                        for (x in 0 until cols) {
                            val cell = cur.cellAt(x, y)
                            val left = originX + x * step
                            val top = originY + y * step
                            val pos = Offset(left, top)
                            val sz = Size(tilePx, tilePx)
                            val center = Offset(left + tilePx * 0.5f, top + tilePx * 0.5f)

                            if (!cell.isRevealed) {
                                val isStart = startTarget != null && startTarget.first == x && startTarget.second == y
                                drawRect(
                                    color = if (isStart) Color(0xFF102A20) else TileClosed,
                                    topLeft = pos,
                                    size = sz,
                                )
                                val edgeCol = if (isStart) BrightMint else TileClosedEdge
                                drawLine(edgeCol, pos, Offset(left + tilePx, top), strokeWidth = if (isStart) 2.5f else 1.5f)
                                drawLine(edgeCol, pos, Offset(left, top + tilePx), strokeWidth = if (isStart) 2.5f else 1.5f)
                                if (isStart) {
                                    drawRect(
                                        color = BrightMint.copy(alpha = 0.45f + 0.55f * pulse),
                                        topLeft = pos,
                                        size = sz,
                                        style = Stroke(width = 3f),
                                    )
                                    drawCircle(
                                        color = BrightMint,
                                        radius = tilePx * (0.14f + 0.06f * pulse),
                                        center = center,
                                    )
                                }
                                if (cell.isFlagged) {
                                    drawFlagGlyph(pos, tilePx, Brand.Orange)
                                    if (cell.isWrongFlag) {
                                        val pad = tilePx * 0.16f
                                        drawLine(WrongRed, Offset(left + pad, top + pad), Offset(left + tilePx - pad, top + tilePx - pad), strokeWidth = 3.5f)
                                        drawLine(WrongRed, Offset(left + tilePx - pad, top + pad), Offset(left + pad, top + tilePx - pad), strokeWidth = 3.5f)
                                    }
                                }
                            } else {
                                val justRevealed = recentRevealAlpha > 0.02f && (x to y) in recentRevealSet
                                val bgCol = when {
                                    cell.isDetonated -> Brand.Orange
                                    cell.isMine -> TileMineBg
                                    justRevealed -> Color(0xFF192420)
                                    else -> TileOpen
                                }
                                drawRect(color = bgCol, topLeft = pos, size = sz)
                                drawRect(
                                    color = if (cell.isDetonated) HazardYellow else TileOpenBorder,
                                    topLeft = pos,
                                    size = sz,
                                    style = Stroke(width = if (cell.isDetonated) 2.5f else 1f),
                                )
                                if (cell.isMine) {
                                    drawMineGlyph(
                                        center = center,
                                        radius = tilePx * 0.25f,
                                        bodyColor = if (cell.isDetonated) Brand.Black else Brand.White,
                                        coreColor = if (cell.isDetonated) HazardYellow else Brand.Orange,
                                    )
                                } else if (cell.adjacent > 0) {
                                    val chordReady = MinesweeperEngine.isChordReady(cur, x, y)
                                    if (chordReady) {
                                        drawRect(
                                            color = BrightMint.copy(alpha = 0.55f),
                                            topLeft = Offset(left + 1.5f, top + 1.5f),
                                            size = Size(tilePx - 3f, tilePx - 3f),
                                            style = Stroke(width = 1.6f),
                                        )
                                    }
                                    val measured = measuredDigits[cell.adjacent]
                                    if (measured != null) {
                                        drawText(
                                            textLayoutResult = measured,
                                            topLeft = Offset(
                                                left + (tilePx - measured.size.width) * 0.5f,
                                                top + (tilePx - measured.size.height) * 0.5f,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Explosion shockwave radiating from the detonated mine
                    val boom = cur.boomAt
                    if (boom != null && (boomActive || boomProgress > 0f) && boomProgress < 1f) {
                        val bc = Offset(
                            originX + boom.first * step + tilePx * 0.5f,
                            originY + boom.second * step + tilePx * 0.5f,
                        )
                        val maxR = min(gridW, gridH) * 0.92f
                        val alpha = (1f - boomProgress).coerceIn(0f, 1f)
                        drawCircle(
                            color = Brand.Orange.copy(alpha = alpha * 0.9f),
                            radius = tilePx * 0.5f + boomProgress * maxR,
                            center = bc,
                            style = Stroke(width = (8f * alpha).coerceAtLeast(2f)),
                        )
                        drawCircle(
                            color = HazardYellow.copy(alpha = alpha * 0.78f),
                            radius = tilePx * 0.25f + boomProgress * maxR * 0.65f,
                            center = bc,
                            style = Stroke(width = (5f * alpha).coerceAtLeast(1.5f)),
                        )
                        drawCircle(
                            color = Brand.White.copy(alpha = alpha * 0.6f),
                            radius = boomProgress * maxR * 0.36f,
                            center = bc,
                            style = Stroke(width = 3f),
                        )
                    }

                    // Victory shockwave ripple
                    val wOrigin = winOrigin
                    if (winActive && wOrigin != null) {
                        val wc = Offset(
                            originX + wOrigin.first * step + tilePx * 0.5f,
                            originY + wOrigin.second * step + tilePx * 0.5f,
                        )
                        val maxR = min(gridW, gridH) * 1.15f
                        val alpha = (1f - winProgress).coerceIn(0f, 1f)
                        drawCircle(
                            color = BrightMint.copy(alpha = alpha * 0.85f),
                            radius = tilePx * 0.4f + winProgress * maxR,
                            center = wc,
                            style = Stroke(width = (7f * alpha).coerceAtLeast(2f)),
                        )
                    }
                }

                // Momentary orange impact flash on detonation
                if (boomFlash > 0.01f) {
                    Box(Modifier.fillMaxSize().background(Brand.Orange.copy(alpha = boomFlash * 0.35f)))
                }
            }

            // Win / Loss readout directly on the ground
            if (isWon || isLost) {
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                if (isWon) (if (newBestFlag) "Cleared · New PB" else "Board cleared") else "Mine detonated",
                                style = brandType(900, 22.sp, Brand.Orange),
                                maxLines = 1,
                            )
                            BasicText(
                                "${MinesweeperEngine.formatShortTime(elapsedMs)} · ${cur.moveCount} moves" +
                                    if (submitStatus.isNotBlank()) " · $submitStatus" else "",
                                style = brandType(700, 13.sp, Brand.White).copy(fontFeatureSettings = "tnum"),
                                maxLines = 1,
                            )
                        }
                        if (isWon && cur.isDaily && !onlineReady) {
                            BrandPill("Sign in", fill = Brand.White, ink = Brand.Black) { onRequestAuth() }
                        }
                    }

                    if (isWon && cur.isDaily && todayBoardScores.isNotEmpty()) {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            todayBoardScores.take(3).forEachIndexed { idx, entry ->
                                val isMe = entry.who == who
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    BasicText(
                                        "#${idx + 1} ${PLAYER_NAMES[entry.who] ?: entry.who}",
                                        style = brandType(700, 13.sp, if (isMe) Brand.Orange else Brand.White),
                                        maxLines = 1,
                                    )
                                    BasicText(
                                        MinesweeperEngine.formatShortTime(entry.timeMs),
                                        style = brandType(700, 13.sp, Brand.White).copy(fontFeatureSettings = "tnum"),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        BrandPill(
                            label = if (cur.isDaily) "Race again" else "New board",
                            fill = Brand.Orange,
                            ink = Brand.Black,
                        ) { resetBoard(cur.difficulty, cur.isDaily) }
                        BrandPill("Leaderboard", fill = Brand.Charcoal, ink = Brand.White) {
                            showLeaderboard = true
                            view = MinesView.LOBBY
                        }
                    }
                }
            } else {
                val hint = when {
                    cur.isDaily && isReady -> "Tap the green dot to open the safe 3×3 start"
                    isReady -> "First tap is always safe · long-press to flag"
                    myDailyEntry != null && cur.isDaily -> "Today PB ${MinesweeperEngine.formatShortTime(myDailyEntry.timeMs)} · tap a number to chord"
                    else -> "Long-press to flag · tap a satisfied number to chord"
                }
                BasicText(
                    hint,
                    style = brandType(500, 13.sp, Brand.White),
                    maxLines = 1,
                )

                // Pill controls: Dig / Flag toggle + Menu (Back/Leave and Retry live in Menu).
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BrandPill(
                            label = "Dig",
                            fill = if (!flagMode) Brand.White else Brand.Charcoal,
                            ink = if (!flagMode) Brand.Black else Brand.White,
                        ) {
                            flagMode = false
                            haptic.performHapticFeedback(Hx.tick)
                        }
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(if (flagMode) Brand.Orange else Brand.Charcoal)
                                .press("ms_flag") {
                                    flagMode = true
                                    haptic.performHapticFeedback(Hx.tick)
                                }
                                .padding(horizontal = 18.dp, vertical = 11.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Canvas(Modifier.size(14.dp)) {
                                    val c = if (flagMode) Brand.Black else Brand.Orange
                                    drawFlagGlyph(Offset.Zero, size.minDimension, c, mastColor = c)
                                }
                                BasicText(
                                    "Flag",
                                    style = brandType(900, 13.sp, if (flagMode) Brand.Black else Brand.White),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (menuOpen) {
                            BrandPill(if (cur.isDaily) "Retry" else "New", fill = Brand.Charcoal) {
                                haptic.performHapticFeedback(Hx.tick)
                                resetBoard(cur.difficulty, cur.isDaily)
                            }
                            BrandPill("Leave", fill = Brand.Charcoal) {
                                menuOpen = false
                                view = MinesView.LOBBY
                            }
                        }
                        BrandPill("Menu", fill = Brand.Charcoal) { menuOpen = !menuOpen }
                    }
                }
            }
        }
    }
}
