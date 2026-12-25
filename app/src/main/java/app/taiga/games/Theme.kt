package app.taiga.games

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val ORDER = listOf("ARYR", "ARYK", "NIKK", "AYUR")
val PLAYERS = listOf("ARYR", "ARYK", "NIKK", "AYUR")
val STAND = listOf("ARYR", "ARYK", "NIKK", "AYUR")

val PLAYER_NAMES = mapOf(
    "ARYR" to "Aryan R",
    "ARYK" to "Aryan K",
    "NIKK" to "Nikhil",
    "AYUR" to "Ayush",
)

val BrandBlack = Color(0xFF0E0E0E)
val BrandPaper = Color(0xFFF3F3EF)
val BrandOrange = Color(0xFFFF3D00)
val BrandStone = Color(0xFF9C9A93)
val FeltGreen = Color(0xFF0E5A3E)

val Black = BrandBlack
val Paper = BrandPaper
val Orange = BrandOrange
val Stone = BrandStone
val OnAccent = BrandBlack

object Hx {
    val tick = HapticFeedbackType.TextHandleMove
    val open = HapticFeedbackType.LongPress
    val win = HapticFeedbackType.LongPress
}

fun sans(
    weight: Int,
    size: TextUnit,
    color: Color,
    tracking: TextUnit = 0.sp,
    line: TextUnit = TextUnit.Unspecified,
): TextStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight(weight.coerceIn(100, 900)),
    fontSize = size,
    color = color,
    letterSpacing = tracking,
    lineHeight = line,
)

fun geo(
    weight: Int,
    size: TextUnit,
    color: Color,
    tracking: TextUnit = 0.sp,
    line: TextUnit = TextUnit.Unspecified,
): TextStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight(weight.coerceIn(100, 900)),
    fontSize = size,
    color = color,
    letterSpacing = tracking,
    lineHeight = line,
)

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
