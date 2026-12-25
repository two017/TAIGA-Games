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
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
        "8-Ball & 2–5P Cutthroat, ghost target & deflection lines, procedural audio foley, replay speed/pause controls, action camera & online sync.",
        highlight = true,
    ),
    GameTile(
        GameRoute.MARBLE_RACE,
        "duel",
        "Marble Race",
        "OPENGL ES 3.0 · 3D",
        "Seeded 5-marble downhill 3D track with bumpers, guardrails, LEAD/PACK/ORBIT broadcast camera, and live leaderboard.",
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
    val onlineReady = remember { GamesCloud.hasFirebase(ctx) }
    val verified = remember { GamesCloud.available(ctx) }
    val matchRepo = remember {
        MatchRepo { match ->
            if (GamesCloud.available(ctx)) {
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
                    BasicText(
                        if (onlineReady) "ONLINE" else "OFFLINE",
                        style = geo(700, 10.sp, if (onlineReady) Orange else Paper.copy(alpha = 0.5f), tracking = 1.sp),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                    BasicText("Pick a\ntable.", style = sans(900, 56.sp, Paper, tracking = (-2.4).sp, line = 52.sp))
                    HandSticker("victory", 54.dp, ink = Paper, accent = Orange)
                }
                Spacer(Modifier.height(18.dp))

                // Player identity strip using exact player ink colors
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ORDER.forEach { p ->
                        val on = who == p
                        val accent = inkOf(p)
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                                .background(if (on) accent else Paper.copy(alpha = 0.08f))
                                .border(1.dp, if (on) accent else Paper.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
                                .press(p) {
                                    who = p
                                    prefs.edit().putString("who", p).apply()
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
        GameRoute.POOL3D -> Pool3DGameScreen(who, onlineReady) { route = GameRoute.HOME }
        GameRoute.MARBLE_RACE -> MarbleRaceScreen(who) { route = GameRoute.HOME }
        GameRoute.HAND_CRICKET -> HandCricketLive(who, matchRepo, verified) { route = GameRoute.HOME }
        GameRoute.LUDO -> LudoHub(who, matchRepo, verified) { route = GameRoute.HOME }
        GameRoute.DOTS -> DotsBoxesScreen(who, onlineReady) { route = GameRoute.HOME }
        GameRoute.DAILY_WORD -> DailyWordScreen(who, onlineReady) { route = GameRoute.HOME }
        GameRoute.SIGNAL_ROOM -> SignalRoomScreen { route = GameRoute.HOME }
    }
}
