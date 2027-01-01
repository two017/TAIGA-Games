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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private enum class QuoridorView { SETUP, PLAY, ROOMS }
private enum class QuoridorTool { MOVE, WALL_H, WALL_V }

@Composable
fun QuoridorScreen(
    who: String,
    onlineReady: Boolean,
    onRequestAuth: () -> Unit,
    onBack: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    var view by remember { mutableStateOf(QuoridorView.SETUP) }
    var opponents by remember(who) { mutableStateOf(setOf(EXTENDED_PLAYERS.first { it != who })) }
    var goalMode by remember { mutableStateOf(QuoridorEngine.GoalMode.OPPOSITE) }
    var localState by remember { mutableStateOf<QuoridorEngine.State?>(null) }
    var activeRoomId by remember { mutableStateOf<String?>(null) }
    var rooms by remember { mutableStateOf<List<QuoridorEngine.Room>>(emptyList()) }
    var onlineError by remember { mutableStateOf<String?>(null) }
    var tool by remember { mutableStateOf(QuoridorTool.MOVE) }
    var previewWall by remember { mutableStateOf<QuoridorEngine.Wall?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(LiveNav.quoridorRoomId) {
        val nav = LiveNav.quoridorRoomId ?: return@LaunchedEffect
        LiveNav.quoridorRoomId = null
        activeRoomId = nav
        view = QuoridorView.PLAY
    }
    LaunchedEffect(activeRoomId) { Live.setRoom(activeRoomId ?: "") }
    DisposableEffect(Unit) { onDispose { Live.setRoom("") } }

    DisposableEffect(onlineReady) {
        val stop = if (onlineReady) {
            GamesCloud.listenCollection(
                GamesCloud.COL_QUORIDOR,
                onError = { onlineError = it },
            ) { docs ->
                onlineError = null
                rooms = docs.mapNotNull { (id, d) -> QuoridorEngine.fromDoc(id, d) }
                    .sortedByDescending { it.updatedAt }
            }
        } else ({})
        onDispose { stop() }
    }

    val roomClock = rememberRoomClock()
    val activeRoom = rooms.firstOrNull { it.id == activeRoomId }
    val state = activeRoom?.state ?: localState

    LaunchedEffect(activeRoomId, onlineReady, who) {
        val rid = activeRoomId
        if (rid == null || !onlineReady) return@LaunchedEffect
        while (true) {
            RoomPresence.beat(GamesCloud.COL_QUORIDOR, rid, who)
            delay(RoomPresence.BEAT_MS)
        }
    }

    fun leavePlay() {
        activeRoomId = null
        localState = null
        previewWall = null
        feedback = null
        tool = QuoridorTool.MOVE
        view = QuoridorView.SETUP
    }

    fun commitAction(action: QuoridorEngine.Action) {
        val cur = state ?: return
        val next = QuoridorEngine.apply(cur, action) ?: return
        previewWall = null
        feedback = null
        haptic.performHapticFeedback(if (action is QuoridorEngine.Action.PlaceWall) Hx.land else Hx.tick)
        if (next.winner != null) {
            haptic.performHapticFeedback(Hx.open)
            MemeAudio.playTrigger("win")
        }
        val room = activeRoom
        if (room != null && onlineReady) {
            val now = System.currentTimeMillis()
            GamesCloud.setDocument(
                GamesCloud.COL_QUORIDOR,
                room.id,
                QuoridorEngine.toDoc(room.host, next, now, room.seen + (who to now)),
            ) { err -> onlineError = err }
        } else {
            localState = next
        }
    }

    // Automatic turn for local Bot opponent
    LaunchedEffect(state?.moves, state?.winner, activeRoomId) {
        val cur = state ?: return@LaunchedEffect
        if (activeRoomId != null || cur.winner != null || !cur.current.isBot) return@LaunchedEffect
        delay(420)
        val pick = QuoridorEngine.botAction(cur) ?: return@LaunchedEffect
        commitAction(pick)
    }

    BackHandler {
        if (view == QuoridorView.PLAY) leavePlay() else if (view == QuoridorView.ROOMS) view = QuoridorView.SETUP else onBack()
    }

    when (view) {
        QuoridorView.SETUP -> {
            val others = remember(who) { EXTENDED_PLAYERS.filter { it != who } }
            val count = opponents.size + 1
            val canCenter = count >= 3
            val effGoal = if (canCenter) goalMode else QuoridorEngine.GoalMode.OPPOSITE
            val note = when {
                effGoal == QuoridorEngine.GoalMode.CENTER -> "3–4P race to the exact center square (4,4). Walls block 2 squares."
                else -> "Reach the opposite edge first. Walls block 2 squares and can never trap anyone."
            }
            SetupPoster(
                who = who,
                word = "QUORIDOR",
                players = others.map { p ->
                    Choice(p, p in opponents) {
                        opponents = when {
                            p in opponents && opponents.size > 1 -> opponents - p
                            p !in opponents && opponents.size < 3 -> opponents + p
                            else -> opponents
                        }
                    }
                },
                modes = listOf(
                    Choice("OPPOSITE", effGoal == QuoridorEngine.GoalMode.OPPOSITE) { goalMode = QuoridorEngine.GoalMode.OPPOSITE },
                    Choice("CENTER", effGoal == QuoridorEngine.GoalMode.CENTER && canCenter) {
                        if (canCenter) goalMode = QuoridorEngine.GoalMode.CENTER
                    },
                ),
                settings = listOf(
                    Choice("VS BOT", false) {
                        val st = QuoridorEngine.newGame(listOf(who, "BOT"), effGoal, botIds = setOf("BOT"))
                        activeRoomId = null
                        localState = st
                        tool = QuoridorTool.MOVE
                        previewWall = null
                        view = QuoridorView.PLAY
                    },
                ),
                onBack = onBack,
                offline = {
                    val roster = listOf(who) + opponents.toList()
                    activeRoomId = null
                    localState = QuoridorEngine.newGame(roster, effGoal)
                    tool = QuoridorTool.MOVE
                    previewWall = null
                    view = QuoridorView.PLAY
                },
                online = if (onlineReady) ({
                    val roster = listOf(who) + opponents.toList()
                    val now = System.currentTimeMillis()
                    val id = "q_${now}"
                    val st = QuoridorEngine.newGame(roster, effGoal)
                    GamesCloud.setDocument(GamesCloud.COL_QUORIDOR, id, QuoridorEngine.toDoc(who, st, now)) { err ->
                        if (err != null) {
                            onlineError = err
                        } else {
                            Live.notifyMatchStart(roster, who, "Quoridor", id)
                            activeRoomId = id
                            localState = null
                            tool = QuoridorTool.MOVE
                            previewWall = null
                            view = QuoridorView.PLAY
                        }
                    }
                }) else null,
                browse = { view = QuoridorView.ROOMS },
                note = onlineError ?: note,
            )
        }

        QuoridorView.ROOMS -> {
            val alive = rooms.filter { it.isAlive(roomClock) }
            Column(
                Modifier
                    .fillMaxSize()
                    .background(Brand.Black)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.press("q_rooms_back") { view = QuoridorView.SETUP }.padding(vertical = 8.dp)) {
                        ArrowGlyph(22.dp, Brand.White, forward = false)
                    }
                    BasicText("OPEN ROOMS", style = brandType(900, 12.sp, Brand.Orange))
                }
                Spacer(Modifier.height(16.dp))
                FitText("QUORIDOR", Brand.White, Modifier.fillMaxWidth(), maxSize = 48.sp)
                Spacer(Modifier.height(16.dp))
                if (onlineError != null) {
                    BasicText(onlineError!!, Modifier.fillMaxWidth().background(Brand.Orange).padding(14.dp), style = brandType(700, 12.sp, Brand.Black))
                    Spacer(Modifier.height(12.dp))
                }
                if (alive.isEmpty()) {
                    BasicText(
                        if (onlineReady) "No active Quoridor rooms right now." else "Sign in on Home to join online rooms.",
                        style = brandType(500, 14.sp, Brand.White),
                    )
                    if (!onlineReady) {
                        Spacer(Modifier.height(12.dp))
                        BrandPill("SIGN IN", fill = Brand.Orange, ink = Brand.Black) { onRequestAuth() }
                    }
                } else {
                    alive.forEach { r ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(Brand.Charcoal)
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                BasicText(r.state.pawns.joinToString(" · ") { it.id }, style = brandType(900, 14.sp, Brand.White))
                                BasicText("${r.state.goalMode.label} · ${r.state.moves} MOVES", style = brandType(500, 11.sp, Brand.Orange))
                            }
                            BrandPill(if (who in r.state.pawns.map { it.id }) "JOIN" else "WATCH", fill = Brand.Orange, ink = Brand.Black) {
                                activeRoomId = r.id
                                localState = null
                                view = QuoridorView.PLAY
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
        }

        QuoridorView.PLAY -> {
            val st = state ?: return
            val isOnline = activeRoom != null
            val myTurn = !isOnline || st.current.id == who
            val legalMoveCells = remember(st) { if (myTurn && !st.current.isBot) QuoridorEngine.legalMoves(st) else emptySet() }

            Column(
                Modifier
                    .fillMaxSize()
                    .background(Brand.Black)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.press("q_play_back") { leavePlay() }.padding(6.dp)) {
                        ArrowGlyph(22.dp, Brand.White, forward = false)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        BasicText("QUORIDOR · ${st.goalMode.label}", style = brandType(900, 11.sp, Brand.Orange))
                        BasicText(st.lastNote.ifBlank { "${st.current.id} TO MOVE" }, style = brandType(900, 14.sp, Brand.White), maxLines = 1)
                    }
                    BrandPill("RESET", fill = Brand.Charcoal, ink = Brand.White) {
                        if (!isOnline) {
                            val bots = st.pawns.filter { it.isBot }.map { it.id }.toSet()
                            localState = QuoridorEngine.newGame(st.pawns.map { it.id }, st.goalMode, bots)
                            previewWall = null
                            feedback = null
                            tool = QuoridorTool.MOVE
                        } else {
                            leavePlay()
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))

                // Player wall counts & turn highlight
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    st.pawns.forEachIndexed { i, p ->
                        val active = i == st.turnIdx && st.winner == null
                        val won = st.winner == p.id
                        Column(
                            Modifier
                                .weight(1f)
                                .background(if (won || active) Brand.Orange else Brand.Charcoal)
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            BasicText(p.id, style = brandType(900, 11.sp, if (won || active) Brand.Black else Brand.White), maxLines = 1)
                            BasicText("${p.wallsLeft}W", style = brandType(700, 10.sp, if (won || active) Brand.Black else Brand.Orange), maxLines = 1)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))

                // 9×9 Quoridor Board
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .background(Brand.Charcoal)
                        .pointerInput(st, tool, previewWall, myTurn) {
                            detectTapGestures { offset ->
                                if (!myTurn || st.winner != null || st.current.isBot) return@detectTapGestures
                                val w = size.width.toFloat()
                                val cell = w / QuoridorEngine.SIZE
                                if (tool == QuoridorTool.MOVE) {
                                    val c = (offset.x / cell).toInt().coerceIn(0, QuoridorEngine.SIZE - 1)
                                    val r = (offset.y / cell).toInt().coerceIn(0, QuoridorEngine.SIZE - 1)
                                    if (QuoridorEngine.Cell(r, c) in legalMoveCells) {
                                        commitAction(QuoridorEngine.Action.Move(r, c))
                                    } else {
                                        haptic.performHapticFeedback(Hx.deny)
                                    }
                                } else {
                                    val dir = if (tool == QuoridorTool.WALL_H) QuoridorEngine.WallDir.H else QuoridorEngine.WallDir.V
                                    val c = (offset.x / cell - 0.5f).toInt().coerceIn(0, QuoridorEngine.MAX_WALL_ANCHOR)
                                    val r = (offset.y / cell - 0.5f).toInt().coerceIn(0, QuoridorEngine.MAX_WALL_ANCHOR)
                                    val candidate = QuoridorEngine.Wall(r, c, dir)
                                    val err = QuoridorEngine.wallError(st, candidate)
                                    if (err != null) {
                                        previewWall = null
                                        feedback = err
                                        haptic.performHapticFeedback(Hx.deny)
                                    } else if (previewWall == candidate) {
                                        commitAction(QuoridorEngine.Action.PlaceWall(candidate))
                                    } else {
                                        previewWall = candidate
                                        feedback = "TAP AGAIN OR PRESS PLACE"
                                        haptic.performHapticFeedback(Hx.tick)
                                    }
                                }
                            }
                        },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val s = size.width
                        val cell = s / QuoridorEngine.SIZE
                        val gap = cell * 0.14f
                        val tile = cell - gap
                        val pad = gap * 0.5f

                        // Goal edge strips (or center tile highlight)
                        st.pawns.forEachIndexed { idx, p ->
                            val stripColor = if (idx % 2 == 0) Brand.Orange else Brand.White
                            when (p.goal) {
                                QuoridorEngine.GoalSide.TOP -> drawRect(stripColor, Offset(0f, 0f), Size(s, pad + 3f))
                                QuoridorEngine.GoalSide.BOTTOM -> drawRect(stripColor, Offset(0f, s - pad - 3f), Size(s, pad + 3f))
                                QuoridorEngine.GoalSide.LEFT -> drawRect(stripColor, Offset(0f, 0f), Size(pad + 3f, s))
                                QuoridorEngine.GoalSide.RIGHT -> drawRect(stripColor, Offset(s - pad - 3f, 0f), Size(pad + 3f, s))
                                QuoridorEngine.GoalSide.CENTER_CELL -> Unit
                            }
                        }

                        // Grid squares
                        for (r in 0 until QuoridorEngine.SIZE) {
                            for (c in 0 until QuoridorEngine.SIZE) {
                                val isCenterGoal = st.goalMode == QuoridorEngine.GoalMode.CENTER && r == QuoridorEngine.CENTER && c == QuoridorEngine.CENTER
                                val left = c * cell + pad
                                val top = r * cell + pad
                                drawRect(
                                    color = if (isCenterGoal) Brand.Orange else Brand.Black,
                                    topLeft = Offset(left, top),
                                    size = Size(tile, tile),
                                )
                                if (tool == QuoridorTool.MOVE && QuoridorEngine.Cell(r, c) in legalMoveCells) {
                                    drawCircle(
                                        color = Brand.Orange,
                                        radius = tile * 0.18f,
                                        center = Offset(left + tile * 0.5f, top + tile * 0.5f),
                                    )
                                }
                            }
                        }

                        // Placed 2-square walls
                        fun drawWall(wall: QuoridorEngine.Wall, color: androidx.compose.ui.graphics.Color) {
                            val thickness = gap * 1.15f
                            if (wall.dir == QuoridorEngine.WallDir.H) {
                                val left = wall.c * cell + pad
                                val top = (wall.r + 1) * cell - thickness * 0.5f
                                drawRect(color, Offset(left, top), Size(cell * 2f - gap, thickness))
                            } else {
                                val left = (wall.c + 1) * cell - thickness * 0.5f
                                val top = wall.r * cell + pad
                                drawRect(color, Offset(left, top), Size(thickness, cell * 2f - gap))
                            }
                        }
                        st.walls.forEach { drawWall(it, Brand.White) }
                        previewWall?.let { drawWall(it, Brand.Orange) }

                        // Player pawns (4 crisp geometric shapes using strict Brand inks)
                        st.pawns.forEachIndexed { idx, p ->
                            val cx = p.c * cell + cell * 0.5f
                            val cy = p.r * cell + cell * 0.5f
                            val rad = tile * 0.30f
                            when (idx) {
                                0 -> drawCircle(Brand.Orange, rad, Offset(cx, cy))
                                1 -> drawRect(Brand.White, Offset(cx - rad * 0.85f, cy - rad * 0.85f), Size(rad * 1.7f, rad * 1.7f))
                                2 -> {
                                    val path = Path().apply {
                                        moveTo(cx, cy - rad)
                                        lineTo(cx + rad, cy)
                                        lineTo(cx, cy + rad)
                                        lineTo(cx - rad, cy)
                                        close()
                                    }
                                    drawPath(path, Brand.Orange)
                                }
                                else -> drawCircle(Brand.White, rad * 0.85f, Offset(cx, cy), style = Stroke(width = rad * 0.42f))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                val msg = onlineError ?: feedback ?: when {
                    st.winner != null -> "${st.winner} reached the goal first."
                    !myTurn -> "Waiting for ${st.current.id}."
                    tool == QuoridorTool.MOVE -> "Tap a highlighted square to step or jump."
                    st.current.wallsLeft <= 0 -> "No walls left — switch to MOVE."
                    else -> "Tap a groove to preview a 2-square wall."
                }
                BasicText(msg, style = brandType(700, 12.sp, if (feedback != null || onlineError != null) Brand.Orange else Brand.White))

                Spacer(Modifier.height(10.dp))
                if (st.winner == null) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BrandPill("MOVE", fill = if (tool == QuoridorTool.MOVE) Brand.Orange else Brand.Charcoal, ink = if (tool == QuoridorTool.MOVE) Brand.Black else Brand.White) {
                            tool = QuoridorTool.MOVE; previewWall = null; feedback = null
                        }
                        BrandPill("WALL ─", fill = if (tool == QuoridorTool.WALL_H) Brand.Orange else Brand.Charcoal, ink = if (tool == QuoridorTool.WALL_H) Brand.Black else Brand.White) {
                            tool = QuoridorTool.WALL_H; previewWall = null; feedback = null
                        }
                        BrandPill("WALL │", fill = if (tool == QuoridorTool.WALL_V) Brand.Orange else Brand.Charcoal, ink = if (tool == QuoridorTool.WALL_V) Brand.Black else Brand.White) {
                            tool = QuoridorTool.WALL_V; previewWall = null; feedback = null
                        }
                        Spacer(Modifier.weight(1f))
                        if (previewWall != null && myTurn) {
                            BrandPill("PLACE", fill = Brand.White, ink = Brand.Black) {
                                previewWall?.let { commitAction(QuoridorEngine.Action.PlaceWall(it)) }
                            }
                        }
                    }
                } else {
                    BrandPill("PLAY AGAIN", fill = Brand.Orange, ink = Brand.Black) {
                        if (!isOnline) {
                            val bots = st.pawns.filter { it.isBot }.map { it.id }.toSet()
                            localState = QuoridorEngine.newGame(st.pawns.map { it.id }, st.goalMode, bots)
                            previewWall = null
                            feedback = null
                            tool = QuoridorTool.MOVE
                        } else {
                            leavePlay()
                        }
                    }
                }

                Spacer(Modifier.weight(1f))
                if (activeRoomId != null && onlineReady) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        LiveReactionsHost(roomKey = "q_$activeRoomId")
                    }
                }
            }
        }
    }
}
