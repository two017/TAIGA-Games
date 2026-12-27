package app.taiga.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Hairline = Paper.copy(alpha = 0.18f)

/** TAIGA over GAMES, shifted so the two "GA"s sit in one column. */
@Composable
fun Wordmark() {
    val style = sans(900, 64.sp, Paper, tracking = (-2.5).sp, line = 58.sp)
    val measurer = rememberTextMeasurer()
    val indent = with(LocalDensity.current) { measurer.measure("TAI", style).size.width.toDp() }
    Box(Modifier.fillMaxWidth()) {
        Column {
            BasicText("TAIGA", style = style)
            BasicText("GAMES", Modifier.padding(start = indent), style = style.copy(color = Orange))
        }
        Image(painterResource(R.drawable.ic_mark), null, Modifier.align(Alignment.TopEnd).size(96.dp))
    }
}

/** Overlapping discs, a different arrangement for each game. */
@Composable
private fun Discs(index: Int, hot: Boolean, modifier: Modifier) {
    Canvas(modifier.clipToBounds()) {
        val r = size.height * 0.34f
        val main = if (hot) Black else Orange
        fun at(i: Int): Offset {
            val step = r * 0.55f * i
            val x = size.width - r * 1.15f
            val y = size.height * 0.5f
            return when (index % 3) {
                0 -> Offset(x, y - r * 0.55f + step)
                1 -> Offset(x - r * 1.1f + step, y)
                else -> Offset(x - r * 0.8f + step * 0.8f, y + r * 0.55f - step)
            }
        }
        drawCircle(Paper.copy(alpha = 0.22f), r, at(0))
        drawCircle(Color(0x66527F86), r, at(1))
        val c = at(2)
        drawCircle(Brush.radialGradient(0f to main, 0.72f to main, 1f to main.copy(alpha = 0f), center = c, radius = r * 1.12f), r * 1.12f, c)
    }
}

/** One cell of the home grid: index, tag, big title, art. */
@Composable
fun PosterTile(index: Int, tag: String, title: String, subtitle: String, hot: Boolean, onTap: () -> Unit) {
    val ink = if (hot) Black else Paper
    Column(
        Modifier.fillMaxWidth().background(if (hot) Orange else Black).border(0.5.dp, Hairline).press(title, onTap),
    ) {
        Row(Modifier.fillMaxWidth().border(0.5.dp, Hairline).padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            BasicText((index + 1).toString().padStart(2, '0'), style = sans(900, 12.sp, if (hot) Black else Orange))
            BasicText(tag, style = geo(700, 9.sp, ink.copy(alpha = 0.7f), tracking = 1.4.sp))
        }
        Box(Modifier.fillMaxWidth().height(if (hot) 190.dp else 128.dp)) {
            Discs(index, hot, Modifier.matchParentSize())
            BasicText(
                title.uppercase().replace(" ", "\n"),
                Modifier.align(Alignment.BottomStart).padding(14.dp),
                style = sans(900, if (hot) 52.sp else 34.sp, ink, tracking = (-1.6).sp, line = if (hot) 48.sp else 32.sp),
            )
        }
        BasicText(subtitle, Modifier.fillMaxWidth().border(0.5.dp, Hairline).padding(14.dp), style = sans(500, 12.sp, ink.copy(alpha = 0.7f), line = 16.sp))
    }
}
