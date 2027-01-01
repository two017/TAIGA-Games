package app.taiga.games

import androidx.activity.compose.BackHandler
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.firestore.FirebaseFirestore
import kotlin.random.Random

/** The tournament's shared document, `handtour/{id}`: who is in, and every game with its room and result. */
object HandTourLive {
    private val db get() = runCatching { FirebaseFirestore.getInstance() }.getOrNull()
    private fun ref(id: String) = db?.collection("handtour")?.document(id)
    private fun num(v: Any?) = (v as? Number)?.toInt() ?: 0

    fun fresh(host: String, id: Long): Map<String, Any> = mapOf(
        "host" to host, "at" to id, "status" to "lobby", "players" to ORDER, "joined" to listOf(host),
        "bots" to emptyList<String>(), "botLevel" to HandBotLevel.SHARP.name,
        "seen" to RoomPresence.fresh(host), "games" to emptyMap<String, Any>(), "cfg" to TCfg().toMap(),
    )

    /** The host's choices, while the tournament is still waiting for players. */
    fun setCfg(id: String, cfg: TCfg) {
        val store = db ?: return
        val r = store.collection("handtour").document(id)
        store.runTransaction<Boolean> { tx ->
            val cur = tx.get(r).data ?: return@runTransaction false
            if (cur["status"] != "lobby") return@runTransaction false
            tx.update(r, "cfg", cfg.toMap())
            true
        }
    }

    internal fun setBotLevel(id: String, me: String, level: HandBotLevel) {
        val store = db ?: return
        val r = store.collection("handtour").document(id)
        store.runTransaction<Boolean> { tx ->
            val cur = tx.get(r).data ?: return@runTransaction false
            if (cur["status"] != "lobby" || cur["host"] != me) return@runTransaction false
            tx.update(r, "botLevel", level.name)
            true
        }
    }

    /** Host adds the next available bot (BOT 1, BOT 2) up to 2 bots and 6 total players (4 humans + 2 bots). */
    fun addBot(id: String, me: String) {
        val store = db ?: return
        val r = store.collection("handtour").document(id)
        store.runTransaction<Boolean> { tx ->
            val cur = tx.get(r).data ?: return@runTransaction false
            if (cur["status"] != "lobby" || cur["host"] != me) return@runTransaction false
            val joined = (cur["joined"] as? List<*>)?.map { it.toString() }.orEmpty()
            val bots = (cur["bots"] as? List<*>)?.map { it.toString() }?.filter { Tourney.isBot(it) }.orEmpty()
            if (bots.size >= Tourney.MAX_BOTS || joined.size + bots.size >= Tourney.MAX_TOTAL) return@runTransaction false
            val next = Tourney.BOT_NAMES.firstOrNull { it !in bots } ?: return@runTransaction false
            tx.update(r, "bots", bots + next)
            true
        }
    }

    /** Host removes the last added bot while in lobby. */
    fun removeBot(id: String, me: String) {
        val store = db ?: return
        val r = store.collection("handtour").document(id)
        store.runTransaction<Boolean> { tx ->
            val cur = tx.get(r).data ?: return@runTransaction false
            if (cur["status"] != "lobby" || cur["host"] != me) return@runTransaction false
            val bots = (cur["bots"] as? List<*>)?.map { it.toString() }?.filter { Tourney.isBot(it) }.orEmpty()
            if (bots.isEmpty()) return@runTransaction false
            tx.update(r, "bots", bots.dropLast(1))
            true
        }
    }

    fun create(id: String, data: Map<String, Any>) { ref(id)?.set(data) }

    fun listAll(onChange: (List<Pair<String, Map<String, Any?>>>) -> Unit): () -> Unit {
        val store = db ?: return {}
        val r = store.collection("handtour")
            .addSnapshotListener { s, _ ->
                if (s != null) {
                    val list = s.documents.mapNotNull { d -> d.data?.let { d.id to it } }
                        .sortedByDescending { (it.second["at"] as? Number)?.toLong() ?: 0L }
                    onChange(list)
                }
            }
        return { r.remove() }
    }

    fun listen(id: String, onChange: (Map<String, Any?>) -> Unit): () -> Unit {
        val rf = ref(id) ?: return {}
        val r = rf.addSnapshotListener { s, _ -> s?.data?.let(onChange) }
        return { r.remove() }
    }

    /** Takes a human seat (up to 4 humans + 2 bots = 6 total); starts automatically when all 4 humans join with no bots, or when host starts with 3..6. */
    fun join(id: String, me: String) {
        val store = db ?: return
        val r = store.collection("handtour").document(id)
        store.runTransaction<Boolean> { tx ->
            val cur = tx.get(r).data ?: return@runTransaction false
            val joined = (cur["joined"] as? List<*>)?.map { it.toString() }.orEmpty()
            val bots = (cur["bots"] as? List<*>)?.map { it.toString() }?.filter { Tourney.isBot(it) }.orEmpty()
            if (cur["status"] != "lobby" || me !in ORDER || me in joined) return@runTransaction false
            if (joined.size >= Tourney.MAX_HUMANS || joined.size + bots.size >= Tourney.MAX_TOTAL) return@runTransaction false
            val now = joined + me
            val up = mutableMapOf<String, Any>("joined" to now)
            if (now.size + bots.size >= Tourney.MAX_TOTAL || (bots.isEmpty() && now.size >= Tourney.MAX_HUMANS)) {
                val all = ORDER.filter { it in now } + bots
                up["status"] = "league"
                up["players"] = all
                up["games"] = Tourney.league(all.shuffled(), TCfg.parse(cur["cfg"] as? Map<String, Any?>).meet)
            }
            tx.update(r, up)
            true
        }
    }

    /** Starts the tournament when total humans + bots is 3..6. */
    fun startNow(id: String, me: String) {
        val store = db ?: return
        val r = store.collection("handtour").document(id)
        store.runTransaction<Boolean> { tx ->
            val cur = tx.get(r).data ?: return@runTransaction false
            val joined = (cur["joined"] as? List<*>)?.map { it.toString() }.orEmpty()
            val bots = (cur["bots"] as? List<*>)?.map { it.toString() }?.filter { Tourney.isBot(it) }.orEmpty()
            val total = joined.size + bots.size
            if (cur["status"] != "lobby" || me !in joined || total !in 3..Tourney.MAX_TOTAL) return@runTransaction false
            val ordered = ORDER.filter { it in joined } + bots
            val cfg = TCfg.parse(cur["cfg"] as? Map<String, Any?>)
            tx.update(r, mapOf("status" to "league", "players" to ordered, "games" to Tourney.league(ordered.shuffled(), cfg.meet)))
            true
        }
    }

    /** Records the room a game will be played in, once. */
    fun claim(id: String, key: String, room: String) {
        val store = db ?: return
        val r = store.collection("handtour").document(id)
        store.runTransaction<Boolean> { tx ->
            val cur = tx.get(r).data ?: return@runTransaction false
            val g = Tourney.parse(cur["games"] as? Map<String, Any?>).firstOrNull { it.key == key } ?: return@runTransaction false
            if (g.room.isNotBlank()) return@runTransaction false
            tx.update(r, "games.$key.room", room)
            true
        }
    }

    private fun settleTx(
        tx: com.google.firebase.firestore.Transaction,
        r: com.google.firebase.firestore.DocumentReference,
        cur: Map<String, Any?>,
        key: String,
        ra: Int,
        rb: Int,
    ): Boolean {
        val players = Tourney.playersFrom(cur)
        val games = Tourney.parse(cur["games"] as? Map<String, Any?>)
        val g = games.firstOrNull { it.key == key } ?: return false
        if (g.done) return false
        val w = when { ra > rb -> g.a; rb > ra -> g.b; else -> "tie" }
        val cfg = TCfg.parse(cur["cfg"] as? Map<String, Any?>)
        val now = games.map { if (it.key == key) it.copy(w = w, ra = ra, rb = rb) else it }
        val up = mutableMapOf<String, Any>("games.$key.w" to w, "games.$key.ra" to ra.toLong(), "games.$key.rb" to rb.toLong())
        val add = Tourney.advance(now, players, cfg).filterKeys { k -> now.none { it.key == k } }
        add.forEach { (k, v) -> up["games.$k"] = v }
        val champ = Tourney.champion(now, players, cfg)
        if (champ != null) up["champion"] = champ
        up["status"] = when {
            Tourney.finished(now, players, cfg) -> "done"
            add.isNotEmpty() || now.any { it.stage != Tourney.STAGE_LEAGUE } -> "playoff"
            else -> "league"
        }
        tx.update(r, up)
        return true
    }

    /** Files a finished online room as the result of its game, and adds whatever game comes next. Safe to call from all phones. */
    fun settle(id: String, key: String, room: Map<String, Any?>) {
        if (room["status"] != "done") return
        val store = db ?: return
        val r = store.collection("handtour").document(id)
        store.runTransaction<Boolean> { tx ->
            val cur = tx.get(r).data ?: return@runTransaction false
            val firstBat = num(room["f_team"])      // team 0 is the first-named player
            val ra = if (firstBat == 0) num(room["f_runs"]) else num(room["s_runs"])
            val rb = if (firstBat == 0) num(room["s_runs"]) else num(room["f_runs"])
            settleTx(tx, r, cur, key, ra, rb)
        }
    }

    /** Files a finished human-vs-bot or bot-vs-bot match directly into the tournament doc. */
    fun settleDirect(id: String, key: String, ra: Int, rb: Int) {
        val store = db ?: return
        val r = store.collection("handtour").document(id)
        store.runTransaction<Boolean> { tx ->
            val cur = tx.get(r).data ?: return@runTransaction false
            settleTx(tx, r, cur, key, ra, rb)
        }
    }
}

/** One setting: its name, its value, and a chevron that turns down to show the choices. */
@Composable
private fun TourRow(title: String, value: String, open: Boolean, onToggle: () -> Unit, choices: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().press(title) { onToggle() }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicText(title, style = brandType(500, 26.sp))
        if (value.isNotEmpty()) BasicText(value, style = brandType(900, 26.sp))
        Canvas(Modifier.size(22.dp)) {
            drawCircle(Brand.White)
            val u = size.width / 10f
            rotate(if (open) 90f else 0f) {
                drawLine(Brand.Charcoal, Offset(4f * u, 3f * u), Offset(6.4f * u, 5f * u), u)
                drawLine(Brand.Charcoal, Offset(6.4f * u, 5f * u), Offset(4f * u, 7f * u), u)
            }
        }
    }
    if (open) choices()
}

/** A choice inside an opened row. The asterisk marks the chosen one. */
@Composable
private fun TourPick(label: String, on: Boolean, enabled: Boolean, onPick: () -> Unit) {
    Row(Modifier.then(if (enabled) Modifier.press(label) { onPick() } else Modifier).padding(vertical = 4.dp)) {
        BasicText(label, style = brandType(900, 20.sp, if (on) Brand.Orange else Brand.White), maxLines = 1)
        if (on) Asterisk(Modifier.padding(start = 4.dp).size(13.dp), Brand.Orange)
    }
}

@Composable
private fun TourLobby(
    who: String,
    host: Boolean,
    joined: List<String>,
    bots: List<String>,
    botLevel: HandBotLevel,
    cfg: TCfg,
    onSave: (TCfg) -> Unit,
    onAddBot: () -> Unit,
    onRemoveBot: () -> Unit,
    onBotLevel: (HandBotLevel) -> Unit,
    onJoin: () -> Unit,
    onStart: () -> Unit,
    onBack: () -> Unit,
) {
    var open by remember { mutableStateOf("") }
    fun toggle(key: String) {
        open = if (open == key) "" else key
    }
    val total = joined.size + bots.size
    val canJoin = who !in joined && who in ORDER && joined.size < Tourney.MAX_HUMANS && total < Tourney.MAX_TOTAL
    val canStart = host && who in joined && total >= 3
    val canAddBot = host && bots.size < Tourney.MAX_BOTS && total < Tourney.MAX_TOTAL
    val playoffs = listOf("final" to "Final", "semis" to "Semis", "ipl" to "Q&E", "none" to "None")
    val density = LocalDensity.current

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Brand.Charcoal)
            .pointerInput(Unit) { detectTapGestures { } }
            .statusBarsPadding().navigationBarsPadding(),
    ) {
        // Scales to fit; it never scrolls.
        val needH = if (bots.isNotEmpty()) 880f else 820f
        val k = minOf(1f, maxHeight.value / needH, maxWidth.value / 390f)
        CompositionLocalProvider(LocalDensity provides Density(density.density * k, fontScale = 1f)) {
            Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    BasicText("${joined.size}/${Tourney.MAX_HUMANS}", style = brandType(900, 44.sp))
                    if (bots.isNotEmpty()) {
                        BasicText(" +${bots.size}", style = brandType(900, 34.sp, Brand.Orange))
                    }
                    BasicText(" in", style = brandType(500, 44.sp))
                }
                ORDER.forEach { p ->
                    val inn = p in joined
                    BasicText(
                        if (inn) "$p +" else p,
                        Modifier.padding(vertical = 3.dp),
                        style = brandType(900, 22.sp, if (inn) Brand.Orange else Brand.White),
                    )
                }
                bots.forEach { b ->
                    BasicText(
                        "$b +",
                        Modifier.padding(vertical = 3.dp),
                        style = brandType(900, 22.sp, Brand.Orange),
                    )
                }
                if (host && (canAddBot || bots.isNotEmpty())) {
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (canAddBot) BrandPill("+ BOT", fill = Brand.Black, ink = Brand.White, onTap = onAddBot)
                        if (bots.isNotEmpty()) BrandPill("- BOT", fill = Brand.Black, ink = Brand.White, onTap = onRemoveBot)
                    }
                }
                Spacer(Modifier.height(10.dp))
                TourRow("Overs", if (cfg.overs == 0) "∞" else "${cfg.overs}", open == "overs", { toggle("overs") }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        listOf(0, 1, 2, 3, 5).forEach { v ->
                            TourPick(if (v == 0) "∞" else "$v", cfg.overs == v, host) { onSave(cfg.copy(overs = v)) }
                        }
                    }
                }
                TourRow("Wickets", "${cfg.wickets}", open == "wickets", { toggle("wickets") }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        listOf(1, 2, 3).forEach { v -> TourPick("$v", cfg.wickets == v, host) { onSave(cfg.copy(wickets = v)) } }
                    }
                }
                TourRow("Meetings", "${cfg.meet}×", open == "meet", { toggle("meet") }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        listOf(1, 2).forEach { v -> TourPick("$v×", cfg.meet == v, host) { onSave(cfg.copy(meet = v)) } }
                    }
                }
                TourRow("Points", "", open == "points", { toggle("points") }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf(2, 3).forEach { v -> TourPick("$v", cfg.win == v, host) { onSave(cfg.copy(win = v)) } }
                        BasicText("FOR A WIN", style = brandType(500, 16.sp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf(0, 1).forEach { v -> TourPick("$v", cfg.tie == v, host) { onSave(cfg.copy(tie = v)) } }
                        BasicText("FOR A DRAW", style = brandType(500, 16.sp))
                    }
                }
                TourRow("Playoffs", playoffs.firstOrNull { it.first == cfg.po }?.second ?: "", open == "po", { toggle("po") }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        playoffs.forEach { (v, label) -> TourPick(label, cfg.po == v, host) { onSave(cfg.copy(po = v)) } }
                    }
                    if (cfg.po != "none") {
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            TourPick("One game", cfg.bo == 1, host) { onSave(cfg.copy(bo = 1)) }
                            TourPick("Best of 3", cfg.bo == 3, host) { onSave(cfg.copy(bo = 3)) }
                        }
                    }
                }
                if (bots.isNotEmpty()) {
                    TourRow("Bots", botLevel.label, open == "bots", { toggle("bots") }) {
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            HandBotLevel.entries.forEach { lv ->
                                TourPick(lv.label, botLevel == lv, host) { onBotLevel(lv) }
                            }
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                BasicText(
                    when {
                        canJoin -> "Tap the arrow to join."
                        host && total < 3 -> "Need 3 or more players (or add a bot)."
                        !host -> "The host picks these and starts."
                        else -> ""
                    },
                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    style = brandType(700, 13.sp),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Box(Modifier.size(68.dp).press("back") { onBack() }) { ArrowGlyph(68.dp, Brand.White, forward = false) }
                    Box(
                        Modifier.size(68.dp).press("go") {
                            if (canJoin) onJoin() else if (canStart) onStart()
                        },
                    ) {
                        val faded = !canJoin && !canStart
                        ArrowGlyph(68.dp, if (faded) Brand.White.copy(alpha = 0.25f) else Brand.White, forward = true)
                    }
                }
                FitText("TOURNEY", Brand.White, Modifier.fillMaxWidth().padding(top = 8.dp), maxSize = 64.sp)
            }
        }
    }
}

private fun n(v: Any?) = (v as? Number)?.toInt() ?: 0

/** What is happening in the other room, in one line. */
private fun elsewhere(g: TGame, m: Map<String, Any?>): String {
    val head = "ELSEWHERE · ${g.a} v ${g.b} · "
    return head + when (m["status"]) {
        "lobby" -> "about to start"
        "toss" -> "at the toss"
        "break" -> "${if (n(m["f_team"]) == 0) g.a else g.b} ${n(m["f_runs"])}/${n(m["f_wkts"])}, innings break"
        "done" -> "finished"
        else -> {
            val bat = if (n(m["batTeam"]) == 0) g.a else g.b
            if (n(m["inn"]) == 1) "$bat ${n(m["runs"])}/${n(m["wkts"])}"
            else "${if (n(m["f_team"]) == 0) g.a else g.b} ${n(m["f_runs"])}/${n(m["f_wkts"])}, $bat ${n(m["runs"])}/${n(m["wkts"])} chasing ${n(m["f_runs"]) + 1}"
        }
    }
}

/** A tournament match: the ordinary room, with a strip across the top showing the score of the match going on next door. */
@Composable
private fun TourRoom(roomId: String, who: String, games: List<TGame>, repo: MatchRepo?, onClose: () -> Unit) {
    val other = games.firstOrNull { it.room.isNotBlank() && !it.done && it.a != who && it.b != who }
    var otherDoc by remember(other?.room) { mutableStateOf<Map<String, Any?>?>(null) }
    DisposableEffect(other?.room) {
        val off: () -> Unit = if (other != null) Cloud.listenRoom(other.room) { otherDoc = it } else ({})
        onDispose { off() }
    }
    // the second player takes their seat by opening the room
    DisposableEffect(roomId) {
        val off = Cloud.listenRoom(roomId) { m ->
            if (m != null && m.rStr("status") == "lobby" && who !in m.rNames("joined") && who in (m.rNames("t0") + m.rNames("t1"))) {
                Cloud.roomUpdate(roomId, { Rooms.join(it, who) })
            }
        }
        onDispose { off() }
    }
    val strip = if (other != null) otherDoc?.let { elsewhere(other, it) } else null
    Column(Modifier.fillMaxSize().background(Black)) {
        if (strip != null) {
            Box(Modifier.fillMaxWidth().background(Orange).statusBarsPadding().padding(horizontal = 14.dp, vertical = 5.dp)) {
                BasicText(strip, style = sans(800, 10.sp, Black, tracking = 0.4.sp), maxLines = 1)
            }
        }
        Box(Modifier.weight(1f).then(if (strip != null) Modifier.consumeWindowInsets(WindowInsets.statusBars) else Modifier)) {
            OnlineRoom(roomId, who, repo, onClose)
        }
    }
}

@Composable
fun HandTourScreen(id: String, who: String, repo: MatchRepo?, onBack: () -> Unit) {
    var tour by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var open by remember { mutableStateOf<String?>(null) }
    var botMatch by remember { mutableStateOf<TGame?>(null) }
    DisposableEffect(id) {
        val off = HandTourLive.listen(id) { tour = it }
        onDispose { off() }
    }
    val t = tour
    val status = t?.rStr("status") ?: ""
    val players = Tourney.playersFrom(t)
    val bots = t?.rNames("bots")?.filter { Tourney.isBot(it) }.orEmpty()
    val botLevel = HandBotLevel.parse(t?.rStr("botLevel"))
    val games = Tourney.parse(t?.get("games") as? Map<String, Any?>)
    val joined = t?.rNames("joined").orEmpty()
    val cfg = TCfg.parse(t?.get("cfg") as? Map<String, Any?>)
    val inTour = who in players
    BackHandler(onBack = {
        when {
            botMatch != null -> botMatch = null
            open != null -> open = null
            else -> onBack()
        }
    })
    if (status != "done") RoomHeartbeat("handtour", id, who)
    LaunchedEffect(id, open) {
        if (open == null) Live.setRoom("tour:$id")
    }
    DisposableEffect(Unit) {
        onDispose { Live.setRoom("") }
    }

    // any phone that sees a room finish files its result; the first one in wins and the rest do nothing
    val live = games.filter { it.room.isNotBlank() && !it.done }.joinToString(",") { "${it.key}:${it.room}" }
    DisposableEffect(live) {
        val offs = games.filter { it.room.isNotBlank() && !it.done }.map { g ->
            Cloud.listenRoom(g.room) { m -> if (m != null && m.rStr("status") == "done") HandTourLive.settle(id, g.key, m) }
        }
        onDispose { offs.forEach { it() } }
    }
    // the first-named human opens an online room only when both sides are human
    val toOpen = games.firstOrNull {
        it.a == who && !Tourney.isBot(it.a) && !Tourney.isBot(it.b) && it.room.isBlank() && Tourney.playable(it, games)
    }
    LaunchedEffect(toOpen?.key) {
        if (toOpen != null) {
            val rid = System.currentTimeMillis()
            val roomDoc = Rooms.fresh(who, listOf(toOpen.a), listOf(toOpen.b), cfg.overs * 6, Random.nextInt(2), rid) +
                ("tour" to true) +
                ("wickets" to cfg.wickets.toLong())
            Cloud.createRoom(rid.toString(), roomDoc)
            HandTourLive.claim(id, toOpen.key, rid.toString())
            Live.notifyMatchStart(listOf(toOpen.a, toOpen.b), who, "Hand Cricket", rid.toString())
        }
    }

    val activeBotGame = botMatch
    if (activeBotGame != null) {
        val oppBot = if (activeBotGame.a == who) activeBotGame.b else activeBotGame.a
        HandVsBotLive(
            me = who,
            botName = oppBot,
            botLevel = botLevel,
            limit = cfg.overs * 6,
            wickets = cfg.wickets,
            tourMode = true,
            onFinished = { myRuns, botRuns, _ ->
                val ra = if (activeBotGame.a == who) myRuns else botRuns
                val rb = if (activeBotGame.b == who) myRuns else botRuns
                HandTourLive.settleDirect(id, activeBotGame.key, ra, rb)
            },
            onBack = { botMatch = null },
        )
        return
    }
    val room = open
    if (room != null) {
        TourRoom(room, who, games, repo) { open = null }
        return
    }
    val mine = games.firstOrNull { (it.a == who || it.b == who) && Tourney.playable(it, games) }
    val mineVsBot = mine != null && (Tourney.isBot(mine.a) || Tourney.isBot(mine.b))
    val mineReady = mine != null && (mineVsBot || mine.room.isNotBlank())
    val champ = Tourney.champion(games, players, cfg)
    if (t != null && status == "lobby") {
        TourLobby(
            who = who,
            host = t.rStr("host") == who,
            joined = joined,
            bots = bots,
            botLevel = botLevel,
            cfg = cfg,
            onSave = { HandTourLive.setCfg(id, it) },
            onAddBot = { HandTourLive.addBot(id, who) },
            onRemoveBot = { HandTourLive.removeBot(id, who) },
            onBotLevel = { HandTourLive.setBotLevel(id, who, it) },
            onJoin = { HandTourLive.join(id, who) },
            onStart = { HandTourLive.startNow(id, who) },
            onBack = onBack,
        )
        return
    }
    Box(Modifier.fillMaxSize().background(Brand.Charcoal).pointerInput(id) { detectTapGestures { } }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(top = 28.dp, bottom = 140.dp, start = 18.dp, end = 18.dp)) {
            BasicText(
                when {
                    t == null -> "Opening"
                    champ != null -> "$champ wins"
                    status == "playoff" -> "Playoffs"
                    else -> "League"
                },
                style = brandType(900, 44.sp),
            )
            Spacer(Modifier.height(18.dp))
            if (t != null) {
                // your match
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(if (mineReady) Brand.Orange else Brand.Black).padding(16.dp)) {
                    val ink = if (mineReady) Brand.Black else Brand.White
                    when {
                        Tourney.finished(games, players, cfg) -> BasicText(
                            if (players.any { Tourney.isBot(it) }) "That is the tournament." else "That is the tournament. The games are in the match history.",
                            style = brandType(700, 16.sp, ink),
                        )
                        mine == null -> BasicText("Waiting for the others to finish before your next game.", style = brandType(700, 16.sp, ink))
                        mineVsBot -> {
                            BasicText("YOUR GAME", style = brandType(900, 12.sp, Brand.Black))
                            Spacer(Modifier.height(4.dp))
                            BasicText("${mine.a} v ${mine.b}", style = brandType(900, 30.sp, Brand.Black))
                            Spacer(Modifier.height(10.dp))
                            BrandPill("Play", fill = Brand.Black, ink = Brand.White) { botMatch = mine }
                        }
                        mine.room.isBlank() -> BasicText(
                            if (mine.a == who) "Opening your room against ${mine.b}." else "${mine.a} is opening the room. It shows here in a moment.",
                            style = brandType(700, 16.sp, ink),
                        )
                        else -> {
                            BasicText("YOUR GAME", style = brandType(900, 12.sp, Brand.Black))
                            Spacer(Modifier.height(4.dp))
                            BasicText("${mine.a} v ${mine.b}", style = brandType(900, 30.sp, Brand.Black))
                            Spacer(Modifier.height(10.dp))
                            BrandPill("Play", fill = Brand.Black, ink = Brand.White) { open = mine.room }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
                BasicText("TABLE", style = brandType(900, 12.sp, Brand.White))
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                    BasicText("", Modifier.weight(1f), style = brandType(700, 12.sp, Brand.White))
                    listOf("P", "W", "L", "T", "PTS", "RD").forEach { BasicText(it, Modifier.width(34.dp), style = brandType(900, 12.sp, Brand.White)) }
                }
                Tourney.table(games, players, cfg).forEachIndexed { i, r ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        BasicText(
                            "${i + 1}  ${r.name}",
                            Modifier.weight(1f),
                            style = brandType(900, 18.sp, if (Tourney.isBot(r.name)) Brand.White else inkOf(r.name)),
                        )
                        listOf(r.played, r.won, r.lost, r.tied, r.pts, r.diff).forEach { BasicText("$it", Modifier.width(34.dp), style = brandType(700, 15.sp, Brand.White)) }
                    }
                }
                games.groupBy { it.stage to (if (it.stage == "L") it.round else 0) }.forEach { (k, gs) ->
                    Spacer(Modifier.height(24.dp))
                    BasicText(Tourney.title(k.first, k.second, cfg), style = brandType(900, 12.sp, Brand.White))
                    Spacer(Modifier.height(6.dp))
                    gs.forEach { g ->
                        val involved = g.a == who || g.b == who
                        val ready = Tourney.playable(g, games)
                        val botVsBot = Tourney.isBot(g.a) && Tourney.isBot(g.b)
                        val humanVsBot = involved && (Tourney.isBot(g.a) || Tourney.isBot(g.b))
                        val canOpen = g.room.isNotBlank() && !g.done && !botVsBot && !(Tourney.isBot(g.a) || Tourney.isBot(g.b))
                        val tail = when {
                            g.w == "tie" -> "TIE ${g.ra}-${g.rb}"
                            g.done -> "${g.w} won ${maxOf(g.ra, g.rb)}-${minOf(g.ra, g.rb)}".uppercase()
                            canOpen -> if (involved) "LIVE" else "WATCH"
                            ready && (Tourney.isBot(g.a) || Tourney.isBot(g.b)) -> "VS BOT"
                            ready -> "NEXT"
                            else -> "LATER"
                        }
                        Row(
                            Modifier.fillMaxWidth().then(if (canOpen) Modifier.press(g.key) { open = g.room } else Modifier)
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText("${g.a} v ${g.b}", Modifier.weight(1f), style = brandType(if (involved) 900 else 500, 17.sp, Brand.White))
                            when {
                                !g.done && ready && botVsBot && inTour -> BrandPill("SIM", fill = Brand.Orange, ink = Brand.Black) {
                                    val res = HandBot.simulateMatch(g.a, g.b, cfg.overs * 6, cfg.wickets, botLevel)
                                    HandTourLive.settleDirect(id, g.key, res.ra, res.rb)
                                }
                                !g.done && ready && humanVsBot -> BrandPill("PLAY", fill = Brand.Orange, ink = Brand.Black) {
                                    botMatch = g
                                }
                                else -> BasicText(
                                    tail,
                                    style = brandType(900, 12.sp, if (tail == "LIVE" || tail == "WATCH") Brand.Orange else Brand.White),
                                )
                            }
                        }
                    }
                }
                val tw = if (cfg.po == "final" && players.size >= 4) Tourney.tieWinner(games, "T", cfg) else null
                if (tw != null) {
                    Spacer(Modifier.height(18.dp))
                    BasicText("$tw takes third.", style = brandType(700, 15.sp, Brand.White))
                }
            }
        }
        BackPill(onBack, Modifier.align(Alignment.BottomStart))
    }
}
