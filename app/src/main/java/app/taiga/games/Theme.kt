package app.taiga.games

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

val ORDER = listOf("ARYR", "ARYK", "NIKK", "AYUR")
val PLAYERS = listOf("ARYR", "ARYK", "NIKK", "AYUR")
val STAND = listOf("ARYR", "ARYK", "NIKK", "AYUR")
val EXTENDED_PLAYERS = listOf("ARYR", "ARYK", "NIKK", "AYUR", "ANON")

val PLAYER_NAMES = mapOf(
    "ARYR" to "Aryan R",
    "ARYK" to "Aryan K",
    "NIKK" to "Nikhil",
    "AYUR" to "Ayush",
    "ANON" to "Guest",
)

val BrandBlack = Color(0xFF0B0B0B)
val BrandPaper = Color(0xFFEBECE6)
val BrandOrange = Color(0xFFF03222)
val BrandStone = Color(0xFF8C8D88)
val FeltGreen = Color(0xFF0E5A3E)

val Black = BrandBlack
val Panel = Color(0xFF171717)
val Paper = BrandPaper
val Orange = BrandOrange
val Stone = BrandStone
val Mute = BrandStone
val Teal = Color(0xFF24555A)
val Peach = Color(0xFFEA935C)
val Mint = Color(0xFF4FA38F)
val OnAccent = BrandBlack

fun inkOf(name: String): Color = when (name) {
    "ARYR" -> Color(0xFF14D9C4) // teal
    "ARYK" -> Color(0xFFFF2D55) // red
    "NIKK" -> Paper
    "ANON" -> Color(0xFFC4A1FF) // guest violet
    else -> Orange              // AYUR
}

private fun inter(w: Int) = Font(
    R.font.inter_tight,
    weight = FontWeight(w),
    variationSettings = FontVariation.Settings(FontVariation.weight(w)),
)

val Sans = FontFamily(listOf(300, 400, 500, 600, 700, 800, 900).map { inter(it) })
val Serif = FontFamily(Font(R.font.fraunces_italic, FontWeight.Normal, FontStyle.Italic))
private fun monte(w: Int) = Font(
    R.font.montserrat,
    weight = FontWeight(w),
    variationSettings = FontVariation.Settings(FontVariation.weight(w)),
)
val Geo = FontFamily(listOf(300, 400, 500, 600, 700).map { monte(it) })
val Script = FontFamily(Font(R.font.mr_dafoe))

fun sans(
    weight: Int,
    size: TextUnit,
    color: Color = Paper,
    tracking: TextUnit = 0.sp,
    line: TextUnit = TextUnit.Unspecified,
): TextStyle = TextStyle(
    fontFamily = Sans,
    fontWeight = FontWeight(weight.coerceIn(100, 900)),
    fontSize = size,
    color = color,
    letterSpacing = tracking,
    lineHeight = line,
)

fun geo(
    weight: Int,
    size: TextUnit,
    color: Color = Paper,
    tracking: TextUnit = 0.sp,
    line: TextUnit = TextUnit.Unspecified,
): TextStyle = TextStyle(
    fontFamily = Geo,
    fontWeight = FontWeight(weight.coerceIn(100, 900)),
    fontSize = size,
    color = color,
    letterSpacing = tracking,
    lineHeight = line,
)

fun serifItalic(
    size: TextUnit,
    color: Color = Paper,
    tracking: TextUnit = 0.sp,
    line: TextUnit = TextUnit.Unspecified,
): TextStyle = TextStyle(
    fontFamily = Serif,
    fontWeight = FontWeight.Normal,
    fontStyle = FontStyle.Italic,
    fontSize = size,
    color = color,
    letterSpacing = tracking,
    lineHeight = line,
)

fun Modifier.press(key: Any? = Unit, onTap: () -> Unit): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    val tap = rememberUpdatedState(onTap)
    var down by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (down) 0.96f else 1f, spring(stiffness = Spring.StiffnessMedium), label = "press")
    this
        .graphicsLayer { scaleX = sc; scaleY = sc }
        .pointerInput(key) {
            detectTapGestures(onPress = { down = true; tryAwaitRelease(); down = false }) {
                haptic.performHapticFeedback(Hx.tick)
                tap.value()
            }
        }
}

@Composable
fun Pill(
    label: String,
    fill: Color,
    ink: Color,
    modifier: Modifier = Modifier,
    onTap: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val isAccent = fill == Orange
    val bg = if (isAccent) Black.copy(alpha = 0.80f) else fill.copy(alpha = 0.90f)
    val fg = if (isAccent) Paper else ink
    val edge = if (isAccent) Orange.copy(alpha = 0.85f) else Black.copy(alpha = 0.18f)
    Box(
        modifier
            .height(44.dp)
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(1.dp, edge, RoundedCornerShape(50))
            .pointerInput(onTap) {
                detectTapGestures {
                    haptic.performHapticFeedback(Hx.tick)
                    onTap()
                }
            }
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = sans(800, 11.sp, fg, tracking = 1.1.sp), maxLines = 1, softWrap = false)
    }
}

@Composable
fun BackPill(onBack: () -> Unit, modifier: Modifier = Modifier) {
    Pill("BACK", Paper, Black, modifier.padding(16.dp), onTap = onBack)
}

@Composable
fun Sec(bg: Color, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().background(bg).padding(horizontal = 18.dp, vertical = 24.dp)) {
        content()
    }
}

@Composable
fun Head(a: String, b: String, ink: Color) {
    Row(verticalAlignment = Alignment.Bottom) {
        BasicText("$a ", style = sans(900, 38.sp, ink, tracking = (-1.6).sp))
        BasicText(b, style = serifItalic(38.sp, if (ink == Black) Black else Orange))
    }
}

private val RULES = listOf(
    "Every ball, the batter and the bowler each throw a number from 1 to 5, together. The thumb on its own is a 6.",
    "Different numbers: the batter scores what they threw. The same number: the batter is out.",
    "Each side bats once. An innings ends when the balls run out or every batter is out. Most runs wins.",
    "In 2 v 2 the next batter comes in after each wicket and the bowlers swap every ball.",
)

@Composable
fun HowItPlays(modifier: Modifier = Modifier, open: Boolean = false) {
    var shown by remember { mutableStateOf(open) }
    Column(modifier.fillMaxWidth().press(shown) { shown = !shown }.border(1.5.dp, Paper.copy(alpha = 0.35f)).padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText("HOW IT PLAYS", Modifier.weight(1f), style = sans(800, 11.sp, Paper, tracking = 1.4.sp))
            BasicText(if (shown) "HIDE" else "SHOW", style = sans(800, 10.sp, Orange, tracking = 1.sp))
        }
        if (shown) {
            RULES.forEach {
                Spacer(Modifier.height(10.dp))
                BasicText(it, style = sans(500, 13.sp, Paper.copy(alpha = 0.85f), line = 18.sp))
            }
        }
    }
}

val RULES_TEXT: String get() = RULES.joinToString("\n")

// ---- Shared match models compatible with TAIGA Firestore ----

data class MatchEvent(
    val id: String,
    val kind: String,
    val who: String,
    val target: String = "",
    val note: String = "",
    val at: Long = System.currentTimeMillis(),
    val frame: Int = 0,
)

data class LoggedMatch(
    val id: Long,
    val game: String,
    val title: String = "",
    val date: String = LocalDate.now().toString(),
    val whenLabel: String = "",
    val scores: Map<String, Int> = emptyMap(),
    val order: List<String> = emptyList(),
    val winner: String = "",
    val margin: String = "",
    val notes: String = "",
    val events: List<MatchEvent> = emptyList(),
    val source: String = "live",
    val by: String = "",
    val at: Long = id,
)

fun ludoPointsForOrder(order: List<String>): Map<String, Int> {
    val pts = listOf(4, 2, 1, 0)
    return order.mapIndexed { idx, p -> p to (pts.getOrElse(idx) { 0 }) }.toMap()
}

fun winnersOf(m: LoggedMatch): List<String> {
    if (m.winner.isNotBlank()) {
        return m.winner.split("&", ",").map { it.trim() }.filter { it in ORDER }
    }
    if (m.order.isNotEmpty()) return listOf(m.order.first())
    val best = m.scores.values.maxOrNull() ?: return emptyList()
    return if (best > 0) m.scores.filterValues { it == best }.keys.filter { it in ORDER } else emptyList()
}

class MatchRepo(private val onSave: (LoggedMatch) -> Unit = {}) {
    fun add(match: LoggedMatch) {
        onSave(match)
    }
}
