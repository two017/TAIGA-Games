package app.taiga.games

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TaigaGamesApp()
        }
    }
}

private enum class GameRoute { HOME, POOL3D, MARBLE_RACE, HAND_CRICKET, LUDO, DOTS, DAILY_WORD, SIGNAL_ROOM }

private data class GameTile(
    val route: GameRoute,
    val glyphKey: String,
    val title: String,
    val tag: String,
    val subtitle: String,
    val highlight: Boolean = false,
)

private val GAME_TILES = listOf(
    GameTile(
        GameRoute.POOL3D,
        "pool",
        "Pool 3D",
        "OPENGL ES 3.0 · 3D",
        "8-Ball, 2v2, Cutthroat, 9-Ball, Snooker, Rotation, Killer & online round-robin tournaments.",
        highlight = true,
    ),
    GameTile(
        GameRoute.MARBLE_RACE,
        "duel",
        "Marble Race",
        "OPENGL ES 3.0 · 3D",
        "Seeded 5-marble downhill 3D tracks with real Vortex Pinball funnel, bumpers & broadcast camera.",
    ),
    GameTile(
        GameRoute.HAND_CRICKET,
        "handc",
        "Hand Cricket",
        "ONLINE · TOURNAMENT · LOCAL",
        "Full three-mode suite with Allkin hand glyphs, 1v1 & 2v2 rooms, 3P/4P round-robin tournaments, live spectating, and upside-down same-phone play.",
    ),
    GameTile(
        GameRoute.LUDO,
        "ludo",
        "Ludo",
        "ONLINE · ONE PHONE",
        "Full TAIGA editorial board with rotating seats, marked tokens, hopping animations, tumbling die, hand stickers, chat, and local resume.",
    ),
    GameTile(
        GameRoute.DOTS,
        "dots",
        "Dots & Boxes",
        "4×4–7×7 · ASYNC",
        "Shared async matches, delete voting, spectating, and majority-rule stats.",
    ),
    GameTile(
        GameRoute.DAILY_WORD,
        "bingo",
        "Daily Word",
        "DAILY · SHARED",
        "Five-letter daily puzzle synced to the shared scoreboard.",
    ),
    GameTile(
        GameRoute.SIGNAL_ROOM,
        "duel",
        "Signal Room",
        "LAB · BAYES",
        "Interactive Bayesian updating lab and probability game.",
    ),
)

@Composable
fun TaigaGamesApp() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("taiga_games", Context.MODE_PRIVATE) }
    var who by remember { mutableStateOf(prefs.getString("who", "ARYR") ?: "ARYR") }
    var route by remember { mutableStateOf(GameRoute.HOME) }
    val hasFirebase = remember { GamesCloud.hasFirebase(ctx) }
    var authLoading by remember { mutableStateOf(hasFirebase) }
    var verified by remember { mutableStateOf(false) }
    var seatTakenElsewhere by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }
    var showClaim by remember { mutableStateOf(false) }

    fun refreshSeat() {
        if (!hasFirebase) return
        authLoading = true
        authError = null
        GamesCloud.checkSeat { res ->
            authLoading = false
            authError = res.error
            if (!res.name.isNullOrBlank()) {
                who = res.name
                prefs.edit().putString("who", res.name).apply()
                verified = !res.takenElsewhere
                seatTakenElsewhere = res.takenElsewhere
            } else {
                verified = false
                seatTakenElsewhere = false
            }
        }
    }

    LaunchedEffect(hasFirebase) {
        if (hasFirebase) refreshSeat()
    }

    val onlineReady = hasFirebase && verified && !seatTakenElsewhere
    val matchRepo = remember {
        MatchRepo { match ->
            if (onlineReady) {
                GamesCloud.setDocument("matches", match.id.toString(), mapOf(
                    "id" to match.id,
                    "game" to match.game,
                    "title" to match.title,
                    "date" to match.date,
                    "scores" to match.scores,
                    "order" to match.order,
                    "winner" to match.winner,
                    "margin" to match.margin,
                    "notes" to match.notes,
                    "source" to match.source,
                    "by" to match.by,
                    "at" to match.at,
                ))
            }
        }
    }

    when (route) {
        GameRoute.HOME -> {
            Column(
                Modifier.fillMaxSize().background(Black).statusBarsPadding().navigationBarsPadding()
                    .verticalScroll(rememberScrollState()).padding(18.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText("TAIGA GAMES", style = sans(800, 12.sp, Orange, tracking = 1.4.sp))
                    val statusText = when {
                        !hasFirebase -> "OFFLINE"
                        authLoading -> "CHECKING…"
                        seatTakenElsewhere -> "SEAT TAKEN · CLAIM"
                        verified -> "ONLINE · $who"
                        else -> "SIGN IN"
                    }
                    BasicText(
                        statusText,
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (onlineReady) Paper.copy(alpha = 0.08f) else Orange.copy(alpha = 0.16f))
                            .press("auth") { if (hasFirebase) showClaim = true }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        style = geo(700, 10.sp, if (onlineReady || seatTakenElsewhere || !verified) Orange else Paper.copy(alpha = 0.6f), tracking = 0.8.sp),
                    )
                }
                if (hasFirebase && (seatTakenElsewhere || authError != null || (!authLoading && !verified))) {
                    Spacer(Modifier.height(10.dp))
                    val msg = when {
                        seatTakenElsewhere -> "$who was claimed on another phone. Tap to re-verify your code."
                        authError != null -> "Auth issue: $authError"
                        else -> "Claim your TAIGA seat with your invite code to play online."
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Orange.copy(alpha = 0.14f))
                            .border(1.dp, Orange.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                            .press("claim_banner") { showClaim = true }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        BasicText(msg, style = sans(600, 12.sp, Orange, line = 16.sp))
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    BasicText("Pick a\ntable.", style = sans(900, 56.sp, Paper, tracking = (-2.4).sp, line = 52.sp))
                    HandSticker("victory", 54.dp, ink = Paper, accent = Orange)
                }
                Spacer(Modifier.height(18.dp))

                // Player identity strip (locked to verified Firestore seat once claimed; tap opens code claim!)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ORDER.forEach { p ->
                        val on = who == p
                        val accent = inkOf(p)
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                                .background(if (on) accent else Paper.copy(alpha = 0.08f))
                                .border(1.dp, if (on) accent else Paper.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                                .press(p) {
                                    if (hasFirebase) {
                                        showClaim = true
                                    } else {
                                        who = p
                                        prefs.edit().putString("who", p).apply()
                                    }
                                }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(p, style = sans(800, 12.sp, if (on) Black else Paper))
                        }
                    }
                }
                Spacer(Modifier.height(22.dp))

                GAME_TILES.forEach { tile ->
                    val bg = if (tile.highlight) Orange else Paper.copy(alpha = 0.07f)
                    val fg = if (tile.highlight) Black else Paper
                    val subFg = if (tile.highlight) Black.copy(alpha = 0.78f) else Paper.copy(alpha = 0.68f)
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 12.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(bg)
                            .border(1.dp, if (tile.highlight) Orange else Paper.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                            .press(tile.route) { route = tile.route }
                            .padding(18.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(Modifier.weight(1f)) {
                            BasicText(tile.tag, style = geo(700, 9.sp, if (tile.highlight) Black.copy(alpha = 0.72f) else Orange, tracking = 1.2.sp))
                            Spacer(Modifier.height(4.dp))
                            BasicText(tile.title, style = sans(900, 30.sp, fg, tracking = (-1).sp))
                            Spacer(Modifier.height(6.dp))
                            BasicText(tile.subtitle, style = sans(500, 13.sp, subFg, line = 18.sp))
                        }
                        Box(Modifier.padding(top = 6.dp).size(34.dp)) {
                            Glyph(tile.glyphKey, 34.dp, if (tile.highlight) Black else Orange)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
        GameRoute.POOL3D -> Pool3DGameScreen(
            who = who,
            onlineReady = onlineReady,
            onRequestAuth = { showClaim = true },
            onBack = { route = GameRoute.HOME },
        )
        GameRoute.MARBLE_RACE -> MarbleRaceScreen(who) { route = GameRoute.HOME }
        GameRoute.HAND_CRICKET -> HandCricketLive(who, matchRepo, onlineReady) { route = GameRoute.HOME }
        GameRoute.LUDO -> LudoHub(who, matchRepo, onlineReady) { route = GameRoute.HOME }
        GameRoute.DOTS -> DotsBoxesScreen(who, onlineReady) { route = GameRoute.HOME }
        GameRoute.DAILY_WORD -> DailyWordScreen(who, onlineReady) { route = GameRoute.HOME }
        GameRoute.SIGNAL_ROOM -> SignalRoomScreen { route = GameRoute.HOME }
    }

    if (showClaim) {
        SeatClaimDialog(
            current = if (verified) who else null,
            onClaimed = { name ->
                who = name
                verified = true
                seatTakenElsewhere = false
                authError = null
                prefs.edit().putString("who", name).apply()
                showClaim = false
            },
            onDismiss = { showClaim = false },
        )
    }
}

@Composable
private fun SeatClaimDialog(
    current: String?,
    onClaimed: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Black)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 24.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                BasicText(if (selected == null) "CLAIM YOUR SEAT" else "YOUR INVITE CODE", style = sans(800, 12.sp, Orange, tracking = 1.4.sp))
                BasicText(
                    "CLOSE",
                    Modifier.press("close_claim") { onDismiss() }.padding(horizontal = 8.dp, vertical = 6.dp),
                    style = geo(700, 11.sp, Paper.copy(alpha = 0.65f), tracking = 1.sp),
                )
            }
            Spacer(Modifier.weight(1f))
            if (selected == null) {
                ORDER.forEachIndexed { idx, name ->
                    val active = name == current
                    Spacer(Modifier.fillMaxWidth().height(1.dp).background(Paper.copy(alpha = 0.22f)))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .press("pick_$name") { selected = name; code = ""; err = null }
                            .padding(vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText("0${idx + 1}", style = geo(700, 11.sp, if (active) Orange else Paper.copy(alpha = 0.45f)))
                        BasicText(name, style = sans(if (active) 900 else 300, 52.sp, if (active) Orange else Paper, tracking = (-2).sp))
                    }
                }
                Spacer(Modifier.fillMaxWidth().height(1.dp).background(Paper.copy(alpha = 0.22f)))
                Spacer(Modifier.height(14.dp))
                BasicText(
                    "Uses your same TAIGA invite code. Claiming on a new phone flags the old phone automatically.",
                    style = sans(500, 12.sp, Paper.copy(alpha = 0.62f), line = 17.sp),
                )
            } else {
                BasicText(selected!!, style = sans(900, 52.sp, Paper, tracking = (-2).sp))
                Spacer(Modifier.height(20.dp))
                BasicTextField(
                    value = code,
                    onValueChange = { if (it.length <= 24) { code = it; err = null } },
                    singleLine = true,
                    textStyle = sans(800, 28.sp, Paper),
                    cursorBrush = SolidColor(Orange),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (!busy && code.isNotBlank()) {
                            busy = true
                            GamesCloud.claimSeat(selected!!, code) { msg ->
                                busy = false
                                if (msg == null) onClaimed(selected!!) else err = msg
                            }
                        }
                    }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.fillMaxWidth().height(2.dp).background(if (err != null) Orange else Paper.copy(alpha = 0.45f)))
                Spacer(Modifier.height(10.dp))
                BasicText(
                    err ?: if (busy) "Verifying…" else "Same code you used in TAIGA. Tap Claim or press Done.",
                    style = sans(500, 13.sp, if (err != null) Orange else Paper.copy(alpha = 0.65f), line = 18.sp),
                )
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Pill("BACK", Paper, Black) { selected = null; code = ""; err = null }
                    Pill(if (busy) "CHECKING" else "CLAIM $selected", Orange, Black) {
                        if (!busy && code.isNotBlank()) {
                            busy = true
                            GamesCloud.claimSeat(selected!!, code) { msg ->
                                busy = false
                                if (msg == null) onClaimed(selected!!) else err = msg
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
        }
    }
}
