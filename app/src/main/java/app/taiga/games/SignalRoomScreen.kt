package app.taiga.games

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.roundToInt

private val SignalSecondaryPill = Color(0xFF2E2E2E)
private val SignalMutedInk = Color(0xFF767676)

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

    Box(Modifier.fillMaxSize().background(Brand.Black).pointerInput(Unit) { detectTapGestures { } }) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                BasicText("Signal Room", style = brandType(900, 36.sp, Brand.White))
                Spacer(Modifier.height(6.dp))
                BasicText(
                    "Feed positive or negative evidence and watch the posterior belief update.",
                    style = brandType(500, 14.sp, SignalMutedInk),
                )
                Spacer(Modifier.height(22.dp))

                // Posterior belief straight on the ground (no rounded card spam)
                BasicText("POSTERIOR BELIEF", style = brandType(700, 13.sp, Brand.White))
                BasicText(
                    "${(curPosterior * 100.0).roundToInt()}%",
                    style = brandType(900, 88.sp, Brand.Orange),
                    maxLines = 1,
                    softWrap = false,
                )
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().height(8.dp).background(Brand.Charcoal)) {
                    Box(
                        Modifier.fillMaxWidth(curPosterior.toFloat().coerceIn(0f, 1f))
                            .height(8.dp)
                            .background(Brand.Orange),
                    )
                }
                Spacer(Modifier.height(8.dp))
                BasicText(
                    "Prior ${(prior * 100).roundToInt()}%   $hits pos / $obsCount total",
                    style = brandType(700, 13.sp, SignalMutedInk),
                )

                Spacer(Modifier.height(24.dp))
                BasicText("PRIOR", style = brandType(700, 13.sp, SignalMutedInk))
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf(0.1, 0.25, 0.5, 0.75, 0.9).forEach { v ->
                        val on = abs(prior - v) < 0.01
                        Row(
                            Modifier.press("prior_$v") { prior = v },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                "${(v * 100).toInt()}%",
                                style = brandType(900, 22.sp, if (on) Brand.Orange else Brand.White),
                                maxLines = 1,
                                softWrap = false,
                            )
                            if (on) Asterisk(Modifier.padding(start = 4.dp).size(11.dp), Brand.Orange)
                        }
                    }
                }

                Spacer(Modifier.height(22.dp))
                BasicText("ADD EVIDENCE", style = brandType(700, 13.sp, SignalMutedInk))
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BrandPill("POSITIVE", fill = Brand.Orange, ink = Brand.Black) {
                        obsCount += 1; hits += 1
                        history = (listOf("POS" to curPosterior) + history).take(12)
                    }
                    BrandPill("NEGATIVE", fill = Brand.White, ink = Brand.Black) {
                        obsCount += 1
                        history = (listOf("NEG" to curPosterior) + history).take(12)
                    }
                    BrandPill("RESET", fill = SignalSecondaryPill, ink = Brand.White) {
                        obsCount = 0; hits = 0; history = emptyList()
                    }
                }

                Spacer(Modifier.height(22.dp))
                BasicText(
                    "LIKELIHOOD RATIO  ${(trueRate / falseAlarm.coerceAtLeast(0.01)).let { "%.2f".format(it) }}x",
                    style = brandType(700, 13.sp, SignalMutedInk),
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf(0.6 to 0.4, 0.75 to 0.25, 0.85 to 0.15, 0.95 to 0.05).forEach { (tr, fa) ->
                        val on = abs(trueRate - tr) < 0.01
                        Row(
                            Modifier.press("lr_$tr") { trueRate = tr; falseAlarm = fa },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                "${(tr * 100).toInt()}/${(fa * 100).toInt()}",
                                style = brandType(900, 20.sp, if (on) Brand.Orange else Brand.White),
                                maxLines = 1,
                                softWrap = false,
                            )
                            if (on) Asterisk(Modifier.padding(start = 4.dp).size(11.dp), Brand.Orange)
                        }
                    }
                }

                if (history.isNotEmpty()) {
                    Spacer(Modifier.height(24.dp))
                    BasicText("LOG", style = brandType(700, 13.sp, SignalMutedInk))
                    Spacer(Modifier.height(8.dp))
                    history.forEach { (kind, prob) ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                kind,
                                style = brandType(900, 14.sp, if (kind == "POS") Brand.Orange else Brand.White),
                            )
                            BasicText(
                                "${(prob * 100).roundToInt()}%",
                                style = brandType(900, 14.sp, Brand.White),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Start) {
                Box(
                    Modifier.size(68.dp).press("Back") { onBack() }.semantics { contentDescription = "Back" },
                ) {
                    ArrowGlyph(68.dp, Brand.White, forward = false)
                }
            }
        }
    }
}
