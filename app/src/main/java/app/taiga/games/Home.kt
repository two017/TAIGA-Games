package app.taiga.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class HomeItem(val title: String, val tag: String, val subtitle: String)

private val Ink = Color(0xFF0B0B0B)
private val Chalk = Color(0xFFEBECE6)
private val Red = Color(0xFFF03222)

private val Blurbs = listOf(
    "8-BALL · SNOOKER · 5 MORE", "3D · QUEEN · 1V1 & 2V2", "3D · 5 MARBLES", "1V1 · 2V2 · CUPS", "ONLINE · ONE PHONE",
    "TAKE TURNS ANYTIME", "ONE PUZZLE A DAY", "PROBABILITY LAB",
)
private val Grounds = listOf(Chalk, Color(0xFFD8AE6E), Panel, Red, Panel, Teal, Chalk, Panel)

/** A small drawing that says what each game is; x is measured from the right edge. */
private fun DrawScope.art(index: Int, bg: Color) {
    val w = size.width
    val d = 1.dp.toPx()
    when (index) {
        0 -> {
            val c = Offset(w - 96f * d, 88f * d)
            drawCircle(Brush.radialGradient(0f to Teal, 0.5f to Teal, 0.78f to Peach, 1f to Peach.copy(alpha = 0f), center = c, radius = 112f * d), 112f * d, c)
            listOf(40f, 18f).forEach { drawRect(bg, Offset(w - it * d, 0f), Size(5f * d, size.height)) }
            drawCircle(Color(0xFF0B0B0B), 34f * d, Offset(w - 92f * d, 106f * d))
            drawCircle(Color(0xFFEBECE6), 15f * d, Offset(w - 92f * d, 106f * d))
            drawCircle(Color(0xFF0B0B0B), 4f * d, Offset(w - 92f * d, 101.5f * d), style = Stroke(2.5f * d))
            drawCircle(Color(0xFF0B0B0B), 5f * d, Offset(w - 92f * d, 110.5f * d), style = Stroke(2.5f * d))
        }
        1 -> {
            // Iconic Carrom board corner: dark pocket + rosewood frame + compass ring + crimson Queen + ivory/ebony coins
            drawRect(Color(0xFF4A2A18), Offset(w - 134f * d, 0f), Size(134f * d, 10f * d))
            drawRect(Color(0xFF4A2A18), Offset(w - 10f * d, 0f), Size(10f * d, size.height))
            drawCircle(Color(0xFF14100E), 16f * d, Offset(w - 22f * d, 22f * d))
            drawCircle(Color(0xFF221812), 42f * d, Offset(w - 78f * d, 86f * d), style = Stroke(2.5f * d))
            drawCircle(Color(0xFFC62228), 14f * d, Offset(w - 78f * d, 86f * d))
            drawCircle(Color(0xFFF2CA70), 8f * d, Offset(w - 78f * d, 86f * d), style = Stroke(2f * d))
            drawCircle(Color(0xFF221E20), 12f * d, Offset(w - 104f * d, 72f * d))
            drawCircle(Color(0xFFF2E4C6), 12f * d, Offset(w - 54f * d, 100f * d))
            drawCircle(Color(0xFFF6C676), 17f * d, Offset(w - 128f * d, 126f * d))
            drawCircle(Color(0xFFD64E24), 11f * d, Offset(w - 128f * d, 126f * d), style = Stroke(2.5f * d))
        }
        2 -> {
            drawCircle(Color(0xFFEA935C), 9f * d, Offset(w - 86f * d, 26f * d))
            drawCircle(Color(0xFF24555A), 13f * d, Offset(w - 62f * d, 42f * d))
            drawCircle(Color(0xFFF03222), 19f * d, Offset(w - 30f * d, 62f * d))
        }
        3 -> {
            drawCircle(Color(0xFFEBECE6), 26f * d, Offset(w - 40f * d, 40f * d))
            drawLine(Color(0xFFF03222), Offset(w - 54f * d, 18f * d), Offset(w - 26f * d, 62f * d), 2f * d)
            drawLine(Color(0xFFF03222), Offset(w - 60f * d, 23f * d), Offset(w - 32f * d, 67f * d), 2f * d)
        }
        4 -> {
            drawCircle(Color(0xFFF03222), 13f * d, Offset(w - 56f * d, 30f * d))
            drawCircle(Color(0xFF2F7D57), 13f * d, Offset(w - 28f * d, 30f * d))
            drawCircle(Color(0xFFE8B93B), 13f * d, Offset(w - 56f * d, 58f * d))
            drawCircle(Color(0xFF3D6FB6), 13f * d, Offset(w - 28f * d, 58f * d))
        }
        5 -> {
            drawRoundRect(Color(0xFFEA935C), Offset(w - 51f * d, 27f * d), Size(24f * d, 24f * d), CornerRadius(4f * d))
            drawCircle(Color(0xFFEBECE6), 3f * d, Offset(w - 75f * d, 27f * d))
            drawCircle(Color(0xFFEBECE6), 3f * d, Offset(w - 75f * d, 51f * d))
            drawCircle(Color(0xFFEBECE6), 3f * d, Offset(w - 75f * d, 75f * d))
            drawCircle(Color(0xFFEBECE6), 3f * d, Offset(w - 51f * d, 27f * d))
            drawCircle(Color(0xFFEBECE6), 3f * d, Offset(w - 51f * d, 51f * d))
            drawCircle(Color(0xFFEBECE6), 3f * d, Offset(w - 51f * d, 75f * d))
            drawCircle(Color(0xFFEBECE6), 3f * d, Offset(w - 27f * d, 27f * d))
            drawCircle(Color(0xFFEBECE6), 3f * d, Offset(w - 27f * d, 51f * d))
            drawCircle(Color(0xFFEBECE6), 3f * d, Offset(w - 27f * d, 75f * d))
        }
        6 -> {
            drawRoundRect(Color(0xFF24555A), Offset(w - 94f * d, 22f * d), Size(14f * d, 14f * d), CornerRadius(3f * d))
            drawRoundRect(Color(0xFF24555A), Offset(w - 76f * d, 22f * d), Size(14f * d, 14f * d), CornerRadius(3f * d))
            drawRoundRect(Color(0xFFF03222), Offset(w - 58f * d, 22f * d), Size(14f * d, 14f * d), CornerRadius(3f * d))
            drawRoundRect(Color(0xFF24555A), Offset(w - 40f * d, 22f * d), Size(14f * d, 14f * d), CornerRadius(3f * d))
            drawRoundRect(Color(0xFF24555A), Offset(w - 22f * d, 22f * d), Size(14f * d, 14f * d), CornerRadius(3f * d))
        }
        7 -> {
            drawCircle(Color(0xFFF03222), 9f * d, Offset(w - 34f * d, 36f * d), style = Stroke(4f * d))
            drawCircle(Color(0xFFEA935C), 22f * d, Offset(w - 34f * d, 36f * d), style = Stroke(2f * d))
            drawCircle(Color(0xFF24555A), 36f * d, Offset(w - 34f * d, 36f * d), style = Stroke(2f * d))
        }
    }
}

@Composable
private fun GameCard(index: Int, title: String, modifier: Modifier, onOpen: () -> Unit) {
    val bg = Grounds.getOrElse(index) { Panel }
    val ink = if (bg == Chalk || bg == Red || index == 1) Ink else Chalk
    val big = index == 0 || index == 1
    Box(modifier.height(if (index == 0) 170.dp else if (index == 1) 144.dp else 120.dp).clip(RoundedCornerShape(22.dp)).background(bg).press(title, onOpen)) {
        Canvas(Modifier.matchParentSize()) { art(index, bg) }
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
            BasicText(title, style = sans(900, if (big) 32.sp else 20.sp, ink, tracking = (-0.5).sp), maxLines = 1, softWrap = false)
            BasicText(Blurbs.getOrElse(index) { "" }, style = geo(700, 9.sp, if (bg == Panel) Mute else ink, tracking = 0.5.sp), maxLines = 1)
        }
    }
}

@Composable
private fun Wordmark() {
    val style = sans(900, 40.sp, Chalk, tracking = (-1.5).sp, line = 36.sp)
    val measurer = rememberTextMeasurer()
    val indent = with(LocalDensity.current) { measurer.measure("TAI", style).size.width.toDp() }
    // A single line keeps its natural height whatever lineHeight says, so pull the lines together
    val overlap = with(LocalDensity.current) { 12.sp.toDp() }
    Column(verticalArrangement = Arrangement.spacedBy(-overlap)) {
        BasicText("TAIGA", style = style)
        BasicText("GAMES", Modifier.padding(start = indent), style = style.copy(color = Red))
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
    online: Map<String, Live.PresenceEntry> = emptyMap(),
    onJoinFriend: (String, Live.PresenceEntry) -> Unit = { _, _ -> },
    challenges: List<Live.Challenge> = emptyList(),
    onAcceptChallenge: (Live.Challenge) -> Unit = {},
    onDismissChallenge: (Live.Challenge) -> Unit = {},
    onChallengeFriend: (String, String) -> Unit = { _, _ -> },
    onSounds: () -> Unit = {},
) {
    Column(
        Modifier.fillMaxSize().background(Ink).statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            Wordmark()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                BasicText(
                    if (MemeAudio.muted) "MUTE" else "SFX",
                    Modifier.clip(CircleShape).background(Panel)
                        .press("sounds", onSounds)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    style = geo(700, 9.sp, if (MemeAudio.muted) Mute else Mint, tracking = 0.8.sp),
                )
                Row(Modifier.press("auth", onAuth).padding(horizontal = 6.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (status == "ONLINE") Mint else Red))
                    BasicText("  $status", style = geo(700, 10.sp, Mute, tracking = 1.sp))
                }
            }
        }
        Row(Modifier.fillMaxWidth().clip(CircleShape).background(Panel).padding(4.dp)) {
            ORDER.forEach { p ->
                val on = p == who
                Box(
                    Modifier.weight(1f).height(36.dp).clip(CircleShape).background(if (on) Chalk else Panel).press(p) { onPick(p) },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(p, style = sans(800, 12.sp, if (on) Ink else Chalk))
                    if (p in online) Box(Modifier.align(Alignment.CenterEnd).padding(end = 8.dp).size(7.dp).clip(CircleShape).background(Mint))
                }
            }
        }
        ChallengeBanner(
            challenges = challenges,
            onAccept = onAcceptChallenge,
            onDismiss = onDismissChallenge,
            modifier = Modifier.fillMaxWidth(),
        )
        // Presence rows: tap to join/watch a friend's active room, or challenge an idle friend
        online.forEach { (name, entry) ->
            val index = items.indexOfFirst { it.title == entry.game }
            if (index >= 0) {
                val action = if (entry.room.isNotBlank()) "JOIN / WATCH →" else "OPEN →"
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel)
                        .press("$name${entry.game}${entry.room}") { onJoinFriend(name, entry) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText("$name is in ${entry.game}", style = sans(700, 11.sp, Mint))
                    BasicText(action, style = geo(700, 9.sp, Chalk, tracking = 0.6.sp))
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText("$name is online", style = sans(600, 11.sp, Mute))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Pool 3D", "Hand Cricket").forEach { g ->
                            BasicText(
                                g.uppercase(),
                                Modifier.clip(CircleShape).background(Ink)
                                    .press("ch_${name}_$g") { onChallengeFriend(name, g) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                style = geo(700, 8.sp, Mint, tracking = 0.5.sp),
                            )
                        }
                    }
                }
            }
        }
        if (notice != null) {
            BasicText(
                notice,
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Red).press("notice", onAuth).padding(14.dp),
                style = sans(700, 13.sp, Ink),
            )
        }
        items.getOrNull(0)?.let { GameCard(0, it.title, Modifier.fillMaxWidth()) { onOpen(0) } }
        items.getOrNull(1)?.let { GameCard(1, it.title, Modifier.fillMaxWidth()) { onOpen(1) } }
        items.indices.drop(2).chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { i -> GameCard(i, items[i].title, Modifier.weight(1f)) { onOpen(i) } }
            }
        }
    }
}
