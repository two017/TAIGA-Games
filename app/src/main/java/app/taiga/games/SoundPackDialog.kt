package app.taiga.games

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
fun SoundPackDialog(
    who: String,
    onlineReady: Boolean,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    var label by remember { mutableStateOf("") }
    var trigger by remember { mutableStateOf("boom") }
    var busy by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            pickedUri = uri
            if (label.isBlank()) label = MemeAudio.displayNameForUri(ctx, uri)
            statusMsg = null
            isError = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Black)
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    BasicText("SOUND PACK", style = sans(900, 12.sp, Orange, tracking = 1.4.sp))
                    BasicText("Shared meme clips via Firestore", style = sans(500, 12.sp, Mute))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill(if (MemeAudio.muted) "MUTED" else "AUDIO ON", if (MemeAudio.muted) Panel else Mint, if (MemeAudio.muted) Paper else Black) {
                        MemeAudio.setMuted(!MemeAudio.muted)
                    }
                    Pill("CLOSE", Paper, Black, onTap = onDismiss)
                }
            }

            if (!onlineReady) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Orange.copy(alpha = 0.14f))
                        .border(1.dp, Orange.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                        .padding(14.dp),
                ) {
                    BasicText("Sign in with your TAIGA invite code to sync and upload shared meme clips.", style = sans(600, 12.sp, Orange))
                }
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Panel)
                        .border(1.dp, Paper.copy(alpha = 0.10f), RoundedCornerShape(20.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BasicText("UPLOAD CLIP (MP3 / OGG / M4A, MAX 320 KB)", style = geo(700, 9.sp, Mint, tracking = 1.sp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Pill(if (pickedUri == null) "PICK AUDIO" else "CHANGE FILE", Paper, Black) {
                            picker.launch("audio/*")
                        }
                        if (pickedUri != null) {
                            BasicText("Selected", style = geo(700, 10.sp, Mint))
                        }
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Black)
                            .border(1.dp, Paper.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        if (label.isEmpty()) BasicText("Name (e.g. Vine Boom, FAHH)", style = sans(500, 13.sp, Mute))
                        BasicTextField(
                            value = label,
                            onValueChange = { if (it.length <= 40) label = it },
                            singleLine = true,
                            textStyle = sans(700, 14.sp, Paper),
                            cursorBrush = SolidColor(Orange),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    BasicText("TRIGGER SLOT", style = geo(700, 9.sp, Mute, tracking = 1.sp))
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MEME_TRIGGERS.forEach { (key, title) ->
                            val on = trigger == key
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(if (on) Orange else Black)
                                    .border(1.dp, if (on) Orange else Paper.copy(alpha = 0.16f), CircleShape)
                                    .press("tr_$key") { trigger = key }
                                    .padding(horizontal = 11.dp, vertical = 6.dp),
                            ) {
                                BasicText(title, style = geo(700, 9.sp, if (on) Black else Paper, tracking = 0.5.sp))
                            }
                        }
                    }
                    if (statusMsg != null) {
                        BasicText(statusMsg!!, style = sans(600, 11.sp, if (isError) Orange else Mint))
                    }
                    Pill(if (busy) "UPLOADING…" else "UPLOAD TO TAIGA", if (pickedUri != null && !busy) Mint else Panel, if (pickedUri != null && !busy) Black else Mute) {
                        val u = pickedUri
                        if (u == null || busy) return@Pill
                        busy = true
                        statusMsg = null
                        MemeAudio.upload(ctx, u, label, trigger, who) { err ->
                            busy = false
                            if (err != null) {
                                isError = true
                                statusMsg = err
                            } else {
                                isError = false
                                statusMsg = "Uploaded. Everyone gets it automatically."
                                pickedUri = null
                                label = ""
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            BasicText("LIBRARY (${MemeAudio.sounds.size})", style = geo(700, 10.sp, Mute, tracking = 1.sp))
            if (MemeAudio.sounds.isEmpty()) {
                BasicText("No clips yet. Pick a short Vine boom or FAHH clip above.", style = sans(500, 13.sp, Mute))
            } else {
                MemeAudio.sounds.forEach { s ->
                    val trigTitle = MEME_TRIGGERS.firstOrNull { it.first == s.trigger }?.second ?: s.trigger.uppercase()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Panel)
                            .border(1.dp, Paper.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                            .press("snd_${s.id}") { MemeAudio.playById(s.id, cooldownMs = 0L) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            BasicText(s.label, style = sans(800, 14.sp, Paper))
                            BasicText("$trigTitle · ${s.by} · ${(s.sizeBytes / 1024).coerceAtLeast(1)} KB", style = geo(600, 9.sp, Mint, tracking = 0.4.sp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            BasicText("PLAY", style = geo(700, 9.sp, Paper, tracking = 0.6.sp))
                            if (s.by == who) {
                                BasicText(
                                    "DEL",
                                    Modifier
                                        .clip(CircleShape)
                                        .background(Orange.copy(alpha = 0.16f))
                                        .press("delsnd_${s.id}") { MemeAudio.delete(s.id) }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    style = geo(700, 8.sp, Orange, tracking = 0.5.sp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
