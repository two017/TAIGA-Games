package app.taiga.games

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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

private val WordSecondaryPill = Color(0xFF2E2E2E)
private val WordMutedInk = Color(0xFF767676)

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
    val ctx = LocalContext.current
    val dayKey = remember { LocalDate.now().toString() }
    val answer = remember(dayKey) {
        val idx = ((dayKey.hashCode() and Int.MAX_VALUE) % DAILY_WORDS.size)
        DAILY_WORDS[idx]
    }
    var guesses by remember { mutableStateOf<List<String>>(emptyList()) }
    var current by remember { mutableStateOf("") }
    var friendProgress by remember { mutableStateOf<Map<String, Live.WordProgress>>(emptyMap()) }
    var menuOpen by remember { mutableStateOf(false) }
    val won = guesses.any { it == answer }
    val lost = !won && guesses.size >= 6

    BackHandler {
        if (menuOpen) menuOpen = false else onBack()
    }

    // Track best known state per key for clean visual feedback.
    val keyStates = remember(guesses, answer) {
        val best = mutableMapOf<Char, TileState>()
        guesses.forEach { g ->
            evalGuess(g, answer).forEachIndexed { i, st ->
                val ch = g[i]
                val prev = best[ch]
                if (prev == null || st.ordinal > prev.ordinal) best[ch] = st
            }
        }
        best
    }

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

    Box(Modifier.fillMaxSize().background(Brand.Black).pointerInput(Unit) { detectTapGestures { } }) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // In play: no game title, no navigation arrows. Back lives in the menu pill.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    BasicText(
                        "${guesses.size}/6",
                        style = brandType(900, 22.sp, if (won) Brand.Orange else Brand.White),
                    )
                    BasicText(dayKey, style = brandType(700, 13.sp, WordMutedInk))
                }
                BrandPill(
                    label = if (menuOpen) "CLOSE" else "MENU",
                    fill = if (menuOpen) Brand.Orange else WordSecondaryPill,
                    ink = if (menuOpen) Brand.Black else Brand.White,
                ) { menuOpen = !menuOpen }
            }
            if (menuOpen) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth().background(Brand.Charcoal).padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BrandPill("RESUME", fill = Brand.Orange, ink = Brand.Black) { menuOpen = false }
                    BrandPill("BACK", fill = Brand.Black, ink = Brand.White) { onBack() }
                }
            }

            val others = friendProgress.entries.filter { it.key != who }.sortedBy { it.key }
            if (others.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    others.forEach { (name, wp) ->
                        val label = when {
                            wp.won -> "$name ${wp.count}/6"
                            wp.done -> "$name OUT"
                            else -> "$name ${wp.count}/6"
                        }
                        val accent = when {
                            wp.won -> Brand.Orange
                            wp.done -> WordMutedInk
                            else -> Brand.White
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BasicText(label, style = brandType(700, 13.sp, accent))
                            if (!wp.done) {
                                Spacer(Modifier.width(5.dp))
                                Box(Modifier.size(6.dp).clip(CircleShape).background(Brand.Orange))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))

            // 6x5 flat board (strictly Orange / White / Charcoal / Black)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth(0.88f)) {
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
                            val st = states[c]
                            val bg = when (st) {
                                TileState.CORRECT -> Brand.Orange
                                TileState.PRESENT -> Brand.White
                                TileState.ABSENT -> Brand.Charcoal
                                TileState.EMPTY -> Brand.Black
                            }
                            val fg = when (st) {
                                TileState.CORRECT, TileState.PRESENT -> Brand.Black
                                TileState.ABSENT -> WordMutedInk
                                TileState.EMPTY -> Brand.White
                            }
                            Box(
                                Modifier.weight(1f).aspectRatio(1f).background(bg),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText(ch, style = brandType(900, 26.sp, fg))
                                if (st == TileState.EMPTY) {
                                    Box(
                                        Modifier.align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .height(if (ch.isNotEmpty()) 3.dp else 2.dp)
                                            .background(if (ch.isNotEmpty()) Brand.White else WordSecondaryPill),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            if (won || lost) {
                BasicText(
                    if (won) "Solved in ${guesses.size}." else "Answer: $answer",
                    style = brandType(900, 26.sp, if (won) Brand.Orange else Brand.White),
                )
            } else {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LegendDot(Brand.Orange, "EXACT")
                    LegendDot(Brand.White, "IN WORD")
                    LegendDot(Brand.Charcoal, "MISS")
                }
            }
            Spacer(Modifier.weight(1f))

            // On-screen keyboard: fully rounded pills only
            val rows = listOf("QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM")
            rows.forEachIndexed { rIdx, row ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                ) {
                    if (rIdx == 2) {
                        Box(
                            Modifier.weight(1.45f).height(46.dp).clip(CircleShape).background(Brand.Orange)
                                .pointerInput(Unit) { detectTapGestures { submit() } },
                            contentAlignment = Alignment.Center,
                        ) { BasicText("GO", style = brandType(900, 13.sp, Brand.Black), maxLines = 1, softWrap = false) }
                    }
                    row.forEach { ch ->
                        val ks = keyStates[ch]
                        val kBg = when (ks) {
                            TileState.CORRECT -> Brand.Orange
                            TileState.PRESENT -> Brand.White
                            TileState.ABSENT -> Brand.Charcoal
                            else -> WordSecondaryPill
                        }
                        val kFg = when (ks) {
                            TileState.CORRECT, TileState.PRESENT -> Brand.Black
                            TileState.ABSENT -> WordMutedInk
                            else -> Brand.White
                        }
                        Box(
                            Modifier.weight(1f).height(46.dp).clip(CircleShape).background(kBg)
                                .pointerInput(ch) {
                                    detectTapGestures {
                                        if (!won && !lost && current.length < 5) current += ch
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) { BasicText(ch.toString(), style = brandType(900, 13.sp, kFg), maxLines = 1, softWrap = false) }
                    }
                    if (rIdx == 2) {
                        Box(
                            Modifier.weight(1.45f).height(46.dp).clip(CircleShape).background(Brand.White)
                                .pointerInput(Unit) { detectTapGestures { if (current.isNotEmpty()) current = current.dropLast(1) } },
                            contentAlignment = Alignment.Center,
                        ) { BasicText("DEL", style = brandType(900, 13.sp, Brand.Black), maxLines = 1, softWrap = false) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        BasicText(label, style = brandType(700, 13.sp, WordMutedInk))
    }
}
