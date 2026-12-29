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
import androidx.compose.runtime.rememberUpdatedState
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
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private const val UTTT_COLLECTION = "uttt"
private val UtttTargetGold = Color(0xFFFFD60A)
private val UtttXColor = Orange
private val UtttOColor = Mint

private enum class UtttView { LOBBY, PLAY }

private data class UtttRoom(
    val id: String,
    val host: String,
    val status: String,
    val updatedAt: Long,
    val match: UltimateTttEngine.Match,
)

private fun utttToDoc(
    host: String,
    m: UltimateTttEngine.Match,
    status: String = if (m.winner != UltimateTttEngine.OPEN) "done" else "open",
): Map<String, Any> = mapOf(
    "host" to host,
    "status" to status,
    "players" to m.players,
    "cells" to UltimateTttEngine.encodeCells(m.cells),
    "sub" to UltimateTttEngine.encodeSubStatus(m.subStatus),
    "turn" to m.turn,
    "activeBoard" to m.activeBoard,
    "lastBoard" to m.lastBoard,
    "lastCell" to m.lastCell,
    "lastClaimed" to m.lastClaimedBoard,
    "moveCount" to m.moveCount,
    "winner" to m.winner,
    "lastNote" to m.lastNote,
    "at" to System.currentTimeMillis(),
)

private fun utttFromDoc(id: String, d: Map<String, Any?>): UtttRoom? {
    val players = (d["players"] as? List<*>)?.mapNotNull { it?.toString() } ?: return null
    if (players.size < 2) return null
    val cells = UltimateTttEngine.decodeCells(d["cells"]?.toString().orEmpty())
    val subRaw = d["sub"]?.toString().orEmpty()
    val sub = if (subRaw.length == UltimateTttEngine.BOARD_COUNT) {
        UltimateTttEngine.decodeSubStatus(subRaw)
    } else {
        UltimateTttEngine.computeSubStatus(cells)
    }
    val turnRaw = (d["turn"] as? Number)?.toInt() ?: UltimateTttEngine.X
    val turn = if (turnRaw == UltimateTttEngine.O) UltimateTttEngine.O else UltimateTttEngine.X
    val activeRaw = (d["activeBoard"] as? Number)?.toInt() ?: UltimateTttEngine.FREE_BOARD
    val winnerRaw = (d["winner"] as? Number)?.toInt() ?: UltimateTttEngine.evaluateBoard(sub)
    val match = UltimateTttEngine.Match(
        cells = cells,
        subStatus = sub,
        players = players.take(2),
        turn = turn,
        activeBoard = if (activeRaw in 0..8 && sub[activeRaw] == UltimateTttEngine.OPEN) activeRaw else UltimateTttEngine.FREE_BOARD,
        lastBoard = (d["lastBoard"] as? Number)?.toInt() ?: -1,
        lastCell = (d["lastCell"] as? Number)?.toInt() ?: -1,
        lastClaimedBoard = (d["lastClaimed"] as? Number)?.toInt() ?: -1,
        moveCount = (d["moveCount"] as? Number)?.toInt() ?: 0,
        winner = winnerRaw,
        vsBot = false,
        lastNote = d["lastNote"]?.toString().orEmpty(),
    )
    return UtttRoom(
        id = id,
        host = d["host"]?.toString() ?: players.first(),
        status = d["status"]?.toString() ?: "open",
        updatedAt = (d["at"] as? Number)?.toLong() ?: 0L,
        match = match,
    )
}

@Composable
fun UltimateTttScreen(
    who: String,
    onlineReady: Boolean,
    onRequestAuth: () -> Unit = {},
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val haptic = LocalHapticFeedback.current

    var view by remember { mutableStateOf(UtttView.LOBBY) }
    val opponentChoices = remember(who) { EXTENDED_PLAYERS.filter { it != who }.ifEmpty { listOf("ARYK") } }
    var opponentPick by remember(who) { mutableStateOf(opponentChoices.first()) }
    var rooms by remember { mutableStateOf<List<UtttRoom>>(emptyList()) }
    var activeRoomId by remember { mutableStateOf<String?>(null) }
    var localMatch by remember { mutableStateOf(UltimateTttEngine.newMatch(listOf(who, opponentPick))) }
    var busyCreate by remember { mutableStateOf(false) }

    DisposableEffect(onlineReady) {
        val stop = if (onlineReady) {
            GamesCloud.listenCollection(UTTT_COLLECTION) { docs ->
                val now = System.currentTimeMillis()
                rooms = docs.mapNotNull { (id, d) -> utttFromDoc(id, d) }
                    .filter { it.status != "closed" && now - it.updatedAt < 45 * 60_000L }
                    .sortedByDescending { it.updatedAt }
            }
        } else ({})
        onDispose { stop() }
    }

    LaunchedEffect(activeRoomId) { Live.setRoom(activeRoomId ?: "") }
    DisposableEffect(Unit) { onDispose { Live.setRoom("") } }

    val activeRoom = rooms.firstOrNull { it.id == activeRoomId }

    if (view == UtttView.LOBBY) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Black)
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
        ) {
            // Swiss brutalist full-bleed header slab
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(UtttXColor)
                    .padding(horizontal = 20.dp, vertical = 22.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "9×9 FRACTAL · 2 PLAYERS",
                        style = geo(700, 10.sp, Black, tracking = 1.sp),
                    )
                    BasicText(
                        "BACK",
                        Modifier
                            .background(Black)
                            .press("uttt_back", onBack)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        style = geo(700, 10.sp, UtttXColor, tracking = 1.sp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                BasicText(
                    "ULTIMATE",
                    style = sans(900, 52.sp, Black, tracking = (-2.4).sp, line = 46.sp),
                )
                BasicText(
                    "TIC·TAC·TOE",
                    style = sans(900, 44.sp, Black, tracking = (-2.0).sp, line = 40.sp),
                )
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Crisp rule strip
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Panel)
                        .border(1.dp, Paper.copy(alpha = 0.14f))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MiniFractalIcon(Modifier.size(44.dp))
                    BasicText(
                        "Your cell sends your rival to the matching sub-board. Take 3 boards in a row to win.",
                        Modifier.weight(1f),
                        style = sans(600, 12.sp, Paper.copy(alpha = 0.88f), line = 16.sp),
                    )
                }

                // Opponent picker
                BasicText("OPPONENT (YOU PLAY X)", style = geo(700, 10.sp, Mute, tracking = 1.2.sp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    opponentChoices.forEach { p ->
                        val on = p == opponentPick
                        Box(
                            Modifier
                                .background(if (on) UtttOColor else Panel)
                                .border(1.dp, if (on) UtttOColor else Paper.copy(alpha = 0.18f))
                                .press("uttt_opp_$p") { opponentPick = p }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            BasicText(
                                PLAYER_NAMES[p]?.uppercase() ?: p,
                                style = sans(900, 12.sp, if (on) Black else Paper, tracking = 0.4.sp),
                            )
                        }
                    }
                }

                // Local modes
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .background(Paper)
                            .press("uttt_local") {
                                activeRoomId = null
                                localMatch = UltimateTttEngine.newMatch(listOf(who, opponentPick), vsBot = false)
                                view = UtttView.PLAY
                            }
                            .padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("↙ PASS & PLAY", style = sans(900, 13.sp, Black, tracking = 0.4.sp))
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .background(UtttOColor)
                            .press("uttt_bot") {
                                activeRoomId = null
                                localMatch = UltimateTttEngine.newMatch(listOf(who, "BOT"), vsBot = true)
                                view = UtttView.PLAY
                            }
                            .padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("VS BOT", style = sans(900, 13.sp, Black, tracking = 0.4.sp))
                    }
                }

                // Online host button
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(UtttXColor)
                        .press("uttt_online") {
                            if (!onlineReady) {
                                onRequestAuth()
                                return@press
                            }
                            if (busyCreate) return@press
                            busyCreate = true
                            val m = UltimateTttEngine.newMatch(listOf(who, opponentPick), vsBot = false)
                            val id = "uttt_${System.currentTimeMillis()}"
                            GamesCloud.setDocument(UTTT_COLLECTION, id, utttToDoc(who, m)) { err ->
                                busyCreate = false
                                if (err == null) {
                                    activeRoomId = id
                                    view = UtttView.PLAY
                                }
                            }
                        }
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        if (!onlineReady) "SIGN IN FOR ONLINE ↗"
                        else if (busyCreate) "OPENING…"
                        else "HOST ONLINE ↗",
                        style = sans(900, 14.sp, Black, tracking = 0.6.sp),
                    )
                }

                // Live rooms
                if (rooms.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    BasicText("LIVE ROOMS (${rooms.size})", style = geo(700, 10.sp, Mute, tracking = 1.2.sp))
                    rooms.forEach { r ->
                        val isPlayer = who in r.match.players
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(Panel)
                                .border(1.dp, Paper.copy(alpha = 0.14f))
                                .press("uttt_join_${r.id}") {
                                    activeRoomId = r.id
                                    view = UtttView.PLAY
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                BasicText(
                                    r.match.players.joinToString("  ×  "),
                                    style = sans(800, 14.sp, Paper),
                                )
                                BasicText(
                                    "${r.match.xCount}–${r.match.oCount} · ${r.match.lastNote.ifBlank { "${r.match.currentPlayer}'S TURN" }}",
                                    style = geo(700, 9.sp, if (r.match.winner != UltimateTttEngine.OPEN) UtttTargetGold else UtttOColor),
                                    maxLines = 1,
                                )
                            }
                            BasicText(
                                if (isPlayer) "JOIN ↗" else "WATCH",
                                style = geo(700, 10.sp, UtttXColor, tracking = 0.6.sp),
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
    val activeColor = when (match.winner) {
        UltimateTttEngine.X -> UtttXColor
        UltimateTttEngine.O -> UtttOColor
        UltimateTttEngine.DRAW -> Mute
        else -> if (match.turn == UltimateTttEngine.X) UtttXColor else UtttOColor
    }

    var clock by remember { mutableFloatStateOf(0f) }
    var shakePx by remember { mutableFloatStateOf(0f) }
    var popMoveAt by remember { mutableFloatStateOf(-10f) }
    var popClaimAt by remember { mutableFloatStateOf(-10f) }
    var seenMoveCount by remember(activeRoomId) { mutableIntStateOf(activeRoom?.match?.moveCount ?: 0) }
    var botThinking by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        var prev = 0L
        while (true) {
            withFrameNanos { ns ->
                if (prev == 0L) prev = ns
                val dt = ((ns - prev) / 1e9f).coerceIn(0f, 0.05f)
                prev = ns
                clock += dt
                if (shakePx > 0.1f) shakePx *= 0.85f else shakePx = 0f
            }
        }
    }

    fun applyMove(boardIdx: Int, cellIdx: Int, isBotMove: Boolean = false) {
        if (match.winner != UltimateTttEngine.OPEN) return
        if (activeRoomId != null && activeRoom == null) return
        if (!isBotMove && (!myTurn || botThinking)) {
            haptic.performHapticFeedback(Hx.deny)
            return
        }
        val res = UltimateTttEngine.playMove(match, boardIdx, cellIdx)
        if (res == null) {
            if (!isBotMove) haptic.performHapticFeedback(Hx.deny)
            return
        }

        popMoveAt = clock
        if (res.wonMatch) {
            shakePx = 18f
            popClaimAt = clock
            haptic.performHapticFeedback(Hx.hit)
            MemeAudio.playTrigger("win")
        } else if (res.claimedBoard != -1) {
            shakePx = 11f
            popClaimAt = clock
            haptic.performHapticFeedback(Hx.hit)
            MemeAudio.playTrigger("boom")
        } else if (res.drewMatch) {
            haptic.performHapticFeedback(Hx.land)
            PoolAudio.playPocket()
        } else {
            haptic.performHapticFeedback(Hx.tick)
            PoolAudio.playStrike(0.55f)
        }

        val roomNow = activeRoom
        if (roomNow != null) {
            seenMoveCount = res.match.moveCount
            GamesCloud.setDocument(UTTT_COLLECTION, roomNow.id, utttToDoc(roomNow.host, res.match))
        } else {
            localMatch = res.match
        }
    }

    // Remote move feedback
    LaunchedEffect(activeRoom?.match?.moveCount) {
        val room = activeRoom ?: return@LaunchedEffect
        if (room.match.moveCount > seenMoveCount) {
            seenMoveCount = room.match.moveCount
            popMoveAt = clock
            when {
                room.match.winner == UltimateTttEngine.X || room.match.winner == UltimateTttEngine.O -> {
                    shakePx = 18f
                    popClaimAt = clock
                    MemeAudio.playTrigger("win")
                }
                room.match.lastClaimedBoard != -1 -> {
                    shakePx = 11f
                    popClaimAt = clock
                    MemeAudio.playTrigger("boom")
                }
                room.match.winner == UltimateTttEngine.DRAW -> {
                    PoolAudio.playPocket()
                }
                else -> {
                    PoolAudio.playBallHit(0.55f)
                }
            }
        }
    }

    // Bot AI turn
    LaunchedEffect(match.moveCount, match.turn, match.winner, activeRoomId) {
        if (activeRoom == null && match.vsBot && match.winner == UltimateTttEngine.OPEN && match.currentPlayer == "BOT") {
            botThinking = true
            delay(420L)
            val pick = UltimateTttEngine.pickBotMove(match)
            botThinking = false
            if (pick != null) applyMove(pick.first, pick.second, isBotMove = true)
        } else {
            botThinking = false
        }
    }

    val macroWinLine = remember(match.subStatus, match.winner) {
        if (match.winner == UltimateTttEngine.X || match.winner == UltimateTttEngine.O) {
            UltimateTttEngine.winningLine(match.subStatus, match.winner)
        } else {
            null
        }
    }

    val headerText = when {
        match.winner == UltimateTttEngine.X || match.winner == UltimateTttEngine.O ->
            "${match.winnerName ?: ""} WINS!"
        match.winner == UltimateTttEngine.DRAW -> "MACRO DRAW"
        match.activeBoard == UltimateTttEngine.FREE_BOARD -> "FREE CHOICE"
        else -> "BOARD #${match.activeBoard + 1}"
    }

    val subHint = when {
        match.winner == UltimateTttEngine.X || match.winner == UltimateTttEngine.O ->
            "MATCH COMPLETE · ${match.xCount}–${match.oCount} SUB-BOARDS"
        match.winner == UltimateTttEngine.DRAW ->
            "ALL 9 SUB-BOARDS RESOLVED · ${match.xCount}–${match.oCount}"
        botThinking -> "BOT IS CALCULATING…"
        !myTurn -> "WAITING FOR ${match.currentPlayer}…"
        match.activeBoard == UltimateTttEngine.FREE_BOARD -> "PLAY ANY OPEN SUB-BOARD"
        else -> "TAP A CELL IN GLOWING BOARD #${match.activeBoard + 1}"
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Black)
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
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                        .press("uttt_exit") {
                            activeRoomId = null
                            view = UtttView.LOBBY
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    style = geo(700, 9.sp, Paper, tracking = 1.sp),
                )
                BasicText(
                    headerText,
                    style = geo(700, 11.sp, if (match.winner != UltimateTttEngine.OPEN) UtttTargetGold else activeColor, tracking = 0.8.sp),
                    maxLines = 1,
                )
                val roomNow = activeRoom
                if (roomNow != null && who in match.players) {
                    BasicText(
                        "CLOSE",
                        Modifier
                            .background(UtttXColor)
                            .press("uttt_close") {
                                GamesCloud.updateDocument(
                                    UTTT_COLLECTION,
                                    roomNow.id,
                                    mapOf("status" to "closed", "at" to System.currentTimeMillis()),
                                )
                                activeRoomId = null
                                view = UtttView.LOBBY
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        style = geo(700, 9.sp, Black, tracking = 0.8.sp),
                    )
                } else {
                    BasicText(
                        "MOVE ${match.moveCount}",
                        style = geo(700, 9.sp, Mute, tracking = 0.8.sp),
                    )
                }
            }

            // Scoreboard strip (X vs O)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlayerStripCard(
                    label = match.players.getOrNull(0) ?: "X",
                    mark = UltimateTttEngine.X,
                    boardsWon = match.xCount,
                    isActive = match.winner == UltimateTttEngine.OPEN && match.turn == UltimateTttEngine.X,
                    isWinner = match.winner == UltimateTttEngine.X,
                    accent = UtttXColor,
                    modifier = Modifier.weight(1f),
                )
                PlayerStripCard(
                    label = match.players.getOrNull(1) ?: "O",
                    mark = UltimateTttEngine.O,
                    boardsWon = match.oCount,
                    isActive = match.winner == UltimateTttEngine.OPEN && match.turn == UltimateTttEngine.O,
                    isWinner = match.winner == UltimateTttEngine.O,
                    accent = UtttOColor,
                    modifier = Modifier.weight(1f),
                )
            }

            // Center-aligned 9x9 fractal board
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                val pulse = 0.5f + 0.5f * sin(clock * 5.2f)
                val movePop = ((clock - popMoveAt) / 0.18f).coerceIn(0f, 1f)
                val claimPop = ((clock - popClaimAt) / 0.28f).coerceIn(0f, 1f)

                val latestApplyMove by rememberUpdatedState<(Int, Int) -> Unit> { b, c -> applyMove(b, c) }
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .background(Panel)
                        .border(2.dp, Paper.copy(alpha = 0.85f))
                        .pointerInput(activeRoomId, activeRoom?.id, match.activeBoard, match.turn, match.winner, match.moveCount, myTurn, botThinking) {
                            detectTapGestures { offset ->
                                val boardW = size.width / 3f
                                val boardH = size.height / 3f
                                val mc = (offset.x / boardW).toInt().coerceIn(0, 2)
                                val mr = (offset.y / boardH).toInt().coerceIn(0, 2)
                                val boardIdx = mr * 3 + mc

                                val innerPad = min(boardW, boardH) * 0.065f
                                val playableW = boardW - innerPad * 2f
                                val playableH = boardH - innerPad * 2f
                                val localX = (offset.x - mc * boardW - innerPad).coerceIn(0f, playableW - 0.01f)
                                val localY = (offset.y - mr * boardH - innerPad).coerceIn(0f, playableH - 0.01f)
                                val lc = (localX / (playableW / 3f)).toInt().coerceIn(0, 2)
                                val lr = (localY / (playableH / 3f)).toInt().coerceIn(0, 2)
                                val cellIdx = lr * 3 + lc

                                latestApplyMove(boardIdx, cellIdx)
                            }
                        },
                ) {
                    val total = min(size.width, size.height)
                    val ox = (size.width - total) / 2f
                    val oy = (size.height - total) / 2f
                    val subSize = total / 3f
                    val innerPad = subSize * 0.065f
                    val playableSub = subSize - innerPad * 2f
                    val innerCell = playableSub / 3f

                    // 1. Sub-boards background, mini grids, cells, and won/drawn stamps
                    for (b in 0 until 9) {
                        val mr = b / 3
                        val mc = b % 3
                        val bx = ox + mc * subSize
                        val by = oy + mr * subSize
                        val status = match.subStatus[b]
                        val isTarget = match.isPlayableBoard(b)
                        val isForcedSingle = isTarget && match.activeBoard == b

                        // Background tint
                        val bgColor = when {
                            status == UltimateTttEngine.X -> UtttXColor.copy(alpha = 0.14f)
                            status == UltimateTttEngine.O -> UtttOColor.copy(alpha = 0.14f)
                            status == UltimateTttEngine.DRAW -> Black.copy(alpha = 0.55f)
                            isForcedSingle -> UtttTargetGold.copy(alpha = 0.07f + 0.06f * pulse)
                            isTarget -> activeColor.copy(alpha = 0.04f + 0.03f * pulse)
                            else -> Black.copy(alpha = 0.35f)
                        }
                        drawRect(bgColor, Offset(bx, by), Size(subSize, subSize))

                        // Subtle inner cell grid lines
                        val gridAlpha = when {
                            status != UltimateTttEngine.OPEN -> 0.10f
                            isForcedSingle -> 0.34f
                            isTarget -> 0.24f
                            else -> 0.12f
                        }
                        val gridCol = if (isForcedSingle) UtttTargetGold.copy(alpha = gridAlpha) else Paper.copy(alpha = gridAlpha)
                        for (k in 1..2) {
                            val gx = bx + innerPad + k * innerCell
                            drawLine(gridCol, Offset(gx, by + innerPad), Offset(gx, by + innerPad + playableSub), strokeWidth = 1.6f)
                            val gy = by + innerPad + k * innerCell
                            drawLine(gridCol, Offset(bx + innerPad, gy), Offset(bx + innerPad + playableSub, gy), strokeWidth = 1.6f)
                        }

                        // Mini X / O marks
                        val subCells = match.subBoard(b)
                        val markAlpha = when {
                            status != UltimateTttEngine.OPEN -> 0.28f
                            isTarget -> 1.0f
                            else -> 0.52f
                        }
                        for (c in 0 until 9) {
                            val valMark = subCells[c]
                            val lr = c / 3
                            val lc = c % 3
                            val cx = bx + innerPad + lc * innerCell
                            val cy = by + innerPad + lr * innerCell
                            val isLast = b == match.lastBoard && c == match.lastCell

                            if (isLast) {
                                val lastCol = if (valMark == UltimateTttEngine.X) UtttXColor else UtttOColor
                                drawRect(
                                    lastCol.copy(alpha = 0.18f),
                                    Offset(cx + 2f, cy + 2f),
                                    Size(innerCell - 4f, innerCell - 4f),
                                )
                                drawRect(
                                    lastCol.copy(alpha = 0.85f),
                                    Offset(cx + 2f, cy + 2f),
                                    Size(innerCell - 4f, innerCell - 4f),
                                    style = Stroke(width = 2.2f),
                                )
                            }

                            if (valMark == UltimateTttEngine.OPEN) continue
                            val popScale = if (isLast) 0.72f + 0.28f * movePop else 1f
                            val pad = innerCell * (0.22f + (1f - popScale) * 0.18f)
                            if (valMark == UltimateTttEngine.X) {
                                drawBoldX(
                                    topLeft = Offset(cx + pad, cy + pad),
                                    boxSize = innerCell - pad * 2f,
                                    color = UtttXColor.copy(alpha = markAlpha),
                                    stroke = innerCell * 0.15f,
                                )
                            } else if (valMark == UltimateTttEngine.O) {
                                drawBoldO(
                                    center = Offset(cx + innerCell / 2f, cy + innerCell / 2f),
                                    radius = (innerCell - pad * 2f) / 2f,
                                    color = UtttOColor.copy(alpha = markAlpha),
                                    stroke = innerCell * 0.145f,
                                )
                            }
                        }

                        // Thin winning line inside claimed sub-board
                        if (status == UltimateTttEngine.X || status == UltimateTttEngine.O) {
                            val subWin = UltimateTttEngine.winningLine(subCells, status)
                            if (subWin != null) {
                                val p0 = cellCenter(bx + innerPad, by + innerPad, innerCell, subWin[0])
                                val p2 = cellCenter(bx + innerPad, by + innerPad, innerCell, subWin[2])
                                val col = if (status == UltimateTttEngine.X) UtttXColor else UtttOColor
                                drawLine(col.copy(alpha = 0.35f), p0, p2, strokeWidth = innerCell * 0.14f, cap = StrokeCap.Square)
                            }
                        }

                        // Giant won-board or drawn-board stamp
                        if (status != UltimateTttEngine.OPEN) {
                            val stampPop = if (b == match.lastClaimedBoard) 0.80f + 0.20f * claimPop else 1f
                            val stampPad = subSize * (0.14f + (1f - stampPop) * 0.10f)
                            when (status) {
                                UltimateTttEngine.X -> {
                                    // Crisp dark halo under stamp for unmistakable contrast
                                    drawBoldX(
                                        topLeft = Offset(bx + stampPad, by + stampPad),
                                        boxSize = subSize - stampPad * 2f,
                                        color = Black.copy(alpha = 0.55f),
                                        stroke = subSize * 0.16f,
                                    )
                                    drawBoldX(
                                        topLeft = Offset(bx + stampPad, by + stampPad),
                                        boxSize = subSize - stampPad * 2f,
                                        color = UtttXColor,
                                        stroke = subSize * 0.115f,
                                    )
                                }
                                UltimateTttEngine.O -> {
                                    val rad = (subSize - stampPad * 2f) / 2f
                                    drawBoldO(
                                        center = Offset(bx + subSize / 2f, by + subSize / 2f),
                                        radius = rad,
                                        color = Black.copy(alpha = 0.55f),
                                        stroke = subSize * 0.155f,
                                    )
                                    drawBoldO(
                                        center = Offset(bx + subSize / 2f, by + subSize / 2f),
                                        radius = rad,
                                        color = UtttOColor,
                                        stroke = subSize * 0.11f,
                                    )
                                }
                                UltimateTttEngine.DRAW -> {
                                    val s = subSize * 0.24f
                                    // Bold brutalist diagonal hatch + center bar
                                    drawLine(
                                        Mute.copy(alpha = 0.45f),
                                        Offset(bx + s, by + subSize - s),
                                        Offset(bx + subSize - s, by + s),
                                        strokeWidth = subSize * 0.06f,
                                        cap = StrokeCap.Square,
                                    )
                                    drawLine(
                                        Mute.copy(alpha = 0.85f),
                                        Offset(bx + s, by + subSize / 2f),
                                        Offset(bx + subSize - s, by + subSize / 2f),
                                        strokeWidth = subSize * 0.085f,
                                        cap = StrokeCap.Square,
                                    )
                                }
                            }
                        }
                    }

                    // 2. Heavy brutalist macro-board dividers
                    for (k in 1..2) {
                        val vx = ox + k * subSize
                        drawLine(Paper.copy(alpha = 0.88f), Offset(vx, oy), Offset(vx, oy + total), strokeWidth = 5.5f)
                        val hy = oy + k * subSize
                        drawLine(Paper.copy(alpha = 0.88f), Offset(ox, hy), Offset(ox + total, hy), strokeWidth = 5.5f)
                    }

                    // 3. Bright glowing target outline(s) drawn ABOVE macro dividers
                    for (b in 0 until 9) {
                        if (!match.isPlayableBoard(b)) continue
                        val mr = b / 3
                        val mc = b % 3
                        val bx = ox + mc * subSize
                        val by = oy + mr * subSize
                        val isForced = match.activeBoard == b
                        val rimColor = if (isForced) UtttTargetGold else activeColor
                        val haloAlpha = if (isForced) 0.34f + 0.30f * pulse else 0.16f + 0.16f * pulse
                        val strokeW = if (isForced) 5.5f else 3.2f
                        val inset = strokeW * 0.65f

                        // Outer soft glow ring
                        drawRect(
                            rimColor.copy(alpha = haloAlpha),
                            Offset(bx + inset, by + inset),
                            Size(subSize - inset * 2f, subSize - inset * 2f),
                            style = Stroke(width = if (isForced) 14f else 7f),
                        )
                        // Sharp bright core rim
                        drawRect(
                            rimColor.copy(alpha = if (isForced) 0.96f else 0.72f + 0.2f * pulse),
                            Offset(bx + inset, by + inset),
                            Size(subSize - inset * 2f, subSize - inset * 2f),
                            style = Stroke(width = strokeW),
                        )
                        // Corner bracket ticks on forced target board
                        if (isForced) {
                            val tick = subSize * 0.13f
                            val bw = 7f
                            val c = Paper
                            drawLine(c, Offset(bx + inset, by + inset), Offset(bx + inset + tick, by + inset), bw, StrokeCap.Square)
                            drawLine(c, Offset(bx + inset, by + inset), Offset(bx + inset, by + inset + tick), bw, StrokeCap.Square)
                            drawLine(c, Offset(bx + subSize - inset, by + inset), Offset(bx + subSize - inset - tick, by + inset), bw, StrokeCap.Square)
                            drawLine(c, Offset(bx + subSize - inset, by + inset), Offset(bx + subSize - inset, by + inset + tick), bw, StrokeCap.Square)
                            drawLine(c, Offset(bx + inset, by + subSize - inset), Offset(bx + inset + tick, by + subSize - inset), bw, StrokeCap.Square)
                            drawLine(c, Offset(bx + inset, by + subSize - inset), Offset(bx + inset, by + subSize - inset - tick), bw, StrokeCap.Square)
                            drawLine(c, Offset(bx + subSize - inset, by + subSize - inset), Offset(bx + subSize - inset - tick, by + subSize - inset), bw, StrokeCap.Square)
                            drawLine(c, Offset(bx + subSize - inset, by + subSize - inset), Offset(bx + subSize - inset, by + subSize - inset - tick), bw, StrokeCap.Square)
                        }
                    }

                    // 4. Giant macro-board winning strike line
                    if (macroWinLine != null) {
                        val p0 = cellCenter(ox, oy, subSize, macroWinLine[0])
                        val p2 = cellCenter(ox, oy, subSize, macroWinLine[2])
                        drawLine(
                            Black.copy(alpha = 0.7f),
                            p0,
                            p2,
                            strokeWidth = subSize * 0.18f,
                            cap = StrokeCap.Square,
                        )
                        drawLine(
                            UtttTargetGold,
                            p0,
                            p2,
                            strokeWidth = subSize * 0.11f,
                            cap = StrokeCap.Square,
                        )
                    }
                }
            }

            // Bottom instruction strip
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(Panel)
                    .border(1.dp, if (match.winner != UltimateTttEngine.OPEN) UtttTargetGold.copy(alpha = 0.8f) else activeColor.copy(alpha = 0.55f))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    subHint,
                    style = geo(700, 10.sp, if (match.winner != UltimateTttEngine.OPEN) UtttTargetGold else Paper, tracking = 0.8.sp),
                    maxLines = 1,
                )
            }

            if (match.winner != UltimateTttEngine.OPEN) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .background(UtttOColor)
                            .press("uttt_rematch") {
                                val next = UltimateTttEngine.newMatch(match.players, match.vsBot)
                                val roomNow = activeRoom
                                if (roomNow != null) {
                                    val id = "uttt_${System.currentTimeMillis()}"
                                    GamesCloud.setDocument(UTTT_COLLECTION, id, utttToDoc(who, next)) { err ->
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
                            .press("uttt_lobby") {
                                activeRoomId = null
                                view = UtttView.LOBBY
                            }
                            .padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("LOBBY", style = sans(900, 13.sp, Black, tracking = 0.5.sp))
                    }
                }
            } else {
                Spacer(Modifier.height(2.dp))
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

@Composable
private fun PlayerStripCard(
    label: String,
    mark: Int,
    boardsWon: Int,
    isActive: Boolean,
    isWinner: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val fill = when {
        isWinner -> UtttTargetGold
        isActive -> accent
        else -> Panel
    }
    val fg = if (isActive || isWinner) Black else Paper
    val glyphColor = if (isActive || isWinner) Black else accent
    Row(
        modifier
            .background(fill)
            .border(1.5.dp, if (isWinner) UtttTargetGold else accent.copy(alpha = if (isActive) 1f else 0.55f))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Canvas(Modifier.size(18.dp)) {
            if (mark == UltimateTttEngine.X) {
                drawBoldX(Offset(2f, 2f), size.minDimension - 4f, glyphColor, stroke = 4.2f)
            } else {
                drawBoldO(Offset(size.width / 2f, size.height / 2f), size.minDimension / 2f - 2.5f, glyphColor, stroke = 3.8f)
            }
        }
        Column(Modifier.weight(1f)) {
            BasicText(label, style = sans(900, 12.sp, fg), maxLines = 1)
            BasicText(
                if (isWinner) "WINNER" else if (isActive) "YOUR TURN" else "WAITING",
                style = geo(700, 8.sp, fg.copy(alpha = 0.72f), tracking = 0.7.sp),
                maxLines = 1,
            )
        }
        BasicText(
            "$boardsWon",
            style = sans(900, 20.sp, fg),
        )
    }
}

@Composable
private fun MiniFractalIcon(modifier: Modifier = Modifier) {
    Canvas(modifier.background(Black).border(1.dp, Paper.copy(alpha = 0.35f))) {
        val step = size.minDimension / 3f
        for (k in 1..2) {
            drawLine(Paper.copy(alpha = 0.7f), Offset(k * step, 0f), Offset(k * step, size.height), strokeWidth = 2f)
            drawLine(Paper.copy(alpha = 0.7f), Offset(0f, k * step), Offset(size.width, k * step), strokeWidth = 2f)
        }
        // Highlight center sub-board
        drawRect(UtttTargetGold.copy(alpha = 0.25f), Offset(step, step), Size(step, step))
        drawRect(UtttTargetGold, Offset(step + 1.5f, step + 1.5f), Size(step - 3f, step - 3f), style = Stroke(2.5f))
        // Mini X and O stamps
        drawBoldX(Offset(step * 0.22f, step * 0.22f), step * 0.56f, UtttXColor, stroke = 3.2f)
        drawBoldO(Offset(step * 2.5f, step * 2.5f), step * 0.28f, UtttOColor, stroke = 3f)
    }
}

private fun cellCenter(originX: Float, originY: Float, cellSize: Float, idx: Int): Offset {
    val r = idx / 3
    val c = idx % 3
    return Offset(originX + (c + 0.5f) * cellSize, originY + (r + 0.5f) * cellSize)
}

private fun DrawScope.drawBoldX(
    topLeft: Offset,
    boxSize: Float,
    color: Color,
    stroke: Float,
) {
    val x0 = topLeft.x
    val y0 = topLeft.y
    val x1 = x0 + boxSize
    val y1 = y0 + boxSize
    drawLine(color, Offset(x0, y0), Offset(x1, y1), strokeWidth = stroke, cap = StrokeCap.Square)
    drawLine(color, Offset(x1, y0), Offset(x0, y1), strokeWidth = stroke, cap = StrokeCap.Square)
}

private fun DrawScope.drawBoldO(
    center: Offset,
    radius: Float,
    color: Color,
    stroke: Float,
) {
    if (radius <= 0f) return
    drawCircle(
        color = color,
        radius = radius,
        center = center,
        style = Stroke(width = stroke),
    )
}
