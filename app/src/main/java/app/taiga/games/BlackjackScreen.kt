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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private const val BLACKJACK_COLLECTION = "blackjack"

private enum class BlackjackView { SETUP, PLAY }

private data class BlackjackRoom(
    val id: String,
    val host: String,
    val status: String,
    val updatedAt: Long,
    val match: BlackjackEngine.Match,
)

private fun roomFromDoc(id: String, d: Map<String, Any?>): BlackjackRoom? {
    val match = BlackjackEngine.fromFirestoreMap(d) ?: return null
    return BlackjackRoom(
        id = id,
        host = d["host"]?.toString() ?: match.players.firstOrNull() ?: "ARYR",
        status = d["status"]?.toString() ?: "open",
        updatedAt = (d["at"] as? Number)?.toLong() ?: 0L,
        match = match,
    )
}

@Composable
fun BlackjackScreen(
    who: String,
    onlineReady: Boolean,
    onRequestAuth: () -> Unit = {},
    onBack: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current

    var view by remember { mutableStateOf(BlackjackView.SETUP) }
    var menuOpen by remember { mutableStateOf(false) }
    var deckCount by remember { mutableIntStateOf(2) }
    var pickedFriends by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isOnline by remember { mutableStateOf(false) }
    var rooms by remember { mutableStateOf<List<BlackjackRoom>>(emptyList()) }
    var activeRoomId by remember { mutableStateOf<String?>(null) }
    var activeRoom by remember { mutableStateOf<BlackjackRoom?>(null) }
    var localMatch by remember {
        mutableStateOf(BlackjackEngine.newMatch(listOf(who), deckCount = 2))
    }
    var lastSoundSeq by remember { mutableIntStateOf(-1) }
    var busyCreate by remember { mutableStateOf(false) }

    val tablePlayers = remember(who, pickedFriends) {
        (listOf(who) + ORDER.filter { it != who && it in pickedFriends }).take(BlackjackEngine.MAX_PLAYERS)
    }

    val currentMatch = if (isOnline) activeRoom?.match ?: localMatch else localMatch
    val canControlDealer = !isOnline || activeRoom?.host == who

    // Listen to open tables on Firestore "blackjack"
    DisposableEffect(onlineReady) {
        val stop = if (onlineReady) {
            GamesCloud.listenCollection(BLACKJACK_COLLECTION) { docs ->
                val now = System.currentTimeMillis()
                rooms = docs.mapNotNull { (id, d) -> roomFromDoc(id, d) }
                    .filter { it.status != "closed" && now - it.updatedAt < 45 * 60_000L }
                    .sortedByDescending { it.updatedAt }
            }
        } else {
            ({})
        }
        onDispose { stop() }
    }

    LaunchedEffect(LiveNav.blackjackRoomId) {
        val target = LiveNav.blackjackRoomId ?: return@LaunchedEffect
        LiveNav.blackjackRoomId = null
        isOnline = true
        activeRoomId = target
        menuOpen = false
        view = BlackjackView.PLAY
    }

    // Listen to active online table
    DisposableEffect(isOnline, activeRoomId, onlineReady) {
        val rid = activeRoomId
        if (!isOnline || rid.isNullOrBlank() || !onlineReady) {
            onDispose { }
        } else {
            Live.setRoom("bj_$rid")
            val stop = GamesCloud.listenDocument(BLACKJACK_COLLECTION, rid) { d ->
                if (d != null) {
                    roomFromDoc(rid, d)?.let { r ->
                        activeRoom = r
                    }
                }
            }
            onDispose {
                stop()
                Live.setRoom("")
            }
        }
    }

    fun pushMatch(next: BlackjackEngine.Match) {
        if (isOnline) {
            val rid = activeRoomId ?: return
            val host = activeRoom?.host ?: who
            activeRoom = activeRoom?.copy(match = next, updatedAt = System.currentTimeMillis())
            val status = if (next.phase == BlackjackEngine.Phase.ROUND_OVER) "done" else "open"
            GamesCloud.setDocument(
                BLACKJACK_COLLECTION,
                rid,
                BlackjackEngine.toFirestoreMap(next, host = host, status = status, at = System.currentTimeMillis()),
            )
        } else {
            localMatch = next
        }
    }

    // Animate dealer flip & draw step-by-step
    LaunchedEffect(
        currentMatch.phase,
        currentMatch.dealerHand.size,
        currentMatch.lastActionSeq,
        canControlDealer,
        activeRoomId,
    ) {
        if (view == BlackjackView.PLAY && currentMatch.phase == BlackjackEngine.Phase.DEALER && canControlDealer) {
            delay(460)
            pushMatch(BlackjackEngine.dealerStep(currentMatch))
        }
    }

    // Trigger MemeAudio cleanly once per action sequence
    LaunchedEffect(currentMatch.lastActionSeq, currentMatch.lastEvent, currentMatch.phase) {
        if (view != BlackjackView.PLAY) return@LaunchedEffect
        if (currentMatch.lastActionSeq == lastSoundSeq) return@LaunchedEffect
        lastSoundSeq = currentMatch.lastActionSeq
        val ev = currentMatch.lastEvent
        when {
            ev == "BUST" || ev == "BLACKJACK" || ev == "DEALER BLACKJACK" -> {
                MemeAudio.playTrigger("boom")
            }
            currentMatch.phase == BlackjackEngine.Phase.ROUND_OVER -> {
                val anyBj = currentMatch.seats.any { s -> s.hands.any { it.outcome == BlackjackEngine.Outcome.BLACKJACK } }
                val anyWin = currentMatch.seats.any { s -> s.hands.any { it.outcome == BlackjackEngine.Outcome.WIN } }
                val anyBust = currentMatch.seats.any { s -> s.hands.any { it.outcome == BlackjackEngine.Outcome.BUST } }
                when {
                    anyBj -> MemeAudio.playTrigger("boom")
                    anyWin -> MemeAudio.playTrigger("win")
                    anyBust -> MemeAudio.playTrigger("boom")
                }
            }
        }
    }

    fun leaveToSetup() {
        menuOpen = false
        view = BlackjackView.SETUP
        isOnline = false
        activeRoomId = null
        activeRoom = null
        Live.setRoom("")
    }

    BackHandler {
        when {
            menuOpen -> menuOpen = false
            view == BlackjackView.PLAY -> menuOpen = true
            else -> onBack()
        }
    }

    if (view == BlackjackView.SETUP) {
        val playersList = ORDER.filter { it != who }.map { seat ->
            Choice(seat, seat in pickedFriends) {
                pickedFriends = if (seat in pickedFriends) pickedFriends - seat else pickedFriends + seat
            }
        }

        val modesList = listOf(
            Choice("CLASSIC", true) {},
        )
        val settingsList = listOf(
            Choice("2-DECK", deckCount == 2) { deckCount = 2 },
            Choice("1-DECK", deckCount == 1) { deckCount = 1 },
        )

        val setupRooms = rooms.map { r ->
            val hostName = PLAYER_NAMES[r.host] ?: r.host
            SetupRoom(
                text = "$hostName  ${r.playersText()}  R${r.match.roundNumber}",
                action = "JOIN",
                onOpen = {
                    isOnline = true
                    activeRoomId = r.id
                    activeRoom = r
                    lastSoundSeq = r.match.lastActionSeq
                    menuOpen = false
                    view = BlackjackView.PLAY
                },
            )
        }

        val note = when {
            busyCreate -> "Opening table..."
            !onlineReady -> "Sign in for online tables"
            tablePlayers.size > 1 -> "${tablePlayers.size} players vs Dealer"
            else -> "Start with 500 chips, Blackjack pays 3:2"
        }

        SetupPoster(
            who = who,
            word = "BLACKJACK",
            players = playersList,
            modes = modesList,
            settings = settingsList,
            versusLabel = "with",
            opponentHeader = "versus the",
            opponentText = "DEALER",
            onBack = onBack,
            offline = {
                isOnline = false
                activeRoomId = null
                activeRoom = null
                val fresh = BlackjackEngine.newMatch(tablePlayers, deckCount = deckCount)
                localMatch = fresh
                lastSoundSeq = fresh.lastActionSeq
                menuOpen = false
                view = BlackjackView.PLAY
            },
            online = {
                if (!onlineReady) {
                    onRequestAuth()
                } else if (!busyCreate) {
                    busyCreate = true
                    val rid = "bj_${System.currentTimeMillis()}"
                    val fresh = BlackjackEngine.newMatch(tablePlayers, deckCount = deckCount)
                    val data = BlackjackEngine.toFirestoreMap(
                        fresh,
                        host = who,
                        status = "open",
                        at = System.currentTimeMillis(),
                    )
                    GamesCloud.setDocument(BLACKJACK_COLLECTION, rid, data) { err ->
                        busyCreate = false
                        if (err == null) {
                            Live.notifyMatchStart(tablePlayers, who, "Blackjack", rid)
                            isOnline = true
                            activeRoomId = rid
                            activeRoom = BlackjackRoom(rid, who, "open", System.currentTimeMillis(), fresh)
                            lastSoundSeq = fresh.lastActionSeq
                            menuOpen = false
                            view = BlackjackView.PLAY
                        }
                    }
                }
            },
            note = note,
            rooms = setupRooms,
            look = OrangeLook,
        )
        return
    }

    // ---- In-Play Table (Strictly Brand.kt 4 colors, no title, no nav arrows, bare text on ground) ----
    val m = currentMatch
    val activeSeat = m.activeSeat
    val activeSeatName = activeSeat?.name
    val isMyTurn = !isOnline || activeSeatName == who

    Box(
        Modifier
            .fillMaxSize()
            .background(Brand.Charcoal)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Minimal top bar: round + shoe count + MENU pill (no game title, no arrows)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText("R${m.roundNumber}", style = brandType(900, 14.sp, Brand.Orange), maxLines = 1)
                    BasicText(
                        "${m.shoe.size}/${m.totalShoeCards}",
                        style = brandType(700, 13.sp, Brand.White),
                        maxLines = 1,
                    )
                    if (isOnline) {
                        BasicText("LIVE", style = brandType(900, 13.sp, Brand.Orange), maxLines = 1)
                    }
                }
                BrandPill("MENU", fill = Brand.Black, ink = Brand.White) {
                    menuOpen = true
                }
            }

            // Scrollable table center on short screens
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceEvenly,
            ) {
                // Dealer section
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val dealerLabel = when {
                        m.dealerHand.isEmpty() -> "DEALER"
                        !m.dealerRevealed -> {
                            val up = BlackjackEngine.evaluateCards(m.dealerHand.take(1))
                            "DEALER  ${up.total}"
                        }
                        else -> {
                            val dv = BlackjackEngine.evaluateCards(m.dealerHand)
                            when {
                                dv.isNaturalBlackjack -> "DEALER  BJ"
                                dv.isBust -> "DEALER  BUST"
                                dv.isSoft -> "DEALER  SOFT ${dv.total}"
                                else -> "DEALER  ${dv.total}"
                            }
                        }
                    }
                    BasicText(
                        dealerLabel,
                        style = brandType(
                            900,
                            14.sp,
                            if (m.phase == BlackjackEngine.Phase.DEALER) Brand.Orange else Brand.White,
                        ),
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(10.dp))
                    if (m.dealerHand.isEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CardBack(width = 64.dp, height = 92.dp)
                            CardBack(width = 64.dp, height = 92.dp)
                        }
                    } else {
                        CardRow(
                            cards = m.dealerHand,
                            hideSecond = !m.dealerRevealed,
                            cardWidth = 66.dp,
                            cardHeight = 96.dp,
                            overlap = 26.dp,
                        )
                    }
                }

                // Event hero word directly on the table ground
                val eventColor = when (m.lastEvent) {
                    "BLACKJACK", "YOU WIN", "DEALER BUST", "BUST", "DEALER BLACKJACK", "21" -> Brand.Orange
                    else -> Brand.White
                }
                BasicText(
                    m.lastEvent.ifBlank { "BLACKJACK" },
                    Modifier.padding(vertical = 6.dp),
                    style = brandType(900, 32.sp, eventColor),
                    maxLines = 1,
                    softWrap = false,
                )

                // Player seats
                if (m.seats.size == 1) {
                    SingleSeatView(
                        seat = m.seats[0],
                        phase = m.phase,
                        activeHandIdx = m.activeHandIdx,
                        roomKey = "$activeRoomId|${activeRoom?.id ?: ""}",
                    )
                } else {
                    Column(
                        Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        m.seats.forEachIndexed { seatIdx, seat ->
                            val isActiveSeat = (m.phase == BlackjackEngine.Phase.PLAYING || m.phase == BlackjackEngine.Phase.BETTING) &&
                                seatIdx == m.activeSeatIdx
                            MultiSeatView(
                                seat = seat,
                                isActiveSeat = isActiveSeat,
                                activeHandIdx = m.activeHandIdx,
                                phase = m.phase,
                                onTapSeat = {
                                    if (m.phase == BlackjackEngine.Phase.BETTING && (!isOnline || seat.name == who)) {
                                        if (seat.bankroll > 0) {
                                            haptic.performHapticFeedback(Hx.tick)
                                            pushMatch(m.copy(activeSeatIdx = seatIdx))
                                        }
                                    }
                                },
                                key = "seat_${seat.name}|$activeRoomId|${activeRoom?.id ?: ""}",
                            )
                        }
                    }
                }
            }

            // Bottom action dock — strictly rounded pills, bare labels
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (m.phase) {
                    BlackjackEngine.Phase.BETTING -> {
                        val betIdx = m.activeSeatIdx.coerceIn(0, (m.seats.size - 1).coerceAtLeast(0))
                        val seat = m.seats[betIdx]
                        val displaySeat = PLAYER_NAMES[seat.name] ?: seat.name
                        val isLastUnlocked = m.seats.withIndex().count { (i, s) -> i != betIdx && s.bankroll > 0 && !s.betLocked } == 0
                        val canActBet = !isOnline || seat.name == who

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                "$displaySeat  ${seat.bankroll} CHIPS",
                                style = brandType(900, 14.sp, Brand.Orange),
                                maxLines = 1,
                            )
                            BasicText(
                                "BET ${seat.pendingBet}",
                                style = brandType(900, 22.sp, Brand.White),
                                maxLines = 1,
                            )
                        }

                        if (seat.bankroll <= 0) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                BrandPill("REBUY 500", fill = Brand.Orange, ink = Brand.Black) {
                                    haptic.performHapticFeedback(Hx.open)
                                    pushMatch(BlackjackEngine.rebuy(m, betIdx))
                                }
                                if (m.seats.any { it.bankroll > 0 }) {
                                    BrandPill("DEAL", fill = Brand.Black, ink = Brand.White) {
                                        haptic.performHapticFeedback(Hx.open)
                                        pushMatch(BlackjackEngine.deal(m))
                                    }
                                }
                            }
                        } else if (!canActBet) {
                            BasicText(
                                "Waiting for $displaySeat to bet",
                                style = brandType(500, 14.sp, Brand.White),
                                maxLines = 1,
                            )
                        } else {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                BlackjackEngine.BET_CHIPS.forEach { chip ->
                                    val enabled = seat.pendingBet + chip <= seat.bankroll
                                    BrandPill(
                                        "$chip",
                                        fill = if (enabled) Brand.Black else Brand.White,
                                        ink = if (enabled) Brand.White else Brand.Black,
                                    ) {
                                        if (enabled) {
                                            haptic.performHapticFeedback(Hx.tick)
                                            pushMatch(BlackjackEngine.addBet(m, betIdx, chip))
                                        }
                                    }
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BrandPill("CLEAR", fill = Brand.Black, ink = Brand.White) {
                                    haptic.performHapticFeedback(Hx.tick)
                                    pushMatch(BlackjackEngine.clearBet(m, betIdx))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    BrandPill("ALL IN", fill = Brand.Black, ink = Brand.White) {
                                        haptic.performHapticFeedback(Hx.open)
                                        pushMatch(BlackjackEngine.setPendingBet(m, betIdx, seat.bankroll))
                                    }
                                    if (m.seats.size > 1 && !isLastUnlocked) {
                                        BrandPill("LOCK", fill = Brand.Orange, ink = Brand.Black) {
                                            haptic.performHapticFeedback(Hx.open)
                                            pushMatch(BlackjackEngine.lockBet(m, betIdx))
                                        }
                                    } else {
                                        BrandPill("DEAL", fill = Brand.Orange, ink = Brand.Black) {
                                            haptic.performHapticFeedback(Hx.open)
                                            pushMatch(BlackjackEngine.deal(m))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    BlackjackEngine.Phase.PLAYING -> {
                        val turnName = activeSeat?.let { PLAYER_NAMES[it.name] ?: it.name } ?: ""
                        if (!isMyTurn) {
                            BasicText(
                                "Waiting for $turnName",
                                style = brandType(700, 14.sp, Brand.White),
                                maxLines = 1,
                            )
                        } else {
                            val canDbl = BlackjackEngine.canDouble(m)
                            val canSpl = BlackjackEngine.canSplit(m)
                            if (canDbl || canSpl) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    if (canDbl) {
                                        BrandPill(
                                            "DOUBLE",
                                            Modifier.weight(1f),
                                            fill = Brand.White,
                                            ink = Brand.Black,
                                        ) {
                                            haptic.performHapticFeedback(Hx.open)
                                            pushMatch(BlackjackEngine.doubleDown(m))
                                        }
                                    }
                                    if (canSpl) {
                                        BrandPill(
                                            "SPLIT",
                                            Modifier.weight(1f),
                                            fill = Brand.White,
                                            ink = Brand.Black,
                                        ) {
                                            haptic.performHapticFeedback(Hx.open)
                                            pushMatch(BlackjackEngine.split(m))
                                        }
                                    }
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                BrandPill(
                                    "HIT",
                                    Modifier.weight(1f),
                                    fill = Brand.Orange,
                                    ink = Brand.Black,
                                ) {
                                    if (BlackjackEngine.canHit(m)) {
                                        haptic.performHapticFeedback(Hx.tick)
                                        pushMatch(BlackjackEngine.hit(m))
                                    }
                                }
                                BrandPill(
                                    "STAND",
                                    Modifier.weight(1f),
                                    fill = Brand.Black,
                                    ink = Brand.White,
                                ) {
                                    if (BlackjackEngine.canStand(m)) {
                                        haptic.performHapticFeedback(Hx.land)
                                        pushMatch(BlackjackEngine.stand(m))
                                    }
                                }
                            }
                        }
                    }

                    BlackjackEngine.Phase.DEALER -> {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            BasicText("DEALER DRAWING", style = brandType(900, 14.sp, Brand.White), maxLines = 1)
                        }
                    }

                    BlackjackEngine.Phase.ROUND_OVER -> {
                        val brokeIdx = m.seats.indexOfFirst { it.bankroll <= 0 }
                        if (m.roundSummary.isNotBlank()) {
                            BasicText(
                                m.roundSummary,
                                style = brandType(700, 13.sp, Brand.White),
                                maxLines = 1,
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (brokeIdx >= 0) {
                                BrandPill("REBUY 500", fill = Brand.White, ink = Brand.Black) {
                                    haptic.performHapticFeedback(Hx.open)
                                    pushMatch(BlackjackEngine.rebuy(m, brokeIdx))
                                }
                            }
                            BrandPill(
                                "NEXT HAND",
                                Modifier.weight(1f),
                                fill = Brand.Orange,
                                ink = Brand.Black,
                            ) {
                                haptic.performHapticFeedback(Hx.open)
                                pushMatch(BlackjackEngine.nextRound(m))
                            }
                        }
                    }
                }
            }
        }

        // Online reactions overlay (bound to RTDB reactions/bj_<roomId>)
        val rid = activeRoomId
        if (isOnline && !rid.isNullOrBlank()) {
            LiveReactionsHost(
                roomKey = "bj_$rid",
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 56.dp, end = 24.dp),
            )
        }

        // Menu overlay (no translucency, pure Brand.Black ground)
        if (menuOpen) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brand.Black)
                    .pointerInput(activeRoomId, activeRoom?.id, menuOpen) {
                        detectTapGestures { }
                    }
                    .padding(horizontal = 24.dp, vertical = 32.dp),
            ) {
                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BasicText("PAUSED", style = brandType(900, 40.sp, Brand.White), maxLines = 1)
                        BasicText(
                            "${m.deckCount}-deck shoe  ${m.shoe.size} cards left",
                            style = brandType(500, 14.sp, Brand.White),
                            maxLines = 1,
                        )
                    }
                    Column(
                        Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        BrandPill("RESUME", Modifier.fillMaxWidth(), fill = Brand.Orange, ink = Brand.Black) {
                            menuOpen = false
                        }
                        if (!isOnline || activeRoom?.host == who) {
                            BrandPill("NEW SHOE", Modifier.fillMaxWidth(), fill = Brand.Charcoal, ink = Brand.White) {
                                menuOpen = false
                                val fresh = BlackjackEngine.newMatch(m.players, deckCount = m.deckCount)
                                pushMatch(fresh)
                            }
                        }
                        BrandPill("LEAVE", Modifier.fillMaxWidth(), fill = Brand.White, ink = Brand.Black) {
                            leaveToSetup()
                        }
                    }
                }
            }
        }
    }
}

private fun BlackjackRoom.playersText(): String =
    "${match.players.size}P"

@Composable
private fun SingleSeatView(
    seat: BlackjackEngine.Seat,
    phase: BlackjackEngine.Phase,
    activeHandIdx: Int,
    roomKey: String,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val displayName = PLAYER_NAMES[seat.name] ?: seat.name
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                "$displayName +",
                style = brandType(900, 14.sp, if (phase == BlackjackEngine.Phase.PLAYING) Brand.Orange else Brand.White),
                maxLines = 1,
            )
            BasicText(
                "${seat.bankroll} CHIPS",
                style = brandType(700, 13.sp, Brand.White),
                maxLines = 1,
            )
        }

        if (seat.hands.isEmpty()) {
            BasicText(
                "BET ${seat.pendingBet}",
                style = brandType(900, 52.sp, Brand.White),
                maxLines = 1,
            )
        } else {
            val isSplit = seat.hands.size > 1
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.Top,
            ) {
                seat.hands.forEachIndexed { hIdx, hand ->
                    val active = phase == BlackjackEngine.Phase.PLAYING && hIdx == activeHandIdx
                    HandBlock(
                        hand = hand,
                        active = active,
                        compact = isSplit,
                        roomKey = "$roomKey|$hIdx",
                    )
                }
            }
        }
    }
}

@Composable
private fun MultiSeatView(
    seat: BlackjackEngine.Seat,
    isActiveSeat: Boolean,
    activeHandIdx: Int,
    phase: BlackjackEngine.Phase,
    onTapSeat: () -> Unit,
    key: String,
) {
    val name = PLAYER_NAMES[seat.name] ?: seat.name
    Column(
        Modifier
            .fillMaxWidth()
            .pointerInput(key, phase, seat.bankroll) {
                detectTapGestures { onTapSeat() }
            }
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                if (isActiveSeat) "$name +" else name,
                style = brandType(900, 16.sp, if (isActiveSeat) Brand.Orange else Brand.White),
                maxLines = 1,
            )
            val rightText = when {
                phase == BlackjackEngine.Phase.BETTING -> "BET ${seat.pendingBet}  ${seat.bankroll}"
                phase == BlackjackEngine.Phase.ROUND_OVER -> {
                    val delta = if (seat.lastNet > 0) "+${seat.lastNet}" else "${seat.lastNet}"
                    "$delta  ${seat.bankroll}"
                }
                else -> "${seat.bankroll}"
            }
            BasicText(
                rightText,
                style = brandType(700, 13.sp, if (seat.lastNet > 0 && phase == BlackjackEngine.Phase.ROUND_OVER) Brand.Orange else Brand.White),
                maxLines = 1,
            )
        }
        if (seat.hands.isNotEmpty()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                seat.hands.forEachIndexed { hIdx, hand ->
                    val active = phase == BlackjackEngine.Phase.PLAYING && isActiveSeat && hIdx == activeHandIdx
                    HandBlock(
                        hand = hand,
                        active = active,
                        compact = true,
                        roomKey = "$key|$hIdx",
                    )
                }
            }
        }
    }
}

@Composable
private fun HandBlock(
    hand: BlackjackEngine.Hand,
    active: Boolean,
    compact: Boolean,
    roomKey: String,
) {
    val v = BlackjackEngine.evaluateHand(hand)
    val label = when {
        hand.outcome != BlackjackEngine.Outcome.NONE -> {
            when (hand.outcome) {
                BlackjackEngine.Outcome.BLACKJACK -> "BJ +${hand.net}"
                BlackjackEngine.Outcome.WIN -> "WIN +${hand.net}"
                BlackjackEngine.Outcome.PUSH -> "PUSH"
                BlackjackEngine.Outcome.BUST -> "BUST"
                BlackjackEngine.Outcome.LOSE -> "LOSE"
                BlackjackEngine.Outcome.NONE -> ""
            }
        }
        v.isNaturalBlackjack -> "BLACKJACK"
        v.isBust -> "BUST ${v.total}"
        v.isSoft && hand.cards.size >= 2 -> "SOFT ${v.total}"
        else -> "${v.total}"
    }
    val labelColor = when {
        active -> Brand.Orange
        hand.outcome == BlackjackEngine.Outcome.BLACKJACK || hand.outcome == BlackjackEngine.Outcome.WIN || hand.outcome == BlackjackEngine.Outcome.BUST -> Brand.Orange
        else -> Brand.White
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CardRow(
            cards = hand.cards,
            hideSecond = false,
            cardWidth = if (compact) 52.dp else 68.dp,
            cardHeight = if (compact) 74.dp else 98.dp,
            overlap = if (compact) 20.dp else 26.dp,
            key = roomKey,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(label, style = brandType(900, if (compact) 13.sp else 16.sp, labelColor), maxLines = 1)
            BasicText(
                if (hand.doubled) "2X ${hand.bet}" else "${hand.bet}",
                style = brandType(700, 12.sp, Brand.White),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CardRow(
    cards: List<BlackjackEngine.Card>,
    hideSecond: Boolean,
    cardWidth: Dp,
    cardHeight: Dp,
    overlap: Dp,
    key: String = "",
) {
    if (cards.isEmpty()) return
    val totalWidth = cardWidth + overlap * (cards.size - 1)
    Box(Modifier.width(totalWidth).height(cardHeight)) {
        cards.forEachIndexed { i, card ->
            val hidden = hideSecond && i == 1
            Box(Modifier.offset(x = overlap * i)) {
                if (hidden) {
                    CardBack(cardWidth, cardHeight)
                } else {
                    PlayingCardFace(card, cardWidth, cardHeight, key = "$key|${card.encode()}|$i")
                }
            }
        }
    }
}

/**
 * Crisp neo-brutalist playing card face:
 * Brand.White face, Brand.Black spades/clubs, Brand.Orange hearts/diamonds.
 * Zero gradients, zero shadows.
 */
@Composable
private fun PlayingCardFace(
    card: BlackjackEngine.Card,
    width: Dp,
    height: Dp,
    key: String = "",
) {
    val ink = if (card.suit.isOrange) Brand.Orange else Brand.Black
    val corner = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .size(width, height)
            .clip(corner)
            .background(Brand.White)
            .border(2.dp, Brand.Black, corner)
            .padding(horizontal = 5.dp, vertical = 4.dp),
    ) {
        Column(
            Modifier.align(Alignment.TopStart),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BasicText(
                card.rank.label,
                style = brandType(900, if (width < 58.dp) 12.sp else 15.sp, ink),
                maxLines = 1,
                softWrap = false,
            )
            SuitCanvas(
                suit = card.suit,
                color = ink,
                modifier = Modifier.size(if (width < 58.dp) 9.dp else 11.dp),
            )
        }
        SuitCanvas(
            suit = card.suit,
            color = ink,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(top = 6.dp)
                .size(if (width < 58.dp) 22.dp else 28.dp),
        )
        BasicText(
            card.rank.label,
            Modifier.align(Alignment.BottomEnd),
            style = brandType(900, if (width < 58.dp) 10.sp else 12.sp, ink),
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Neo-brutalist card back:
 * Brand.White frame, Brand.Charcoal inner field, geometric Brand.Orange diamond lattice.
 */
@Composable
private fun CardBack(width: Dp, height: Dp) {
    val corner = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .size(width, height)
            .clip(corner)
            .background(Brand.White)
            .border(2.dp, Brand.Black, corner)
            .padding(5.dp),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            drawRoundRect(color = Brand.Charcoal, cornerRadius = r)
            val cols = 3
            val rows = 4
            val cw = size.width / cols
            val ch = size.height / rows
            for (row in 0 until rows) {
                for (col in 0 until cols) {
                    val cx = col * cw + cw / 2f
                    val cy = row * ch + ch / 2f
                    val dx = cw * 0.34f
                    val dy = ch * 0.34f
                    val p = Path().apply {
                        moveTo(cx, cy - dy)
                        lineTo(cx + dx, cy)
                        lineTo(cx, cy + dy)
                        lineTo(cx - dx, cy)
                        close()
                    }
                    drawPath(p, color = if ((row + col) % 2 == 0) Brand.Orange else Brand.Black)
                }
            }
            drawRoundRect(color = Brand.Black, cornerRadius = r, style = Stroke(width = 1.5.dp.toPx()))
        }
    }
}

@Composable
private fun SuitCanvas(
    suit: BlackjackEngine.Suit,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        when (suit) {
            BlackjackEngine.Suit.SPADES -> drawSpade(color)
            BlackjackEngine.Suit.HEARTS -> drawHeart(color)
            BlackjackEngine.Suit.DIAMONDS -> drawDiamond(color)
            BlackjackEngine.Suit.CLUBS -> drawClub(color)
        }
    }
}

private fun DrawScope.drawDiamond(color: Color) {
    val w = size.width
    val h = size.height
    val p = Path().apply {
        moveTo(w * 0.5f, h * 0.04f)
        lineTo(w * 0.92f, h * 0.5f)
        lineTo(w * 0.5f, h * 0.96f)
        lineTo(w * 0.08f, h * 0.5f)
        close()
    }
    drawPath(p, color)
}

private fun DrawScope.drawHeart(color: Color) {
    val w = size.width
    val h = size.height
    val p = Path().apply {
        moveTo(w * 0.5f, h * 0.92f)
        cubicTo(w * 0.04f, h * 0.62f, w * 0.02f, h * 0.16f, w * 0.28f, h * 0.12f)
        cubicTo(w * 0.41f, h * 0.10f, w * 0.48f, h * 0.22f, w * 0.5f, h * 0.29f)
        cubicTo(w * 0.52f, h * 0.22f, w * 0.59f, h * 0.10f, w * 0.72f, h * 0.12f)
        cubicTo(w * 0.98f, h * 0.16f, w * 0.96f, h * 0.62f, w * 0.5f, h * 0.92f)
        close()
    }
    drawPath(p, color)
}

private fun DrawScope.drawSpade(color: Color) {
    val w = size.width
    val h = size.height
    val p = Path().apply {
        moveTo(w * 0.5f, h * 0.05f)
        cubicTo(w * 0.96f, h * 0.36f, w * 0.98f, h * 0.74f, w * 0.71f, h * 0.76f)
        cubicTo(w * 0.60f, h * 0.77f, w * 0.54f, h * 0.70f, w * 0.52f, h * 0.64f)
        lineTo(w * 0.62f, h * 0.95f)
        lineTo(w * 0.38f, h * 0.95f)
        lineTo(w * 0.48f, h * 0.64f)
        cubicTo(w * 0.46f, h * 0.70f, w * 0.40f, h * 0.77f, w * 0.29f, h * 0.76f)
        cubicTo(w * 0.02f, h * 0.74f, w * 0.04f, h * 0.36f, w * 0.5f, h * 0.05f)
        close()
    }
    drawPath(p, color)
}

private fun DrawScope.drawClub(color: Color) {
    val w = size.width
    val h = size.height
    val r = w * 0.22f
    drawCircle(color, radius = r, center = Offset(w * 0.5f, h * 0.26f))
    drawCircle(color, radius = r, center = Offset(w * 0.28f, h * 0.54f))
    drawCircle(color, radius = r, center = Offset(w * 0.72f, h * 0.54f))
    val stem = Path().apply {
        moveTo(w * 0.45f, h * 0.54f)
        lineTo(w * 0.55f, h * 0.54f)
        lineTo(w * 0.63f, h * 0.95f)
        lineTo(w * 0.37f, h * 0.95f)
        close()
    }
    drawPath(stem, color)
}
