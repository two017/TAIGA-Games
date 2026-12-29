package app.taiga.games

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private const val MANCALA_COL = "mancala"

private enum class MancalaView { LOBBY, PLAY }

private val MANCALA_BRASS = Color(0xFFFFB703)
private val MANCALA_P0 = Color(0xFFFFB703) // Brass gold
private val MANCALA_P1 = Mint              // Swiss mint teal
private val MANCALA_BG = Color(0xFF070708)

private data class MancalaRoom(
    val id: String,
    val host: String,
    val status: String,
    val updatedAt: Long,
    val match: MancalaEngine.Match,
)

private fun mancalaColor(playerIdx: Int): Color = if (playerIdx == 0) MANCALA_P0 else MANCALA_P1

private fun mancalaToDoc(
    host: String,
    m: MancalaEngine.Match,
    status: String = if (m.gameOver) "done" else "open",
): Map<String, Any> = mapOf(
    "host" to host,
    "status" to status,
    "players" to m.players,
    "pits" to MancalaEngine.encodePits(m.pits),
    "turnIdx" to m.turnIdx,
    "moveCount" to m.moveCount,
    "winnerIdx" to (m.winnerIdx ?: -1),
    "isDraw" to m.isDraw,
    "lastNote" to m.lastNote,
    "lastCaptured" to m.lastCapturedCount,
    "lastPit" to m.lastPit,
    "lastExtra" to m.lastExtraTurn,
    "at" to System.currentTimeMillis(),
)

private fun mancalaFromDoc(id: String, d: Map<String, Any?>): MancalaRoom? {
    val players = (d["players"] as? List<*>)?.mapNotNull { it?.toString() } ?: return null
    if (players.size < 2) return null
    val pits = MancalaEngine.decodePits(d["pits"]?.toString().orEmpty())
    val winnerRaw = (d["winnerIdx"] as? Number)?.toInt() ?: -1
    val m = MancalaEngine.Match(
        players = players.take(2),
        pits = pits,
        turnIdx = ((d["turnIdx"] as? Number)?.toInt() ?: 0).coerceIn(0, 1),
        moveCount = (d["moveCount"] as? Number)?.toInt() ?: 0,
        winnerIdx = if (winnerRaw in 0..1) winnerRaw else null,
        isDraw = (d["isDraw"] as? Boolean) ?: false,
        lastNote = d["lastNote"]?.toString().orEmpty().ifBlank { "${players.first()} TO SOW" },
        lastCapturedCount = (d["lastCaptured"] as? Number)?.toInt() ?: 0,
        lastPit = (d["lastPit"] as? Number)?.toInt() ?: -1,
        lastExtraTurn = (d["lastExtra"] as? Boolean) ?: false,
    )
    return MancalaRoom(
        id = id,
        host = d["host"]?.toString() ?: players.first(),
        status = d["status"]?.toString() ?: "open",
        updatedAt = (d["at"] as? Number)?.toLong() ?: 0L,
        match = m,
    )
}

@Composable
fun MancalaScreen(
    who: String,
    onlineReady: Boolean,
    onRequestAuth: () -> Unit = {},
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val opponentOptions = remember(who) {
        val pool = EXTENDED_PLAYERS.filter { it != who }
        if (pool.isNotEmpty()) pool else listOf("ARYK")
    }

    var view by remember { mutableStateOf(MancalaView.LOBBY) }
    var opponent by remember(who) { mutableStateOf(opponentOptions.firstOrNull() ?: "ARYK") }
    var showRules by remember { mutableStateOf(false) }
    var rooms by remember { mutableStateOf<List<MancalaRoom>>(emptyList()) }
    var activeRoomId by remember { mutableStateOf<String?>(null) }
    var localMatch by remember { mutableStateOf(MancalaEngine.newMatch(listOf(who, opponent))) }
    var busyCreate by remember { mutableStateOf(false) }
    var onlineError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(onlineReady) {
        val stop = if (onlineReady) {
            GamesCloud.listenCollection(
                collection = MANCALA_COL,
                onError = { msg -> onlineError = msg },
            ) { docs ->
                onlineError = null
                val now = System.currentTimeMillis()
                rooms = docs.mapNotNull { (id, d) -> mancalaFromDoc(id, d) }
                    .filter { it.status != "closed" && now - it.updatedAt < 45 * 60_000L }
                    .sortedByDescending { it.updatedAt }
            }
        } else {
            { }
        }
        onDispose { stop() }
    }

    LaunchedEffect(activeRoomId) { Live.setRoom(activeRoomId ?: "") }
    DisposableEffect(Unit) { onDispose { Live.setRoom("") } }

    val activeRoom = rooms.firstOrNull { it.id == activeRoomId }

    if (view == MancalaView.LOBBY) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Black)
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
        ) {
            // Brutalist full-bleed poster header slab
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(MANCALA_BRASS)
                    .padding(horizontal = 20.dp, vertical = 22.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "2 PLAYERS · 48 SEEDS · PALLANGUZHI",
                        style = geo(700, 10.sp, Black, tracking = 1.sp),
                    )
                    BasicText(
                        "BACK",
                        Modifier
                            .background(Black)
                            .press("mc_back", onBack)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        style = geo(700, 10.sp, MANCALA_BRASS, tracking = 1.sp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                BasicText(
                    "MANCALA",
                    style = sans(900, 56.sp, Black, tracking = (-2.6).sp, line = 48.sp),
                )
                BasicText(
                    "SOW · CAPTURE · SWEEP",
                    style = geo(700, 11.sp, Black.copy(alpha = 0.78f), tracking = 1.8.sp),
                )
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Iconic geometric board mini-preview
                MancalaLobbyGlyph(
                    Modifier
                        .fillMaxWidth()
                        .height(92.dp)
                        .background(Panel)
                        .border(1.dp, MANCALA_BRASS.copy(alpha = 0.55f)),
                )

                // Opponent selector
                BasicText("OPPONENT", style = geo(700, 10.sp, Mute, tracking = 1.2.sp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    opponentOptions.forEach { p ->
                        val on = p == opponent
                        Box(
                            Modifier
                                .background(if (on) MANCALA_P1 else Panel)
                                .border(1.dp, if (on) MANCALA_P1 else Paper.copy(alpha = 0.2f))
                                .press("mc_opp_$p") { opponent = p }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                BasicText(p, style = sans(900, 13.sp, if (on) Black else Paper))
                                BasicText(
                                    PLAYER_NAMES[p] ?: p,
                                    style = geo(600, 8.sp, if (on) Black.copy(alpha = 0.72f) else Mute),
                                )
                            }
                        }
                    }
                }

                // Mode buttons
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .background(Paper)
                            .press("mc_local") {
                                activeRoomId = null
                                localMatch = MancalaEngine.newMatch(listOf(who, opponent), vsBot = false)
                                view = MancalaView.PLAY
                            }
                            .padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("↙ PASS & PLAY", style = sans(900, 13.sp, Black, tracking = 0.4.sp))
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .background(Orange)
                            .press("mc_bot") {
                                activeRoomId = null
                                localMatch = MancalaEngine.newMatch(listOf(who, "BOT"), vsBot = true)
                                view = MancalaView.PLAY
                            }
                            .padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("VS BOT", style = sans(900, 13.sp, Black, tracking = 0.4.sp))
                    }
                }

                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(MANCALA_BRASS)
                        .press("mc_online") {
                            if (!onlineReady) {
                                onRequestAuth()
                                return@press
                            }
                            if (busyCreate) return@press
                            busyCreate = true
                            val m = MancalaEngine.newMatch(listOf(who, opponent), vsBot = false)
                            val id = "mc_${System.currentTimeMillis()}"
                            GamesCloud.setDocument(MANCALA_COL, id, mancalaToDoc(who, m)) { err ->
                                busyCreate = false
                                if (err == null) {
                                    onlineError = null
                                    activeRoomId = id
                                    view = MancalaView.PLAY
                                } else {
                                    onlineError = err
                                }
                            }
                        }
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        when {
                            !onlineReady -> "SIGN IN FOR ONLINE ↗"
                            busyCreate -> "OPENING…"
                            else -> "HOST ONLINE VS $opponent ↗"
                        },
                        style = sans(900, 14.sp, Black, tracking = 0.6.sp),
                    )
                }

                val errMsg = onlineError
                if (!errMsg.isNullOrBlank()) {
                    BasicText(errMsg, style = geo(600, 10.sp, Orange))
                }

                // Expandable compact rules block
                Column(
                    Modifier
                        .fillMaxWidth()
                        .border(1.dp, Paper.copy(alpha = 0.2f))
                        .background(Panel)
                        .press("mc_rules") { showRules = !showRules }
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        BasicText("RULES · 2×6 KALAH", style = geo(700, 10.sp, Paper, tracking = 1.sp))
                        BasicText(if (showRules) "HIDE" else "SHOW", style = geo(700, 10.sp, MANCALA_BRASS, tracking = 1.sp))
                    }
                    if (showRules) {
                        BasicText("• Tap any pit on your column to sow seeds counter-clockwise, skipping opponent's store.", style = sans(500, 12.sp, Paper.copy(alpha = 0.82f), line = 17.sp))
                        BasicText("• EXTRA TURN: Last seed lands in your own store.", style = sans(500, 12.sp, MANCALA_BRASS, line = 17.sp))
                        BasicText("• CAPTURE: Last seed lands in an empty pit on your side while the opposite pit has seeds — claim both!", style = sans(500, 12.sp, Orange, line = 17.sp))
                        BasicText("• END SWEEP: First side to empty ends the match; remaining seeds sweep to their owner's store. Most of 48 wins.", style = sans(500, 12.sp, Paper.copy(alpha = 0.82f), line = 17.sp))
                    }
                }

                if (rooms.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    BasicText("LIVE ROOMS (${rooms.size})", style = geo(700, 10.sp, Mute, tracking = 1.2.sp))
                    rooms.forEach { r ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(Panel)
                                .border(1.dp, Paper.copy(alpha = 0.14f))
                                .press("mcj_${r.id}") {
                                    activeRoomId = r.id
                                    view = MancalaView.PLAY
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                BasicText(r.match.players.joinToString(" VS "), style = sans(900, 14.sp, Paper))
                                BasicText(
                                    "${r.match.storeOf(0)}–${r.match.storeOf(1)} · ${if (r.match.gameOver) "FINISHED" else "${r.match.currentPlayer}'S TURN"}",
                                    style = geo(700, 9.sp, MANCALA_P1),
                                )
                            }
                            BasicText(
                                if (who in r.match.players) "JOIN ↗" else "WATCH",
                                style = geo(700, 10.sp, MANCALA_BRASS),
                            )
                        }
                    }
                }
            }
        }
        return
    }

    // ───────────────────────── Active Gameplay ─────────────────────────
    val match = activeRoom?.match ?: localMatch
    val isOnline = activeRoom != null
    val myTurn = !isOnline || match.currentPlayer == who

    var animPits by remember { mutableStateOf<List<Int>?>(null) }
    var activeSowIdx by remember { mutableIntStateOf(-1) }
    var captureFlashRow by remember { mutableIntStateOf(-1) } // 0..5 horizontal pair
    var captureFlashColor by remember { mutableStateOf(Orange) }
    var captureBanner by remember { mutableStateOf<String?>(null) }
    var extraTurnPulse by remember { mutableIntStateOf(-1) } // 0 or 1 store flash
    var animating by remember { mutableStateOf(false) }
    var animToken by remember { mutableIntStateOf(0) }
    var shakePx by remember { mutableFloatStateOf(0f) }
    var clock by remember { mutableFloatStateOf(0f) }
    var seenMoveCount by remember(activeRoomId) { mutableIntStateOf(activeRoom?.match?.moveCount ?: 0) }

    LaunchedEffect(Unit) {
        var prev = 0L
        while (true) {
            withFrameNanos { ns ->
                if (prev == 0L) prev = ns
                val dt = ((ns - prev) / 1e9f).coerceIn(0f, 0.05f)
                prev = ns
                clock += dt
                if (shakePx > 0.1f) shakePx *= 0.84f else shakePx = 0f
            }
        }
    }

    fun clearTransientFx() {
        animToken++
        animPits = null
        activeSowIdx = -1
        captureFlashRow = -1
        captureBanner = null
        extraTurnPulse = -1
        animating = false
    }

    fun playPit(pitIdx: Int, isBotMove: Boolean = false) {
        if (animating || match.gameOver) return
        if (!isBotMove && !myTurn) {
            haptic.performHapticFeedback(Hx.deny)
            return
        }
        val res = MancalaEngine.simulateMove(match, pitIdx)
        if (res == null) {
            haptic.performHapticFeedback(Hx.deny)
            return
        }
        val next = MancalaEngine.applyResult(match, res)
        val roomSnapshot = activeRoom
        val token = ++animToken
        haptic.performHapticFeedback(Hx.tick)

        scope.launch {
            animating = true
            captureFlashRow = -1
            captureBanner = null
            extraTurnPulse = -1

            // Lift highlight on source pit briefly
            val lifted = match.pits.toMutableList()
            lifted[pitIdx] = 0
            activeSowIdx = pitIdx
            animPits = lifted
            delay(130L)

            val stepDelay = when {
                res.steps.size > 12 -> 72L
                res.steps.size > 8 -> 95L
                else -> 125L
            }

            for ((si, step) in res.steps.withIndex()) {
                if (animToken != token) return@launch
                activeSowIdx = step.index
                animPits = step.pitsAfter

                if (step.isCapture) {
                    val row = if (step.index in MancalaEngine.SIDE_0) step.index else 12 - step.index
                    captureFlashRow = row
                    captureFlashColor = if (res.capturedCount >= 5) Orange else mancalaColor(res.actorIdx)
                    captureBanner = if (res.capturedCount >= 5) {
                        "BOOM · CAPTURED ${res.capturedCount}!"
                    } else {
                        "CAPTURED ${res.capturedCount}!"
                    }
                    haptic.performHapticFeedback(Hx.hit)
                    PoolAudio.playPocket()
                    if (res.capturedCount >= 5) {
                        shakePx = 18f
                        MemeAudio.playTrigger("boom")
                    } else {
                        shakePx = 7f
                        MemeAudio.playTrigger("capture")
                    }
                    delay(420L)
                } else if (MancalaEngine.isStore(step.index)) {
                    PoolAudio.playPocket()
                    if (step.landedInOwnStore && res.extraTurn) {
                        extraTurnPulse = res.actorIdx
                        haptic.performHapticFeedback(Hx.open)
                    }
                    delay(stepDelay + 50L)
                } else {
                    PoolAudio.playBallHit((0.26f + (si % 5) * 0.04f).coerceIn(0.15f, 0.55f))
                    delay(stepDelay)
                }
            }

            if (animToken != token) return@launch
            if (res.swept) {
                animPits = res.finalPits
                delay(240L)
            }
            if (res.gameOver && !res.isDraw) {
                MemeAudio.playTrigger("win")
            }

            activeSowIdx = -1
            animPits = null
            animating = false

            if (roomSnapshot != null) {
                seenMoveCount = next.moveCount
                GamesCloud.setDocument(MANCALA_COL, roomSnapshot.id, mancalaToDoc(roomSnapshot.host, next))
            } else {
                localMatch = next
            }

            // Fade capture/extra-turn FX slightly after move commits
            delay(500L)
            if (animToken == token) {
                captureFlashRow = -1
                captureBanner = null
                extraTurnPulse = -1
            }
        }
    }

    // Remote move sounds when online room advances
    LaunchedEffect(activeRoom?.match?.moveCount) {
        val room = activeRoom ?: return@LaunchedEffect
        if (room.match.moveCount > seenMoveCount) {
            seenMoveCount = room.match.moveCount
            when {
                room.match.winnerIdx != null -> MemeAudio.playTrigger("win")
                room.match.lastCapturedCount >= 5 -> {
                    shakePx = 14f
                    MemeAudio.playTrigger("boom")
                }
                room.match.lastCapturedCount > 0 -> MemeAudio.playTrigger("capture")
                else -> PoolAudio.playPocket()
            }
        }
    }

    // Smart Bot turn
    LaunchedEffect(match.moveCount, match.turnIdx, match.gameOver, animating, activeRoomId) {
        if (activeRoomId == null && match.vsBot && !match.gameOver && !animating && match.turnIdx == 1) {
            delay(520L)
            val pick = MancalaEngine.pickBotMove(match)
            if (pick != null) playPit(pick, isBotMove = true)
        }
    }

    val displayPits = animPits ?: match.pits
    val activeColor = mancalaColor(match.turnIdx)
    val banner = captureBanner
    val statusText = when {
        banner != null -> banner
        match.isDraw -> "DRAW · ${match.storeOf(0)}–${match.storeOf(1)}"
        match.winnerIdx != null -> "${match.players[match.winnerIdx]} WINS · ${maxOf(match.storeOf(0), match.storeOf(1))}–${minOf(match.storeOf(0), match.storeOf(1))}"
        animating -> "SOWING…"
        activeRoom == null && match.vsBot && match.turnIdx == 1 -> "BOT THINKING…"
        isOnline && !myTurn -> "WAITING · ${match.currentPlayer}"
        else -> match.lastNote
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(MANCALA_BG)
            .graphicsLayer {
                translationX = sin(clock * 70f) * shakePx
                translationY = cos(clock * 58f) * shakePx * 0.65f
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
            // Top bar
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    "BACK",
                    Modifier
                        .background(Panel)
                        .border(1.dp, Paper.copy(alpha = 0.2f))
                        .press("mc_exit") {
                            clearTransientFx()
                            activeRoomId = null
                            view = MancalaView.LOBBY
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    style = geo(700, 9.sp, Paper, tracking = 1.sp),
                )
                BasicText(
                    statusText,
                    Modifier.weight(1f).padding(horizontal = 8.dp),
                    style = geo(
                        700,
                        10.sp,
                        when {
                            captureBanner != null -> Orange
                            match.gameOver -> MANCALA_BRASS
                            else -> activeColor
                        },
                        tracking = 0.6.sp,
                    ),
                    maxLines = 1,
                )
                if (activeRoom != null && who in match.players) {
                    BasicText(
                        "CLOSE",
                        Modifier
                            .background(Orange)
                            .press("mc_close") {
                                clearTransientFx()
                                GamesCloud.updateDocument(
                                    MANCALA_COL,
                                    activeRoom.id,
                                    mapOf("status" to "closed", "at" to System.currentTimeMillis()),
                                )
                                activeRoomId = null
                                view = MancalaView.LOBBY
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        style = geo(700, 9.sp, Black, tracking = 0.8.sp),
                    )
                } else {
                    BasicText(
                        "RESET",
                        Modifier
                            .background(Panel)
                            .border(1.dp, Paper.copy(alpha = 0.2f))
                            .press("mc_reset") {
                                clearTransientFx()
                                localMatch = MancalaEngine.newMatch(match.players, match.vsBot)
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        style = geo(700, 9.sp, Paper, tracking = 0.8.sp),
                    )
                }
            }

            // Scoreboard strip
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 0).forEach { pIdx ->
                    val name = match.players.getOrElse(pIdx) { "P${pIdx + 1}" }
                    val col = mancalaColor(pIdx)
                    val isNow = match.turnIdx == pIdx && !match.gameOver
                    val sideLeft = MancalaEngine.sideRange(pIdx).sumOf { displayPits[it] }
                    Row(
                        Modifier
                            .weight(1f)
                            .background(if (isNow) col else Panel)
                            .border(1.dp, if (isNow) col else col.copy(alpha = 0.45f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            BasicText(
                                if (isNow) "▸ $name" else name,
                                style = sans(900, 12.sp, if (isNow) Black else col),
                                maxLines = 1,
                            )
                            BasicText(
                                "${if (pIdx == 1) "LEFT ↑" else "RIGHT ↓"} · $sideLeft ON BOARD",
                                style = geo(600, 8.sp, if (isNow) Black.copy(alpha = 0.72f) else Mute),
                                maxLines = 1,
                            )
                        }
                        BasicText(
                            "${displayPits[MancalaEngine.storeIndex(pIdx)]}",
                            style = sans(900, 26.sp, if (isNow) Black else Paper, tracking = (-1).sp),
                        )
                    }
                }
            }

            // Vertical 2×6 Mancala / Pallanguzhi Board (massive thumb-friendly targets!)
            // Flow: P0 right column (0..5) DOWN -> P0 Store (6) -> P1 left column (7..12) UP -> P1 Store (13)
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color(0xFF0E0E10))
                    .border(2.dp, if (match.gameOver) MANCALA_BRASS else activeColor.copy(alpha = 0.78f)),
            ) {
                // TOP STORE — P1 (index 13)
                StoreBar(
                    label = "${match.players.getOrElse(1) { "P2" }} STORE  ←  ↑",
                    count = displayPits[MancalaEngine.STORE_1],
                    accent = MANCALA_P1,
                    isHighlighted = activeSowIdx == MancalaEngine.STORE_1 || extraTurnPulse == 1,
                    isActiveOwner = match.turnIdx == 1 && !match.gameOver,
                    seedOffset = 13,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(68.dp),
                )

                // Hairline divider
                Box(Modifier.fillMaxWidth().height(1.5.dp).background(Paper.copy(alpha = 0.16f)))

                // 6 OPPOSITE-PAIRED ROWS: row 0 -> (12 | 0) ... row 5 -> (7 | 5)
                Column(Modifier.weight(1f).fillMaxWidth()) {
                    for (row in 0 until MancalaEngine.PITS_PER_SIDE) {
                        val p1Idx = 12 - row
                        val p0Idx = row
                        val isCapRow = captureFlashRow == row
                        val p1Legal = !animating && !match.gameOver && myTurn &&
                            match.turnIdx == 1 && MancalaEngine.isLegalMove(match, p1Idx)
                        val p0Legal = !animating && !match.gameOver && myTurn &&
                            match.turnIdx == 0 && MancalaEngine.isLegalMove(match, p0Idx)

                        Row(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .background(if (isCapRow) captureFlashColor.copy(alpha = 0.22f) else Color.Transparent),
                        ) {
                            PitCell(
                                pitIdx = p1Idx,
                                count = displayPits[p1Idx],
                                accent = MANCALA_P1,
                                isLegal = p1Legal,
                                isSowTarget = activeSowIdx == p1Idx,
                                isCapturePair = isCapRow,
                                isLastPlayed = match.lastPit == p1Idx && !animating,
                                sideTag = if (row == 0) "P1" else "",
                                clock = clock,
                                onTap = { playPit(p1Idx) },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )

                            // Center bridge / opposite-capture link rail
                            Box(
                                Modifier
                                    .width(if (isCapRow) 6.dp else 1.5.dp)
                                    .fillMaxHeight()
                                    .background(
                                        if (isCapRow) captureFlashColor else Paper.copy(alpha = 0.14f),
                                    ),
                            )

                            PitCell(
                                pitIdx = p0Idx,
                                count = displayPits[p0Idx],
                                accent = MANCALA_P0,
                                isLegal = p0Legal,
                                isSowTarget = activeSowIdx == p0Idx,
                                isCapturePair = isCapRow,
                                isLastPlayed = match.lastPit == p0Idx && !animating,
                                sideTag = if (row == 5) "P0" else "",
                                clock = clock,
                                onTap = { playPit(p0Idx) },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                        }

                        if (row < MancalaEngine.PITS_PER_SIDE - 1) {
                            Box(Modifier.fillMaxWidth().height(1.dp).background(Paper.copy(alpha = 0.09f)))
                        }
                    }
                }

                // Hairline divider
                Box(Modifier.fillMaxWidth().height(1.5.dp).background(Paper.copy(alpha = 0.16f)))

                // BOTTOM STORE — P0 (index 6)
                StoreBar(
                    label = "↓  →  ${match.players.getOrElse(0) { "P1" }} STORE",
                    count = displayPits[MancalaEngine.STORE_0],
                    accent = MANCALA_P0,
                    isHighlighted = activeSowIdx == MancalaEngine.STORE_0 || extraTurnPulse == 0,
                    isActiveOwner = match.turnIdx == 0 && !match.gameOver,
                    seedOffset = 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(68.dp),
                )
            }

            // Footer total invariant & hint OR game over actions
            if (match.gameOver) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .background(MANCALA_BRASS)
                            .press("mc_rematch") {
                                clearTransientFx()
                                val next = MancalaEngine.newMatch(match.players, match.vsBot)
                                if (activeRoom != null) {
                                    val id = "mc_${System.currentTimeMillis()}"
                                    GamesCloud.setDocument(MANCALA_COL, id, mancalaToDoc(who, next)) { err ->
                                        if (err == null) activeRoomId = id
                                    }
                                } else {
                                    localMatch = next
                                }
                            }
                            .padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("PLAY AGAIN", style = sans(900, 13.sp, Black, tracking = 0.5.sp))
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .background(Paper)
                            .press("mc_lobby") {
                                clearTransientFx()
                                activeRoomId = null
                                view = MancalaView.LOBBY
                            }
                            .padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("LOBBY", style = sans(900, 13.sp, Black, tracking = 0.5.sp))
                    }
                }
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "SEEDS ${displayPits.sum()}/${MancalaEngine.TOTAL_SEEDS}",
                        style = geo(700, 9.sp, Mute, tracking = 0.8.sp),
                    )
                    BasicText(
                        "MOVE ${match.moveCount} · COUNTER-CLOCKWISE",
                        style = geo(700, 9.sp, Mute, tracking = 0.6.sp),
                    )
                }
            }
        }

        // Live reactions & meme soundboard overlay for online rooms
        val roomKey = activeRoomId
        if (roomKey != null) {
            LiveReactionsHost(
                roomKey = roomKey,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 12.dp, bottom = 38.dp),
            )
        }
    }
}

@Composable
private fun StoreBar(
    label: String,
    count: Int,
    accent: Color,
    isHighlighted: Boolean,
    isActiveOwner: Boolean,
    seedOffset: Int,
    modifier: Modifier = Modifier,
) {
    val bg = when {
        isHighlighted -> accent
        isActiveOwner -> accent.copy(alpha = 0.14f)
        else -> Panel
    }
    val fg = if (isHighlighted) Black else accent
    Box(modifier.background(bg)) {
        // Decorative subtle seed dots on background
        Canvas(Modifier.fillMaxSize()) {
            val drawCount = min(count, 24)
            val cols = 8
            val padX = size.width * 0.06f
            val availW = size.width * 0.62f
            val spacingX = availW / cols.toFloat()
            val centerY = size.height * 0.52f
            for (i in 0 until drawCount) {
                val r = i / cols
                val c = i % cols
                val rowOff = (r - 1) * 11f
                val jitterX = (((i * 19 + seedOffset * 7) % 9) - 4) * 1.4f
                val jitterY = (((i * 23 + seedOffset * 5) % 7) - 3) * 1.2f
                val px = padX + c * spacingX + jitterX + 10f
                val py = centerY + rowOff + jitterY
                drawCircle(
                    color = if (isHighlighted) Black.copy(alpha = 0.28f) else accent.copy(alpha = 0.42f),
                    radius = 5.5f,
                    center = Offset(px, py),
                )
            }
        }
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                label,
                style = geo(700, 10.sp, fg, tracking = 1.sp),
                maxLines = 1,
            )
            BasicText(
                count.toString().padStart(2, '0'),
                style = sans(900, 34.sp, if (isHighlighted) Black else Paper, tracking = (-1.5).sp),
            )
        }
    }
}

@Composable
private fun PitCell(
    pitIdx: Int,
    count: Int,
    accent: Color,
    isLegal: Boolean,
    isSowTarget: Boolean,
    isCapturePair: Boolean,
    isLastPlayed: Boolean,
    sideTag: String,
    clock: Float,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = when {
        isSowTarget -> accent
        isCapturePair -> Orange.copy(alpha = 0.28f)
        isLegal -> accent.copy(alpha = 0.08f)
        else -> Color(0xFF101012)
    }
    val pulseAlpha = if (isLegal) 0.45f + 0.35f * sin(clock * 4.5f + pitIdx * 0.5f) else 0.14f
    val latestOnTap by rememberUpdatedState(onTap)

    Box(
        modifier
            .background(bg)
            .border(
                width = when {
                    isSowTarget || isCapturePair -> 2.dp
                    isLegal -> 1.5.dp
                    else -> 0.dp
                },
                color = when {
                    isSowTarget -> Paper
                    isCapturePair -> Orange
                    isLegal -> accent.copy(alpha = pulseAlpha)
                    else -> Color.Transparent
                },
            )
            .pointerInput(pitIdx) {
                detectTapGestures { latestOnTap() }
            }
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        // Tactile Canvas seed cluster inside the pit cavity
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w * 0.44f
            val cy = h * 0.52f
            val bowlR = min(w * 0.34f, h * 0.42f)

            // Recessed geometric pit cavity
            drawCircle(
                color = if (isSowTarget) Black.copy(alpha = 0.22f) else Color(0xFF070708),
                radius = bowlR,
                center = Offset(cx, cy),
            )
            drawCircle(
                color = when {
                    isSowTarget -> Black.copy(alpha = 0.65f)
                    isCapturePair -> Orange
                    isLegal -> accent.copy(alpha = pulseAlpha)
                    isLastPlayed -> Paper.copy(alpha = 0.26f)
                    else -> Paper.copy(alpha = 0.12f)
                },
                radius = bowlR,
                center = Offset(cx, cy),
                style = Stroke(width = if (isSowTarget || isLegal) 2.5f else 1.5f),
            )

            // Deterministic phyllotaxis seed placement
            val drawN = min(count, 16)
            val seedR = (bowlR * when {
                drawN <= 4 -> 0.21f
                drawN <= 8 -> 0.17f
                else -> 0.14f
            }).coerceIn(4f, 10f)
            val goldenAngle = 2.3999632f // ~137.5°
            val maxDist = (bowlR - seedR * 1.45f).coerceAtLeast(1f)
            for (i in 0 until drawN) {
                val frac = if (drawN == 1) 0f else sqrt((i + 0.6f) / drawN.toFloat())
                val ang = i * goldenAngle + pitIdx * 0.85f
                val sx = cx + cos(ang) * maxDist * frac
                val sy = cy + sin(ang) * maxDist * frac
                // Seed base shadow
                drawCircle(
                    color = Black.copy(alpha = 0.55f),
                    radius = seedR,
                    center = Offset(sx + 1.2f, sy + 1.5f),
                )
                // Seed body
                drawCircle(
                    color = when {
                        isSowTarget -> Black
                        isCapturePair -> Orange
                        else -> if (i % 3 == 0) Paper else accent
                    },
                    radius = seedR,
                    center = Offset(sx, sy),
                )
                // Specular highlight dot
                drawCircle(
                    color = if (isSowTarget) accent else Color.White.copy(alpha = 0.72f),
                    radius = seedR * 0.28f,
                    center = Offset(sx - seedR * 0.28f, sy - seedR * 0.28f),
                )
            }
        }

        // Bold tabular seed count on the right side of the pit for instant extra-turn math
        Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 6.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.Center,
        ) {
            BasicText(
                "$count",
                style = sans(
                    900,
                    if (count >= 10) 26.sp else 30.sp,
                    when {
                        isSowTarget -> Black
                        count == 0 -> Mute.copy(alpha = 0.45f)
                        isLegal -> Paper
                        else -> Paper.copy(alpha = 0.7f)
                    },
                    tracking = (-1).sp,
                ),
                textAlign = TextAlign.End,
            )
            if (isLegal) {
                BasicText(
                    "SOW",
                    style = geo(700, 8.sp, if (isSowTarget) Black else accent, tracking = 0.8.sp),
                )
            } else if (sideTag.isNotEmpty()) {
                BasicText(
                    sideTag,
                    style = geo(700, 8.sp, if (isSowTarget) Black else Mute, tracking = 0.8.sp),
                )
            }
        }
    }
}

@Composable
private fun MancalaLobbyGlyph(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val pad = 14f
        val storeW = w * 0.10f
        val innerX = pad + storeW + 10f
        val innerW = w - (pad + storeW + 10f) * 2f
        val cellW = innerW / 6f
        val r = min(cellW * 0.34f, h * 0.17f)

        // Left & right stores
        drawRect(MANCALA_P1.copy(alpha = 0.22f), Offset(pad, pad), Size(storeW, h - pad * 2f))
        drawRect(MANCALA_P1, Offset(pad, pad), Size(storeW, h - pad * 2f), style = Stroke(2f))
        drawRect(MANCALA_P0.copy(alpha = 0.22f), Offset(w - pad - storeW, pad), Size(storeW, h - pad * 2f))
        drawRect(MANCALA_P0, Offset(w - pad - storeW, pad), Size(storeW, h - pad * 2f), style = Stroke(2f))

        // 2×6 pits with 4 crisp seed dots each
        for (row in 0..1) {
            val cy = if (row == 0) h * 0.30f else h * 0.70f
            val col = if (row == 0) MANCALA_P1 else MANCALA_P0
            for (c in 0 until 6) {
                val cx = innerX + (c + 0.5f) * cellW
                drawCircle(Color(0xFF0A0A0C), r, Offset(cx, cy))
                drawCircle(col.copy(alpha = 0.65f), r, Offset(cx, cy), style = Stroke(1.6f))
                val sd = r * 0.38f
                val sr = r * 0.18f
                for ((ox, oy) in listOf(-sd to -sd, sd to -sd, -sd to sd, sd to sd)) {
                    drawCircle(col, sr, Offset(cx + ox, cy + oy))
                }
            }
        }
    }
}
