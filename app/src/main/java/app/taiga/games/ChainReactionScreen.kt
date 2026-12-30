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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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

private enum class ChainView { LOBBY, PLAY }

private data class ChainRoom(
    val id: String,
    val host: String,
    val status: String,
    val updatedAt: Long,
    val match: ChainReactionEngine.Match,
    val lastMoveX: Int,
    val lastMoveY: Int,
)

private val CHAIN_COLORS = listOf(
    Color(0xFFFF4D00), // vermilion
    Color(0xFFFFFFFF), // white
    Color(0xFFFFD60A), // acid yellow
    Color(0xFF5E9CFF), // cobalt
    Color(0xFFFF4FA3), // magenta
)

private fun chainColor(idx: Int): Color = CHAIN_COLORS.getOrElse(idx) { Paper }

private fun chainToDoc(host: String, m: ChainReactionEngine.Match, mx: Int = -1, my: Int = -1, status: String = if (m.winnerIdx != null) "done" else "open"): Map<String, Any> =
    mapOf(
        "host" to host,
        "status" to status,
        "size" to m.size.name,
        "players" to m.players,
        "grid" to ChainReactionEngine.encodeGrid(m.grid),
        "turnIdx" to m.turnIdx,
        "moveCount" to m.moveCount,
        "eliminated" to m.eliminated.toList(),
        "winnerIdx" to (m.winnerIdx ?: -1),
        "lastNote" to m.lastNote,
        "lastChainCount" to m.lastChainCount,
        "mx" to mx,
        "my" to my,
        "at" to System.currentTimeMillis(),
    )

private fun chainFromDoc(id: String, d: Map<String, Any?>): ChainRoom? {
    val players = (d["players"] as? List<*>)?.mapNotNull { it?.toString() } ?: return null
    if (players.size < 2) return null
    val size = runCatching { ChainReactionEngine.BoardSize.valueOf(d["size"]?.toString() ?: "") }
        .getOrDefault(ChainReactionEngine.BoardSize.CLASSIC)
    val grid = ChainReactionEngine.decodeGrid(d["grid"]?.toString() ?: "", size)
    val elim = (d["eliminated"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() }?.toSet() ?: emptySet()
    val wRaw = (d["winnerIdx"] as? Number)?.toInt() ?: -1
    val m = ChainReactionEngine.Match(
        size = size,
        players = players,
        grid = grid,
        turnIdx = (d["turnIdx"] as? Number)?.toInt() ?: 0,
        moveCount = (d["moveCount"] as? Number)?.toInt() ?: 0,
        eliminated = elim,
        winnerIdx = if (wRaw >= 0) wRaw else null,
        lastNote = d["lastNote"]?.toString() ?: "",
        lastChainCount = (d["lastChainCount"] as? Number)?.toInt() ?: 0,
    )
    return ChainRoom(
        id = id,
        host = d["host"]?.toString() ?: players.first(),
        status = d["status"]?.toString() ?: "open",
        updatedAt = (d["at"] as? Number)?.toLong() ?: 0L,
        match = m,
        lastMoveX = (d["mx"] as? Number)?.toInt() ?: -1,
        lastMoveY = (d["my"] as? Number)?.toInt() ?: -1,
    )
}

@Composable
fun ChainReactionScreen(
    who: String,
    onlineReady: Boolean,
    onRequestAuth: () -> Unit = {},
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var view by remember { mutableStateOf(ChainView.LOBBY) }
    var sizePick by remember { mutableStateOf(ChainReactionEngine.BoardSize.CLASSIC) }
    var selectedSeats by remember { mutableStateOf(setOf(who, ORDER.firstOrNull { it != who } ?: "ARYK")) }
    var rooms by remember { mutableStateOf<List<ChainRoom>>(emptyList()) }
    var activeRoomId by remember { mutableStateOf<String?>(null) }
    var localMatch by remember { mutableStateOf(ChainReactionEngine.newMatch(ChainReactionEngine.BoardSize.CLASSIC, listOf(who, "ARYK"))) }
    var busyCreate by remember { mutableStateOf(false) }

    DisposableEffect(onlineReady) {
        val stop = if (onlineReady) {
            GamesCloud.listenCollection(GamesCloud.COL_CHAIN_RX) { docs ->
                val now = System.currentTimeMillis()
                rooms = docs.mapNotNull { (id, d) -> chainFromDoc(id, d) }
                    .filter { it.status != "closed" && now - it.updatedAt < 45 * 60_000L }
                    .sortedByDescending { it.updatedAt }
            }
        } else ({})
        onDispose { stop() }
    }

    LaunchedEffect(LiveNav.chainRoomId) {
        val target = LiveNav.chainRoomId ?: return@LaunchedEffect
        LiveNav.chainRoomId = null
        activeRoomId = target
        view = ChainView.PLAY
    }
    LaunchedEffect(activeRoomId) { Live.setRoom(activeRoomId ?: "") }
    DisposableEffect(Unit) { onDispose { Live.setRoom("") } }

    val activeRoom = rooms.firstOrNull { it.id == activeRoomId }

    if (view == ChainView.LOBBY) {
        val vsBot = "BOT" in selectedSeats
        val seats = (listOf(who) + selectedSeats.filter { it != who }).take(5)
        SetupPoster(
            who = who,
            word = "CHAIN",
            players = (EXTENDED_PLAYERS.filter { it != who } + "BOT").map { p ->
                Choice(p, p in selectedSeats) {
                    selectedSeats = when {
                        p == "BOT" -> setOf(who, "BOT")
                        p !in selectedSeats -> selectedSeats - "BOT" + p
                        selectedSeats.size > 2 -> selectedSeats - p
                        else -> selectedSeats
                    }
                }
            },
            modes = ChainReactionEngine.BoardSize.entries.map { z -> Choice("${z.name} ${z.label}", z == sizePick) { sizePick = z } },
            settings = emptyList(),
            onBack = onBack,
            offline = {
                activeRoomId = null
                localMatch = ChainReactionEngine.newMatch(sizePick, seats, vsBot = vsBot)
                view = ChainView.PLAY
            },
            online = if (vsBot) null else ({
                if (!onlineReady) {
                    onRequestAuth()
                } else if (!busyCreate) {
                    busyCreate = true
                    val m = ChainReactionEngine.newMatch(sizePick, seats)
                    val id = "cr_${System.currentTimeMillis()}"
                    GamesCloud.setDocument(GamesCloud.COL_CHAIN_RX, id, chainToDoc(who, m)) { err ->
                        busyCreate = false
                        if (err == null) {
                            activeRoomId = id
                            view = ChainView.PLAY
                        }
                    }
                }
            }),
            note = if (busyCreate) "Opening…" else "",
            rooms = rooms.map { r ->
                SetupRoom(
                    "${r.match.players.joinToString(" v ")} · ${r.match.currentPlayer}'s turn",
                    if (who in r.match.players) "JOIN" else "WATCH",
                ) {
                    activeRoomId = r.id
                    view = ChainView.PLAY
                }
            },
        )
        return
    }

    // ───────────────────────── Active Gameplay ─────────────────────────
    val match = activeRoom?.match ?: localMatch
    val isOnline = activeRoom != null
    val myTurn = !isOnline || match.currentPlayer == who
    var animGrid by remember { mutableStateOf<List<ChainReactionEngine.Cell>?>(null) }
    var activeBursts by remember { mutableStateOf<List<ChainReactionEngine.Burst>>(emptyList()) }
    var burstProgress by remember { mutableFloatStateOf(0f) }
    var animating by remember { mutableStateOf(false) }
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

    fun playMove(x: Int, y: Int, isBotMove: Boolean = false) {
        if (animating || match.winnerIdx != null) return
        if (!isBotMove && !myTurn) return
        val res = ChainReactionEngine.simulateMove(match, x, y) ?: return
        val next = ChainReactionEngine.applyResult(match, res)
        haptic.performHapticFeedback(Hx.tick)
        scope.launch {
            animating = true
            for ((waveIdx, wave) in res.waves.withIndex()) {
                activeBursts = wave.bursts
                if (wave.bursts.size >= 3 || waveIdx >= 2) {
                    shakePx = (wave.bursts.size * 3.5f).coerceAtMost(22f)
                }
                haptic.performHapticFeedback(if (wave.bursts.size >= 3) Hx.hit else Hx.land)
                PoolAudio.playBallHit((0.45f + waveIdx * 0.10f).coerceAtMost(1f))
                val steps = 8
                for (st in 1..steps) {
                    burstProgress = st.toFloat() / steps
                    delay(24L)
                }
                animGrid = wave.gridAfter
                activeBursts = emptyList()
                burstProgress = 0f
            }
            animGrid = null
            animating = false
            if (res.winnerIdx != null) {
                MemeAudio.playTrigger("win")
            } else if (res.eliminatedNow.isNotEmpty()) {
                MemeAudio.playTrigger("capture")
            } else if (res.waves.size >= 4) {
                MemeAudio.playTrigger("boom")
            }
            if (activeRoom != null) {
                seenMoveCount = next.moveCount
                GamesCloud.setDocument(GamesCloud.COL_CHAIN_RX, activeRoom.id, chainToDoc(activeRoom.host, next, x, y))
            } else {
                localMatch = next
            }
        }
    }

    // Remote move sounds when online room advances
    LaunchedEffect(activeRoom?.match?.moveCount) {
        val room = activeRoom ?: return@LaunchedEffect
        if (room.match.moveCount > seenMoveCount) {
            seenMoveCount = room.match.moveCount
            if (room.match.winnerIdx != null) MemeAudio.playTrigger("win")
            else if (room.match.lastChainCount >= 4) MemeAudio.playTrigger("boom")
            else PoolAudio.playBallHit(0.55f)
        }
    }

    // Bot turn
    LaunchedEffect(match.moveCount, match.turnIdx, match.winnerIdx, animating) {
        if (activeRoom == null && match.vsBot && match.winnerIdx == null && !animating && match.currentPlayer == "BOT") {
            delay(460L)
            val pick = ChainReactionEngine.pickBotMove(match)
            if (pick != null) playMove(pick.first, pick.second, isBotMove = true)
        }
    }

    var menuOpen by remember { mutableStateOf(false) }
    val drawGrid = animGrid ?: match.grid
    val activeColor = chainColor(match.turnIdx)

    Box(
        Modifier
            .fillMaxSize()
            .background(Brand.Black)
            .graphicsLayer {
                translationX = sin(clock * 68f) * shakePx
                translationY = cos(clock * 54f) * shakePx * 0.7f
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
            // Whose turn: their name is orange.
            match.players.chunked(3).forEachIndexed { line, names ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    names.forEachIndexed { i, p ->
                        val idx = line * 3 + i
                        val alive = idx !in match.eliminated
                        val lit = (idx == match.turnIdx && match.winnerIdx == null) || idx == match.winnerIdx
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(12.dp).clip(CircleShape).background(chainColor(idx)))
                            BasicText(p, style = brandType(900, 22.sp, if (lit) Brand.Orange else if (alive) Brand.White else Mute), maxLines = 1)
                        }
                    }
                }
            }
            BasicText(
                if (match.winnerIdx != null) "${match.players[match.winnerIdx]} wins!" else match.lastNote,
                style = brandType(700, 13.sp),
                maxLines = 1,
            )

            // Interactive animated grid Canvas
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Brand.Charcoal),
            ) {
                val sz = match.size
                Canvas(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(sz, match.turnIdx, match.winnerIdx, animating, myTurn) {
                            detectTapGestures { offset ->
                                val cellW = size.width / sz.cols.toFloat()
                                val cellH = size.height / sz.rows.toFloat()
                                val cx = (offset.x / cellW).toInt().coerceIn(0, sz.cols - 1)
                                val cy = (offset.y / cellH).toInt().coerceIn(0, sz.rows - 1)
                                playMove(cx, cy)
                            }
                        },
                ) {
                    val cellW = size.width / sz.cols
                    val cellH = size.height / sz.rows
                    val baseR = min(cellW, cellH) * 0.22f

                    // Sharp grid lines tinted to active player color
                    val lineCol = activeColor.copy(alpha = 0.26f)
                    for (x in 1 until sz.cols) {
                        drawLine(lineCol, Offset(x * cellW, 0f), Offset(x * cellW, size.height), strokeWidth = 1.5f)
                    }
                    for (y in 1 until sz.rows) {
                        drawLine(lineCol, Offset(0f, y * cellH), Offset(size.width, y * cellH), strokeWidth = 1.5f)
                    }

                    // Draw orb clusters inside each cell
                    for (y in 0 until sz.rows) {
                        for (x in 0 until sz.cols) {
                            val cell = drawGrid[y * sz.cols + x]
                            if (cell.count <= 0 || cell.owner < 0) continue
                            val col = chainColor(cell.owner)
                            val crit = ChainReactionEngine.criticalMass(sz, x, y)
                            val volatile = cell.count >= crit - 1
                            val cx = (x + 0.5f) * cellW
                            val cy = (y + 0.5f) * cellH
                            val jitter = if (volatile) 2.6f else 0f
                            val jx = if (volatile) sin(clock * 28f + x * 3f + y * 5f) * jitter else 0f
                            val jy = if (volatile) cos(clock * 31f + x * 7f + y * 2f) * jitter else 0f
                            val spin = clock * (if (volatile) 4.4f else 1.8f) + x + y

                            val offsets = when (cell.count) {
                                1 -> listOf(0f to 0f)
                                2 -> {
                                    val d = baseR * 0.62f
                                    listOf(cos(spin) * d to sin(spin) * d, -cos(spin) * d to -sin(spin) * d)
                                }
                                else -> {
                                    val d = baseR * 0.72f
                                    List(min(cell.count, 4)) { k ->
                                        val a = spin + k * (2f * PI.toFloat() / min(cell.count, 4))
                                        cos(a) * d to sin(a) * d
                                    }
                                }
                            }
                            if (volatile) {
                                drawCircle(col.copy(alpha = 0.14f), baseR * 1.65f, Offset(cx, cy))
                            }
                            for ((ox, oy) in offsets) {
                                val pc = Offset(cx + ox + jx, cy + oy + jy)
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(Color.White, col, col.copy(alpha = 0.72f)),
                                        center = Offset(pc.x - baseR * 0.30f, pc.y - baseR * 0.30f),
                                        radius = baseR * 1.35f,
                                    ),
                                    radius = baseR,
                                    center = pc,
                                )
                            }
                        }
                    }

                    // Draw explosion shockwaves & flying projectiles
                    if (activeBursts.isNotEmpty()) {
                        for (b in activeBursts) {
                            val col = chainColor(b.owner)
                            val cx = (b.x + 0.5f) * cellW
                            val cy = (b.y + 0.5f) * cellH
                            drawCircle(
                                col.copy(alpha = (1f - burstProgress) * 0.78f),
                                radius = baseR * (1.2f + burstProgress * 2.8f),
                                center = Offset(cx, cy),
                                style = Stroke(width = 4f),
                            )
                            for ((nx, ny) in ChainReactionEngine.neighbors(sz, b.x, b.y)) {
                                val tx = (nx + 0.5f) * cellW
                                val ty = (ny + 0.5f) * cellH
                                val px = cx + (tx - cx) * burstProgress
                                val py = cy + (ty - cy) * burstProgress
                                drawCircle(Color.White, baseR * 0.8f, Offset(px, py))
                                drawCircle(col.copy(alpha = 0.85f), baseR * 1.05f, Offset(px, py), style = Stroke(2.5f))
                            }
                        }
                    }
                }
            }

            // Back and close live in the menu.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                if (match.winnerIdx != null) {
                    BrandPill("Play again", fill = Brand.Orange, ink = Brand.Black) {
                        val next = ChainReactionEngine.newMatch(match.size, match.players, match.vsBot)
                        if (activeRoom != null) {
                            val id = "cr_${System.currentTimeMillis()}"
                            GamesCloud.setDocument(GamesCloud.COL_CHAIN_RX, id, chainToDoc(who, next)) { err ->
                                if (err == null) activeRoomId = id
                            }
                        } else {
                            localMatch = next
                        }
                    }
                }
                if (menuOpen) {
                    if (activeRoom != null && who in match.players) {
                        BrandPill("Close match", fill = Brand.Charcoal) {
                            GamesCloud.updateDocument(GamesCloud.COL_CHAIN_RX, activeRoom.id, mapOf("status" to "closed", "at" to System.currentTimeMillis()))
                            activeRoomId = null
                            view = ChainView.LOBBY
                        }
                    }
                    BrandPill("Leave", fill = Brand.Charcoal) {
                        activeRoomId = null
                        view = ChainView.LOBBY
                    }
                }
                BrandPill("Menu", fill = Brand.Charcoal) { menuOpen = !menuOpen }
            }
        }

        val roomKey = activeRoomId
        if (roomKey != null) {
            LiveReactionsHost(
                roomKey = roomKey,
                modifier = Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(start = 12.dp, bottom = 14.dp),
            )
        }
    }
}
