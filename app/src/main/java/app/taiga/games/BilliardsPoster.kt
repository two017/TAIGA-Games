package app.taiga.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val PosterVermilion = Color(0xFFFF4D00)
private val PosterBlack = Color(0xFF000000)
private val PosterWhite = Color(0xFFFFFFFF)

enum class BilliardsPick(val label: String) {
    EIGHT("8-BALL"),
    NINE("9-BALL"),
    CUT("CUTTHROAT"),
    SNOOKER("SNOOKER"),
    ROTATION("ROTATION /61"),
    KILLER("KILLER"),
}

data class BilliardsLaunch(
    val mode: BilliardsPick,
    val opponents: List<String>,
    val online: Boolean,
    val tourney: Boolean,
)

/**
 * Full-bleed Swiss brutalist match configurator poster inspired directly by the user's sketch:
 * - "Aryan K. versus" [stacked opponents, selected ones struck through with full-width black rules]
 * - "in" [stacked billiards variants, active one struck through with a full-width black rule]
 * - "MATCH* / TOURNEY" + massive chunky white ↙ OFFLINE and ↗ ONLINE arrow blocks
 * - Anchored giant black "BILLIARDS" display wordmark at bottom
 */
@Composable
fun BilliardsPoster(
    who: String,
    onlineReady: Boolean,
    onLaunchOffline: (opponents: List<String>, mode: BilliardsPick, tourney: Boolean) -> Unit,
    onLaunchOnline: (opponents: List<String>, mode: BilliardsPick, tourney: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val myDisplay = (PLAYER_NAMES[who] ?: who) + "."
    val oppChoices = remember(who) { EXTENDED_PLAYERS.filter { it != who } }
    var pickedOpps by remember(who) { mutableStateOf(setOf(oppChoices.firstOrNull() ?: "ARYK")) }
    var pickedMode by remember { mutableStateOf(BilliardsPick.EIGHT) }
    var tourney by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(PosterVermilion)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            // Top bar: minimal close/back
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    "← BACK",
                    Modifier.press("bp_back", onBack).padding(vertical = 4.dp),
                    style = geo(700, 10.sp, PosterBlack, tracking = 1.sp),
                )
                BasicText(
                    if (onlineReady) "ONLINE READY" else "LOCAL MODE",
                    style = geo(700, 9.sp, PosterBlack.copy(alpha = 0.7f), tracking = 1.sp),
                )
            }

            Spacer(Modifier.height(10.dp))

            // "Aryan K. versus"
            Column(Modifier.padding(horizontal = 22.dp)) {
                BasicText(myDisplay, style = sans(900, 42.sp, PosterBlack, tracking = (-1.6).sp, line = 40.sp))
                BasicText("versus", style = sans(400, 42.sp, PosterBlack, tracking = (-1.4).sp, line = 38.sp))
            }

            Spacer(Modifier.height(10.dp))

            // Opponent list with edge-to-edge black strikethrough rules on selected rows
            oppChoices.forEach { code ->
                val selected = code in pickedOpps
                Box(
                    Modifier
                        .fillMaxWidth()
                        .press("bp_opp_$code") {
                            pickedOpps = if (selected) {
                                if (pickedOpps.size > 1) pickedOpps - code else pickedOpps
                            } else {
                                pickedOpps + code
                            }
                        }
                        .padding(vertical = 3.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (selected) {
                        Box(Modifier.fillMaxWidth().height(2.dp).background(PosterBlack))
                    }
                    BasicText(
                        code,
                        Modifier
                            .padding(start = 22.dp)
                            .background(PosterVermilion)
                            .padding(end = 6.dp),
                        style = sans(900, 22.sp, if (selected) PosterBlack else PosterWhite, tracking = 0.4.sp),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            BasicText(
                "in",
                style = sans(500, 44.sp, PosterBlack, tracking = (-1.2).sp),
                modifier = Modifier.padding(horizontal = 22.dp),
            )
            Spacer(Modifier.height(6.dp))

            // Billiards variants with edge-to-edge black strikethrough rule on active mode
            BilliardsPick.entries.forEach { mode ->
                val selected = mode == pickedMode
                Box(
                    Modifier
                        .fillMaxWidth()
                        .press("bp_mode_${mode.name}") { pickedMode = mode }
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (selected) {
                        Box(Modifier.fillMaxWidth().height(2.dp).background(PosterBlack))
                    }
                    BasicText(
                        mode.label,
                        Modifier
                            .padding(start = 22.dp)
                            .background(PosterVermilion)
                            .padding(end = 6.dp),
                        style = sans(900, 22.sp, if (selected) PosterBlack else PosterWhite, tracking = 0.3.sp),
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            // Bottom action row: MATCH* / TOURNEY + chunky white ↙ OFFLINE and ↗ ONLINE arrow blocks
            Row(
                Modifier.fillMaxWidth().padding(start = 22.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.press("bp_match") { tourney = false },
                        verticalAlignment = Alignment.Top,
                    ) {
                        BasicText("MATCH", style = sans(900, 22.sp, if (!tourney) PosterBlack else PosterWhite))
                        if (!tourney) Asterisk(Modifier.padding(start = 4.dp, top = 0.dp).size(22.dp))
                    }
                    Row(
                        Modifier.press("bp_tourney") { tourney = true },
                        verticalAlignment = Alignment.Top,
                    ) {
                        BasicText("TOURNEY", style = sans(900, 22.sp, if (tourney) PosterBlack else PosterWhite))
                        if (tourney) Asterisk(Modifier.padding(start = 4.dp, top = 0.dp).size(22.dp))
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.End) {
                    ArrowLaunchBlock(label = "OFFLINE", pointsDownLeft = true) {
                        onLaunchOffline(pickedOpps.toList(), pickedMode, tourney)
                    }
                    ArrowLaunchBlock(label = "ONLINE", pointsDownLeft = false) {
                        onLaunchOnline(pickedOpps.toList(), pickedMode, tourney)
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            BasicText(
                "BILLIARDS",
                style = sans(900, 62.sp, PosterBlack, tracking = (-2.6).sp, line = 56.sp),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            )
        }
    }
}

@Composable
private fun Asterisk(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val c = Offset(size.width * 0.5f, size.height * 0.5f)
        val r = size.minDimension * 0.45f
        for (i in 0 until 4) {
            val a = i * (PI / 4.0)
            val dx = (cos(a) * r).toFloat()
            val dy = (sin(a) * r).toFloat()
            drawLine(PosterBlack, Offset(c.x - dx, c.y - dy), Offset(c.x + dx, c.y + dy), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Butt)
        }
    }
}

@Composable
private fun ArrowLaunchBlock(
    label: String,
    pointsDownLeft: Boolean,
    onTap: () -> Unit,
) {
    Box(
        Modifier
            .width(120.dp)
            .height(74.dp)
            .press("bp_$label", onTap),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val path = Path()
            if (pointsDownLeft) {
                // Chunky white arrow block pointing down-left ↙ matching sketch #1
                val bar = 24.dp.toPx()
                drawRect(PosterWhite, topLeft = Offset(0f, 0f), size = androidx.compose.ui.geometry.Size(bar, h))
                drawRect(PosterWhite, topLeft = Offset(0f, h - bar), size = androidx.compose.ui.geometry.Size(w * 0.85f, bar))
                path.moveTo(w * 0.14f, h * 0.62f)
                path.lineTo(w * 0.62f, 0f)
                path.lineTo(w * 0.88f, 0f)
                path.lineTo(w * 0.34f, h * 0.78f)
                path.close()
                drawPath(path, PosterWhite)
            } else {
                // Chunky white arrow block pointing up-right ↗ matching sketch #1
                val bar = 24.dp.toPx()
                drawRect(PosterWhite, topLeft = Offset(0f, 0f), size = androidx.compose.ui.geometry.Size(w * 0.85f, bar))
                drawRect(PosterWhite, topLeft = Offset(w * 0.85f - bar, 0f), size = androidx.compose.ui.geometry.Size(bar, h))
                path.moveTo(0f, h * 0.82f)
                path.lineTo(w * 0.56f, h * 0.10f)
                path.lineTo(w * 0.82f, h * 0.10f)
                path.lineTo(w * 0.24f, h)
                path.close()
                drawPath(path, PosterWhite)
            }
        }
        BasicText(
            label,
            style = geo(700, 9.sp, PosterVermilion, tracking = 0.7.sp),
            modifier = Modifier
                .align(if (pointsDownLeft) Alignment.BottomEnd else Alignment.TopStart)
                .padding(horizontal = 16.dp, vertical = 5.dp),
        )
    }
}
