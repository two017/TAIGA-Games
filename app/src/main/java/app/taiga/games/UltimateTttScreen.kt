package app.taiga.games

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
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
import androidx.compose.ui.draw.clip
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
private val UtttXColor = Brand.Orange
private val UtttOColor = Brand.White
private val UtttTargetColor = Brand.Orange
private val UtttPillMuted = Color(0xFF2E2E2E)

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
    val opponentChoices = remember(who) { EXTENDED_PLAYERS.filter { it != who }.ifEmpty { listOf("ARYK") } + "BOT" }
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

    LaunchedEffect(LiveNav.utttRoomId) {
        val target = LiveNav.utttRoomId ?: return@LaunchedEffect
        LiveNav.utttRoomId = null
        activeRoomId = target
        view = UtttView.PLAY
    }
    LaunchedEffect(activeRoomId) { Live.setRoom(activeRoomId ?: "") }
    DisposableEffect(Unit) { onDispose { Live.setRoom("") } }

    val activeRoom = rooms.firstOrNull { it.id == activeRoomId }

    // ───────────────────────── LOBBY VIEW (SetupPoster) ─────────────────────────
    if (view == UtttView.LOBBY) {
        val vsBot = opponentPick == "BOT"
        val setupNote = when {
            busyCreate -> "Opening..."
            vsBot -> "Solo against BOT. You play X."
            !onlineReady -> "Sign in on Home to play online."
            else -> ""
        }
        SetupPoster(
            who = who,
            word = "ULTIMATE TTT",
            look = BlackLook,
            players = opponentChoices.map { p ->
                Choice(p, p == opponentPick) { opponentPick = p }
            },
            modes = emptyList(),
            settings = emptyList(),
            note = setupNote,
            onBack = onBack,
            offline = {
                activeRoomId = null
                localMatch = UltimateTttEngine.newMatch(
                    players = listOf(who, opponentPick),
                    vsBot = vsBot,
                )
                view = UtttView.PLAY
            },
            online = if (vsBot) null else ({
                if (!onlineReady) {
                    onRequestAuth()
                } else if (!busyCreate) {
                    busyCreate = true
                    val m = UltimateTttEngine.newMatch(listOf(who, opponentPick), vsBot = false)
                    val id = "uttt_${System.currentTimeMillis()}"
                    GamesCloud.setDocument(UTTT_COLLECTION, id, utttToDoc(who, m)) { err ->
                        busyCreate = false
                        if (err == null) {
                            Live.notifyMatchStart(listOf(who, opponentPick), who, "Ultimate TTT", id)
                            activeRoomId = id
                            view = UtttView.PLAY
                        }
                    }
                }
            }),
            rooms = rooms.map { r ->
                val state = when {
                    r.match.winner == UltimateTttEngine.DRAW -> "draw"
                    r.match.winner != UltimateTttEngine.OPEN -> "${r.match.winnerName ?: ""} won"
                    else -> "${r.match.currentPlayer}'s turn"
                }
                SetupRoom(
                    "${r.match.players.joinToString(" v ")} · ${r.match.xCount}-${r.match.oCount} · $state",
                    if (who in r.match.players) "JOIN" else "WATCH",
                ) {
                    activeRoomId = r.id
                    view = UtttView.PLAY
                }
            },
        )
        return
    }

    // ───────────────────────── Active Gameplay ─────────────────────────
    val match = activeRoom?.match ?: localMatch
    val isOnline = activeRoom != null
    val myTurn = !isOnline || match.currentPlayer == who
    val activeColor = when (match.winner) {
        UltimateTttEngine.X -> UtttXColor
        UltimateTttEngine.O -> UtttOColor
        UltimateTttEngine.DRAW -> Brand.White
        else -> if (match.turn == UltimateTttEngine.X) UtttXColor else UtttOColor
    }

    var clock by remember { mutableFloatStateOf(0f) }
    var shakePx by remember { mutableFloatStateOf(0f) }
    var popMoveAt by remember { mutableFloatStateOf(-10f) }
    var popClaimAt by remember { mutableFloatStateOf(-10f) }
    var seenMoveCount by remember(activeRoomId) { mutableIntStateOf(activeRoom?.match?.moveCount ?: 0) }
    var botThinking by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    fun leaveToLobby() {
        menuOpen = false
        activeRoomId = null
        view = UtttView.LOBBY
    }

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

    val subHint = when {
        match.winner == UltimateTttEngine.X || match.winner == UltimateTttEngine.O ->
            "${match.winnerName ?: ""} wins · ${match.xCount}-${match.oCount}"
        match.winner == UltimateTttEngine.DRAW ->
            "Macro draw · ${match.xCount}-${match.oCount}"
        botThinking -> "BOT is thinking..."
        !myTurn -> "Waiting for ${match.currentPlayer}..."
        match.activeBoard == UltimateTttEngine.FREE_BOARD -> "Free choice · play any open board"
        else -> "Board #${match.activeBoard + 1} · tap a glowing cell"
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brand.Black)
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
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Bare scoreboard straight on ground (no title, no back/nav arrows)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayerStatBare(
                    label = match.players.getOrNull(0) ?: "X",
                    mark = UltimateTttEngine.X,
                    boardsWon = match.xCount,
                    lit = (match.winner == UltimateTttEngine.OPEN && match.turn == UltimateTttEngine.X) ||
                        match.winner == UltimateTttEngine.X,
                    alignEnd = false,
                )
                PlayerStatBare(
                    label = match.players.getOrNull(1) ?: "O",
                    mark = UltimateTttEngine.O,
                    boardsWon = match.oCount,
                    lit = (match.winner == UltimateTttEngine.OPEN && match.turn == UltimateTttEngine.O) ||
                        match.winner == UltimateTttEngine.O,
                    alignEnd = true,
                )
            }

            // Bare status + move count line straight on ground
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    subHint,
                    Modifier.weight(1f),
                    style = brandType(700, 14.sp, if (match.winner != UltimateTttEngine.OPEN) Brand.Orange else Brand.White),
                    maxLines = 1,
                )
                BasicText(
                    "MOVE ${match.moveCount}",
                    style = brandType(700, 13.sp, Brand.White),
                    maxLines = 1,
                )
            }

            Spacer(Modifier.weight(1f))

            // Center-aligned 9x9 fractal board (board art retains crisp lines & target glow)
            Box(
                Modifier.fillMaxWidth(),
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
                        .clip(RoundedCornerShape(12.dp))
                        .background(Brand.Charcoal)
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

                        val bgColor = when {
                            status == UltimateTttEngine.X -> UtttXColor.copy(alpha = 0.14f)
                            status == UltimateTttEngine.O -> UtttOColor.copy(alpha = 0.12f)
                            status == UltimateTttEngine.DRAW -> Brand.Black.copy(alpha = 0.6f)
                            isForcedSingle -> UtttTargetColor.copy(alpha = 0.08f + 0.06f * pulse)
                            isTarget -> activeColor.copy(alpha = 0.04f + 0.03f * pulse)
                            else -> Brand.Black.copy(alpha = 0.35f)
                        }
                        drawRect(bgColor, Offset(bx, by), Size(subSize, subSize))

                        // Crisp inner cell grid lines
                        val gridAlpha = when {
                            status != UltimateTttEngine.OPEN -> 0.12f
                            isForcedSingle -> 0.38f
                            isTarget -> 0.24f
                            else -> 0.14f
                        }
                        val gridCol = if (isForcedSingle) {
                            UtttTargetColor.copy(alpha = gridAlpha)
                        } else {
                            Brand.White.copy(alpha = gridAlpha)
                        }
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
                            else -> 0.55f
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
                                    drawBoldX(
                                        topLeft = Offset(bx + stampPad, by + stampPad),
                                        boxSize = subSize - stampPad * 2f,
                                        color = Brand.Black.copy(alpha = 0.65f),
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
                                        color = Brand.Black.copy(alpha = 0.65f),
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
                                    drawLine(
                                        Brand.White.copy(alpha = 0.35f),
                                        Offset(bx + s, by + subSize - s),
                                        Offset(bx + subSize - s, by + s),
                                        strokeWidth = subSize * 0.06f,
                                        cap = StrokeCap.Square,
                                    )
                                    drawLine(
                                        Brand.White.copy(alpha = 0.72f),
                                        Offset(bx + s, by + subSize / 2f),
                                        Offset(bx + subSize - s, by + subSize / 2f),
                                        strokeWidth = subSize * 0.085f,
                                        cap = StrokeCap.Square,
                                    )
                                }
                            }
                        }
                    }

                    // 2. Heavy macro-board dividers
                    for (k in 1..2) {
                        val vx = ox + k * subSize
                        drawLine(Brand.White.copy(alpha = 0.85f), Offset(vx, oy), Offset(vx, oy + total), strokeWidth = 5.5f)
                        val hy = oy + k * subSize
                        drawLine(Brand.White.copy(alpha = 0.85f), Offset(ox, hy), Offset(ox + total, hy), strokeWidth = 5.5f)
                    }

                    // 3. Target outline(s) drawn ABOVE macro dividers
                    for (b in 0 until 9) {
                        if (!match.isPlayableBoard(b)) continue
                        val mr = b / 3
                        val mc = b % 3
                        val bx = ox + mc * subSize
                        val by = oy + mr * subSize
                        val isForced = match.activeBoard == b
                        val rimColor = if (isForced) UtttTargetColor else activeColor
                        val haloAlpha = if (isForced) 0.34f + 0.30f * pulse else 0.16f + 0.16f * pulse
                        val strokeW = if (isForced) 5.5f else 3.2f
                        val inset = strokeW * 0.65f

                        drawRect(
                            rimColor.copy(alpha = haloAlpha),
                            Offset(bx + inset, by + inset),
                            Size(subSize - inset * 2f, subSize - inset * 2f),
                            style = Stroke(width = if (isForced) 14f else 7f),
                        )
                        drawRect(
                            rimColor.copy(alpha = if (isForced) 0.96f else 0.72f + 0.2f * pulse),
                            Offset(bx + inset, by + inset),
                            Size(subSize - inset * 2f, subSize - inset * 2f),
                            style = Stroke(width = strokeW),
                        )
                        if (isForced) {
                            val tick = subSize * 0.13f
                            val bw = 7f
                            val c = Brand.White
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
                            Brand.Black.copy(alpha = 0.75f),
                            p0,
                            p2,
                            strokeWidth = subSize * 0.18f,
                            cap = StrokeCap.Square,
                        )
                        drawLine(
                            UtttTargetColor,
                            p0,
                            p2,
                            strokeWidth = subSize * 0.11f,
                            cap = StrokeCap.Square,
                        )
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            // Back and close live in the menu pill.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (match.winner != UltimateTttEngine.OPEN) {
                    BrandPill("Play again", fill = Brand.Orange, ink = Brand.Black) {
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
                }
                if (menuOpen) {
                    val roomNow = activeRoom
                    if (roomNow != null && who in match.players) {
                        BrandPill("Close match", fill = UtttPillMuted, ink = Brand.White) {
                            GamesCloud.updateDocument(
                                UTTT_COLLECTION,
                                roomNow.id,
                                mapOf("status" to "closed", "at" to System.currentTimeMillis()),
                            )
                            leaveToLobby()
                        }
                    }
                    BrandPill("Leave", fill = UtttPillMuted, ink = Brand.White) { leaveToLobby() }
                }
                BrandPill("Menu", fill = UtttPillMuted, ink = Brand.White) { menuOpen = !menuOpen }
            }
        }

        val roomKey = activeRoomId
        if (roomKey != null && !menuOpen) {
            LiveReactionsHost(
                roomKey = roomKey,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 24.dp, bottom = 16.dp),
            )
        }
    }
}

@Composable
private fun PlayerStatBare(
    label: String,
    mark: Int,
    boardsWon: Int,
    lit: Boolean,
    alignEnd: Boolean,
) {
    val nameColor = if (lit) Brand.Orange else Brand.White
    val glyphColor = if (mark == UltimateTttEngine.X) UtttXColor else UtttOColor
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!alignEnd) {
            Canvas(Modifier.size(16.dp)) {
                if (mark == UltimateTttEngine.X) {
                    drawBoldX(Offset(1f, 1f), size.minDimension - 2f, glyphColor, stroke = 4.2f)
                } else {
                    drawBoldO(Offset(size.width / 2f, size.height / 2f), size.minDimension / 2f - 2.5f, glyphColor, stroke = 3.8f)
                }
            }
            BasicText(label, style = brandType(900, 24.sp, nameColor), maxLines = 1)
            BasicText("$boardsWon", style = brandType(900, 28.sp, nameColor), maxLines = 1)
        } else {
            BasicText("$boardsWon", style = brandType(900, 28.sp, nameColor), maxLines = 1)
            BasicText(label, style = brandType(900, 24.sp, nameColor), maxLines = 1)
            Canvas(Modifier.size(16.dp)) {
                if (mark == UltimateTttEngine.X) {
                    drawBoldX(Offset(1f, 1f), size.minDimension - 2f, glyphColor, stroke = 4.2f)
                } else {
                    drawBoldO(Offset(size.width / 2f, size.height / 2f), size.minDimension / 2f - 2.5f, glyphColor, stroke = 3.8f)
                }
            }
        }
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
