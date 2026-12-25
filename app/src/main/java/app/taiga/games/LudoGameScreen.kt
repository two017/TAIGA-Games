package app.taiga.games

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.random.Random

private val LUDO_COLORS = mapOf(
    "ARYR" to Color(0xFFFF3D00),
    "ARYK" to Color(0xFF1E88E5),
    "NIKK" to Color(0xFF2E9E6B),
    "AYUR" to Color(0xFFD4A017),
)

@Composable
fun LudoGameScreen(who: String, onlineReady: Boolean, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val haptic = LocalHapticFeedback.current
    var rules by remember { mutableStateOf(LudoRules.forPlayers(ORDER)) }
    var state by remember { mutableStateOf(LudoEngine.newGame(rules)) }
    var lastEvent by remember { mutableStateOf("Tap ROLL to begin.") }
    var cmdSeq by remember { mutableIntStateOf(0) }

    val legal = remember(state, rules) { LudoEngine.legalMoves(state, rules) }

    fun doRoll() {
        if (state.phase != LudoPhase.AWAIT_ROLL) return
        val value = Random.nextInt(1, 7)
        val cmd = LudoCommand.Roll(
            commandId = "r_${cmdSeq++}",
            playerId = state.currentPlayerId,
            value = value,
            expectedRevision = state.revision,
        )
        when (val res = LudoEngine.apply(state, cmd, rules)) {
            is LudoTransition.Accepted -> {
                state = res.state
                lastEvent = if (res.events.any { it is LudoEvent.NoLegalMove }) {
                    "Rolled $value — no legal move. Turn passed."
                } else {
                    "${cmd.playerId} rolled $value."
                }
                haptic.performHapticFeedback(Hx.tick)
            }
            is LudoTransition.Rejected -> {}
        }
    }

    fun doMove(tokenId: String) {
        if (state.phase != LudoPhase.AWAIT_MOVE || tokenId !in legal) return
        val cmd = LudoCommand.MoveToken(
            commandId = "m_${cmdSeq++}",
            playerId = state.currentPlayerId,
            tokenId = tokenId,
            expectedRevision = state.revision,
        )
        when (val res = LudoEngine.apply(state, cmd, rules)) {
            is LudoTransition.Accepted -> {
                state = res.state
                lastEvent = when {
                    res.events.any { it is LudoEvent.TokenCaptured } -> "${cmd.playerId} captured a token."
                    res.events.any { it is LudoEvent.TokenFinished } -> "${cmd.playerId} brought a token home."
                    else -> "${cmd.playerId} moved $tokenId."
                }
                haptic.performHapticFeedback(Hx.open)
            }
            is LudoTransition.Rejected -> {}
        }
    }

    Box(Modifier.fillMaxSize().background(Black).pointerInput(Unit) { detectTapGestures { } }) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(18.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                BasicText("LUDO", style = sans(800, 13.sp, Orange, tracking = 1.sp))
                Pill("BACK", Paper, Black, onTap = onBack)
            }
            Spacer(Modifier.height(10.dp))
            BasicText(
                if (state.phase == LudoPhase.COMPLETE) "Finished · ${state.placements.joinToString(" → ")}"
                else "${state.currentPlayerId} TO PLAY",
                style = sans(900, 24.sp, LUDO_COLORS[state.currentPlayerId] ?: Orange, tracking = (-0.8).sp),
            )
            BasicText(lastEvent, style = sans(500, 13.sp, Paper.copy(alpha = 0.72f)))
            Spacer(Modifier.height(14.dp))

            // 15x15 editorial Ludo board
            Canvas(
                Modifier.fillMaxWidth().aspectRatio(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF1A1A18))
                    .border(1.dp, Paper.copy(alpha = 0.2f), RoundedCornerShape(10.dp)),
            ) {
                val cell = size.width / 15f
                // Subtle grid
                for (i in 0..15) {
                    drawLine(Paper.copy(alpha = 0.08f), Offset(i * cell, 0f), Offset(i * cell, size.height), strokeWidth = 1f)
                    drawLine(Paper.copy(alpha = 0.08f), Offset(0f, i * cell), Offset(size.width, i * cell), strokeWidth = 1f)
                }
                // Draw player yards & home lanes
                state.players.forEach { pl ->
                    val pid = pl.id
                    val col = LUDO_COLORS[pid] ?: Orange
                    BoardLayout.yardCells(pid, rules).forEach { c ->
                        drawRect(col.copy(alpha = 0.22f), Offset(c.col * cell, c.row * cell), Size(cell, cell))
                    }
                    BoardLayout.homeLane(pid, rules).forEach { c ->
                        drawRect(col.copy(alpha = 0.30f), Offset(c.col * cell, c.row * cell), Size(cell, cell))
                    }
                }
                // Shared track
                BoardLayout.track.forEach { c ->
                    drawRect(Paper.copy(alpha = 0.05f), Offset(c.col * cell, c.row * cell), Size(cell, cell))
                }
                // Center finish
                drawRect(Orange.copy(alpha = 0.18f), Offset(6 * cell, 6 * cell), Size(3 * cell, 3 * cell))

                // Tokens
                state.players.forEach { pl ->
                    val col = LUDO_COLORS[pl.id] ?: Orange
                    pl.tokens.forEachIndexed { idx, tok ->
                        val cellPos = when (val pos = tok.position) {
                            TokenPosition.Yard -> BoardLayout.yardCells(pl.id, rules).getOrNull(idx)
                            is TokenPosition.Track -> {
                                val start = rules.startIndexByPlayer[pl.id] ?: 0
                                BoardLayout.track[(start + pos.progress) % BoardLayout.track.size]
                            }
                            is TokenPosition.Home -> BoardLayout.homeLane(pl.id, rules).getOrNull(pos.progress - 1)
                            TokenPosition.Finished -> BoardLayout.Cell(7, 7)
                        } ?: return@forEachIndexed
                        val cx = (cellPos.col + 0.5f) * cell
                        val cy = (cellPos.row + 0.5f) * cell
                        val isLegal = tok.id in legal && pl.id == state.currentPlayerId
                        if (isLegal) {
                            drawCircle(Paper, radius = cell * 0.44f, center = Offset(cx, cy))
                        }
                        drawCircle(col, radius = cell * 0.32f, center = Offset(cx, cy))
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.phase == LudoPhase.AWAIT_ROLL) {
                    Pill("ROLL DIE", Orange, Black) { doRoll() }
                } else if (state.phase == LudoPhase.AWAIT_MOVE) {
                    BasicText("DIE: ${state.die}", style = sans(900, 18.sp, Orange))
                    legal.forEach { tid ->
                        Pill(tid.uppercase(), Paper, Black) { doMove(tid) }
                    }
                }
                Spacer(Modifier.weight(1f))
                Pill("NEW", Paper, Black) {
                    state = LudoEngine.newGame(rules)
                    lastEvent = "Board reset."
                }
            }
        }
    }
}
