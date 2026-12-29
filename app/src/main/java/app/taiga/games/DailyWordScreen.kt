package app.taiga.games

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

private val DAILY_WORDS = listOf(
    "CHALK", "BREAK", "SLATE", "CATCH", "STUMP", "BOARD", "DICEY", "FRAME",
    "SCORE", "MATCH", "RIVAL", "SPEED", "PITCH", "SWING", "ROUND", "TITLE",
    "GROUP", "CLOCK", "TABLE", "POINT", "DRIVE", "SIGHT", "PLANE", "TRACK",
)

private enum class TileState { EMPTY, ABSENT, PRESENT, CORRECT }

private fun evalGuess(guess: String, answer: String): List<TileState> {
    val out = MutableList(5) { TileState.ABSENT }
    val pool = answer.toMutableList()
    for (i in 0 until 5) {
        if (guess[i] == answer[i]) {
            out[i] = TileState.CORRECT
            pool[i] = ' '
        }
    }
    for (i in 0 until 5) {
        if (out[i] == TileState.CORRECT) continue
        val idx = pool.indexOf(guess[i])
        if (idx >= 0) {
            out[i] = TileState.PRESENT
            pool[idx] = ' '
        }
    }
    return out
}

@Composable
fun DailyWordScreen(who: String, onlineReady: Boolean, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    val dayKey = remember { LocalDate.now().toString() }
    val answer = remember(dayKey) {
        val idx = ((dayKey.hashCode() and Int.MAX_VALUE) % DAILY_WORDS.size)
        DAILY_WORDS[idx]
    }
    var guesses by remember { mutableStateOf<List<String>>(emptyList()) }
    var current by remember { mutableStateOf("") }
    var friendProgress by remember { mutableStateOf<Map<String, Live.WordProgress>>(emptyMap()) }
    val won = guesses.any { it == answer }
    val lost = !won && guesses.size >= 6

    // Live guess counts only — never sends or receives letters.
    DisposableEffect(dayKey, onlineReady) {
        val stop = if (onlineReady) {
            Live.listenDailyWordCounts(dayKey) { friendProgress = it }
        } else ({})
        onDispose { stop() }
    }
    LaunchedEffect(guesses.size, won, lost, onlineReady, dayKey) {
        if (onlineReady && guesses.isNotEmpty()) {
            Live.publishDailyWordCount(dayKey, guesses.size, won || lost, won)
        }
    }

    fun submit() {
        if (current.length != 5 || won || lost) return
        val next = guesses + current
        guesses = next
        current = ""
        val solved = next.last() == answer
        if (solved) MemeAudio.playTrigger("win")
        else if (next.size >= 6) MemeAudio.playTrigger("word_fail")
        if (onlineReady) {
            Live.publishDailyWordCount(dayKey, next.size, solved || next.size >= 6, solved)
        }
        if (solved && onlineReady && GamesCloud.available(ctx)) {
            GamesCloud.updateDocument(
                GamesCloud.COL_DAILY_WORD,
                dayKey,
                mapOf("scores.$who" to next.size),
            )
        }
    }

    Box(Modifier.fillMaxSize().background(Black).pointerInput(Unit) { detectTapGestures { } }) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    BasicText("DAILY WORD", style = sans(800, 12.sp, Orange, tracking = 1.2.sp))
                    BasicText(dayKey, style = geo(600, 10.sp, Mute))
                }
                Pill("BACK", Paper, Black, onTap = onBack)
            }
            val others = friendProgress.entries.filter { it.key != who }.sortedBy { it.key }
            if (others.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    others.forEach { (name, wp) ->
                        val label = when {
                            wp.won -> "$name ✓${wp.count}"
                            wp.done -> "$name ×6"
                            else -> "$name ${wp.count}/6"
                        }
                        val accent = when {
                            wp.won -> Mint
                            wp.done -> Orange
                            else -> Mute
                        }
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(Panel)
                                .border(1.dp, accent.copy(alpha = 0.45f), CircleShape)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            BasicText(label, style = geo(700, 9.sp, accent, tracking = 0.5.sp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            // 6x5 grid
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth(0.86f)) {
                for (r in 0 until 6) {
                    val word = when {
                        r < guesses.size -> guesses[r]
                        r == guesses.size -> current
                        else -> ""
                    }
                    val states = if (r < guesses.size) evalGuess(word, answer) else List(5) { TileState.EMPTY }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        for (c in 0 until 5) {
                            val ch = word.getOrNull(c)?.toString() ?: ""
                            val bg = when (states[c]) {
                                TileState.CORRECT -> Mint
                                TileState.PRESENT -> Peach
                                TileState.ABSENT -> Color(0xFF282826)
                                TileState.EMPTY -> Panel
                            }
                            val fg = when (states[c]) {
                                TileState.CORRECT, TileState.PRESENT -> Black
                                else -> Paper
                            }
                            Box(
                                Modifier.weight(1f).aspectRatio(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(bg)
                                    .border(
                                        1.dp,
                                        if (ch.isNotEmpty() && states[c] == TileState.EMPTY) Paper.copy(alpha = 0.55f)
                                        else Paper.copy(alpha = 0.12f),
                                        RoundedCornerShape(10.dp),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText(ch, style = sans(900, 24.sp, fg))
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            if (won || lost) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Panel)
                        .border(1.dp, if (won) Mint else Orange, RoundedCornerShape(16.dp))
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    BasicText(
                        if (won) "Solved in ${guesses.size}." else "Answer: $answer",
                        style = sans(800, 15.sp, if (won) Mint else Orange),
                    )
                }
            }
            Spacer(Modifier.weight(1f))

            // On-screen keyboard
            val rows = listOf("QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM")
            rows.forEachIndexed { rIdx, row ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                ) {
                    if (rIdx == 2) {
                        Box(
                            Modifier.weight(1.4f).height(46.dp).clip(RoundedCornerShape(10.dp)).background(Orange)
                                .pointerInput(Unit) { detectTapGestures { submit() } },
                            contentAlignment = Alignment.Center,
                        ) { BasicText("GO", style = sans(800, 11.sp, Black)) }
                    }
                    row.forEach { ch ->
                        Box(
                            Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(10.dp)).background(Panel)
                                .border(1.dp, Paper.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                                .pointerInput(ch) {
                                    detectTapGestures {
                                        if (!won && !lost && current.length < 5) current += ch
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) { BasicText(ch.toString(), style = sans(800, 13.sp, Paper)) }
                    }
                    if (rIdx == 2) {
                        Box(
                            Modifier.weight(1.4f).height(46.dp).clip(RoundedCornerShape(10.dp)).background(Paper.copy(alpha = 0.2f))
                                .pointerInput(Unit) { detectTapGestures { if (current.isNotEmpty()) current = current.dropLast(1) } },
                            contentAlignment = Alignment.Center,
                        ) { BasicText("DEL", style = sans(800, 11.sp, Paper)) }
                    }
                }
            }
        }
    }
}
