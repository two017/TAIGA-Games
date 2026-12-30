package app.taiga.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.taiga.games.engine3d.OrbitCamera
import app.taiga.games.engine3d.Vec3
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

@Composable
fun PoolScoreboard(match: Pool3DRules.MatchState, balls: List<Pool3D.Ball>, note: String) {
    val activeUnderPlayer = match.winner == null && note.isNotEmpty() && note != "WATCHING" && !note.startsWith("SOFT BREAK")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        match.players.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEachIndexed { idx, p ->
                    val turn = p == match.currentPlayer && match.winner == null
                    val ink = if (turn) Brand.Orange else Brand.White
                    val align = when {
                        row.size == 1 -> Alignment.Start
                        idx == row.lastIndex -> Alignment.End
                        row.size == 3 && idx == 1 -> Alignment.CenterHorizontally
                        else -> Alignment.Start
                    }
                    val left = balls.filter { b ->
                        b.status == Pool3D.BallStatus.ON_TABLE && when (match.groups[p]) {
                            Pool3DRules.Group.SOLIDS -> b.id in 1..7
                            Pool3DRules.Group.STRIPES -> b.id in 9..15
                            else -> b.id in match.assignedBalls[p].orEmpty()
                        }
                    }.map { it.id }.sorted()
                    Column(horizontalAlignment = align) {
                        BasicText(p, style = brandType(900, 22.sp, ink), maxLines = 1)
                        BasicText(Pool3DRules.labelForPlayer(match, p), style = brandType(700, 11.sp, ink), maxLines = 1)
                        if (left.isNotEmpty()) BasicText(left.joinToString("  "), style = brandType(700, 11.sp, Brand.White), maxLines = 1)
                        if (activeUnderPlayer && turn) {
                            BasicText(note, style = brandType(700, 11.sp, Brand.Orange), maxLines = 1)
                        }
                    }
                }
            }
        }
        if (note.isNotEmpty() && !activeUnderPlayer) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                BasicText(note, style = brandType(700, 12.sp, Brand.Orange), maxLines = 1)
            }
        }
    }
}

class Jump(val from: Int, val to: Int, val arc: List<Vec3>, val camera: OrbitCamera, val distanceCm: Int, val heightMm: Int)

enum class ReplayKind(val title: String) {
    WIN("WINNING SHOT"),
    JUMP("JUMP SHOT"),
    BANK("BANK POT"),
    KICK("KICK SHOT"),
    COMBO("COMBO POT"),
    LONG("LONG POT"),
}

class SmartReplay(
    val kind: ReplayKind,
    val from: Int,
    val to: Int,
    val camera: OrbitCamera,
    val title: String,
    val subtitle: String,
    val arc: List<Vec3> = emptyList(),
)

/** The cue ball's flight, when it cleared another ball. */
fun findJump(res: Pool3D.ShotResult?): Jump? {
    if (res == null || res.clearedIds.isEmpty()) return null
    val cue = res.frames.mapNotNull { f -> f.firstOrNull { it.id == 0 } }
    if (cue.size != res.frames.size) return null
    val top = cue.indices.maxByOrNull { cue[it].z } ?: return null
    val rest = cue[0].z + 0.004f
    val from = (top downTo 0).firstOrNull { cue[it].z <= rest } ?: 0
    val to = (top until cue.size).firstOrNull { cue[it].z <= rest } ?: cue.lastIndex
    val a = cue[from]
    val b = cue[to]
    val dx = b.x - a.x
    val dy = b.y - a.y
    // Side on to the flight, so the arc reads like a broadcast replay
    val camera = OrbitCamera(
        yawRad = atan2(dx, -dy), pitchRad = 0.34f,
        distance = 1.1f + hypot(dx, dy) * 1.6f, target = Vec3((a.x + b.x) / 2f, (a.y + b.y) / 2f, 0.06f),
    )
    return Jump(from, to, (from..to).map { Vec3(cue[it].x, cue[it].y, cue[it].z) }, camera,
        (hypot(dx, dy) * 100).toInt(), ((cue[top].z - cue[0].z) * 1000).toInt())
}

/**
 * Picks the single highest-drama automatic slow-mo highlight from a shot:
 * winning shot -> jump -> bank pot -> kick shot -> combo pot -> long pot (>85 cm).
 */
fun findSmartReplay(
    res: Pool3D.ShotResult?,
    winnerName: String? = null,
): SmartReplay? {
    if (res == null || res.frames.size < 4) return null
    val lastIdx = res.frames.lastIndex
    val pottedObj = res.events.filterIsInstance<Pool3D.ShotEvent.Pocketed>().map { it.ballId }.filter { it != 0 }.distinct()
    val cueScratch = res.events.any { it is Pool3D.ShotEvent.Pocketed && it.ballId == 0 }
    val firstBallHitIdx = res.events.indexOfFirst { it is Pool3D.ShotEvent.BallHit }
    val firstCueRailIdx = res.events.indexOfFirst { it is Pool3D.ShotEvent.RailHit && it.ballId == 0 }
    val isKick = firstCueRailIdx in 0 until firstBallHitIdx && pottedObj.isNotEmpty() && !cueScratch

    fun ballPathLen(ballId: Int): Float {
        var total = 0f
        var prev: Pool3D.BallSnap? = null
        for (f in res.frames) {
            val b = f.firstOrNull { it.id == ballId } ?: continue
            if (prev != null && b.status == Pool3D.BallStatus.ON_TABLE) {
                total += hypot(b.x - prev.x, b.y - prev.y)
            }
            if (b.status != Pool3D.BallStatus.ON_TABLE) break
            prev = b
        }
        return total
    }

    fun focusClip(ballId: Int): Triple<Int, Int, OrbitCamera> {
        val frames = res.frames
        val startB = frames.first().firstOrNull { it.id == ballId }
        val firstMove = frames.indexOfFirst { f ->
            val b = f.firstOrNull { it.id == ballId }
            b != null && startB != null && hypot(b.x - startB.x, b.y - startB.y) > 0.015f
        }.coerceAtLeast(0)
        val dropIdx = frames.indexOfFirst { f ->
            f.firstOrNull { it.id == ballId }?.status == Pool3D.BallStatus.POCKETED
        }.takeIf { it >= 0 } ?: frames.lastIndex
        val endB = frames[dropIdx].firstOrNull { it.id == ballId } ?: startB
        val sx = startB?.x ?: 0f
        val sy = startB?.y ?: 0f
        val ex = endB?.x ?: 0f
        val ey = endB?.y ?: 0f
        val dist = hypot(ex - sx, ey - sy).coerceAtLeast(0.3f)
        val cam = OrbitCamera(
            yawRad = (-PI / 2.0).toFloat() + 0.25f,
            pitchRad = 0.88f,
            distance = (1.35f + dist * 0.95f).coerceIn(1.35f, 2.35f),
            target = Vec3((sx + ex) * 0.5f, (sy + ey) * 0.5f, 0.03f),
        )
        // Stop ~0.4s (24 frames) after the pot so highlights end crisply right after the action
        val endFrame = (dropIdx + 24).coerceAtMost(lastIdx)
        val startFrame = firstMove.coerceAtLeast((endFrame - 120).coerceAtLeast(0))
        return Triple(startFrame, endFrame, cam)
    }

    // 1. Winning shot
    if (!winnerName.isNullOrBlank() && pottedObj.isNotEmpty() && !cueScratch) {
        val (from, to, cam) = focusClip(pottedObj.last())
        return SmartReplay(ReplayKind.WIN, from, to, cam, "WINNING SHOT", "$winnerName · #${pottedObj.last()}")
    }

    // 2. Jump clearance
    val jump = findJump(res)
    if (jump != null) {
        val endFrame = (jump.to + 24).coerceAtMost(lastIdx)
        val startFrame = jump.from.coerceAtLeast((endFrame - 120).coerceAtLeast(0))
        return SmartReplay(
            ReplayKind.JUMP,
            startFrame,
            endFrame,
            jump.camera,
            "FLEW ${jump.distanceCm} CM",
            "PEAK ${jump.heightMm} MM",
            arc = jump.arc,
        )
    }

    if (pottedObj.isEmpty() || cueScratch) return null

    // 3. Bank pot (object ball hit a cushion before dropping)
    val bankBall = pottedObj.firstOrNull { id ->
        val rIdx = res.events.indexOfFirst { it is Pool3D.ShotEvent.RailHit && it.ballId == id }
        val pIdx = res.events.indexOfFirst { it is Pool3D.ShotEvent.Pocketed && it.ballId == id }
        rIdx >= 0 && pIdx > rIdx
    }
    if (bankBall != null) {
        val (from, to, cam) = focusClip(bankBall)
        return SmartReplay(ReplayKind.BANK, from, to, cam, "BANK POT", "BALL #$bankBall")
    }

    // 4. Kick shot (cue hit rail before first ball contact, then potted)
    if (isKick) {
        val (from, to, cam) = focusClip(pottedObj.first())
        return SmartReplay(ReplayKind.KICK, from, to, cam, "KICK SHOT", "BALL #${pottedObj.first()}")
    }

    // 5. Combo / carom pot (potted ball was not the first ball struck)
    val comboBall = pottedObj.firstOrNull { res.firstHitId != null && it != res.firstHitId }
    if (comboBall != null) {
        val (from, to, cam) = focusClip(comboBall)
        return SmartReplay(ReplayKind.COMBO, from, to, cam, "COMBO POT", "#${res.firstHitId} → #$comboBall")
    }

    // 6. Long pot (object ball traveled >= 85 cm before dropping)
    val longBall = pottedObj.maxByOrNull { ballPathLen(it) }
    val longDist = longBall?.let { ballPathLen(it) } ?: 0f
    if (longBall != null && longDist >= 0.85f) {
        val (from, to, cam) = focusClip(longBall)
        return SmartReplay(ReplayKind.LONG, from, to, cam, "LONG POT", "${(longDist * 100).toInt()} CM · #$longBall")
    }

    return null
}

@Composable
fun JumpOverlay(jump: Jump, cam: OrbitCamera) {
    Canvas(Modifier.fillMaxSize()) {
        fun at(v: Vec3) = cam.projectToScreen(v, size.width, size.height)?.let { Offset(it.first, it.second) }
        jump.arc.zipWithNext().forEach { (p, q) ->
            val a = at(p)
            val b = at(q)
            if (a != null && b != null) drawLine(Orange, a, b, 3.dp.toPx())
        }
        val a = at(jump.arc.first())
        val b = at(jump.arc.last())
        if (a != null && b != null) {
            drawLine(Paper, a, b, 1.5.dp.toPx())
            drawCircle(Paper, 4.dp.toPx(), a)
            drawCircle(Paper, 4.dp.toPx(), b)
        }
    }
    Column(
        Modifier
            .padding(start = 16.dp, top = 260.dp)
            .background(Brand.Black)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        BasicText("FLEW ${jump.distanceCm} CM", style = brandType(900, 18.sp, Brand.Orange))
        BasicText("PEAK ${jump.heightMm} MM", style = brandType(700, 11.sp, Brand.White))
    }
}

@Composable
fun SmartReplayOverlay(replay: SmartReplay, cam: OrbitCamera) {
    if (replay.arc.size >= 2) {
        Canvas(Modifier.fillMaxSize()) {
            fun at(v: Vec3) = cam.projectToScreen(v, size.width, size.height)?.let { Offset(it.first, it.second) }
            replay.arc.zipWithNext().forEach { (p, q) ->
                val a = at(p); val b = at(q)
                if (a != null && b != null) drawLine(Brand.Orange, a, b, 3.dp.toPx())
            }
            val a = at(replay.arc.first())
            val b = at(replay.arc.last())
            if (a != null && b != null) {
                drawLine(Brand.White, a, b, 1.5.dp.toPx())
                drawCircle(Brand.White, 4.dp.toPx(), a)
                drawCircle(Brand.White, 4.dp.toPx(), b)
            }
        }
    }
    Column(
        Modifier
            .padding(start = 16.dp, top = 250.dp)
            .background(Brand.Black)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        BasicText(replay.title, style = brandType(900, 18.sp, Brand.Orange))
        BasicText(replay.subtitle, style = brandType(700, 11.sp, Brand.White))
    }
}
