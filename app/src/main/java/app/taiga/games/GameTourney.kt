package app.taiga.games

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

/** Bot seats available in Battleship and Chain Reaction tournaments (max 2). */
val GAME_TOUR_BOTS = listOf("BOT 1", "BOT 2")

fun isGameTourBot(name: String): Boolean = name in GAME_TOUR_BOTS

enum class GameTourKind(
    val collection: String,
    val roomCollection: String,
    val label: String,
    val modeTitle: String,
    val modes: List<Pair<String, String>>,
    val defaultMode: String,
    val scoreHeader: String,
) {
    BATTLESHIP(
        collection = "bship_tour",
        roomCollection = "battleship",
        label = "Battleship",
        modeTitle = "Board",
        modes = listOf("BLITZ" to "8x8", "CLASSIC" to "10x10"),
        defaultMode = "CLASSIC",
        scoreHeader = "SH",
    ),
    CHAIN_REACTION(
        collection = "chain_tour",
        roomCollection = "chainrx",
        label = "Chain Reaction",
        modeTitle = "Board",
        modes = listOf("BLITZ" to "5x7", "CLASSIC" to "6x9", "CHAOS" to "8x12"),
        defaultMode = "CLASSIC",
        scoreHeader = "OB",
    ),
}

data class GameTourSimResult(
    val winner: String,
    val ra: Int,
    val rb: Int,
    val summary: String,
)

/** Active fixture being played (either live vs bot or inside an online room). */
data class GameTourLaunch(
    val game: TGame,
    val mode: String,
    val isBotMatch: Boolean,
    val roomId: String?,
)

/** Deterministic bot-vs-bot match simulators powered directly by the game engines. */
object GameTourSim {
    fun seedFor(tourId: String, gameKey: String): Long =
        (tourId.hashCode().toLong() * 1_000_003L) xor (gameKey.hashCode().toLong() * 31_337L)

    fun simulate(kind: GameTourKind, tourId: String, g: TGame, modeName: String): GameTourSimResult =
        when (kind) {
            GameTourKind.BATTLESHIP -> simulateBattleship(g, modeName, seedFor(tourId, g.key))
            GameTourKind.CHAIN_REACTION -> simulateChainReaction(g, modeName, seedFor(tourId, g.key))
        }

    fun simulateBattleship(g: TGame, modeName: String, seed: Long): GameTourSimResult {
        val mode = runCatching { BattleshipEngine.Mode.valueOf(modeName) }
            .getOrDefault(BattleshipEngine.Mode.CLASSIC)
        val rng = Random(seed)
        val f0 = BattleshipEngine.randomizeFleet(mode, rng)
        val f1 = BattleshipEngine.randomizeFleet(mode, rng)
        var m = BattleshipEngine.newMatch(mode, listOf(g.a, g.b), vsBot = true, rng = rng).copy(
            phase = BattleshipEngine.Phase.PLAYING,
            turnIdx = 0,
            fleets = listOf(f0, f1),
        )
        var safety = 0
        val maxTurns = mode.size * mode.size * 3
        while (m.winnerIdx == null && safety < maxTurns) {
            safety++
            val pick = BattleshipEngine.pickBotShot(m, botIdx = m.turnIdx, rng = rng) ?: break
            val res = BattleshipEngine.fireShot(m, m.turnIdx, pick.first, pick.second) ?: break
            m = res.match
        }
        val wIdx = m.winnerIdx ?: if (m.hitTotal(0) >= m.hitTotal(1)) 0 else 1
        val rawA = m.fleets[1].sunkShips(m.shotsBy[0], mode.size).size
        val rawB = m.fleets[0].sunkShips(m.shotsBy[1], mode.size).size
        val ra = if (wIdx == 0) maxOf(rawA, rawB + 1) else rawA
        val rb = if (wIdx == 1) maxOf(rawB, rawA + 1) else rawB
        val winner = if (wIdx == 0) g.a else g.b
        return GameTourSimResult(
            winner = winner,
            ra = ra,
            rb = rb,
            summary = "$winner won ${maxOf(ra, rb)}-${minOf(ra, rb)} in ${m.moveCount} shots",
        )
    }

    fun simulateChainReaction(g: TGame, modeName: String, seed: Long): GameTourSimResult {
        val size = runCatching { ChainReactionEngine.BoardSize.valueOf(modeName) }
            .getOrDefault(ChainReactionEngine.BoardSize.CLASSIC)
        val rng = Random(seed)
        var m = ChainReactionEngine.newMatch(size, listOf(g.a, g.b), vsBot = true)
        // Deterministic varied corner openings so fixtures do not replay identical boards.
        val firstCorner = rng.nextInt(4)
        val c0 = ChainReactionEngine.cornerCell(firstCorner, size)
        ChainReactionEngine.simulateMove(m, c0.first, c0.second)?.let {
            m = ChainReactionEngine.applyResult(m, it)
        }
        val secondCorner = (firstCorner + 1 + rng.nextInt(3)) % 4
        val c1 = ChainReactionEngine.cornerCell(secondCorner, size)
        if (ChainReactionEngine.isLegalMove(m, c1.first, c1.second)) {
            ChainReactionEngine.simulateMove(m, c1.first, c1.second)?.let {
                m = ChainReactionEngine.applyResult(m, it)
            }
        }
        var safety = 0
        while (m.winnerIdx == null && safety < 400) {
            safety++
            val pick = ChainReactionEngine.pickBotMove(m) ?: break
            val res = ChainReactionEngine.simulateMove(m, pick.first, pick.second) ?: break
            m = ChainReactionEngine.applyResult(m, res)
        }
        val rawA = m.orbCount(0)
        val rawB = m.orbCount(1)
        val wIdx = m.winnerIdx ?: if (rawA >= rawB) 0 else 1
        val ra = if (wIdx == 0) maxOf(rawA, rawB + 1) else rawA
        val rb = if (wIdx == 1) maxOf(rawB, rawA + 1) else rawB
        val winner = if (wIdx == 0) g.a else g.b
        return GameTourSimResult(
            winner = winner,
            ra = ra,
            rb = rb,
            summary = "$winner won ${maxOf(ra, rb)}-${minOf(ra, rb)} in ${m.moveCount} moves",
        )
    }
}

/** Shared Firestore controller for `bship_tour/{id}` and `chain_tour/{id}`. */
object GameTourLive {
    private val db get() = runCatching { FirebaseFirestore.getInstance() }.getOrNull()
    private fun ref(coll: String, id: String) = db?.collection(coll)?.document(id)
    private fun allowed(name: String) = name in ORDER || name in GAME_TOUR_BOTS

    fun fresh(host: String, id: Long, defaultMode: String): Map<String, Any> = mapOf(
        "host" to host,
        "at" to id,
        "status" to "lobby",
        "mode" to defaultMode,
        "players" to listOf(host),
        "joined" to listOf(host),
        "seen" to RoomPresence.fresh(host),
        "games" to emptyMap<String, Any>(),
        "cfg" to TCfg().toMap(),
    )

    fun create(coll: String, id: String, data: Map<String, Any>) {
        ref(coll, id)?.set(data)
    }

    fun listAll(coll: String, onChange: (List<Pair<String, Map<String, Any?>>>) -> Unit): () -> Unit {
        val store = db ?: return {}
        val reg = store.collection(coll).addSnapshotListener { s, _ ->
            if (s != null) {
                val list = s.documents.mapNotNull { d -> d.data?.let { d.id to it } }
                    .sortedByDescending { (it.second["at"] as? Number)?.toLong() ?: 0L }
                onChange(list)
            }
        }
        return { reg.remove() }
    }

    fun listen(coll: String, id: String, onChange: (Map<String, Any?>) -> Unit): () -> Unit {
        val rf = ref(coll, id) ?: return {}
        val reg = rf.addSnapshotListener { s, _ -> s?.data?.let(onChange) }
        return { reg.remove() }
    }

    fun setCfg(coll: String, id: String, cfg: TCfg) {
        val store = db ?: return
        val r = store.collection(coll).document(id)
        store.runTransaction<Boolean> { tx ->
            val cur = tx.get(r).data ?: return@runTransaction false
            if (cur["status"] != "lobby") return@runTransaction false
            tx.update(r, "cfg", cfg.toMap())
            true
        }
    }

    fun setMode(coll: String, id: String, mode: String) {
        val store = db ?: return
        val r = store.collection(coll).document(id)
        store.runTransaction<Boolean> { tx ->
            val cur = tx.get(r).data ?: return@runTransaction false
            if (cur["status"] != "lobby") return@runTransaction false
            tx.update(r, "mode", mode)
            true
        }
    }

    private fun orderedRoster(joined: List<String>): List<String> =
        ORDER.filter { it in joined } + GAME_TOUR_BOTS.filter { it in joined }

    /** Human joins a lobby seat (up to 4 humans + 2 bots = 6 total); starts automatically when 4 humans join with no bots or 6 total fill up. */
    fun join(coll: String, id: String, me: String) {
        val store = db ?: return
        val r = store.collection(coll).document(id)
        store.runTransaction<Boolean> { tx ->
            val cur = tx.get(r).data ?: return@runTransaction false
            val joined = (cur["joined"] as? List<*>)?.map { it.toString() }.orEmpty()
            val humanCount = joined.count { it in ORDER }
            if (cur["status"] != "lobby" || me !in ORDER || me in joined || humanCount >= Tourney.MAX_HUMANS || joined.size >= Tourney.MAX_TOTAL) {
                return@runTransaction false
            }
            val now = joined + me
            val botCount = now.count { isGameTourBot(it) }
            val up = mutableMapOf<String, Any>("joined" to now)
            if (now.size >= Tourney.MAX_TOTAL || (botCount == 0 && now.size >= Tourney.MAX_HUMANS)) {
                val ordered = orderedRoster(now)
                val cfg = TCfg.parse(cur["cfg"] as? Map<String, Any?>)
                up["status"] = "league"
                up["players"] = ordered
                up["games"] = Tourney.league(ordered.shuffled(), cfg.meet)
            } else {
                up["players"] = orderedRoster(now)
            }
            tx.update(r, up)
            true
        }
    }

    /** Host toggles a bot (`BOT 1` or `BOT 2`) in or out of the lobby (max 2 bots, max 6 total). */
    fun toggleBot(coll: String, id: String, host: String, botName: String) {
        if (botName !in GAME_TOUR_BOTS) return
        val store = db ?: return
        val r = store.collection(coll).document(id)
        store.runTransaction<Boolean> { tx ->
            val cur = tx.get(r).data ?: return@runTransaction false
            if (cur["status"] != "lobby" || cur["host"] != host) return@runTransaction false
            val joined = (cur["joined"] as? List<*>)?.map { it.toString() }.orEmpty()
            val next = if (botName in joined) {
                joined - botName
            } else {
                val botCount = joined.count { isGameTourBot(it) }
                if (joined.size >= Tourney.MAX_TOTAL || botCount >= Tourney.MAX_BOTS) return@runTransaction false
                joined + botName
            }
            tx.update(r, mapOf("joined" to next, "players" to orderedRoster(next)))
            true
        }
    }

    /** Starts the tournament when 3..6 participants (humans + bots) are in. */
    fun startNow(coll: String, id: String, me: String) {
        val store = db ?: return
        val r = store.collection(coll).document(id)
        store.runTransaction<Boolean> { tx ->
            val cur = tx.get(r).data ?: return@runTransaction false
            val joined = (cur["joined"] as? List<*>)?.map { it.toString() }.orEmpty()
            if (cur["status"] != "lobby" || me !in joined || joined.size !in 3..Tourney.MAX_TOTAL) return@runTransaction false
            val ordered = orderedRoster(joined)
            val cfg = TCfg.parse(cur["cfg"] as? Map<String, Any?>)
            val seed = id.hashCode().toLong() xor ordered.joinToString(",").hashCode().toLong()
            tx.update(
                r,
                mapOf(
                    "status" to "league",
                    "players" to ordered,
                    "games" to Tourney.league(ordered.shuffled(Random(seed)), cfg.meet),
                ),
            )
            true
        }
    }

    /** Claims the online room ID for a human-vs-human fixture once. */
    fun claim(coll: String, id: String, key: String, room: String) {
        val store = db ?: return
        val r = store.collection(coll).document(id)
        store.runTransaction<Boolean> { tx ->
            val cur = tx.get(r).data ?: return@runTransaction false
            val g = Tourney.parse(cur["games"] as? Map<String, Any?>).firstOrNull { it.key == key } ?: return@runTransaction false
            if (g.room.isNotBlank()) return@runTransaction false
            tx.update(r, "games.$key.room", room)
            true
        }
    }

    /** Idempotently records a finished fixture result and advances playoffs/champion. */
    fun settleResult(coll: String, id: String, key: String, winner: String, ra: Int, rb: Int) {
        val store = db ?: return
        val r = store.collection(coll).document(id)
        store.runTransaction<Boolean> { tx ->
            val cur = tx.get(r).data ?: return@runTransaction false
            val players = (cur["players"] as? List<*>)?.map { it.toString() }?.filter { allowed(it) }.orEmpty()
            if (players.size < 3) return@runTransaction false
            val games = Tourney.parse(cur["games"] as? Map<String, Any?>)
            val g = games.firstOrNull { it.key == key } ?: return@runTransaction false
            if (g.done) return@runTransaction false
            val safeW = if (winner == g.a || winner == g.b || winner == "tie") winner else {
                when {
                    ra > rb -> g.a
                    rb > ra -> g.b
                    else -> "tie"
                }
            }
            val cfg = TCfg.parse(cur["cfg"] as? Map<String, Any?>)
            val now = games.map { if (it.key == key) it.copy(w = safeW, ra = ra, rb = rb) else it }
            val up = mutableMapOf<String, Any>(
                "games.$key.w" to safeW,
                "games.$key.ra" to ra.toLong(),
                "games.$key.rb" to rb.toLong(),
            )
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
            true
        }
    }

    /** Extracts real scores from a finished Battleship or Chain Reaction online room doc and settles it. */
    fun settleFromRoom(kind: GameTourKind, tourId: String, g: TGame, room: Map<String, Any?>) {
        if (room["status"] != "done") return
        when (kind) {
            GameTourKind.BATTLESHIP -> {
                val m = BattleshipEngine.fromDoc(room) ?: return
                val wIdx = m.winnerIdx ?: return
                val winner = m.players.getOrNull(wIdx) ?: return
                val idxA = m.players.indexOf(g.a).takeIf { it >= 0 } ?: 0
                val idxB = m.players.indexOf(g.b).takeIf { it >= 0 } ?: 1
                val ra = m.fleets[m.opponentOf(idxA)].sunkShips(m.shotsBy[idxA], m.mode.size).size
                val rb = m.fleets[m.opponentOf(idxB)].sunkShips(m.shotsBy[idxB], m.mode.size).size
                settleResult(kind.collection, tourId, g.key, winner, ra, rb)
            }
            GameTourKind.CHAIN_REACTION -> {
                val players = (room["players"] as? List<*>)?.mapNotNull { it?.toString() } ?: return
                val wIdx = (room["winnerIdx"] as? Number)?.toInt() ?: return
                if (wIdx !in players.indices) return
                val size = runCatching { ChainReactionEngine.BoardSize.valueOf(room["size"]?.toString() ?: "") }
                    .getOrDefault(ChainReactionEngine.BoardSize.CLASSIC)
                val grid = ChainReactionEngine.decodeGrid(room["grid"]?.toString().orEmpty(), size)
                val idxA = players.indexOf(g.a).takeIf { it >= 0 } ?: 0
                val idxB = players.indexOf(g.b).takeIf { it >= 0 } ?: 1
                val ra = grid.sumOf { if (it.owner == idxA) it.count else 0 }
                val rb = grid.sumOf { if (it.owner == idxB) it.count else 0 }
                val winner = players[wIdx]
                val finalRa = if (winner == g.a) maxOf(ra, rb + 1) else ra
                val finalRb = if (winner == g.b) maxOf(rb, ra + 1) else rb
                settleResult(kind.collection, tourId, g.key, winner, finalRa, finalRb)
            }
        }
    }
}

/** Collapsible setting row matching Concept 1 / HandTour poster lobby. */
@Composable
private fun GameTourRow(
    title: String,
    value: String,
    open: Boolean,
    onToggle: () -> Unit,
    choices: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().press(title) { onToggle() }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicText(title, style = brandType(500, 26.sp, Brand.White))
        if (value.isNotEmpty()) BasicText(value, style = brandType(900, 26.sp, Brand.White))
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

/** Choice inside an opened lobby row; asterisk marks the selected option. */
@Composable
private fun GameTourPick(label: String, on: Boolean, enabled: Boolean, onPick: () -> Unit) {
    Row(
        Modifier.then(if (enabled) Modifier.press(label) { onPick() } else Modifier).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(label, style = brandType(900, 20.sp, if (on) Brand.Orange else Brand.White), maxLines = 1)
        if (on) Asterisk(Modifier.padding(start = 4.dp).size(13.dp), Brand.Orange)
    }
}

@Composable
private fun GameTourLobby(
    kind: GameTourKind,
    who: String,
    isHost: Boolean,
    joined: List<String>,
    mode: String,
    cfg: TCfg,
    onSetMode: (String) -> Unit,
    onSave: (TCfg) -> Unit,
    onToggleBot: (String) -> Unit,
    onJoin: () -> Unit,
    onStart: () -> Unit,
    onBack: () -> Unit,
) {
    var open by remember { mutableStateOf("") }
    fun toggle(key: String) {
        open = if (open == key) "" else key
    }
    val humanCount = joined.count { it in ORDER }
    val botCount = joined.count { isGameTourBot(it) }
    val canJoin = who !in joined && who in ORDER && humanCount < Tourney.MAX_HUMANS && joined.size < Tourney.MAX_TOTAL
    val canStart = isHost && who in joined && joined.size in 3..Tourney.MAX_TOTAL
    val playoffs = listOf("final" to "Final", "semis" to "Semis", "ipl" to "Q&E", "none" to "None")
    val modeLabel = kind.modes.firstOrNull { it.first == mode }?.second ?: kind.modes.first().second
    val density = LocalDensity.current

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Brand.Charcoal)
            .pointerInput(Unit) { detectTapGestures { } }
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Scales to fit; never scrolls.
        val k = minOf(1f, maxHeight.value / 780f, maxWidth.value / 390f)
        CompositionLocalProvider(LocalDensity provides Density(density.density * k, fontScale = 1f)) {
            Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    BasicText("$humanCount/${Tourney.MAX_HUMANS}", style = brandType(900, 44.sp, Brand.White))
                    if (botCount > 0) {
                        BasicText(" +$botCount", style = brandType(900, 34.sp, Brand.Orange))
                    }
                    BasicText(" in", style = brandType(500, 44.sp, Brand.White))
                }
                BasicText(kind.label.uppercase(), style = brandType(700, 12.sp, Brand.Orange), maxLines = 1)
                Spacer(Modifier.height(6.dp))
                ORDER.forEach { p ->
                    val inn = p in joined
                    BasicText(
                        if (inn) "$p +" else p,
                        Modifier.padding(vertical = 3.dp),
                        style = brandType(900, 22.sp, if (inn) Brand.Orange else Brand.White),
                        maxLines = 1,
                    )
                }
                Row(
                    Modifier.padding(top = 2.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GAME_TOUR_BOTS.forEach { b ->
                        val inn = b in joined
                        val canToggle = isHost && (inn || (joined.size < Tourney.MAX_TOTAL && botCount < Tourney.MAX_BOTS))
                        BasicText(
                            if (inn) "$b +" else b,
                            Modifier
                                .then(if (canToggle) Modifier.press("bot_$b") { onToggleBot(b) } else Modifier)
                                .padding(vertical = 3.dp),
                            style = brandType(900, 22.sp, if (inn) Brand.Orange else Brand.White),
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                GameTourRow(kind.modeTitle, modeLabel, open == "mode", { toggle("mode") }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        kind.modes.forEach { (key, lbl) ->
                            GameTourPick(lbl, mode == key, isHost) { onSetMode(key) }
                        }
                    }
                }
                GameTourRow("Meetings", "${cfg.meet}×", open == "meet", { toggle("meet") }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        listOf(1, 2).forEach { v -> GameTourPick("${v}×", cfg.meet == v, isHost) { onSave(cfg.copy(meet = v)) } }
                    }
                }
                GameTourRow("Points", "", open == "points", { toggle("points") }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf(2, 3).forEach { v -> GameTourPick("$v", cfg.win == v, isHost) { onSave(cfg.copy(win = v)) } }
                        BasicText("FOR A WIN", style = brandType(500, 16.sp, Brand.White))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf(0, 1).forEach { v -> GameTourPick("$v", cfg.tie == v, isHost) { onSave(cfg.copy(tie = v)) } }
                        BasicText("FOR A DRAW", style = brandType(500, 16.sp, Brand.White))
                    }
                }
                GameTourRow(
                    "Playoffs",
                    playoffs.firstOrNull { it.first == cfg.po }?.second ?: "",
                    open == "po",
                    { toggle("po") },
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        playoffs.forEach { (v, label) -> GameTourPick(label, cfg.po == v, isHost) { onSave(cfg.copy(po = v)) } }
                    }
                    if (cfg.po != "none") {
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            GameTourPick("One game", cfg.bo == 1, isHost) { onSave(cfg.copy(bo = 1)) }
                            GameTourPick("Best of 3", cfg.bo == 3, isHost) { onSave(cfg.copy(bo = 3)) }
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                BasicText(
                    when {
                        canJoin -> "Tap the arrow to join."
                        isHost && joined.size < 3 -> "Need 3+ in. Tap BOT 1 or BOT 2 to add."
                        !isHost -> "The host picks these and starts."
                        else -> "Tap the arrow to start."
                    },
                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    style = brandType(700, 13.sp, Brand.White),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Box(Modifier.size(68.dp).press("back") { onBack() }) {
                        ArrowGlyph(68.dp, Brand.White, forward = false)
                    }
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

@Composable
fun GameTourScreen(
    kind: GameTourKind,
    id: String,
    who: String,
    onBack: () -> Unit,
    createOnlineRoom: (roomId: String, g: TGame, mode: String) -> Unit,
    matchContent: @Composable (launch: GameTourLaunch, onSettled: (winner: String, ra: Int, rb: Int) -> Unit, onClose: () -> Unit) -> Unit,
) {
    var tour by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var launch by remember { mutableStateOf<GameTourLaunch?>(null) }
    var simBusyKey by remember { mutableStateOf<String?>(null) }
    var simNote by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    DisposableEffect(kind.collection, id) {
        val off = GameTourLive.listen(kind.collection, id) { tour = it }
        onDispose { off() }
    }

    val t = tour
    val status = t?.rStr("status") ?: ""
    val isHost = t?.rStr("host") == who
    val mode = t?.rStr("mode")?.takeIf { m -> kind.modes.any { it.first == m } } ?: kind.defaultMode
    val joined = t?.rNames("joined").orEmpty()
    val players = t?.rNames("players")?.filter { it in ORDER || it in GAME_TOUR_BOTS }.orEmpty()
        .ifEmpty { ORDER.filter { it in joined } + GAME_TOUR_BOTS.filter { it in joined } }
    val games = Tourney.parse(t?.get("games") as? Map<String, Any?>)
    val cfg = TCfg.parse(t?.get("cfg") as? Map<String, Any?>)

    BackHandler(onBack = { if (launch != null) launch = null else onBack() })
    if (status != "done") RoomHeartbeat(kind.collection, id, who)

    // Listen to live human-vs-human rooms and settle any finished game idempotently.
    val liveKey = games.filter { it.room.isNotBlank() && !it.done && !isGameTourBot(it.a) && !isGameTourBot(it.b) }
        .joinToString(",") { "${it.key}:${it.room}" }
    DisposableEffect(liveKey) {
        val offs = games.filter { it.room.isNotBlank() && !it.done && !isGameTourBot(it.a) && !isGameTourBot(it.b) }.map { g ->
            GamesCloud.listenDocument(kind.roomCollection, g.room) { doc ->
                if (doc != null && doc["status"] == "done") {
                    GameTourLive.settleFromRoom(kind, id, g, doc)
                }
            }
        }
        onDispose { offs.forEach { it() } }
    }

    // First-named human opens the room for human-vs-human fixtures when playable.
    val toOpen = games.firstOrNull {
        it.a == who && !isGameTourBot(it.b) && it.room.isBlank() && Tourney.playable(it, games)
    }
    LaunchedEffect(toOpen?.key, mode) {
        if (toOpen != null) {
            val prefix = if (kind == GameTourKind.BATTLESHIP) "bst" else "crt"
            val roomId = "${prefix}_${System.currentTimeMillis()}"
            createOnlineRoom(roomId, toOpen, mode)
            GameTourLive.claim(kind.collection, id, toOpen.key, roomId)
        }
    }

    fun runBotSim(g: TGame) {
        if (simBusyKey != null || g.done) return
        simBusyKey = g.key
        scope.launch {
            val res = withContext(Dispatchers.Default) {
                GameTourSim.simulate(kind, id, g, mode)
            }
            GameTourLive.settleResult(kind.collection, id, g.key, res.winner, res.ra, res.rb)
            simNote = "${g.a} v ${g.b}: ${res.summary}"
            simBusyKey = null
        }
    }

    val activeLaunch = launch
    if (activeLaunch != null) {
        matchContent(
            activeLaunch,
            { winner, ra, rb ->
                GameTourLive.settleResult(kind.collection, id, activeLaunch.game.key, winner, ra, rb)
            },
            { launch = null },
        )
        return
    }

    if (t != null && status == "lobby") {
        GameTourLobby(
            kind = kind,
            who = who,
            isHost = isHost,
            joined = joined,
            mode = mode,
            cfg = cfg,
            onSetMode = { GameTourLive.setMode(kind.collection, id, it) },
            onSave = { GameTourLive.setCfg(kind.collection, id, it) },
            onToggleBot = { GameTourLive.toggleBot(kind.collection, id, who, it) },
            onJoin = { GameTourLive.join(kind.collection, id, who) },
            onStart = { GameTourLive.startNow(kind.collection, id, who) },
            onBack = onBack,
        )
        return
    }

    val champ = Tourney.champion(games, players, cfg)
    val done = t != null && Tourney.finished(games, players, cfg)
    val mine = games.firstOrNull { (it.a == who || it.b == who) && Tourney.playable(it, games) }
    val nextBotGame = games.firstOrNull { isGameTourBot(it.a) && isGameTourBot(it.b) && Tourney.playable(it, games) }
    val modeLabel = kind.modes.firstOrNull { it.first == mode }?.second ?: mode

    Box(
        Modifier
            .fillMaxSize()
            .background(Brand.Charcoal)
            .pointerInput(Unit) { detectTapGestures { } }
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 14.dp)
                .padding(bottom = 84.dp),
        ) {
            BasicText(
                when {
                    t == null -> "Opening"
                    champ != null -> "$champ wins"
                    status == "playoff" -> "Playoffs"
                    else -> "League"
                },
                style = brandType(900, 44.sp, Brand.White),
                maxLines = 1,
            )
            BasicText(
                "${kind.label.uppercase()} · $modeLabel · ${cfg.meet}×",
                style = brandType(700, 13.sp, Brand.Orange),
                maxLines = 1,
            )
            Spacer(Modifier.height(16.dp))

            if (t != null) {
                val mineVsBot = mine != null && (isGameTourBot(mine.a) || isGameTourBot(mine.b))
                val mineReady = mine != null && (mineVsBot || mine.room.isNotBlank())
                val bannerFill = if (mineReady || (mine == null && nextBotGame != null && !done)) Brand.Orange else Brand.Black
                val bannerInk = if (bannerFill == Brand.Orange) Brand.Black else Brand.White

                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(bannerFill)
                        .padding(16.dp),
                ) {
                    when {
                        done -> BasicText(
                            "Tournament finished. ${champ ?: ""} takes the title.",
                            style = brandType(700, 15.sp, bannerInk),
                        )
                        mine != null && mineReady -> {
                            BasicText("YOUR GAME", style = brandType(900, 12.sp, Brand.Black))
                            Spacer(Modifier.height(4.dp))
                            BasicText("${mine.a} v ${mine.b}", style = brandType(900, 28.sp, Brand.Black), maxLines = 1)
                            Spacer(Modifier.height(10.dp))
                            BrandPill("Play", fill = Brand.Black, ink = Brand.White) {
                                launch = GameTourLaunch(
                                    game = mine,
                                    mode = mode,
                                    isBotMatch = mineVsBot,
                                    roomId = if (mineVsBot) null else mine.room,
                                )
                            }
                        }
                        mine != null -> BasicText(
                            if (mine.a == who) "Opening your room against ${mine.b}."
                            else "${mine.a} is opening the room. Wait a moment.",
                            style = brandType(700, 15.sp, bannerInk),
                        )
                        nextBotGame != null -> {
                            BasicText("BOT MATCH", style = brandType(900, 12.sp, Brand.Black))
                            Spacer(Modifier.height(4.dp))
                            BasicText("${nextBotGame.a} v ${nextBotGame.b}", style = brandType(900, 28.sp, Brand.Black), maxLines = 1)
                            Spacer(Modifier.height(10.dp))
                            BrandPill(
                                if (simBusyKey == nextBotGame.key) "Simming…" else "Sim",
                                fill = Brand.Black,
                                ink = Brand.White,
                            ) {
                                runBotSim(nextBotGame)
                            }
                        }
                        else -> BasicText(
                            "Waiting for the other players to finish.",
                            style = brandType(700, 15.sp, bannerInk),
                        )
                    }
                }

                if (simNote.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    BasicText(simNote, style = brandType(700, 13.sp, Brand.Orange), maxLines = 1)
                }

                Spacer(Modifier.height(22.dp))
                BasicText("TABLE", style = brandType(900, 13.sp, Brand.Orange))
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                    BasicText("PLAYER", Modifier.weight(1f), style = brandType(700, 12.sp, Brand.White))
                    listOf("P", "W", "L", "T", "PTS", kind.scoreHeader).forEach { col ->
                        BasicText(col, Modifier.width(34.dp), style = brandType(900, 12.sp, Brand.White))
                    }
                }
                Tourney.table(games, players, cfg).forEachIndexed { i, r ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(
                            "${i + 1}  ${r.name}",
                            Modifier.weight(1f),
                            style = brandType(900, 18.sp, if (r.name == who || i == 0) Brand.Orange else Brand.White),
                            maxLines = 1,
                        )
                        listOf(r.played, r.won, r.lost, r.tied, r.pts, r.diff).forEach { v ->
                            BasicText("$v", Modifier.width(34.dp), style = brandType(700, 15.sp, Brand.White))
                        }
                    }
                }

                games.groupBy { it.stage to (if (it.stage == Tourney.STAGE_LEAGUE) it.round else 0) }.forEach { (k, gs) ->
                    Spacer(Modifier.height(22.dp))
                    BasicText(Tourney.title(k.first, k.second, cfg), style = brandType(900, 13.sp, Brand.Orange))
                    Spacer(Modifier.height(6.dp))
                    gs.forEach { g ->
                        val isBotPair = isGameTourBot(g.a) && isGameTourBot(g.b)
                        val isBotMatch = isGameTourBot(g.a) || isGameTourBot(g.b)
                        val involved = g.a == who || g.b == who
                        val playable = Tourney.playable(g, games)
                        val canPlayBot = !g.done && isBotMatch && !isBotPair && involved && playable
                        val canSimBot = !g.done && isBotPair && playable
                        val canOpenRoom = !g.done && !isBotMatch && g.room.isNotBlank()

                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            BasicText(
                                "${g.a} v ${g.b}",
                                Modifier.weight(1f),
                                style = brandType(if (involved || canSimBot) 900 else 500, 17.sp, Brand.White),
                                maxLines = 1,
                            )
                            when {
                                g.w == "tie" -> BasicText("TIE ${g.ra}-${g.rb}", style = brandType(900, 12.sp, Brand.White))
                                g.done -> BasicText(
                                    "${g.w} ${maxOf(g.ra, g.rb)}-${minOf(g.ra, g.rb)}",
                                    style = brandType(900, 12.sp, Brand.White),
                                )
                                canSimBot -> BrandPill(
                                    if (simBusyKey == g.key) "Simming…" else "Sim",
                                    fill = Brand.Orange,
                                    ink = Brand.Black,
                                ) { runBotSim(g) }
                                canPlayBot -> BrandPill("Play", fill = Brand.Orange, ink = Brand.Black) {
                                    launch = GameTourLaunch(g, mode, isBotMatch = true, roomId = null)
                                }
                                canOpenRoom -> BrandPill(
                                    if (involved) "Play" else "Watch",
                                    fill = if (involved) Brand.Orange else Brand.Black,
                                    ink = if (involved) Brand.Black else Brand.White,
                                ) {
                                    launch = GameTourLaunch(g, mode, isBotMatch = false, roomId = g.room)
                                }
                                playable -> BasicText("NEXT", style = brandType(900, 12.sp, Brand.Orange))
                                else -> BasicText("LATER", style = brandType(700, 12.sp, Brand.White))
                            }
                        }
                    }
                }

                val tw = if (cfg.po == "final" && players.size >= 4) Tourney.tieWinner(games, "T", cfg) else null
                if (tw != null) {
                    Spacer(Modifier.height(16.dp))
                    BasicText("$tw takes third.", style = brandType(700, 15.sp, Brand.White))
                }
            }
            Spacer(Modifier.height(20.dp))
            FitText("TOURNEY", Brand.White, Modifier.fillMaxWidth(), maxSize = 64.sp)
        }

        BrandPill(
            "Back",
            Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = 18.dp),
            fill = Brand.Black,
            ink = Brand.White,
        ) { onBack() }
    }
}
