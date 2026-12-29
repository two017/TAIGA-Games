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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar

class HomeItem(val title: String, val tag: String, val subtitle: String)

private val PosterOrange = Color(0xFFFF4D00)
private val PosterCharcoal = Color(0xFF232120)
private val PosterMint = Color(0xFF28E09B)
private val PosterBirch = Color(0xFFD8AE6E)
private val PosterTeal = Color(0xFF1C484D)
private val PosterChalk = Color(0xFFEBECE6)
private val PosterRed = Color(0xFFF03222)
private val PosterInk = Color(0xFF000000)

private fun greetingForHour(hour24: Int): String = when (hour24) {
    in 0..4, in 22..23 -> "Up late,"
    in 5..11 -> "Morning,"
    in 12..16 -> "Afternoon,"
    else -> "Evening,"
}

/**
 * Full-bleed Swiss brutalist poster Home screen inspired directly by the user's sketch:
 * - Black top band with razor horizontal rule feeding the bold white TAIGA wordmark
 * - Personal time-aware greeting ("Up late, Aryan K?") + live presence callout ("So is Aryan R. Take him on. ↗")
 * - Zero-radius edge-to-edge poster slabs stacked seamlessly
 */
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
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greet = greetingForHour(hour)
    val displayName = PLAYER_NAMES[who] ?: who
    val firstOnline = online.entries.firstOrNull()
    val onlineLabel = if (firstOnline != null) PLAYER_NAMES[firstOnline.key] ?: firstOnline.key else null

    fun openByTitle(t: String) {
        val i = items.indexOfFirst { it.title == t }
        if (i >= 0) onOpen(i)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(PosterInk)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState()),
    ) {
        // ───────── Top Brutalist Black Masthead ─────────
        Column(
            Modifier
                .fillMaxWidth()
                .background(PosterInk)
                .padding(bottom = 18.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f).height(5.dp).background(PosterChalk))
                BasicText(
                    "TAIGA",
                    style = sans(900, 34.sp, PosterChalk, tracking = (-1.6).sp),
                    modifier = Modifier.padding(start = 8.dp, end = 10.dp),
                )
            }

            Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) {
                BasicText(greet, style = sans(900, 38.sp, PosterChalk, tracking = (-1.5).sp, line = 38.sp))
                Row(verticalAlignment = Alignment.Bottom) {
                    BasicText(displayName, style = sans(900, 38.sp, PosterOrange, tracking = (-1.5).sp, line = 38.sp))
                    BasicText("?", style = sans(900, 38.sp, PosterChalk, tracking = (-1.5).sp, line = 38.sp))
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .press("live_cta") {
                            if (firstOnline != null) {
                                if (firstOnline.value.game.isNotBlank()) onJoinFriend(firstOnline.key, firstOnline.value)
                                else onChallengeFriend(firstOnline.key, "Pool 3D")
                            } else {
                                openByTitle("Pool 3D")
                            }
                        },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        if (onlineLabel != null) "So is $onlineLabel. Take him on. ↗"
                        else "Set up a match and call the boys. ↗",
                        style = sans(500, 14.sp, PosterChalk.copy(alpha = 0.88f)),
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Seat chips
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        ORDER.forEach { p ->
                            val on = p == who
                            Row(
                                Modifier
                                    .background(if (on) PosterChalk else PosterCharcoal)
                                    .press("seat_$p") { onPick(p) }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (p in online) Box(Modifier.size(5.dp).clip(CircleShape).background(PosterMint))
                                BasicText(p, style = geo(700, 9.sp, if (on) PosterInk else PosterChalk.copy(alpha = 0.72f)))
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        BasicText(
                            if (MemeAudio.muted) "MUTE" else "SFX",
                            Modifier
                                .background(PosterCharcoal)
                                .press("sounds", onSounds)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            style = geo(700, 9.sp, if (MemeAudio.muted) Mute else PosterMint, tracking = 0.8.sp),
                        )
                        Row(
                            Modifier.background(PosterCharcoal).press("auth", onAuth).padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(if (status == "ONLINE") PosterMint else PosterRed))
                            BasicText(
                                if (status == "ONLINE") "LIVE" else status.take(7),
                                style = geo(700, 9.sp, PosterChalk, tracking = 0.7.sp),
                            )
                        }
                    }
                }
            }
        }

        if (challenges.isNotEmpty()) {
            ChallengeBanner(
                challenges = challenges,
                onAccept = onAcceptChallenge,
                onDismiss = onDismissChallenge,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        if (notice != null) {
            BasicText(
                notice,
                Modifier.fillMaxWidth().background(PosterRed).press("notice", onAuth).padding(horizontal = 16.dp, vertical = 10.dp),
                style = sans(700, 12.sp, PosterInk),
            )
        }

        // ───────── Slab 1: BILLIARDS (exact sketch #2 layout!) ─────────
        Box(
            Modifier
                .fillMaxWidth()
                .height(216.dp)
                .background(PosterOrange)
                .press("Pool 3D") { openByTitle("Pool 3D") }
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            BasicText(
                "BILLIARDS",
                style = sans(900, 50.sp, PosterInk, tracking = (-2.2).sp, line = 46.sp),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.align(Alignment.TopStart),
            )
            // Two-column compact variant list on bottom left
            Row(
                Modifier.align(Alignment.BottomStart).padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BasicText("8-ball", style = sans(600, 13.sp, PosterInk))
                    BasicText("Snooker", style = sans(600, 13.sp, PosterInk))
                    BasicText("Killer", style = sans(600, 13.sp, PosterInk))
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BasicText("Cutthroat", style = sans(600, 13.sp, PosterInk))
                    BasicText("9-ball", style = sans(600, 13.sp, PosterInk))
                    BasicText("Rotation", style = sans(600, 13.sp, PosterInk))
                }
            }
            // Iconic bold black 8-ball silhouette with vermilion number spot
            Box(Modifier.align(Alignment.BottomEnd).size(116.dp)) {
                Canvas(Modifier.fillMaxSize()) {
                    drawCircle(PosterInk, size.minDimension * 0.49f, Offset(size.width * 0.5f, size.height * 0.5f))
                    drawCircle(PosterOrange, size.minDimension * 0.21f, Offset(size.width * 0.61f, size.height * 0.37f))
                }
                BasicText(
                    "8",
                    style = sans(900, 30.sp, PosterInk),
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 20.dp, end = 34.dp),
                )
            }
        }

        // ───────── Slab 2: HAND-CRICKET (exact sketch #2 layout with real Allkin glyph!) ─────────
        Box(
            Modifier
                .fillMaxWidth()
                .height(216.dp)
                .background(PosterCharcoal)
                .press("Hand Cricket") { openByTitle("Hand Cricket") }
                .padding(horizontal = 18.dp, vertical = 18.dp),
        ) {
            Column(Modifier.align(Alignment.TopStart)) {
                BasicText("HAND-", style = sans(900, 48.sp, PosterChalk, tracking = (-2.0).sp, line = 44.sp), maxLines = 1)
                BasicText("CRICKET", style = sans(900, 48.sp, PosterChalk, tracking = (-2.0).sp, line = 44.sp), maxLines = 1)
            }
            HandSticker(
                name = "victory",
                height = 98.dp,
                ink = PosterChalk,
                accent = PosterOrange,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 4.dp),
            )
            Row(
                Modifier.align(Alignment.BottomStart),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                BasicText("1v1", style = sans(600, 14.sp, PosterChalk.copy(alpha = 0.85f)))
                BasicText("2v2", style = sans(600, 14.sp, PosterChalk.copy(alpha = 0.85f)))
                BasicText("Cups", style = sans(600, 14.sp, PosterChalk.copy(alpha = 0.85f)))
            }
        }

        // ───────── Slab 3: CHAIN REACTION (NEW!) ─────────
        Box(
            Modifier
                .fillMaxWidth()
                .height(166.dp)
                .background(PosterMint)
                .press("Chain Reaction") { openByTitle("Chain Reaction") }
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            Column(Modifier.align(Alignment.TopStart)) {
                BasicText("CHAIN", style = sans(900, 40.sp, PosterInk, tracking = (-1.8).sp, line = 36.sp))
                BasicText("REACTION", style = sans(900, 40.sp, PosterInk, tracking = (-1.8).sp, line = 36.sp))
            }
            BasicText(
                "2–5P · VS BOT · ONLINE",
                style = geo(700, 10.sp, PosterInk, tracking = 0.8.sp),
                modifier = Modifier.align(Alignment.BottomStart),
            )
            Canvas(Modifier.align(Alignment.CenterEnd).size(110.dp)) {
                val c = Offset(size.width * 0.56f, size.height * 0.52f)
                drawCircle(PosterInk, 44.dp.toPx(), c, style = Stroke(3.dp.toPx()))
                drawCircle(PosterInk, 28.dp.toPx(), c, style = Stroke(2.dp.toPx()))
                drawCircle(PosterInk, 12.dp.toPx(), c)
                drawCircle(PosterOrange, 11.dp.toPx(), Offset(c.x + 28.dp.toPx(), c.y - 26.dp.toPx()))
                drawCircle(PosterInk, 8.dp.toPx(), Offset(c.x - 32.dp.toPx(), c.y + 18.dp.toPx()))
            }
        }

        // ───────── Slab 4: CARROM 3D ─────────
        Box(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
                .background(PosterBirch)
                .press("Carrom 3D") { openByTitle("Carrom 3D") }
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            BasicText(
                "CARROM 3D",
                style = sans(900, 40.sp, PosterInk, tracking = (-1.8).sp),
                modifier = Modifier.align(Alignment.TopStart),
            )
            BasicText(
                "Queen · Cover · 1v1 & 2v2",
                style = sans(600, 13.sp, PosterInk.copy(alpha = 0.85f)),
                modifier = Modifier.align(Alignment.BottomStart),
            )
            Canvas(Modifier.align(Alignment.CenterEnd).size(110.dp)) {
                val c = Offset(size.width * 0.6f, size.height * 0.52f)
                drawCircle(PosterInk, 38.dp.toPx(), c, style = Stroke(3.dp.toPx()))
                drawCircle(Color(0xFFC62228), 15.dp.toPx(), c)
                drawCircle(Color(0xFFF2CA70), 8.dp.toPx(), c, style = Stroke(2.dp.toPx()))
                drawCircle(PosterInk, 11.dp.toPx(), Offset(c.x - 34.dp.toPx(), c.y + 20.dp.toPx()))
                drawCircle(PosterChalk, 14.dp.toPx(), Offset(c.x + 28.dp.toPx(), c.y + 30.dp.toPx()))
                drawCircle(PosterOrange, 9.dp.toPx(), Offset(c.x + 28.dp.toPx(), c.y + 30.dp.toPx()), style = Stroke(2.dp.toPx()))
            }
        }

        // ───────── Zero-radius 2-column brutalist grid for remaining games ─────────
        Row(Modifier.fillMaxWidth().height(132.dp)) {
            PosterTile("MARBLE\nRACE", "3D · 5 MARBLES", PosterTeal, PosterChalk, Modifier.weight(1f)) {
                openByTitle("Marble Race")
            }
            PosterTile("LUDO", "ONLINE · LOCAL", PosterChalk, PosterInk, Modifier.weight(1f)) {
                openByTitle("Ludo")
            }
        }
        Row(Modifier.fillMaxWidth().height(132.dp)) {
            PosterTile("DOTS &\nBOXES", "ASYNC · 4×4–7×7", PosterRed, PosterInk, Modifier.weight(1f)) {
                openByTitle("Dots & Boxes")
            }
            PosterTile("DAILY\nWORD", "SHARED PUZZLE", PosterCharcoal, PosterChalk, Modifier.weight(1f)) {
                openByTitle("Daily Word")
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(92.dp)
                .background(PosterChalk)
                .press("Signal Room") { openByTitle("Signal Room") }
                .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            BasicText("SIGNAL ROOM", style = sans(900, 28.sp, PosterInk, tracking = (-1.2).sp), modifier = Modifier.align(Alignment.TopStart))
            BasicText("Bayesian probability lab", style = sans(600, 12.sp, PosterInk.copy(alpha = 0.7f)), modifier = Modifier.align(Alignment.BottomStart))
            Canvas(Modifier.align(Alignment.CenterEnd).size(64.dp)) {
                val c = Offset(size.width * 0.55f, size.height * 0.5f)
                drawCircle(PosterRed, 9.dp.toPx(), c, style = Stroke(4.dp.toPx()))
                drawCircle(PosterInk, 20.dp.toPx(), c, style = Stroke(2.dp.toPx()))
                drawCircle(PosterTeal, 30.dp.toPx(), c, style = Stroke(2.dp.toPx()))
            }
        }
    }
}

@Composable
private fun PosterTile(
    title: String,
    sub: String,
    bg: Color,
    ink: Color,
    modifier: Modifier,
    onTap: () -> Unit,
) {
    Box(
        modifier
            .fillMaxSize()
            .background(bg)
            .press(title, onTap)
            .padding(16.dp),
    ) {
        BasicText(
            title,
            style = sans(900, 24.sp, ink, tracking = (-1.0).sp, line = 24.sp),
            modifier = Modifier.align(Alignment.TopStart),
        )
        BasicText(
            sub,
            style = geo(700, 9.sp, ink.copy(alpha = 0.72f), tracking = 0.7.sp),
            modifier = Modifier.align(Alignment.BottomStart),
        )
    }
}
