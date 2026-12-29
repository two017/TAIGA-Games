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
private val PosterCobalt = Color(0xFF1D4ED8)
private val PosterAcid = Color(0xFFD8F744)
private val PosterNavy = Color(0xFF0E1D2D)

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

        // ───────── Slab 3: CHAIN REACTION ─────────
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

        // ───────── Arcade Expansion: Zero-radius 2-column brutalist poster grid ─────────
        Row(Modifier.fillMaxWidth().height(152.dp)) {
            PosterGlyphTile(
                title = "CONNECT\n4",
                sub = "POP-OUT · 7×6",
                bg = PosterCobalt,
                ink = PosterChalk,
                modifier = Modifier.weight(1f),
                onTap = { openByTitle("Connect 4") },
            ) {
                // Diagonal winning 4-in-a-row disc grid
                val r = 4.6.dp.toPx()
                val step = 12.dp.toPx()
                for (col in 0..3) {
                    for (row in 0..3) {
                        val cx = size.width - (3 - col) * step - r - 2.dp.toPx()
                        val cy = size.height - (3 - row) * step - r - 2.dp.toPx()
                        val diag = col + row == 3
                        val opp = (col == 1 && row == 3) || (col == 2 && row == 2) || (col == 3 && row == 3)
                        drawCircle(
                            color = when {
                                diag -> PosterAcid
                                opp -> PosterOrange
                                else -> PosterChalk.copy(alpha = 0.25f)
                            },
                            radius = r,
                            center = Offset(cx, cy),
                        )
                    }
                }
            }
            PosterGlyphTile(
                title = "LIAR'S\nDICE",
                sub = "2–5P · BLUFF",
                bg = PosterAcid,
                ink = PosterInk,
                modifier = Modifier.weight(1f),
                onTap = { openByTitle("Liar's Dice") },
            ) {
                // Brutalist tilted die face showing 5 pips
                val box = 44.dp.toPx()
                val left = size.width - box - 2.dp.toPx()
                val top = size.height - box - 2.dp.toPx()
                drawRect(PosterInk, Offset(left, top), Size(box, box))
                val pipR = 4.dp.toPx()
                val ins = 11.dp.toPx()
                drawCircle(PosterAcid, pipR, Offset(left + ins, top + ins))
                drawCircle(PosterAcid, pipR, Offset(left + box - ins, top + ins))
                drawCircle(PosterOrange, pipR, Offset(left + box * 0.5f, top + box * 0.5f))
                drawCircle(PosterAcid, pipR, Offset(left + ins, top + box - ins))
                drawCircle(PosterAcid, pipR, Offset(left + box - ins, top + box - ins))
            }
        }
        Row(Modifier.fillMaxWidth().height(152.dp)) {
            PosterGlyphTile(
                title = "ULTIMATE\nTTT",
                sub = "9×9 · META",
                bg = PosterChalk,
                ink = PosterInk,
                modifier = Modifier.weight(1f),
                onTap = { openByTitle("Ultimate TTT") },
            ) {
                // Sharp 3x3 fractal meta grid with glowing target square + X/O
                val s = 48.dp.toPx()
                val x0 = size.width - s - 2.dp.toPx()
                val y0 = size.height - s - 2.dp.toPx()
                val cell = s / 3f
                drawRect(PosterOrange, Offset(x0 + cell, y0 + cell), Size(cell, cell))
                for (i in 1..2) {
                    drawLine(PosterInk, Offset(x0 + i * cell, y0), Offset(x0 + i * cell, y0 + s), 2.5.dp.toPx())
                    drawLine(PosterInk, Offset(x0, y0 + i * cell), Offset(x0 + s, y0 + i * cell), 2.5.dp.toPx())
                }
                drawLine(PosterInk, Offset(x0 + 3.dp.toPx(), y0 + 3.dp.toPx()), Offset(x0 + cell - 3.dp.toPx(), y0 + cell - 3.dp.toPx()), 2.dp.toPx())
                drawLine(PosterInk, Offset(x0 + cell - 3.dp.toPx(), y0 + 3.dp.toPx()), Offset(x0 + 3.dp.toPx(), y0 + cell - 3.dp.toPx()), 2.dp.toPx())
                drawCircle(PosterInk, cell * 0.30f, Offset(x0 + cell * 2.5f, y0 + cell * 2.5f), style = Stroke(2.dp.toPx()))
            }
            PosterGlyphTile(
                title = "BATTLE-\nSHIP",
                sub = "8×8 · 10×10",
                bg = PosterNavy,
                ink = PosterChalk,
                modifier = Modifier.weight(1f),
                onTap = { openByTitle("Battleship") },
            ) {
                // Concentric naval radar sweep + red hit blip
                val c = Offset(size.width - 26.dp.toPx(), size.height - 26.dp.toPx())
                drawCircle(PosterMint.copy(alpha = 0.7f), 25.dp.toPx(), c, style = Stroke(2.dp.toPx()))
                drawCircle(PosterMint.copy(alpha = 0.45f), 14.dp.toPx(), c, style = Stroke(1.5.dp.toPx()))
                drawLine(PosterMint.copy(alpha = 0.4f), Offset(c.x - 27.dp.toPx(), c.y), Offset(c.x + 27.dp.toPx(), c.y), 1.dp.toPx())
                drawLine(PosterMint.copy(alpha = 0.4f), Offset(c.x, c.y - 27.dp.toPx()), Offset(c.x, c.y + 27.dp.toPx()), 1.dp.toPx())
                drawCircle(PosterRed, 5.dp.toPx(), Offset(c.x + 11.dp.toPx(), c.y - 10.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth().height(152.dp)) {
            PosterGlyphTile(
                title = "MINE-\nSWEEPER",
                sub = "DAILY · DUEL",
                bg = PosterRed,
                ink = PosterInk,
                modifier = Modifier.weight(1f),
                onTap = { openByTitle("Minesweeper") },
            ) {
                // Crisp geometric naval mine starburst
                val c = Offset(size.width - 26.dp.toPx(), size.height - 26.dp.toPx())
                val r = 14.dp.toPx()
                val spike = 24.dp.toPx()
                drawLine(PosterInk, Offset(c.x - spike, c.y), Offset(c.x + spike, c.y), 3.5.dp.toPx())
                drawLine(PosterInk, Offset(c.x, c.y - spike), Offset(c.x, c.y + spike), 3.5.dp.toPx())
                val d = spike * 0.72f
                drawLine(PosterInk, Offset(c.x - d, c.y - d), Offset(c.x + d, c.y + d), 3.dp.toPx())
                drawLine(PosterInk, Offset(c.x + d, c.y - d), Offset(c.x - d, c.y + d), 3.dp.toPx())
                drawCircle(PosterInk, r, c)
                drawCircle(PosterChalk, 3.5.dp.toPx(), Offset(c.x - 4.dp.toPx(), c.y - 4.dp.toPx()))
            }
            PosterGlyphTile(
                title = "MANCALA",
                sub = "2×6 · CAPTURE",
                bg = PosterCharcoal,
                ink = PosterChalk,
                modifier = Modifier.weight(1f),
                onTap = { openByTitle("Mancala") },
            ) {
                // Two parallel seed pits with vibrant scattered seeds
                val p1 = Offset(size.width - 38.dp.toPx(), size.height - 20.dp.toPx())
                val p2 = Offset(size.width - 14.dp.toPx(), size.height - 20.dp.toPx())
                drawCircle(PosterBirch.copy(alpha = 0.25f), 11.dp.toPx(), p1)
                drawCircle(PosterBirch, 11.dp.toPx(), p1, style = Stroke(2.dp.toPx()))
                drawCircle(PosterBirch.copy(alpha = 0.25f), 11.dp.toPx(), p2)
                drawCircle(PosterBirch, 11.dp.toPx(), p2, style = Stroke(2.dp.toPx()))
                drawCircle(PosterOrange, 3.dp.toPx(), Offset(p1.x - 3.dp.toPx(), p1.y - 2.dp.toPx()))
                drawCircle(PosterChalk, 3.dp.toPx(), Offset(p1.x + 3.dp.toPx(), p1.y + 3.dp.toPx()))
                drawCircle(PosterMint, 3.dp.toPx(), Offset(p2.x - 2.dp.toPx(), p2.y + 3.dp.toPx()))
                drawCircle(PosterBirch, 3.dp.toPx(), Offset(p2.x + 3.dp.toPx(), p2.y - 3.dp.toPx()))
                drawCircle(PosterChalk, 2.5.dp.toPx(), Offset(p2.x - 3.dp.toPx(), p2.y - 4.dp.toPx()))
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
private fun PosterGlyphTile(
    title: String,
    sub: String,
    bg: Color,
    ink: Color,
    modifier: Modifier,
    onTap: () -> Unit,
    glyph: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit,
) {
    Box(
        modifier
            .fillMaxSize()
            .background(bg)
            .press(title, onTap)
            .padding(16.dp),
    ) {
        Canvas(Modifier.align(Alignment.BottomEnd).size(62.dp)) { glyph() }
        BasicText(
            title,
            style = sans(900, 23.sp, ink, tracking = (-1.0).sp, line = 22.sp),
            modifier = Modifier.align(Alignment.TopStart),
        )
        BasicText(
            sub,
            style = geo(700, 8.5.sp, ink.copy(alpha = 0.78f), tracking = 0.6.sp),
            modifier = Modifier.align(Alignment.BottomStart),
        )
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
