package app.taiga.games

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.random.Random
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val LudoSecondaryPill = Color(0xFF2E2E2E)
private val LudoMutedInk = Color(0xFF767676)

/** An online game: which room, and who is holding this phone. */
class LudoOnline(val id: String, val me: String)

@Composable
fun LudoPlayScreen(
    who: String?,
    repo: MatchRepo?,
    online: LudoOnline? = null,
    tightMode: Boolean = false,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val store = remember(ctx) { LudoSaveStore(ctx) }
    val localBase = if (tightMode) LudoRules.TIGHT else LudoRules.STANDARD
    val order = LudoRules.STANDARD.turnOrder
    // online, the board is turned so that your own side is at the bottom right
    val turns = if (online == null || online.me !in order) 0 else (2 - order.indexOf(online.me) + 4) % 4
    var state by remember(store, tightMode) {
        mutableStateOf(
            if (online != null) LudoEngine.newGame()
            else store.load()?.takeIf { it.rulesetId.startsWith(localBase.id) } ?: LudoEngine.newGame(localBase, starter = localBase.turnOrder.random()),
        )
    }
    var announcement by remember(store) {
        mutableStateOf(
            if (online != null) "Opening the game."
            else if (state.revision > 0) "Picked up where the last game stopped. New game is in menu."
            else "Four players. One phone. Pass it after every turn.",
        )
    }
    // while the die tumbles or a token walks, the screen takes no input
    var busy by remember { mutableStateOf(false) }
    var tumbling by remember { mutableStateOf(false) }
    var face by remember { mutableStateOf<Int?>(null) }      // what the die shows
    var spin by remember { mutableStateOf(0f) }
    var mover by remember { mutableStateOf<Mover?>(null) }   // the token being walked along its path
    var menuOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // what happened this sitting, kept for the match record, and whether it has been logged
    val log = remember { mutableListOf<MatchEvent>() }
    var logged by remember { mutableStateOf(false) }
    // online: a move sent and not yet seen back, the room as last read, hands and messages
    var sending by remember { mutableStateOf(false) }
    var doc by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var ready by remember { mutableStateOf(online == null) }
    var liveSig by remember { mutableStateOf<Live.LudoSignal?>(null) }
    val pops = remember { mutableStateMapOf<String, String>() }
    val chat = remember { mutableStateListOf<Pair<String, String>>() }
    // starting over mid-game asks twice, so a stray tap does not throw the game away
    var sure by remember { mutableStateOf(false) }
    LaunchedEffect(sure) { if (sure) { delay(3000); sure = false } }
    LaunchedEffect(sending) { if (sending) { delay(7000); sending = false } }
    BackHandler {
        if (menuOpen) menuOpen = false else onBack()
    }
    LaunchedEffect(state) { if (online == null) store.save(state) }

    val current = state.player(state.currentPlayerId)
    val legal = remember(state) { LudoEngine.legalMoves(state) }
    val mine = online == null || online.me == state.currentPlayerId

    fun note(before: LudoState, events: List<LudoEvent>, after: LudoState) {
        log += LudoLog.entries(before, events, after, log)
    }

    fun said(events: List<LudoEvent>): String {
        val roll = events.filterIsInstance<LudoEvent.DieRolled>().firstOrNull()
        val rest = events.filter { it !is LudoEvent.DieRolled && it !is LudoEvent.TurnPassed && it !is LudoEvent.TokenMoved && it !is LudoEvent.TokenEntered }
        val turn = events.filterIsInstance<LudoEvent.TurnPassed>().firstOrNull()
        return buildList {
            if (roll != null) add("${roll.playerId} rolled ${roll.value}.")
            rest.forEach { add(eventCopy(it)) }
            if (roll == null && rest.isEmpty()) add(events.filterIsInstance<LudoEvent.TokenMoved>().firstOrNull()?.let { "${it.playerId} moved a token." } ?: "Move complete.")
            if (turn != null) add("${turn.toPlayerId}'s turn.")
        }.joinToString(" ")
    }

    /** One move played out on this phone: tumble for someone else's roll, walk, and the buzz of what happened. */
    suspend fun playOut(events: List<LudoEvent>, rolledHere: Boolean) {
        for (e in events) when (e) {
            is LudoEvent.DieRolled -> if (!rolledHere) {
                tumbling = true
                repeat(8) { face = Random.nextInt(1, 7); spin += 80f + Random.nextInt(0, 70); if (it % 2 == 0) haptic.performHapticFeedback(Hx.tick); delay(70) }
                face = e.value
                spin = Math.ceil(spin / 360.0).toFloat() * 360f
                tumbling = false
                haptic.performHapticFeedback(Hx.land)
                delay(260)
            }
            is LudoEvent.TokenMoved -> { walk(e, e.tokenId, turns, { haptic.performHapticFeedback(Hx.tick) }) { mover = it } }
            is LudoEvent.TokenCaptured -> {
                haptic.performHapticFeedback(Hx.hit)
                MemeAudio.playTrigger("capture")
            }
            is LudoEvent.TokenFinished -> haptic.performHapticFeedback(Hx.open)
            is LudoEvent.NoLegalMove -> haptic.performHapticFeedback(Hx.deny)
            is LudoEvent.SixesForfeit -> MemeAudio.playTrigger("forfeit")
            is LudoEvent.GameCompleted -> MemeAudio.playTrigger("win")
            else -> {}
        }
    }

    /** Nothing to choose: one token can move, or the ones that can are all on the same square. */
    fun forcedMove(st: LudoState): String? {
        val options = LudoEngine.legalMoves(st)
        val squares = st.player(st.currentPlayerId)?.tokens?.filter { it.id in options }?.map { it.position }?.toSet().orEmpty()
        return if (options.isNotEmpty() && squares.size == 1) options.sorted().first() else null
    }

    fun sendMove(tokenId: String) {
        val o = online ?: return
        val me = o.me
        sending = true
        Live.publishLudo(o.id, "moving", state.die ?: 0, tokenId)
        LudoLive.act(o.id, me, { st -> LudoCommand.MoveToken(me, tokenId, commandId(st, "move"), st.revision) }) { ok ->
            Live.clearLudo(o.id)
            if (!ok) { sending = false; announcement = "That did not go through. Try again." }
        }
    }

    // online: the room is the game. Every change is played back here, in order, then shown.
    val inbox = remember { Channel<Map<String, Any?>>(Channel.UNLIMITED) }
    LaunchedEffect(online?.id) {
        Live.setRoom(online?.id ?: "")
    }
    DisposableEffect(online?.id) {
        val off: () -> Unit = if (online != null) LudoLive.listen(online.id) { inbox.trySend(it) } else ({})
        val offLive: () -> Unit = if (online != null) Live.listenLudo(online.id) { liveSig = it } else ({})
        val since = System.currentTimeMillis()
        val offTalk: () -> Unit = if (online != null) LudoLive.listenTalk(online.id, since) { t ->
            val from = t["from"] as? String ?: return@listenTalk
            val v = t["v"] as? String ?: return@listenTalk
            if (t["kind"] == "hand") {
                val key = "$v@${t["at"]}"
                pops[from] = key
                if (from != online.me) haptic.performHapticFeedback(Hx.tick)
                scope.launch { delay(3200); if (pops[from] == key) pops.remove(from) }
            } else {
                chat += from to v
                if (chat.size > 3) chat.removeAt(0)
            }
        } else ({})
        onDispose {
            off()
            offLive()
            offTalk()
            if (online != null) Live.clearLudo(online.id)
        }
    }
    var shownRev by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(online?.id) {
        if (online == null) return@LaunchedEffect
        for (m in inbox) {
            doc = m
            val st = LudoStateCodec.decode(m["state"] as? String ?: "") ?: continue
            val rev = LudoLive.num(m["rev"])
            if (rev <= shownRev) continue
            val events = LudoLive.names(m["ev"]).mapNotNull(::decodeEv)
            if (shownRev >= 0 && rev == shownRev + 1 && events.isNotEmpty()) {
                busy = true
                playOut(events, rolledHere = m["actor"] == online.me)
                mover = null
                state = st
                announcement = said(events)
                busy = false
            } else {
                state = st
                if (shownRev < 0) announcement = if (st.phase == LudoPhase.COMPLETE) "The game is over." else "${st.currentPlayerId}'s turn."
            }
            shownRev = rev
            ready = true
            sending = false
            if (st.phase == LudoPhase.AWAIT_MOVE && st.currentPlayerId == online.me) {
                val forced = forcedMove(st)
                if (forced != null) { announcement = "Only one move. Played for you."; delay(450); sendMove(forced) }
            }
        }
    }
    // online: every player's phone files the result under the room's number, so only the first write lands
    LaunchedEffect(state.phase, doc) {
        val d = doc
        if (online != null && d != null && state.phase == LudoPhase.COMPLETE && d["status"] == "done" && state.players.size == 4) {
            runCatching {
                repo?.add(
                    LoggedMatch(
                        id = online.id.toLong(), game = "ludo",
                        scores = ludoPointsForOrder(state.placements), order = state.placements,
                        winner = state.placements.firstOrNull() ?: "", notes = "Played online.",
                        events = LudoLive.parseLog(d["log"] as? String ?: "", online.id.toLong()),
                        source = "live", by = online.me,
                    ),
                )
            }
        }
    }

    /** Local: plays one move. The caller holds `busy`. */
    suspend fun play(tokenId: String) {
        val before = state
        val result = LudoEngine.apply(state, LudoCommand.MoveToken(state.currentPlayerId, tokenId, commandId(state, "move"), state.revision))
        if (result !is LudoTransition.Accepted) return
        note(before, result.events, result.state)
        playOut(result.events, rolledHere = true)
        mover = null
        state = result.state
        announcement = said(result.events)
        if (result.events.none { it is LudoEvent.TokenCaptured || it is LudoEvent.TokenFinished }) haptic.performHapticFeedback(Hx.land)
    }

    fun newGame() {
        store.clear()
        state = LudoEngine.newGame(localBase, starter = localBase.turnOrder.random())
        face = null
        log.clear(); logged = false
        menuOpen = false
        announcement = if (tightMode) "Tight mode: 1 token out, 5/6 exits, hot stars!" else "Four players. One phone. Pass it after every turn."
    }

    val isTight = state.rulesetId.startsWith(LudoRules.TIGHT.id)
    val comebackActive = remember(state) { LudoEngine.needsComebackRoll(state) }

    Column(
        Modifier.fillMaxSize().background(Brand.Black)
            .pointerInput(Unit) { detectTapGestures { } }
            .statusBarsPadding().navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // In play: no game title, no navigation arrows. Back lives in the menu pill.
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            BasicText(
                when {
                    state.phase == LudoPhase.COMPLETE -> "The order"
                    online != null && mine -> "Your turn"
                    else -> "${state.currentPlayerId}'s turn"
                },
                style = brandType(
                    900,
                    22.sp,
                    when {
                        state.phase == LudoPhase.COMPLETE -> Brand.Orange
                        online != null && mine -> Brand.Orange
                        else -> Brand.White
                    },
                ),
                maxLines = 1,
                softWrap = false,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (isTight) {
                    BasicText("TIGHT", style = brandType(900, 10.sp, Brand.Orange))
                }
                BrandPill(
                    label = if (menuOpen) "CLOSE" else "MENU",
                    fill = if (menuOpen) Brand.Orange else LudoSecondaryPill,
                    ink = if (menuOpen) Brand.Black else Brand.White,
                ) { menuOpen = !menuOpen }
            }
        }
        if (menuOpen) {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().background(Brand.Charcoal).padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BrandPill("RESUME", fill = Brand.Orange, ink = Brand.Black) { menuOpen = false }
                if (state.phase != LudoPhase.COMPLETE && online == null) {
                    BrandPill(
                        label = if (sure) "SURE?" else "NEW GAME",
                        fill = if (sure) Brand.Orange else Brand.Black,
                        ink = if (sure) Brand.Black else Brand.White,
                    ) {
                        if (sure) { newGame(); sure = false } else sure = true
                    }
                }
                Spacer(Modifier.weight(1f))
                BrandPill("BACK", fill = Brand.Black, ink = Brand.White) { onBack() }
            }
        }
        Spacer(Modifier.height(8.dp))
        // Live Race Standings Strip (tightness meter out of 228 total squares)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            state.players.forEach { p ->
                val sq = LudoEngine.playerSquares(p)
                val frac = (sq / 228f).coerceIn(0f, 1f)
                val pInk = if (p.id == "NIKK") Brand.White else inkOf(p.id)
                Column(Modifier.weight(1f)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        BasicText(p.id, style = brandType(900, 9.sp, if (p.id == state.currentPlayerId) Brand.Orange else Brand.White), maxLines = 1)
                        BasicText("$sq", style = brandType(700, 9.sp, LudoMutedInk), maxLines = 1)
                    }
                    Spacer(Modifier.height(2.dp))
                    Box(Modifier.fillMaxWidth().height(4.dp).background(Brand.Charcoal)) {
                        Box(Modifier.fillMaxWidth(frac).height(4.dp).background(pInk))
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        // each name sits at its own corner of the board, clockwise from top left in seat order, turned with the board
        fun seat(quadrant: Int) = order[(quadrant - turns + 4) % 4]
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            PlayerTag(seat(0), state, Alignment.Start, pops[seat(0)])
            PlayerTag(seat(1), state, Alignment.End, pops[seat(1)])
        }
        Spacer(Modifier.height(6.dp))
        LudoBoard(state, if (busy || sending || !mine) emptySet() else legal, mover, turns) { tokenId ->
            if (busy || sending || !mine) return@LudoBoard
            if (online != null) sendMove(tokenId) else scope.launch { busy = true; play(tokenId); busy = false }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            PlayerTag(seat(3), state, Alignment.Start, pops[seat(3)])
            PlayerTag(seat(2), state, Alignment.End, pops[seat(2)])
        }
        Spacer(Modifier.weight(1f))
        if (state.phase == LudoPhase.COMPLETE) {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                BasicText("MATCH COMPLETE", style = brandType(900, 13.sp, Brand.Orange))
                Spacer(Modifier.height(6.dp))
                state.placements.forEachIndexed { i, id ->
                    val points = listOf(4, 2, 1, 0)[i]
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        BasicText("${i + 1}.", Modifier.size(28.dp), style = brandType(900, 16.sp, Brand.White))
                        BasicText(id, Modifier.weight(1f), style = brandType(900, 18.sp, inkOf(id)))
                        BasicText(if (state.players.size == 4) "$points PTS" else "", style = brandType(700, 13.sp, Brand.White))
                    }
                }
                Spacer(Modifier.height(6.dp))
                BasicText(
                    when {
                        online != null && state.players.size < 4 -> "Fewer than four played, so this is not added to the match history."
                        online != null -> "Added to match history."
                        logged -> "Added to match history."
                        else -> "Played on one phone. Add it to match history?"
                    },
                    style = brandType(500, 13.sp, LudoMutedInk),
                )
                Spacer(Modifier.height(12.dp))
                if (online == null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ActionBox(if (logged) "LOGGED" else "LOG IT", !logged && repo != null) {
                            repo?.add(
                                LoggedMatch(
                                    id = System.currentTimeMillis(), game = "ludo",
                                    scores = ludoPointsForOrder(state.placements), order = state.placements,
                                    winner = state.placements.firstOrNull() ?: "",
                                    notes = "Played on one phone.",
                                    events = log.toList(), source = "live", by = who ?: "",
                                ),
                            )
                            logged = true
                            haptic.performHapticFeedback(Hx.open)
                        }
                        ActionBox("NEW GAME", true) { newGame() }
                    }
                } else {
                    BrandPill("BACK", fill = LudoSecondaryPill, ink = Brand.White) { onBack() }
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Die(face ?: state.die, current?.id?.let(::inkOf) ?: Brand.Orange, tumbling, spin)
                val oppLive = liveSig?.takeIf { online != null && it.by != online.me && it.by == current?.id }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BasicText(current?.id ?: "", style = brandType(900, 14.sp, current?.id?.let(::inkOf) ?: Brand.White))
                        if (oppLive != null) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(Brand.Orange))
                            BasicText(
                                if (oppLive.phase == "rolling") "ROLLING" else "MOVING",
                                style = brandType(900, 13.sp, Brand.Orange),
                            )
                        }
                    }
                    BasicText(
                        when {
                            !ready -> "Opening the game."
                            oppLive != null && oppLive.phase == "rolling" -> "${oppLive.by} is rolling the die."
                            oppLive != null && oppLive.value > 0 -> "${oppLive.by} rolled ${oppLive.value}, picking a token."
                            !mine -> "Waiting for ${current?.id}."
                            state.phase == LudoPhase.AWAIT_ROLL && comebackActive -> "Comeback roll: best of 2 dice!"
                            state.phase == LudoPhase.AWAIT_ROLL -> "Roll the die."
                            state.phase == LudoPhase.AWAIT_MOVE -> "Tap a highlighted token."
                            else -> "Finished."
                        },
                        style = brandType(500, 13.sp, if (oppLive != null || (mine && comebackActive)) Brand.Orange else Brand.White),
                    )
                }
                ActionBox(if (comebackActive && state.phase == LudoPhase.AWAIT_ROLL) "ROLL ×2" else "ROLL", ready && mine && state.phase == LudoPhase.AWAIT_ROLL && !busy && !sending) {
                    scope.launch {
                        busy = true
                        tumbling = true
                        if (online != null) Live.publishLudo(online.id, "rolling")
                        repeat(10) {
                            face = Random.nextInt(1, 7)
                            spin += 80f + Random.nextInt(0, 70)
                            if (it % 2 == 0) haptic.performHapticFeedback(Hx.tick)
                            delay(70)
                        }
                        val useComeback = LudoEngine.needsComebackRoll(state)
                        val r1 = Random.nextInt(1, 7)
                        val r2 = if (useComeback) Random.nextInt(1, 7) else r1
                        val value = maxOf(r1, r2)
                        face = value
                        spin = Math.ceil(spin / 360.0).toFloat() * 360f   // settle square
                        tumbling = false
                        haptic.performHapticFeedback(Hx.land)
                        if (useComeback) {
                            announcement = "Comeback roll: $r1 & $r2 — kept $value!"
                        }
                        if (online != null) Live.publishLudo(online.id, "moving", value)
                        delay(260)
                        if (online != null) {
                            sending = true
                            LudoLive.act(online.id, online.me, { st -> LudoCommand.Roll(online.me, value, commandId(st, "roll"), st.revision) }) { ok ->
                                Live.clearLudo(online.id)
                                if (!ok) { sending = false; announcement = "That did not go through. Try again." }
                            }
                        } else {
                            val before = state
                            val result = LudoEngine.apply(state, LudoCommand.Roll(state.currentPlayerId, value, commandId(state, "roll"), state.revision))
                            if (result is LudoTransition.Accepted) {
                                note(before, result.events, result.state)
                                state = result.state
                                announcement = (if (useComeback) "Comeback ($r1 & $r2 → $value)! " else "") + said(result.events)
                                if (result.events.any { it is LudoEvent.NoLegalMove }) haptic.performHapticFeedback(Hx.deny)
                                val forced = forcedMove(state)
                                if (forced != null) {
                                    announcement = "Rolled $value. Only one move, played for you."
                                    delay(450)
                                    play(forced)
                                }
                            }
                        }
                        busy = false
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        BasicText(announcement, Modifier.fillMaxWidth(), style = brandType(500, 13.sp, LudoMutedInk))
        if (online != null) {
            chat.forEach { (from, msg) ->
                BasicText("$from  $msg", Modifier.fillMaxWidth(), style = brandType(700, 13.sp, inkOf(from)), maxLines = 1)
            }
            Spacer(Modifier.height(6.dp))
            TalkBar(
                onHand = { LudoLive.talk(online.id, online.me, "hand", it) },
                onSay = { LudoLive.talk(online.id, online.me, "say", it) },
            )
        }
        if (state.phase != LudoPhase.COMPLETE && state.placements.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                state.placements.forEachIndexed { i, id ->
                    BasicText("${i + 1}  $id", Modifier.weight(1f), style = brandType(700, 13.sp, inkOf(id)))
                }
            }
        }
    }
}

/** A player's name at the corner of their yard; the one whose turn it is gets a solid pill tag. */
@Composable
private fun PlayerTag(id: String, state: LudoState, side: Alignment.Horizontal, pop: String?) {
    if (state.player(id) == null) {
        Column(Modifier.padding(horizontal = 4.dp, vertical = 3.dp), horizontalAlignment = side) {
            BasicText(id, style = brandType(900, 14.sp, LudoMutedInk))
            BasicText("OUT", style = brandType(700, 13.sp, LudoMutedInk))
        }
        return
    }
    val home = state.player(id)?.tokens?.count { it.position == TokenPosition.Finished } ?: 0
    val active = state.phase != LudoPhase.COMPLETE && state.currentPlayerId == id
    val ink = if (id == "NIKK") Brand.White else inkOf(id)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (side == Alignment.End && pop != null) HandSticker(pop.substringBefore('@'), 34.dp, Brand.Black, Brand.Orange)
        Column(
            Modifier
                .clip(CircleShape)
                .background(if (active) ink else Color.Transparent)
                .padding(horizontal = if (active) 12.dp else 4.dp, vertical = 4.dp),
            horizontalAlignment = side,
        ) {
            BasicText(id, style = brandType(900, 14.sp, if (active) Brand.Black else ink))
            BasicText("$home/4 HOME", style = brandType(700, 13.sp, if (active) Brand.Black else LudoMutedInk))
        }
        if (side == Alignment.Start && pop != null) HandSticker(pop.substringBefore('@'), 34.dp, Brand.Black, Brand.Orange)
    }
}

@Composable
internal fun ActionBox(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(if (enabled) Brand.Orange else LudoSecondaryPill)
            .press(label) { if (enabled) onClick() }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            label,
            style = brandType(900, 13.sp, if (enabled) Brand.Black else LudoMutedInk),
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** A token being walked from one square to the next: where it is now, in cells, and which one it is. */
internal class Mover(val tokenId: String, val x: Float, val y: Float)

/** Progress along a player's whole walk: the yard is -1, the ring 0..50, the home lane 51..55, home 56. */
internal fun walkIndex(p: TokenPosition): Int = when (p) {
    TokenPosition.Yard -> -1
    is TokenPosition.Track -> p.progress
    is TokenPosition.Home -> 50 + p.progress
    TokenPosition.Finished -> 56
}

internal fun positionAt(walk: Int): TokenPosition = when {
    walk < 0 -> TokenPosition.Yard
    walk <= 50 -> TokenPosition.Track(walk)
    walk <= 55 -> TokenPosition.Home(walk - 50)
    else -> TokenPosition.Finished
}

/** A cell turned a quarter turn clockwise, [turns] times, about the centre of the board. */
private fun rotCell(c: BoardLayout.Cell, turns: Int): BoardLayout.Cell {
    var r = c.row; var q = c.col
    repeat(turns) { val o = r; r = q; q = 14 - o }
    return BoardLayout.Cell(r, q)
}

private fun cellOf(rules: LudoRules, playerId: String, position: TokenPosition, tokenIndex: Int, turns: Int = 0): BoardLayout.Cell = rotCell(when (position) {
    TokenPosition.Yard -> BoardLayout.yardCells(playerId, rules)[tokenIndex]
    is TokenPosition.Track -> BoardLayout.track[(rules.startIndexByPlayer.getValue(playerId) + position.progress) % rules.trackSize]
    is TokenPosition.Home -> BoardLayout.homeLane(playerId, rules)[position.progress - 1]
    TokenPosition.Finished -> BoardLayout.homeLane(playerId, rules).last()
}, turns)

/** Walks the token over every square between where it was and where it lands, one hop each. */
internal suspend fun walk(moved: LudoEvent.TokenMoved, tokenId: String, turns: Int, onHop: () -> Unit, show: (Mover) -> Unit) {
    val rules = LudoRules.STANDARD
    val index = tokenId.substringAfterLast('-').toInt() - 1
    val from = walkIndex(moved.from)
    val to = walkIndex(moved.to)
    val start = cellOf(rules, moved.playerId, moved.from, index, turns)
    val anim = Animatable(Offset(start.col + 0.5f, start.row + 0.5f), Offset.VectorConverter)
    show(Mover(tokenId, anim.value.x, anim.value.y))
    for (w in (from + 1)..to) {
        val c = cellOf(rules, moved.playerId, positionAt(w), index, turns)
        val long = from < 0   // out of the yard is a longer hop
        onHop()
        anim.animateTo(Offset(c.col + 0.5f, c.row + 0.5f), tween(if (long) 320 else 150, easing = LinearOutSlowInEasing)) {
            show(Mover(tokenId, value.x, value.y))
        }
    }
}

/** The area tint of a colour. NIKK is white, which vanishes on a white board, so his areas are a warm grey. */
private fun tintOf(id: String): Color = if (id == "NIKK") Color(0xFF8A8A82) else inkOf(id)

@Composable
private fun Die(face: Int?, ring: Color, tumbling: Boolean, spin: Float) {
    val rotation by animateFloatAsState(spin, tween(70), label = "dieSpin")
    val grow by animateFloatAsState(if (tumbling) 1.14f else 1f, tween(120), label = "dieGrow")
    Canvas(Modifier.size(58.dp).graphicsLayer { rotationZ = rotation; scaleX = grow; scaleY = grow }) {
        val u = size.width
        drawRoundRect(Brand.White, Offset.Zero, size, CornerRadius(u * 0.2f))
        drawRoundRect(ring, Offset.Zero, size, CornerRadius(u * 0.2f), style = Stroke(u * 0.07f))
        val pips = when (face) {
            1 -> listOf(1 to 1)
            2 -> listOf(0 to 0, 2 to 2)
            3 -> listOf(0 to 0, 1 to 1, 2 to 2)
            4 -> listOf(0 to 0, 2 to 0, 0 to 2, 2 to 2)
            5 -> listOf(0 to 0, 2 to 0, 1 to 1, 0 to 2, 2 to 2)
            6 -> listOf(0 to 0, 2 to 0, 0 to 1, 2 to 1, 0 to 2, 2 to 2)
            else -> emptyList()
        }
        if (face == null) drawRoundRect(Brand.Black, Offset(u * 0.32f, u * 0.46f), Size(u * 0.36f, u * 0.08f), CornerRadius(u * 0.04f))
        pips.forEach { (cx, cy) -> drawCircle(Brand.Black, u * 0.085f, Offset(u * (0.25f + 0.25f * cx), u * (0.25f + 0.25f * cy))) }
    }
}

@Composable
private fun LudoBoard(state: LudoState, legalMoves: Set<String>, mover: Mover?, turns: Int, onMove: (String) -> Unit) {
    val rules = LudoRules.STANDARD
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        0f, 1f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "halo",
    )
    Canvas(
        Modifier.fillMaxWidth().aspectRatio(1f).background(Brand.White)
            .pointerInput(state.revision, legalMoves, turns) {
                detectTapGestures { point ->
                    val centers = tokenCenters(state, size.width.toFloat(), rules, turns)
                    val hit = centers.filter { it.token.id in legalMoves }.minByOrNull {
                        val dx = it.x - point.x; val dy = it.y - point.y; dx * dx + dy * dy
                    }
                    if (hit != null) {
                        val dx = hit.x - point.x; val dy = hit.y - point.y
                        if (dx * dx + dy * dy <= (size.width / 22f) * (size.width / 22f)) onMove(hit.token.id)
                    }
                }
            },
    ) {
        val cell = size.width / 15f
        fun rect(c: BoardLayout.Cell) = Offset(c.col * cell, c.row * cell) to Size(cell, cell)
        val players = rules.turnOrder
        val baseColors = players.associateWith { tintOf(it) }
        drawRect(Brand.White)
        val bases = mapOf(
            "ARYR" to BoardLayout.Cell(0, 0), "NIKK" to BoardLayout.Cell(0, 9),
            "ARYK" to BoardLayout.Cell(9, 9), "AYUR" to BoardLayout.Cell(9, 0),
        )
        bases.forEach { (id, top0) ->
            val a = rotCell(top0, turns); val b = rotCell(BoardLayout.Cell(top0.row + 5, top0.col + 5), turns)
            val top = BoardLayout.Cell(minOf(a.row, b.row), minOf(a.col, b.col))
            drawRect(baseColors.getValue(id).copy(alpha = if (state.player(id) != null) 0.23f else 0.07f), Offset(top.col * cell, top.row * cell), Size(cell * 6, cell * 6))
            BoardLayout.yardCells(id, rules).map { rotCell(it, turns) }.forEach { y ->
                val cx = (y.col + 0.5f) * cell
                val cy = (y.row + 0.5f) * cell
                drawCircle(Brand.White, cell * 0.72f, Offset(cx, cy))
                drawCircle(baseColors.getValue(id), cell * 0.48f, Offset(cx, cy), style = Stroke(cell * 0.07f))
            }
        }
        BoardLayout.track.forEachIndexed { i, c0 ->
            val c = rotCell(c0, turns)
            val (top, sz) = rect(c)
            val startOwner = rules.startIndexByPlayer.entries.firstOrNull { it.value == i }?.key
            val fill = when {
                startOwner != null -> baseColors.getValue(startOwner)
                i in rules.safeTrackIndices -> Color(0xFFD9D9D2)
                else -> Brand.White
            }
            drawRect(fill, top, sz)
            drawRect(Brand.Black.copy(alpha = 0.25f), top, sz, style = Stroke(cell * 0.035f))
            if (i in rules.safeTrackIndices && startOwner == null) drawCircle(Brand.Orange, cell * 0.10f, Offset(top.x + cell / 2, top.y + cell / 2))
        }
        players.forEach { id ->
            BoardLayout.homeLane(id, rules).map { rotCell(it, turns) }.forEachIndexed { index, c ->
                val (top, sz) = rect(c)
                drawRect(baseColors.getValue(id).copy(alpha = if (index == 5) 0.52f else 0.30f), top, sz)
                drawRect(Brand.Black.copy(alpha = 0.25f), top, sz, style = Stroke(cell * 0.035f))
            }
        }
        // the centre: one triangle for each lane, in its owner's colour
        val mid = Offset(7.5f * cell, 7.5f * cell)
        fun tri(owner: String, p: Offset, q: Offset) {
            val path = Path().apply { moveTo(p.x, p.y); lineTo(q.x, q.y); lineTo(mid.x, mid.y); close() }
            drawPath(path, baseColors.getValue(owner))
            drawPath(path, Brand.Black.copy(alpha = 0.5f), style = Stroke(cell * 0.04f))
        }
        // sides in the order the players sit, clockwise from the left; a turn of the board moves each one along
        val sides = listOf(
            Offset(6 * cell, 9 * cell) to Offset(6 * cell, 6 * cell), Offset(6 * cell, 6 * cell) to Offset(9 * cell, 6 * cell),
            Offset(9 * cell, 6 * cell) to Offset(9 * cell, 9 * cell), Offset(9 * cell, 9 * cell) to Offset(6 * cell, 9 * cell),
        )
        players.forEachIndexed { i, owner -> sides[(i + turns) % 4].let { (p, q) -> tri(owner, p, q) } }

        // the token being walked is drawn last, lifted, so it passes over the others
        tokenCenters(state, size.width, rules, turns).filter { it.token.id != mover?.tokenId }.forEach { placed ->
            val owner = placed.token.id.substringBeforeLast('-')
            val index = placed.token.id.substringAfterLast('-').toInt() - 1
            drawToken(Offset(placed.x, placed.y), cell * 0.36f * placed.scale, inkOf(owner), index, cell,
                halo = if (placed.token.id in legalMoves) pulse else null, lifted = false)
        }
        if (mover != null) {
            val owner = mover.tokenId.substringBeforeLast('-')
            val index = mover.tokenId.substringAfterLast('-').toInt() - 1
            drawToken(Offset(mover.x * cell, mover.y * cell), cell * 0.40f, inkOf(owner), index, cell, halo = null, lifted = true)
        }
    }
}

/**
 * One token: a heavy black ring so every colour holds on the board (NIKK's white included), the player's colour
 * inside, and a mark that tells a player's four tokens apart: dot, bar, triangle, diamond.
 */
private fun DrawScope.drawToken(at: Offset, r: Float, color: Color, index: Int, cell: Float, halo: Float?, lifted: Boolean) {
    if (halo != null) drawCircle(Brand.Orange, r * (1.55f + 0.12f * halo), at, alpha = 0.55f + 0.45f * halo, style = Stroke(cell * 0.11f))
    if (lifted) drawCircle(Brand.Black.copy(alpha = 0.28f), r * 1.2f, at + Offset(0f, r * 0.42f))
    drawCircle(Brand.Black, r * 1.2f, at)
    drawCircle(color, r, at)
    val dark = (color.red * 0.299f + color.green * 0.587f + color.blue * 0.114f) > 0.55f
    val mark = if (dark) Brand.Black else Brand.White
    val m = r * 0.5f
    when (index) {
        0 -> drawCircle(mark, m * 0.62f, at)
        1 -> drawRoundRect(mark, Offset(at.x - m, at.y - m * 0.28f), Size(m * 2f, m * 0.56f), CornerRadius(m * 0.2f))
        2 -> drawPath(Path().apply { moveTo(at.x, at.y - m); lineTo(at.x + m, at.y + m * 0.8f); lineTo(at.x - m, at.y + m * 0.8f); close() }, mark)
        else -> drawPath(Path().apply { moveTo(at.x, at.y - m); lineTo(at.x + m, at.y); lineTo(at.x, at.y + m); lineTo(at.x - m, at.y); close() }, mark)
    }
}

private data class TokenCenter(val token: LudoToken, val x: Float, val y: Float, val scale: Float)

private fun tokenCenters(state: LudoState, boardSize: Float, rules: LudoRules, turns: Int): List<TokenCenter> {
    val cell = boardSize / 15f
    val cells = state.players.flatMap { player -> player.tokens.mapIndexed { i, token ->
        Triple(player.id, token, cellOf(rules, player.id, token.position, i, turns))
    } }
    // tokens sharing a square are shrunk and spread, so each can be seen and tapped
    return cells.groupBy { it.third }.values.flatMap { group ->
        val n = group.size
        val scale = when (n) { 1 -> 1f; 2 -> 0.74f; 3 -> 0.64f; else -> 0.58f }
        val spots = when (n) {
            1 -> listOf(Offset(0f, 0f))
            2 -> listOf(Offset(-0.22f, 0f), Offset(0.22f, 0f))
            3 -> listOf(Offset(0f, -0.24f), Offset(-0.24f, 0.2f), Offset(0.24f, 0.2f))
            else -> listOf(Offset(-0.23f, -0.23f), Offset(0.23f, -0.23f), Offset(-0.23f, 0.23f), Offset(0.23f, 0.23f))
        }
        group.mapIndexed { index, (_, token, c) ->
            val o = spots[index % spots.size]
            TokenCenter(token, (c.col + 0.5f + o.x) * cell, (c.row + 0.5f + o.y) * cell, scale)
        }
    }
}

private fun commandId(state: LudoState, kind: String) = "$kind-${state.revision}-${System.nanoTime()}"

private fun eventCopy(event: LudoEvent): String = when (event) {
    is LudoEvent.DieRolled -> "${event.playerId} rolled ${event.value}."
    is LudoEvent.TokenEntered -> "${event.playerId} brought a token out."
    is LudoEvent.TokenMoved -> "${event.playerId} moved a token."
    is LudoEvent.TokenCaptured -> "${event.byPlayerId} sent ${event.ownerId}'s token home."
    is LudoEvent.TokenFinished -> "${event.playerId} brought a token home."
    is LudoEvent.PlayerPlaced -> "${event.playerId} finished in place ${event.place}."
    is LudoEvent.TurnPassed -> "${event.toPlayerId}'s turn."
    is LudoEvent.NoLegalMove -> "${event.playerId} has no legal move."
    is LudoEvent.SixesForfeit -> "Three sixes. Turn forfeited."
    is LudoEvent.GameCompleted -> "All four players are home."
}
