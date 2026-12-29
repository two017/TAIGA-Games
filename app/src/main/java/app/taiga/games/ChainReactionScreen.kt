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
    Color(0xFF28E09B), // mint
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
        Column(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF000000))
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
        ) {
            // Brutalist full-bleed header slab matching user's poster language
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF28E09B))
                    .padding(horizontal = 20.dp, vertical = 22.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    BasicText("2–5 PLAYERS · CHAOS", style = geo(700, 10.sp, Color(0xFF0B0B0B), tracking = 1.sp))
                    BasicText(
                        "BACK",
                        Modifier.background(Color(0xFF0B0B0B)).press("cr_back", onBack).padding(horizontal = 12.dp, vertical = 6.dp),
                        style = geo(700, 10.sp, Color(0xFF28E09B), tracking = 1.sp),
                    )
                }
                Spacer(Modifier.height(14.dp))
                BasicText("CHAIN", style = sans(900, 54.sp, Color(0xFF0B0B0B), tracking = (-2.5).sp, line = 46.sp))
                BasicText("REACTION", style = sans(900, 54.sp, Color(0xFF0B0B0B), tracking = (-2.5).sp, line = 46.sp))
            }

            // Grid size selector slab
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                BasicText("GRID", style = geo(700, 10.sp, Mute, tracking = 1.2.sp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChainReactionEngine.BoardSize.entries.forEach { sz ->
                        val on = sz == sizePick
                        Box(
                            Modifier
                                .weight(1f)
                                .background(if (on) Color(0xFF28E09B) else Panel)
                                .border(1.dp, if (on) Color(0xFF28E09B) else Paper.copy(alpha = 0.16f))
                                .press("sz_${sz.name}") { sizePick = sz }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText("${sz.name}  ${sz.label}", style = geo(700, 10.sp, if (on) Color(0xFF0B0B0B) else Paper, tracking = 0.6.sp))
                        }
                    }
                }

                BasicText("WHO'S IN (${selectedSeats.size}/5)", style = geo(700, 10.sp, Mute, tracking = 1.2.sp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EXTENDED_PLAYERS.forEach { p ->
                        val on = p in selectedSeats
                        val idx = selectedSeats.indexOf(p)
                        val accent = if (on) chainColor(idx) else Panel
                        Box(
                            Modifier
                                .background(if (on) accent else Panel)
                                .border(1.dp, if (on) accent else Paper.copy(alpha = 0.2f))
                                .press("cp_$p") {
                                    selectedSeats = if (on) {
                                        if (selectedSeats.size > 2) selectedSeats - p else selectedSeats
                                    } else {
                                        selectedSeats + p
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            BasicText(p, style = sans(900, 13.sp, if (on) Color(0xFF0B0B0B) else Paper))
                        }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .background(Paper)
                            .press("cr_local") {
                                activeRoomId = null
                                localMatch = ChainReactionEngine.newMatch(sizePick, selectedSeats.toList(), vsBot = false)
                                view = ChainView.PLAY
                            }
                            .padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("↙ PASS & PLAY", style = sans(900, 13.sp, Color(0xFF0B0B0B), tracking = 0.4.sp))
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .background(Color(0xFFFF4D00))
                            .press("cr_bot") {
                                activeRoomId = null
                                localMatch = ChainReactionEngine.newMatch(sizePick, listOf(who, "BOT"), vsBot = true)
                                view = ChainView.PLAY
                            }
                            .padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("VS BOT", style = sans(900, 13.sp, Color(0xFF0B0B0B), tracking = 0.4.sp))
                    }
                }

                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF28E09B))
                        .press("cr_online") {
                            if (!onlineReady) { onRequestAuth(); return@press }
                            if (busyCreate) return@press
                            busyCreate = true
                            val list = (listOf(who) + selectedSeats.filter { it != who }).take(5)
                            val m = ChainReactionEngine.newMatch(sizePick, list)
                            val id = "cr_${System.currentTimeMillis()}"
                            GamesCloud.setDocument(GamesCloud.COL_CHAIN_RX, id, chainToDoc(who, m)) { err ->
                                busyCreate = false
                                if (err == null) {
                                    activeRoomId = id
                                    view = ChainView.PLAY
                                }
                            }
                        }
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        if (!onlineReady) "SIGN IN FOR ONLINE ↗" else if (busyCreate) "OPENING…" else "HOST ONLINE ↗",
                        style = sans(900, 14.sp, Color(0xFF0B0B0B), tracking = 0.6.sp),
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
                                .border(1.dp, Paper.copy(alpha = 0.12f))
                                .press("crj_${r.id}") {
                                    activeRoomId = r.id
                                    view = ChainView.PLAY
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                BasicText(r.match.players.joinToString(" · "), style = sans(800, 14.sp, Paper))
                                BasicText("${r.match.size.label} · ${r.match.currentPlayer}'S TURN", style = geo(700, 9.sp, Color(0xFF28E09B)))
                            }
                            BasicText(if (who in r.match.players) "JOIN ↗" else "WATCH", style = geo(700, 10.sp, Color(0xFFFF4D00)))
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

    val drawGrid = animGrid ?: match.grid
    val activeColor = chainColor(match.turnIdx)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF070708))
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
            // Header row
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    "BACK",
                    Modifier.background(Panel).border(1.dp, Paper.copy(alpha = 0.2f)).press("cr_exit") {
                        activeRoomId = null
                        view = ChainView.LOBBY
                    }.padding(horizontal = 12.dp, vertical = 7.dp),
                    style = geo(700, 9.sp, Paper, tracking = 1.sp),
                )
                BasicText(
                    if (match.winnerIdx != null) "${match.players[match.winnerIdx]} WINS!" else match.lastNote,
                    style = geo(700, 10.sp, if (match.winnerIdx != null) Color(0xFFFFD60A) else activeColor, tracking = 0.6.sp),
                    maxLines = 1,
                )
                if (activeRoom != null && who in match.players) {
                    BasicText(
                        "CLOSE",
                        Modifier.background(Color(0xFFFF4D00)).press("cr_close") {
                            GamesCloud.updateDocument(GamesCloud.COL_CHAIN_RX, activeRoom.id, mapOf("status" to "closed", "at" to System.currentTimeMillis()))
                            activeRoomId = null
                            view = ChainView.LOBBY
                        }.padding(horizontal = 10.dp, vertical = 7.dp),
                        style = geo(700, 9.sp, Color(0xFF0B0B0B), tracking = 0.8.sp),
                    )
                } else {
                    Spacer(Modifier.size(40.dp))
                }
            }

            // Player orb counter strip
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                match.players.forEachIndexed { idx, p ->
                    val alive = idx !in match.eliminated
                    val isNow = idx == match.turnIdx && match.winnerIdx == null
                    val col = chainColor(idx)
                    Row(
                        Modifier
                            .weight(1f)
                            .background(if (isNow) col else Panel)
                            .border(1.dp, if (alive) col.copy(alpha = 0.7f) else Paper.copy(alpha = 0.1f))
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(p, style = sans(900, 10.sp, if (isNow) Color(0xFF0B0B0B) else if (alive) col else Mute), maxLines = 1)
                        BasicText(
                            if (alive) "${match.orbCount(idx)}" else "×",
                            style = geo(700, 10.sp, if (isNow) Color(0xFF0B0B0B) else if (alive) Paper else Mute),
                        )
                    }
                }
            }

            // Interactive animated grid Canvas
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color(0xFF0B0B0C))
                    .border(2.dp, if (match.winnerIdx != null) Color(0xFFFFD60A) else activeColor.copy(alpha = 0.85f)),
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

            if (match.winnerIdx != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier.weight(1f).background(Color(0xFF28E09B)).press("cr_rematch") {
                            val next = ChainReactionEngine.newMatch(match.size, match.players, match.vsBot)
                            if (activeRoom != null) {
                                val id = "cr_${System.currentTimeMillis()}"
                                GamesCloud.setDocument(GamesCloud.COL_CHAIN_RX, id, chainToDoc(who, next)) { err ->
                                    if (err == null) activeRoomId = id
                                }
                            } else {
                                localMatch = next
                            }
                        }.padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("PLAY AGAIN", style = sans(900, 13.sp, Color(0xFF0B0B0B)))
                    }
                    Box(
                        Modifier.weight(1f).background(Paper).press("cr_lobby") {
                            activeRoomId = null
                            view = ChainView.LOBBY
                        }.padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("LOBBY", style = sans(900, 13.sp, Color(0xFF0B0B0B)))
                    }
                }
            }
        }

        val roomKey = activeRoomId
        if (roomKey != null) {
            LiveReactionsHost(
                roomKey = roomKey,
                modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 12.dp, bottom = 14.dp),
            )
        }
    }
}
