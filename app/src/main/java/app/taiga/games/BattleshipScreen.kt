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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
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

private const val COL_BATTLESHIP = "battleship"

private val NavalBg = Color(0xFF05080A)
private val RadarSurface = Color(0xFF071115)
private val RadarCyan = Color(0xFF14D9C4)
private val RadarGrid = Color(0xFF194B4E)
private val WarnYellow = Color(0xFFFFD60A)
private val HullSteel = Color(0xFF2B3A42)
private val HullLight = Color(0xFF4F6B78)
private val SunkDark = Color(0xFF3A0D0A)

private enum class BsView { LOBBY, PLAY }

private data class BsExplosion(
    val x: Int,
    val y: Int,
    val isSunk: Boolean,
    val startedAt: Float,
)

private data class BsRoom(
    val id: String,
    val host: String,
    val status: String,
    val updatedAt: Long,
    val match: BattleshipEngine.Match,
    val p0Ready: Boolean,
    val p1Ready: Boolean,
)

private fun bsRoomFromDoc(id: String, d: Map<String, Any?>): BsRoom? {
    val match = BattleshipEngine.fromDoc(d) ?: return null
    return BsRoom(
        id = id,
        host = d["host"]?.toString() ?: match.players.first(),
        status = d["status"]?.toString() ?: "open",
        updatedAt = (d["at"] as? Number)?.toLong() ?: 0L,
        match = match,
        p0Ready = (d["p0Ready"] as? Boolean) ?: match.fleets[0].isComplete(match.mode),
        p1Ready = (d["p1Ready"] as? Boolean) ?: match.fleets[1].isComplete(match.mode),
    )
}

@Composable
fun BattleshipScreen(
    who: String,
    onlineReady: Boolean,
    onRequestAuth: () -> Unit = {},
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var view by remember { mutableStateOf(BsView.LOBBY) }
    var modePick by remember { mutableStateOf(BattleshipEngine.Mode.CLASSIC) }
    val opponentOptions = remember(who) { EXTENDED_PLAYERS.filter { it != who }.ifEmpty { listOf("ARYK") } }
    var opponentPick by remember(who) { mutableStateOf(opponentOptions.first()) }
    var rooms by remember { mutableStateOf<List<BsRoom>>(emptyList()) }
    var activeRoomId by remember { mutableStateOf<String?>(null) }
    var localMatch by remember {
        mutableStateOf(BattleshipEngine.newMatch(BattleshipEngine.Mode.CLASSIC, listOf(who, "BOT"), vsBot = true))
    }
    var busyCreate by remember { mutableStateOf(false) }

    // Continuous radar clock for sweep, explosions & pulse rings
    var clock by remember { mutableFloatStateOf(0f) }
    var shakePx by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var prev = 0L
        while (true) {
            withFrameNanos { ns ->
                if (prev == 0L) prev = ns
                val dt = ((ns - prev) / 1e9f).coerceIn(0f, 0.05f)
                prev = ns
                clock += dt
                if (shakePx > 0.1f) shakePx *= 0.86f else shakePx = 0f
            }
        }
    }

    // Listen to online rooms
    DisposableEffect(onlineReady) {
        val stop = if (onlineReady) {
            GamesCloud.listenCollection(COL_BATTLESHIP) { docs ->
                val now = System.currentTimeMillis()
                rooms = docs.mapNotNull { (id, d) -> bsRoomFromDoc(id, d) }
                    .filter { it.status != "closed" && now - it.updatedAt < 60 * 60_000L }
                    .sortedByDescending { it.updatedAt }
            }
        } else ({})
        onDispose { stop() }
    }

    LaunchedEffect(activeRoomId) { Live.setRoom(activeRoomId ?: "") }
    DisposableEffect(Unit) { onDispose { Live.setRoom("") } }

    val activeRoom = rooms.firstOrNull { it.id == activeRoomId }

    // ───────────────────────── LOBBY VIEW ─────────────────────────
    if (view == BsView.LOBBY) {
        Column(
            Modifier
                .fillMaxSize()
                .background(NavalBg)
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
        ) {
            // Full-bleed Swiss brutalist sonar poster header
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(RadarCyan)
                    .padding(horizontal = 20.dp, vertical = 22.dp),
            ) {
                Canvas(
                    Modifier
                        .size(132.dp)
                        .align(Alignment.CenterEnd),
                ) {
                    val c = Offset(size.width * 0.65f, size.height * 0.5f)
                    val maxR = size.minDimension * 0.52f
                    for (r in listOf(0.32f, 0.64f, 0.96f)) {
                        drawCircle(Black.copy(alpha = 0.22f), maxR * r, c, style = Stroke(2f))
                    }
                    drawLine(Black.copy(alpha = 0.2f), Offset(c.x - maxR, c.y), Offset(c.x + maxR, c.y), 1.5f)
                    drawLine(Black.copy(alpha = 0.2f), Offset(c.x, c.y - maxR), Offset(c.x, c.y + maxR), 1.5f)
                    rotate(degrees = (clock * 72f) % 360f, pivot = c) {
                        drawLine(Black.copy(alpha = 0.65f), c, Offset(c.x + maxR, c.y), 3f)
                    }
                    drawCircle(Orange, 5f, Offset(c.x + maxR * 0.42f, c.y - maxR * 0.28f))
                }
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText("NAVAL STRATEGY · 2P", style = geo(700, 10.sp, Black, tracking = 1.1.sp))
                        Box(
                            Modifier
                                .background(Black)
                                .press("bs_back", onBack)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            BasicText("BACK", style = geo(700, 10.sp, RadarCyan, tracking = 1.sp))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    BasicText("BATTLE", style = sans(900, 56.sp, Black, tracking = (-2.6).sp, line = 46.sp))
                    BasicText("SHIP", style = sans(900, 56.sp, Black, tracking = (-2.6).sp, line = 46.sp))
                    Spacer(Modifier.height(6.dp))
                    BasicText("RADAR · SALVO · HUNT", style = geo(700, 10.sp, Black.copy(alpha = 0.72f), tracking = 1.4.sp))
                }
            }

            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                BasicText("THEATRE", style = geo(700, 10.sp, Mute, tracking = 1.2.sp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BattleshipEngine.Mode.entries.forEach { m ->
                        val on = m == modePick
                        Column(
                            Modifier
                                .weight(1f)
                                .background(if (on) RadarCyan else Panel)
                                .border(1.5.dp, if (on) RadarCyan else Paper.copy(alpha = 0.16f))
                                .press("bs_mode_${m.name}") { modePick = m }
                                .padding(horizontal = 12.dp, vertical = 14.dp),
                        ) {
                            BasicText(
                                "${m.name}  ${m.label}",
                                style = sans(900, 14.sp, if (on) Black else Paper, tracking = 0.3.sp),
                            )
                            Spacer(Modifier.height(3.dp))
                            val shipLen = m.fleet.joinToString("·") { it.length.toString() }
                            BasicText(
                                "${m.fleet.size} SHIPS ($shipLen)",
                                style = geo(700, 9.sp, if (on) Black.copy(alpha = 0.75f) else Mute, tracking = 0.6.sp),
                            )
                        }
                    }
                }

                BasicText("OPPONENT SEAT", style = geo(700, 10.sp, Mute, tracking = 1.2.sp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    opponentOptions.forEach { seat ->
                        val on = seat == opponentPick
                        Column(
                            Modifier
                                .background(if (on) Paper else Panel)
                                .border(1.dp, if (on) Paper else Paper.copy(alpha = 0.18f))
                                .press("bs_opp_$seat") { opponentPick = seat }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            BasicText(seat, style = sans(900, 13.sp, if (on) Black else Paper))
                            BasicText(
                                PLAYER_NAMES[seat] ?: seat,
                                style = geo(700, 8.sp, if (on) Black.copy(alpha = 0.65f) else Mute),
                            )
                        }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .background(Paper)
                            .press("bs_local") {
                                activeRoomId = null
                                localMatch = BattleshipEngine.newMatch(modePick, listOf(who, opponentPick), vsBot = false)
                                view = BsView.PLAY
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
                            .press("bs_bot") {
                                activeRoomId = null
                                localMatch = BattleshipEngine.newMatch(modePick, listOf(who, "BOT"), vsBot = true)
                                view = BsView.PLAY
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
                        .background(RadarCyan)
                        .press("bs_online") {
                            if (!onlineReady) { onRequestAuth(); return@press }
                            if (busyCreate) return@press
                            busyCreate = true
                            val m = BattleshipEngine.newMatch(modePick, listOf(who, opponentPick), vsBot = false, online = true)
                            val id = "bs_${System.currentTimeMillis()}"
                            GamesCloud.setDocument(COL_BATTLESHIP, id, BattleshipEngine.toDoc(who, m)) { err ->
                                busyCreate = false
                                if (err == null) {
                                    activeRoomId = id
                                    view = BsView.PLAY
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
                        val isPlayer = who in r.match.players
                        val phaseText = when (r.match.phase) {
                            BattleshipEngine.Phase.DONE -> "${r.match.players[r.match.winnerIdx ?: 0]} WON"
                            BattleshipEngine.Phase.PLAYING -> "${r.match.currentPlayer}'S SALVO"
                            else -> "DEPLOYING (${if (r.p0Ready) 1 else 0}${if (r.p1Ready) "+1" else ""}/2)"
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(Panel)
                                .border(1.dp, Paper.copy(alpha = 0.14f))
                                .press("bsj_${r.id}") {
                                    activeRoomId = r.id
                                    view = BsView.PLAY
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                BasicText(r.match.players.joinToString(" VS "), style = sans(800, 14.sp, Paper))
                                BasicText("${r.match.mode.label} · $phaseText", style = geo(700, 9.sp, RadarCyan))
                            }
                            BasicText(
                                if (isPlayer) "JOIN ↗" else "WATCH",
                                style = geo(700, 10.sp, Orange, tracking = 0.8.sp),
                            )
                        }
                    }
                }

                // Compact rules footer
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Panel)
                        .border(1.dp, Paper.copy(alpha = 0.10f))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    BasicText("RULES OF ENGAGEMENT", style = geo(700, 9.sp, RadarCyan, tracking = 1.sp))
                    BasicText("1. Place your fleet on the grid (tap to drop, rotate or randomize).", style = sans(500, 12.sp, Paper.copy(alpha = 0.78f)))
                    BasicText("2. Hits grant an instant bonus shot. Sink the entire fleet to win.", style = sans(500, 12.sp, Paper.copy(alpha = 0.78f)))
                    BasicText("3. Pass & Play hides both fleets behind a privacy curtain.", style = sans(500, 12.sp, Paper.copy(alpha = 0.78f)))
                }
            }
        }
        return
    }

    // ───────────────────────── ACTIVE MATCH ─────────────────────────
    val match = activeRoom?.match ?: localMatch
    val isOnline = activeRoom != null
    val mySeat = if (isOnline) match.players.indexOf(who).takeIf { it >= 0 } ?: 0 else match.turnIdx
    val isSpectator = isOnline && who !in match.players

    // Local setup editing state (for offline P0/P1 or online simultaneous setup)
    var setupHorizontal by remember(match.mode, match.phase, mySeat) { mutableStateOf(true) }
    var draftFleet by remember(activeRoomId, match.phase, match.mode, mySeat) {
        val seed = if (isOnline) match.fleets[mySeat] else when (match.phase) {
            BattleshipEngine.Phase.SETUP_P0 -> match.fleets[0]
            BattleshipEngine.Phase.SETUP_P1 -> match.fleets[1]
            else -> BattleshipEngine.Fleet()
        }
        mutableStateOf(seed)
    }
    var selectedShipCode by remember(activeRoomId, match.phase, match.mode, mySeat) {
        mutableStateOf(match.mode.fleet.first().code)
    }
    var showOwnBoardInBattle by remember(activeRoomId, match.phase) { mutableStateOf(false) }
    var revealEnemyOnDone by remember(activeRoomId) { mutableStateOf(false) }
    var explosions by remember(activeRoomId) { mutableStateOf<List<BsExplosion>>(emptyList()) }
    var seenMoveCount by remember(activeRoomId) { mutableIntStateOf(activeRoom?.match?.moveCount ?: 0) }
    var botThinking by remember { mutableStateOf(false) }
    var busyDeploy by remember { mutableStateOf(false) }

    // Prune expired explosions periodically
    LaunchedEffect(explosions.size) {
        if (explosions.isNotEmpty()) {
            delay(950L)
            explosions = explosions.filter { clock - it.startedAt < 0.9f }
        }
    }

    // Reconcile simultaneous online fleet deployments so neither player gets stuck waiting
    LaunchedEffect(activeRoom?.p0Ready, activeRoom?.p1Ready, activeRoom?.match?.phase) {
        val room = activeRoom ?: return@LaunchedEffect
        if (
            room.p0Ready &&
            room.p1Ready &&
            room.match.phase != BattleshipEngine.Phase.PLAYING &&
            room.match.phase != BattleshipEngine.Phase.DONE &&
            room.host == who
        ) {
            GamesCloud.updateDocument(
                COL_BATTLESHIP,
                room.id,
                mapOf(
                    "phase" to BattleshipEngine.Phase.PLAYING.name,
                    "turnIdx" to 0,
                    "lastNote" to "${room.match.players[0]}'S TURN",
                    "at" to System.currentTimeMillis(),
                ),
            )
        }
    }

    // Trigger remote shot audio & explosion effects in online mode
    LaunchedEffect(activeRoom?.match?.moveCount) {
        val room = activeRoom ?: return@LaunchedEffect
        val m = room.match
        if (m.moveCount > seenMoveCount) {
            seenMoveCount = m.moveCount
            val ls = m.lastShot
            if (ls != null) {
                val isMyRadarShot = ls.shooterIdx == mySeat
                when (ls.outcome) {
                    BattleshipEngine.ShotOutcome.WIN -> {
                        if (isMyRadarShot) explosions = explosions + BsExplosion(ls.x, ls.y, true, clock)
                        shakePx = 18f
                        MemeAudio.playTrigger("win")
                    }
                    BattleshipEngine.ShotOutcome.SUNK -> {
                        if (isMyRadarShot) explosions = explosions + BsExplosion(ls.x, ls.y, true, clock)
                        shakePx = 14f
                        PoolAudio.playPocket()
                        MemeAudio.playTrigger("boom")
                    }
                    BattleshipEngine.ShotOutcome.HIT -> {
                        if (isMyRadarShot) explosions = explosions + BsExplosion(ls.x, ls.y, false, clock)
                        shakePx = 9f
                        PoolAudio.playBallHit(0.9f)
                        MemeAudio.playTrigger("boom")
                    }
                    BattleshipEngine.ShotOutcome.MISS -> {
                        PoolAudio.playRailHit(0.45f)
                        MemeAudio.playTrigger("scratch")
                    }
                }
            }
        }
    }

    fun executeShot(shooterIdx: Int, x: Int, y: Int) {
        if (match.phase != BattleshipEngine.Phase.PLAYING || match.winnerIdx != null) return
        if (match.turnIdx != shooterIdx) return
        val res = BattleshipEngine.fireShot(match, shooterIdx, x, y)
        if (res == null) {
            haptic.performHapticFeedback(Hx.deny)
            return
        }
        val showOnAttackRadar = !match.vsBot || shooterIdx == 0
        when (res.outcome) {
            BattleshipEngine.ShotOutcome.WIN -> {
                if (showOnAttackRadar) explosions = explosions + BsExplosion(x, y, true, clock)
                shakePx = 22f
                haptic.performHapticFeedback(Hx.hit)
                PoolAudio.playPocket()
                MemeAudio.playTrigger("win")
            }
            BattleshipEngine.ShotOutcome.SUNK -> {
                if (showOnAttackRadar) explosions = explosions + BsExplosion(x, y, true, clock)
                shakePx = 15f
                haptic.performHapticFeedback(Hx.hit)
                PoolAudio.playPocket()
                MemeAudio.playTrigger("boom")
            }
            BattleshipEngine.ShotOutcome.HIT -> {
                if (showOnAttackRadar) explosions = explosions + BsExplosion(x, y, false, clock)
                shakePx = 10f
                haptic.performHapticFeedback(Hx.hit)
                PoolAudio.playBallHit(0.9f)
                MemeAudio.playTrigger("boom")
            }
            BattleshipEngine.ShotOutcome.MISS -> {
                haptic.performHapticFeedback(Hx.land)
                PoolAudio.playRailHit(0.45f)
                MemeAudio.playTrigger("scratch")
            }
        }
        if (activeRoom != null) {
            seenMoveCount = res.match.moveCount
            val fields = mutableMapOf<String, Any>(
                "shots0" to BattleshipEngine.encodeShots(res.match.shotsBy[0]),
                "shots1" to BattleshipEngine.encodeShots(res.match.shotsBy[1]),
                "turnIdx" to res.match.turnIdx,
                "phase" to res.match.phase.name,
                "winnerIdx" to (res.match.winnerIdx ?: -1),
                "lastShot" to BattleshipEngine.encodeLastShot(res.match.lastShot),
                "moveCount" to res.match.moveCount,
                "streak" to res.match.streak,
                "lastNote" to res.match.lastNote,
                "status" to if (res.match.winnerIdx != null) "done" else "open",
                "at" to System.currentTimeMillis(),
            )
            GamesCloud.updateDocument(COL_BATTLESHIP, activeRoom.id, fields)
        } else {
            localMatch = res.match
            if (res.outcome == BattleshipEngine.ShotOutcome.MISS && !match.vsBot) {
                // Keep view clean when privacy curtain pops up
                showOwnBoardInBattle = false
            }
        }
    }

    // Smart Hunt-and-Target Bot loop
    LaunchedEffect(match.phase, match.turnIdx, match.moveCount, match.winnerIdx, activeRoomId) {
        if (!isOnline && match.vsBot && match.phase == BattleshipEngine.Phase.PLAYING && match.winnerIdx == null && match.turnIdx == 1) {
            botThinking = true
            delay(560L)
            val pick = BattleshipEngine.pickBotShot(match, botIdx = 1)
            botThinking = false
            if (pick != null) executeShot(1, pick.first, pick.second)
        } else {
            botThinking = false
        }
    }

    // Determine exact screen mode for online vs local
    val localSetupPlayer = when (match.phase) {
        BattleshipEngine.Phase.SETUP_P0 -> 0
        BattleshipEngine.Phase.SETUP_P1 -> 1
        else -> null
    }
    val onlineNeedsMySetup = isOnline && !isSpectator &&
        match.phase != BattleshipEngine.Phase.PLAYING &&
        match.phase != BattleshipEngine.Phase.DONE &&
        !match.fleets[mySeat].isComplete(match.mode)
    val onlineWaitingOther = isOnline &&
        match.phase != BattleshipEngine.Phase.PLAYING &&
        match.phase != BattleshipEngine.Phase.DONE &&
        (isSpectator || match.fleets[mySeat].isComplete(match.mode))

    val showSetup = if (isOnline) onlineNeedsMySetup else localSetupPlayer != null
    val setupIdx = if (isOnline) mySeat else (localSetupPlayer ?: 0)
    val showCurtain = !isOnline && (match.phase == BattleshipEngine.Phase.CURTAIN_TO_P1 || match.phase == BattleshipEngine.Phase.CURTAIN_TO_TURN)

    Box(
        Modifier
            .fillMaxSize()
            .background(NavalBg)
            .graphicsLayer {
                translationX = sin(clock * 70f) * shakePx
                translationY = cos(clock * 58f) * shakePx * 0.7f
            },
    ) {
        when {
            // ───────── PRIVACY CURTAIN (Pass & Play) ─────────
            showCurtain -> {
                val nextPlayerIdx = if (match.phase == BattleshipEngine.Phase.CURTAIN_TO_P1) 1 else match.turnIdx
                val nextName = match.players.getOrElse(nextPlayerIdx) { "PLAYER" }
                val nextAction = if (match.phase == BattleshipEngine.Phase.CURTAIN_TO_P1) "DEPLOY YOUR FLEET" else "VIEW FLEET & FIRE"
                PrivacyCurtain(
                    playerName = nextName,
                    actionLabel = nextAction,
                    lastShotSummary = if (match.phase == BattleshipEngine.Phase.CURTAIN_TO_TURN) match.lastShot?.let {
                        val c = match.coordLabel(it.x, it.y)
                        "${match.players[it.shooterIdx]} FIRED $c — ${it.outcome.name}"
                    } else null,
                    clock = clock,
                    onReveal = {
                        haptic.performHapticFeedback(Hx.open)
                        localMatch = BattleshipEngine.dismissCurtain(match)
                    },
                    onBackToLobby = {
                        activeRoomId = null
                        view = BsView.LOBBY
                    },
                )
            }

            // ───────── ONLINE WAITING FOR OPPONENT FLEET ─────────
            onlineWaitingOther -> {
                val otherIdx = match.opponentOf(mySeat)
                val otherName = match.players.getOrElse(otherIdx) { "OPPONENT" }
                Column(
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .background(Panel)
                                .border(1.dp, Paper.copy(alpha = 0.2f))
                                .press("bs_wait_back") {
                                    activeRoomId = null
                                    view = BsView.LOBBY
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        ) {
                            BasicText("BACK", style = geo(700, 9.sp, Paper, tracking = 1.sp))
                        }
                        BasicText("ONLINE · ${match.mode.label}", style = geo(700, 10.sp, RadarCyan, tracking = 1.sp))
                    }
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Canvas(Modifier.size(160.dp)) {
                            val c = Offset(size.width / 2f, size.height / 2f)
                            val r = size.minDimension * 0.45f
                            for (k in 0..2) {
                                val p = ((clock * 0.5f + k * 0.33f) % 1f)
                                drawCircle(RadarCyan.copy(alpha = (1f - p) * 0.65f), r * p, c, style = Stroke(3f))
                            }
                            drawCircle(RadarCyan.copy(alpha = 0.3f), r, c, style = Stroke(2f))
                            rotate((clock * 95f) % 360f, pivot = c) {
                                drawLine(RadarCyan, c, Offset(c.x + r, c.y), 3f)
                            }
                        }
                        BasicText(
                            if (isSpectator) "FLEETS DEPLOYING" else "FLEET LOCKED",
                            style = sans(900, 34.sp, RadarCyan, tracking = (-1.2).sp),
                        )
                        BasicText(
                            if (isSpectator) "WAITING FOR BOTH COMMANDERS…" else "WAITING FOR $otherName TO DEPLOY…",
                            style = geo(700, 11.sp, Paper.copy(alpha = 0.78f), tracking = 1.sp),
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }

            // ───────── FLEET SETUP (Tap-to-Place + Rotate + Randomize) ─────────
            showSetup -> {
                val activeSpec = match.mode.fleet.firstOrNull { it.code == selectedShipCode }
                    ?: match.mode.fleet.firstOrNull { spec -> draftFleet.shipByCode(spec.code) == null }
                    ?: match.mode.fleet.first()
                val complete = draftFleet.isComplete(match.mode)

                Column(
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Header bar
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .background(Panel)
                                .border(1.dp, Paper.copy(alpha = 0.2f))
                                .press("bs_setup_exit") {
                                    activeRoomId = null
                                    view = BsView.LOBBY
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        ) {
                            BasicText("BACK", style = geo(700, 9.sp, Paper, tracking = 1.sp))
                        }
                        BasicText(
                            "DEPLOY · ${match.players[setupIdx]}",
                            style = geo(700, 11.sp, RadarCyan, tracking = 0.9.sp),
                            maxLines = 1,
                        )
                        BasicText(
                            "${draftFleet.ships.size}/${match.mode.fleet.size}",
                            style = sans(900, 12.sp, if (complete) Mint else WarnYellow),
                        )
                    }

                    // Orientation & helper banner
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(Panel)
                            .border(1.dp, RadarGrid)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(
                            if (complete) "ALL SHIPS READY — TAP DEPLOY" else "TAP GRID: ${activeSpec.name} (${activeSpec.length})",
                            style = geo(700, 9.sp, if (complete) Mint else Paper, tracking = 0.7.sp),
                            maxLines = 1,
                        )
                        BasicText(
                            if (setupHorizontal) "HORIZ ⇄" else "VERT ⇅",
                            style = geo(700, 9.sp, RadarCyan, tracking = 0.8.sp),
                        )
                    }

                    // Interactive Setup Grid with Coordinates
                    LabeledGridBox(
                        boardSize = match.mode.size,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f),
                    ) {
                        Canvas(
                            Modifier
                                .fillMaxSize()
                                .pointerInput(match.mode, draftFleet, activeSpec, setupHorizontal) {
                                    detectTapGestures { offset ->
                                        val sz = match.mode.size
                                        val cw = size.width / sz.toFloat()
                                        val ch = size.height / sz.toFloat()
                                        val cx = (offset.x / cw).toInt().coerceIn(0, sz - 1)
                                        val cy = (offset.y / ch).toInt().coerceIn(0, sz - 1)
                                        val existing = draftFleet.shipAt(cx, cy)
                                        if (existing != null && existing.code != activeSpec.code) {
                                            // Tap placed ship to pick it up for repositioning
                                            draftFleet = BattleshipEngine.removeShip(draftFleet, existing.code)
                                            selectedShipCode = existing.code
                                            setupHorizontal = existing.horizontal
                                            haptic.performHapticFeedback(Hx.tick)
                                            PoolAudio.playBallHit(0.35f)
                                        } else {
                                            val placed = BattleshipEngine.placeShip(draftFleet, match.mode, activeSpec, cx, cy, setupHorizontal)
                                            if (placed != null) {
                                                draftFleet = placed
                                                haptic.performHapticFeedback(Hx.land)
                                                PoolAudio.playBallHit(0.55f)
                                                val nextUnplaced = match.mode.fleet.firstOrNull { sp -> placed.shipByCode(sp.code) == null }
                                                if (nextUnplaced != null) selectedShipCode = nextUnplaced.code
                                            } else {
                                                haptic.performHapticFeedback(Hx.deny)
                                            }
                                        }
                                    }
                                },
                        ) {
                            drawSetupBoard(
                                mode = match.mode,
                                fleet = draftFleet,
                                clock = clock,
                            )
                        }
                    }

                    // Controls row
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            Modifier
                                .weight(1f)
                                .background(Panel)
                                .border(1.5.dp, RadarCyan)
                                .press("bs_rotate") {
                                    setupHorizontal = !setupHorizontal
                                    haptic.performHapticFeedback(Hx.tick)
                                }
                                .padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                if (setupHorizontal) "ROTATE ⇅" else "ROTATE ⇄",
                                style = geo(700, 10.sp, RadarCyan, tracking = 0.7.sp),
                            )
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .background(Panel)
                                .border(1.dp, Paper.copy(alpha = 0.25f))
                                .press("bs_random") {
                                    draftFleet = BattleshipEngine.randomizeFleet(match.mode)
                                    haptic.performHapticFeedback(Hx.open)
                                    PoolAudio.playBallHit(0.65f)
                                }
                                .padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText("RANDOMIZE", style = geo(700, 10.sp, Paper, tracking = 0.7.sp))
                        }
                        Box(
                            Modifier
                                .background(Panel)
                                .border(1.dp, Orange.copy(alpha = 0.55f))
                                .press("bs_clear") {
                                    draftFleet = BattleshipEngine.Fleet()
                                    selectedShipCode = match.mode.fleet.first().code
                                    haptic.performHapticFeedback(Hx.tick)
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText("CLEAR", style = geo(700, 10.sp, Orange, tracking = 0.7.sp))
                        }
                    }

                    // Ship dock
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        match.mode.fleet.forEach { spec ->
                            val isPlaced = draftFleet.shipByCode(spec.code) != null
                            val isSel = spec.code == activeSpec.code && !complete
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .background(if (isSel) RadarCyan.copy(alpha = 0.16f) else Panel)
                                    .border(1.dp, if (isSel) RadarCyan else if (isPlaced) Mint.copy(alpha = 0.5f) else Paper.copy(alpha = 0.14f))
                                    .press("bs_dock_${spec.code}") {
                                        if (isPlaced) {
                                            draftFleet = BattleshipEngine.removeShip(draftFleet, spec.code)
                                        }
                                        selectedShipCode = spec.code
                                        haptic.performHapticFeedback(Hx.tick)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BasicText(
                                    spec.name,
                                    style = sans(800, 11.sp, if (isSel) RadarCyan else if (isPlaced) Mint else Paper, tracking = 0.4.sp),
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                                    repeat(spec.length) {
                                        Box(
                                            Modifier
                                                .size(width = 12.dp, height = 8.dp)
                                                .background(if (isPlaced) Mint else if (isSel) RadarCyan else HullLight),
                                        )
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    BasicText(
                                        if (isPlaced) "SET" else "${spec.length}",
                                        style = geo(700, 8.sp, if (isPlaced) Mint else Mute),
                                    )
                                }
                            }
                        }
                    }

                    // Deploy button
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(if (complete) RadarCyan else Panel)
                            .border(1.5.dp, if (complete) RadarCyan else Paper.copy(alpha = 0.15f))
                            .press("bs_deploy") {
                                if (!complete || busyDeploy) {
                                    haptic.performHapticFeedback(Hx.deny)
                                    return@press
                                }
                                haptic.performHapticFeedback(Hx.open)
                                if (activeRoom != null) {
                                    busyDeploy = true
                                    val otherReady = if (mySeat == 0) activeRoom.p1Ready else activeRoom.p0Ready
                                    val fields = mutableMapOf<String, Any>(
                                        (if (mySeat == 0) "p0Ships" else "p1Ships") to BattleshipEngine.encodeFleet(draftFleet),
                                        (if (mySeat == 0) "p0Ready" else "p1Ready") to true,
                                        "phase" to if (otherReady) BattleshipEngine.Phase.PLAYING.name else BattleshipEngine.Phase.SETUP_P0.name,
                                        "lastNote" to if (otherReady) "${match.players[0]}'S TURN" else "WAITING FOR ${match.players[match.opponentOf(mySeat)]}",
                                        "at" to System.currentTimeMillis(),
                                    )
                                    GamesCloud.updateDocument(COL_BATTLESHIP, activeRoom.id, fields) {
                                        busyDeploy = false
                                    }
                                } else {
                                    val nextFleets = if (setupIdx == 0) listOf(draftFleet, match.fleets[1]) else listOf(match.fleets[0], draftFleet)
                                    localMatch = BattleshipEngine.confirmFleet(match.copy(fleets = nextFleets), setupIdx)
                                }
                            }
                            .padding(vertical = 15.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            if (busyDeploy) "LOCKING…" else if (complete) "DEPLOY FLEET ↗" else "PLACE ${match.mode.fleet.size - draftFleet.ships.size} MORE SHIP(S)",
                            style = sans(900, 14.sp, if (complete) Black else Mute, tracking = 0.7.sp),
                        )
                    }
                }
            }

            // ───────── ACTIVE BATTLE / GAME OVER ─────────
            else -> {
                val viewerIdx = when {
                    isOnline -> mySeat
                    match.vsBot -> 0
                    else -> match.turnIdx
                }
                val enemyIdx = match.opponentOf(viewerIdx)
                val myTurnToFire = !isSpectator &&
                    match.phase == BattleshipEngine.Phase.PLAYING &&
                    match.winnerIdx == null &&
                    match.turnIdx == viewerIdx &&
                    !(match.vsBot && viewerIdx == 1)
                val winner = match.winnerIdx
                val accent = when {
                    winner != null -> WarnYellow
                    botThinking -> Orange
                    myTurnToFire -> RadarCyan
                    else -> Mute
                }

                Column(
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Header row
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .background(Panel)
                                .border(1.dp, Paper.copy(alpha = 0.2f))
                                .press("bs_exit") {
                                    activeRoomId = null
                                    view = BsView.LOBBY
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        ) {
                            BasicText("BACK", style = geo(700, 9.sp, Paper, tracking = 1.sp))
                        }
                        BasicText(
                            when {
                                winner != null -> "${match.players[winner]} WINS!"
                                botThinking -> "BOT LOCKING TARGET…"
                                else -> match.lastNote
                            },
                            style = geo(700, 9.sp, accent, tracking = 0.6.sp),
                            maxLines = 1,
                        )
                        if (activeRoom != null && !isSpectator) {
                            Box(
                                Modifier
                                    .background(Orange)
                                    .press("bs_close") {
                                        GamesCloud.updateDocument(
                                            COL_BATTLESHIP,
                                            activeRoom.id,
                                            mapOf("status" to "closed", "at" to System.currentTimeMillis()),
                                        )
                                        activeRoomId = null
                                        view = BsView.LOBBY
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                            ) {
                                BasicText("CLOSE", style = geo(700, 9.sp, Black, tracking = 0.8.sp))
                            }
                        } else {
                            Spacer(Modifier.width(42.dp))
                        }
                    }

                    // Dual Fleet Status Strip
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FleetStatusCard(
                            label = "YOU · ${match.players[viewerIdx]}",
                            fleet = match.fleets[viewerIdx],
                            incomingShots = match.shotsBy[enemyIdx],
                            boardSize = match.mode.size,
                            active = showOwnBoardInBattle,
                            accent = RadarCyan,
                            modifier = Modifier.weight(1f),
                        )
                        FleetStatusCard(
                            label = "TARGET · ${match.players[enemyIdx]}",
                            fleet = match.fleets[enemyIdx],
                            incomingShots = match.shotsBy[viewerIdx],
                            boardSize = match.mode.size,
                            active = myTurnToFire,
                            accent = Orange,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    // View Toggle Strip (RADAR vs MY FLEET)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            Modifier
                                .weight(1f)
                                .background(if (!showOwnBoardInBattle) RadarCyan else Panel)
                                .border(1.dp, if (!showOwnBoardInBattle) RadarCyan else Paper.copy(alpha = 0.16f))
                                .press("bs_tab_radar") { showOwnBoardInBattle = false }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                "ATTACK RADAR",
                                style = geo(700, 9.sp, if (!showOwnBoardInBattle) Black else Paper, tracking = 0.9.sp),
                            )
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .background(if (showOwnBoardInBattle) Paper else Panel)
                                .border(1.dp, if (showOwnBoardInBattle) Paper else Paper.copy(alpha = 0.16f))
                                .press("bs_tab_own") { showOwnBoardInBattle = true }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                "MY FLEET",
                                style = geo(700, 9.sp, if (showOwnBoardInBattle) Black else Paper, tracking = 0.9.sp),
                            )
                        }
                    }

                    // Primary Interactive Grid
                    LabeledGridBox(
                        boardSize = match.mode.size,
                        borderColor = if (winner != null) WarnYellow else if (showOwnBoardInBattle) Paper.copy(alpha = 0.6f) else RadarCyan,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f),
                    ) {
                        Canvas(
                            Modifier
                                .fillMaxSize()
                                .pointerInput(
                                    activeRoom?.id,
                                    showOwnBoardInBattle,
                                    myTurnToFire,
                                    match.mode,
                                    match.phase,
                                    match.moveCount,
                                    match.turnIdx,
                                    match.winnerIdx,
                                    viewerIdx,
                                ) {
                                    detectTapGestures { offset ->
                                        if (showOwnBoardInBattle || !myTurnToFire) return@detectTapGestures
                                        val sz = match.mode.size
                                        val cw = size.width / sz.toFloat()
                                        val ch = size.height / sz.toFloat()
                                        val cx = (offset.x / cw).toInt().coerceIn(0, sz - 1)
                                        val cy = (offset.y / ch).toInt().coerceIn(0, sz - 1)
                                        executeShot(viewerIdx, cx, cy)
                                    }
                                },
                        ) {
                            if (showOwnBoardInBattle) {
                                drawOwnFleetBoard(
                                    match = match,
                                    ownerIdx = viewerIdx,
                                    incomingShots = match.shotsBy[enemyIdx],
                                    clock = clock,
                                )
                            } else {
                                drawAttackRadar(
                                    match = match,
                                    shooterIdx = viewerIdx,
                                    clock = clock,
                                    explosions = explosions,
                                    revealRemainingShips = winner != null && revealEnemyOnDone,
                                )
                            }
                        }
                    }

                    // Telemetry + Mini Opposite Board Strip
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(Panel)
                            .border(1.dp, Paper.copy(alpha = 0.14f))
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Tappable mini preview of the OTHER board
                        Box(
                            Modifier
                                .size(74.dp)
                                .background(RadarSurface)
                                .border(1.dp, if (showOwnBoardInBattle) RadarCyan else Paper.copy(alpha = 0.4f))
                                .press("bs_swap_mini") { showOwnBoardInBattle = !showOwnBoardInBattle },
                        ) {
                            Canvas(Modifier.fillMaxSize()) {
                                if (showOwnBoardInBattle) {
                                    drawAttackRadar(match, viewerIdx, clock, emptyList(), false, mini = true)
                                } else {
                                    drawOwnFleetBoard(match, viewerIdx, match.shotsBy[enemyIdx], clock, mini = true)
                                }
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val acc = match.accuracyPercent(viewerIdx)
                            val fired = match.shotsBy[viewerIdx].size
                            val hits = match.hitTotal(viewerIdx)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                BasicText("SHOTS: $fired", style = geo(700, 9.sp, Paper))
                                BasicText("HITS: $hits", style = geo(700, 9.sp, Orange))
                                BasicText("ACC: $acc%", style = geo(700, 9.sp, RadarCyan))
                            }
                            if (match.streak >= 2 && winner == null) {
                                BasicText(
                                    "HOT STREAK ×${match.streak}",
                                    style = sans(900, 11.sp, WarnYellow, tracking = 0.8.sp),
                                )
                            } else {
                                BasicText(
                                    if (winner != null) {
                                        "TAP REVEAL BELOW TO INSPECT FLEET"
                                    } else if (myTurnToFire) {
                                        "TAP RADAR CELL TO FIRE SALVO"
                                    } else if (botThinking) {
                                        "ENEMY SONAR SCANNING…"
                                    } else {
                                        "WAITING FOR ${match.currentPlayer}"
                                    },
                                    style = geo(700, 9.sp, Mute, tracking = 0.6.sp),
                                )
                            }
                            BasicText(
                                if (showOwnBoardInBattle) "TAP MINI → ATTACK RADAR" else "TAP MINI → YOUR FLEET",
                                style = geo(700, 8.sp, RadarCyan.copy(alpha = 0.85f)),
                            )
                        }
                    }

                    // Victory / Game Over actions
                    if (winner != null) {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (!showOwnBoardInBattle) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .background(Panel)
                                        .border(1.dp, WarnYellow.copy(alpha = 0.7f))
                                        .press("bs_reveal_ships") { revealEnemyOnDone = !revealEnemyOnDone }
                                        .padding(vertical = 9.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText(
                                        if (revealEnemyOnDone) "HIDE UN-HIT SHIPS" else "REVEAL ALL ENEMY SHIPS",
                                        style = geo(700, 10.sp, WarnYellow, tracking = 0.8.sp),
                                    )
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .background(RadarCyan)
                                        .press("bs_rematch") {
                                            revealEnemyOnDone = false
                                            showOwnBoardInBattle = false
                                            val next = BattleshipEngine.newMatch(
                                                match.mode,
                                                match.players,
                                                vsBot = match.vsBot,
                                                online = isOnline,
                                            )
                                            if (activeRoom != null) {
                                                val id = "bs_${System.currentTimeMillis()}"
                                                GamesCloud.setDocument(COL_BATTLESHIP, id, BattleshipEngine.toDoc(who, next)) { err ->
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
                                        .press("bs_lobby") {
                                            activeRoomId = null
                                            view = BsView.LOBBY
                                        }
                                        .padding(vertical = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText("LOBBY", style = sans(900, 13.sp, Black, tracking = 0.5.sp))
                                }
                            }
                        }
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

@Composable
private fun PrivacyCurtain(
    playerName: String,
    actionLabel: String,
    lastShotSummary: String?,
    clock: Float,
    onReveal: () -> Unit,
    onBackToLobby: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Black)
            .statusBarsPadding()
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Top hazard bar
        Box(Modifier.fillMaxWidth().height(10.dp).background(Orange))

        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Canvas(Modifier.size(130.dp)) {
                val c = Offset(size.width / 2f, size.height / 2f)
                val maxR = size.minDimension * 0.48f
                for (i in 0..2) {
                    val p = (clock * 0.55f + i * 0.33f) % 1f
                    drawCircle(Orange.copy(alpha = (1f - p) * 0.7f), maxR * p, c, style = Stroke(3f))
                }
                drawCircle(RadarCyan.copy(alpha = 0.4f), maxR, c, style = Stroke(2f))
                drawLine(Paper.copy(alpha = 0.35f), Offset(c.x - 16f, c.y), Offset(c.x + 16f, c.y), 2.5f)
                drawLine(Paper.copy(alpha = 0.35f), Offset(c.x, c.y - 16f), Offset(c.x, c.y + 16f), 2.5f)
            }
            BasicText("PRIVACY CURTAIN", style = geo(700, 10.sp, Orange, tracking = 2.sp))
            if (lastShotSummary != null) {
                Box(
                    Modifier
                        .background(Panel)
                        .border(1.dp, Paper.copy(alpha = 0.2f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    BasicText(lastShotSummary, style = geo(700, 10.sp, Paper.copy(alpha = 0.85f), tracking = 0.8.sp))
                }
            }
            BasicText("HAND TO $playerName", style = sans(900, 38.sp, Paper, tracking = (-1.4).sp))
            BasicText(
                "NO PEEKING — BOTH FLEETS ARE HIDDEN",
                style = geo(700, 10.sp, Mute, tracking = 1.sp),
            )
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(RadarCyan)
                    .press("bs_curtain_reveal", onReveal)
                    .padding(vertical = 18.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText("$actionLabel ↗", style = sans(900, 14.sp, Black, tracking = 0.7.sp))
            }
            Box(
                Modifier
                    .background(Panel)
                    .border(1.dp, Paper.copy(alpha = 0.2f))
                    .press("bs_curtain_exit", onBackToLobby)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            ) {
                BasicText("EXIT TO LOBBY", style = geo(700, 9.sp, Mute, tracking = 1.sp))
            }
        }

        // Bottom hazard bar
        Box(Modifier.fillMaxWidth().height(10.dp).background(RadarCyan))
    }
}

@Composable
private fun FleetStatusCard(
    label: String,
    fleet: BattleshipEngine.Fleet,
    incomingShots: Set<Int>,
    boardSize: Int,
    active: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val alive = fleet.unsunkShips(incomingShots, boardSize).size
    Column(
        modifier
            .background(Panel)
            .border(1.dp, if (active) accent else Paper.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            BasicText(label, style = geo(700, 8.sp, if (active) accent else Paper, tracking = 0.6.sp), maxLines = 1)
            BasicText("$alive/${fleet.ships.size}", style = geo(700, 8.sp, if (alive == 0) Orange else Mint))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            fleet.ships.forEach { s ->
                val sunk = s.isSunk(incomingShots, boardSize)
                Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    repeat(s.length) {
                        Box(
                            Modifier
                                .size(width = 5.dp, height = 6.dp)
                                .background(if (sunk) Orange.copy(alpha = 0.35f) else accent),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LabeledGridBox(
    boardSize: Int,
    borderColor: Color = RadarCyan,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(modifier) {
        // Top column labels A..J
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, bottom = 2.dp)) {
            for (x in 0 until boardSize) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    BasicText(('A' + x).toString(), style = geo(700, 8.sp, RadarCyan.copy(alpha = 0.72f)))
                }
            }
        }
        Row(Modifier.fillMaxWidth().weight(1f)) {
            // Left row labels 1..10
            Column(Modifier.width(18.dp).fillMaxHeight()) {
                for (y in 0 until boardSize) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        BasicText((y + 1).toString(), style = geo(700, 8.sp, RadarCyan.copy(alpha = 0.72f)))
                    }
                }
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(RadarSurface)
                    .border(2.dp, borderColor),
            ) {
                content()
            }
        }
    }
}

// ───────────────────────── CANVAS RENDERERS ─────────────────────────

private fun DrawScope.drawRadarSweepAndGrid(boardSize: Int, clock: Float, mini: Boolean = false) {
    val cw = size.width / boardSize
    val ch = size.height / boardSize
    val center = Offset(size.width / 2f, size.height / 2f)

    // Subtle sonar range rings
    if (!mini) {
        val maxR = min(size.width, size.height) * 0.48f
        for (f in listOf(0.35f, 0.70f, 1.0f)) {
            drawCircle(RadarCyan.copy(alpha = 0.08f), maxR * f, center, style = Stroke(1.5f))
        }
    }

    // Animated rotating radar sweep beam
    val sweepAngle = (clock * 54f) % 360f
    rotate(degrees = sweepAngle, pivot = center) {
        val radius = size.maxDimension * 0.75f
        val brush = Brush.sweepGradient(
            0.0f to Color.Transparent,
            0.78f to Color.Transparent,
            0.94f to RadarCyan.copy(alpha = if (mini) 0.10f else 0.14f),
            1.0f to RadarCyan.copy(alpha = if (mini) 0.28f else 0.36f),
            center = center,
        )
        drawCircle(brush = brush, radius = radius, center = center)
        if (!mini) {
            drawLine(
                color = RadarCyan.copy(alpha = 0.55f),
                start = center,
                end = Offset(center.x + radius, center.y),
                strokeWidth = 2f,
            )
        }
    }

    // Crisp Swiss naval grid lines
    val lineStroke = if (mini) 0.8f else 1.4f
    for (i in 1 until boardSize) {
        drawLine(RadarGrid, Offset(i * cw, 0f), Offset(i * cw, size.height), lineStroke)
        drawLine(RadarGrid, Offset(0f, i * ch), Offset(size.width, i * ch), lineStroke)
    }
}

private fun DrawScope.drawShipSilhouette(
    ship: BattleshipEngine.PlacedShip,
    boardSize: Int,
    sunk: Boolean,
    ghostReveal: Boolean = false,
) {
    val cw = size.width / boardSize
    val ch = size.height / boardSize
    val pad = min(cw, ch) * 0.12f
    val left = ship.x * cw + pad
    val top = ship.y * ch + pad
    val w = (if (ship.horizontal) ship.length * cw else cw) - pad * 2f
    val h = (if (ship.horizontal) ch else ship.length * ch) - pad * 2f

    val fill = when {
        sunk -> SunkDark.copy(alpha = 0.90f)
        ghostReveal -> WarnYellow.copy(alpha = 0.16f)
        else -> HullSteel.copy(alpha = 0.95f)
    }
    val edge = when {
        sunk -> Orange
        ghostReveal -> WarnYellow.copy(alpha = 0.78f)
        else -> RadarCyan.copy(alpha = 0.85f)
    }

    // Tapered warship hull polygon
    val path = Path().apply {
        val bow = min(w, h) * 0.32f
        if (ship.horizontal) {
            moveTo(left, top)
            lineTo(left + w - bow, top)
            lineTo(left + w, top + h * 0.5f)
            lineTo(left + w - bow, top + h)
            lineTo(left, top + h)
            close()
        } else {
            moveTo(left, top + h)
            lineTo(left, top + bow)
            lineTo(left + w * 0.5f, top)
            lineTo(left + w, top + bow)
            lineTo(left + w, top + h)
            close()
        }
    }
    drawPath(path, fill)
    drawPath(path, edge, style = Stroke(width = if (sunk) 2.5f else 2f))

    // Deck superstructure / spine line
    if (!ghostReveal) {
        if (ship.horizontal) {
            drawLine(
                if (sunk) Orange.copy(alpha = 0.55f) else HullLight,
                Offset(left + pad * 0.8f, top + h * 0.5f),
                Offset(left + w - pad * 1.8f, top + h * 0.5f),
                strokeWidth = 2f,
            )
            // Segment ticks / turrets
            for (k in 0 until ship.length) {
                val tx = ship.x * cw + (k + 0.5f) * cw
                drawCircle(
                    if (sunk) Orange.copy(alpha = 0.5f) else Paper.copy(alpha = 0.35f),
                    radius = min(cw, ch) * 0.08f,
                    center = Offset(tx, top + h * 0.5f),
                )
            }
        } else {
            drawLine(
                if (sunk) Orange.copy(alpha = 0.55f) else HullLight,
                Offset(left + w * 0.5f, top + pad * 1.8f),
                Offset(left + w * 0.5f, top + h - pad * 0.8f),
                strokeWidth = 2f,
            )
            for (k in 0 until ship.length) {
                val ty = ship.y * ch + (k + 0.5f) * ch
                drawCircle(
                    if (sunk) Orange.copy(alpha = 0.5f) else Paper.copy(alpha = 0.35f),
                    radius = min(cw, ch) * 0.08f,
                    center = Offset(left + w * 0.5f, ty),
                )
            }
        }
    }

    // Diagonal hatch X overlay on sunk ship silhouette
    if (sunk) {
        drawLine(Orange.copy(alpha = 0.75f), Offset(left, top), Offset(left + w, top + h), 2.2f)
        drawLine(Orange.copy(alpha = 0.75f), Offset(left + w, top), Offset(left, top + h), 2.2f)
    }
}

private fun DrawScope.drawSetupBoard(
    mode: BattleshipEngine.Mode,
    fleet: BattleshipEngine.Fleet,
    clock: Float,
) {
    drawRadarSweepAndGrid(mode.size, clock, mini = false)
    for (ship in fleet.ships) {
        drawShipSilhouette(ship, mode.size, sunk = false)
    }
}

private fun DrawScope.drawOwnFleetBoard(
    match: BattleshipEngine.Match,
    ownerIdx: Int,
    incomingShots: Set<Int>,
    clock: Float,
    mini: Boolean = false,
) {
    val sz = match.mode.size
    val cw = size.width / sz
    val ch = size.height / sz
    val fleet = match.fleets[ownerIdx]
    drawRadarSweepAndGrid(sz, clock, mini = mini)

    for (ship in fleet.ships) {
        drawShipSilhouette(ship, sz, sunk = ship.isSunk(incomingShots, sz))
    }

    for (idx in incomingShots) {
        val (x, y) = match.coordOf(idx)
        val cx = (x + 0.5f) * cw
        val cy = (y + 0.5f) * ch
        val r = min(cw, ch) * 0.24f
        if (fleet.shipAt(x, y) != null) {
            drawCircle(Orange, r * 1.1f, Offset(cx, cy))
            if (!mini) {
                drawLine(Black, Offset(cx - r * 0.55f, cy - r * 0.55f), Offset(cx + r * 0.55f, cy + r * 0.55f), 2.2f)
                drawLine(Black, Offset(cx + r * 0.55f, cy - r * 0.55f), Offset(cx - r * 0.55f, cy + r * 0.55f), 2.2f)
            }
        } else {
            drawCircle(Paper.copy(alpha = 0.45f), r * 0.65f, Offset(cx, cy), style = Stroke(if (mini) 1f else 1.8f))
        }
    }
}

private fun DrawScope.drawAttackRadar(
    match: BattleshipEngine.Match,
    shooterIdx: Int,
    clock: Float,
    explosions: List<BsExplosion>,
    revealRemainingShips: Boolean,
    mini: Boolean = false,
) {
    val sz = match.mode.size
    val cw = size.width / sz
    val ch = size.height / sz
    val shots = match.shotsBy[shooterIdx]
    val enemyFleet = match.fleets[match.opponentOf(shooterIdx)]

    drawRadarSweepAndGrid(sz, clock, mini = mini)

    // Reveal sunk ship silhouettes (and optionally remaining ships after match ends)
    for (ship in enemyFleet.ships) {
        val sunk = ship.isSunk(shots, sz)
        if (sunk) {
            drawShipSilhouette(ship, sz, sunk = true)
        } else if (revealRemainingShips) {
            drawShipSilhouette(ship, sz, sunk = false, ghostReveal = true)
        }
    }

    // Draw fired shots (misses & hits)
    for (idx in shots) {
        val (x, y) = match.coordOf(idx)
        val cx = (x + 0.5f) * cw
        val cy = (y + 0.5f) * ch
        val r = min(cw, ch) * 0.25f
        val ship = enemyFleet.shipAt(x, y)
        if (ship == null) {
            // Miss: subtle white sonar ripple
            drawCircle(Paper.copy(alpha = 0.22f), r * 0.55f, Offset(cx, cy))
            drawCircle(Paper.copy(alpha = 0.6f), r * 0.9f, Offset(cx, cy), style = Stroke(if (mini) 1f else 1.8f))
        } else {
            // Hit: pulsing fiery marker
            val pulse = 1f + sin(clock * 7f + idx) * 0.08f
            val hitCol = if (ship.isSunk(shots, sz)) Orange else Color(0xFFFF4D00)
            drawCircle(hitCol.copy(alpha = 0.30f), r * 1.45f * pulse, Offset(cx, cy))
            drawCircle(hitCol, r * 0.95f * pulse, Offset(cx, cy))
            if (!mini) {
                drawLine(WarnYellow, Offset(cx - r * 0.55f, cy - r * 0.55f), Offset(cx + r * 0.55f, cy + r * 0.55f), 2.4f)
                drawLine(WarnYellow, Offset(cx + r * 0.55f, cy - r * 0.55f), Offset(cx - r * 0.55f, cy + r * 0.55f), 2.4f)
            }
        }
    }

    // Highlight last shot with crisp corner reticle brackets
    val ls = match.lastShot
    if (!mini && ls != null && ls.shooterIdx == shooterIdx) {
        val x0 = ls.x * cw + 2f
        val y0 = ls.y * ch + 2f
        val x1 = (ls.x + 1) * cw - 2f
        val y1 = (ls.y + 1) * ch - 2f
        val seg = min(cw, ch) * 0.26f
        val rc = if (ls.outcome == BattleshipEngine.ShotOutcome.MISS) Paper else WarnYellow
        // TL
        drawLine(rc, Offset(x0, y0), Offset(x0 + seg, y0), 2.5f)
        drawLine(rc, Offset(x0, y0), Offset(x0, y0 + seg), 2.5f)
        // TR
        drawLine(rc, Offset(x1, y0), Offset(x1 - seg, y0), 2.5f)
        drawLine(rc, Offset(x1, y0), Offset(x1, y0 + seg), 2.5f)
        // BL
        drawLine(rc, Offset(x0, y1), Offset(x0 + seg, y1), 2.5f)
        drawLine(rc, Offset(x0, y1), Offset(x0, y1 - seg), 2.5f)
        // BR
        drawLine(rc, Offset(x1, y1), Offset(x1 - seg, y1), 2.5f)
        drawLine(rc, Offset(x1, y1), Offset(x1, y1 - seg), 2.5f)
    }

    // Animated hit/sunk explosion shockwaves & radial sparks
    if (!mini && explosions.isNotEmpty()) {
        for (ex in explosions) {
            val age = (clock - ex.startedAt).coerceIn(0f, 0.9f) / 0.9f
            val alpha = (1f - age).coerceIn(0f, 1f)
            val cx = (ex.x + 0.5f) * cw
            val cy = (ex.y + 0.5f) * ch
            val maxR = min(cw, ch) * (if (ex.isSunk) 2.5f else 1.55f)
            drawCircle(
                color = WarnYellow.copy(alpha = alpha * 0.85f),
                radius = maxR * age,
                center = Offset(cx, cy),
                style = Stroke(width = (1f - age) * 6f + 1f),
            )
            drawCircle(
                color = Orange.copy(alpha = alpha * 0.6f),
                radius = maxR * age * 0.68f,
                center = Offset(cx, cy),
                style = Stroke(width = (1f - age) * 4f + 1f),
            )
            val sparks = if (ex.isSunk) 10 else 6
            for (k in 0 until sparks) {
                val a = k * (2f * PI.toFloat() / sparks) + 0.25f
                val d = maxR * (0.25f + age * 0.85f)
                val sx = cx + cos(a) * d
                val sy = cy + sin(a) * d
                drawRect(
                    color = if (k % 2 == 0) WarnYellow.copy(alpha = alpha) else Orange.copy(alpha = alpha),
                    topLeft = Offset(sx - 3f, sy - 3f),
                    size = Size(6f, 6f),
                )
            }
        }
    }
}
