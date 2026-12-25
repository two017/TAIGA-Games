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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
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
    val won = guesses.any { it == answer }
    val lost = !won && guesses.size >= 6

    fun submit() {
        if (current.length != 5 || won || lost) return
        val next = guesses + current
        guesses = next
        current = ""
        if (next.last() == answer && onlineReady && GamesCloud.available(ctx)) {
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
                    BasicText("DAILY WORD", style = sans(800, 13.sp, Orange, tracking = 1.sp))
                    BasicText(dayKey, style = geo(600, 10.sp, Paper.copy(alpha = 0.55f)))
                }
                Pill("BACK", Paper, Black, onTap = onBack)
            }
            Spacer(Modifier.height(18.dp))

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
                                TileState.CORRECT -> Color(0xFF2E9E6B)
                                TileState.PRESENT -> Color(0xFFD4A017)
                                TileState.ABSENT -> Color(0xFF2C2C2A)
                                TileState.EMPTY -> Color.Transparent
                            }
                            Box(
                                Modifier.weight(1f).aspectRatio(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(bg)
                                    .border(1.dp, if (ch.isNotEmpty() && states[c] == TileState.EMPTY) Paper.copy(alpha = 0.6f) else Paper.copy(alpha = 0.2f), RoundedCornerShape(6.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText(ch, style = sans(900, 24.sp, Paper))
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            if (won || lost) {
                BasicText(
                    if (won) "Solved in ${guesses.size}." else "Answer: $answer",
                    style = sans(800, 16.sp, Orange),
                )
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
                            Modifier.weight(1.4f).height(46.dp).clip(RoundedCornerShape(6.dp)).background(Orange)
                                .pointerInput(Unit) { detectTapGestures { submit() } },
                            contentAlignment = Alignment.Center,
                        ) { BasicText("GO", style = sans(800, 11.sp, Black)) }
                    }
                    row.forEach { ch ->
                        Box(
                            Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(6.dp)).background(Paper.copy(alpha = 0.14f))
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
                            Modifier.weight(1.4f).height(46.dp).clip(RoundedCornerShape(6.dp)).background(Paper.copy(alpha = 0.25f))
                                .pointerInput(Unit) { detectTapGestures { if (current.isNotEmpty()) current = current.dropLast(1) } },
                            contentAlignment = Alignment.Center,
                        ) { BasicText("DEL", style = sans(800, 11.sp, Paper)) }
                    }
                }
            }
        }
    }
}
