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
                    .background(Panel.copy(alpha = 0.94f))
                    .border(1.dp, Mint.copy(alpha = 0.7f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BasicText("${ev.from} 🔊 ${MemeAudio.labelFor(ev.soundId)}", style = geo(700, 9.sp, Mint), maxLines = 1)
            }
        }
        feed.takeLast(3).forEach { r ->
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(Panel.copy(alpha = 0.92f))
                    .border(1.dp, inkOf(r.from).copy(alpha = 0.65f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BasicText(r.from, style = geo(700, 9.sp, inkOf(r.from)))
                if (r.kind == "hand" && r.value in Hands.REACTIONS) {
                    HandSticker(r.value, 18.dp, ink = Paper, accent = Orange)
                } else {
                    BasicText(r.value, style = sans(700, 14.sp, Paper))
                }
            }
        }
        AnimatedVisibility(visible = open, enter = fadeIn(), exit = fadeOut()) {
            Column(
                Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(Panel.copy(alpha = 0.94f))
                    .border(1.dp, Mint.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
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
                                    .clip(CircleShape)
                                    .press("em_$em") { Live.sendReaction(roomKey, "emoji", em); open = false }
                                    .padding(horizontal = 7.dp, vertical = 4.dp),
                            ) {
                                BasicText(em, style = sans(700, 16.sp, Paper))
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
                                .clip(CircleShape)
                                .press("hd_$h") { Live.sendReaction(roomKey, "hand", h); open = false }
                                .padding(horizontal = 5.dp, vertical = 3.dp),
                        ) {
                            HandSticker(h, 20.dp, ink = Paper, accent = Orange)
                        }
                    }
                }
                if (MemeAudio.sounds.isNotEmpty()) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MemeAudio.sounds.take(6).forEach { s ->
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(Black.copy(alpha = 0.7f))
                                    .border(1.dp, Mint.copy(alpha = 0.55f), CircleShape)
                                    .press("sb_${s.id}") { Live.sendSound(roomKey, s.id); open = false }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                BasicText("🔊 ${s.label.take(12).uppercase()}", style = geo(700, 8.sp, Mint, tracking = 0.4.sp), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
        Box(
            Modifier
                .clip(CircleShape)
                .background(if (open) Mint else Panel.copy(alpha = 0.88f))
                .border(1.dp, if (open) Mint else Paper.copy(alpha = 0.2f), CircleShape)
                .press("react_toggle") { open = !open }
                .padding(horizontal = 12.dp, vertical = 7.dp),
        ) {
            BasicText(
                if (open) "CLOSE" else "REACT",
                style = geo(700, 9.sp, if (open) Black else Paper, tracking = 0.9.sp),
            )
        }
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
                    .clip(RoundedCornerShape(18.dp))
                    .background(Mint)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    BasicText("CHALLENGE", style = geo(700, 9.sp, Black.copy(alpha = 0.72f), tracking = 1.sp))
                    BasicText(
                        "${c.from} wants ${c.game}",
                        style = sans(800, 14.sp, Black),
                        maxLines = 1,
                    )
                }
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(Black)
                        .press("acc_${c.id}") { onAccept(c) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) { BasicText("JOIN", style = sans(800, 10.sp, Paper, tracking = 0.8.sp)) }
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(Black.copy(alpha = 0.14f))
                        .press("dec_${c.id}") { onDismiss(c) }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                ) { BasicText("NO", style = sans(800, 10.sp, Black, tracking = 0.8.sp)) }
            }
        }
    }
}

/** Small mint dot + label used for live status across all screens. */
@Composable
fun LiveBadge(text: String, accent: Color = Mint, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(CircleShape)
            .background(Panel)
            .border(1.dp, accent.copy(alpha = 0.45f), CircleShape)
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
        BasicText(text, style = geo(700, 9.sp, accent, tracking = 0.8.sp), maxLines = 1)
    }
}
