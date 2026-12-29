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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Signal Room — Bayesian updating reasoning game & lab powered by SignalModel.
 */
@Composable
fun SignalRoomScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var prior by remember { mutableDoubleStateOf(0.5) }
    var trueRate by remember { mutableDoubleStateOf(0.75) }
    var falseAlarm by remember { mutableDoubleStateOf(0.25) }
    var obsCount by remember { mutableIntStateOf(0) }
    var hits by remember { mutableIntStateOf(0) }
    var history by remember { mutableStateOf<List<Pair<String, Double>>>(emptyList()) }

    val curPosterior = remember(prior, trueRate, falseAlarm, obsCount, hits) {
        var dist = listOf(prior, 1.0 - prior)
        repeat(hits) { dist = bayesianUpdate(dist, listOf(trueRate, falseAlarm)) }
        repeat((obsCount - hits).coerceAtLeast(0)) { dist = bayesianUpdate(dist, listOf(1.0 - trueRate, 1.0 - falseAlarm)) }
        dist[0]
    }

    Box(Modifier.fillMaxSize().background(Black).pointerInput(Unit) { detectTapGestures { } }) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(18.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                BasicText("SIGNAL ROOM", style = sans(800, 13.sp, Orange, tracking = 1.sp))
                Pill("BACK", Paper, Black, onTap = onBack)
            }
            Spacer(Modifier.height(14.dp))
            BasicText("Bayesian Lab", style = sans(900, 44.sp, Paper, tracking = (-1.6).sp))
            Spacer(Modifier.height(8.dp))
            BasicText(
                "Feed positive or negative evidence and watch the posterior probability update in real time.",
                style = sans(500, 14.sp, Paper.copy(alpha = 0.72f), line = 20.sp),
            )
            Spacer(Modifier.height(22.dp))

            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                    .background(Orange).padding(22.dp),
            ) {
                Column {
                    BasicText("POSTERIOR BELIEF", style = geo(700, 10.sp, Black.copy(alpha = 0.72f), tracking = 1.2.sp))
                    BasicText("${(curPosterior * 100.0).roundToInt()}%", style = sans(900, 64.sp, Black, tracking = (-2.4).sp))
                    BasicText("Prior ${(prior * 100).roundToInt()}% · $hits positive / $obsCount total", style = geo(600, 11.sp, Black.copy(alpha = 0.8f)))
                }
            }

            Spacer(Modifier.height(18.dp))
            BasicText("PRIOR", style = geo(700, 10.sp, Mute, tracking = 1.sp))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0.1, 0.25, 0.5, 0.75, 0.9).forEach { v ->
                    val on = kotlin.math.abs(prior - v) < 0.01
                    Box(
                        Modifier.clip(RoundedCornerShape(12.dp))
                            .background(if (on) Orange else Panel)
                            .border(1.dp, if (on) Orange else Paper.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                            .pointerInput(v) { detectTapGestures { prior = v } }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                    ) { BasicText("${(v * 100).toInt()}%", style = geo(700, 11.sp, if (on) Black else Paper)) }
                }
            }

            Spacer(Modifier.height(16.dp))
            BasicText("ADD EVIDENCE", style = geo(700, 10.sp, Mute, tracking = 1.sp))
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill("+ POSITIVE", Mint, Black) {
                    obsCount += 1; hits += 1
                    history = (listOf("POS" to curPosterior) + history).take(12)
                }
                Pill("− NEGATIVE", Paper, Black) {
                    obsCount += 1
                    history = (listOf("NEG" to curPosterior) + history).take(12)
                }
                Pill("RESET", Panel, Paper) {
                    obsCount = 0; hits = 0; history = emptyList()
                }
            }

            Spacer(Modifier.height(16.dp))
            BasicText("LIKELIHOOD RATIO · ${(trueRate / falseAlarm.coerceAtLeast(0.01)).let { "%.2f".format(it) }}×", style = geo(700, 10.sp, Mute))
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0.6 to 0.4, 0.75 to 0.25, 0.85 to 0.15, 0.95 to 0.05).forEach { (tr, fa) ->
                    val on = kotlin.math.abs(trueRate - tr) < 0.01
                    Box(
                        Modifier.clip(RoundedCornerShape(12.dp))
                            .border(1.dp, if (on) Orange else Paper.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                            .background(if (on) Orange.copy(alpha = 0.18f) else Panel)
                            .pointerInput(tr) { detectTapGestures { trueRate = tr; falseAlarm = fa } }
                            .padding(horizontal = 11.dp, vertical = 8.dp),
                    ) { BasicText("${(tr * 100).toInt()}/${(fa * 100).toInt()}", style = geo(700, 10.sp, if (on) Orange else Paper)) }
                }
            }

            if (history.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                BasicText("LOG", style = geo(700, 10.sp, Mute, tracking = 1.sp))
                Spacer(Modifier.height(6.dp))
                history.forEach { (kind, prob) ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Panel)
                            .border(1.dp, Paper.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        BasicText(kind, style = geo(700, 11.sp, if (kind == "POS") Mint else Peach))
                        BasicText("${(prob * 100).roundToInt()}%", style = geo(700, 11.sp, Paper))
                    }
                }
            }
        }
    }
}
