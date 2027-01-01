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
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar

class HomeItem(val title: String, val tag: String, val subtitle: String)

private fun greetingForHour(hour24: Int): String = when (hour24) {
    in 0..4, in 22..23 -> "Up late,"
    in 5..11 -> "Morning,"
    in 12..16 -> "Afternoon,"
    else -> "Evening,"
}

/** Full-bleed slabs, one per game. Rules: .claude/skills/taiga-design/SKILL.md */
@Composable
fun HomeScreen(
    who: String,
    items: List<HomeItem>,
    status: String,
    notice: String?,
    onAuth: () -> Unit,
    onPick: (String) -> Unit,
    onOpen: (Int, Offset) -> Unit,
    online: Map<String, Live.PresenceEntry> = emptyMap(),
    onJoinFriend: (String, Live.PresenceEntry) -> Unit = { _, _ -> },
    challenges: List<Live.Challenge> = emptyList(),
    onAcceptChallenge: (Live.Challenge) -> Unit = {},
    onDismissChallenge: (Live.Challenge) -> Unit = {},
    onChallengeFriend: (String, String) -> Unit = { _, _ -> },
    onSounds: () -> Unit = {},
    onNotice: (() -> Unit)? = null,
) {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greet = greetingForHour(hour)
    val displayName = PLAYER_NAMES[who] ?: who
    val firstOnline = online.entries.firstOrNull()
    val onlineLabel = if (firstOnline != null) PLAYER_NAMES[firstOnline.key] ?: firstOnline.key else null

    fun open(title: String, from: Offset) {
        val i = items.indexOfFirst { it.title == title }
        if (i >= 0) onOpen(i, from)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Brand.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState()),
    ) {
        TaigaWordmark(Brand.White, Modifier.padding(top = 8.dp))

        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp)) {
            BasicText(greet, style = brandType(900, 40.sp))
            Row {
                BasicText(displayName, style = brandType(900, 40.sp, Brand.Orange))
                // Only the late-night line is a question.
                BasicText(if (greet == "Up late,") "?" else "!", style = brandType(900, 40.sp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp).launchTap("live_cta") { from ->
                    if (firstOnline == null) {
                        open("Pool 3D", from)
                    } else if (firstOnline.value.game.isNotBlank()) {
                        onJoinFriend(firstOnline.key, firstOnline.value)
                    } else {
                        onChallengeFriend(firstOnline.key, "Pool 3D")
                    }
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    when {
                        onlineLabel == null -> "Set up a match and call the boys."
                        firstOnline != null && firstOnline.value.room.isNotBlank() && firstOnline.value.game.isNotBlank() ->
                            "$onlineLabel is in ${if (firstOnline.value.room.startsWith("tour:")) "${firstOnline.value.game} Tourney" else firstOnline.value.game}. Join him."
                        greet == "Up late," -> "So is $onlineLabel. Take him on."
                        else -> "$onlineLabel is online as well. Take him on."
                    },
                    Modifier.weight(1f),
                    style = brandType(500, 14.sp),
                )
                ArrowGlyph(20.dp, Brand.White, forward = true)
            }

            // People: orange plus = you, a trailing dot = online now.
            Row(
                Modifier.fillMaxWidth().padding(top = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                ORDER.forEach { p ->
                    val me = p == who
                    val mark = (if (me) " +" else "") + (if (p in online) " •" else "")
                    BasicText(
                        p + mark,
                        Modifier.press("seat_$p") { onPick(p) }.padding(vertical = 8.dp),
                        style = brandType(900, 14.sp, if (me) Brand.Orange else Brand.White),
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                BasicText(
                    if (MemeAudio.muted) "SOUND OFF" else "SOUND ON",
                    Modifier.press("sounds", onSounds).padding(vertical = 8.dp),
                    style = brandType(700, 13.sp),
                )
                BasicText(
                    if (status == "ONLINE") "LIVE" else status,
                    Modifier.press("auth", onAuth).padding(vertical = 8.dp),
                    style = brandType(700, 13.sp, if (status == "ONLINE") Brand.White else Brand.Orange),
                )
            }
        }

        if (challenges.isNotEmpty()) {
            ChallengeBanner(
                challenges = challenges,
                onAccept = onAcceptChallenge,
                onDismiss = onDismissChallenge,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        ActiveRoomsBanner(
            online = online,
            onJoin = { game, room -> onJoinFriend("", Live.PresenceEntry(game, room)) },
            modifier = Modifier.fillMaxWidth(),
        )
        if (notice != null) {
            BasicText(
                notice,
                Modifier.fillMaxWidth().background(Brand.Orange).press("notice") { (onNotice ?: onAuth)() }.padding(horizontal = 16.dp, vertical = 10.dp),
                style = brandType(700, 12.sp, Brand.Black),
            )
        }

        Slab("BILLIARDS", Brand.Orange, Brand.Black, 280, { open("Pool 3D", it) }) {
            Column(Modifier.align(Alignment.BottomStart), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("8-ball" to "Cutthroat", "Snooker" to "9-ball", "Killer" to "Rotation").forEach { (a, b) ->
                    Row(Modifier.width(184.dp), verticalAlignment = Alignment.CenterVertically) {
                        BasicText(a, style = brandType(500, 14.sp, Brand.Black))
                        Box(Modifier.weight(1f).padding(horizontal = 6.dp).height(2.dp).background(Brand.Black))
                        BasicText(b, style = brandType(500, 14.sp, Brand.Black))
                    }
                }
            }
            Box(Modifier.align(Alignment.BottomEnd).size(112.dp), contentAlignment = Alignment.Center) {
                val spot = Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 14.dp).size(46.dp)
                Canvas(Modifier.fillMaxSize()) { drawCircle(Brand.Black) }
                Box(spot, contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) { drawCircle(Brand.Orange) }
                    BasicText("8", style = brandType(900, 24.sp, Brand.Black))
                }
            }
        }

        Slab("HAND-\nCRICKET", Brand.Charcoal, Brand.White, 280, { open("Hand Cricket", it) }) {
            Hand("victory", 76.dp, Brand.White, Modifier.align(Alignment.TopEnd))
            Modes("1v1", "2v2", "Tourney", ink = Brand.White, modifier = Modifier.align(Alignment.BottomStart))
        }

        Slab("CARROM", Brand.White, Brand.Black, 280, { open("Carrom 3D", it) }) {
            Modes("1v1", "2v2", ink = Brand.Black, modifier = Modifier.align(Alignment.BottomStart))
            Canvas(Modifier.align(Alignment.BottomEnd).size(112.dp)) {
                val r = size.width / 11f
                for (row in -2..2) {
                    val count = 5 - kotlin.math.abs(row)
                    for (i in 0 until count) {
                        val at = Offset(center.x + (i - (count - 1) / 2f) * r * 2.15f, center.y + row * r * 1.87f)
                        drawCircle(if (row == 0 && i == 2) Brand.Orange else Brand.Black, r, at)
                    }
                }
            }
        }

        Slab("BLACKJACK", Brand.Orange, Brand.Black, 260, { open("Blackjack", it) }) {
            Modes("1-4P", "Split", "Double", ink = Brand.Black, modifier = Modifier.align(Alignment.BottomStart))
            Box(Modifier.align(Alignment.BottomEnd).size(width = 112.dp, height = 104.dp)) {
                Canvas(Modifier.fillMaxSize()) {
                    val cw = size.width * 0.54f
                    val ch = size.height * 0.86f
                    val backLeft = Offset(size.width * 0.08f, size.height * 0.04f)
                    drawRect(Brand.Black, backLeft, androidx.compose.ui.geometry.Size(cw, ch))
                    val frontLeft = Offset(size.width * 0.38f, size.height * 0.14f)
                    drawRect(Brand.White, frontLeft, androidx.compose.ui.geometry.Size(cw, ch))
                    drawCircle(Brand.Orange, cw * 0.14f, Offset(frontLeft.x + cw * 0.24f, frontLeft.y + ch * 0.2f))
                }
                BasicText(
                    "21",
                    Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 10.dp),
                    style = brandType(900, 30.sp, Brand.Black),
                )
            }
        }

        Slab("HIGH-LOW", Brand.Charcoal, Brand.White, 260, { open("High-Low", it) }) {
            Column(Modifier.align(Alignment.BottomStart), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Daily Duel", "Classic", "Pass & Play").forEach { m ->
                    BasicText(m, style = brandType(500, 14.sp, Brand.White))
                }
            }
            Canvas(Modifier.align(Alignment.BottomEnd).size(width = 104.dp, height = 100.dp)) {
                val cw = size.width * 0.44f
                drawRect(
                    Brand.Orange,
                    Offset(0f, size.height * 0.44f),
                    androidx.compose.ui.geometry.Size(cw, size.height * 0.56f),
                )
                drawRect(
                    Brand.White,
                    Offset(size.width * 0.54f, 0f),
                    androidx.compose.ui.geometry.Size(cw, size.height),
                )
                drawCircle(Brand.Black, cw * 0.16f, Offset(size.width * 0.76f, size.height * 0.22f))
            }
        }

        // Everything else, in the order given by the game list.
        val featured = setOf("Pool 3D", "Hand Cricket", "Carrom 3D", "Blackjack", "High-Low")
        val grounds = listOf(Brand.Black to Brand.White, Brand.Orange to Brand.Black, Brand.Charcoal to Brand.White, Brand.White to Brand.Black)
        items.filter { it.title !in featured }.forEachIndexed { n, item ->
            val (ground, ink) = grounds[n % grounds.size]
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(ground)
                    .launchTap(item.title) { open(item.title, it) }
                    .padding(horizontal = 24.dp, vertical = 24.dp),
            ) {
                FitText(item.title.uppercase(), ink, Modifier.fillMaxWidth(), maxSize = 34.sp)
            }
        }
    }
}

@Composable
private fun Slab(
    title: String,
    ground: Color,
    ink: Color,
    height: Int,
    onTap: (Offset) -> Unit,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(height.dp)
            .background(ground)
            .launchTap(title, onTap)
            .padding(24.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            title.split("\n").forEach { FitText(it, ink, Modifier.fillMaxWidth(), maxSize = 56.sp) }
        }
        content()
    }
}

@Composable
private fun Modes(vararg names: String, ink: Color, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        names.forEach { BasicText(it, style = brandType(500, 14.sp, ink)) }
    }
}
