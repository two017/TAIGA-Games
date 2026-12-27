package app.taiga.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.random.Random

class HomeItem(val title: String, val tag: String, val subtitle: String)

private val Chalk = Color(0xFFEBECE6)
private val Ink = Color(0xFF0B0B0B)
private val Red = Color(0xFFF03222)
private val Teal = Color(0xFF24555A)
private val Peach = Color(0xFFEA935C)
private val Butter = Color(0xFFF2D93B)
private val Volt = Color(0xFFCBF23A)

/** Film grain, fixed by seed so it never shimmers. */
private fun DrawScope.grain(color: Color) {
    val r = Random(7)
    drawPoints(List(1400) { Offset(r.nextFloat() * size.width, r.nextFloat() * size.height) }, PointMode.Points, color, 2f)
}

/** A soft orb, cut into three slices that fall away to the right. */
private fun DrawScope.slicedOrb(center: Offset, radius: Float) {
    val brush = Brush.radialGradient(0f to Teal, 0.55f to Teal, 0.8f to Peach, 1f to Peach.copy(alpha = 0f), center = center, radius = radius)
    clipRect(0f, 0f, size.width * 0.62f, size.height) { drawCircle(brush, radius, center) }
    listOf(0.64f to 0.84f, 0.86f to 1f).forEachIndexed { i, (from, to) ->
        val c = center + Offset(size.width * 0.23f * (i + 1), 0f)
        val b = Brush.radialGradient(0f to Teal, 0.55f to Teal, 0.8f to Peach, 1f to Peach.copy(alpha = 0f), center = c, radius = radius)
        clipRect(size.width * from, 0f, size.width * to, size.height) { drawCircle(b, radius, c) }
    }
}

@Composable
private fun Wordmark() {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val base = sans(900, 84.sp, Ink, tracking = (-4).sp, line = 72.sp)
        val wanted = measurer.measure("TAI", base).size.width + measurer.measure("GAMES", base).size.width
        // Shrink to fit, so the offset second line never runs off a narrow phone
        val k = (constraints.maxWidth * 0.95f / wanted).coerceAtMost(1f)
        val style = sans(900, (84 * k).sp, Ink, tracking = (-4 * k).sp, line = (72 * k).sp)
        val indent = with(LocalDensity.current) { measurer.measure("TAI", style).size.width.toDp() }
        Column {
            BasicText("TAIGA", style = style, maxLines = 1, softWrap = false)
            BasicText("GAMES", Modifier.padding(start = indent), style = style.copy(color = Red), maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun Hero(who: String, status: String, onAuth: () -> Unit) {
    val measurer = rememberTextMeasurer()
    val side = sans(400, 26.sp, Ink, tracking = 0.sp)
    Box(Modifier.fillMaxWidth().height(480.dp).clipToBounds()) {
        Canvas(Modifier.matchParentSize()) {
            slicedOrb(Offset(size.width * 0.22f, size.height * 0.66f), size.width * 0.54f)
            val line = measurer.measure("ISSUE 01 — $who", side)
            val pivot = Offset(size.width - 8.dp.toPx(), 16.dp.toPx())
            rotate(90f, pivot) { drawText(line, topLeft = pivot) }
            grain(Ink.copy(alpha = 0.16f))
        }
        Column(Modifier.padding(start = 18.dp, top = 14.dp, end = 18.dp)) {
            Row(Modifier.press("auth", onAuth), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (status == "ONLINE") Teal else Red))
                BasicText("  $status", style = geo(700, 10.sp, Ink, tracking = 1.4.sp))
            }
            Spacer(Modifier.height(18.dp))
            Wordmark()
        }
        Image(painterResource(R.drawable.ic_mark), null, Modifier.align(Alignment.BottomEnd).padding(18.dp).size(120.dp).clip(CircleShape).background(Ink))
    }
}

/** Each game is its own poster; five treatments cycle. */
private fun DrawScope.art(style: Int) {
    val w = size.width
    val h = size.height
    when (style) {
        0 -> {
            val r = h * 0.27f
            drawCircle(Color(0xFF7FA9AE).copy(alpha = 0.45f), r, Offset(w * 0.7f, h * 0.3f))
            drawCircle(Teal.copy(alpha = 0.75f), r, Offset(w * 0.7f, h * 0.43f))
            drawCircle(Red, r, Offset(w * 0.7f, h * 0.58f))
            grain(Chalk.copy(alpha = 0.14f))
        }
        1 -> {
            drawCircle(Butter, h * 0.3f, Offset(w * 0.8f, h * 0.34f), style = androidx.compose.ui.graphics.drawscope.Stroke(h * 0.07f))
            drawCircle(Butter, h * 0.05f, Offset(w * 0.74f, h * 0.3f))
            drawCircle(Butter, h * 0.05f, Offset(w * 0.86f, h * 0.3f))
        }
        2 -> for (i in 0..5) {
            val x = w * 0.3f + i * w * 0.24f
            drawLine(Chalk, Offset(x, -20f), Offset(x + h * 0.7f, h * 0.68f), w * 0.09f)
        }
        3 -> {
            slicedOrb(Offset(w * 0.4f, h * 0.36f), h * 0.46f)
            grain(Ink.copy(alpha = 0.14f))
        }
        else -> {
            var edge = w * 0.36f
            var x = w * 0.3f
            var y = 0f
            repeat(5) {
                drawRect(Ink, Offset(x, y), Size(edge, edge * 0.7f))
                x += edge
                y += edge * 0.7f
                edge *= 0.55f
            }
        }
    }
}

@Composable
private fun Poster(index: Int, item: HomeItem, onOpen: () -> Unit) {
    val style = index % 5
    val bg = listOf(Ink, Ink, Volt, Chalk, Red)[style]
    val ink = if (style < 2) Chalk else Ink
    val title = if (style == 1) Butter else ink
    Box(Modifier.fillMaxWidth().height(340.dp).background(bg).clipToBounds().press(item.title, onOpen)) {
        Canvas(Modifier.matchParentSize()) {
            art(style)
            // the visible grid
            drawLine(ink.copy(alpha = 0.22f), Offset(0f, size.height * 0.68f), Offset(size.width, size.height * 0.68f), 1f)
            drawLine(ink.copy(alpha = 0.22f), Offset(size.width * 0.66f, size.height * 0.68f), Offset(size.width * 0.66f, size.height), 1f)
        }
        BasicText((index + 1).toString(), Modifier.padding(18.dp), style = sans(400, 54.sp, if (style == 2) Ink else title))
        Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
            BasicText(
                item.title.uppercase().replace(" ", "\n"),
                style = sans(900, 52.sp, title, tracking = (-2.2).sp, line = 46.sp),
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                BasicText(item.subtitle, Modifier.weight(2f), style = sans(500, 10.sp, ink.copy(alpha = 0.8f), line = 13.sp), maxLines = 4)
                BasicText(item.tag.replace(" · ", "\n"), Modifier.weight(1f), style = geo(700, 9.sp, ink, tracking = 1.sp, line = 13.sp))
            }
        }
    }
}

@Composable
fun HomeScreen(
    who: String,
    items: List<HomeItem>,
    status: String,
    notice: String?,
    onAuth: () -> Unit,
    onPick: (String) -> Unit,
    onOpen: (Int) -> Unit,
) {
    Column(Modifier.fillMaxSize().background(Ink).statusBarsPadding().background(Chalk).verticalScroll(rememberScrollState()).navigationBarsPadding()) {
        Hero(who, status, onAuth)
        if (notice != null) {
            BasicText(notice, Modifier.fillMaxWidth().background(Red).press("notice", onAuth).padding(18.dp), style = sans(700, 14.sp, Ink))
        }
        // Players as discs
        Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            ORDER.forEach { p ->
                val on = p == who
                Box(
                    Modifier.size(68.dp).clip(CircleShape).background(if (on) Ink else Color.Transparent)
                        .border(1.dp, Ink, CircleShape).press(p) { onPick(p) },
                    contentAlignment = Alignment.Center,
                ) { BasicText(p, style = sans(900, 13.sp, if (on) Chalk else Ink)) }
            }
        }
        // A contents page that is also the menu
        Column(Modifier.fillMaxWidth().background(Ink).padding(vertical = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            items.forEachIndexed { i, item ->
                BasicText(
                    "${i + 1}.${item.title.uppercase()}",
                    Modifier.press(i) { onOpen(i) },
                    style = sans(900, 30.sp, Butter, tracking = (-1.2).sp, line = 34.sp),
                )
            }
        }
        items.forEachIndexed { i, item -> Poster(i, item) { onOpen(i) } }
    }
}
