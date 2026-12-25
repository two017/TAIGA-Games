package app.taiga.games

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun HandCricketScreen(who: String, onlineReady: Boolean, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val canOnline = onlineReady && GamesCloud.available(ctx)

    var mode by remember { mutableStateOf("local") } // "local" | "tours"
    var tours by remember { mutableStateOf<List<Pair<String, Map<String, Any?>>>>(emptyList()) }

    // Same-phone 2P match state
    var opp by remember { mutableStateOf(ORDER.firstOrNull { it != who } ?: "ARYK") }
    var overs by remember { mutableIntStateOf(0) } // 0 = open
    var wickets by remember { mutableIntStateOf(1) }
    var innings by remember { mutableIntStateOf(1) }
    var target by remember { mutableIntStateOf(-1) }
    var runs by remember { mutableIntStateOf(0) }
    var outs by remember { mutableIntStateOf(0) }
    var balls by remember { mutableIntStateOf(0) }
    var batPick by remember { mutableIntStateOf(0) }
    var bowlPick by remember { mutableIntStateOf(0) }
    var lastBall by remember { mutableStateOf("Pick bowler & batter throws (1–6).") }
    var matchOver by remember { mutableStateOf(false) }

    DisposableEffect(canOnline, mode) {
        val stop = if (canOnline && mode == "tours") {
            GamesCloud.listenCollection(GamesCloud.COL_HAND_TOUR) { docs ->
                tours = docs.sortedByDescending { (it.second["at"] as? Number)?.toLong() ?: 0L }
            }
        } else ({})
        onDispose { stop() }
    }

    fun resolveBall(bat: Int, bowl: Int) {
        balls += 1
        if (bat == bowl) {
            outs += 1
            lastBall = "OUT — both threw $bat."
            haptic.performHapticFeedback(Hx.open)
        } else {
            runs += bat
            lastBall = "$bat runs (bat $bat vs bowl $bowl)."
            haptic.performHapticFeedback(Hx.tick)
        }
        val inningsDone = outs >= wickets || (overs > 0 && balls >= overs * 6)
        if (innings == 2 && target >= 0 && runs >= target) {
            matchOver = true
            lastBall = "$opp chased down $target."
        } else if (inningsDone) {
            if (innings == 1) {
                innings = 2
                target = runs + 1
                runs = 0; outs = 0; balls = 0
                lastBall = "Innings over. Target: $target."
            } else {
                matchOver = true
                lastBall = when {
                    runs >= target -> "$opp won."
                    runs == target - 1 -> "Tied."
                    else -> "$who won."
                }
            }
        }
        batPick = 0; bowlPick = 0
    }

    fun resetLocal() {
        innings = 1; target = -1; runs = 0; outs = 0; balls = 0
        batPick = 0; bowlPick = 0; matchOver = false
        lastBall = "Pick bowler & batter throws (1–6)."
    }

    Box(Modifier.fillMaxSize().background(Black).pointerInput(Unit) { detectTapGestures { } }) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(18.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                BasicText("HAND CRICKET", style = sans(800, 13.sp, Orange, tracking = 1.sp))
                Pill("BACK", Paper, Black, onTap = onBack)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("SAME PHONE", if (mode == "local") Orange else Paper, Black) { mode = "local" }
                Pill("TOURNAMENTS", if (mode == "tours") Orange else Paper, Black) { mode = "tours" }
            }
            Spacer(Modifier.height(18.dp))

            if (mode == "local") {
                val batter = if (innings == 1) who else opp
                val bowler = if (innings == 1) opp else who
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Orange).padding(18.dp),
                ) {
                    Column {
                        BasicText("INNINGS $innings · $batter BAT", style = geo(700, 10.sp, Black.copy(alpha = 0.7f), tracking = 1.sp))
                        BasicText("$runs / $outs", style = sans(900, 52.sp, Black, tracking = (-2).sp))
                        BasicText(
                            buildString {
                                append("$balls balls")
                                if (overs > 0) append(" / ${overs * 6}")
                                if (target >= 0) append(" · Target $target")
                            },
                            style = geo(700, 11.sp, Black.copy(alpha = 0.8f)),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                BasicText(lastBall, style = sans(600, 14.sp, Paper))
                Spacer(Modifier.height(18.dp))

                if (!matchOver) {
                    BasicText("$bowler · BOWL (${if (bowlPick > 0) "READY" else "PICK"})", style = geo(700, 10.sp, Paper.copy(alpha = 0.65f)))
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..6).forEach { n ->
                            Box(
                                Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(8.dp))
                                    .background(if (bowlPick == n) Paper else Paper.copy(alpha = 0.12f))
                                    .pointerInput(n) {
                                        detectTapGestures {
                                            bowlPick = n
                                            if (batPick > 0) resolveBall(batPick, bowlPick)
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) { BasicText(if (bowlPick == n) "●" else "$n", style = sans(900, 20.sp, if (bowlPick == n) Black else Paper)) }
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    BasicText("$batter · BAT (${if (batPick > 0) "READY" else "PICK"})", style = geo(700, 10.sp, Paper.copy(alpha = 0.65f)))
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (1..6).forEach { n ->
                            Box(
                                Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(8.dp))
                                    .background(if (batPick == n) Orange else Paper.copy(alpha = 0.12f))
                                    .pointerInput(n) {
                                        detectTapGestures {
                                            batPick = n
                                            if (bowlPick > 0) resolveBall(batPick, bowlPick)
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) { BasicText(if (batPick == n) "●" else "$n", style = sans(900, 20.sp, if (batPick == n) Black else Paper)) }
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 1, 2, 3, 5).forEach { o ->
                        val on = overs == o
                        Box(
                            Modifier.clip(RoundedCornerShape(6.dp))
                                .border(1.dp, if (on) Orange else Paper.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
                                .pointerInput(o) { detectTapGestures { overs = o; resetLocal() } }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) { BasicText(if (o == 0) "OPEN" else "${o}OV", style = geo(700, 10.sp, if (on) Orange else Paper)) }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Pill("NEW MATCH", Paper, Black) { resetLocal() }
            } else {
                BasicText(
                    if (canOnline) "Shared Firestore tournaments (${tours.size})."
                    else "Connect google-services.json to load shared tournaments.",
                    style = sans(500, 14.sp, Paper.copy(alpha = 0.7f)),
                )
                Spacer(Modifier.height(14.dp))
                tours.forEach { (id, doc) ->
                    val status = doc["status"]?.toString() ?: "lobby"
                    val champ = Tourney.completedChampion(doc)
                    val players = (doc["players"] as? List<*>)?.map { it.toString() }.orEmpty()
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 5.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Paper.copy(alpha = 0.08f))
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            BasicText(players.joinToString(" · ").ifBlank { id }, style = sans(800, 14.sp, Paper))
                            BasicText(
                                if (champ != null) "Champion: $champ" else "Status: ${status.uppercase()}",
                                style = geo(600, 10.sp, if (champ != null) Orange else Paper.copy(alpha = 0.65f)),
                            )
                        }
                        BasicText(if (status == "done") "DONE" else "LIVE", style = geo(700, 10.sp, Orange))
                    }
                }
            }
        }
    }
}
