package app.taiga.games

import android.content.Context
import android.os.SystemClock
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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

private val HazardYellow = Color(0xFFFFD60A)
private val BrightMint = Color(0xFF28E09B)
private val TileClosed = Color(0xFF1A1A1E)
private val TileClosedEdge = Color(0xFF2F2F35)
private val TileOpen = Color(0xFF0B0B0D)
private val TileOpenBorder = Color(0xFF1D1D22)
private val TileMineBg = Color(0xFF1C1010)
private val WrongRed = Color(0xFFFF2D55)

private fun numberColor(n: Int): Color = when (n) {
    1 -> Color(0xFF38BDF8) // electric blue
    2 -> BrightMint        // mint
    3 -> Orange            // signal orange-red
    4 -> Color(0xFF818CF8) // indigo
    5 -> Color(0xFFFB7185) // crimson rose
    6 -> Color(0xFF14D9C4) // teal
    7 -> Paper             // paper white
    else -> Stone          // stone grey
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
    drawCircle(color = coreColor, radius = radius * 0.28f, center = Offset(center.x - radius * 0.22f, center.y - radius * 0.22f))
}

private fun DrawScope.drawFlagGlyph(origin: Offset, tileSize: Float, color: Color) {
    val cx = origin.x + tileSize * 0.5f
    val top = origin.y + tileSize * 0.20f
    val bottom = origin.y + tileSize * 0.80f
    val poleX = cx - tileSize * 0.14f
    val strokeW = (tileSize * 0.08f).coerceAtLeast(1.8f)

    // Sharp Swiss pennant triangle
    val pennant = Path().apply {
        moveTo(poleX, top)
        lineTo(poleX + tileSize * 0.40f, top + tileSize * 0.18f)
        lineTo(poleX, top + tileSize * 0.36f)
        close()
    }
    drawPath(pennant, color = color)
    // Mast
    drawLine(Paper, Offset(poleX, top), Offset(poleX, bottom - tileSize * 0.06f), strokeWidth = strokeW)
    // Flat brutalist base bar
    drawRect(
        color = Paper,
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
        if (view == MinesView.PLAY) view = MinesView.LOBBY else onBack()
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
        submitStatus = "SAVING…"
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
            submitStatus = if (err == null) "RANKED ✓" else "OFFLINE"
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
        Column(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF000000))
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
        ) {
            // Brutalist full-bleed header slab
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(HazardYellow)
                    .padding(horizontal = 20.dp, vertical = 22.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText("DAILY SEED #$badge · $dayKey", style = geo(700, 10.sp, Black, tracking = 0.9.sp))
                    BasicText(
                        "BACK",
                        Modifier
                            .background(Black)
                            .press("ms_back", onBack)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        style = geo(700, 10.sp, HazardYellow, tracking = 1.sp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column {
                        BasicText("MINE", style = sans(900, 54.sp, Black, tracking = (-2.6).sp, line = 46.sp))
                        BasicText("SWEEPER", style = sans(900, 54.sp, Black, tracking = (-2.6).sp, line = 46.sp))
                    }
                    Canvas(Modifier.size(62.dp)) {
                        drawMineGlyph(
                            center = Offset(size.width / 2f, size.height / 2f),
                            radius = size.minDimension * 0.30f,
                            bodyColor = Black,
                            coreColor = Orange,
                        )
                    }
                }
            }

            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // Mode switch: DAILY DUEL vs CLASSIC
                BasicText("MODE", style = geo(700, 10.sp, Mute, tracking = 1.2.sp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .background(if (dailyMode) Orange else Panel)
                            .border(1.dp, if (dailyMode) Orange else Paper.copy(alpha = 0.16f))
                            .press("ms_mode_daily") { dailyMode = true }
                            .padding(vertical = 14.dp, horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            BasicText("DAILY DUEL", style = sans(900, 13.sp, if (dailyMode) Black else Paper, tracking = 0.5.sp))
                            BasicText("SAME SEED · RANKED", style = geo(700, 8.sp, if (dailyMode) Black.copy(alpha = 0.72f) else Mute, tracking = 0.6.sp))
                        }
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .background(if (!dailyMode) Paper else Panel)
                            .border(1.dp, if (!dailyMode) Paper else Paper.copy(alpha = 0.16f))
                            .press("ms_mode_classic") { dailyMode = false }
                            .padding(vertical = 14.dp, horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            BasicText("CLASSIC", style = sans(900, 13.sp, if (!dailyMode) Black else Paper, tracking = 0.5.sp))
                            BasicText("RANDOM · UNLIMITED", style = geo(700, 8.sp, if (!dailyMode) Black.copy(alpha = 0.7f) else Mute, tracking = 0.6.sp))
                        }
                    }
                }

                // Difficulty selector slabs
                BasicText("BOARD SIZE", style = geo(700, 10.sp, Mute, tracking = 1.2.sp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MinesweeperEngine.Difficulty.entries.forEach { d ->
                        val on = d == difficulty
                        Box(
                            Modifier
                                .weight(1f)
                                .background(if (on) BrightMint else Panel)
                                .border(1.dp, if (on) BrightMint else Paper.copy(alpha = 0.16f))
                                .press("ms_sz_${d.name}") { difficulty = d }
                                .padding(vertical = 12.dp, horizontal = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                BasicText(d.name, style = sans(900, 14.sp, if (on) Black else Paper, tracking = 0.4.sp))
                                BasicText(d.label, style = geo(700, 10.sp, if (on) Black.copy(alpha = 0.85f) else Mute))
                                BasicText("${d.mines} MINES", style = geo(700, 8.sp, if (on) Black.copy(alpha = 0.7f) else Orange))
                            }
                        }
                    }
                }

                // Personal best strip
                if (selectedLocalBest > 0L) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(Panel)
                            .border(1.dp, Paper.copy(alpha = 0.12f))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(
                            if (dailyMode) "YOUR BEST TODAY (${difficulty.name})" else "YOUR CLASSIC PB (${difficulty.name})",
                            style = geo(700, 9.sp, Mute, tracking = 0.8.sp),
                        )
                        BasicText(
                            MinesweeperEngine.formatShortTime(selectedLocalBest),
                            style = sans(900, 15.sp, BrightMint).copy(fontFeatureSettings = "tnum"),
                        )
                    }
                }

                // Big Play CTA
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(if (dailyMode) HazardYellow else BrightMint)
                        .press("ms_play") {
                            resetBoard(difficulty, dailyMode)
                            view = MinesView.PLAY
                        }
                        .padding(vertical = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        if (dailyMode) "RACE TODAY'S BOARD ↗" else "START ${difficulty.name} BOARD ↗",
                        style = sans(900, 15.sp, Black, tracking = 0.6.sp),
                    )
                }

                if (!onlineReady) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(Panel)
                            .border(1.dp, Orange.copy(alpha = 0.5f))
                            .press("ms_auth") { onRequestAuth() }
                            .padding(vertical = 12.dp, horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("SIGN IN FOR DAILY LEADERBOARD ↗", style = geo(700, 10.sp, Orange, tracking = 0.9.sp))
                    }
                }

                // Daily Duel Leaderboard
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "DAILY DUEL · ${difficulty.name} (${todayBoardScores.size})",
                        style = geo(700, 10.sp, Mute, tracking = 1.1.sp),
                    )
                    BasicText("FASTEST TIME", style = geo(700, 9.sp, HazardYellow, tracking = 0.8.sp))
                }

                if (todayBoardScores.isEmpty()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(Panel)
                            .border(1.dp, Paper.copy(alpha = 0.12f))
                            .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            if (onlineReady) "NO CLEARS YET TODAY — SET THE MARK" else "PLAY TODAY'S SEED #$badge OFFLINE OR SIGN IN",
                            style = geo(700, 9.sp, Mute, tracking = 0.8.sp),
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        todayBoardScores.take(8).forEachIndexed { idx, entry ->
                            val isMe = entry.who == who
                            val accent = when (idx) {
                                0 -> HazardYellow
                                1 -> Paper
                                2 -> Peach
                                else -> inkOf(entry.who)
                            }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .background(if (isMe) Color(0xFF1E1E16) else Panel)
                                    .border(1.dp, if (isMe) HazardYellow.copy(alpha = 0.65f) else Paper.copy(alpha = 0.1f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier
                                            .width(28.dp)
                                            .background(if (idx == 0) HazardYellow else Black)
                                            .border(1.dp, accent.copy(alpha = 0.5f))
                                            .padding(vertical = 3.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        BasicText("#${idx + 1}", style = geo(700, 9.sp, if (idx == 0) Black else accent))
                                    }
                                    Column {
                                        BasicText(
                                            PLAYER_NAMES[entry.who] ?: entry.who,
                                            style = sans(800, 13.sp, if (isMe) HazardYellow else inkOf(entry.who)),
                                        )
                                        BasicText("${entry.moves} MOVES", style = geo(700, 8.sp, Mute))
                                    }
                                }
                                BasicText(
                                    MinesweeperEngine.formatShortTime(entry.timeMs),
                                    style = sans(900, 15.sp, if (idx == 0) HazardYellow else Paper).copy(fontFeatureSettings = "tnum"),
                                )
                            }
                        }
                    }
                }

                // Concise rules card
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Panel)
                        .border(1.dp, Paper.copy(alpha = 0.10f))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    BasicText("HOW TO PLAY", style = geo(700, 9.sp, Paper, tracking = 1.sp))
                    BasicText("• First tap always opens a safe 3×3 pocket.", style = sans(500, 12.sp, Mute))
                    BasicText("• Long-press (or switch to FLAG) to mark mines.", style = sans(500, 12.sp, Mute))
                    BasicText("• Tap a satisfied number tile to chord-reveal neighbors.", style = sans(500, 12.sp, Mute))
                    BasicText("• Daily Duel gives every friend the exact same YYYY-MM-DD seed.", style = sans(500, 12.sp, Mute))
                }
            }
        }
        return
    }

    // ───────────────────────── ACTIVE PLAY VIEW ─────────────────────────
    val cur = game
    val isLost = cur.status == MinesweeperEngine.GameStatus.LOST
    val isWon = cur.status == MinesweeperEngine.GameStatus.WON
    val isReady = cur.status == MinesweeperEngine.GameStatus.READY
    val borderAccent = when {
        isLost -> Orange
        isWon -> BrightMint
        flagMode -> Orange
        cur.isDaily -> HazardYellow
        else -> Paper.copy(alpha = 0.35f)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF050506))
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
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Top Header Bar
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    "LOBBY",
                    Modifier
                        .background(Panel)
                        .border(1.dp, Paper.copy(alpha = 0.22f))
                        .press("ms_to_lobby") { view = MinesView.LOBBY }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    style = geo(700, 9.sp, Paper, tracking = 1.sp),
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    BasicText(
                        if (cur.isDaily) "DAILY DUEL · ${cur.difficulty.name}" else "CLASSIC · ${cur.difficulty.name}",
                        style = sans(900, 12.sp, if (cur.isDaily) HazardYellow else Paper, tracking = 0.8.sp),
                    )
                    val sBadge = MinesweeperEngine.seedBadge(cur.seed ?: 0L)
                    BasicText(
                        if (cur.isDaily) "${cur.dayKey} · #$sBadge" else "${cur.difficulty.label} · ${cur.difficulty.mines} MINES",
                        style = geo(700, 8.sp, Mute, tracking = 0.6.sp),
                    )
                }
                BasicText(
                    if (cur.isDaily) "RETRY" else "NEW",
                    Modifier
                        .background(if (isLost || isWon) HazardYellow else Panel)
                        .border(1.dp, if (isLost || isWon) HazardYellow else Paper.copy(alpha = 0.22f))
                        .press("ms_reset") {
                            haptic.performHapticFeedback(Hx.tick)
                            resetBoard(cur.difficulty, cur.isDaily)
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    style = geo(700, 9.sp, if (isLost || isWon) Black else Paper, tracking = 1.sp),
                )
            }

            // Telemetry Strip: Remaining Mines | Live Millisecond Stopwatch | Progress / Best
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // Remaining Mines
                Column(
                    Modifier
                        .weight(1f)
                        .background(Panel)
                        .border(1.dp, if (cur.remainingMines == 0) BrightMint else Orange.copy(alpha = 0.6f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    BasicText("MINES", style = geo(700, 8.sp, Mute, tracking = 1.sp))
                    BasicText(
                        cur.remainingMines.toString().padStart(2, '0'),
                        style = sans(900, 20.sp, if (cur.remainingMines == 0) BrightMint else Orange).copy(fontFeatureSettings = "tnum"),
                    )
                }

                // Live Millisecond Stopwatch
                Column(
                    Modifier
                        .weight(1.7f)
                        .background(Panel)
                        .border(1.dp, borderAccent.copy(alpha = 0.85f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BasicText(
                        when {
                            isWon -> "CLEARED"
                            isLost -> "BOOM"
                            isReady -> "READY"
                            else -> "TIME"
                        },
                        style = geo(
                            700,
                            8.sp,
                            when {
                                isWon -> BrightMint
                                isLost -> Orange
                                isReady -> HazardYellow
                                else -> Mute
                            },
                            tracking = 1.2.sp,
                        ),
                    )
                    BasicText(
                        MinesweeperEngine.formatClock(elapsedMs),
                        style = sans(900, 20.sp, if (isWon) BrightMint else Paper).copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                    )
                }

                // Progress / Safe Count
                Column(
                    Modifier
                        .weight(1f)
                        .background(Panel)
                        .border(1.dp, Paper.copy(alpha = 0.16f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    BasicText("SAFE", style = geo(700, 8.sp, Mute, tracking = 1.sp))
                    BasicText(
                        "${cur.revealedCount}/${cur.difficulty.safeCount}",
                        style = sans(900, 16.sp, Paper).copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                    )
                }
            }

            // Board Area — dynamically scaled to fit 100% of any grid with zero scroll/clip
            BoxWithConstraints(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color(0xFF0A0A0C))
                    .border(2.dp, borderAccent)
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
                            style = sans(900, numberFontSize, numberColor(n)),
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
                                // Crisp brutalist bevel highlight on unrevealed tiles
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
                                    drawFlagGlyph(pos, tilePx, Orange)
                                    if (cell.isWrongFlag) {
                                        val pad = tilePx * 0.16f
                                        drawLine(WrongRed, Offset(left + pad, top + pad), Offset(left + tilePx - pad, top + tilePx - pad), strokeWidth = 3.5f)
                                        drawLine(WrongRed, Offset(left + tilePx - pad, top + pad), Offset(left + pad, top + tilePx - pad), strokeWidth = 3.5f)
                                    }
                                }
                            } else {
                                val justRevealed = recentRevealAlpha > 0.02f && (x to y) in recentRevealSet
                                val bgCol = when {
                                    cell.isDetonated -> Orange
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
                                        bodyColor = if (cell.isDetonated) Black else Paper,
                                        coreColor = if (cell.isDetonated) HazardYellow else Orange,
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
                            color = Orange.copy(alpha = alpha * 0.9f),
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
                            color = Paper.copy(alpha = alpha * 0.6f),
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
                    Box(Modifier.fillMaxSize().background(Orange.copy(alpha = boomFlash * 0.35f)))
                }
            }

            // Win / Loss Result Slab
            if (isWon || isLost) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Panel)
                        .border(2.dp, if (isWon) BrightMint else Orange)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            BasicText(
                                if (isWon) (if (newBestFlag) "CLEARED · NEW PB!" else "BOARD CLEARED!") else "MINE DETONATED",
                                style = sans(900, 16.sp, if (isWon) BrightMint else Orange, tracking = 0.4.sp),
                            )
                            BasicText(
                                "${MinesweeperEngine.formatShortTime(elapsedMs)} · ${cur.moveCount} MOVES" +
                                    if (submitStatus.isNotBlank()) " · $submitStatus" else "",
                                style = geo(700, 9.sp, Paper, tracking = 0.5.sp).copy(fontFeatureSettings = "tnum"),
                            )
                        }
                        if (isWon && cur.isDaily && !onlineReady) {
                            BasicText(
                                "SIGN IN",
                                Modifier
                                    .background(Orange)
                                    .press("ms_res_auth") { onRequestAuth() }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                style = geo(700, 9.sp, Black),
                            )
                        }
                    }

                    // Compact top 3 for Daily Duel right on the victory slab
                    if (isWon && cur.isDaily && todayBoardScores.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            todayBoardScores.take(3).forEachIndexed { idx, entry ->
                                Row(
                                    Modifier
                                        .weight(1f)
                                        .background(Black)
                                        .border(1.dp, if (entry.who == who) HazardYellow else Paper.copy(alpha = 0.14f))
                                        .padding(horizontal = 6.dp, vertical = 5.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    BasicText("#${idx + 1} ${entry.who}", style = geo(700, 8.sp, inkOf(entry.who)), maxLines = 1)
                                    BasicText(
                                        MinesweeperEngine.formatShortTime(entry.timeMs),
                                        style = geo(700, 8.sp, Paper).copy(fontFeatureSettings = "tnum"),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            Modifier
                                .weight(1f)
                                .background(if (isWon) BrightMint else HazardYellow)
                                .press("ms_again") { resetBoard(cur.difficulty, cur.isDaily) }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                if (cur.isDaily) "RACE SAME SEED" else "NEW BOARD",
                                style = sans(900, 12.sp, Black, tracking = 0.6.sp),
                            )
                        }
                        Box(
                            Modifier
                                .weight(0.7f)
                                .background(Paper)
                                .press("ms_done_lobby") { view = MinesView.LOBBY }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText("LEADERBOARD", style = sans(900, 11.sp, Black, tracking = 0.5.sp))
                        }
                    }
                }
            } else {
                // Ergonomic Bottom Action Bar: DIG / FLAG Toggle
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .background(if (!flagMode) Paper else Panel)
                            .border(1.dp, if (!flagMode) Paper else Paper.copy(alpha = 0.2f))
                            .press("ms_dig") {
                                flagMode = false
                                haptic.performHapticFeedback(Hx.tick)
                            }
                            .padding(vertical = 13.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("DIG MODE", style = sans(900, 12.sp, if (!flagMode) Black else Paper, tracking = 0.8.sp))
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .background(if (flagMode) Orange else Panel)
                            .border(1.dp, if (flagMode) Orange else Orange.copy(alpha = 0.45f))
                            .press("ms_flag") {
                                flagMode = true
                                haptic.performHapticFeedback(Hx.tick)
                            }
                            .padding(vertical = 13.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Canvas(Modifier.size(14.dp)) {
                                drawFlagGlyph(Offset.Zero, size.minDimension, if (flagMode) Black else Orange)
                            }
                            BasicText(
                                "FLAG MODE",
                                style = sans(900, 12.sp, if (flagMode) Black else Orange, tracking = 0.8.sp),
                            )
                        }
                    }
                }

                // Subtle single-line hint
                val hint = when {
                    cur.isDaily && isReady -> "TAP THE MINT DOT TO OPEN TODAY'S 3×3 START POCKET"
                    isReady -> "FIRST TAP IS ALWAYS SAFE · LONG-PRESS TO FLAG"
                    myDailyEntry != null && cur.isDaily -> "TODAY'S PB: ${MinesweeperEngine.formatShortTime(myDailyEntry.timeMs)} · TAP # TO CHORD"
                    else -> "LONG-PRESS TO FLAG · TAP SATISFIED # TO CHORD"
                }
                BasicText(
                    hint,
                    Modifier.align(Alignment.CenterHorizontally),
                    style = geo(700, 8.sp, Mute, tracking = 0.6.sp),
                    maxLines = 1,
                )
            }
        }
    }
}
