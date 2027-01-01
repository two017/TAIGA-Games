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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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

// Board game-art colours (strictly scoped to pits, stores, and seeds).
private val MANCALA_P0 = Color(0xFFFFB703)
private val MANCALA_P1 = Color(0xFF28E09B)
private val MANCALA_BOARD = Color(0xFF151517)
private val MANCALA_PIT_RECESS = Color(0xFF0A0A0B)
private val MANCALA_RAIL = Color(0xFF2C2C30)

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
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val opponentOptions = remember(who) {
        val pool = EXTENDED_PLAYERS.filter { it != who }
        if (pool.isNotEmpty()) pool + "BOT" else listOf("ARYK", "BOT")
    }

    var view by remember { mutableStateOf(MancalaView.LOBBY) }
    var opponent by remember(who) { mutableStateOf(opponentOptions.firstOrNull() ?: "ARYK") }
    var showRules by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var rooms by remember { mutableStateOf<List<MancalaRoom>>(emptyList()) }
    var activeRoomId by remember { mutableStateOf<String?>(null) }
    var localMatch by remember { mutableStateOf(MancalaEngine.newMatch(listOf(who, opponent))) }
    var busyCreate by remember { mutableStateOf(false) }
    var onlineError by remember { mutableStateOf<String?>(null) }

    BackHandler {
        when {
            view == MancalaView.PLAY -> {
                menuOpen = false
                activeRoomId = null
                view = MancalaView.LOBBY
            }
            showRules -> showRules = false
            else -> onBack()
        }
    }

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

    LaunchedEffect(LiveNav.mancalaRoomId) {
        val target = LiveNav.mancalaRoomId ?: return@LaunchedEffect
        LiveNav.mancalaRoomId = null
        activeRoomId = target
        view = MancalaView.PLAY
    }
    LaunchedEffect(activeRoomId) { Live.setRoom(activeRoomId ?: "") }
    DisposableEffect(Unit) { onDispose { Live.setRoom("") } }

    val activeRoom = rooms.firstOrNull { it.id == activeRoomId }

    // ───────────────────────── LOBBY VIEW ─────────────────────────
    if (view == MancalaView.LOBBY) {
        if (showRules) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(Brand.White)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 10.dp),
            ) {
                BasicText("Rules", style = brandType(900, 36.sp, Brand.Black), maxLines = 1)
                BasicText(
                    "2×6 Kalah · 48 seeds",
                    Modifier.padding(top = 4.dp),
                    style = brandType(700, 14.sp, Brand.Black),
                )
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(top = 20.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    BasicText(
                        "Tap any pit on your column to sow seeds counter-clockwise, skipping your opponent's store.",
                        style = brandType(500, 14.sp, Brand.Black),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        BasicText("Extra turn", style = brandType(900, 14.sp, Brand.Black))
                        BasicText(
                            "Last seed lands in your own store.",
                            style = brandType(500, 14.sp, Brand.Black),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        BasicText("Capture", style = brandType(900, 14.sp, Brand.Black))
                        BasicText(
                            "Last seed lands in an empty pit on your side while the opposite pit has seeds. Claim both.",
                            style = brandType(500, 14.sp, Brand.Black),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        BasicText("End sweep", style = brandType(900, 14.sp, Brand.Black))
                        BasicText(
                            "First side to empty ends the match. Remaining seeds sweep to their owner's store. Most of 48 wins.",
                            style = brandType(500, 14.sp, Brand.Black),
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(68.dp)
                            .press("mc_rules_back") { showRules = false }
                            .semantics { contentDescription = "Back" },
                    ) {
                        ArrowGlyph(68.dp, Brand.Black, forward = false)
                    }
                }
                FitText("MANCALA", Brand.Black, Modifier.fillMaxWidth().padding(top = 8.dp), maxSize = 64.sp)
            }
            return
        }

        val vsBot = opponent == "BOT"
        SetupPoster(
            who = who,
            word = "MANCALA",
            players = opponentOptions.map { p -> Choice(p, p == opponent) { opponent = p } },
            modes = listOf(Choice("classic", true) {}),
            settings = emptyList(),
            onBack = onBack,
            offline = {
                activeRoomId = null
                menuOpen = false
                localMatch = MancalaEngine.newMatch(listOf(who, opponent), vsBot = vsBot)
                view = MancalaView.PLAY
            },
            online = if (vsBot) null else ({
                if (!onlineReady) {
                    onRequestAuth()
                } else if (!busyCreate) {
                    busyCreate = true
                    val m = MancalaEngine.newMatch(listOf(who, opponent), vsBot = false)
                    val id = "mc_${System.currentTimeMillis()}"
                    GamesCloud.setDocument(MANCALA_COL, id, mancalaToDoc(who, m)) { err ->
                        busyCreate = false
                        if (err == null) {
                            onlineError = null
                            Live.notifyMatchStart(listOf(who, opponent), who, "Mancala", id)
                            activeRoomId = id
                            menuOpen = false
                            view = MancalaView.PLAY
                        } else {
                            onlineError = err
                        }
                    }
                }
            }),
            note = onlineError?.takeIf { it.isNotBlank() } ?: if (busyCreate) "Opening…" else "",
            rooms = rooms.map { r ->
                val state = if (r.match.gameOver) "finished" else "${r.match.currentPlayer}'s turn"
                SetupRoom(
                    "${r.match.players.joinToString(" v ")} · ${r.match.storeOf(0)}-${r.match.storeOf(1)} · $state",
                    if (who in r.match.players) "JOIN" else "WATCH",
                ) {
                    activeRoomId = r.id
                    menuOpen = false
                    view = MancalaView.PLAY
                }
            },
            look = WhiteLook,
            action = "Rules" to { showRules = true },
        )
        return
    }

    // ───────────────────────── Active Gameplay ─────────────────────────
    val match = activeRoom?.match ?: localMatch
    val isOnline = activeRoom != null
    val myTurn = !isOnline || match.currentPlayer == who

    var animPits by remember { mutableStateOf<List<Int>?>(null) }
    var activeSowIdx by remember { mutableIntStateOf(-1) }
    var captureFlashRow by remember { mutableIntStateOf(-1) } // 0..5 horizontal pair
    var captureFlashColor by remember { mutableStateOf(Brand.Orange) }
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

    fun leaveToLobby() {
        clearTransientFx()
        activeRoomId = null
        menuOpen = false
        view = MancalaView.LOBBY
    }

    fun playPit(pitIdx: Int, isBotMove: Boolean = false) {
        if (animating || match.gameOver) return
        if (activeRoomId != null && activeRoom == null) return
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
                    captureFlashColor = if (res.capturedCount >= 5) Brand.Orange else mancalaColor(res.actorIdx)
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
    val banner = captureBanner
    val statusText = when {
        banner != null -> banner
        match.isDraw -> "Draw · ${match.storeOf(0)}-${match.storeOf(1)}"
        match.winnerIdx != null -> "${match.players[match.winnerIdx]} wins · ${maxOf(match.storeOf(0), match.storeOf(1))}-${minOf(match.storeOf(0), match.storeOf(1))}"
        animating -> "Sowing"
        activeRoom == null && match.vsBot && match.turnIdx == 1 -> "Bot thinking"
        isOnline && !myTurn -> "Waiting for ${match.currentPlayer}"
        else -> match.lastNote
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
                .padding(horizontal = 24.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Players & scores straight on the ground — active player turns orange. No title, no nav arrows.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(1, 0).forEach { pIdx ->
                    val name = match.players.getOrElse(pIdx) { "P${pIdx + 1}" }
                    val lit = (match.turnIdx == pIdx && !match.gameOver) || match.winnerIdx == pIdx
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(mancalaColor(pIdx)))
                        BasicText(
                            name,
                            style = brandType(900, 26.sp, if (lit) Brand.Orange else Brand.White),
                            maxLines = 1,
                        )
                        BasicText(
                            "${displayPits[MancalaEngine.storeIndex(pIdx)]}",
                            style = brandType(900, 26.sp, Brand.White).copy(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                        )
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    statusText,
                    Modifier.weight(1f).padding(end = 8.dp),
                    style = brandType(700, 14.sp, if (banner != null) Brand.Orange else Brand.White),
                    maxLines = 1,
                )
                BasicText(
                    "${displayPits.sum()}/${MancalaEngine.TOTAL_SEEDS}",
                    style = brandType(700, 13.sp, Brand.White).copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                )
            }

            // Vertical 2×6 Mancala Board — clean & rounded game art.
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(MANCALA_BOARD)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // TOP STORE — P1 (index 13)
                StoreBar(
                    label = "${match.players.getOrElse(1) { "P2" }} store",
                    count = displayPits[MancalaEngine.STORE_1],
                    accent = MANCALA_P1,
                    isHighlighted = activeSowIdx == MancalaEngine.STORE_1 || extraTurnPulse == 1,
                    isActiveOwner = match.turnIdx == 1 && !match.gameOver,
                    seedOffset = 13,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(66.dp),
                )

                // 6 OPPOSITE-PAIRED ROWS: row 0 -> (12 | 0) ... row 5 -> (7 | 5)
                Column(
                    Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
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
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (isCapRow) captureFlashColor.copy(alpha = 0.22f) else Color.Transparent),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PitCell(
                                roomId = activeRoomId,
                                activeRoomDocId = activeRoom?.id,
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

                            // Center bridge / opposite-capture link beam
                            Box(
                                Modifier
                                    .width(if (isCapRow) 6.dp else 2.dp)
                                    .fillMaxHeight(if (isCapRow) 1f else 0.72f)
                                    .clip(CircleShape)
                                    .background(if (isCapRow) captureFlashColor else MANCALA_RAIL),
                            )

                            PitCell(
                                roomId = activeRoomId,
                                activeRoomDocId = activeRoom?.id,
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
                    }
                }

                // BOTTOM STORE — P0 (index 6)
                StoreBar(
                    label = "${match.players.getOrElse(0) { "P1" }} store",
                    count = displayPits[MancalaEngine.STORE_0],
                    accent = MANCALA_P0,
                    isHighlighted = activeSowIdx == MancalaEngine.STORE_0 || extraTurnPulse == 0,
                    isActiveOwner = match.turnIdx == 0 && !match.gameOver,
                    seedOffset = 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(66.dp),
                )
            }

            // Bottom pill controls — Back / Close / Reset live in Menu.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (match.gameOver) {
                    BrandPill("Play again", fill = Brand.Orange, ink = Brand.Black) {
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
                }
                if (menuOpen) {
                    if (activeRoom != null && who in match.players) {
                        BrandPill("Close match", fill = Brand.Charcoal) {
                            GamesCloud.updateDocument(
                                MANCALA_COL,
                                activeRoom.id,
                                mapOf("status" to "closed", "at" to System.currentTimeMillis()),
                            )
                            leaveToLobby()
                        }
                    } else if (activeRoom == null) {
                        BrandPill("Reset", fill = Brand.Charcoal) {
                            clearTransientFx()
                            localMatch = MancalaEngine.newMatch(match.players, match.vsBot)
                            menuOpen = false
                        }
                    }
                    BrandPill("Leave", fill = Brand.Charcoal) { leaveToLobby() }
                }
                BrandPill("Menu", fill = Brand.Charcoal) { menuOpen = !menuOpen }
            }
        }

        // Live reactions & meme soundboard overlay for online rooms
        val roomKey = activeRoomId
        if (roomKey != null) {
            LiveReactionsHost(
                roomKey = roomKey,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 16.dp, bottom = 14.dp),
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
        isActiveOwner -> accent.copy(alpha = 0.16f)
        else -> MANCALA_PIT_RECESS
    }
    val fg = if (isHighlighted) Brand.Black else accent
    Box(modifier.clip(RoundedCornerShape(18.dp)).background(bg)) {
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
                    color = if (isHighlighted) Brand.Black.copy(alpha = 0.25f) else accent.copy(alpha = 0.45f),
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
                style = brandType(700, 13.sp, fg),
                maxLines = 1,
            )
            BasicText(
                count.toString().padStart(2, '0'),
                style = brandType(900, 26.sp, if (isHighlighted) Brand.Black else Brand.White).copy(
                    fontFeatureSettings = "tnum",
                ),
            )
        }
    }
}

@Composable
private fun PitCell(
    roomId: String?,
    activeRoomDocId: String?,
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
        isCapturePair -> Brand.Orange.copy(alpha = 0.24f)
        isLegal -> accent.copy(alpha = 0.10f)
        else -> Color.Transparent
    }
    val pulseAlpha = if (isLegal) 0.48f + 0.34f * sin(clock * 4.5f + pitIdx * 0.5f) else 0.18f
    val latestOnTap by rememberUpdatedState(onTap)

    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .pointerInput(roomId, activeRoomDocId, pitIdx) {
                detectTapGestures { latestOnTap() }
            }
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w * 0.40f
            val cy = h * 0.50f
            val bowlR = min(w * 0.34f, h * 0.42f)

            // Clean rounded pit bowl
            drawCircle(
                color = if (isSowTarget) Brand.Black.copy(alpha = 0.22f) else MANCALA_PIT_RECESS,
                radius = bowlR,
                center = Offset(cx, cy),
            )
            drawCircle(
                color = when {
                    isSowTarget -> Brand.Black.copy(alpha = 0.7f)
                    isCapturePair -> Brand.Orange
                    isLegal -> accent.copy(alpha = pulseAlpha)
                    isLastPlayed -> Brand.White.copy(alpha = 0.34f)
                    else -> Color(0xFF2B2B30)
                },
                radius = bowlR,
                center = Offset(cx, cy),
                style = Stroke(width = if (isSowTarget || isLegal || isCapturePair) 2.5f else 1.5f),
            )

            // Rounded seeds placed in a phyllotaxis spiral
            val drawN = min(count, 16)
            val seedR = (bowlR * when {
                drawN <= 4 -> 0.22f
                drawN <= 8 -> 0.18f
                else -> 0.14f
            }).coerceIn(4f, 10f)
            val goldenAngle = 2.3999632f
            val maxDist = (bowlR - seedR * 1.45f).coerceAtLeast(1f)
            for (i in 0 until drawN) {
                val frac = if (drawN == 1) 0f else sqrt((i + 0.6f) / drawN.toFloat())
                val ang = i * goldenAngle + pitIdx * 0.85f
                val sx = cx + cos(ang) * maxDist * frac
                val sy = cy + sin(ang) * maxDist * frac
                drawCircle(
                    color = when {
                        isSowTarget -> Brand.Black
                        isCapturePair -> Brand.Orange
                        else -> if (i % 3 == 0) Brand.White else accent
                    },
                    radius = seedR,
                    center = Offset(sx, sy),
                )
            }
        }

        Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 4.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.Center,
        ) {
            BasicText(
                "$count",
                style = brandType(
                    900,
                    if (count >= 10) 22.sp else 26.sp,
                    when {
                        isSowTarget -> Brand.Black
                        count == 0 -> Color(0xFF5A5A60)
                        isLegal -> Brand.White
                        else -> Color(0xFFB5B5BC)
                    },
                ).copy(fontFeatureSettings = "tnum"),
            )
            if (isLegal) {
                BasicText(
                    "SOW",
                    style = brandType(700, 10.sp, if (isSowTarget) Brand.Black else accent),
                    maxLines = 1,
                )
            } else if (sideTag.isNotEmpty()) {
                BasicText(
                    sideTag,
                    style = brandType(700, 10.sp, if (isSowTarget) Brand.Black else Color(0xFF767676)),
                    maxLines = 1,
                )
            }
        }
    }
}
