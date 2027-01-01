package app.taiga.games

import androidx.activity.compose.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.key
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.random.Random

/** Whether the live hand cricket screen is open. */
object HandLive {
    var open by mutableStateOf(false)

    /** A room to open straight away (from the invite strip), instead of the first screen. */
    var target: String? = null
}

private enum class Phase { PLAY, REVEAL, BREAK, RESULT }

internal class HandBall(val inn: Int, val no: Int, val batter: String, val bowler: String, val bat: Int, val bowl: Int)

internal class Innings(val team: Int, val runs: Int, val wkts: Int, val balls: Int)

/** One match, played face to face: the batter's half of the phone at the bottom, the bowler's upside down at the top. */
private class Game(
    val teams: List<List<String>>,
    val limit: Int,
    val firstBat: Int,
    val maxWkts: Int = teams[0].size,
) {
    var phase by mutableStateOf(Phase.PLAY)
    var inn by mutableIntStateOf(1)
    var batTeam by mutableIntStateOf(firstBat)
    var runs by mutableIntStateOf(0)
    var wkts by mutableIntStateOf(0)
    var balls by mutableIntStateOf(0)
    var batPick by mutableStateOf<Int?>(null)
    var bowlPick by mutableStateOf<Int?>(null)
    var batGlyph by mutableStateOf("")
    var bowlGlyph by mutableStateOf("")
    var lastOut by mutableStateOf(false)
    var first: Innings? = null
    var second: Innings? = null
    val log = ArrayList<HandBall>()

    val bowlTeam get() = 1 - batTeam
    val batter get() = teams[batTeam][minOf(wkts, teams[batTeam].size - 1)]
    val bowler get() = teams[bowlTeam][balls % teams[bowlTeam].size]
    val target get() = (first?.runs ?: 0) + 1
    fun label(t: Int) = teams[t].joinToString(" + ")

    private fun over() = wkts >= maxWkts || (limit > 0 && balls >= limit) || (inn == 2 && runs >= target)

    fun throwBat(n: Int) { if (phase == Phase.PLAY && batPick == null) { batPick = n; maybeReveal() } }
    fun throwBowl(n: Int) { if (phase == Phase.PLAY && bowlPick == null) { bowlPick = n; maybeReveal() } }

    private fun maybeReveal() {
        val a = batPick ?: return
        val b = bowlPick ?: return
        lastOut = a == b
        batGlyph = Hands.BY_NUMBER.getValue(a).random()
        bowlGlyph = Hands.BY_NUMBER.getValue(b).random()
        log.add(HandBall(inn, balls + 1, batter, bowler, a, b))
        if (lastOut) wkts++ else runs += a
        balls++
        phase = Phase.REVEAL
    }

    /** After the reveal: the next ball, the innings break, or the result. */
    fun next() {
        batPick = null; bowlPick = null
        if (!over()) { phase = Phase.PLAY; return }
        if (inn == 1) { first = Innings(batTeam, runs, wkts, balls); phase = Phase.BREAK }
        else { second = Innings(batTeam, runs, wkts, balls); phase = Phase.RESULT }
    }

    fun startChase() {
        inn = 2; batTeam = 1 - batTeam; runs = 0; wkts = 0; balls = 0; phase = Phase.PLAY
    }

    /** The winning team, or null for a tie. */
    fun winner(): Int? {
        val a = first ?: return null
        val b = second ?: return null
        return when { b.runs > a.runs -> b.team; b.runs < a.runs -> a.team; else -> null }
    }

    fun margin(): String {
        val a = first ?: return ""
        val b = second ?: return ""
        return when {
            b.runs > a.runs -> (maxWkts - b.wkts).let { w -> "by $w wicket" + if (w == 1) "" else "s" }
            b.runs < a.runs -> (a.runs - b.runs).let { r -> "by $r run" + if (r == 1) "" else "s" }
            else -> "Tie"
        }
    }

    fun summary(i: Innings?) = if (i == null) "" else "${label(i.team)} ${i.runs}/${i.wkts} (${i.balls} balls)"

    fun asMatch(by: String): LoggedMatch = makeMatch(System.currentTimeMillis(), teams, log, first!!, second!!, by)
}

private fun winnerOf(a: Innings, b: Innings): Int? =
    when { b.runs > a.runs -> b.team; b.runs < a.runs -> a.team; else -> null }

private fun marginOf(teams: List<List<String>>, a: Innings, b: Innings): String = when {
    b.runs > a.runs -> (teams[b.team].size - b.wkts).let { w -> "by $w wicket" + if (w == 1) "" else "s" }
    b.runs < a.runs -> (a.runs - b.runs).let { r -> "by $r run" + if (r == 1) "" else "s" }
    else -> "Tie"
}

private fun label(teams: List<List<String>>, t: Int) = teams[t].joinToString(" + ")

private fun inningsLine(teams: List<List<String>>, i: Innings) = "${label(teams, i.team)} ${i.runs}/${i.wkts} (${i.balls} balls)"

/** One finished match as it is logged, whether it was played on one phone or on four. */
private fun makeMatch(id: Long, teams: List<List<String>>, log: List<HandBall>, a: Innings, b: Innings, by: String): LoggedMatch {
    val perRuns = teams.flatten().associateWith { n -> log.filter { it.batter == n && it.bat != it.bowl }.sumOf { it.bat } }
    val w = winnerOf(a, b)
    return LoggedMatch(
        id = id,
        game = "handc",
        title = if (teams[0].size == 1) "Hand cricket, ${teams[0][0]} v ${teams[1][0]}" else "Hand cricket, 2 v 2",
        scores = perRuns,
        winner = w?.let { teams[it].joinToString(" & ") } ?: "",
        margin = marginOf(teams, a, b),
        notes = "${inningsLine(teams, a)} v ${inningsLine(teams, b)}",
        events = log.map { x ->
            MatchEvent("${id}_${x.inn}_${x.no}", "ball", x.batter, x.bowler, "${x.bat},${x.bowl}", id + x.no, x.inn * 100 + x.no)
        },
        source = "live",
        by = by,
    )
}

internal enum class HandBotLevel(val label: String) {
    CHILL("CHILL"),
    SHARP("SHARP"),
    FIEND("FIEND");

    companion object {
        fun parse(raw: String?): HandBotLevel = entries.firstOrNull { it.name == raw || it.label == raw } ?: SHARP
    }
}

internal data class BotMatchResult(
    val firstBat: Int,
    val fRuns: Int,
    val fWkts: Int,
    val fBalls: Int,
    val sRuns: Int,
    val sWkts: Int,
    val sBalls: Int,
    val ra: Int,
    val rb: Int,
    val winner: String,
    val log: List<HandBall>,
)

/**
 * Pure heuristic bot for Hand Cricket.
 * - CHILL: mostly random, light anti-repeat.
 * - SHARP: avoids repeating own last throw, reads opponent frequency, reacts to chase pressure.
 * - FIEND: stronger recency/frequency tracking and required-run-rate adaptation.
 */
internal object HandBot {
    fun pickTossCall(rng: Random = Random.Default): String = if (rng.nextBoolean()) "ODD" else "EVEN"
    fun pickTossThrow(rng: Random = Random.Default): Int = rng.nextInt(1, 7)

    fun pickBatFirst(level: HandBotLevel, limit: Int, rng: Random = Random.Default): Boolean = when (level) {
        HandBotLevel.CHILL -> rng.nextBoolean()
        HandBotLevel.SHARP -> if (limit > 0) rng.nextFloat() < 0.45f else rng.nextFloat() < 0.55f
        HandBotLevel.FIEND -> if (limit in 1..6) false else rng.nextFloat() < 0.6f
    }

    fun pickThrow(
        level: HandBotLevel,
        batting: Boolean,
        inn: Int,
        runs: Int,
        wkts: Int,
        maxWkts: Int,
        balls: Int,
        limit: Int,
        target: Int,
        myHistory: List<Int>,
        oppHistory: List<Int>,
        rng: Random = Random.Default,
    ): Int {
        val myLast = myHistory.lastOrNull()
        val oppLast = oppHistory.lastOrNull()
        val weights = DoubleArray(6) { 1.0 }

        if (myLast != null && myLast in 1..6) {
            weights[myLast - 1] *= when (level) {
                HandBotLevel.CHILL -> 0.55
                HandBotLevel.SHARP -> 0.25
                HandBotLevel.FIEND -> 0.12
            }
        }

        if (level == HandBotLevel.CHILL) {
            if (batting) {
                weights[3] *= 1.15
                weights[4] *= 1.10
            }
            return weightedPick(weights, rng)
        }

        val ballsLeft = if (limit > 0) (limit - balls).coerceAtLeast(1) else 12
        val need = if (inn == 2) (target - runs).coerceAtLeast(1) else 0
        val rrr = if (inn == 2) need.toDouble() / ballsLeft else 0.0
        val wktsLeft = (maxWkts - wkts).coerceAtLeast(1)

        val counts = IntArray(6)
        oppHistory.takeLast(6).forEach { if (it in 1..6) counts[it - 1]++ }

        if (batting) {
            val dodge = if (level == HandBotLevel.FIEND) 0.55 else 0.30
            for (i in 0 until 6) {
                if (counts[i] > 0) weights[i] *= (1.0 - dodge).coerceAtLeast(0.15)
            }
            if (oppLast != null && oppLast in 1..6) {
                weights[oppLast - 1] *= if (level == HandBotLevel.FIEND) 0.45 else 0.70
            }
            if (inn == 2) {
                when {
                    need <= 3 -> {
                        for (n in 1..need.coerceAtMost(6)) weights[n - 1] *= 1.7
                        for (n in (need + 1)..6) weights[n - 1] *= 0.4
                    }
                    rrr >= 4.0 -> {
                        weights[5] *= 2.0
                        weights[4] *= 1.65
                        weights[3] *= 1.35
                        weights[0] *= 0.35
                        weights[1] *= 0.45
                    }
                    rrr <= 2.2 && wktsLeft == 1 -> {
                        weights[1] *= 1.35
                        weights[2] *= 1.35
                        weights[3] *= 1.25
                        weights[5] *= 0.65
                    }
                }
            } else if (limit > 0 && ballsLeft <= 2) {
                weights[4] *= 1.5
                weights[5] *= 1.7
                weights[0] *= 0.5
            } else {
                weights[2] *= 1.15
                weights[3] *= 1.25
                weights[4] *= 1.2
            }
        } else {
            val read = if (level == HandBotLevel.FIEND) 0.90 else 0.45
            for (i in 0 until 6) weights[i] += counts[i] * read
            if (oppLast != null && oppLast in 1..6) {
                weights[oppLast - 1] += if (level == HandBotLevel.FIEND) 0.65 else 0.25
            }
            if (inn == 2 && rrr >= 3.5) {
                weights[5] *= 1.75
                weights[4] *= 1.55
                weights[3] *= 1.35
                weights[0] *= 0.5
            } else if (inn == 2 && need <= 2) {
                weights[0] *= 1.8
                if (need >= 2) weights[1] *= 1.8
            } else if (level == HandBotLevel.FIEND && limit > 0 && ballsLeft <= 2) {
                weights[4] *= 1.4
                weights[5] *= 1.65
            }
        }

        return weightedPick(weights, rng)
    }

    private fun weightedPick(weights: DoubleArray, rng: Random): Int {
        val total = weights.sum()
        if (total <= 0.0) return rng.nextInt(1, 7)
        var r = rng.nextDouble() * total
        for (i in weights.indices) {
            r -= weights[i]
            if (r <= 0.0) return i + 1
        }
        return 6
    }

    /** Simulates a full ball-by-ball match between two bots using configured ball limit and wickets. */
    fun simulateMatch(
        a: String,
        b: String,
        limit: Int,
        wickets: Int,
        level: HandBotLevel = HandBotLevel.SHARP,
        rng: Random = Random.Default,
    ): BotMatchResult {
        val firstBat = rng.nextInt(2)
        val names = listOf(a, b)
        val maxW = wickets.coerceIn(1, 5)
        val inn1 = simInnings(1, names[firstBat], names[1 - firstBat], limit, maxW, 0, level, rng)
        val inn2 = simInnings(2, names[1 - firstBat], names[firstBat], limit, maxW, inn1.runs + 1, level, rng)
        val ra = if (firstBat == 0) inn1.runs else inn2.runs
        val rb = if (firstBat == 0) inn2.runs else inn1.runs
        val w = when {
            ra > rb -> a
            rb > ra -> b
            else -> "tie"
        }
        return BotMatchResult(
            firstBat = firstBat,
            fRuns = inn1.runs, fWkts = inn1.wkts, fBalls = inn1.balls,
            sRuns = inn2.runs, sWkts = inn2.wkts, sBalls = inn2.balls,
            ra = ra, rb = rb, winner = w,
            log = inn1.log + inn2.log,
        )
    }

    private data class SimInn(val runs: Int, val wkts: Int, val balls: Int, val log: List<HandBall>)

    private fun simInnings(
        inn: Int,
        batter: String,
        bowler: String,
        limit: Int,
        maxWkts: Int,
        target: Int,
        level: HandBotLevel,
        rng: Random,
    ): SimInn {
        var runs = 0
        var wkts = 0
        var balls = 0
        val batHist = ArrayList<Int>()
        val bowlHist = ArrayList<Int>()
        val log = ArrayList<HandBall>()
        val cap = if (limit > 0) limit else 120
        while (wkts < maxWkts && balls < cap && (inn == 1 || runs < target)) {
            val batPick = pickThrow(level, true, inn, runs, wkts, maxWkts, balls, limit, target, batHist, bowlHist, rng)
            val bowlPick = pickThrow(level, false, inn, runs, wkts, maxWkts, balls, limit, target, bowlHist, batHist, rng)
            batHist.add(batPick)
            bowlHist.add(bowlPick)
            log.add(HandBall(inn, balls + 1, batter, bowler, batPick, bowlPick))
            if (batPick == bowlPick) wkts++ else runs += batPick
            balls++
        }
        return SimInn(runs, wkts, balls, log)
    }
}

/** Single-player Hand Cricket against a smart bot, styled strictly with Brand.kt tokens. */
@Composable
internal fun HandVsBotLive(
    me: String,
    botName: String,
    botLevel: HandBotLevel,
    limit: Int,
    wickets: Int = 1,
    tourMode: Boolean = false,
    onFinished: ((myRuns: Int, botRuns: Int, firstBat: Int) -> Unit)? = null,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val haptic = LocalHapticFeedback.current
    val teams = remember(me, botName) { listOf(listOf(me), listOf(botName)) }
    val maxW = wickets.coerceIn(1, 5)
    var game by remember(me, botName, limit, maxW) { mutableStateOf<Game?>(null) }
    var tossing by remember(me, botName, limit, maxW) { mutableStateOf(true) }
    var caller by remember(me, botName, limit, maxW) { mutableIntStateOf(Random.nextInt(2)) }
    var call by remember(me, botName, limit, maxW) { mutableStateOf("") }
    var myTossThrow by remember(me, botName, limit, maxW) { mutableIntStateOf(0) }
    var botTossThrow by remember(me, botName, limit, maxW) { mutableIntStateOf(0) }
    var botChoiceNote by remember(me, botName, limit, maxW) { mutableStateOf("") }
    var settled by remember(me, botName, limit, maxW) { mutableStateOf(false) }

    fun reset() {
        caller = Random.nextInt(2)
        call = ""
        myTossThrow = 0
        botTossThrow = 0
        botChoiceNote = ""
        settled = false
        game = null
        tossing = true
    }

    val tossA = if (caller == 0) myTossThrow else botTossThrow
    val tossB = if (caller == 0) botTossThrow else myTossThrow
    val tossWin = if (call.isEmpty() || myTossThrow == 0 || botTossThrow == 0) null else tossWinner(caller, call, tossA, tossB)

    // Bot auto-calls when it is the caller
    LaunchedEffect(tossing, caller, call) {
        if (tossing && caller == 1 && call.isEmpty()) {
            delay(350)
            call = HandBot.pickTossCall()
        }
    }
    // Bot auto-decides bat/bowl when it wins the toss
    LaunchedEffect(tossing, tossWin) {
        if (tossing && tossWin == 1 && botChoiceNote.isEmpty()) {
            delay(850)
            val botBats = HandBot.pickBatFirst(botLevel, limit)
            botChoiceNote = if (botBats) "$botName chose to bat first." else "$botName chose to bowl first."
            delay(900)
            game = Game(teams, limit, if (botBats) 1 else 0, maxW)
            tossing = false
        }
    }

    val g = game
    Box(Modifier.fillMaxSize().background(Brand.Black).pointerInput(me, botName) { detectTapGestures { } }) {
        if (tossing) {
            Column(
                Modifier.fillMaxSize().background(Brand.Charcoal).statusBarsPadding().navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                BasicText("THE TOSS", style = brandType(700, 13.sp, Brand.Orange))
                if (call.isEmpty()) {
                    if (caller == 0) {
                        BasicText("$me, call it.", style = brandType(900, 36.sp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            BrandPill("ODD", fill = Brand.Orange, ink = Brand.Black) { call = "ODD" }
                            BrandPill("EVEN", fill = Brand.Black, ink = Brand.White) { call = "EVEN" }
                        }
                    } else {
                        BasicText("$botName is calling.", style = brandType(900, 36.sp))
                    }
                } else if (tossWin == null) {
                    val whoCalled = if (caller == 0) "You" else botName
                    BasicText("$whoCalled called $call.", style = brandType(900, 32.sp))
                    BasicText("Throw to decide.", style = brandType(500, 20.sp))
                    Spacer(Modifier.height(6.dp))
                    listOf(1..3, 4..6).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { n ->
                                BrandPill("$n", Modifier.weight(1f), fill = Brand.Black, ink = Brand.White) {
                                    myTossThrow = n
                                    botTossThrow = HandBot.pickTossThrow()
                                }
                            }
                        }
                    }
                } else {
                    val cap = if (tossWin == 0) "You win" else "$botName wins"
                    BasicText("$myTossThrow + $botTossThrow = ${myTossThrow + botTossThrow}.", style = brandType(900, 44.sp, Brand.Orange))
                    BasicText("$cap the toss.", style = brandType(900, 28.sp))
                    if (tossWin == 0) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            BrandPill("BAT", fill = Brand.Orange, ink = Brand.Black) {
                                game = Game(teams, limit, 0, maxW); tossing = false
                            }
                            BrandPill("BOWL", fill = Brand.Black, ink = Brand.White) {
                                game = Game(teams, limit, 1, maxW); tossing = false
                            }
                        }
                    } else {
                        BasicText(
                            if (botChoiceNote.isEmpty()) "$botName is choosing." else botChoiceNote,
                            style = brandType(500, 18.sp),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                BrandPill("Back", fill = Brand.Black, ink = Brand.White, onTap = onBack)
            }
        } else if (g != null) {
            LaunchedEffect(g.phase, g.balls, g.inn) {
                if (g.phase == Phase.REVEAL) {
                    haptic.performHapticFeedback(if (g.lastOut) Hx.land else Hx.tick)
                    if (g.lastOut) MemeAudio.playTrigger(if (g.runs == 0) "duck" else "wicket")
                    delay(1400)
                    g.next()
                } else if (g.phase == Phase.RESULT) {
                    MemeAudio.playTrigger("win")
                    if (!settled && onFinished != null) {
                        settled = true
                        val f = g.first
                        val s = g.second
                        if (f != null && s != null) {
                            val myRuns = if (f.team == 0) f.runs else s.runs
                            val botRuns = if (f.team == 0) s.runs else f.runs
                            onFinished(myRuns, botRuns, f.team)
                        }
                    }
                }
            }

            when (g.phase) {
                Phase.PLAY, Phase.REVEAL -> {
                    val humanBatting = g.batTeam == 0
                    fun onHumanPick(n: Int) {
                        if (g.phase != Phase.PLAY) return
                        val innBalls = g.log.filter { it.inn == g.inn }
                        val botHist = innBalls.map { if (humanBatting) it.bowl else it.bat }
                        val myHist = innBalls.map { if (humanBatting) it.bat else it.bowl }
                        val botPick = HandBot.pickThrow(
                            level = botLevel,
                            batting = !humanBatting,
                            inn = g.inn,
                            runs = g.runs,
                            wkts = g.wkts,
                            maxWkts = g.maxWkts,
                            balls = g.balls,
                            limit = g.limit,
                            target = g.target,
                            myHistory = botHist,
                            oppHistory = myHist,
                        )
                        if (humanBatting) {
                            g.throwBat(n)
                            g.throwBowl(botPick)
                        } else {
                            g.throwBowl(n)
                            g.throwBat(botPick)
                        }
                    }

                    Column(Modifier.fillMaxSize().background(Brand.Black)) {
                        // Top board: score + live hand reveal
                        Column(
                            Modifier.weight(1.05f).fillMaxWidth().background(Brand.Charcoal)
                                .statusBarsPadding().padding(horizontal = 24.dp, vertical = 14.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top,
                            ) {
                                Column {
                                    BasicText(if (g.inn == 1) "FIRST INNINGS" else "THE CHASE", style = brandType(700, 13.sp, Brand.Orange))
                                    BasicText(g.label(g.batTeam), style = brandType(900, 26.sp, Brand.White))
                                    BasicText("v ${g.label(g.bowlTeam)} · ${botLevel.label}", style = brandType(500, 14.sp, Brand.White))
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    BasicText("${g.runs}/${g.wkts}", style = brandType(900, 44.sp, Brand.White))
                                    val left = if (g.limit > 0) " · ${(g.limit - g.balls).coerceAtLeast(0)} LEFT" else ""
                                    val shownBall = if (g.phase == Phase.PLAY) g.balls + 1 else g.balls
                                    BasicText("BALL $shownBall$left", style = brandType(700, 13.sp, Brand.White))
                                    if (g.inn == 2) {
                                        BasicText("NEED ${(g.target - g.runs).coerceAtLeast(0)}", style = brandType(900, 13.sp, Brand.Orange))
                                    }
                                }
                            }
                            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                if (g.phase == Phase.REVEAL) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(horizontalAlignment = Alignment.Start) {
                                            Hand(g.batGlyph, 92.dp, Brand.White)
                                            BasicText("BAT ${g.batPick}", style = brandType(900, 13.sp, Brand.White))
                                        }
                                        BasicText(
                                            if (g.lastOut) "OUT." else "+${g.batPick}",
                                            style = brandType(900, 52.sp, if (g.lastOut) Brand.Orange else Brand.White),
                                        )
                                        Column(horizontalAlignment = Alignment.End) {
                                            Hand(g.bowlGlyph, 92.dp, Brand.White)
                                            BasicText("BOWL ${g.bowlPick}", style = brandType(900, 13.sp, Brand.White))
                                        }
                                    }
                                } else {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        BasicText(
                                            if (humanBatting) "YOUR BAT" else "YOUR BOWL",
                                            style = brandType(900, 32.sp, Brand.White),
                                        )
                                        BasicText(
                                            "$botName throws the instant you pick.",
                                            style = brandType(500, 14.sp, Brand.White),
                                        )
                                    }
                                }
                            }
                        }

                        // Bottom pad: single-player throw controls
                        val padGround = if (humanBatting) Brand.Orange else Brand.Black
                        val padInk = if (humanBatting) Brand.Black else Brand.White
                        Column(
                            Modifier.weight(1f).fillMaxWidth().background(padGround).navigationBarsPadding()
                                .padding(horizontal = 24.dp, vertical = 14.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BasicText(
                                    if (humanBatting) "BATTING v $botName" else "BOWLING v $botName",
                                    style = brandType(900, 13.sp, padInk),
                                )
                                BrandPill(
                                    "Back",
                                    fill = if (humanBatting) Brand.Black else Brand.Charcoal,
                                    ink = Brand.White,
                                    onTap = onBack,
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            BotThrowGrid(
                                groundIsOrange = humanBatting,
                                enabled = g.phase == Phase.PLAY,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                onPick = ::onHumanPick,
                            )
                        }
                    }
                }
                Phase.BREAK -> BotPanel(
                    label = "INNINGS BREAK",
                    head = g.summary(g.first),
                    big = "Target ${g.target}",
                    line = if (g.limit > 0) "${g.label(1 - g.firstBat)} chase it in ${g.limit} balls." else "${g.label(1 - g.firstBat)} chase it.",
                    buttons = listOf("START THE CHASE" to { g.startChase() }, "BACK" to onBack),
                )
                Phase.RESULT -> {
                    val w = g.winner()
                    val buttons = if (tourMode) {
                        listOf("BACK TO TABLE" to onBack)
                    } else {
                        listOf("REMATCH" to { reset() }, "BACK" to onBack)
                    }
                    BotPanel(
                        label = if (tourMode) "SETTLED TO TOURNEY" else g.margin().uppercase().let { if (w == null) "NOBODY WON" else it },
                        head = if (w == null) "Tie." else "${g.label(w)} wins.",
                        big = "${g.first?.runs} to ${g.second?.runs}",
                        line = g.summary(g.first) + "\n" + g.summary(g.second),
                        buttons = buttons,
                    )
                }
            }
        }
    }
}

@Composable
private fun BotPanel(label: String, head: String, big: String, line: String, buttons: List<Pair<String, () -> Unit>>) {
    Column(
        Modifier.fillMaxSize().background(Brand.Charcoal).statusBarsPadding().navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 28.dp),
    ) {
        BasicText(label, style = brandType(700, 13.sp, Brand.Orange))
        Spacer(Modifier.height(10.dp))
        BasicText(head, style = brandType(900, 32.sp, Brand.White))
        Spacer(Modifier.weight(1f))
        BasicText(big, style = brandType(900, 52.sp, Brand.Orange))
        Spacer(Modifier.height(8.dp))
        BasicText(line, style = brandType(500, 14.sp, Brand.White))
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            buttons.forEachIndexed { i, (text, act) ->
                BrandPill(
                    text,
                    fill = if (i == 0) Brand.Orange else Brand.Black,
                    ink = if (i == 0) Brand.Black else Brand.White,
                    onTap = act,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun BotThrowGrid(groundIsOrange: Boolean, enabled: Boolean, modifier: Modifier, onPick: (Int) -> Unit) {
    val tileFill = if (groundIsOrange) Brand.Black else Brand.Charcoal
    val numInk = Brand.White
    val sixInk = Brand.Orange
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(1..3, 4..6).forEach { row ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { n ->
                    Box(
                        Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(24.dp)).background(tileFill)
                            .then(if (enabled) Modifier.press("bot_throw_$n") { onPick(n) } else Modifier),
                    ) {
                        BasicText(
                            "$n",
                            Modifier.align(Alignment.TopStart).padding(10.dp),
                            style = brandType(900, 26.sp, if (n == 6) sixInk else numInk),
                        )
                        Box(Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
                            Hand(Hands.BY_NUMBER.getValue(n).first(), 58.dp, Brand.White)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalLive(who: String?, repo: MatchRepo?, teams: List<List<String>>, limit: Int, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val haptic = LocalHapticFeedback.current
    var game by remember { mutableStateOf<Game?>(null) }
    var logged by remember { mutableStateOf(false) }
    var tossing by remember { mutableStateOf(true) }
    var caller by remember { mutableIntStateOf(Random.nextInt(2)) }
    var call by remember { mutableStateOf("") }
    var throwA by remember { mutableIntStateOf(0) }
    var throwB by remember { mutableIntStateOf(0) }
    fun startToss(first: Int) { caller = first; call = ""; throwA = 0; throwB = 0; game = null; logged = false; tossing = true }
    val g = game

    Box(Modifier.fillMaxSize().background(Black).pointerInput(Unit) { detectTapGestures { } }) {
        if (tossing) {
            val win = if (throwA == 0 || throwB == 0) null else tossWinner(caller, call, throwA, throwB)
            TossView(
                teams, caller, call, throwA, throwB, win, null,
                onCall = { call = if (it) "ODD" else "EVEN" },
                onThrow = { team, n -> if (team == caller) throwA = n else throwB = n },
                onChoose = { bat ->
                    if (win != null) { game = Game(teams, limit, if (bat) win else 1 - win); tossing = false }
                },
            )
            BackPill(onBack, Modifier.align(Alignment.BottomStart))
        } else if (g != null) {
            LaunchedEffect(g.phase, g.balls, g.inn) {
                if (g.phase == Phase.REVEAL) {
                    haptic.performHapticFeedback(if (g.lastOut) Hx.land else Hx.tick)
                    if (g.lastOut) MemeAudio.playTrigger(if (g.runs == 0) "duck" else "wicket")
                    delay(1700)
                    g.next()
                } else if (g.phase == Phase.RESULT) {
                    MemeAudio.playTrigger("win")
                }
            }
            when (g.phase) {
                Phase.PLAY, Phase.REVEAL -> Column(Modifier.fillMaxSize()) {
                    Pad(g, batting = false, Modifier.weight(1f).rotate(180f))
                    Spacer(Modifier.fillMaxWidth().height(3.dp).background(Paper))
                    Pad(g, batting = true, Modifier.weight(1f))
                }
                Phase.BREAK -> Panel(
                    "INNINGS BREAK", g.summary(g.first), "Target ${g.target}",
                    if (g.limit > 0) "${g.label(1 - g.firstBat)} chase it in ${g.limit} balls." else "${g.label(1 - g.firstBat)} chase it.",
                    listOf("START THE CHASE" to { g.startChase() }),
                )
                Phase.RESULT -> {
                    val w = g.winner()
                    Panel(
                        g.margin().uppercase().let { if (w == null) "NOBODY WON" else it },
                        if (w == null) "Tie." else g.label(w) + ".",
                        "${g.first?.runs} to ${g.second?.runs}",
                        g.summary(g.first) + "\n" + g.summary(g.second),
                        listOf(
                            (if (logged) "LOGGED" else "LOG IT") to {
                                if (!logged) { repo?.add(g.asMatch(who ?: "")); logged = true; haptic.performHapticFeedback(Hx.open) }
                            },
                            "REMATCH" to { startToss(1 - caller) },
                            "BACK" to onBack,
                        ),
                    )
                }
            }
        }
        if (g == null || g.phase == Phase.BREAK || g.phase == Phase.RESULT) BackPill(onBack, Modifier.align(Alignment.BottomStart))
    }
}

@Composable
private fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    BrandPill(label, fill = if (on) Brand.Orange else Color(0xFF3A3A3A), ink = if (on) Brand.Black else Brand.White, onTap = onClick)
}


/** Odd or even: the caller calls, both captains throw, the winner picks bat or bowl. `me` is null on one shared phone. */
@Composable
private fun TossView(
    teams: List<List<String>>, callerTeam: Int, call: String, a: Int, b: Int, winTeam: Int?, me: String?,
    onCall: (Boolean) -> Unit, onThrow: (Int, Int) -> Unit, onChoose: (Boolean) -> Unit,
) {
    val caller = teams[callerTeam][0]
    val other = teams[1 - callerTeam][0]
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        BasicText("THE TOSS", style = sans(800, 11.sp, Orange, tracking = 1.4.sp))
        key(call, a == 0, b == 0, winTeam) {
            if (call.isEmpty()) {
                BasicText("$caller, call it.", style = sans(800, 30.sp, Paper, tracking = (-1).sp))
                if (me == null || me == caller) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("ODD", false) { onCall(true) }
                    Chip("EVEN", false) { onCall(false) }
                }
            } else if (winTeam == null) {
                BasicText("$caller called $call.", style = sans(800, 26.sp, Paper, tracking = (-1).sp))
                listOf(Triple(callerTeam, caller, a), Triple(1 - callerTeam, other, b)).forEach { (team, name, pick) ->
                    val mine = if (me == null) team == callerTeam || a != 0 else me == name
                    BasicText(if (pick != 0) "$name has thrown." else "$name to throw.", style = sans(500, 14.sp, Paper))
                    if (pick == 0 && mine) listOf(1..3, 4..6).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { row.forEach { n -> Chip("$n", false) { onThrow(team, n) } } }
                    }
                }
            } else {
                val cap = teams[winTeam][0]
                BasicText("$a + $b = ${a + b}. $cap wins the toss.", style = sans(800, 26.sp, Paper, tracking = (-1).sp))
                if (me == null || me == cap) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("BAT", false) { onChoose(true) }
                    Chip("BOWL", false) { onChoose(false) }
                } else BasicText("Waiting for $cap to choose.", style = sans(500, 14.sp, Paper))
            }
        }
    }
}

private fun tossWinner(callerTeam: Int, call: String, a: Int, b: Int): Int =
    if (((a + b) % 2 == 1) == (call == "ODD")) callerTeam else 1 - callerTeam

/** A full-screen card between phases: a small label, a headline, a big figure and a line, with its buttons. */
@Composable
private fun Panel(label: String, head: String, big: String, line: String, buttons: List<Pair<String, () -> Unit>>, foot: String? = null) {
    Column(Modifier.fillMaxSize().background(Brand.Charcoal).statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 28.dp)) {
        BasicText(label, style = brandType(700, 13.sp, Brand.Orange))
        Spacer(Modifier.height(10.dp))
        BasicText(head, style = brandType(900, 36.sp))
        Spacer(Modifier.weight(1f))
        BasicText(big, style = brandType(900, 64.sp, Brand.Orange))
        Spacer(Modifier.height(8.dp))
        BasicText(line, style = brandType(500, 14.sp))
        if (foot != null) {
            Spacer(Modifier.height(18.dp))
            BasicText("HOW IT PLAYS", style = brandType(700, 11.sp, Brand.Orange))
            Spacer(Modifier.height(6.dp))
            BasicText(foot, style = brandType(500, 13.sp, Brand.White))
        }
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            buttons.forEachIndexed { i, (text, act) ->
                BrandPill(text, fill = if (i == 0) Brand.Orange else Color(0xFF3A3A3A), ink = if (i == 0) Brand.Black else Brand.White) { act() }
            }
        }
        Spacer(Modifier.height(70.dp))
    }
}

/** One player's half of the phone. */
@Composable
private fun Pad(g: Game, batting: Boolean, modifier: Modifier) {
    val ground = if (batting) Orange else Black
    val ink = if (batting) Black else Paper
    val mine = if (batting) g.batPick else g.bowlPick
    val name = if (batting) g.batter else g.bowler
    Column(modifier.fillMaxWidth().background(ground).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            Column {
                BasicText(if (batting) "BATTING" else "BOWLING", style = sans(800, 10.sp, ink.copy(alpha = 0.6f), tracking = 1.4.sp))
                BasicText(name, style = brandType(900, 32.sp, ink))
            }
            Column(horizontalAlignment = Alignment.End) {
                BasicText("${g.label(g.batTeam)} ${g.runs}/${g.wkts}", style = sans(800, 16.sp, ink, tracking = (-0.4).sp))
                val left = if (g.limit > 0) " · ${(g.limit - g.balls).coerceAtLeast(0)} LEFT" else ""
                BasicText("BALL ${g.balls + if (g.phase == Phase.PLAY) 1 else 0}$left", style = sans(700, 10.sp, ink.copy(alpha = 0.6f), tracking = 1.sp))
                if (g.inn == 2) BasicText("NEED ${(g.target - g.runs).coerceAtLeast(0)}", style = sans(800, 10.sp, ink, tracking = 1.sp))
            }
        }
        Spacer(Modifier.height(12.dp))
        if (g.phase == Phase.REVEAL) {
            // both hands, the batter's first
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Hand(g.batGlyph, 112.dp, ink)
                    BasicText("BAT ${g.batPick}", style = sans(800, 11.sp, ink.copy(alpha = 0.7f), tracking = 1.sp))
                }
                BasicText(
                    if (g.lastOut) "OUT." else "+${g.batPick}",
                    Modifier.padding(bottom = 18.dp), style = sans(900, 64.sp, ink, tracking = (-3).sp, line = 60.sp),
                )
                Column(horizontalAlignment = Alignment.End) {
                    Hand(g.bowlGlyph, 112.dp, ink)
                    BasicText("BOWL ${g.bowlPick}", style = sans(800, 11.sp, ink.copy(alpha = 0.7f), tracking = 1.sp))
                }
            }
        } else if (mine != null) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                BasicText("LOCKED", style = sans(900, 40.sp, ink, tracking = (-1.5).sp))
            }
        } else {
            ThrowGrid(ink, if (batting) Black else Orange, Modifier.weight(1f)) { n -> if (batting) g.throwBat(n) else g.throwBowl(n) }
        }
    }
}

/** The six throws, the first hand listed for each number. Fills whatever room it is given. */
@Composable
private fun ThrowGrid(ink: Color, sixInk: Color, modifier: Modifier, enabled: Boolean = true, onPick: (Int) -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(1..3, 4..6).forEach { row ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { n ->
                    Box(
                        Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(24.dp)).background(ink.copy(alpha = 0.12f)).then(if (enabled) Modifier.press(n) { onPick(n) } else Modifier),
                    ) {
                        BasicText(
                            "$n", Modifier.align(Alignment.TopStart).padding(8.dp),
                            style = sans(300, 30.sp, if (n == 6) sixInk else ink, tracking = (-1).sp, line = 30.sp),
                        )
                        Box(Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
                            Hand(Hands.BY_NUMBER.getValue(n).first(), 64.dp, ink)
                        }
                    }
                }
            }
        }
    }
}

// ---- Stats ---------------------------------------------------------------------------------------

/** What the live games say about each of us. */
@Composable
fun HandStats(matches: List<LoggedMatch>) {
    val live = remember(matches) { matches.filter { it.game == "handc" && it.source == "live" } }
    Sec(Orange) {
        Head("Live", "stats", Black)
        Spacer(Modifier.height(10.dp))
        if (live.isEmpty()) {
            Para("Nothing played live yet. Press PLAY LIVE at the top of this page.", Black)
            return@Sec
        }
        Para("${live.size} match" + (if (live.size == 1) "" else "es") + " played face to face.", Black)
        Spacer(Modifier.height(14.dp))
        val head = listOf("", "W", "RUNS", "OUT", "WKT", "BEST", "SIX")
        Row(Modifier.fillMaxWidth()) {
            head.forEachIndexed { i, t ->
                BasicText(t, Modifier.weight(if (i == 0) 1.5f else 1f), style = sans(800, 9.sp, Black.copy(alpha = 0.65f), tracking = 0.8.sp))
            }
        }
        ORDER.forEach { n ->
            val played = live.filter { n in it.scores.keys }
            val balls = live.flatMap { it.events }.filter { it.kind == "ball" }
            val bat = balls.filter { it.who == n }
            val runs = played.sumOf { it.scores[n] ?: 0 }
            val outs = bat.count { e -> e.note.substringBefore(',') == e.note.substringAfter(',') }
            val wickets = balls.count { it.target == n && it.note.substringBefore(',') == it.note.substringAfter(',') }
            val sixes = bat.count { e -> e.note.substringBefore(',') == "6" && e.note.substringAfter(',') != "6" }
            val best = played.maxOfOrNull { it.scores[n] ?: 0 } ?: 0
            val wins = played.count { n in winnersOf(it) }
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(Black.copy(alpha = 0.3f)))
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(n, Modifier.weight(1.5f), style = sans(900, 16.sp, Black, tracking = (-0.4).sp))
                listOf("$wins/${played.size}", "$runs", "$outs", "$wickets", "$best", "$sixes").forEach {
                    BasicText(it, Modifier.weight(1f), style = sans(700, 15.sp, Black))
                }
            }
        }
        val rate = ORDER.mapNotNull { n ->
            val b = live.flatMap { it.events }.filter { it.kind == "ball" && it.who == n }
            if (b.size < 6) null else n to (live.sumOf { it.scores[n] ?: 0 }.toFloat() / b.size)
        }.maxByOrNull { it.second }
        if (rate != null) {
            Spacer(Modifier.height(8.dp))
            Para("Best scoring rate: ${rate.first}, ${"%.1f".format(rate.second)} runs a ball.", Black)
        }
    }
}

@Composable
private fun Para(text: String, ink: Color) {
    BasicText(text, style = sans(400, 14.sp, ink.copy(alpha = 0.85f), line = 20.sp))
}

// ---- Online: everyone on their own phone ----------------------------------------------------------
//
// A match lives in one Firestore document, handlive/{id}. Every throw is a small transaction on it, so the
// game logic below is plain functions over the document's fields. Whoever completes the second throw of a
// ball resolves it inside that same transaction. The opponent's throw sits in the document until then, so the
// hiding is done by the screens, which is fine between friends.

private fun Map<String, Any?>.rInt(k: String) = (this[k] as? Number)?.toInt() ?: 0
internal fun Map<String, Any?>.rStr(k: String) = this[k] as? String ?: ""
internal fun Map<String, Any?>.rNames(k: String): List<String> = (this[k] as? List<*>)?.map { it.toString() } ?: emptyList()
private fun Map<String, Any?>.rTeams() = listOf(rNames("t0"), rNames("t1"))

internal object Rooms {
    fun batter(m: Map<String, Any?>): String { val t = m.rTeams()[m.rInt("batTeam")]; return t[minOf(m.rInt("wkts"), t.size - 1)] }
    fun bowler(m: Map<String, Any?>): String { val t = m.rTeams()[1 - m.rInt("batTeam")]; return t[m.rInt("balls") % t.size] }

    fun fresh(host: String, t0: List<String>, t1: List<String>, limit: Int, firstBat: Int, id: Long): Map<String, Any> = mapOf(
        "host" to host, "t0" to t0, "t1" to t1, "limit" to limit, "firstBat" to firstBat, "at" to id,
        "status" to "lobby", "joined" to listOf(host), "seen" to RoomPresence.fresh(host), "inn" to 1, "batTeam" to firstBat,
        "runs" to 0, "wkts" to 0, "balls" to 0, "ballNo" to 0, "pickBat" to 0, "pickBowl" to 0,
        "lastBat" to 0, "lastBowl" to 0, "lastOut" to false, "log" to "",
    )

    fun join(m: Map<String, Any?>, name: String): Map<String, Any>? {
        val t = m.rTeams()
        val all = t[0] + t[1]
        val joined = m.rNames("joined")
        if (name !in all || name in joined) return null
        val now = joined + name
        val up = mutableMapOf<String, Any>("joined" to now)
        if (now.size == all.size) up["status"] = "toss"
        return up
    }

    /** One step of the toss. v is 1/0 for odd/even, a throw of 1..6, then 1/0 for bat/bowl. */
    fun toss(m: Map<String, Any?>, name: String, v: Int): Map<String, Any>? {
        if (m.rStr("status") != "toss") return null
        val t = m.rTeams()
        val c = m.rInt("firstBat") // until the toss is decided, this is the calling side
        val call = m.rStr("tossCall")
        var a = m.rInt("tossA")
        var b = m.rInt("tossB")
        if (call.isEmpty()) return if (name == t[c][0]) mapOf("tossCall" to if (v == 1) "ODD" else "EVEN") else null
        if (a == 0 || b == 0) {
            if (v !in 1..6) return null
            if (name == t[c][0] && a == 0) a = v else if (name == t[1 - c][0] && b == 0) b = v else return null
            return mapOf("tossA" to a, "tossB" to b)
        }
        val win = tossWinner(c, call, a, b)
        if (name != t[win][0]) return null
        val bat = if (v == 1) win else 1 - win
        return mapOf("status" to "play", "firstBat" to bat, "batTeam" to bat)
    }

    fun pick(m: Map<String, Any?>, name: String, v: Int): Map<String, Any>? {
        if (m.rStr("status") != "play" || v !in 1..6) return null
        var a = m.rInt("pickBat")
        var b = m.rInt("pickBowl")
        if (name == batter(m) && a == 0) a = v
        else if (name == bowler(m) && b == 0) b = v
        else return null
        if (a == 0 || b == 0) return mapOf("pickBat" to a, "pickBowl" to b)

        val t = m.rTeams()
        val bt = m.rInt("batTeam")
        val inn = m.rInt("inn")
        val out = a == b
        var runs = m.rInt("runs")
        var wk = m.rInt("wkts")
        val balls = m.rInt("balls") + 1
        if (out) wk++ else runs += a
        val up = mutableMapOf<String, Any>(
            "pickBat" to 0, "pickBowl" to 0, "lastBat" to a, "lastBowl" to b, "lastOut" to out,
            "ballNo" to m.rInt("ballNo") + 1, "runs" to runs, "wkts" to wk, "balls" to balls,
            "log" to m.rStr("log") + "$inn|$balls|${batter(m)}|${bowler(m)}|$a|$b;",
        )
        val limit = m.rInt("limit")
        val over = wk >= t[bt].size || (limit > 0 && balls >= limit) || (inn == 2 && runs > m.rInt("f_runs"))
        if (over) {
            val p = if (inn == 1) "f" else "s"
            up["${p}_team"] = bt; up["${p}_runs"] = runs; up["${p}_wkts"] = wk; up["${p}_balls"] = balls
            up["status"] = if (inn == 1) "break" else "done"
        }
        return up
    }

    fun chase(m: Map<String, Any?>): Map<String, Any>? =
        if (m.rStr("status") != "break") null else mapOf(
            "inn" to 2, "batTeam" to 1 - m.rInt("batTeam"), "runs" to 0, "wkts" to 0, "balls" to 0,
            "pickBat" to 0, "pickBowl" to 0, "status" to "play",
        )

    fun innings(m: Map<String, Any?>, p: String) = Innings(m.rInt("${p}_team"), m.rInt("${p}_runs"), m.rInt("${p}_wkts"), m.rInt("${p}_balls"))

    fun balls(m: Map<String, Any?>): List<HandBall> = m.rStr("log").split(';').filter { it.isNotBlank() }.map { e ->
        val f = e.split('|')
        HandBall(f[0].toInt(), f[1].toInt(), f[2], f[3], f[4].toInt(), f[5].toInt())
    }

    fun asMatch(id: String, m: Map<String, Any?>, by: String) =
        makeMatch(id.toLong(), m.rTeams(), balls(m), innings(m, "f"), innings(m, "s"), by)
}

/** The first screen: one phone or online, and the online rooms that are still open. */
@Composable
fun HandCricketLive(who: String?, repo: MatchRepo?, verified: Boolean, onBack: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val canOnline = who != null && who in ORDER && verified && Cloud.available(ctx)
    val firstRoom = remember { HandLive.target }
    val firstTour = remember { LiveNav.handTourId }
    var mode by remember {
        mutableStateOf(
            when {
                firstTour != null -> "tour"
                firstRoom != null -> "room"
                else -> ""
            },
        )
    }
    var openId by remember { mutableStateOf(firstTour ?: firstRoom ?: "") }
    var localTeams by remember { mutableStateOf<List<List<String>>>(emptyList()) }
    var localLimit by remember { mutableIntStateOf(6) }
    var botLevel by remember { mutableStateOf(HandBotLevel.SHARP) }
    val me = who?.takeIf { it in ORDER } ?: ORDER.first()
    LaunchedEffect(Unit) {
        HandLive.target = null
        LiveNav.handTourId = null
    }
    LaunchedEffect(HandLive.target, LiveNav.handTourId) {
        val t = LiveNav.handTourId
        val r = HandLive.target
        if (t != null) {
            LiveNav.handTourId = null
            openId = t
            mode = "tour"
        } else if (r != null) {
            HandLive.target = null
            openId = r
            mode = "room"
        }
    }
    when (mode) {
        "local" -> LocalLive(who, repo, localTeams, localLimit) { mode = "" }
        "bot" -> HandVsBotLive(me = me, botName = "BOT", botLevel = botLevel, limit = localLimit, wickets = 1) { mode = "" }
        "room" -> OnlineRoom(openId, who ?: "", repo) { mode = "" }
        "tour" -> HandTourScreen(openId, who ?: "", repo) { mode = "" }
        else -> HandSetup(
            who, canOnline,
            onLocal = { teams, balls, level ->
                localTeams = teams
                localLimit = balls
                if (level != null) {
                    botLevel = level
                    mode = "bot"
                } else {
                    mode = "local"
                }
            },
            onCreate = { id, room ->
                Cloud.createRoom(id, room)
                Live.notifyMatchStart(room.rNames("t0") + room.rNames("t1"), who ?: "", "Hand Cricket", id)
                openId = id
                mode = "room"
            },
            onOpen = { openId = it; mode = "room" },
            onNewTour = {
                val id = System.currentTimeMillis()
                HandTourLive.create(id.toString(), HandTourLive.fresh(who ?: "", id))
                Live.notifyMatchStart(ORDER, who ?: "", "Hand Cricket", "tour:$id")
                openId = id.toString()
                mode = "tour"
            },
            onOpenTour = { openId = it; mode = "tour" },
            onBack = onBack,
        )
    }
}

@Composable
private fun HandSetup(
    who: String?,
    canOnline: Boolean,
    onLocal: (List<List<String>>, Int, HandBotLevel?) -> Unit,
    onCreate: (String, Map<String, Any>) -> Unit,
    onOpen: (String) -> Unit,
    onNewTour: () -> Unit,
    onOpenTour: (String) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var rooms by remember { mutableStateOf<List<Pair<String, Map<String, Any?>>>>(emptyList()) }
    DisposableEffect(canOnline) {
        val off: () -> Unit = if (canOnline) Cloud.listenRooms { rooms = it } else ({})
        onDispose { off() }
    }
    var tours by remember { mutableStateOf<List<Pair<String, Map<String, Any?>>>>(emptyList()) }
    DisposableEffect(canOnline) {
        val off: () -> Unit = if (canOnline) HandTourLive.listAll { tours = it } else ({})
        onDispose { off() }
    }
    val clock = rememberRoomClock()
    val me = who?.takeIf { it in ORDER } ?: ORDER.first()
    val others = ORDER.filter { it != me }
    var picked by remember(me) { mutableStateOf(setOf(others.first())) }
    var botLevel by remember { mutableStateOf(HandBotLevel.SHARP) }
    var limit by remember { mutableIntStateOf(6) }

    val vsBot = "BOT" in picked
    // One opponent is 1 v 1; two make it 2 v 2 with whoever is left as your partner.
    val ok = vsBot || picked.size in 1..2
    val rivals = if (vsBot) listOf("BOT") else others.filter { it in picked }
    val mineTeam = if (!vsBot && picked.size == 2) listOf(me) + others.filter { it !in picked } else listOf(me)
    val teams = listOf(mineTeam, rivals)

    val liveRooms = rooms.filter { (_, m) -> RoomPresence.alive(m, clock) }.sortedByDescending { it.first }
    val entries = liveRooms.mapNotNull { (id, m) ->
        val t = m.rTeams()
        val playing = who in (m.rNames("t0") + m.rNames("t1"))
        if (!playing && m.rStr("status") == "lobby") null
        else SetupRoom(label(t, 0) + " v " + label(t, 1), if (playing) "JOIN" else "WATCH") { onOpen(id) }
    } + tours.sortedByDescending { it.first }.mapNotNull { (id, m) ->
        val done = m.rStr("status") == "done"
        val inLobby = m.rStr("status") == "lobby"
        val seatCount = m.rNames("joined").size + m.rNames("bots").size
        val canSee = done || (RoomPresence.alive(m, clock) && (who in m.rNames("joined") || (inLobby && seatCount < 4)))
        if (!canSee) null
        else SetupRoom("${m.rStr("host")}'s tourney", if (done) "TABLE" else "OPEN") { onOpenTour(id) }
    }

    SetupPoster(
        who = me,
        word = "CRICKET",
        players = (others + "BOT").map { p ->
            Choice(p, p in picked) {
                picked = when {
                    p == "BOT" -> setOf("BOT")
                    "BOT" in picked -> setOf(p)
                    p !in picked -> picked + p
                    picked.size > 1 -> picked - p
                    else -> picked
                }
            }
        },
        modes = listOf(6 to "6 BALLS", 12 to "12 BALLS", 0 to "ENDLESS BALLS").map { (n, name) ->
            Choice(name, limit == n) { limit = n }
        },
        settings = emptyList(),
        levels = if (vsBot) {
            HandBotLevel.entries.map { l -> Choice(l.label, botLevel == l) { botLevel = l } }
        } else {
            emptyList()
        },
        onBack = onBack,
        offline = if (ok) ({ onLocal(teams, limit, if (vsBot) botLevel else null) }) else null,
        online = if (canOnline && ok && !vsBot) ({
            val id = System.currentTimeMillis()
            onCreate(id.toString(), Rooms.fresh(me, teams[0], teams[1], limit, Random.nextInt(2), id))
        }) else null,
        action = if (canOnline) "Tourney" to onNewTour else null,
        note = when {
            vsBot -> "Playing ${botLevel.label} bot."
            !ok -> "Pick one rival, or two for 2 v 2."
            picked.size == 2 -> "${mineTeam.last()} is your partner."
            !canOnline -> "Online needs a verified account."
            else -> ""
        },
        rooms = entries,
        look = CharcoalLook,
    )
}

@Composable
internal fun OnlineRoom(id: String, who: String, repo: MatchRepo?, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    RoomHeartbeat("handlive", id, who)
    val haptic = LocalHapticFeedback.current
    var room by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var pickingNow by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(id) { Live.setRoom(id) }
    DisposableEffect(id) {
        val off = Cloud.listenRoom(id) { room = it }
        val offPick = Live.listenHandPicking(id) { pickingNow = it }
        onDispose {
            off()
            offPick()
            Live.clearHandPicking(id)
        }
    }
    val m = room
    val ballNo = m?.rInt("ballNo") ?: 0
    var seen by remember { mutableIntStateOf(-1) }
    var showing by remember { mutableStateOf(false) }
    LaunchedEffect(ballNo, m != null) {
        if (m == null) return@LaunchedEffect
        if (seen < 0) { seen = ballNo; return@LaunchedEffect }
        if (ballNo > seen) {
            showing = true
            val isOut = m["lastOut"] == true
            haptic.performHapticFeedback(if (isOut) Hx.land else Hx.tick)
            if (isOut) MemeAudio.playTrigger(if (m.rInt("runs") == 0) "duck" else "wicket")
            delay(1700)
            showing = false
            seen = ballNo
        }
    }
    val status = m?.rStr("status") ?: ""
    val batterNow = m?.let { Rooms.batter(it) } ?: ""
    val bowlerNow = m?.let { Rooms.bowler(it) } ?: ""
    val myRoleNow = when (who) { batterNow -> "bat"; bowlerNow -> "bowl"; else -> "watch" }
    val myPickNow = if (myRoleNow == "bat") (m?.rInt("pickBat") ?: 0) else if (myRoleNow == "bowl") (m?.rInt("pickBowl") ?: 0) else 0
    // Broadcast boolean "picking now" only — never transmits the thrown number.
    LaunchedEffect(id, status, showing, myRoleNow, myPickNow) {
        val activelyPicking = m != null && status == "play" && !showing && myRoleNow in listOf("bat", "bowl") && myPickNow == 0
        Live.setHandPicking(id, activelyPicking)
    }
    // when the room goes from waiting (or the break) to play, everybody gets the same short countdown
    var prev by remember { mutableStateOf("") }
    var count by remember { mutableIntStateOf(0) }
    var cdLabel by remember { mutableStateOf("") }
    LaunchedEffect(status) {
        val was = prev
        prev = status
        if (status == "play" && (was == "lobby" || was == "toss" || was == "break")) {
            cdLabel = if (was != "break") "FIRST INNINGS" else "THE CHASE"
            for (n in 3 downTo 1) { count = n; haptic.performHapticFeedback(Hx.tick); delay(850) }
            haptic.performHapticFeedback(Hx.open)
            count = 0
        }
    }
    // every player's phone files the result; only the first write can land
    LaunchedEffect(status) {
        if (m != null && status == "done") {
            MemeAudio.playTrigger("win")
            if (who in (m.rNames("t0") + m.rNames("t1"))) {
                runCatching { repo?.add(Rooms.asMatch(id, m, who)) }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Black).pointerInput(Unit) { detectTapGestures { } }) {
        if (m == null) {
            Column(Modifier.fillMaxSize().statusBarsPadding().padding(18.dp)) {
                BasicText("Opening the room", style = sans(800, 30.sp, Paper, tracking = (-1).sp))
            }
        } else if (showing || status == "play") {
            RoomPlay(m, who, showing, pickingNow) { n ->
                Live.setHandPicking(id, false)
                Cloud.roomUpdate(id, { Rooms.pick(it, who, n) })
            }
        } else {
            val t = m.rTeams()
            when (status) {
                "lobby" -> {
                    val joined = m.rNames("joined")
                    val total = t[0].size + t[1].size
                    val waiting = (t[0] + t[1]).filter { it !in joined }
                    Panel(
                        "ROOM", label(t, 0) + " v " + label(t, 1), "${joined.size}/$total",
                        if (waiting.isEmpty()) "Starting." else "Waiting for " + waiting.joinToString(" and ") + ". They join from Play live.",
                        buildList<Pair<String, () -> Unit>> {
                            if (who !in joined && who in (t[0] + t[1])) add("JOIN" to { Cloud.roomUpdate(id, { Rooms.join(it, who) }) })
                        },
                        foot = RULES_TEXT,
                    )
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .navigationBarsPadding()
                            .padding(start = 24.dp, bottom = 14.dp)
                            .size(68.dp)
                            .press("back") { onBack() },
                    ) { ArrowGlyph(68.dp, Brand.White, forward = false) }
                }
                "toss" -> {
                    val c = m.rInt("firstBat")
                    val a = m.rInt("tossA")
                    val b = m.rInt("tossB")
                    val send = { v: Int -> Cloud.roomUpdate(id, { Rooms.toss(it, who, v) }) }
                    TossView(
                        t, c, m.rStr("tossCall"), a, b,
                        if (a == 0 || b == 0) null else tossWinner(c, m.rStr("tossCall"), a, b), who,
                        onCall = { send(if (it) 1 else 0) },
                        onThrow = { _, n -> send(n) },
                        onChoose = { send(if (it) 1 else 0) },
                    )
                    BackPill(onBack, Modifier.align(Alignment.BottomStart))
                }
                "break" -> {
                    val f = Rooms.innings(m, "f")
                    Panel(
                        "INNINGS BREAK", inningsLine(t, f), "Target ${f.runs + 1}",
                        label(t, 1 - f.team) + (if (m.rInt("limit") > 0) " chase it in ${m.rInt("limit")} balls." else " chase it."),
                        listOf("START THE CHASE" to { Cloud.roomUpdate(id, { Rooms.chase(it) }) }, "BACK" to onBack),
                    )
                }
                "done" -> {
                    val a = Rooms.innings(m, "f")
                    val b = Rooms.innings(m, "s")
                    val w = winnerOf(a, b)
                    Panel(
                        marginOf(t, a, b).uppercase().let { if (w == null) "NOBODY WON" else it },
                        if (w == null) "Tie." else label(t, w) + ".",
                        "${a.runs} to ${b.runs}",
                        inningsLine(t, a) + "\n" + inningsLine(t, b) + "\nLogged to the match history.",
                        listOf("BACK" to onBack),
                    )
                }
            }
        }
        if (m != null) Countdown(count, cdLabel, label(m.rTeams(), 0) + "  v  " + label(m.rTeams(), 1))
        if ((m == null || showing || status == "play") && count == 0) {
            BackPill(onBack, Modifier.align(Alignment.BottomStart))
            if (m != null && (showing || status == "play")) {
                LiveReactionsHost(
                    roomKey = "hand_$id",
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 12.dp, bottom = 10.dp)
                        .widthIn(max = 248.dp),
                )
            }
        }
    }
}

/** The wipe and the 3, 2, 1 between the lobby and the first ball (and again before the chase). */
@Composable
private fun Countdown(count: Int, label: String, teams: String) {
    var shown by remember { mutableIntStateOf(3) }
    if (count > 0) shown = count
    val pop = remember { Animatable(1f) }
    LaunchedEffect(count) {
        if (count > 0) { pop.snapTo(1.7f); pop.animateTo(1f, tween(520)) }
    }
    AnimatedVisibility(
        visible = count > 0,
        enter = slideInVertically(tween(320)) { it },
        exit = slideOutVertically(tween(380)) { -it },
    ) {
        Column(
            Modifier.fillMaxSize().background(Orange).pointerInput(Unit) { detectTapGestures { } }.statusBarsPadding().navigationBarsPadding().padding(18.dp),
        ) {
            BasicText(label, style = sans(800, 11.sp, Black, tracking = 1.4.sp))
            BasicText(teams, Modifier.padding(top = 6.dp), style = sans(900, 26.sp, Black, tracking = (-1).sp, line = 28.sp))
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                BasicText(
                    "$shown", Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value },
                    style = sans(900, 220.sp, Black, tracking = (-12).sp, line = 200.sp),
                )
            }
            BasicText("Throw on your own phone. Nothing shows until both have thrown.", style = sans(600, 13.sp, Black, line = 18.sp))
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * The whole match on one screen. The top half is the board, the same on every phone: the score, and the last
 * ball played out with both hands. The bottom half is yours: the throw pad if you are batting or bowling.
 */
@Composable
private fun RoomPlay(
    m: Map<String, Any?>,
    who: String,
    reveal: Boolean,
    pickingNow: Set<String> = emptySet(),
    onPick: (Int) -> Unit,
) {
    val t = m.rTeams()
    val bt = m.rInt("batTeam")
    val batter = Rooms.batter(m)
    val bowler = Rooms.bowler(m)
    val role = when (who) { batter -> "bat"; bowler -> "bowl"; else -> "watch" }
    val limit = m.rInt("limit")
    val balls = m.rInt("balls")
    val myPick = if (role == "bat") m.rInt("pickBat") else if (role == "bowl") m.rInt("pickBowl") else 0
    val oppName = if (role == "bat") bowler else batter
    val oppLocked = if (role == "bat") m.rInt("pickBowl") > 0 else if (role == "bowl") m.rInt("pickBat") > 0 else false
    val activePickers = pickingNow.filter { p ->
        p != who && ((p == batter && m.rInt("pickBat") == 0) || (p == bowler && m.rInt("pickBowl") == 0))
    }
    val thrown = (if (m.rInt("pickBat") > 0) 1 else 0) + (if (m.rInt("pickBowl") > 0) 1 else 0)
    val last = m.rStr("log").split(';').filter { it.isNotBlank() }.lastOrNull()?.split('|')
    val ballNo = m.rInt("ballNo")
    val lastBat = m.rInt("lastBat")
    val lastBowl = m.rInt("lastBowl")
    val out = m["lastOut"] == true
    val bg = remember(ballNo) { Hands.BY_NUMBER.getValue(lastBat.coerceIn(1, 6)).random() }
    val bwg = remember(ballNo) { Hands.BY_NUMBER.getValue(lastBowl.coerceIn(1, 6)).random() }
    val inning = m.rInt("inn")
    val done = m.rStr("status") != "play"
    Column(Modifier.fillMaxSize().background(Black)) {
        // the board
        Column(Modifier.weight(1.1f).fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                Column {
                    BasicText(
                        if (inning == 1) "FIRST INNINGS" else "THE CHASE",
                        style = sans(800, 10.sp, Orange, tracking = 1.4.sp),
                    )
                    BasicText(label(t, bt), style = sans(900, 26.sp, Paper, tracking = (-1).sp, line = 28.sp))
                    BasicText("v " + label(t, 1 - bt), style = sans(600, 13.sp, Mute))
                }
                Column(horizontalAlignment = Alignment.End) {
                    BasicText("${m.rInt("runs")}/${m.rInt("wkts")}", style = sans(900, 44.sp, Paper, tracking = (-2).sp, line = 44.sp))
                    val left = if (limit > 0) " · ${(limit - balls).coerceAtLeast(0)} LEFT" else ""
                    BasicText("BALL ${if (done) balls else balls + 1}$left", style = sans(700, 10.sp, Mute, tracking = 1.sp))
                    if (inning == 2) BasicText("NEED ${(m.rInt("f_runs") + 1 - m.rInt("runs")).coerceAtLeast(0)}", style = sans(800, 10.sp, Orange, tracking = 1.sp))
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                if (reveal && last != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Hand(bg, 96.dp, Paper)
                            BasicText("BAT $lastBat", style = sans(800, 11.sp, Paper.copy(alpha = 0.7f), tracking = 1.sp))
                            BasicText(last.getOrNull(2) ?: "", style = sans(700, 12.sp, Paper))
                        }
                        BasicText(
                            if (out) "OUT." else "+$lastBat",
                            style = sans(900, 56.sp, if (out) Orange else Paper, tracking = (-3).sp, line = 56.sp),
                        )
                        Column(horizontalAlignment = Alignment.End) {
                            Hand(bwg, 96.dp, Paper)
                            BasicText("BOWL $lastBowl", style = sans(800, 11.sp, Paper.copy(alpha = 0.7f), tracking = 1.sp))
                            BasicText(last.getOrNull(3) ?: "", style = sans(700, 12.sp, Paper))
                        }
                    }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BasicText(
                            when {
                                role == "watch" -> if (thrown == 0) "Nobody has thrown." else "$thrown of 2 thrown."
                                myPick > 0 -> "Locked."
                                else -> "Your throw."
                            },
                            style = sans(900, 32.sp, Paper, tracking = (-1.2).sp),
                        )
                        if (activePickers.isNotEmpty() && !reveal) {
                            val badgeText = when {
                                role == "watch" -> "${activePickers.joinToString(" & ")} PICKING NOW"
                                oppName in activePickers -> "$oppName IS PICKING NOW"
                                else -> ""
                            }
                            if (badgeText.isNotEmpty()) LiveBadge(badgeText)
                        }
                        BasicText(
                            when {
                                role == "watch" -> "$batter is batting, $bowler is bowling."
                                myPick > 0 -> "Waiting for $oppName."
                                oppLocked -> "$oppName has locked in. Nothing shows until you throw."
                                else -> "Nothing shows until both have thrown."
                            },
                            style = sans(500, 13.sp, Mute, line = 18.sp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.fillMaxWidth().height(3.dp).background(Paper))
        // your pad
        val pad = if (role == "bat") Orange else Black
        val ink = if (role == "bat") Black else Paper
        Column(
            Modifier.weight(1f).fillMaxWidth().background(pad).navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 64.dp),
        ) {
            BasicText(
                when (role) { "bat" -> "YOU ARE BATTING, v $bowler"; "bowl" -> "YOU ARE BOWLING, v $batter"; else -> "WATCHING" },
                style = sans(800, 10.sp, ink.copy(alpha = 0.65f), tracking = 1.4.sp),
            )
            Spacer(Modifier.height(10.dp))
            when {
                role == "watch" -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    BasicText("Your throws are for the other two.", style = sans(500, 13.sp, ink.copy(alpha = 0.6f)))
                }
                myPick > 0 && !reveal -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    BasicText("LOCKED", style = sans(900, 40.sp, ink, tracking = (-1.5).sp))
                }
                else -> ThrowGrid(
                    ink, if (role == "bat") Black else Orange,
                    Modifier.fillMaxWidth().weight(1f).graphicsLayer { alpha = if (reveal) 0.3f else 1f },
                    enabled = !reveal, onPick = onPick,
                )
            }
        }
    }
}
