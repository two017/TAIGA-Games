package app.taiga.games

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private const val COL_CONNECT4 = "connect4"

private enum class Connect4View { LOBBY, PLAY }

private val C4_GOLD = Color(0xFFFFD60A)
private val C4_BOARD_BG = Color(0xFF101012)
private val C4_SLOT_BG = Color(0xFF050506)

private fun c4DiscColor(idx: Int): Color = when (idx) {
    0 -> Orange
    1 -> C4_GOLD
    else -> Mute
}

private fun c4DiscRim(idx: Int): Color = when (idx) {
    0 -> Color(0xFFFF8A78)
    1 -> Color(0xFFFFF3A1)
    else -> Paper
}

private data class Connect4Room(
    val id: String,
    val host: String,
    val status: String,
    val updatedAt: Long,
    val match: Connect4Engine.Match,
)

private fun c4ToDoc(
    host: String,
    m: Connect4Engine.Match,
    status: String = if (m.isOver) "done" else "open",
): Map<String, Any> = mapOf(
    "host" to host,
    "status" to status,
    "mode" to m.mode.name,
    "players" to m.players,
    "board" to Connect4Engine.encodeBoard(m.board),
    "turnIdx" to m.turnIdx,
    "moveCount" to m.moveCount,
    "winnerIdx" to (m.winnerIdx ?: -1),
    "isDraw" to m.isDraw,
    "winLine" to m.winLine.joinToString(",") { "${it.col}:${it.row}" },
    "lastCol" to m.lastMoveCol,
    "lastRow" to m.lastMoveRow,
    "lastPop" to m.lastMovePop,
    "lastBlocked" to m.lastBlocked,
    "lastDoubleWin" to m.lastDoubleWin,
    "lastNote" to m.lastNote,
    "at" to System.currentTimeMillis(),
)

private fun parseWinLine(raw: String): List<Connect4Engine.Pos> {
    if (raw.isBlank()) return emptyList()
    return raw.split(',').mapNotNull { tok ->
        val parts = tok.split(':')
        if (parts.size != 2) return@mapNotNull null
        val c = parts[0].toIntOrNull() ?: return@mapNotNull null
        val r = parts[1].toIntOrNull() ?: return@mapNotNull null
        if (c in 0 until Connect4Engine.COLS && r in 0 until Connect4Engine.ROWS) {
            Connect4Engine.Pos(c, r)
        } else null
    }
}

private fun c4FromDoc(id: String, d: Map<String, Any?>): Connect4Room? {
    val players = (d["players"] as? List<*>)?.mapNotNull { it?.toString() } ?: return null
    if (players.size < 2) return null
    val mode = runCatching { Connect4Engine.Mode.valueOf(d["mode"]?.toString() ?: "") }
        .getOrDefault(Connect4Engine.Mode.CLASSIC)
    val board = Connect4Engine.decodeBoard(d["board"]?.toString() ?: "")
    val wRaw = (d["winnerIdx"] as? Number)?.toInt() ?: -1
    val m = Connect4Engine.Match(
        mode = mode,
        players = players.take(2),
        board = board,
        turnIdx = ((d["turnIdx"] as? Number)?.toInt() ?: 0).coerceIn(0, 1),
        moveCount = (d["moveCount"] as? Number)?.toInt() ?: 0,
        winnerIdx = if (wRaw in 0..1) wRaw else null,
        isDraw = (d["isDraw"] as? Boolean) ?: false,
        winLine = parseWinLine(d["winLine"]?.toString().orEmpty()),
        lastMoveCol = (d["lastCol"] as? Number)?.toInt() ?: -1,
        lastMoveRow = (d["lastRow"] as? Number)?.toInt() ?: -1,
        lastMovePop = (d["lastPop"] as? Boolean) ?: false,
        lastBlocked = (d["lastBlocked"] as? Boolean) ?: false,
        lastDoubleWin = (d["lastDoubleWin"] as? Boolean) ?: false,
        lastNote = d["lastNote"]?.toString() ?: "",
    )
    return Connect4Room(
        id = id,
        host = d["host"]?.toString() ?: players.first(),
        status = d["status"]?.toString() ?: "open",
        updatedAt = (d["at"] as? Number)?.toLong() ?: 0L,
        match = m,
    )
}

private data class DropAnim(
    val col: Int,
    val targetRow: Int,
    val playerIdx: Int,
)

private data class PopAnim(
    val col: Int,
    val poppedPlayerIdx: Int,
    val boardBefore: List<Int>,
)

@Composable
fun Connect4Screen(
    who: String,
    onlineReady: Boolean,
    onRequestAuth: () -> Unit = {},
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var view by remember { mutableStateOf(Connect4View.LOBBY) }
    var modePick by remember { mutableStateOf(Connect4Engine.Mode.CLASSIC) }
    var botLevelPick by remember { mutableStateOf(Connect4Engine.BotLevel.SHARP) }
    var opponentPick by remember { mutableStateOf(EXTENDED_PLAYERS.firstOrNull { it != who } ?: "ARYK") }
    var rooms by remember { mutableStateOf<List<Connect4Room>>(emptyList()) }
    var activeRoomId by remember { mutableStateOf<String?>(null) }
    var localMatch by remember {
        mutableStateOf(Connect4Engine.newMatch(Connect4Engine.Mode.CLASSIC, listOf(who, opponentPick)))
    }
    var busyCreate by remember { mutableStateOf(false) }

    DisposableEffect(onlineReady) {
        val stop = if (onlineReady) {
            GamesCloud.listenCollection(COL_CONNECT4) { docs ->
                val now = System.currentTimeMillis()
                rooms = docs.mapNotNull { (id, d) -> c4FromDoc(id, d) }
                    .filter { it.status != "closed" && now - it.updatedAt < 45 * 60_000L }
                    .sortedByDescending { it.updatedAt }
            }
        } else ({})
        onDispose { stop() }
    }

    LaunchedEffect(activeRoomId) { Live.setRoom(activeRoomId ?: "") }
    DisposableEffect(Unit) { onDispose { Live.setRoom("") } }

    val activeRoom = rooms.firstOrNull { it.id == activeRoomId }

    if (view == Connect4View.LOBBY) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Black)
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
        ) {
            // Swiss brutalist full-bleed poster slab
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Orange)
                    .padding(horizontal = 20.dp, vertical = 22.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText("2 PLAYERS · 7×6 GRID", style = geo(700, 10.sp, Black, tracking = 1.sp))
                    BasicText(
                        "BACK",
                        Modifier
                            .background(Black)
                            .press("c4_back", onBack)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        style = geo(700, 10.sp, Orange, tracking = 1.sp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                BasicText("CONNECT", style = sans(900, 54.sp, Black, tracking = (-2.5).sp, line = 46.sp))
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BasicText("FOUR", style = sans(900, 54.sp, Black, tracking = (-2.5).sp, line = 46.sp))
                    // Crisp mini graphic disc stack accent
                    Row(
                        Modifier.padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(Modifier.size(16.dp).background(Black))
                        Box(Modifier.size(16.dp).background(C4_GOLD))
                        Box(Modifier.size(16.dp).background(Paper))
                        Box(Modifier.size(16.dp).background(Black))
                    }
                }
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Mode selector
                BasicText("MODE", style = geo(700, 10.sp, Mute, tracking = 1.2.sp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Connect4Engine.Mode.entries.forEach { md ->
                        val on = md == modePick
                        val fill = if (on) (if (md == Connect4Engine.Mode.POPOUT) C4_GOLD else Orange) else Panel
                        Column(
                            Modifier
                                .weight(1f)
                                .background(fill)
                                .border(1.dp, if (on) fill else Paper.copy(alpha = 0.16f))
                                .press("c4_mode_${md.name}") { modePick = md }
                                .padding(horizontal = 12.dp, vertical = 14.dp),
                        ) {
                            BasicText(
                                md.label,
                                style = sans(900, 15.sp, if (on) Black else Paper, tracking = 0.4.sp),
                            )
                            BasicText(
                                md.subtitle,
                                style = geo(700, 9.sp, if (on) Black.copy(alpha = 0.7f) else Mute, tracking = 0.8.sp),
                            )
                        }
                    }
                }

                if (modePick == Connect4Engine.Mode.POPOUT) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(Panel)
                            .border(1.dp, C4_GOLD.copy(alpha = 0.55f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        BasicText(
                            "POP-OUT: On your turn, drop a disc OR pop one of your own bottom discs to collapse the column. Simultaneous 4-in-a-row goes to the popper!",
                            style = sans(600, 12.sp, Paper.copy(alpha = 0.88f), line = 16.sp),
                        )
                    }
                }

                // Opponent picker
                BasicText("OPPONENT ($who VS $opponentPick)", style = geo(700, 10.sp, Mute, tracking = 1.2.sp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    EXTENDED_PLAYERS.filter { it != who }.forEach { p ->
                        val on = p == opponentPick
                        Box(
                            Modifier
                                .background(if (on) Paper else Panel)
                                .border(1.dp, if (on) Paper else Paper.copy(alpha = 0.18f))
                                .press("c4_op_$p") { opponentPick = p }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            BasicText(p, style = sans(900, 13.sp, if (on) Black else Paper))
                        }
                    }
                }

                // Bot strength picker
                BasicText("BOT LEVEL", style = geo(700, 10.sp, Mute, tracking = 1.2.sp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Connect4Engine.BotLevel.entries.forEach { lvl ->
                        val on = lvl == botLevelPick
                        Box(
                            Modifier
                                .weight(1f)
                                .background(if (on) Mint else Panel)
                                .border(1.dp, if (on) Mint else Paper.copy(alpha = 0.16f))
                                .press("c4_lvl_${lvl.name}") { botLevelPick = lvl }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                lvl.label,
                                style = geo(700, 10.sp, if (on) Black else Paper, tracking = 0.8.sp),
                            )
                        }
                    }
                }

                // Play action slabs
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .background(Paper)
                            .press("c4_local") {
                                activeRoomId = null
                                localMatch = Connect4Engine.newMatch(modePick, listOf(who, opponentPick), vsBot = false)
                                view = Connect4View.PLAY
                            }
                            .padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("↙ PASS & PLAY", style = sans(900, 13.sp, Black, tracking = 0.4.sp))
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .background(C4_GOLD)
                            .press("c4_bot") {
                                activeRoomId = null
                                localMatch = Connect4Engine.newMatch(
                                    mode = modePick,
                                    players = listOf(who, "BOT"),
                                    vsBot = true,
                                    botLevel = botLevelPick,
                                )
                                view = Connect4View.PLAY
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
                        .background(Orange)
                        .press("c4_online") {
                            if (!onlineReady) {
                                onRequestAuth()
                                return@press
                            }
                            if (busyCreate) return@press
                            busyCreate = true
                            val m = Connect4Engine.newMatch(modePick, listOf(who, opponentPick))
                            val id = "c4_${System.currentTimeMillis()}"
                            GamesCloud.setDocument(COL_CONNECT4, id, c4ToDoc(who, m)) { err ->
                                busyCreate = false
                                if (err == null) {
                                    activeRoomId = id
                                    view = Connect4View.PLAY
                                }
                            }
                        }
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        if (!onlineReady) "SIGN IN FOR ONLINE ↗" else if (busyCreate) "OPENING…" else "HOST ONLINE ↗",
                        style = sans(900, 14.sp, Black, tracking = 0.6.sp),
                    )
                }

                if (rooms.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    BasicText("LIVE ROOMS (${rooms.size})", style = geo(700, 10.sp, Mute, tracking = 1.2.sp))
                    rooms.forEach { r ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(Panel)
                                .border(1.dp, Paper.copy(alpha = 0.14f))
                                .press("c4j_${r.id}") {
                                    activeRoomId = r.id
                                    view = Connect4View.PLAY
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                BasicText(
                                    r.match.players.joinToString(" VS "),
                                    style = sans(800, 14.sp, Paper),
                                )
                                BasicText(
                                    "${r.match.mode.label} · ${if (r.match.isOver) "FINISHED" else "${r.match.currentPlayer}'S TURN"}",
                                    style = geo(700, 9.sp, if (r.match.mode == Connect4Engine.Mode.POPOUT) C4_GOLD else Mint),
                                )
                            }
                            BasicText(
                                if (who in r.match.players) "JOIN ↗" else "WATCH",
                                style = geo(700, 10.sp, Orange),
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

    var dropAnim by remember { mutableStateOf<DropAnim?>(null) }
    val dropProgress = remember { Animatable(0f) }
    var popAnim by remember { mutableStateOf<PopAnim?>(null) }
    val popProgress = remember { Animatable(0f) }
    var animating by remember { mutableStateOf(false) }
    var previewCol by remember { mutableIntStateOf(3) }
    var shakePx by remember { mutableFloatStateOf(0f) }
    var clock by remember { mutableFloatStateOf(0f) }
    var seenMoveCount by remember(activeRoomId) { mutableIntStateOf(activeRoom?.match?.moveCount ?: 0) }
    var flashBanner by remember { mutableStateOf<String?>(null) }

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

    LaunchedEffect(flashBanner) {
        if (flashBanner != null) {
            delay(1100L)
            flashBanner = null
        }
    }

    fun executeMove(move: Connect4Engine.Move, isBotMove: Boolean = false) {
        if (animating || match.isOver) return
        if (activeRoomId != null && activeRoom == null) return
        if (!isBotMove && !myTurn) return
        val res = Connect4Engine.playMove(match, move) ?: return
        val next = res.match
        previewCol = move.col
        haptic.performHapticFeedback(Hx.tick)

        scope.launch {
            animating = true
            if (!move.isPop) {
                dropAnim = DropAnim(col = move.col, targetRow = res.landingRow, playerIdx = match.turnIdx)
                dropProgress.snapTo(0f)
                val fallMs = (160 + res.landingRow * 48).coerceIn(180, 420)
                dropProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = fallMs, easing = FastOutLinearInEasing),
                )
                // Tactile bounce settle on impact
                haptic.performHapticFeedback(if (res.blockedThreat) Hx.hit else Hx.land)
                PoolAudio.playBallHit(0.55f + (res.landingRow.toFloat() / Connect4Engine.ROWS) * 0.35f)
                dropAnim = null
            } else {
                val poppedOwner = match.cellAt(move.col, Connect4Engine.ROWS - 1)
                popAnim = PopAnim(col = move.col, poppedPlayerIdx = poppedOwner, boardBefore = match.board)
                popProgress.snapTo(0f)
                shakePx = 12f
                haptic.performHapticFeedback(Hx.hit)
                PoolAudio.playPocket()
                popProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 300, easing = FastOutLinearInEasing),
                )
                popAnim = null
            }

            if (next.winnerIdx != null) {
                shakePx = if (res.isDoubleWin) 20f else 14f
                haptic.performHapticFeedback(Hx.hit)
                MemeAudio.playTrigger("win")
                if (res.isDoubleWin) flashBanner = "DOUBLE 4!"
            } else if (next.isDraw) {
                haptic.performHapticFeedback(Hx.deny)
            } else if (res.poppedDisc || res.blockedThreat) {
                MemeAudio.playTrigger("boom")
                if (res.blockedThreat) flashBanner = if (res.poppedDisc) "POP BLOCK!" else "BLOCKED!"
            }

            if (activeRoom != null) {
                seenMoveCount = next.moveCount
                GamesCloud.setDocument(COL_CONNECT4, activeRoom.id, c4ToDoc(activeRoom.host, next))
            } else {
                localMatch = next
            }
            animating = false
        }
    }

    // Remote move feedback in online rooms
    LaunchedEffect(activeRoom?.match?.moveCount) {
        val room = activeRoom ?: return@LaunchedEffect
        val rm = room.match
        if (rm.moveCount > seenMoveCount) {
            seenMoveCount = rm.moveCount
            previewCol = if (rm.lastMoveCol >= 0) rm.lastMoveCol else previewCol
            when {
                rm.winnerIdx != null -> {
                    shakePx = 12f
                    MemeAudio.playTrigger("win")
                }
                rm.lastMovePop -> {
                    shakePx = 10f
                    PoolAudio.playPocket()
                    MemeAudio.playTrigger("boom")
                }
                rm.lastBlocked -> {
                    flashBanner = "BLOCKED!"
                    PoolAudio.playBallHit(0.75f)
                    MemeAudio.playTrigger("boom")
                }
                else -> PoolAudio.playBallHit(0.62f)
            }
        }
    }

    // Bot turn loop
    LaunchedEffect(match.moveCount, match.turnIdx, match.winnerIdx, match.isDraw, animating) {
        if (activeRoom == null && match.vsBot && !match.isOver && !animating && match.currentPlayer == "BOT") {
            delay(380L)
            val pick = Connect4Engine.pickBotMove(match)
            if (pick != null) executeMove(pick, isBotMove = true)
        }
    }

    val activeColor = when {
        match.winnerIdx != null -> c4DiscColor(match.winnerIdx)
        match.isDraw -> Mute
        else -> c4DiscColor(match.turnIdx)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF070708))
            .graphicsLayer {
                translationX = sin(clock * 70f) * shakePx
                translationY = cos(clock * 55f) * shakePx * 0.65f
            },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header bar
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
                        .press("c4_exit") {
                            activeRoomId = null
                            view = Connect4View.LOBBY
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    style = geo(700, 9.sp, Paper, tracking = 1.sp),
                )
                BasicText(
                    flashBanner ?: match.lastNote,
                    style = geo(
                        700,
                        10.sp,
                        if (match.winnerIdx != null || flashBanner != null) C4_GOLD else activeColor,
                        tracking = 0.7.sp,
                    ),
                    maxLines = 1,
                )
                if (activeRoom != null && who in match.players) {
                    BasicText(
                        "CLOSE",
                        Modifier
                            .background(Orange)
                            .press("c4_close") {
                                GamesCloud.updateDocument(
                                    COL_CONNECT4,
                                    activeRoom.id,
                                    mapOf("status" to "closed", "at" to System.currentTimeMillis()),
                                )
                                activeRoomId = null
                                view = Connect4View.LOBBY
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        style = geo(700, 9.sp, Black, tracking = 0.8.sp),
                    )
                } else {
                    BasicText(
                        match.mode.label,
                        Modifier
                            .background(Panel)
                            .border(1.dp, Paper.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        style = geo(700, 9.sp, if (match.mode == Connect4Engine.Mode.POPOUT) C4_GOLD else Mute, tracking = 0.8.sp),
                    )
                }
            }

            // Player scoreboard slabs
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                match.players.forEachIndexed { idx, p ->
                    val isNow = idx == match.turnIdx && !match.isOver
                    val isWinner = idx == match.winnerIdx
                    val col = c4DiscColor(idx)
                    val filled = isNow || isWinner
                    Row(
                        Modifier
                            .weight(1f)
                            .background(if (filled) col else Panel)
                            .border(
                                width = if (filled) 2.dp else 1.dp,
                                color = if (filled) col else Paper.copy(alpha = 0.16f),
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(12.dp)
                                    .background(if (filled) Black else col),
                            )
                            Column {
                                BasicText(
                                    p,
                                    style = sans(900, 14.sp, if (filled) Black else Paper),
                                    maxLines = 1,
                                )
                                BasicText(
                                    when {
                                        isWinner -> "WINNER"
                                        isNow && isOnline && p != who -> "THINKING"
                                        isNow -> "TO MOVE"
                                        else -> "WAIT"
                                    },
                                    style = geo(700, 8.sp, if (filled) Black.copy(alpha = 0.7f) else Mute, tracking = 0.8.sp),
                                )
                            }
                        }
                        BasicText(
                            "${match.discCount(idx)}",
                            style = sans(900, 20.sp, if (filled) Black else col),
                        )
                    }
                }
            }

            Spacer(Modifier.weight(0.5f))

            // Top column drop indicator rail
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
            ) {
                for (c in 0 until Connect4Engine.COLS) {
                    val legal = !match.isOver && myTurn && !animating && Connect4Engine.canDrop(match, c)
                    val isPreview = c == previewCol && legal
                    Box(
                        Modifier
                            .weight(1f)
                            .height(28.dp)
                            .press("c4_top_$c") {
                                if (legal) executeMove(Connect4Engine.Move(c, isPop = false))
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isPreview) {
                            Canvas(Modifier.size(20.dp)) {
                                drawConnect4Disc(
                                    center = Offset(size.width / 2f, size.height / 2f),
                                    radius = size.minDimension * 0.44f,
                                    playerIdx = match.turnIdx,
                                    highlight = true,
                                )
                            }
                        } else if (legal) {
                            BasicText("▼", style = geo(700, 9.sp, activeColor.copy(alpha = 0.45f)))
                        }
                    }
                }
            }

            // Main 7×6 Connect 4 Board Canvas
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(Connect4Engine.COLS.toFloat() / Connect4Engine.ROWS.toFloat())
                    .background(C4_BOARD_BG)
                    .border(
                        width = 2.dp,
                        color = when {
                            match.winnerIdx != null -> C4_GOLD
                            match.isDraw -> Mute
                            else -> activeColor.copy(alpha = 0.85f)
                        },
                    ),
            ) {
                val activeDrop = dropAnim
                val activePop = popAnim
                val dProg = dropProgress.value
                val pProg = popProgress.value

                Canvas(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(activeRoomId, activeRoom?.id, match.mode, match.moveCount, match.turnIdx, match.isOver, animating, myTurn) {
                            detectTapGestures { offset ->
                                val colW = size.width / Connect4Engine.COLS.toFloat()
                                val col = (offset.x / colW).toInt().coerceIn(0, Connect4Engine.COLS - 1)
                                previewCol = col
                                if (!match.isOver && myTurn && !animating && Connect4Engine.canDrop(match, col)) {
                                    executeMove(Connect4Engine.Move(col, isPop = false))
                                }
                            }
                        },
                ) {
                    val pad = size.width * 0.02f
                    val innerW = size.width - pad * 2f
                    val innerH = size.height - pad * 2f
                    val cellW = innerW / Connect4Engine.COLS
                    val cellH = innerH / Connect4Engine.ROWS
                    val discR = min(cellW, cellH) * 0.40f

                    // Subtle column guide for last move or preview
                    if (match.lastMoveCol in 0 until Connect4Engine.COLS) {
                        drawRect(
                            color = Paper.copy(alpha = 0.045f),
                            topLeft = Offset(pad + match.lastMoveCol * cellW, 0f),
                            size = Size(cellW, size.height),
                        )
                    }

                    // Sharp hairline grid dividers (Swiss brutalist steel frame)
                    val gridCol = Paper.copy(alpha = 0.08f)
                    for (c in 1 until Connect4Engine.COLS) {
                        val x = pad + c * cellW
                        drawLine(gridCol, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    }
                    for (r in 1 until Connect4Engine.ROWS) {
                        val y = pad + r * cellH
                        drawLine(gridCol, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    }

                    // Draw recessed empty slot cutouts first
                    for (r in 0 until Connect4Engine.ROWS) {
                        for (c in 0 until Connect4Engine.COLS) {
                            val cx = pad + (c + 0.5f) * cellW
                            val cy = pad + (r + 0.5f) * cellH
                            drawCircle(C4_SLOT_BG, radius = discR * 1.03f, center = Offset(cx, cy))
                            drawCircle(
                                Paper.copy(alpha = 0.14f),
                                radius = discR * 1.03f,
                                center = Offset(cx, cy),
                                style = Stroke(width = 1.6f),
                            )
                        }
                    }

                    val winSet = match.winLine.toSet()

                    // Draw settled discs (with column shift animation during pop-out)
                    val renderBoard = activePop?.boardBefore ?: match.board
                    for (r in 0 until Connect4Engine.ROWS) {
                        for (c in 0 until Connect4Engine.COLS) {
                            val cell = renderBoard[r * Connect4Engine.COLS + c]
                            if (cell == Connect4Engine.EMPTY) continue

                            val cx = pad + (c + 0.5f) * cellW
                            var cy = pad + (r + 0.5f) * cellH
                            var alpha = 1f

                            if (activePop != null && c == activePop.col) {
                                if (r == Connect4Engine.ROWS - 1) {
                                    // Popped disc falls straight out the bottom
                                    cy += pProg * cellH * 1.45f
                                    alpha = (1f - pProg).coerceIn(0f, 1f)
                                } else {
                                    // Discs above slide smoothly down 1 row
                                    cy += pProg * cellH
                                }
                            }

                            val isWinCell = activePop == null && activeDrop == null && Connect4Engine.Pos(c, r) in winSet
                            val isLastCell = activePop == null && activeDrop == null &&
                                !match.lastMovePop && c == match.lastMoveCol && r == match.lastMoveRow

                            drawConnect4Disc(
                                center = Offset(cx, cy),
                                radius = discR,
                                playerIdx = cell,
                                alpha = alpha,
                                highlight = isWinCell,
                                isLast = isLastCell,
                            )
                        }
                    }

                    // Draw falling disc animation with bounce settle
                    if (activeDrop != null) {
                        val cx = pad + (activeDrop.col + 0.5f) * cellW
                        val startY = pad - cellH * 0.6f
                        val endY = pad + (activeDrop.targetRow + 0.5f) * cellH
                        val yPos = startY + (endY - startY) * bounceDrop(dProg)
                        drawConnect4Disc(
                            center = Offset(cx, yPos),
                            radius = discR,
                            playerIdx = activeDrop.playerIdx,
                            highlight = true,
                        )
                    }

                    // Glowing winning 4-in-a-row line + pulsing halos
                    if (activePop == null && activeDrop == null && match.winLine.size >= 4) {
                        val pulse = 0.55f + 0.45f * sin(clock * 7f)
                        val winCol = c4DiscColor(match.winnerIdx ?: 0)
                        for (pos in match.winLine) {
                            val cx = pad + (pos.col + 0.5f) * cellW
                            val cy = pad + (pos.row + 0.5f) * cellH
                            drawCircle(
                                color = Paper.copy(alpha = 0.35f + pulse * 0.45f),
                                radius = discR * (1.12f + pulse * 0.14f),
                                center = Offset(cx, cy),
                                style = Stroke(width = 4f),
                            )
                        }
                        val first = match.winLine.first()
                        val last = match.winLine.last()
                        val p1 = Offset(pad + (first.col + 0.5f) * cellW, pad + (first.row + 0.5f) * cellH)
                        val p2 = Offset(pad + (last.col + 0.5f) * cellW, pad + (last.row + 0.5f) * cellH)
                        drawLine(
                            color = winCol.copy(alpha = 0.45f + pulse * 0.35f),
                            start = p1,
                            end = p2,
                            strokeWidth = discR * 0.55f,
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = Paper.copy(alpha = 0.95f),
                            start = p1,
                            end = p2,
                            strokeWidth = discR * 0.18f,
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }

            // Pop-Out bottom ejector rail
            if (match.mode == Connect4Engine.Mode.POPOUT) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (c in 0 until Connect4Engine.COLS) {
                        val poppable = !match.isOver && myTurn && !animating && Connect4Engine.canPop(match, c)
                        val fill = if (poppable) activeColor else Panel
                        val fg = if (poppable) Black else Mute.copy(alpha = 0.35f)
                        Box(
                            Modifier
                                .weight(1f)
                                .background(fill)
                                .border(1.dp, if (poppable) activeColor else Paper.copy(alpha = 0.12f))
                                .press("c4_pop_$c") {
                                    if (poppable) executeMove(Connect4Engine.Move(c, isPop = true))
                                }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText("POP", style = geo(700, 8.sp, fg, tracking = 0.5.sp), maxLines = 1)
                        }
                    }
                }
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(Panel)
                        .border(1.dp, Paper.copy(alpha = 0.1f))
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val tip = when {
                        match.isOver -> "MATCH COMPLETE"
                        !myTurn -> "WAITING FOR ${match.currentPlayer}…"
                        else -> "TAP ANY COLUMN TO DROP"
                    }
                    BasicText(tip, style = geo(700, 9.sp, Mute, tracking = 1.sp))
                }
            }

            Spacer(Modifier.weight(0.5f))

            if (match.isOver) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .background(if (match.winnerIdx != null) c4DiscColor(match.winnerIdx) else Mint)
                            .press("c4_rematch") {
                                val next = Connect4Engine.newMatch(
                                    mode = match.mode,
                                    players = match.players,
                                    vsBot = match.vsBot,
                                    botLevel = match.botLevel,
                                )
                                if (activeRoom != null) {
                                    val id = "c4_${System.currentTimeMillis()}"
                                    GamesCloud.setDocument(COL_CONNECT4, id, c4ToDoc(who, next)) { err ->
                                        if (err == null) activeRoomId = id
                                    }
                                } else {
                                    localMatch = next
                                }
                            }
                            .padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("PLAY AGAIN", style = sans(900, 13.sp, Black))
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .background(Paper)
                            .press("c4_lobby") {
                                activeRoomId = null
                                view = Connect4View.LOBBY
                            }
                            .padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("LOBBY", style = sans(900, 13.sp, Black))
                    }
                }
            }
        }

        val roomKey = activeRoomId
        if (roomKey != null) {
            LiveReactionsHost(
                roomKey = roomKey,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 12.dp, bottom = 14.dp),
            )
        }
    }
}

private fun bounceDrop(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return when {
        x < 0.78f -> {
            val k = x / 0.78f
            k * k
        }
        x < 0.91f -> {
            val k = (x - 0.78f) / 0.13f
            1f - sin(k * PI.toFloat()) * 0.11f
        }
        else -> {
            val k = (x - 0.91f) / 0.09f
            1f - sin(k * PI.toFloat()) * 0.03f
        }
    }
}

private fun DrawScope.drawConnect4Disc(
    center: Offset,
    radius: Float,
    playerIdx: Int,
    alpha: Float = 1f,
    highlight: Boolean = false,
    isLast: Boolean = false,
) {
    val body = c4DiscColor(playerIdx).copy(alpha = alpha)
    val rim = c4DiscRim(playerIdx).copy(alpha = alpha * 0.65f)
    drawCircle(body, radius = radius, center = center)
    drawCircle(
        color = Black.copy(alpha = 0.22f * alpha),
        radius = radius * 0.70f,
        center = center,
        style = Stroke(width = radius * 0.11f),
    )
    drawCircle(
        color = rim,
        radius = radius * 0.88f,
        center = center,
        style = Stroke(width = if (highlight) radius * 0.11f else radius * 0.06f),
    )
    if (isLast) {
        drawCircle(color = Black.copy(alpha = 0.88f * alpha), radius = radius * 0.19f, center = center)
        drawCircle(color = Paper.copy(alpha = alpha), radius = radius * 0.09f, center = center)
    }
}
