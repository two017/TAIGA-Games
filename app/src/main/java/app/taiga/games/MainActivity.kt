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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TaigaGamesApp()
        }
    }

    override fun onStart() {
        super.onStart()
        Live.foreground(true)
    }

    override fun onStop() {
        Live.foreground(false)
        super.onStop()
    }
}

private enum class GameRoute {
    HOME,
    BILLIARDS_POSTER,
    POOL3D,
    CARROM3D,
    CHAIN_RX,
    CONNECT4,
    LIARS_DICE,
    UTTT,
    BATTLESHIP,
    MINESWEEPER,
    MANCALA,
    QUORIDOR,
    BLACKJACK,
    HIGH_LOW,
    MARBLE_RACE,
    HAND_CRICKET,
    LUDO,
    DOTS,
    DAILY_WORD,
    SIGNAL_ROOM,
}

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
        GameRoute.BILLIARDS_POSTER,
        "pool",
        "Pool 3D",
        "OPENGL ES 3.0 · 3D",
        "8-Ball, 2v2, Cutthroat, 9-Ball, Snooker, Rotation, Killer & online round-robin tournaments.",
        highlight = true,
    ),
    GameTile(
        GameRoute.CHAIN_RX,
        "duel",
        "Chain Reaction",
        "2–5P · VS BOT · ONLINE",
        "Exploding orb cascades, color captures, eliminations, and live meme audio chaos.",
        highlight = true,
    ),
    GameTile(
        GameRoute.CONNECT4,
        "duel",
        "Connect 4",
        "7×6 · CLASSIC & POP-OUT",
        "Gravity discs, Pop-Out column drops, double-win rules, alpha-beta bot & online rooms.",
        highlight = true,
    ),
    GameTile(
        GameRoute.LIARS_DICE,
        "ludo",
        "Liar's Dice",
        "2–5P · BLUFF & PERUDO",
        "Secret dice cups, wild 1s, Palifico, hold-to-peek, dramatic cup-lift reveals & probabilistic bots.",
        highlight = true,
    ),
    GameTile(
        GameRoute.UTTT,
        "dots",
        "Ultimate TTT",
        "9×9 · FRACTAL META",
        "Nine sub-boards routed by your last move, giant won-board stamps, heuristic bot & online rooms.",
        highlight = true,
    ),
    GameTile(
        GameRoute.BATTLESHIP,
        "duel",
        "Battleship",
        "8×8 · 10×10 NAVAL",
        "Blitz & Classic fleets, animated radar sweep, sunk hull reveals, hunt-and-target bot & online.",
        highlight = true,
    ),
    GameTile(
        GameRoute.MINESWEEPER,
        "dots",
        "Minesweeper",
        "DAILY DUEL · 3 SIZES",
        "Safe first-click pocket, chord reveals, explosion shockwave & seeded daily leaderboard.",
        highlight = true,
    ),
    GameTile(
        GameRoute.MANCALA,
        "ludo",
        "Mancala",
        "2×6 · PALLANGUZHI",
        "Animated seed-by-seed sowing, extra turns, opposite-pit captures, greedy bot & online rooms.",
        highlight = true,
    ),
    GameTile(
        GameRoute.QUORIDOR,
        "dots",
        "Quoridor",
        "9×9 · 2–4P WALLS",
        "Race across the board or to the center while blocking paths with 2-square walls, jumps, bot & online rooms.",
        highlight = true,
    ),
    GameTile(
        GameRoute.BLACKJACK,
        "bingo",
        "Blackjack",
        "1–4P · 21 VS DEALER",
        "2-deck shoe, soft Aces, natural 3:2 blackjack, double down, split pairs & online tables.",
        highlight = true,
    ),
    GameTile(
        GameRoute.HIGH_LOW,
        "digit",
        "High-Low",
        "DAILY DUEL · STREAK",
        "Seeded daily deck, exact remaining probabilities, tie pushes & shared streak leaderboard.",
        highlight = true,
    ),
    GameTile(
        GameRoute.CARROM3D,
        "pool",
        "Carrom 3D",
        "OPENGL ES 3.0 · 3D",
        "ICF rules with Queen cover, due penalty, 1v1 & 2v2 online boards, and live RTDB striker sync.",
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
    var showSounds by remember { mutableStateOf(false) }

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

    DisposableEffect(onlineReady) {
        if (onlineReady) MemeAudio.start(ctx)
        onDispose { MemeAudio.stop() }
    }

    var online by remember { mutableStateOf(emptyMap<String, Live.PresenceEntry>()) }
    var challenges by remember { mutableStateOf(emptyList<Live.Challenge>()) }
    var liveEpoch by remember { mutableStateOf(0) }
    DisposableEffect(who, onlineReady, liveEpoch) {
        if (onlineReady) {
            Live.startDetailed(
                name = who,
                onChallenges = { challenges = it },
                online = { online = it },
            )
        }
        onDispose {
            Live.stop()
            online = emptyMap()
            challenges = emptyList()
        }
    }
    val appHaptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var lastChallengeId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(challenges.firstOrNull()?.id) {
        val cid = challenges.firstOrNull()?.id
        if (cid != null && cid != lastChallengeId) {
            lastChallengeId = cid
            appHaptic.performHapticFeedback(Hx.land)
        }
    }
    LaunchedEffect(route) {
        Live.setGame(
            GAME_TILES.firstOrNull { it.route == route }?.title ?: "",
            clearRoom = (route == GameRoute.HOME),
        )
    }

    var billiardsLaunch by remember { mutableStateOf<BilliardsLaunch?>(null) }

    fun openGameRoom(gameTitle: String, roomId: String) {
        val tile = GAME_TILES.firstOrNull { it.title == gameTitle } ?: return
        val clean = roomId.trim()
        if (clean.isNotBlank()) {
            when (tile.route) {
                GameRoute.BILLIARDS_POSTER, GameRoute.POOL3D -> {
                    LiveNav.poolRoomId = clean
                    billiardsLaunch = null
                    route = GameRoute.POOL3D
                    return
                }
                GameRoute.CHAIN_RX -> LiveNav.chainRoomId = clean
                GameRoute.CARROM3D -> LiveNav.carromRoomId = clean
                GameRoute.CONNECT4 -> LiveNav.connect4RoomId = clean
                GameRoute.LIARS_DICE -> LiveNav.liarsDiceRoomId = clean
                GameRoute.UTTT -> LiveNav.utttRoomId = clean
                GameRoute.BATTLESHIP -> LiveNav.battleshipRoomId = clean
                GameRoute.MANCALA -> LiveNav.mancalaRoomId = clean
                GameRoute.QUORIDOR -> LiveNav.quoridorRoomId = clean
                GameRoute.BLACKJACK -> LiveNav.blackjackRoomId = clean.removePrefix("bj_")
                GameRoute.HAND_CRICKET -> {
                    if (clean.startsWith("tour:")) LiveNav.handTourId = clean.removePrefix("tour:")
                    else HandLive.target = clean
                }
                GameRoute.DOTS -> LiveNav.dotsRoomId = clean
                GameRoute.LUDO -> LiveNav.ludoRoomId = clean
                GameRoute.MARBLE_RACE -> LiveNav.marbleRoomId = clean
                else -> {}
            }
        }
        route = tile.route
    }
    val curOnlineReady by androidx.compose.runtime.rememberUpdatedState(onlineReady)
    val matchRepo = remember {
        MatchRepo { match ->
            if (curOnlineReady) {
                GamesCloud.setDocument("matches", match.id.toString(), mapOf(
                    "id" to match.id,
                    "game" to match.game,
                    "title" to match.title,
                    "date" to match.date,
                    "whenLabel" to match.whenLabel,
                    "scores" to match.scores,
                    "order" to match.order,
                    "winner" to match.winner,
                    "margin" to match.margin,
                    "notes" to match.notes,
                    "events" to match.events.map { e ->
                        mapOf(
                            "id" to e.id,
                            "kind" to e.kind,
                            "who" to e.who,
                            "target" to e.target,
                            "note" to e.note,
                            "at" to e.at,
                            "frame" to e.frame,
                        )
                    },
                    "source" to match.source,
                    "by" to match.by,
                    "at" to match.at,
                ))
            }
        }
    }

    val transition = remember { ArrowTransition() }
    val scope = rememberCoroutineScope()
    val animate = motionEnabled()

    fun goHome() {
        scope.launch {
            transition.run(null, Brand.Black, goingForward = false, animate = animate) { route = GameRoute.HOME }
        }
    }

    Box(Modifier.fillMaxSize()) {
        when (route) {
            GameRoute.HOME -> HomeScreen(
                who = who,
                items = GAME_TILES.map { HomeItem(it.title, it.tag, it.subtitle) },
                status = when {
                    !hasFirebase -> "OFFLINE"
                    authLoading -> "CHECKING…"
                    seatTakenElsewhere -> "SEAT TAKEN · CLAIM"
                    verified && Live.statusError != null -> "LIVE ISSUE"
                    verified && !Live.isConnected -> "CONNECTING…"
                    verified -> "ONLINE"
                    else -> "SIGN IN"
                },
                notice = when {
                    !hasFirebase -> null
                    seatTakenElsewhere -> "$who was claimed on another phone. Tap to re-verify your code."
                    authError != null -> "Auth issue: $authError"
                    !authLoading && !verified -> "Claim your TAIGA seat with your invite code to play online."
                    Live.statusError != null -> "${Live.statusError} Tap to retry."
                    else -> null
                },
                onNotice = if (verified && !seatTakenElsewhere && authError == null && Live.statusError != null) {
                    { liveEpoch++ }
                } else null,
                onAuth = { if (hasFirebase) showClaim = true },
                onPick = { p ->
                    if (hasFirebase) {
                        showClaim = true
                    } else {
                        who = p
                        prefs.edit().putString("who", p).apply()
                    }
                },
                onOpen = { index, from ->
                    val next = GAME_TILES[index].route
                    val color = when (next) {
                        GameRoute.BILLIARDS_POSTER, GameRoute.CONNECT4, GameRoute.CHAIN_RX, GameRoute.BATTLESHIP, GameRoute.BLACKJACK -> Brand.Orange
                        GameRoute.HAND_CRICKET, GameRoute.HIGH_LOW, GameRoute.MARBLE_RACE, GameRoute.LIARS_DICE, GameRoute.MINESWEEPER, GameRoute.DOTS -> Brand.Charcoal
                        GameRoute.CARROM3D, GameRoute.MANCALA -> Brand.White
                        else -> Brand.Black
                    }
                    scope.launch {
                        transition.run(from, color, goingForward = true, animate = animate) { route = next }
                    }
                },
                online = online,
                onJoinFriend = { _, entry -> openGameRoom(entry.game, entry.room) },
                challenges = challenges,
                onAcceptChallenge = { c ->
                    Live.clearChallenge(c.id)
                    openGameRoom(c.game, c.room)
                },
                onDismissChallenge = { c -> Live.clearChallenge(c.id) },
                onChallengeFriend = { friend, gameTitle ->
                    if (gameTitle == "Pool 3D" && onlineReady) {
                        val og = newOnlinePool3DGame(Pool3DRules.GameMode.EIGHT_BALL, listOf(who, friend))
                        GamesCloud.setDocument(GamesCloud.COL_POOL3D, og.id, pool3dOnlineToMap(og))
                        Live.sendChallenge(friend, "Pool 3D", og.id)
                        openGameRoom("Pool 3D", og.id)
                    } else {
                        Live.sendChallenge(friend, gameTitle)
                        openGameRoom(gameTitle, "")
                    }
                },
                onSounds = { showSounds = true },
            )
            GameRoute.BILLIARDS_POSTER -> BilliardsPoster(
                who = who,
                onlineReady = onlineReady,
                onLaunchOffline = { opps, mode, tourney, useLag ->
                    billiardsLaunch = BilliardsLaunch(mode, opps, online = false, tourney = tourney, useLag = useLag)
                    route = GameRoute.POOL3D
                },
                onLaunchOnline = { opps, mode, tourney, useLag ->
                    billiardsLaunch = BilliardsLaunch(mode, opps, online = true, tourney = tourney, useLag = useLag)
                    route = GameRoute.POOL3D
                },
                onBack = { goHome() },
            )
            GameRoute.POOL3D -> Pool3DGameScreen(
                who = who,
                onlineReady = onlineReady,
                onRequestAuth = { showClaim = true },
                initialPosterLaunch = billiardsLaunch,
                onBack = { goHome() },
            )
            GameRoute.CHAIN_RX -> ChainReactionScreen(
                who = who,
                onlineReady = onlineReady,
                onRequestAuth = { showClaim = true },
                onBack = { goHome() },
            )
            GameRoute.CONNECT4 -> Connect4Screen(
                who = who,
                onlineReady = onlineReady,
                onRequestAuth = { showClaim = true },
                onBack = { goHome() },
            )
            GameRoute.LIARS_DICE -> LiarsDiceScreen(
                who = who,
                onlineReady = onlineReady,
                onRequestAuth = { showClaim = true },
                onBack = { goHome() },
            )
            GameRoute.UTTT -> UltimateTttScreen(
                who = who,
                onlineReady = onlineReady,
                onRequestAuth = { showClaim = true },
                onBack = { goHome() },
            )
            GameRoute.BATTLESHIP -> BattleshipScreen(
                who = who,
                onlineReady = onlineReady,
                onRequestAuth = { showClaim = true },
                onBack = { goHome() },
            )
            GameRoute.MINESWEEPER -> MinesweeperScreen(
                who = who,
                onlineReady = onlineReady,
                onRequestAuth = { showClaim = true },
                onBack = { goHome() },
            )
            GameRoute.MANCALA -> MancalaScreen(
                who = who,
                onlineReady = onlineReady,
                onRequestAuth = { showClaim = true },
                onBack = { goHome() },
            )
            GameRoute.QUORIDOR -> QuoridorScreen(
                who = who,
                onlineReady = onlineReady,
                onRequestAuth = { showClaim = true },
                onBack = { goHome() },
            )
            GameRoute.BLACKJACK -> BlackjackScreen(
                who = who,
                onlineReady = onlineReady,
                onRequestAuth = { showClaim = true },
                onBack = { goHome() },
            )
            GameRoute.HIGH_LOW -> HighLowScreen(
                who = who,
                onlineReady = onlineReady,
                onRequestAuth = { showClaim = true },
                onBack = { goHome() },
            )
            GameRoute.CARROM3D -> Carrom3DScreen(
                who = who,
                onlineReady = onlineReady,
                onRequestAuth = { showClaim = true },
                onBack = { goHome() },
            )
            GameRoute.MARBLE_RACE -> MarbleRaceScreen(who, onlineReady) { goHome() }
            GameRoute.HAND_CRICKET -> HandCricketLive(who, matchRepo, onlineReady) { goHome() }
            GameRoute.LUDO -> LudoHub(who, matchRepo, onlineReady) { goHome() }
            GameRoute.DOTS -> DotsBoxesScreen(who, onlineReady) { goHome() }
            GameRoute.DAILY_WORD -> DailyWordScreen(who, onlineReady) { goHome() }
            GameRoute.SIGNAL_ROOM -> SignalRoomScreen { goHome() }
        }
        if (route != GameRoute.HOME && challenges.isNotEmpty()) {
            ChallengeBanner(
                challenges = challenges,
                onAccept = { c ->
                    Live.clearChallenge(c.id)
                    openGameRoom(c.game, c.room)
                },
                onDismiss = { c -> Live.clearChallenge(c.id) },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        ArrowOverlay(transition)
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

    if (showSounds) {
        SoundPackDialog(
            who = who,
            onlineReady = onlineReady,
            onDismiss = { showSounds = false },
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
                EXTENDED_PLAYERS.forEachIndexed { idx, name ->
                    val active = name == current
                    val isAnon = name == "ANON"
                    Spacer(Modifier.fillMaxWidth().height(1.dp).background(Paper.copy(alpha = 0.22f)))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .press("pick_$name") {
                                if (isAnon) {
                                    busy = true
                                    GamesCloud.joinAnon { msg ->
                                        busy = false
                                        if (msg == null) onClaimed("ANON") else err = msg
                                    }
                                } else {
                                    selected = name; code = ""; err = null
                                }
                            }
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            BasicText("0${idx + 1}", style = geo(700, 11.sp, if (active) Orange else if (isAnon) Mint else Paper.copy(alpha = 0.45f)))
                            if (isAnon) BasicText("GUEST · NO CODE", style = geo(700, 9.sp, Mint, tracking = 0.8.sp))
                        }
                        BasicText(name, style = sans(if (active) 900 else 300, 46.sp, if (active) Orange else if (isAnon) Mint else Paper, tracking = (-2).sp))
                    }
                }
                Spacer(Modifier.fillMaxWidth().height(1.dp).background(Paper.copy(alpha = 0.22f)))
                Spacer(Modifier.height(14.dp))
                BasicText(
                    err ?: "Members use their TAIGA invite code. Anyone can tap ANON to join without a code.",
                    style = sans(500, 12.sp, if (err != null) Orange else Paper.copy(alpha = 0.62f), line = 17.sp),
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
