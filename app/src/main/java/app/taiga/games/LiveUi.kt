package app.taiga.games

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Navigation target passed from Home presence or an accepted in-app challenge. */
object LiveNav {
    var poolRoomId by mutableStateOf<String?>(null)
    var dotsRoomId by mutableStateOf<String?>(null)
    var ludoRoomId by mutableStateOf<String?>(null)
    var marbleRoomId by mutableStateOf<String?>(null)
    var carromRoomId by mutableStateOf<String?>(null)
    var chainRoomId by mutableStateOf<String?>(null)
    var connect4RoomId by mutableStateOf<String?>(null)
    var liarsDiceRoomId by mutableStateOf<String?>(null)
    var utttRoomId by mutableStateOf<String?>(null)
    var battleshipRoomId by mutableStateOf<String?>(null)
    var mancalaRoomId by mutableStateOf<String?>(null)
    var blackjackRoomId by mutableStateOf<String?>(null)
    var handTourId by mutableStateOf<String?>(null)
    var quoridorRoomId by mutableStateOf<String?>(null)
}

private val QUICK_EMOJIS = listOf("👏", "🔥", "😅", "💀", "🎯", "🥀", "😂", "🖕")
private val QUICK_HANDS = listOf("win", "you_rock", "applause", "ok", "fight")

/** Compact live reaction bar + auto-fading floating pop overlay bound to RTDB `reactions/$roomKey`. */
@Composable
fun LiveReactionsHost(roomKey: String, modifier: Modifier = Modifier) {
    if (roomKey.isBlank()) return
    val feed = remember(roomKey) { mutableStateListOf<Live.Reaction>() }
    val soundToast = remember(roomKey) { mutableStateListOf<Live.SoundEvent>() }
    val since = remember(roomKey) { System.currentTimeMillis() }

    DisposableEffect(roomKey) {
        val stop = Live.listenReactions(roomKey, since) { r ->
            if (feed.none { it.id == r.id }) {
                feed.add(r)
                if (feed.size > 4) feed.removeAt(0)
                if (r.kind == "emoji" && r.value in setOf("💀", "🥀", "🖕", "😂")) {
                    MemeAudio.playTrigger("boom")
                }
            }
        }
        val stopSounds = Live.listenSounds(roomKey, since) { ev ->
            if (soundToast.none { it.id == ev.id }) {
                soundToast.add(ev)
                if (soundToast.size > 2) soundToast.removeAt(0)
                MemeAudio.playById(ev.soundId)
            }
        }
        onDispose {
            stop()
            stopSounds()
        }
    }

    LaunchedEffect(feed.size, roomKey) {
        val last = feed.lastOrNull() ?: return@LaunchedEffect
        delay(2800)
        feed.removeAll { it.id == last.id }
    }

    LaunchedEffect(soundToast.size, roomKey) {
        val last = soundToast.lastOrNull() ?: return@LaunchedEffect
        delay(2600)
        soundToast.removeAll { it.id == last.id }
    }

    var open by remember(roomKey) { mutableStateOf(false) }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.End) {
        soundToast.takeLast(1).forEach { ev ->
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(Brand.Black)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BasicText("${ev.from}  ${MemeAudio.labelFor(ev.soundId).uppercase()}", style = brandType(900, 11.sp, Brand.Orange), maxLines = 1)
            }
        }
        feed.takeLast(3).forEach { r ->
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(Brand.Charcoal)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BasicText(r.from, style = brandType(900, 10.sp, Brand.Orange))
                if (r.kind == "hand" && r.value in Hands.REACTIONS) {
                    HandSticker(r.value, 18.dp, ink = Brand.White, accent = Brand.Orange)
                } else {
                    BasicText(r.value, style = brandType(700, 14.sp, Brand.White))
                }
            }
        }
        AnimatedVisibility(visible = open, enter = fadeIn(), exit = fadeOut()) {
            Column(
                Modifier
                    .background(Brand.Charcoal)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.End,
            ) {
                QUICK_EMOJIS.chunked(4).forEach { rowEmojis ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        rowEmojis.forEach { em ->
                            Box(
                                Modifier
                                    .press("em_$em") { Live.sendReaction(roomKey, "emoji", em); open = false }
                                    .padding(horizontal = 7.dp, vertical = 4.dp),
                            ) {
                                BasicText(em, style = brandType(700, 16.sp, Brand.White))
                            }
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QUICK_HANDS.forEach { h ->
                        Box(
                            Modifier
                                .press("hd_$h") { Live.sendReaction(roomKey, "hand", h); open = false }
                                .padding(horizontal = 5.dp, vertical = 3.dp),
                        ) {
                            HandSticker(h, 20.dp, ink = Brand.White, accent = Brand.Orange)
                        }
                    }
                }
                if (MemeAudio.sounds.isNotEmpty()) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MemeAudio.sounds.take(6).forEach { s ->
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(Brand.Black)
                                    .press("sb_${s.id}") { Live.sendSound(roomKey, s.id); open = false }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                BasicText(s.label.take(12).uppercase(), style = brandType(900, 9.sp, Brand.Orange), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
        BrandPill(
            label = if (open) "CLOSE" else "REACT",
            fill = if (open) Brand.Orange else Brand.Charcoal,
            ink = if (open) Brand.Black else Brand.White,
        ) { open = !open }
    }
}

/** Incoming challenge banner shown at the top of Home and inside games. */
@Composable
fun ChallengeBanner(
    challenges: List<Live.Challenge>,
    onAccept: (Live.Challenge) -> Unit,
    onDismiss: (Live.Challenge) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = challenges.firstOrNull()
    AnimatedVisibility(visible = c != null, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        if (c != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Brand.Orange)
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    BasicText("CHALLENGE", style = brandType(900, 10.sp, Brand.Black))
                    BasicText(
                        "${c.from} wants ${c.game}",
                        style = brandType(900, 15.sp, Brand.Black),
                        maxLines = 1,
                    )
                }
                BrandPill("JOIN", fill = Brand.Black, ink = Brand.White) { onAccept(c) }
                BrandPill("NO", fill = Brand.Charcoal, ink = Brand.White) { onDismiss(c) }
            }
        }
    }
}

/** Shows flat Home banners for every active room other players are currently sitting in, with a direct JOIN button. */
@Composable
fun ActiveRoomsBanner(
    online: Map<String, Live.PresenceEntry>,
    onJoin: (game: String, room: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val rooms = remember(online) {
        online.entries
            .filter { it.value.game.isNotBlank() && it.value.room.isNotBlank() }
            .groupBy { it.value.game to it.value.room }
            .map { (key, members) -> Triple(key.first, key.second, members.map { it.key }.sorted()) }
    }
    if (rooms.isEmpty()) return
    Column(modifier.fillMaxWidth()) {
        rooms.forEach { (game, room, players) ->
            val label = if (room.startsWith("tour:")) "$game Tourney" else game
            val whoText = when (players.size) {
                1 -> "${players[0]} is in"
                2 -> "${players[0]} & ${players[1]} are in"
                else -> "${players[0]} +${players.size - 1} are in"
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Brand.Charcoal)
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    BasicText("LIVE ROOM", style = brandType(900, 10.sp, Brand.Orange))
                    BasicText(
                        "$whoText $label",
                        style = brandType(900, 15.sp, Brand.White),
                        maxLines = 1,
                    )
                }
                BrandPill("JOIN", fill = Brand.Orange, ink = Brand.Black) { onJoin(game, room) }
            }
        }
    }
}

/** Compact live status pill using flat Brand colors only. */
@Composable
fun LiveBadge(text: String, accent: Color = Brand.Orange, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(CircleShape)
            .background(Brand.Charcoal)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .clip(CircleShape)
                .background(accent)
                .padding(3.dp),
        )
        BasicText(text, style = brandType(900, 10.sp, accent), maxLines = 1)
    }
}
