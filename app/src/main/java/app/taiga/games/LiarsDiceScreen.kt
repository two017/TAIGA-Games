package app.taiga.games

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

private const val LIARS_COLLECTION = "liarsdice"

private val DiceGold = Color(0xFFFFD60A)
private val DiceMint = Color(0xFF28E09B)
private val DiceRed = Color(0xFFF03222)
private val DiceCharcoal = Color(0xFF1F1F21)
private val DiceInk = Color(0xFF0B0B0B)

private enum class LiarsView { LOBBY, PLAY }

private data class LiarsRoom(
    val id: String,
    val host: String,
    val status: String,
    val updatedAt: Long,
    val match: LiarsDiceEngine.Match,
)

private fun seatColor(name: String): Color = when {
    name.startsWith("BOT") -> DiceGold
    else -> inkOf(name)
}

private fun liarsToDoc(
    host: String,
    match: LiarsDiceEngine.Match,
    status: String = if (match.phase == LiarsDiceEngine.Phase.FINISHED || match.winnerIdx != null) "done" else "open",
): Map<String, Any> {
    val out = HashMap<String, Any>(LiarsDiceEngine.encodeMatch(match))
    out["host"] = host
    out["status"] = status
    out["at"] = System.currentTimeMillis()
    return out
}

private fun liarsFromDoc(id: String, d: Map<String, Any?>): LiarsRoom? {
    val match = LiarsDiceEngine.decodeMatch(d) ?: return null
    return LiarsRoom(
        id = id,
        host = d["host"]?.toString()?.takeIf { it.isNotBlank() } ?: match.players.first(),
        status = d["status"]?.toString() ?: "open",
        updatedAt = (d["at"] as? Number)?.toLong() ?: 0L,
        match = match,
    )
}

private val LIARS_RULES = listOf(
    "Everyone rolls 5 secret dice under a cup. Only peek at your own!",
    "Take turns raising the bid: higher quantity OR same quantity with a higher face (1–6).",
    "When 1s WILD is ON, every 1 counts as the bid face (unless you bid 1s directly).",
    "Call LIAR! to lift every cup. Fewer matches than bid? Bidder loses a die. Enough matches? Caller loses one!",
    "Call SPOT ON! for an exact match. Nail it and every other player loses a die. Miss and you lose one!",
    "With PALIFICO ON, when a player first drops to 1 die the next round disables wild 1s and locks the opening face.",
)

@Composable
fun LiarsDiceScreen(
    who: String,
    onlineReady: Boolean,
    onRequestAuth: () -> Unit = {},
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val haptic = LocalHapticFeedback.current

    var view by remember { mutableStateOf(LiarsView.LOBBY) }
    var wildOnes by remember { mutableStateOf(true) }
    var palificoEnabled by remember { mutableStateOf(true) }
    var botCount by remember { mutableIntStateOf(2) }
    var selectedSeats by remember {
        mutableStateOf(
            linkedSetOf(who, ORDER.firstOrNull { it != who } ?: "ARYK").toSet(),
        )
    }
    var rulesOpen by remember { mutableStateOf(false) }

    var rooms by remember { mutableStateOf<List<LiarsRoom>>(emptyList()) }
    var activeRoomId by remember { mutableStateOf<String?>(null) }
    var localMatch by remember {
        mutableStateOf(LiarsDiceEngine.newMatch(listOf(who, "BOT1", "BOT2"), wildOnes = true, palificoEnabled = true, botSeats = setOf(1, 2)))
    }
    var busyCreate by remember { mutableStateOf(false) }

    // Online Firestore listener
    DisposableEffect(onlineReady) {
        val stop = if (onlineReady) {
            GamesCloud.listenCollection(LIARS_COLLECTION) { docs ->
                val now = System.currentTimeMillis()
                rooms = docs.mapNotNull { (id, d) -> liarsFromDoc(id, d) }
                    .filter { it.status != "closed" && now - it.updatedAt < 45 * 60_000L }
                    .sortedByDescending { it.updatedAt }
            }
        } else {
            {}
        }
        onDispose { stop() }
    }

    LaunchedEffect(activeRoomId) { Live.setRoom(activeRoomId ?: "") }
    DisposableEffect(Unit) { onDispose { Live.setRoom("") } }

    val activeRoom = rooms.firstOrNull { it.id == activeRoomId }

    // ───────────────────────── LOBBY VIEW ─────────────────────────
    if (view == LiarsView.LOBBY) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF000000))
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
        ) {
            // Swiss brutalist full-bleed header slab
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(DiceGold)
                    .padding(horizontal = 20.dp, vertical = 22.dp),
            ) {
                // Decorative geometric die pips watermark
                Canvas(
                    Modifier
                        .size(116.dp)
                        .align(Alignment.CenterEnd)
                        .padding(top = 12.dp),
                ) {
                    val stroke = 4.dp.toPx()
                    drawRect(
                        color = DiceInk.copy(alpha = 0.14f),
                        topLeft = Offset(0f, 0f),
                        size = size,
                        style = Stroke(width = stroke),
                    )
                    val r = size.minDimension * 0.10f
                    val pts = listOf(0.24f to 0.24f, 0.76f to 0.24f, 0.50f to 0.50f, 0.24f to 0.76f, 0.76f to 0.76f)
                    for ((px, py) in pts) {
                        drawCircle(DiceInk.copy(alpha = 0.16f), r, Offset(size.width * px, size.height * py))
                    }
                }
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText("2–5 PLAYERS · BLUFF", style = geo(700, 10.sp, DiceInk, tracking = 1.1.sp))
                        BasicText(
                            "BACK",
                            Modifier
                                .background(DiceInk)
                                .press("ld_back", onBack)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            style = geo(700, 10.sp, DiceGold, tracking = 1.sp),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    BasicText("LIAR'S", style = sans(900, 56.sp, DiceInk, tracking = (-2.6).sp, line = 48.sp))
                    BasicText("DICE", style = sans(900, 56.sp, DiceInk, tracking = (-2.6).sp, line = 48.sp))
                }
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Rule toggles
                BasicText("HOUSE RULES", style = geo(700, 10.sp, Mute, tracking = 1.2.sp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RuleToggleSlab(
                        title = "WILD 1S",
                        caption = if (wildOnes) "1s count as any face" else "Strict face count",
                        enabled = wildOnes,
                        accent = DiceMint,
                        key = "ld_wild",
                        modifier = Modifier.weight(1f),
                    ) { wildOnes = !wildOnes }
                    RuleToggleSlab(
                        title = "PALIFICO",
                        caption = if (palificoEnabled) "1 die = lock face" else "No special round",
                        enabled = palificoEnabled,
                        accent = Orange,
                        key = "ld_pal",
                        modifier = Modifier.weight(1f),
                    ) { palificoEnabled = !palificoEnabled }
                }

                // Seat selector for Pass & Play / Online
                BasicText("PLAYERS (${selectedSeats.size}/5)", style = geo(700, 10.sp, Mute, tracking = 1.2.sp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    EXTENDED_PLAYERS.forEach { p ->
                        val on = p in selectedSeats
                        val accent = seatColor(p)
                        Box(
                            Modifier
                                .background(if (on) accent else Panel)
                                .border(1.5.dp, if (on) accent else Paper.copy(alpha = 0.2f))
                                .press("ld_seat_$p") {
                                    selectedSeats = if (on) {
                                        if (selectedSeats.size > 2) selectedSeats - p else selectedSeats
                                    } else {
                                        if (selectedSeats.size < 5) selectedSeats + p else selectedSeats
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            BasicText(p, style = sans(900, 13.sp, if (on) DiceInk else Paper))
                        }
                    }
                }

                // Bot count picker for Solo
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText("SOLO OPPONENTS", style = geo(700, 10.sp, Mute, tracking = 1.2.sp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..4).forEach { count ->
                            val on = botCount == count
                            Box(
                                Modifier
                                    .background(if (on) Orange else Panel)
                                    .border(1.dp, if (on) Orange else Paper.copy(alpha = 0.2f))
                                    .press("ld_bots_$count") { botCount = count }
                                    .padding(horizontal = 11.dp, vertical = 6.dp),
                            ) {
                                BasicText("$count BOT${if (count > 1) "S" else ""}", style = geo(700, 9.sp, if (on) DiceInk else Paper))
                            }
                        }
                    }
                }

                // Action buttons
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .background(Paper)
                            .press("ld_passplay") {
                                val ordered = (listOf(who) + selectedSeats.filter { it != who }).distinct().take(5)
                                activeRoomId = null
                                localMatch = LiarsDiceEngine.newMatch(
                                    players = ordered,
                                    wildOnes = wildOnes,
                                    palificoEnabled = palificoEnabled,
                                    botSeats = emptySet(),
                                )
                                view = LiarsView.PLAY
                            }
                            .padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("↙ PASS & PLAY", style = sans(900, 13.sp, DiceInk, tracking = 0.4.sp))
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .background(Orange)
                            .press("ld_solo") {
                                val seatList = listOf(who) + List(botCount) { "BOT${it + 1}" }
                                val bots = (1..botCount).toSet()
                                activeRoomId = null
                                localMatch = LiarsDiceEngine.newMatch(
                                    players = seatList,
                                    wildOnes = wildOnes,
                                    palificoEnabled = palificoEnabled,
                                    botSeats = bots,
                                )
                                view = LiarsView.PLAY
                            }
                            .padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("VS $botCount BOT${if (botCount > 1) "S" else ""}", style = sans(900, 13.sp, DiceInk, tracking = 0.4.sp))
                    }
                }

                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(DiceGold)
                        .press("ld_host") {
                            if (!onlineReady) {
                                onRequestAuth()
                                return@press
                            }
                            if (busyCreate) return@press
                            busyCreate = true
                            val list = (listOf(who) + selectedSeats.filter { it != who }).distinct().take(5)
                            val m = LiarsDiceEngine.newMatch(
                                players = list,
                                wildOnes = wildOnes,
                                palificoEnabled = palificoEnabled,
                            )
                            val id = "ld_${System.currentTimeMillis()}"
                            GamesCloud.setDocument(LIARS_COLLECTION, id, liarsToDoc(who, m)) { err ->
                                busyCreate = false
                                if (err == null) {
                                    activeRoomId = id
                                    view = LiarsView.PLAY
                                }
                            }
                        }
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        if (!onlineReady) "SIGN IN FOR ONLINE ↗" else if (busyCreate) "OPENING TABLE…" else "HOST ONLINE ↗",
                        style = sans(900, 14.sp, DiceInk, tracking = 0.6.sp),
                    )
                }

                // Live online rooms
                if (rooms.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    BasicText("LIVE TABLES (${rooms.size})", style = geo(700, 10.sp, Mute, tracking = 1.2.sp))
                    rooms.forEach { r ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(Panel)
                                .border(1.dp, Paper.copy(alpha = 0.14f))
                                .press("ldj_${r.id}") {
                                    activeRoomId = r.id
                                    view = LiarsView.PLAY
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                BasicText(r.match.players.joinToString(" · "), style = sans(800, 14.sp, Paper), maxLines = 1)
                                val rulesTag = buildString {
                                    append("R${r.match.roundNumber} · ${r.match.totalDice} DICE")
                                    if (r.match.wildOnes) append(" · 1s WILD")
                                    if (r.match.palificoActive) append(" · PALIFICO")
                                }
                                BasicText("$rulesTag · ${r.match.currentPlayer}'S TURN", style = geo(700, 9.sp, DiceGold))
                            }
                            BasicText(
                                if (who in r.match.players) "JOIN ↗" else "WATCH",
                                style = geo(700, 10.sp, Orange),
                            )
                        }
                    }
                }

                // Collapsible rules card
                Column(
                    Modifier
                        .fillMaxWidth()
                        .border(1.5.dp, Paper.copy(alpha = 0.28f))
                        .press("ld_rules_toggle") { rulesOpen = !rulesOpen }
                        .padding(14.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        BasicText("HOW TO BLUFF", style = sans(800, 11.sp, Paper, tracking = 1.4.sp))
                        BasicText(if (rulesOpen) "HIDE" else "SHOW", style = sans(800, 10.sp, DiceGold, tracking = 1.sp))
                    }
                    if (rulesOpen) {
                        LIARS_RULES.forEach { line ->
                            Spacer(Modifier.height(8.dp))
                            BasicText(line, style = sans(500, 12.sp, Paper.copy(alpha = 0.84f), line = 17.sp))
                        }
                    }
                }
            }
        }
        return
    }

    // ───────────────────────── ACTIVE GAMEPLAY ─────────────────────────
    val match = activeRoom?.match ?: localMatch
    val isOnline = activeRoom != null
    val isPassAndPlay = !isOnline && match.botSeats.isEmpty()
    val myIdx = match.players.indexOf(who)
    val myTurn = when {
        isOnline -> match.currentPlayer == who
        match.isBot(match.turnIdx) -> false
        else -> true
    }

    // Peek & privacy shield state
    var peeking by remember { mutableStateOf(false) }
    var privacyReadyKey by remember { mutableStateOf("") }
    val currentTurnKey = "${activeRoomId ?: "local"}_r${match.roundNumber}_t${match.turnIdx}"
    val needPrivacyGate = isPassAndPlay &&
        match.phase == LiarsDiceEngine.Phase.BIDDING &&
        privacyReadyKey != currentTurnKey

    // Bid builder draft state
    val minBid = LiarsDiceEngine.minNextBid(match)
    var draftFace by remember { mutableIntStateOf(minBid?.face ?: 2) }
    var draftQty by remember { mutableIntStateOf(minBid?.qty ?: 1) }

    // Animation & juice state
    var revealStage by remember { mutableIntStateOf(0) } // 0 = hidden, 1 = suspense rattle, 2 = cups lifted
    var cupShake by remember { mutableFloatStateOf(0f) }
    var screenShake by remember { mutableFloatStateOf(0f) }
    var clock by remember { mutableFloatStateOf(0f) }
    var seenActionKey by remember(activeRoomId) { mutableStateOf("") }
    var botThinking by remember { mutableStateOf(false) }

    // Sync bid builder draft whenever the table bid / turn / round updates
    LaunchedEffect(match.currentBid, match.roundNumber, match.turnIdx, match.phase) {
        peeking = false
        val next = LiarsDiceEngine.minNextBid(match)
        if (next != null) {
            draftFace = next.face
            draftQty = next.qty
        }
    }

    // Frame clock for smooth cup rattle & shake decay
    LaunchedEffect(Unit) {
        var prev = 0L
        while (true) {
            withFrameNanos { ns ->
                if (prev == 0L) prev = ns
                val dt = ((ns - prev) / 1e9f).coerceIn(0f, 0.05f)
                prev = ns
                clock += dt
                if (cupShake > 0.1f) cupShake *= 0.88f else cupShake = 0f
                if (screenShake > 0.1f) screenShake *= 0.86f else screenShake = 0f
            }
        }
    }

    // React to phase / action changes for animation + MemeAudio triggers
    val actionKey = "${activeRoomId ?: "local"}_${match.roundNumber}_${match.actionCount}_${match.phase.name}"
    LaunchedEffect(actionKey) {
        val isFirstForRoom = seenActionKey.isEmpty()
        seenActionKey = actionKey
        when (match.phase) {
            LiarsDiceEngine.Phase.BIDDING -> {
                revealStage = 0
                if (match.currentBid == null) {
                    cupShake = 12f
                    if (!isFirstForRoom) PoolAudio.playStrike(0.65f)
                } else if (!isFirstForRoom) {
                    PoolAudio.playBallHit(0.55f)
                }
            }
            LiarsDiceEngine.Phase.REVEAL -> {
                val rev = match.lastReveal
                if (isFirstForRoom) {
                    revealStage = 2
                } else {
                    revealStage = 1
                    cupShake = 18f
                    screenShake = 14f
                    haptic.performHapticFeedback(Hx.hit)
                    MemeAudio.playTrigger("boom")
                    delay(520L)
                    revealStage = 2
                    screenShake = 10f
                    haptic.performHapticFeedback(Hx.land)
                    if (rev?.winnerIdx != null) {
                        MemeAudio.playTrigger("win")
                    } else if (rev != null && rev.losers.isNotEmpty()) {
                        MemeAudio.playTrigger("capture")
                    }
                }
            }
            LiarsDiceEngine.Phase.FINISHED -> {
                revealStage = 2
                if (!isFirstForRoom) {
                    MemeAudio.playTrigger("win")
                }
            }
        }
    }

    fun commitMatch(next: LiarsDiceEngine.Match) {
        val room = activeRoom
        if (room != null) {
            GamesCloud.setDocument(LIARS_COLLECTION, room.id, liarsToDoc(room.host, next))
        } else {
            localMatch = next
        }
    }

    // Bot AI execution loop (Solo mode)
    LaunchedEffect(match.phase, match.turnIdx, match.actionCount, isOnline) {
        if (isOnline || match.phase != LiarsDiceEngine.Phase.BIDDING || !match.isBot(match.turnIdx)) {
            botThinking = false
            return@LaunchedEffect
        }
        botThinking = true
        delay(680L + ((match.actionCount * 97L) % 420L))
        val decision = LiarsDiceEngine.pickBotAction(match)
        botThinking = false
        if (decision != null) {
            val next = LiarsDiceEngine.applyAction(match, decision)
            if (next != null) {
                commitMatch(next)
            }
        }
    }

    val peekLift by animateFloatAsState(
        targetValue = if (peeking) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = Spring.StiffnessMediumLow),
        label = "peek_lift",
    )
    val revealLift by animateFloatAsState(
        targetValue = if (revealStage >= 2) 1f else 0f,
        animationSpec = tween(durationMillis = 420),
        label = "reveal_lift",
    )

    val viewSeatIdx = when {
        isOnline -> myIdx.coerceAtLeast(0)
        isPassAndPlay -> match.turnIdx
        else -> match.players.indices.firstOrNull { !match.isBot(it) } ?: 0
    }
    val viewerName = match.players.getOrElse(viewSeatIdx) { who }
    val viewerHand = match.hands.getOrNull(viewSeatIdx).orEmpty()
    val viewerIsParticipant = !isOnline || myIdx >= 0

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF070708))
            .graphicsLayer {
                translationX = sin(clock * 64f) * screenShake
                translationY = cos(clock * 52f) * screenShake * 0.65f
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
            // ── Top Bar ──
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
                        .press("ld_exit") {
                            activeRoomId = null
                            view = LiarsView.LOBBY
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    style = geo(700, 9.sp, Paper, tracking = 1.sp),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "ROUND ${match.roundNumber}",
                        style = geo(700, 10.sp, Paper, tracking = 0.8.sp),
                    )
                    val modeText = when {
                        match.palificoActive -> "PALIFICO"
                        match.wildOnes -> "1s WILD"
                        else -> "NO WILDS"
                    }
                    val modeColor = when {
                        match.palificoActive -> Orange
                        match.wildOnes -> DiceMint
                        else -> Mute
                    }
                    Box(
                        Modifier
                            .background(modeColor.copy(alpha = 0.16f))
                            .border(1.dp, modeColor)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        BasicText(modeText, style = geo(700, 8.sp, modeColor, tracking = 0.7.sp))
                    }
                }
                if (activeRoom != null && who in match.players) {
                    BasicText(
                        "CLOSE",
                        Modifier
                            .background(Orange)
                            .press("ld_close") {
                                GamesCloud.updateDocument(
                                    LIARS_COLLECTION,
                                    activeRoom.id,
                                    mapOf("status" to "closed", "at" to System.currentTimeMillis()),
                                )
                                activeRoomId = null
                                view = LiarsView.LOBBY
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        style = geo(700, 9.sp, DiceInk, tracking = 0.8.sp),
                    )
                } else {
                    BasicText(
                        "${match.totalDice} DICE",
                        style = geo(700, 9.sp, DiceGold, tracking = 0.8.sp),
                    )
                }
            }

            // ── Player Seat Strip (remaining dice pip blocks) ──
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                match.players.forEachIndexed { idx, p ->
                    val diceLeft = match.diceCount(idx)
                    val eliminated = diceLeft == 0
                    val isNow = match.phase == LiarsDiceEngine.Phase.BIDDING && idx == match.turnIdx
                    val isBidder = match.phase == LiarsDiceEngine.Phase.BIDDING && idx == match.bidderIdx
                    val col = seatColor(p)
                    Column(
                        Modifier
                            .weight(1f)
                            .background(if (isNow) col else Panel)
                            .border(
                                width = if (isNow || isBidder) 1.5.dp else 1.dp,
                                color = when {
                                    isNow -> col
                                    isBidder -> DiceGold
                                    eliminated -> Paper.copy(alpha = 0.08f)
                                    else -> col.copy(alpha = 0.55f)
                                },
                            )
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                p,
                                style = sans(
                                    900,
                                    10.sp,
                                    when {
                                        isNow -> DiceInk
                                        eliminated -> Mute.copy(alpha = 0.5f)
                                        else -> col
                                    },
                                ),
                                maxLines = 1,
                            )
                            if (isBidder) {
                                BasicText("BID", style = geo(700, 7.sp, if (isNow) DiceInk else DiceGold))
                            }
                        }
                        if (eliminated) {
                            BasicText("OUT", style = geo(700, 8.sp, Orange.copy(alpha = 0.7f)))
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                repeat(diceLeft) {
                                    Box(
                                        Modifier
                                            .size(6.dp)
                                            .background(if (isNow) DiceInk else Paper),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ── Main Table Area ──
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Color(0xFF0E0E10))
                    .border(
                        width = 2.dp,
                        color = when {
                            match.phase == LiarsDiceEngine.Phase.REVEAL || match.phase == LiarsDiceEngine.Phase.FINISHED -> DiceRed
                            match.palificoActive -> Orange
                            else -> Paper.copy(alpha = 0.16f)
                        },
                    ),
            ) {
                when (match.phase) {
                    LiarsDiceEngine.Phase.BIDDING -> {
                        if (needPrivacyGate) {
                            // Pass & Play privacy curtain so players don't see each other's cups
                            Column(
                                Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                BasicText("PASS THE PHONE", style = geo(700, 10.sp, Mute, tracking = 1.6.sp))
                                Spacer(Modifier.height(10.dp))
                                BasicText(
                                    match.currentPlayer,
                                    style = sans(900, 52.sp, seatColor(match.currentPlayer), tracking = (-2).sp),
                                )
                                Spacer(Modifier.height(6.dp))
                                val bid = match.currentBid
                                if (bid != null) {
                                    BasicText(
                                        "CURRENT BID: ${bid.qty} × ${bid.face} BY ${match.players.getOrElse(match.bidderIdx) { "?" }}",
                                        style = geo(700, 10.sp, DiceGold, tracking = 0.6.sp),
                                    )
                                } else {
                                    BasicText("YOU OPEN ROUND ${match.roundNumber}", style = geo(700, 10.sp, DiceMint, tracking = 0.6.sp))
                                }
                                Spacer(Modifier.height(26.dp))
                                Box(
                                    Modifier
                                        .fillMaxWidth(0.76f)
                                        .background(DiceGold)
                                        .press("ld_ready_$currentTurnKey") {
                                            haptic.performHapticFeedback(Hx.open)
                                            privacyReadyKey = currentTurnKey
                                        }
                                        .padding(vertical = 16.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText("I'M ${match.currentPlayer} · READY", style = sans(900, 14.sp, DiceInk, tracking = 0.5.sp))
                                }
                            }
                        } else {
                            // Active Bidding Stage: Current Bid Display + Hold-to-Peek Cup
                            Column(
                                Modifier
                                    .fillMaxSize()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.SpaceBetween,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                // Current Bid Readout Slab
                                val bid = match.currentBid
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .background(DiceCharcoal)
                                        .border(1.dp, if (bid != null) DiceGold.copy(alpha = 0.7f) else Paper.copy(alpha = 0.14f))
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    if (bid == null) {
                                        BasicText("OPENING BID", style = geo(700, 10.sp, DiceMint, tracking = 1.4.sp))
                                        Spacer(Modifier.height(4.dp))
                                        BasicText(
                                            "${match.currentPlayer} CALLS FIRST",
                                            style = sans(900, 22.sp, Paper, tracking = (-0.5).sp),
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        BasicText(
                                            if (match.palificoActive) "PALIFICO · NO WILD 1s · OPENING FACE LOCKS ROUND"
                                            else if (match.wildOnes) "1s ARE WILD · COUNTED WITH ANY BID FACE 2–6"
                                            else "STRICT RULES · 1s ARE NOT WILD",
                                            style = geo(700, 8.sp, Mute, tracking = 0.6.sp),
                                            textAlign = TextAlign.Center,
                                        )
                                    } else {
                                        val bidderName = match.players.getOrElse(match.bidderIdx) { "?" }
                                        BasicText(
                                            "CURRENT BID · $bidderName",
                                            style = geo(700, 10.sp, DiceGold, tracking = 1.2.sp),
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            BasicText(
                                                "${bid.qty} ×",
                                                style = sans(900, 46.sp, Paper, tracking = (-2).sp),
                                            )
                                            BrutalistDie(
                                                face = bid.face,
                                                size = 52.dp,
                                                highlight = true,
                                                wildGlow = match.wildOnesActive && bid.face == 1,
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        BasicText(
                                            match.lastNote.uppercase(),
                                            style = geo(700, 9.sp, Mute, tracking = 0.6.sp),
                                            maxLines = 1,
                                        )
                                    }
                                }

                                // Hold-to-Peek Secret Cup Zone
                                Column(
                                    Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (!viewerIsParticipant || viewerHand.isEmpty()) {
                                        BasicText(
                                            if (!viewerIsParticipant) "SPECTATING TABLE" else "YOU'RE ELIMINATED · WATCHING",
                                            style = geo(700, 10.sp, Mute, tracking = 1.2.sp),
                                        )
                                    } else {
                                        val matchCountForBid = bid?.let {
                                            LiarsDiceEngine.countMatchingInHand(viewerHand, it.face, match.wildOnesActive)
                                        } ?: 0
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            BasicText(
                                                "$viewerName'S CUP",
                                                style = geo(700, 10.sp, seatColor(viewerName), tracking = 1.1.sp),
                                            )
                                            if (peeking && bid != null) {
                                                BasicText(
                                                    "· YOU HAVE $matchCountForBid×${bid.face}",
                                                    style = geo(700, 10.sp, DiceMint, tracking = 0.8.sp),
                                                )
                                            }
                                        }

                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(118.dp)
                                                .background(Color(0xFF141416))
                                                .border(
                                                    width = 1.5.dp,
                                                    color = if (peeking) DiceMint else Paper.copy(alpha = 0.22f),
                                                )
                                                .pointerInput(currentTurnKey, viewerHand) {
                                                    detectTapGestures(
                                                        onPress = {
                                                            peeking = true
                                                            haptic.performHapticFeedback(Hx.tick)
                                                            tryAwaitRelease()
                                                            peeking = false
                                                        },
                                                    )
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            // Dice resting beneath the cup
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.graphicsLayer {
                                                    alpha = 0.12f + 0.88f * peekLift
                                                    scaleX = 0.92f + 0.08f * peekLift
                                                    scaleY = 0.92f + 0.08f * peekLift
                                                },
                                            ) {
                                                viewerHand.forEach { die ->
                                                    val isMatch = bid != null && LiarsDiceEngine.isDieMatch(die, bid.face, match.wildOnesActive)
                                                    val isWild = match.wildOnesActive && die == 1 && bid != null && bid.face != 1
                                                    BrutalistDie(
                                                        face = die,
                                                        size = 44.dp,
                                                        highlight = isMatch,
                                                        wildGlow = isWild || (match.wildOnesActive && die == 1 && bid == null),
                                                    )
                                                }
                                            }

                                            // Sliding shaker cup cover
                                            Box(
                                                Modifier
                                                    .fillMaxSize()
                                                    .graphicsLayer {
                                                        translationY = -peekLift * size.height * 0.96f
                                                        translationX = sin(clock * 58f) * cupShake * (1f - peekLift)
                                                        rotationZ = -peekLift * 7f
                                                        alpha = (1f - peekLift * 0.85f).coerceIn(0f, 1f)
                                                    }
                                                    .background(Color(0xFF1B1A1E)),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                CupCoverGraphic(
                                                    accent = seatColor(viewerName),
                                                    label = "HOLD TO PEEK",
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // ── DRAMATIC REVEAL & FINISHED VIEW ──
                    LiarsDiceEngine.Phase.REVEAL, LiarsDiceEngine.Phase.FINISHED -> {
                        val rev = match.lastReveal
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (rev != null) {
                                val callerName = match.players.getOrElse(rev.callerIdx) { "?" }
                                val bannerColor = when {
                                    rev.winnerIdx != null -> DiceGold
                                    rev.callKind == LiarsDiceEngine.CallKind.SPOT_ON && rev.actualCount == rev.bid.qty -> DiceMint
                                    else -> DiceRed
                                }
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .background(bannerColor)
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    val tag = when {
                                        rev.winnerIdx != null -> "${match.players[rev.winnerIdx]} WINS THE TABLE!"
                                        rev.callKind == LiarsDiceEngine.CallKind.SPOT_ON -> "$callerName CALLED SPOT ON!"
                                        else -> "$callerName CALLED LIAR!"
                                    }
                                    BasicText(tag, style = geo(700, 9.sp, DiceInk.copy(alpha = 0.78f), tracking = 1.2.sp))
                                    Spacer(Modifier.height(2.dp))
                                    BasicText(
                                        if (revealStage < 2) "LIFTING CUPS…" else rev.headline,
                                        style = sans(900, 26.sp, DiceInk, tracking = (-0.8).sp),
                                        textAlign = TextAlign.Center,
                                    )
                                    if (revealStage >= 2) {
                                        Spacer(Modifier.height(3.dp))
                                        BasicText(rev.detail, style = geo(700, 10.sp, DiceInk, tracking = 0.8.sp))
                                    }
                                }

                                // Every player's cup revealed with staggered lift animation
                                match.players.forEachIndexed { idx, p ->
                                    val hand = match.hands.getOrNull(idx).orEmpty()
                                    if (hand.isEmpty()) return@forEachIndexed
                                    val lostDie = idx in rev.losers && revealStage >= 2
                                    val elimNow = idx in rev.eliminatedNow && revealStage >= 2
                                    val seatMatches = LiarsDiceEngine.countMatchingInHand(hand, rev.bid.face, rev.wildOnesActive)
                                    val col = seatColor(p)
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .background(DiceCharcoal)
                                            .border(
                                                width = if (lostDie) 2.dp else 1.dp,
                                                color = if (lostDie) DiceRed else col.copy(alpha = 0.45f),
                                            )
                                            .padding(horizontal = 10.dp, vertical = 9.dp),
                                        verticalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                BasicText(p, style = sans(900, 13.sp, col))
                                                if (idx == rev.bidderIdx) {
                                                    BasicText("BIDDER", style = geo(700, 8.sp, DiceGold))
                                                } else if (idx == rev.callerIdx) {
                                                    BasicText("CALLER", style = geo(700, 8.sp, DiceMint))
                                                }
                                            }
                                            if (revealStage >= 2) {
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    BasicText(
                                                        "$seatMatches MATCH${if (seatMatches == 1) "" else "ES"}",
                                                        style = geo(700, 8.sp, if (seatMatches > 0) DiceMint else Mute),
                                                    )
                                                    if (lostDie) {
                                                        Box(
                                                            Modifier
                                                                .background(DiceRed)
                                                                .padding(horizontal = 5.dp, vertical = 2.dp),
                                                        ) {
                                                            BasicText(
                                                                if (elimNow) "OUT" else "-1 DIE",
                                                                style = geo(700, 8.sp, DiceInk),
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        Box(Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.CenterStart) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                                hand.forEach { die ->
                                                    val isMatch = LiarsDiceEngine.isDieMatch(die, rev.bid.face, rev.wildOnesActive)
                                                    val isWild = rev.wildOnesActive && die == 1 && rev.bid.face != 1
                                                    BrutalistDie(
                                                        face = die,
                                                        size = 40.dp,
                                                        highlight = revealStage >= 2 && isMatch,
                                                        dimmed = revealStage >= 2 && !isMatch,
                                                        wildGlow = revealStage >= 2 && isWild,
                                                    )
                                                }
                                            }
                                            if (revealLift < 0.98f) {
                                                Box(
                                                    Modifier
                                                        .fillMaxSize()
                                                        .graphicsLayer {
                                                            translationY = -revealLift * size.height * 1.15f
                                                            translationX = sin(clock * 60f + idx * 1.7f) * cupShake * (1f - revealLift)
                                                            alpha = (1f - revealLift).coerceIn(0f, 1f)
                                                        }
                                                        .background(Panel)
                                                        .border(1.dp, col.copy(alpha = 0.6f)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    BasicText("SHAKING…", style = geo(700, 9.sp, col, tracking = 1.4.sp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ── Bottom Action Deck ──
            when (match.phase) {
                LiarsDiceEngine.Phase.BIDDING -> {
                    if (needPrivacyGate) {
                        Spacer(Modifier.height(4.dp))
                    } else if (!myTurn) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .background(Panel)
                                .border(1.dp, seatColor(match.currentPlayer).copy(alpha = 0.45f))
                                .padding(vertical = 18.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                if (botThinking) "${match.currentPlayer} IS CALCULATING…" else "WAITING FOR ${match.currentPlayer}…",
                                style = geo(700, 11.sp, seatColor(match.currentPlayer), tracking = 1.2.sp),
                            )
                        }
                    } else {
                        val allowedFaces = LiarsDiceEngine.allowedFaces(match)
                        val minQtyForSelected = LiarsDiceEngine.minQtyForFace(match, draftFace)
                        val maxQty = match.totalDice.coerceAtLeast(1)
                        val draftBid = LiarsDiceEngine.Bid(draftQty, draftFace)
                        val canSubmitBid = LiarsDiceEngine.isLegalBid(match, draftBid)
                        val canCallNow = LiarsDiceEngine.canCall(match)

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Face Selector Row (1..6 drawn mini dice)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                (1..6).forEach { face ->
                                    val allowed = face in allowedFaces && LiarsDiceEngine.minQtyForFace(match, face) != null
                                    val selected = draftFace == face && allowed
                                    val isWildFace = match.wildOnesActive && face == 1
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .background(
                                                when {
                                                    selected -> DiceGold
                                                    allowed -> Panel
                                                    else -> Color(0xFF101012)
                                                },
                                            )
                                            .border(
                                                width = if (selected) 2.dp else 1.dp,
                                                color = when {
                                                    selected -> DiceGold
                                                    isWildFace && allowed -> DiceMint
                                                    allowed -> Paper.copy(alpha = 0.22f)
                                                    else -> Paper.copy(alpha = 0.06f)
                                                },
                                            )
                                            .press("ld_face_$face") {
                                                if (!allowed) {
                                                    haptic.performHapticFeedback(Hx.deny)
                                                    return@press
                                                }
                                                draftFace = face
                                                val mq = LiarsDiceEngine.minQtyForFace(match, face)
                                                if (mq != null && draftQty < mq) draftQty = mq
                                            }
                                            .padding(vertical = 8.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            BrutalistDie(
                                                face = face,
                                                size = 24.dp,
                                                highlight = selected,
                                                dimmed = !allowed,
                                                wildGlow = isWildFace && allowed,
                                            )
                                            BasicText(
                                                if (isWildFace) "WILD" else "$face",
                                                style = geo(
                                                    700,
                                                    7.sp,
                                                    when {
                                                        selected -> DiceInk
                                                        isWildFace && allowed -> DiceMint
                                                        allowed -> Mute
                                                        else -> Mute.copy(alpha = 0.3f)
                                                    },
                                                ),
                                            )
                                        }
                                    }
                                }
                            }

                            // Quantity stepper + Raise Bid button
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val minAllowedQ = minQtyForSelected ?: maxQty
                                Box(
                                    Modifier
                                        .size(48.dp)
                                        .background(Panel)
                                        .border(1.dp, Paper.copy(alpha = 0.25f))
                                        .press("ld_q_minus") {
                                            if (draftQty > minAllowedQ) draftQty -= 1
                                            else haptic.performHapticFeedback(Hx.deny)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText("−", style = sans(900, 22.sp, if (draftQty > minAllowedQ) Paper else Mute))
                                }
                                Box(
                                    Modifier
                                        .width(52.dp)
                                        .height(48.dp)
                                        .background(DiceCharcoal)
                                        .border(1.dp, DiceGold.copy(alpha = 0.6f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText("$draftQty", style = sans(900, 22.sp, DiceGold))
                                }
                                Box(
                                    Modifier
                                        .size(48.dp)
                                        .background(Panel)
                                        .border(1.dp, Paper.copy(alpha = 0.25f))
                                        .press("ld_q_plus") {
                                            if (draftQty < maxQty) draftQty += 1
                                            else haptic.performHapticFeedback(Hx.deny)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText("+", style = sans(900, 22.sp, if (draftQty < maxQty) Paper else Mute))
                                }
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .background(if (canSubmitBid) Paper else Panel)
                                        .border(1.dp, if (canSubmitBid) Paper else Paper.copy(alpha = 0.12f))
                                        .press("ld_submit_bid") {
                                            val next = LiarsDiceEngine.placeBid(match, draftBid)
                                            if (next != null) {
                                                haptic.performHapticFeedback(Hx.open)
                                                commitMatch(next)
                                            } else {
                                                haptic.performHapticFeedback(Hx.deny)
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    val faceLabel = if (match.wildOnesActive && draftFace == 1) "1★" else "$draftFace"
                                    BasicText(
                                        if (canSubmitBid) "BID $draftQty × $faceLabel" else "MAXED OUT",
                                        style = sans(900, 14.sp, if (canSubmitBid) DiceInk else Mute, tracking = 0.6.sp),
                                    )
                                }
                            }

                            // Dramatic LIAR! and SPOT ON! call slabs
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    Modifier
                                        .weight(1.2f)
                                        .background(if (canCallNow) DiceRed else Panel)
                                        .border(1.dp, if (canCallNow) DiceRed else Paper.copy(alpha = 0.12f))
                                        .press("ld_call_liar") {
                                            val next = LiarsDiceEngine.callLiar(match)
                                            if (next != null) {
                                                commitMatch(next)
                                            } else {
                                                haptic.performHapticFeedback(Hx.deny)
                                            }
                                        }
                                        .padding(vertical = 15.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText(
                                        "LIAR!",
                                        style = sans(900, 15.sp, if (canCallNow) DiceInk else Mute, tracking = 0.8.sp),
                                    )
                                }
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .background(if (canCallNow) DiceMint else Panel)
                                        .border(1.dp, if (canCallNow) DiceMint else Paper.copy(alpha = 0.12f))
                                        .press("ld_call_spoton") {
                                            val next = LiarsDiceEngine.callSpotOn(match)
                                            if (next != null) {
                                                commitMatch(next)
                                            } else {
                                                haptic.performHapticFeedback(Hx.deny)
                                            }
                                        }
                                        .padding(vertical = 15.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText(
                                        "SPOT ON!",
                                        style = sans(900, 14.sp, if (canCallNow) DiceInk else Mute, tracking = 0.6.sp),
                                    )
                                }
                            }
                        }
                    }
                }

                LiarsDiceEngine.Phase.REVEAL -> {
                    val rev = match.lastReveal
                    val hasWinner = rev?.winnerIdx != null
                    if (hasWinner) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .background(DiceGold)
                                    .press("ld_rematch_rev") {
                                        val next = LiarsDiceEngine.newMatch(
                                            players = match.players,
                                            wildOnes = match.wildOnes,
                                            palificoEnabled = match.palificoEnabled,
                                            botSeats = match.botSeats,
                                        )
                                        if (activeRoom != null) {
                                            val id = "ld_${System.currentTimeMillis()}"
                                            GamesCloud.setDocument(LIARS_COLLECTION, id, liarsToDoc(who, next)) { err ->
                                                if (err == null) activeRoomId = id
                                            }
                                        } else {
                                            localMatch = next
                                        }
                                    }
                                    .padding(vertical = 15.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText("PLAY AGAIN", style = sans(900, 14.sp, DiceInk, tracking = 0.5.sp))
                            }
                            Box(
                                Modifier
                                    .weight(1f)
                                    .background(Paper)
                                    .press("ld_lobby_rev") {
                                        activeRoomId = null
                                        view = LiarsView.LOBBY
                                    }
                                    .padding(vertical = 15.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText("LOBBY", style = sans(900, 14.sp, DiceInk, tracking = 0.5.sp))
                            }
                        }
                    } else {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .background(if (revealStage >= 2) DiceGold else Panel)
                                .press("ld_next_round") {
                                    if (revealStage < 2 || !viewerIsParticipant) return@press
                                    haptic.performHapticFeedback(Hx.open)
                                    commitMatch(LiarsDiceEngine.nextRound(match))
                                }
                                .padding(vertical = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                when {
                                    revealStage < 2 -> "REVEALING…"
                                    !viewerIsParticipant -> "WAITING FOR NEXT ROUND…"
                                    else -> "NEXT ROUND ↗"
                                },
                                style = sans(900, 14.sp, if (revealStage >= 2) DiceInk else Mute, tracking = 0.6.sp),
                            )
                        }
                    }
                }

                LiarsDiceEngine.Phase.FINISHED -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            Modifier
                                .weight(1f)
                                .background(DiceGold)
                                .press("ld_rematch_fin") {
                                    val next = LiarsDiceEngine.newMatch(
                                        players = match.players,
                                        wildOnes = match.wildOnes,
                                        palificoEnabled = match.palificoEnabled,
                                        botSeats = match.botSeats,
                                    )
                                    if (activeRoom != null) {
                                        val id = "ld_${System.currentTimeMillis()}"
                                        GamesCloud.setDocument(LIARS_COLLECTION, id, liarsToDoc(who, next)) { err ->
                                            if (err == null) activeRoomId = id
                                        }
                                    } else {
                                        localMatch = next
                                    }
                                }
                                .padding(vertical = 15.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText("PLAY AGAIN", style = sans(900, 14.sp, DiceInk, tracking = 0.5.sp))
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .background(Paper)
                                .press("ld_lobby_fin") {
                                    activeRoomId = null
                                    view = LiarsView.LOBBY
                                }
                                .padding(vertical = 15.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText("LOBBY", style = sans(900, 14.sp, DiceInk, tracking = 0.5.sp))
                        }
                    }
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
                    .padding(end = 12.dp, bottom = 78.dp),
            )
        }
    }
}

@Composable
private fun RuleToggleSlab(
    title: String,
    caption: String,
    enabled: Boolean,
    accent: Color,
    key: String,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
) {
    Column(
        modifier
            .background(if (enabled) accent else Panel)
            .border(1.dp, if (enabled) accent else Paper.copy(alpha = 0.16f))
            .press(key, onToggle)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(title, style = sans(900, 12.sp, if (enabled) DiceInk else Paper, tracking = 0.4.sp))
            BasicText(if (enabled) "ON" else "OFF", style = geo(700, 9.sp, if (enabled) DiceInk else Mute))
        }
        BasicText(caption, style = geo(600, 8.sp, if (enabled) DiceInk.copy(alpha = 0.78f) else Mute), maxLines = 1)
    }
}

@Composable
private fun CupCoverGraphic(accent: Color, label: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(46.dp)) {
            val w = size.width
            val h = size.height
            val cup = Path().apply {
                moveTo(w * 0.16f, h * 0.18f)
                lineTo(w * 0.84f, h * 0.18f)
                lineTo(w * 0.94f, h * 0.88f)
                lineTo(w * 0.06f, h * 0.88f)
                close()
            }
            drawPath(cup, color = accent.copy(alpha = 0.22f))
            drawPath(cup, color = accent, style = Stroke(width = 3.dp.toPx()))
            drawLine(accent, Offset(w * 0.14f, h * 0.40f), Offset(w * 0.86f, h * 0.40f), strokeWidth = 2.dp.toPx())
            drawLine(accent, Offset(w * 0.10f, h * 0.64f), Offset(w * 0.90f, h * 0.64f), strokeWidth = 2.dp.toPx())
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(label, style = sans(900, 16.sp, Paper, tracking = 0.6.sp))
            BasicText("PRESS & HOLD TO LIFT CUP", style = geo(700, 9.sp, accent, tracking = 0.8.sp))
        }
    }
}

@Composable
private fun BrutalistDie(
    face: Int,
    size: Dp,
    highlight: Boolean = false,
    dimmed: Boolean = false,
    wildGlow: Boolean = false,
) {
    val bg = when {
        dimmed -> Color(0xFF222225)
        wildGlow -> DiceMint
        highlight -> DiceGold
        else -> Paper
    }
    val pipColor = when {
        dimmed -> Paper.copy(alpha = 0.25f)
        face == 1 && !wildGlow -> DiceRed
        else -> DiceInk
    }
    val borderColor = when {
        wildGlow -> Paper
        highlight -> DiceGold
        dimmed -> Paper.copy(alpha = 0.08f)
        else -> DiceInk.copy(alpha = 0.25f)
    }
    Canvas(
        Modifier
            .size(size)
            .graphicsLayer { alpha = if (dimmed) 0.42f else 1f },
    ) {
        val corner = CornerRadius(this.size.minDimension * 0.12f, this.size.minDimension * 0.12f)
        drawRoundRect(color = bg, cornerRadius = corner, size = this.size)
        drawRoundRect(
            color = borderColor,
            cornerRadius = corner,
            size = Size(this.size.width, this.size.height),
            style = Stroke(width = 1.5.dp.toPx()),
        )
        val r = this.size.minDimension * 0.105f
        val pips = when (face) {
            1 -> listOf(0.50f to 0.50f)
            2 -> listOf(0.27f to 0.27f, 0.73f to 0.73f)
            3 -> listOf(0.27f to 0.27f, 0.50f to 0.50f, 0.73f to 0.73f)
            4 -> listOf(0.27f to 0.27f, 0.73f to 0.27f, 0.27f to 0.73f, 0.73f to 0.73f)
            5 -> listOf(0.27f to 0.27f, 0.73f to 0.27f, 0.50f to 0.50f, 0.27f to 0.73f, 0.73f to 0.73f)
            else -> listOf(
                0.27f to 0.23f, 0.73f to 0.23f,
                0.27f to 0.50f, 0.73f to 0.50f,
                0.27f to 0.77f, 0.73f to 0.77f,
            )
        }
        for ((px, py) in pips) {
            drawCircle(
                color = pipColor,
                radius = r,
                center = Offset(this.size.width * px, this.size.height * py),
            )
        }
    }
}
