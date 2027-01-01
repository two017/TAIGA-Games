package app.taiga.games

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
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
private val PillMuted = Color(0xFF2E2E2E)

private enum class LiarsView { LOBBY, PLAY }

private data class LiarsRoom(
    val id: String,
    val host: String,
    val status: String,
    val updatedAt: Long,
    val match: LiarsDiceEngine.Match,
)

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
    "Everyone rolls 5 secret dice under a cup. Only peek at your own.",
    "Take turns raising the bid: higher quantity OR same quantity with a higher face (1-6).",
    "When 1s WILD is on, every 1 counts as the bid face (unless you bid 1s directly).",
    "Call LIAR! to lift every cup. Fewer matches than bid? Bidder loses a die. Enough matches? Caller loses one.",
    "Call SPOT ON! for an exact match. Nail it and every other player loses a die. Miss and you lose one.",
    "With PALIFICO on, when a player first drops to 1 die the next round disables wild 1s and locks the opening face.",
)

@Composable
fun LiarsDiceScreen(
    who: String,
    onlineReady: Boolean,
    onRequestAuth: () -> Unit = {},
    onBack: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current

    var view by remember { mutableStateOf(LiarsView.LOBBY) }
    var wildOnes by remember { mutableStateOf(true) }
    var palificoEnabled by remember { mutableStateOf(true) }
    var vsBot by remember { mutableStateOf(false) }
    var botCount by remember { mutableIntStateOf(2) }
    var selectedOpponents by remember(who) {
        mutableStateOf(setOf(ORDER.firstOrNull { it != who } ?: "ARYK"))
    }
    var rulesOpen by remember { mutableStateOf(false) }

    var rooms by remember { mutableStateOf<List<LiarsRoom>>(emptyList()) }
    var activeRoomId by remember { mutableStateOf<String?>(null) }
    var localMatch by remember {
        mutableStateOf(
            LiarsDiceEngine.newMatch(
                listOf(who, "BOT1", "BOT2"),
                wildOnes = true,
                palificoEnabled = true,
                botSeats = setOf(1, 2),
            ),
        )
    }
    var busyCreate by remember { mutableStateOf(false) }

    BackHandler {
        if (rulesOpen) {
            rulesOpen = false
        } else {
            onBack()
        }
    }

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

    LaunchedEffect(LiveNav.liarsDiceRoomId) {
        val target = LiveNav.liarsDiceRoomId ?: return@LaunchedEffect
        LiveNav.liarsDiceRoomId = null
        activeRoomId = target
        view = LiarsView.PLAY
    }
    LaunchedEffect(activeRoomId) { Live.setRoom(activeRoomId ?: "") }
    DisposableEffect(Unit) { onDispose { Live.setRoom("") } }

    val activeRoom = rooms.firstOrNull { it.id == activeRoomId }

    // ───────────────────────── LOBBY VIEW (SetupPoster) ─────────────────────────
    if (view == LiarsView.LOBBY) {
        val others = remember(who) { EXTENDED_PLAYERS.filter { it != who } }
        if (rulesOpen) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(Brand.Charcoal)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                BasicText("How to bluff", style = brandType(900, 36.sp, Brand.White))
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LIARS_RULES.forEach { line ->
                        BasicText(line, style = brandType(500, 14.sp, Brand.White))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    BrandPill("Done", fill = Brand.Orange, ink = Brand.Black) { rulesOpen = false }
                }
            }
            return
        }

        val playerChoices = others.map { p ->
            Choice(p, !vsBot && p in selectedOpponents) {
                if (vsBot) {
                    vsBot = false
                    selectedOpponents = setOf(p)
                } else {
                    selectedOpponents = if (p in selectedOpponents) {
                        if (selectedOpponents.size > 1) selectedOpponents - p else selectedOpponents
                    } else {
                        if (selectedOpponents.size < 4) selectedOpponents + p else selectedOpponents
                    }
                }
            }
        } + Choice("BOT", vsBot) { vsBot = true }

        val botLevels = if (vsBot) {
            (1..4).map { count ->
                Choice("$count BOT${if (count > 1) "S" else ""}", botCount == count) { botCount = count }
            }
        } else {
            emptyList()
        }

        val setupNote = when {
            busyCreate -> "Opening table..."
            vsBot -> "Solo vs $botCount bot${if (botCount > 1) "s" else ""}${if (palificoEnabled) " · Palifico on." else "."}"
            !onlineReady -> "Sign in on Home to play online."
            palificoEnabled -> "Palifico locks the face at 1 die."
            else -> ""
        }

        SetupPoster(
            who = who,
            word = "LIAR'S DICE",
            look = CharcoalLook,
            players = playerChoices,
            levels = botLevels,
            modes = listOf(
                Choice("PALIFICO", palificoEnabled) { palificoEnabled = true },
                Choice("STANDARD", !palificoEnabled) { palificoEnabled = false },
            ),
            settings = listOf(
                Choice("1s WILD", wildOnes) { wildOnes = true },
                Choice("STRICT", !wildOnes) { wildOnes = false },
            ),
            note = setupNote,
            onBack = onBack,
            offline = {
                activeRoomId = null
                localMatch = if (vsBot) {
                    val seatList = listOf(who) + List(botCount) { "BOT${it + 1}" }
                    LiarsDiceEngine.newMatch(
                        players = seatList,
                        wildOnes = wildOnes,
                        palificoEnabled = palificoEnabled,
                        botSeats = (1..botCount).toSet(),
                    )
                } else {
                    val ordered = (listOf(who) + selectedOpponents.filter { it != who }).distinct().take(5)
                    LiarsDiceEngine.newMatch(
                        players = ordered,
                        wildOnes = wildOnes,
                        palificoEnabled = palificoEnabled,
                        botSeats = emptySet(),
                    )
                }
                view = LiarsView.PLAY
            },
            online = if (vsBot) null else ({
                if (!onlineReady) {
                    onRequestAuth()
                } else if (!busyCreate) {
                    busyCreate = true
                    val list = (listOf(who) + selectedOpponents.filter { it != who }).distinct().take(5)
                    val m = LiarsDiceEngine.newMatch(
                        players = list,
                        wildOnes = wildOnes,
                        palificoEnabled = palificoEnabled,
                    )
                    val id = "ld_${System.currentTimeMillis()}"
                    GamesCloud.setDocument(LIARS_COLLECTION, id, liarsToDoc(who, m)) { err ->
                        busyCreate = false
                        if (err == null) {
                            Live.notifyMatchStart(list, who, "Liar's Dice", id)
                            activeRoomId = id
                            view = LiarsView.PLAY
                        }
                    }
                }
            }),
            rooms = rooms.map { r ->
                val rulesTag = buildString {
                    append("R${r.match.roundNumber} · ${r.match.totalDice} dice")
                    if (r.match.wildOnes) append(" · 1s wild")
                    if (r.match.palificoActive) append(" · Palifico")
                }
                SetupRoom(
                    "${r.match.players.joinToString(" v ")} · $rulesTag · ${r.match.currentPlayer}'s turn",
                    if (who in r.match.players) "JOIN" else "WATCH",
                ) {
                    activeRoomId = r.id
                    view = LiarsView.PLAY
                }
            },
            action = "Rules" to { rulesOpen = true },
        )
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
    var menuOpen by remember { mutableStateOf(false) }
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

    fun leaveToLobby() {
        menuOpen = false
        activeRoomId = null
        view = LiarsView.LOBBY
    }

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

    fun startRematch() {
        val next = LiarsDiceEngine.newMatch(
            players = match.players,
            wildOnes = match.wildOnes,
            palificoEnabled = match.palificoEnabled,
            botSeats = match.botSeats,
        )
        val room = activeRoom
        if (room != null) {
            val id = "ld_${System.currentTimeMillis()}"
            GamesCloud.setDocument(LIARS_COLLECTION, id, liarsToDoc(who, next)) { err ->
                if (err == null) activeRoomId = id
            }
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
            .background(Brand.Black)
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
                .padding(horizontal = 24.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ── Bare Stats Row (no title, no back/nav arrows) ──
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText("R${match.roundNumber}", style = brandType(900, 14.sp, Brand.White))
                    BasicText("${match.totalDice} DICE", style = brandType(700, 13.sp, Brand.White))
                }
                val modeText = when {
                    match.palificoActive -> "PALIFICO"
                    match.wildOnes -> "1s WILD"
                    else -> "STRICT"
                }
                BasicText(
                    modeText,
                    style = brandType(900, 13.sp, if (match.palificoActive) Brand.Orange else Brand.White),
                )
            }

            // ── Player Seat Strip (bare text + circle pips straight on ground) ──
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                match.players.forEachIndexed { idx, p ->
                    val diceLeft = match.diceCount(idx)
                    val eliminated = diceLeft == 0
                    val isNow = match.phase == LiarsDiceEngine.Phase.BIDDING && idx == match.turnIdx
                    val isBidder = match.phase == LiarsDiceEngine.Phase.BIDDING && idx == match.bidderIdx
                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                p,
                                style = brandType(
                                    if (eliminated) 500 else 900,
                                    13.sp,
                                    if (isNow) Brand.Orange else Brand.White,
                                ),
                                maxLines = 1,
                                softWrap = false,
                            )
                            if (isBidder) {
                                BasicText("BID", style = brandType(700, 10.sp, Brand.Orange))
                            }
                        }
                        if (eliminated) {
                            BasicText("OUT", style = brandType(700, 10.sp, Brand.Orange))
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                repeat(diceLeft) {
                                    Box(
                                        Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(if (isNow || isBidder) Brand.Orange else Brand.White),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ── Main Table Area (open ground, no bordered card box) ──
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (match.phase) {
                    LiarsDiceEngine.Phase.BIDDING -> {
                        if (needPrivacyGate) {
                            Column(
                                Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                BasicText("PASS THE PHONE", style = brandType(700, 13.sp, Brand.White))
                                Spacer(Modifier.height(10.dp))
                                BasicText(
                                    match.currentPlayer,
                                    style = brandType(900, 52.sp, Brand.Orange),
                                    maxLines = 1,
                                )
                                Spacer(Modifier.height(8.dp))
                                val bid = match.currentBid
                                val gateLine = if (bid != null) {
                                    "Current bid: ${bid.qty} x ${bid.face} by ${match.players.getOrElse(match.bidderIdx) { "?" }}"
                                } else {
                                    "You open round ${match.roundNumber}."
                                }
                                BasicText(
                                    gateLine,
                                    style = brandType(500, 14.sp, Brand.White).copy(textAlign = TextAlign.Center),
                                )
                                Spacer(Modifier.height(28.dp))
                                BrandPill(
                                    label = "I'm ${match.currentPlayer} · Ready",
                                    fill = Brand.Orange,
                                    ink = Brand.Black,
                                ) {
                                    haptic.performHapticFeedback(Hx.open)
                                    privacyReadyKey = currentTurnKey
                                }
                            }
                        } else {
                            Column(
                                Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.SpaceEvenly,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                // Current bid readout straight on ground
                                val bid = match.currentBid
                                Column(
                                    Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (bid == null) {
                                        BasicText("OPENING BID", style = brandType(700, 13.sp, Brand.White))
                                        BasicText(
                                            "${match.currentPlayer} calls first",
                                            style = brandType(900, 28.sp, Brand.Orange).copy(textAlign = TextAlign.Center),
                                        )
                                        BasicText(
                                            when {
                                                match.palificoActive -> "Palifico: no wild 1s, opening face locks round."
                                                match.wildOnes -> "1s are wild and count with any bid face 2-6."
                                                else -> "Strict rules: 1s are not wild."
                                            },
                                            style = brandType(500, 14.sp, Brand.White).copy(textAlign = TextAlign.Center),
                                        )
                                    } else {
                                        val bidderName = match.players.getOrElse(match.bidderIdx) { "?" }
                                        BasicText(
                                            "CURRENT BID · $bidderName",
                                            style = brandType(700, 13.sp, Brand.Orange),
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                                        ) {
                                            BasicText("${bid.qty} ×", style = brandType(900, 56.sp, Brand.White))
                                            BrutalistDie(
                                                face = bid.face,
                                                size = 60.dp,
                                                highlight = true,
                                                wildGlow = match.wildOnesActive && bid.face == 1,
                                            )
                                        }
                                        if (match.lastNote.isNotBlank()) {
                                            BasicText(
                                                match.lastNote,
                                                style = brandType(500, 13.sp, Brand.White).copy(textAlign = TextAlign.Center),
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }

                                // Hold-to-Peek Secret Cup Zone
                                Column(
                                    Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    if (!viewerIsParticipant || viewerHand.isEmpty()) {
                                        BasicText(
                                            if (!viewerIsParticipant) "Spectating table" else "Eliminated · watching",
                                            style = brandType(700, 14.sp, Brand.White),
                                        )
                                    } else {
                                        val matchCountForBid = bid?.let {
                                            LiarsDiceEngine.countMatchingInHand(viewerHand, it.face, match.wildOnesActive)
                                        } ?: 0
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            BasicText("$viewerName's cup", style = brandType(900, 14.sp, Brand.White))
                                            if (peeking && bid != null) {
                                                BasicText(
                                                    "$matchCountForBid match${if (matchCountForBid == 1) "" else "es"}",
                                                    style = brandType(900, 14.sp, Brand.Orange),
                                                )
                                            }
                                        }

                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(124.dp)
                                                .clip(RoundedCornerShape(24.dp))
                                                .background(Brand.Charcoal)
                                                .pointerInput(activeRoomId, activeRoom?.id, currentTurnKey, viewerHand) {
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
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.graphicsLayer {
                                                    scaleX = 0.92f + 0.08f * peekLift
                                                    scaleY = 0.92f + 0.08f * peekLift
                                                },
                                            ) {
                                                viewerHand.forEach { die ->
                                                    val isMatch = bid != null && LiarsDiceEngine.isDieMatch(die, bid.face, match.wildOnesActive)
                                                    val isWild = match.wildOnesActive && die == 1 && bid != null && bid.face != 1
                                                    BrutalistDie(
                                                        face = die,
                                                        size = 46.dp,
                                                        highlight = isMatch,
                                                        wildGlow = isWild || (match.wildOnesActive && die == 1 && bid == null),
                                                    )
                                                }
                                            }

                                            // Sliding shaker cup cover (pure slide, no fade)
                                            Box(
                                                Modifier
                                                    .fillMaxSize()
                                                    .clip(RoundedCornerShape(24.dp))
                                                    .graphicsLayer {
                                                        translationY = -peekLift * size.height * 1.05f
                                                        translationX = sin(clock * 58f) * cupShake * (1f - peekLift)
                                                        rotationZ = -peekLift * 6f
                                                    }
                                                    .background(Brand.Charcoal),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                CupCoverGraphic(
                                                    accent = Brand.Orange,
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
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (rev != null) {
                                val callerName = match.players.getOrElse(rev.callerIdx) { "?" }
                                val bannerFill = Brand.Orange
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(bannerFill)
                                        .padding(horizontal = 18.dp, vertical = 14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    val tag = when {
                                        rev.winnerIdx != null -> "${match.players[rev.winnerIdx]} wins the table"
                                        rev.callKind == LiarsDiceEngine.CallKind.SPOT_ON -> "$callerName called SPOT ON!"
                                        else -> "$callerName called LIAR!"
                                    }
                                    BasicText(tag, style = brandType(700, 13.sp, Brand.Black))
                                    BasicText(
                                        if (revealStage < 2) "Lifting cups..." else rev.headline,
                                        style = brandType(900, 28.sp, Brand.Black).copy(textAlign = TextAlign.Center),
                                    )
                                    if (revealStage >= 2) {
                                        BasicText(
                                            rev.detail,
                                            style = brandType(700, 13.sp, Brand.Black).copy(textAlign = TextAlign.Center),
                                        )
                                    }
                                }

                                // Every player's revealed dice straight on ground
                                match.players.forEachIndexed { idx, p ->
                                    val hand = match.hands.getOrNull(idx).orEmpty()
                                    if (hand.isEmpty()) return@forEachIndexed
                                    val lostDie = idx in rev.losers && revealStage >= 2
                                    val elimNow = idx in rev.eliminatedNow && revealStage >= 2
                                    val seatMatches = LiarsDiceEngine.countMatchingInHand(hand, rev.bid.face, rev.wildOnesActive)
                                    Column(
                                        Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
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
                                                BasicText(
                                                    p,
                                                    style = brandType(
                                                        900,
                                                        16.sp,
                                                        if (lostDie) Brand.Orange else Brand.White,
                                                    ),
                                                )
                                                if (idx == rev.bidderIdx) {
                                                    BasicText("BIDDER", style = brandType(700, 11.sp, Brand.Orange))
                                                } else if (idx == rev.callerIdx) {
                                                    BasicText("CALLER", style = brandType(700, 11.sp, Brand.White))
                                                }
                                            }
                                            if (revealStage >= 2) {
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    BasicText(
                                                        "$seatMatches match${if (seatMatches == 1) "" else "es"}",
                                                        style = brandType(700, 12.sp, Brand.White),
                                                    )
                                                    if (lostDie) {
                                                        Box(
                                                            Modifier
                                                                .clip(CircleShape)
                                                                .background(Brand.Orange)
                                                                .padding(horizontal = 8.dp, vertical = 2.dp),
                                                        ) {
                                                            BasicText(
                                                                if (elimNow) "OUT" else "-1",
                                                                style = brandType(900, 11.sp, Brand.Black),
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .clipToBounds(),
                                            contentAlignment = Alignment.CenterStart,
                                        ) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                hand.forEach { die ->
                                                    val isMatch = LiarsDiceEngine.isDieMatch(die, rev.bid.face, rev.wildOnesActive)
                                                    val isWild = rev.wildOnesActive && die == 1 && rev.bid.face != 1
                                                    BrutalistDie(
                                                        face = die,
                                                        size = 42.dp,
                                                        highlight = revealStage >= 2 && isMatch,
                                                        dimmed = revealStage >= 2 && !isMatch,
                                                        wildGlow = revealStage >= 2 && isWild,
                                                    )
                                                }
                                            }
                                            if (revealLift < 0.99f) {
                                                Box(
                                                    Modifier
                                                        .fillMaxSize()
                                                        .clip(RoundedCornerShape(14.dp))
                                                        .graphicsLayer {
                                                            translationY = -revealLift * size.height * 1.15f
                                                            translationX = sin(clock * 60f + idx * 1.7f) * cupShake * (1f - revealLift)
                                                        }
                                                        .background(Brand.Charcoal),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    BasicText("SHAKING...", style = brandType(900, 12.sp, Brand.Orange))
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

            // ── Bottom Action Deck (pills & bare numerals only) ──
            when (match.phase) {
                LiarsDiceEngine.Phase.BIDDING -> {
                    if (!needPrivacyGate && !myTurn) {
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                if (botThinking) "${match.currentPlayer} is thinking..." else "Waiting for ${match.currentPlayer}...",
                                style = brandType(700, 14.sp, Brand.Orange),
                            )
                        }
                    } else if (!needPrivacyGate) {
                        val allowedFaces = LiarsDiceEngine.allowedFaces(match)
                        val minQtyForSelected = LiarsDiceEngine.minQtyForFace(match, draftFace)
                        val maxQty = match.totalDice.coerceAtLeast(1)
                        val draftBid = LiarsDiceEngine.Bid(draftQty, draftFace)
                        val canSubmitBid = LiarsDiceEngine.isLegalBid(match, draftBid)
                        val canCallNow = LiarsDiceEngine.canCall(match)

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            // Face Selector Row (circular die discs, no square tiles)
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                (1..6).forEach { face ->
                                    val allowed = face in allowedFaces && LiarsDiceEngine.minQtyForFace(match, face) != null
                                    val selected = draftFace == face && allowed
                                    val isWildFace = match.wildOnesActive && face == 1
                                    Box(
                                        Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    selected -> Brand.Orange
                                                    allowed -> Brand.Charcoal
                                                    else -> Brand.Black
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
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        BrutalistDie(
                                            face = face,
                                            size = 26.dp,
                                            highlight = selected,
                                            dimmed = !allowed,
                                            wildGlow = isWildFace && allowed && !selected,
                                        )
                                    }
                                }
                            }

                            // Quantity stepper + Bid pill
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val minAllowedQ = minQtyForSelected ?: maxQty
                                BrandPill("-", fill = PillMuted, ink = Brand.White) {
                                    if (draftQty > minAllowedQ) draftQty -= 1
                                    else haptic.performHapticFeedback(Hx.deny)
                                }
                                BasicText(
                                    "$draftQty",
                                    Modifier.padding(horizontal = 8.dp),
                                    style = brandType(900, 26.sp, Brand.Orange),
                                )
                                BrandPill("+", fill = PillMuted, ink = Brand.White) {
                                    if (draftQty < maxQty) draftQty += 1
                                    else haptic.performHapticFeedback(Hx.deny)
                                }
                                val faceLabel = if (match.wildOnesActive && draftFace == 1) "WILD 1" else "$draftFace"
                                BrandPill(
                                    label = if (canSubmitBid) "Bid $draftQty × $faceLabel" else "Maxed",
                                    fill = if (canSubmitBid) Brand.White else PillMuted,
                                    ink = if (canSubmitBid) Brand.Black else Brand.White,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    val next = LiarsDiceEngine.placeBid(match, draftBid)
                                    if (next != null) {
                                        haptic.performHapticFeedback(Hx.open)
                                        commitMatch(next)
                                    } else {
                                        haptic.performHapticFeedback(Hx.deny)
                                    }
                                }
                            }

                            // LIAR! and SPOT ON! call pills
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                BrandPill(
                                    label = "LIAR!",
                                    fill = if (canCallNow) Brand.Orange else PillMuted,
                                    ink = if (canCallNow) Brand.Black else Brand.White,
                                    modifier = Modifier.weight(1.2f),
                                ) {
                                    val next = LiarsDiceEngine.callLiar(match)
                                    if (next != null) {
                                        commitMatch(next)
                                    } else {
                                        haptic.performHapticFeedback(Hx.deny)
                                    }
                                }
                                BrandPill(
                                    label = "SPOT ON!",
                                    fill = if (canCallNow) Brand.White else PillMuted,
                                    ink = if (canCallNow) Brand.Black else Brand.White,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    val next = LiarsDiceEngine.callSpotOn(match)
                                    if (next != null) {
                                        commitMatch(next)
                                    } else {
                                        haptic.performHapticFeedback(Hx.deny)
                                    }
                                }
                            }
                        }
                    }
                }

                LiarsDiceEngine.Phase.REVEAL -> {
                    val hasWinner = match.lastReveal?.winnerIdx != null
                    if (hasWinner) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BrandPill("Play again", Modifier.weight(1f), fill = Brand.Orange, ink = Brand.Black) {
                                startRematch()
                            }
                            BrandPill("Leave", Modifier.weight(1f), fill = PillMuted, ink = Brand.White) {
                                leaveToLobby()
                            }
                        }
                    } else {
                        val ready = revealStage >= 2 && viewerIsParticipant
                        BrandPill(
                            label = when {
                                revealStage < 2 -> "Revealing..."
                                !viewerIsParticipant -> "Waiting..."
                                else -> "Next round"
                            },
                            fill = if (ready) Brand.Orange else PillMuted,
                            ink = if (ready) Brand.Black else Brand.White,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (!ready) return@BrandPill
                            haptic.performHapticFeedback(Hx.open)
                            commitMatch(LiarsDiceEngine.nextRound(match))
                        }
                    }
                }

                LiarsDiceEngine.Phase.FINISHED -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BrandPill("Play again", Modifier.weight(1f), fill = Brand.Orange, ink = Brand.Black) {
                            startRematch()
                        }
                        BrandPill("Leave", Modifier.weight(1f), fill = PillMuted, ink = Brand.White) {
                            leaveToLobby()
                        }
                    }
                }
            }

            // Back and close live in the menu pill.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (menuOpen) {
                    if (activeRoom != null && who in match.players) {
                        BrandPill("Close match", fill = PillMuted, ink = Brand.White) {
                            GamesCloud.updateDocument(
                                LIARS_COLLECTION,
                                activeRoom.id,
                                mapOf("status" to "closed", "at" to System.currentTimeMillis()),
                            )
                            leaveToLobby()
                        }
                    }
                    BrandPill("Leave", fill = PillMuted, ink = Brand.White) { leaveToLobby() }
                }
                BrandPill("Menu", fill = PillMuted, ink = Brand.White) { menuOpen = !menuOpen }
            }
        }

        // Live reactions & meme soundboard overlay for online rooms
        val roomKey = activeRoomId
        if (roomKey != null && !menuOpen) {
            LiveReactionsHost(
                roomKey = roomKey,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 24.dp, bottom = 14.dp),
            )
        }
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
            drawPath(cup, color = Brand.Black)
            drawPath(cup, color = accent, style = Stroke(width = 3.dp.toPx()))
            drawLine(accent, Offset(w * 0.14f, h * 0.40f), Offset(w * 0.86f, h * 0.40f), strokeWidth = 2.dp.toPx())
            drawLine(accent, Offset(w * 0.10f, h * 0.64f), Offset(w * 0.90f, h * 0.64f), strokeWidth = 2.dp.toPx())
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(label, style = brandType(900, 18.sp, Brand.White))
            BasicText("Press and hold to lift cup", style = brandType(500, 13.sp, accent))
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
        dimmed -> Brand.Charcoal
        wildGlow -> Brand.White
        highlight -> Brand.Orange
        else -> Brand.White
    }
    val pipColor = when {
        dimmed -> Brand.Black
        wildGlow -> Brand.Orange
        face == 1 && !highlight -> Brand.Orange
        else -> Brand.Black
    }
    Canvas(Modifier.size(size)) {
        val corner = CornerRadius(this.size.minDimension * 0.16f, this.size.minDimension * 0.16f)
        drawRoundRect(color = bg, cornerRadius = corner, size = this.size)
        if (wildGlow) {
            drawRoundRect(
                color = Brand.Orange,
                cornerRadius = corner,
                size = Size(this.size.width, this.size.height),
                style = Stroke(width = 2.5.dp.toPx()),
            )
        }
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
