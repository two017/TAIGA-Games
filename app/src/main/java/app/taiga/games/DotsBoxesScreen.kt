package app.taiga.games

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.hypot

private fun dbHCount(size: Int) = (size + 1) * size
private fun dbVCount(size: Int) = size * (size + 1)
private fun dbBCount(size: Int) = size * size

data class DbGame(
    val id: String,
    val players: List<String>,
    val turn: Int,
    val h: List<String>,
    val v: List<String>,
    val boxes: List<String>,
    val status: String,
    val updatedAt: Long,
    val size: Int = 4,
    val deleteVotes: List<String> = emptyList(),
) {
    fun currentPlayer(): String = players.getOrElse(turn % players.size.coerceAtLeast(1)) { players.firstOrNull() ?: "" }
    fun scores(): Map<String, Int> = players.associateWith { p -> boxes.count { it == p } }
    fun winners(): List<String> {
        val sc = scores()
        val best = sc.values.maxOrNull() ?: 0
        return if (best <= 0) emptyList() else players.filter { sc[it] == best }
    }
    fun neededDeleteVotes(): Int = if (players.size <= 1) 1 else 2
}

fun dbGameFrom(id: String, d: Map<String, Any?>): DbGame? {
    val players = (d["players"] as? List<*>)?.map { it.toString() }?.filter { it in ORDER }.orEmpty()
    if (players.size < 2) return null
    val size = ((d["size"] as? Number)?.toInt() ?: 4).coerceIn(4, 7)
    val hc = dbHCount(size); val vc = dbVCount(size); val bc = dbBCount(size)
    val h = (d["h"] as? List<*>)?.map { it.toString() }?.take(hc).orEmpty().let { it + List((hc - it.size).coerceAtLeast(0)) { "" } }
    val v = (d["v"] as? List<*>)?.map { it.toString() }?.take(vc).orEmpty().let { it + List((vc - it.size).coerceAtLeast(0)) { "" } }
    val boxes = (d["boxes"] as? List<*>)?.map { it.toString() }?.take(bc).orEmpty().let { it + List((bc - it.size).coerceAtLeast(0)) { "" } }
    val votes = (d["deleteVotes"] as? List<*>)?.map { it.toString() }?.filter { it in players }.orEmpty().distinct()
    return DbGame(
        id = id, players = players, turn = (d["turn"] as? Number)?.toInt() ?: 0,
        h = h, v = v, boxes = boxes,
        status = d["status"]?.toString() ?: "active",
        updatedAt = (d["updatedAt"] as? Number)?.toLong() ?: 0L,
        size = size, deleteVotes = votes,
    )
}

fun dbGameToMap(g: DbGame): Map<String, Any> = mapOf(
    "players" to g.players,
    "turn" to g.turn,
    "h" to g.h,
    "v" to g.v,
    "boxes" to g.boxes,
    "status" to g.status,
    "updatedAt" to g.updatedAt,
    "size" to g.size,
    "deleteVotes" to g.deleteVotes,
)

fun applyDbMove(g: DbGame, isH: Boolean, idx: Int, who: String): DbGame {
    val n = g.size
    val nh = g.h.toMutableList()
    val nv = g.v.toMutableList()
    val nb = g.boxes.toMutableList()
    if (isH) {
        if (idx !in nh.indices || nh[idx].isNotEmpty()) return g
        nh[idx] = who
    } else {
        if (idx !in nv.indices || nv[idx].isNotEmpty()) return g
        nv[idx] = who
    }
    var claimed = 0
    for (r in 0 until n) {
        for (c in 0 until n) {
            val bi = r * n + c
            if (nb[bi].isNotEmpty()) continue
            val top = nh[r * n + c].isNotEmpty()
            val bot = nh[(r + 1) * n + c].isNotEmpty()
            val left = nv[r * (n + 1) + c].isNotEmpty()
            val right = nv[r * (n + 1) + c + 1].isNotEmpty()
            if (top && bot && left && right) {
                nb[bi] = who
                claimed += 1
            }
        }
    }
    val done = nb.all { it.isNotEmpty() }
    val nextTurn = if (claimed > 0 || done) g.turn else (g.turn + 1) % g.players.size
    return g.copy(
        turn = nextTurn, h = nh, v = nv, boxes = nb,
        status = if (done) "done" else "active",
        updatedAt = System.currentTimeMillis(),
    )
}

private val PLAYER_COLORS = mapOf(
    "ARYR" to Color(0xFFFF3D00),
    "ARYK" to Color(0xFF1E88E5),
    "NIKK" to Color(0xFF2E9E6B),
    "AYUR" to Color(0xFFD4A017),
)

private fun findNearestDbEdge(
    pos: Offset,
    width: Float,
    g: DbGame,
): Pair<Boolean, Int>? {
    val n = g.size
    val pad = width * 0.09f
    val cell = (width - pad * 2f) / n
    var bestDist = cell * 0.44f
    var bestH = true
    var bestIdx = -1
    for (r in 0..n) for (c in 0 until n) {
        val idx = r * n + c
        if (g.h[idx].isNotEmpty()) continue
        val mx = pad + (c + 0.5f) * cell
        val my = pad + r * cell
        val d = hypot(pos.x - mx, pos.y - my)
        if (d < bestDist && abs(pos.y - my) < cell * 0.38f) {
            bestDist = d; bestH = true; bestIdx = idx
        }
    }
    for (r in 0 until n) for (c in 0..n) {
        val idx = r * (n + 1) + c
        if (g.v[idx].isNotEmpty()) continue
        val mx = pad + c * cell
        val my = pad + (r + 0.5f) * cell
        val d = hypot(pos.x - mx, pos.y - my)
        if (d < bestDist && abs(pos.x - mx) < cell * 0.38f) {
            bestDist = d; bestH = false; bestIdx = idx
        }
    }
    return if (bestIdx >= 0) bestH to bestIdx else null
}

@Composable
fun DotsBoxesScreen(who: String, onlineReady: Boolean, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val canOnline = onlineReady && GamesCloud.available(ctx)

    var localGames by remember { mutableStateOf<List<DbGame>>(emptyList()) }
    var onlineGames by remember { mutableStateOf<List<DbGame>>(emptyList()) }
    var activeId by remember { mutableStateOf<String?>(null) }
    var pickedSize by remember { mutableIntStateOf(4) }
    var pickedOpps by remember { mutableStateOf(setOf(ORDER.firstOrNull { it != who } ?: "ARYK")) }
    var localHover by remember { mutableStateOf<Pair<Boolean, Int>?>(null) }
    var remoteHover by remember { mutableStateOf<Live.DotsHover?>(null) }

    LaunchedEffect(Unit) {
        val nav = LiveNav.dotsRoomId
        if (!nav.isNullOrBlank()) {
            activeId = nav
            LiveNav.dotsRoomId = null
        }
    }

    LaunchedEffect(activeId) {
        val id = activeId
        Live.setRoom(if (id != null && !id.startsWith("local_")) id else "")
    }

    DisposableEffect(canOnline) {
        val stop = if (canOnline) {
            GamesCloud.listenCollection(GamesCloud.COL_DOTS) { docs ->
                onlineGames = docs.mapNotNull { (id, d) -> dbGameFrom(id, d) }
                    .sortedByDescending { it.updatedAt }
            }
        } else ({})
        onDispose { stop() }
    }

    val allGames = (onlineGames + localGames).distinctBy { it.id }.sortedByDescending { it.updatedAt }
    val open = allGames.firstOrNull { it.id == activeId }

    DisposableEffect(open?.id, canOnline) {
        val rid = open?.id?.takeIf { !it.startsWith("local_") }
        val stopHover = if (rid != null && canOnline) {
            Live.listenDotsHover(rid) { h -> remoteHover = h }
        } else {
            remoteHover = null
            ({})
        }
        onDispose {
            stopHover()
            if (rid != null && canOnline) Live.clearDotsHover(rid)
            localHover = null
        }
    }

    fun saveGame(g: DbGame) {
        if (canOnline && !g.id.startsWith("local_")) {
            GamesCloud.setDocument(GamesCloud.COL_DOTS, g.id, dbGameToMap(g))
        } else {
            localGames = listOf(g) + localGames.filter { it.id != g.id }
        }
    }

    Box(Modifier.fillMaxSize().background(Black).pointerInput(Unit) { detectTapGestures { } }) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(18.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                BasicText("DOTS & BOXES", style = sans(800, 12.sp, Orange, tracking = 1.2.sp))
                Pill(if (open != null) "LOBBY" else "BACK", Paper, Black) {
                    if (open != null) activeId = null else onBack()
                }
            }
            Spacer(Modifier.height(16.dp))

            if (open == null) {
                BasicText("GRID SIZE", style = geo(700, 10.sp, Mute, tracking = 1.sp))
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (4..7).forEach { sz ->
                        val on = pickedSize == sz
                        Box(
                            Modifier.clip(RoundedCornerShape(14.dp))
                                .background(if (on) Orange else Panel)
                                .border(1.dp, if (on) Orange else Paper.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
                                .pointerInput(sz) { detectTapGestures { pickedSize = sz } }
                                .padding(horizontal = 15.dp, vertical = 10.dp),
                        ) { BasicText("${sz}×${sz}", style = geo(700, 12.sp, if (on) Black else Paper)) }
                    }
                }
                Spacer(Modifier.height(14.dp))
                BasicText("PLAYERS", style = geo(700, 10.sp, Mute, tracking = 1.sp))
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ORDER.filter { it != who }.forEach { p ->
                        val on = p in pickedOpps
                        Box(
                            Modifier.clip(RoundedCornerShape(14.dp))
                                .background(if (on) Paper else Panel)
                                .border(1.dp, if (on) Paper else Paper.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
                                .pointerInput(p) {
                                    detectTapGestures {
                                        pickedOpps = if (on) pickedOpps - p else pickedOpps + p
                                    }
                                }
                                .padding(horizontal = 15.dp, vertical = 10.dp),
                        ) { BasicText(p, style = sans(800, 12.sp, if (on) Black else Paper)) }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Pill(if (canOnline) "START ONLINE" else "START LOCAL", Orange, Black) {
                    if (pickedOpps.isEmpty()) return@Pill
                    val id = if (canOnline) "db_${System.currentTimeMillis()}" else "local_${System.currentTimeMillis()}"
                    val ps = (listOf(who) + ORDER.filter { it in pickedOpps }).distinct()
                    val g = DbGame(
                        id = id, players = ps, turn = ps.indices.random(),
                        h = List(dbHCount(pickedSize)) { "" },
                        v = List(dbVCount(pickedSize)) { "" },
                        boxes = List(dbBCount(pickedSize)) { "" },
                        status = "active", updatedAt = System.currentTimeMillis(), size = pickedSize,
                    )
                    saveGame(g)
                    activeId = id
                }
                Spacer(Modifier.height(22.dp))
                BasicText("MATCHES", style = geo(700, 10.sp, Mute, tracking = 1.sp))
                Spacer(Modifier.height(8.dp))
                if (allGames.isEmpty()) {
                    BasicText("No matches yet. Start one above.", style = sans(500, 14.sp, Mute))
                } else {
                    allGames.forEach { g ->
                        val isPlayer = who in g.players
                        val badge = when {
                            g.status == "done" -> "DONE"
                            !isPlayer -> "WATCH"
                            g.currentPlayer() == who -> "YOUR TURN"
                            else -> "WAITING"
                        }
                        val friendly = if (g.players.size < 3) " · FRIENDLY" else ""
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 5.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Panel)
                                .border(1.dp, if (badge == "YOUR TURN") Orange.copy(alpha = 0.55f) else Paper.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                                .pointerInput(g.id) { detectTapGestures { activeId = g.id } }
                                .padding(15.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                BasicText(g.players.joinToString(" · "), style = sans(800, 14.sp, Paper))
                                BasicText("${g.size}×${g.size}$friendly", style = geo(600, 10.sp, Mute))
                            }
                            BasicText(badge, style = geo(700, 10.sp, if (badge == "YOUR TURN") Orange else Mute))
                        }
                    }
                }
            } else {
                val n = open.size
                val isLocal = open.id.startsWith("local_")
                val isPlayer = isLocal || who in open.players
                val cur = open.currentPlayer()
                val sc = open.scores()
                val showRemoteHover = !isLocal && open.status == "active" &&
                    remoteHover != null && remoteHover?.by != who && remoteHover?.by == cur
                BasicText(
                    when {
                        open.status == "done" -> {
                            val w = open.winners()
                            if (w.size == 1) "${w.first()} WON" else "TIED · ${w.joinToString(" × ")}"
                        }
                        !isPlayer -> "WATCHING · $cur"
                        isLocal -> "$cur TO PLAY · ${n}×${n}"
                        cur == who -> "YOUR TURN · ${n}×${n}"
                        showRemoteHover -> "${remoteHover?.by} IS PICKING A LINE"
                        else -> "WAITING ON $cur · ${n}×${n}"
                    },
                    style = geo(
                        700,
                        11.sp,
                        if (showRemoteHover) Mint else if (cur == who || open.status == "done") Orange else Mute,
                        tracking = 1.sp,
                    ),
                )
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    open.players.forEach { p ->
                        val col = PLAYER_COLORS[p] ?: Orange
                        Row(
                            Modifier.clip(RoundedCornerShape(12.dp))
                                .background(if (p == cur && open.status == "active") col.copy(alpha = 0.24f) else Panel)
                                .border(1.dp, if (p == cur && open.status == "active") col else Paper.copy(alpha = 0.1f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            BasicText(p, style = sans(800, 12.sp, col))
                            BasicText("${sc[p] ?: 0}", style = sans(800, 12.sp, Paper))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                BasicText(
                    if (isLocal || cur == who) "Tap or drag to preview a line, release to place." else "Live opponent preview shows as a dashed edge.",
                    style = sans(500, 11.sp, Mute),
                )
                Spacer(Modifier.height(12.dp))
                Canvas(
                    Modifier.fillMaxWidth().aspectRatio(1f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Panel)
                        .border(1.dp, Paper.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
                        .pointerInput(open.id, open.turn, open.status) {
                            if (open.status != "active") return@pointerInput
                            val actor = if (isLocal) cur else who
                            if (!isLocal && cur != who) return@pointerInput
                            detectDragGestures(
                                onDragStart = { pos ->
                                    val edge = findNearestDbEdge(pos, size.width.toFloat(), open)
                                    localHover = edge
                                    if (!isLocal && canOnline && edge != null) {
                                        Live.publishDotsHover(open.id, edge.first, edge.second)
                                    }
                                },
                                onDragEnd = {
                                    val edge = localHover
                                    localHover = null
                                    if (!isLocal && canOnline) Live.clearDotsHover(open.id)
                                    if (edge != null) {
                                        haptic.performHapticFeedback(Hx.tick)
                                        saveGame(applyDbMove(open, edge.first, edge.second, actor))
                                    }
                                },
                                onDragCancel = {
                                    localHover = null
                                    if (!isLocal && canOnline) Live.clearDotsHover(open.id)
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val edge = findNearestDbEdge(change.position, size.width.toFloat(), open)
                                    if (edge != localHover) {
                                        localHover = edge
                                        if (!isLocal && canOnline) {
                                            if (edge != null) Live.publishDotsHover(open.id, edge.first, edge.second)
                                            else Live.clearDotsHover(open.id)
                                        }
                                    }
                                },
                            )
                        }
                        .pointerInput(open.id, open.turn, open.status) {
                            if (open.status != "active") return@pointerInput
                            val actor = if (isLocal) cur else who
                            if (!isLocal && cur != who) return@pointerInput
                            detectTapGestures { pos ->
                                val edge = findNearestDbEdge(pos, size.width.toFloat(), open)
                                if (edge != null) {
                                    haptic.performHapticFeedback(Hx.tick)
                                    if (!isLocal && canOnline) Live.clearDotsHover(open.id)
                                    saveGame(applyDbMove(open, edge.first, edge.second, actor))
                                }
                            }
                        },
                ) {
                    val pad = size.width * 0.09f
                    val cell = (size.width - pad * 2f) / n
                    // Boxes
                    for (r in 0 until n) for (c in 0 until n) {
                        val owner = open.boxes[r * n + c]
                        if (owner.isNotEmpty()) {
                            val col = PLAYER_COLORS[owner] ?: Orange
                            drawRect(col.copy(alpha = 0.38f), Offset(pad + c * cell, pad + r * cell), Size(cell, cell))
                        }
                    }
                    // Grid guide edges
                    for (r in 0..n) for (c in 0 until n) {
                        val owner = open.h[r * n + c]
                        val col = if (owner.isEmpty()) Paper.copy(alpha = 0.14f) else (PLAYER_COLORS[owner] ?: Orange)
                        drawLine(
                            col,
                            Offset(pad + c * cell, pad + r * cell),
                            Offset(pad + (c + 1) * cell, pad + r * cell),
                            strokeWidth = if (owner.isEmpty()) 2.dp.toPx() else 5.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                    for (r in 0 until n) for (c in 0..n) {
                        val owner = open.v[r * (n + 1) + c]
                        val col = if (owner.isEmpty()) Paper.copy(alpha = 0.14f) else (PLAYER_COLORS[owner] ?: Orange)
                        drawLine(
                            col,
                            Offset(pad + c * cell, pad + r * cell),
                            Offset(pad + c * cell, pad + (r + 1) * cell),
                            strokeWidth = if (owner.isEmpty()) 2.dp.toPx() else 5.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                    // Live hover preview (own drag or opponent RTDB hover)
                    val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
                    fun drawPreviewEdge(isH: Boolean, idx: Int, col: Color) {
                        if (isH && idx in open.h.indices && open.h[idx].isEmpty()) {
                            val r = idx / n
                            val c = idx % n
                            drawLine(
                                col,
                                Offset(pad + c * cell, pad + r * cell),
                                Offset(pad + (c + 1) * cell, pad + r * cell),
                                strokeWidth = 6.dp.toPx(),
                                cap = StrokeCap.Round,
                                pathEffect = dash,
                            )
                        } else if (!isH && idx in open.v.indices && open.v[idx].isEmpty()) {
                            val r = idx / (n + 1)
                            val c = idx % (n + 1)
                            drawLine(
                                col,
                                Offset(pad + c * cell, pad + r * cell),
                                Offset(pad + c * cell, pad + (r + 1) * cell),
                                strokeWidth = 6.dp.toPx(),
                                cap = StrokeCap.Round,
                                pathEffect = dash,
                            )
                        }
                    }
                    localHover?.let { (isH, idx) ->
                        val col = (PLAYER_COLORS[if (isLocal) cur else who] ?: Orange).copy(alpha = 0.85f)
                        drawPreviewEdge(isH, idx, col)
                    }
                    if (showRemoteHover) {
                        remoteHover?.let { rh ->
                            val col = (PLAYER_COLORS[rh.by] ?: Mint).copy(alpha = 0.72f)
                            drawPreviewEdge(rh.isH, rh.idx, col)
                        }
                    }
                    // Dots
                    for (r in 0..n) for (c in 0..n) {
                        drawCircle(Paper, radius = 4.5.dp.toPx(), center = Offset(pad + c * cell, pad + r * cell))
                    }
                }
                Spacer(Modifier.height(14.dp))
                if (isPlayer) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val needed = open.neededDeleteVotes()
                        val myVote = who in open.deleteVotes
                        Pill(
                            if (isLocal) "DELETE" else if (myVote) "UNDO DELETE (${open.deleteVotes.size}/$needed)" else "VOTE DELETE (${open.deleteVotes.size}/$needed)",
                            Paper, Black,
                        ) {
                            if (isLocal) {
                                localGames = localGames.filter { it.id != open.id }
                                activeId = null
                            } else {
                                val next = if (myVote) open.deleteVotes - who else (open.deleteVotes + who).distinct()
                                if (next.size >= needed) {
                                    GamesCloud.deleteDocument(GamesCloud.COL_DOTS, open.id)
                                    activeId = null
                                } else {
                                    saveGame(open.copy(deleteVotes = next, updatedAt = System.currentTimeMillis()))
                                }
                            }
                        }
                        if (!isLocal && canOnline) {
                            open.players.filter { it != who }.forEach { friend ->
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(Panel)
                                        .border(1.dp, Mint.copy(alpha = 0.4f), CircleShape)
                                        .press("db_ch_$friend") { Live.sendChallenge(friend, "Dots & Boxes", open.id) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    BasicText("PING $friend", style = geo(700, 9.sp, Mint, tracking = 0.6.sp))
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(80.dp))
            }
        }
        if (open != null && !open.id.startsWith("local_") && canOnline) {
            LiveReactionsHost(
                roomKey = "dots_${open.id}",
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 14.dp, bottom = 14.dp)
                    .widthIn(max = 260.dp),
            )
        }
    }
}
