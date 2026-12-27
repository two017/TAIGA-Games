package app.taiga.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.taiga.games.engine3d.OrbitCamera
import app.taiga.games.engine3d.Vec3
import kotlin.math.hypot

@Composable
fun PoolScoreboard(match: Pool3DRules.MatchState, balls: List<Pool3D.Ball>, note: String) {
    val shape = RoundedCornerShape(14.dp)
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        match.players.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                row.forEach { p ->
                    val turn = p == match.currentPlayer && match.winner == null
                    val left = balls.filter { b ->
                        b.status == Pool3D.BallStatus.ON_TABLE && when (match.groups[p]) {
                            Pool3DRules.Group.SOLIDS -> b.id in 1..7
                            Pool3DRules.Group.STRIPES -> b.id in 9..15
                            else -> b.id in match.assignedBalls[p].orEmpty()
                        }
                    }.map { it.id }.sorted()
                    Column(
                        Modifier.weight(1f).clip(shape)
                            .background(Black.copy(alpha = if (turn) 0.88f else 0.6f))
                            .border(if (turn) 2.dp else 1.dp, if (turn) Orange else Paper.copy(alpha = 0.18f), shape)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        BasicText(p, style = sans(800, 12.sp, if (turn) Orange else Paper), maxLines = 1)
                        BasicText(Pool3DRules.labelForPlayer(match, p), style = geo(700, 10.sp, Paper), maxLines = 1)
                        if (left.isNotEmpty()) BasicText(left.joinToString(" "), style = geo(700, 9.sp, Paper.copy(alpha = 0.65f)), maxLines = 1)
                    }
                }
            }
        }
        if (note.isNotEmpty()) BasicText(note, style = geo(700, 10.sp, Paper, tracking = 0.6.sp))
    }
}

class Jump(val from: Int, val arc: List<Vec3>, val camera: OrbitCamera, val distanceCm: Int, val heightMm: Int)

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
        yawRad = kotlin.math.atan2(dx, -dy), pitchRad = 0.34f,
        distance = 1.1f + hypot(dx, dy) * 1.6f, target = Vec3((a.x + b.x) / 2f, (a.y + b.y) / 2f, 0.06f),
    )
    return Jump(from, (from..to).map { Vec3(cue[it].x, cue[it].y, cue[it].z) }, camera,
        (hypot(dx, dy) * 100).toInt(), ((cue[top].z - cue[0].z) * 1000).toInt())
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
    Column(Modifier.padding(start = 16.dp, top = 260.dp).background(Black.copy(alpha = 0.75f)).padding(10.dp)) {
        BasicText("FLEW ${jump.distanceCm} CM", style = sans(800, 20.sp, Orange))
        BasicText("PEAK ${jump.heightMm} MM", style = geo(700, 12.sp, Paper))
    }
}
