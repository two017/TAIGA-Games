package app.taiga.games

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.taiga.games.engine3d.BallRenderState
import app.taiga.games.engine3d.CameraRig
import app.taiga.games.engine3d.OrbitCamera
import app.taiga.games.engine3d.Pool3DGLView
import app.taiga.games.engine3d.Pool3DSceneState
import app.taiga.games.engine3d.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private enum class PoolMode(val label: String) {
    FREE("FREE"),
    EIGHT("8-BALL"),
    CUT("CUT"),
    NINE("9-BALL"),
    SNOOKER("SNOOKER"),
    ROTATION("ROTATION"),
    KILLER("KILLER"),
}

@Composable
fun Pool3DGameScreen(
    who: String,
    onlineReady: Boolean,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val canOnline = onlineReady && GamesCloud.available(ctx)

    var mode by remember { mutableStateOf(PoolMode.EIGHT) }
    var cutCount by remember { mutableIntStateOf(3) }
    var preset by remember { mutableStateOf(Pool3D.Preset.RACK) }

    var balls by remember { mutableStateOf(Pool3D.buildEightBallRack()) }
    var match by remember {
        mutableStateOf(
            Pool3DRules.startMatch(
                mode = Pool3DRules.GameMode.EIGHT_BALL,
                players = listOf(who, ORDER.firstOrNull { it != who } ?: "ARYK"),
            ),
        )
    }

    var aimYaw by remember { mutableDoubleStateOf(0.0) }
    var elevDeg by remember { mutableDoubleStateOf(6.0) }
    var tipX by remember { mutableDoubleStateOf(0.0) }
    var tipY by remember { mutableDoubleStateOf(0.0) }
    var powerFrac by remember { mutableFloatStateOf(0.62f) }
    var cuePull by remember { mutableFloatStateOf(0f) }
    var cueStrikeAnim by remember { mutableFloatStateOf(0f) } // negative = forward follow-through
    var cueAlpha by remember { mutableFloatStateOf(1f) }
    var striking by remember { mutableStateOf(false) }

    var camMode by remember { mutableStateOf(CameraRig.Mode.FOLLOW) }
    var camYawOffset by remember { mutableFloatStateOf(0f) }
    var camPitch by remember { mutableFloatStateOf(0.56f) }
    var camDist by remember { mutableFloatStateOf(1.88f) }
    val rig = remember { CameraRig(OrbitCamera(yawRad = PI.toFloat(), pitchRad = 0.56f, distance = 1.88f)) }
    var activeCam by remember { mutableStateOf(rig.current) }

    var simResult by remember { mutableStateOf<Pool3D.ShotResult?>(null) }
    var simFloatFrame by remember { mutableFloatStateOf(0f) }
    var shooting by remember { mutableStateOf(false) }
    var isReplay by remember { mutableStateOf(false) }
    var replayPaused by remember { mutableStateOf(false) }
    var replaySpeed by remember { mutableFloatStateOf(0.65f) }
    var audioMuted by remember { mutableStateOf(PoolAudio.muted) }
    var lastShot by remember { mutableStateOf<Pool3D.ShotInput?>(null) }
    var lastShotPreBalls by remember { mutableStateOf<List<Pool3D.Ball>>(emptyList()) }
    var shotBaseYaw by remember { mutableFloatStateOf(PI.toFloat()) }
    var draggingBall by remember { mutableStateOf(false) }
    var viewportAspect by remember { mutableFloatStateOf(0.46f) }

    var showOnline by remember { mutableStateOf(canOnline) }
    var onlineGames by remember { mutableStateOf<List<Pool3DOnlineGame>>(emptyList()) }
    var onlineTourneys by remember { mutableStateOf<List<Pool3DTourney>>(emptyList()) }
    var activeOnlineId by remember { mutableStateOf<String?>(null) }
    var createMode by remember { mutableStateOf(Pool3DRules.GameMode.EIGHT_BALL) }
    var createPlayers by remember { mutableStateOf(setOf(who, EXTENDED_PLAYERS.firstOrNull { it != who } ?: "ARYK")) }
    val activeOnline = onlineGames.firstOrNull { it.id == activeOnlineId }
    var lastPlayedSeq by remember(activeOnlineId) { mutableIntStateOf(0) }
    var directorEvents by remember { mutableStateOf<List<CameraRig.DirectorEvent>>(emptyList()) }
    var autoTimeScale by remember { mutableFloatStateOf(1f) }

    fun buildDirectorEvents(res: Pool3D.ShotResult): List<CameraRig.DirectorEvent> {
        val out = mutableListOf<CameraRig.DirectorEvent>()
        val frames = res.frames
        if (frames.isEmpty()) return out
        val seenPocket = mutableSetOf<Int>()
        val seenOff = mutableSetOf<Int>()
        val seenClear = mutableSetOf<Int>()
        val clearedTargets = res.clearedIds
        val rCue = Pool3D.BALL_R.toFloat()
        for (i in 1 until frames.size) {
            val prev = frames[i - 1].associateBy { it.id }
            val cur = frames[i]
            val cue = cur.firstOrNull { it.id == 0 }
            cur.forEach { b ->
                val pb = prev[b.id] ?: return@forEach
                if (b.status == Pool3D.BallStatus.POCKETED && pb.status == Pool3D.BallStatus.ON_TABLE && seenPocket.add(b.id)) {
                    out.add(
                        CameraRig.DirectorEvent(
                            frameIdx = i,
                            ballId = b.id,
                            kind = if (b.id == 0) CameraRig.DirectorEventKind.SCRATCH else CameraRig.DirectorEventKind.POCKET,
                            x = pb.x,
                            y = pb.y,
                        ),
                    )
                }
                if (b.status == Pool3D.BallStatus.OFF_TABLE && pb.status == Pool3D.BallStatus.ON_TABLE && seenOff.add(b.id)) {
                    out.add(
                        CameraRig.DirectorEvent(
                            frameIdx = i,
                            ballId = b.id,
                            kind = if (b.id == 0) CameraRig.DirectorEventKind.SCRATCH else CameraRig.DirectorEventKind.OFF_TABLE,
                            x = pb.x,
                            y = pb.y,
                        ),
                    )
                }
                if (cue != null && b.id in clearedTargets && b.id !in seenClear) {
                    val dXY = hypot(cue.x - b.x, cue.y - b.y)
                    if (dXY < rCue * 1.9f && (cue.z - b.z) > rCue * 1.4f && seenClear.add(b.id)) {
                        out.add(CameraRig.DirectorEvent(i, 0, CameraRig.DirectorEventKind.CLEAR, cue.x, cue.y))
                    }
                }
            }
        }
        return out
    }

    DisposableEffect(showOnline, canOnline) {
        val stop = if (canOnline) {
            GamesCloud.listenCollection(GamesCloud.COL_POOL3D) { docs ->
                onlineGames = docs.mapNotNull { (id, d) -> pool3dOnlineFrom(id, d) }
                    .sortedByDescending { it.updatedAt }
                onlineTourneys = docs.mapNotNull { (id, d) -> pool3dTourneyFrom(id, d) }
                    .sortedByDescending { it.updatedAt }
            }
        } else ({})
        onDispose { stop() }
    }

    LaunchedEffect(activeOnline?.lastShot?.shotNumber, activeOnline?.id) {
        val og = activeOnline ?: return@LaunchedEffect
        val ls = og.lastShot
        val bR = Pool3DRules.ballRadiusFor(og.match.mode)
        val pR = Pool3DRules.pocketRadiusFor(og.match.mode)
        if (ls != null && ls.shotNumber > lastPlayedSeq && !shooting) {
            lastPlayedSeq = ls.shotNumber
            val pre = ls.preBalls.ifEmpty { og.balls }
            lastShotPreBalls = pre
            val input = ls.toShotInput()
            lastShot = input
            val res = Pool3D.simulate(pre, input, ballR = bR, pocketR = pR)
            simResult = res
            directorEvents = buildDirectorEvents(res)
            autoTimeScale = 1f
            simFloatFrame = 0f
            shotBaseYaw = (ls.aimYaw + PI).toFloat()
            aimYaw = ls.aimYaw
            isReplay = true
            shooting = true
        } else if (!shooting) {
            balls = og.balls
            match = og.match
        }
    }

    fun ruleModeFor(m: PoolMode): Pool3DRules.GameMode = when (m) {
        PoolMode.FREE, PoolMode.EIGHT -> Pool3DRules.GameMode.EIGHT_BALL
        PoolMode.CUT -> Pool3DRules.GameMode.CUTTHROAT
        PoolMode.NINE -> Pool3DRules.GameMode.NINE_BALL
        PoolMode.SNOOKER -> Pool3DRules.GameMode.SNOOKER
        PoolMode.ROTATION -> Pool3DRules.GameMode.ROTATION
        PoolMode.KILLER -> Pool3DRules.GameMode.KILLER
    }

    val activeMatchMode = activeOnline?.match?.mode ?: ruleModeFor(mode)
    val isSnookerMode = activeMatchMode == Pool3DRules.GameMode.SNOOKER
    val activeBallR = Pool3DRules.ballRadiusFor(activeMatchMode)
    val activePocketR = Pool3DRules.pocketRadiusFor(activeMatchMode)

    fun startLocalReset(newMode: PoolMode, newPreset: Pool3D.Preset = Pool3D.Preset.RACK, playersCut: Int = cutCount) {
        activeOnlineId = null
        shooting = false
        striking = false
        isReplay = false
        simResult = null
        directorEvents = emptyList()
        autoTimeScale = 1f
        cuePull = 0f
        cueStrikeAnim = 0f
        cueAlpha = 1f
        draggingBall = false
        mode = newMode
        preset = newPreset
        val rm = ruleModeFor(newMode)
        val pList = if (newMode == PoolMode.CUT || newMode == PoolMode.KILLER || newMode == PoolMode.ROTATION) {
            (listOf(who) + EXTENDED_PLAYERS.filter { it != who }).take(playersCut.coerceIn(2, 5))
        } else {
            listOf(who, ORDER.firstOrNull { it != who } ?: "ARYK")
        }
        val nextMatch = Pool3DRules.startMatch(mode = rm, players = pList)
        match = nextMatch
        balls = if (newMode == PoolMode.FREE) Pool3D.presetBalls(newPreset) else Pool3DRules.startingBallsFor(nextMatch)
        camYawOffset = 0f
        haptic.performHapticFeedback(Hx.tick)
    }

    val cueConstraint = remember(balls, aimYaw, activeBallR, tipY) { Pool3D.cueConstraint(balls, aimYaw, activeBallR, tipY) }
    val effectiveElevDeg = elevDeg.coerceIn(cueConstraint.minElevationDeg, 75.0)
    val effectiveTipY = tipY.coerceIn(cueConstraint.minTipY, 0.75)

    fun fireShot(power: Float) {
        if (shooting || striking) return
        if (balls.none { it.id == 0 && it.status == Pool3D.BallStatus.ON_TABLE }) return
        val og = activeOnline
        if (og != null) {
            if (og.match.currentPlayer != who || og.match.winner != null || og.match.pendingGroupPicker != null) return
        } else if (mode != PoolMode.FREE && (match.winner != null || match.pendingGroupPicker != null)) {
            return
        }
        val shot = Pool3D.ShotInput(
            aimYaw = aimYaw,
            elevationDeg = effectiveElevDeg,
            tipX = tipX,
            tipY = effectiveTipY,
            power = power.coerceIn(0.05f, 1f).toDouble(),
        )
        val pre = balls
        lastShotPreBalls = pre
        lastShot = shot
        shotBaseYaw = (aimYaw + PI).toFloat()
        val res = Pool3D.simulate(pre, shot, ballR = activeBallR, pocketR = activePocketR)
        simResult = res
        directorEvents = buildDirectorEvents(res)
        autoTimeScale = 1f
        simFloatFrame = 0f
        isReplay = false
        striking = true
        draggingBall = false
        haptic.performHapticFeedback(Hx.open)
        PoolAudio.playStrike(power)

        if (og != null && canOnline) {
            val (nextMatch, nextBalls) = Pool3DRules.evaluateShot(og.match, res)
            val updated = applyOnlineShot(og, who, pre, shot, res, nextMatch, nextBalls)
            lastPlayedSeq = updated.lastShot?.shotNumber ?: (lastPlayedSeq + 1)
            GamesCloud.setDocument(GamesCloud.COL_POOL3D, og.id, pool3dOnlineToMap(updated))
            // Advance any tournament bracket waiting on this match!
            val w = nextMatch.winner
            if (w != null) {
                onlineTourneys.filter { t -> t.fixtures.any { it.matchId == og.id && it.winner.isBlank() } }.forEach { t ->
                    val nextT = pool3dTourneySyncResult(t, og.id, w)
                    GamesCloud.setDocument(GamesCloud.COL_POOL3D, t.id, pool3dTourneyToMap(nextT))
                }
            }
        }
    }

    // Crisp cue strike pullback -> forward snap follow-through before ball playback
    LaunchedEffect(striking) {
        if (!striking) return@LaunchedEffect
        val startPull = cuePull.coerceAtLeast(powerFrac * 0.7f)
        var t = 0f
        var prev = 0L
        while (t < 0.22f) {
            withFrameNanos { ns ->
                if (prev == 0L) prev = ns
                t += ((ns - prev) / 1e9f).coerceIn(0f, 0.04f)
                prev = ns
                val k = (t / 0.22f).coerceIn(0f, 1f)
                // Rapidly thrust forward past 0 to -0.14 follow-through
                cueStrikeAnim = startPull * (1f - k * k) - 0.14f * k
                cueAlpha = if (k > 0.72f) 1f - ((k - 0.72f) / 0.28f) else 1f
            }
        }
        striking = false
        shooting = true
        cuePull = 0f
        cueStrikeAnim = 0f
    }

    // Smooth playback of 300 Hz simulation frames (stride=5 => 60fps real-time; variable speed during replay)
    LaunchedEffect(shooting, simResult, isReplay) {
        val res = simResult ?: return@LaunchedEffect
        if (!shooting) return@LaunchedEffect
        var prev = 0L
        var lastSoundIdx = -1
        var pocketedSeen = res.frames.firstOrNull()?.count { it.status == Pool3D.BallStatus.POCKETED } ?: 0
        while (shooting && simFloatFrame < res.frames.size - 1) {
            withFrameNanos { ns ->
                if (prev == 0L) prev = ns
                val dt = ((ns - prev) / 1e9f).coerceIn(0f, 0.05f)
                prev = ns
                if (!isReplay || !replayPaused) {
                    val speedScale = (if (isReplay) replaySpeed else 1.0f) * autoTimeScale
                    simFloatFrame = (simFloatFrame + dt * 60f * speedScale).coerceAtMost((res.frames.size - 1).toFloat())
                }
                val idx = simFloatFrame.roundToInt().coerceIn(0, res.frames.size - 1)
                if (idx > lastSoundIdx && idx > 0) {
                    val curF = res.frames[idx]
                    val pkt = curF.count { it.status == Pool3D.BallStatus.POCKETED }
                    if (pkt > pocketedSeen) {
                        pocketedSeen = pkt
                        PoolAudio.playPocket()
                    }
                    lastSoundIdx = idx
                }
            }
        }
        val activeState = activeOnline?.match ?: match
        if (!isReplay) {
            val nextPair = if (mode != PoolMode.FREE || activeOnline != null) {
                Pool3DRules.evaluateShot(activeState, res)
            } else {
                activeState to res.finalBalls
            }
            if (activeOnline == null) {
                match = nextPair.first
            }
            balls = nextPair.second
        }
        shooting = false
        isReplay = false
        replayPaused = false
        autoTimeScale = 1f
        cuePull = 0f
        cueAlpha = 1f
    }

    val curFrameIdx = if (simResult != null && simResult!!.frames.isNotEmpty()) {
        simFloatFrame.roundToInt().coerceIn(0, simResult!!.frames.size - 1)
    } else 0

    val renderBalls: List<BallRenderState> = remember(shooting, simResult, curFrameIdx, balls) {
        val res = simResult
        if (shooting && res != null && res.frames.isNotEmpty()) {
            res.frames[curFrameIdx]
                .filter { it.status == Pool3D.BallStatus.ON_TABLE }
                .map { BallRenderState(it.id, it.x, it.y, it.z, it.qx, it.qy, it.qz, it.qw) }
        } else {
            balls.filter { it.status == Pool3D.BallStatus.ON_TABLE }
                .map {
                    BallRenderState(
                        it.id,
                        it.x.toFloat(), it.y.toFloat(), it.z.toFloat(),
                        it.qx.toFloat(), it.qy.toFloat(), it.qz.toFloat(), it.qw.toFloat(),
                    )
                }
        }
    }

    val activeMatch = activeOnline?.match ?: match
    val isSpectator = activeOnline != null && who !in activeOnline.match.players
    val myTurn = activeOnline == null || (!isSpectator && activeOnline.match.currentPlayer == who)
    val ballInHandActive = !shooting && !striking && !isSpectator && myTurn && mode != PoolMode.FREE && activeMatch.ballInHand
    val kitchenOnly = activeMatch.kitchenOnly
    val cueRender = renderBalls.firstOrNull { it.id == 0 }

    LaunchedEffect(ballInHandActive) {
        if (!ballInHandActive) draggingBall = false
    }

    // Clear stale spin/pull state cleanly when turn switches (drops previous player's setup)
    LaunchedEffect(activeMatch.currentPlayer, activeMatch.shotCount) {
        tipX = 0.0
        tipY = 0.0
        cuePull = 0f
        camYawOffset = 0f
    }

    // Continuous smooth camera director driven by CameraRig.directActionShot (60fps damping)
    LaunchedEffect(Unit) {
        var prev = 0L
        while (true) {
            withFrameNanos { ns ->
                if (prev == 0L) prev = ns
                val dt = ((ns - prev) / 1e9f).coerceIn(0f, 0.05f)
                prev = ns
                // Keep camera rock-steady while dragging the cue ball so the table never shifts under the finger
                if (draggingBall) return@withFrameNanos
                val res = simResult
                val desired = when {
                    camMode == CameraRig.Mode.TOP -> OrbitCamera(
                        yawRad = (-PI / 2.0).toFloat(),
                        pitchRad = 1.49f,
                        distance = 2.08f,
                        target = Vec3(0f, 0f, 0.02f),
                    )
                    shooting && camMode == CameraRig.Mode.FOLLOW && res != null && res.frames.isNotEmpty() -> {
                        val idx = simFloatFrame.roundToInt().coerceIn(0, res.frames.size - 1)
                        val prevIdx = (idx - 1).coerceAtLeast(0)
                        val curF = res.frames[idx]
                        val prevMap = res.frames[prevIdx].associateBy { it.id }
                        val posMap = HashMap<Int, Vec3>(curF.size)
                        val speedMap = HashMap<Int, Float>(curF.size)
                        curF.forEach { b ->
                            if (b.status == Pool3D.BallStatus.ON_TABLE) {
                                posMap[b.id] = Vec3(b.x, b.y, b.z)
                                val pb = prevMap[b.id]
                                speedMap[b.id] = if (pb != null) hypot(b.x - pb.x, b.y - pb.y) * 60f else 0f
                            }
                        }
                        val prog = idx.toFloat() / (res.frames.size - 1).coerceAtLeast(1)
                        val directed = CameraRig.directActionShot(
                            events = directorEvents,
                            curFrameIdx = idx,
                            positionsById = posMap,
                            speedsById = speedMap,
                            baseYawRad = shotBaseYaw + camYawOffset,
                            isReplay = isReplay,
                            replayProgress = prog,
                            tableHalfW = Pool3D.HALF_W.toFloat(),
                            tableHalfH = Pool3D.HALF_H.toFloat(),
                        )
                        autoTimeScale = directed.timeScale
                        directed.camera
                    }
                    else -> {
                        autoTimeScale = 1f
                        val cb = balls.firstOrNull { it.id == 0 && it.status == Pool3D.BallStatus.ON_TABLE }
                        if (cb != null && !isSpectator && !shooting) {
                            val fx = cos(aimYaw)
                            val fy = sin(aimYaw)
                            var bestT = 1.65
                            var hitBall: Pool3D.Ball? = null
                            balls.forEach { b ->
                                if (b.id == 0 || b.status != Pool3D.BallStatus.ON_TABLE) return@forEach
                                val dx = b.x - cb.x
                                val dy = b.y - cb.y
                                val proj = dx * fx + dy * fy
                                if (proj <= 0.0) return@forEach
                                val perp2 = (dx * dx + dy * dy) - proj * proj
                                val minD = activeBallR * 2.0
                                if (perp2 < minD * minD) {
                                    val t = proj - sqrt(minD * minD - perp2)
                                    if (t in 0.0..bestT) {
                                        bestT = t
                                        hitBall = b
                                    }
                                }
                            }
                            val targetPos = hitBall?.let { Vec3(it.x.toFloat(), it.y.toFloat(), it.z.toFloat()) }
                            val pocketPos = hitBall?.let { hb ->
                                val gx = cb.x + fx * bestT
                                val gy = cb.y + fy * bestT
                                val nx = hb.x - gx
                                val ny = hb.y - gy
                                val nLen = hypot(nx, ny).coerceAtLeast(1e-6)
                                val ox = nx / nLen
                                val oy = ny / nLen
                                // Pick the pocket best aligned with the object ball's departure direction
                                Pool3D.POCKETS
                                    .map { (px, py) ->
                                        val pdx = px - hb.x
                                        val pdy = py - hb.y
                                        val pLen = hypot(pdx, pdy).coerceAtLeast(1e-6)
                                        val align = (pdx * ox + pdy * oy) / pLen
                                        Triple(px, py, align)
                                    }
                                    .filter { it.third > 0.72 }
                                    .maxByOrNull { it.third }
                                    ?.let { Vec3(it.first.toFloat(), it.second.toFloat(), 0.02f) }
                            }
                            CameraRig.computeAimShot(
                                cuePos = Vec3(cb.x.toFloat(), cb.y.toFloat(), cb.z.toFloat()),
                                aimYawRad = aimYaw.toFloat(),
                                targetPos = targetPos,
                                pocketPos = pocketPos,
                                yawOffsetRad = camYawOffset,
                                pitchRad = camPitch,
                                userDistScale = camDist / 1.88f,
                                tableHalfW = Pool3D.HALF_W.toFloat(),
                                tableHalfH = Pool3D.HALF_H.toFloat(),
                                viewportAspect = viewportAspect,
                            )
                        } else {
                            OrbitCamera(
                                yawRad = (-PI / 2.0).toFloat() + camYawOffset,
                                pitchRad = camPitch,
                                distance = camDist,
                                target = Vec3(0f, 0f, 0.03f),
                            )
                        }
                    }
                }
                val resp = when {
                    camMode == CameraRig.Mode.TOP -> 7.0f
                    shooting -> 4.6f
                    else -> 4.4f
                }
                activeCam = rig.update(desired, dt, resp)
            }
        }
    }

    val aimGuide = remember(cueRender, aimYaw, renderBalls, effectiveTipY, activeBallR) {
        if (cueRender == null) null else {
            val fx = cos(aimYaw)
            val fy = sin(aimYaw)
            var bestT = 1.6
            var hitBall: BallRenderState? = null
            renderBalls.forEach { b ->
                if (b.id == 0) return@forEach
                val dx = b.x - cueRender.x
                val dy = b.y - cueRender.y
                val proj = dx * fx + dy * fy
                if (proj <= 0.0) return@forEach
                val perp2 = (dx * dx + dy * dy) - proj * proj
                val minD = activeBallR * 2.0
                if (perp2 < minD * minD) {
                    val t = proj - sqrt(minD * minD - perp2)
                    if (t in 0.0..bestT) {
                        bestT = t
                        hitBall = b
                    }
                }
            }
            val maxTx = if (fx > 1e-4) (Pool3D.HALF_W - activeBallR - cueRender.x) / fx
            else if (fx < -1e-4) (-Pool3D.HALF_W + activeBallR - cueRender.x) / fx else 9.0
            val maxTy = if (fy > 1e-4) (Pool3D.HALF_H - activeBallR - cueRender.y) / fy
            else if (fy < -1e-4) (-Pool3D.HALF_H + activeBallR - cueRender.y) / fy else 9.0
            val railT = minOf(maxTx, maxTy).coerceAtLeast(0.05)
            val hitIsRail = railT < bestT
            val t = if (hitIsRail) railT else bestT.coerceAtLeast(0.05)
            val gx = cueRender.x + fx * t
            val gy = cueRender.y + fy * t

            var objEx = 0.0; var objEy = 0.0; var hasObj = false
            var defEx = 0.0; var defEy = 0.0; var hasDef = false
            val hb = if (!hitIsRail) hitBall else null
            if (hb != null) {
                val nx = hb.x - gx
                val ny = hb.y - gy
                val nLen = hypot(nx, ny).coerceAtLeast(1e-6)
                val ox = nx / nLen
                val oy = ny / nLen
                val oLen = 0.34
                objEx = (gx + ox * oLen).coerceIn(-Pool3D.HALF_W, Pool3D.HALF_W)
                objEy = (gy + oy * oLen).coerceIn(-Pool3D.HALF_H, Pool3D.HALF_H)
                hasObj = true

                // Tangent 90-degree rule, gently biased forward/back by follow/draw input
                var tx = -oy
                var ty = ox
                if (tx * fx + ty * fy < 0.0) { tx = -tx; ty = -ty }
                val bias = (effectiveTipY * 0.45).coerceIn(-0.4, 0.4)
                val dx = tx + ox * bias
                val dy = ty + oy * bias
                val dLen = hypot(dx, dy).coerceAtLeast(1e-6)
                defEx = (gx + (dx / dLen) * 0.24).coerceIn(-Pool3D.HALF_W, Pool3D.HALF_W)
                defEy = (gy + (dy / dLen) * 0.24).coerceIn(-Pool3D.HALF_H, Pool3D.HALF_H)
                hasDef = true
            }
            listOf(gx.toFloat(), gy.toFloat(), objEx.toFloat(), objEy.toFloat(), if (hasObj) 1f else 0f, defEx.toFloat(), defEy.toFloat(), if (hasDef) 1f else 0f)
        }
    }

    val scene = Pool3DSceneState(
        halfW = Pool3D.HALF_W.toFloat(),
        halfH = Pool3D.HALF_H.toFloat(),
        ballR = activeBallR.toFloat(),
        railTopZ = Pool3D.RAIL_TOP_Z.toFloat(),
        pocketR = activePocketR.toFloat(),
        balls = renderBalls,
        camera = activeCam,
        aimYaw = aimYaw.toFloat(),
        elevRad = Math.toRadians(effectiveElevDeg).toFloat(),
        tipX = tipX.toFloat(),
        tipY = effectiveTipY.toFloat(),
        powerFrac = powerFrac,
        cuePullback = if (striking) cueStrikeAnim else cuePull,
        cueAlpha = if (striking) cueAlpha else 1f,
        showCue = (!shooting && !isSpectator && myTurn && cueRender != null) || striking,
        ballInHand = ballInHandActive,
        kitchenOnly = kitchenOnly,
        aimEndX = aimGuide?.get(0) ?: 0f,
        aimEndY = aimGuide?.get(1) ?: 0f,
        hasAimEnd = aimGuide != null && !shooting && !striking && myTurn && !isSpectator,
        objEndX = aimGuide?.get(2) ?: 0f,
        objEndY = aimGuide?.get(3) ?: 0f,
        hasObjPath = aimGuide != null && aimGuide[4] > 0.5f && !shooting && !striking && myTurn && !isSpectator,
        cueDeflectX = aimGuide?.get(5) ?: 0f,
        cueDeflectY = aimGuide?.get(6) ?: 0f,
        hasCueDeflect = aimGuide != null && aimGuide[7] > 0.5f && !shooting && !striking && myTurn && !isSpectator,
        tableCallText = if (mode == PoolMode.FREE && activeOnline == null) "" else activeMatch.lastCall,
        tableCallIsFoul = activeMatch.lastFoul,
        isSnooker = isSnookerMode,
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(Black)
            .onSizeChanged { sz ->
                if (sz.height > 1) viewportAspect = (sz.width.toFloat() / sz.height.toFloat()).coerceIn(0.35f, 2.2f)
            },
    ) {
        Pool3DGLView(
            scene = scene,
            modifier = Modifier.fillMaxSize(),
            onOrbit = { dYaw, dPitch ->
                if (camMode == CameraRig.Mode.TOP) camMode = CameraRig.Mode.FOLLOW
                if (!shooting && !striking && cueRender != null && !isSpectator && abs(dYaw) > 0f) {
                    aimYaw += dYaw.toDouble()
                } else {
                    camYawOffset += dYaw
                }
                camPitch = (camPitch + dPitch).coerceIn(0.22f, 1.45f)
            },
            onZoom = { scale ->
                camDist = (camDist * scale).coerceIn(0.95f, 4.6f)
            },
            onDragCueBall = { x, y ->
                if (!ballInHandActive) return@Pool3DGLView
                val minX = -Pool3D.HALF_W + activeBallR
                val maxX = when {
                    kitchenOnly && isSnookerMode -> Pool3D.SNOOKER_HEAD_X
                    kitchenOnly -> -Pool3D.HALF_W * 0.5 - activeBallR
                    else -> Pool3D.HALF_W - activeBallR
                }
                val minY = -Pool3D.HALF_H + activeBallR
                val maxY = Pool3D.HALF_H - activeBallR
                var cx = x.coerceIn(minX, maxX)
                var cy = y.coerceIn(minY, maxY)
                if (kitchenOnly && isSnookerMode) {
                    val dxD = cx - Pool3D.SNOOKER_HEAD_X
                    val distD = hypot(dxD, cy)
                    if (distD > Pool3D.D_RADIUS) {
                        val s = Pool3D.D_RADIUS / distD
                        cx = (Pool3D.SNOOKER_HEAD_X + dxD * s).coerceIn(minX, maxX)
                        cy = (cy * s).coerceIn(minY, maxY)
                    }
                }
                val minSep = activeBallR * 2.04
                val others = balls.filter { it.id != 0 && it.status == Pool3D.BallStatus.ON_TABLE }
                // Slide smoothly around nearby object balls instead of freezing the cue ball in place
                for (pass in 0 until 2) {
                    for (o in others) {
                        val dx = cx - o.x
                        val dy = cy - o.y
                        val d = hypot(dx, dy)
                        if (d < minSep) {
                            val nx = if (d > 1e-6) dx / d else 1.0
                            val ny = if (d > 1e-6) dy / d else 0.0
                            cx = (o.x + nx * minSep).coerceIn(minX, maxX)
                            cy = (o.y + ny * minSep).coerceIn(minY, maxY)
                        }
                    }
                }
                if (kitchenOnly && isSnookerMode && !Pool3D.isInSnookerD(cx, cy)) return@Pool3DGLView
                val blocked = others.any { hypot(it.x - cx, it.y - cy) < activeBallR * 2.01 }
                if (!blocked) {
                    balls = balls.map { if (it.id == 0) it.copy(x = cx, y = cy, z = activeBallR) else it }
                }
            },
            onDraggingCueChanged = { draggingBall = it },
        )

        // Top HUD
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Pill("BACK", Paper, Black, onTap = onBack)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (lastShot != null && !shooting && !striking) {
                        Pill("REPLAY", Paper, Black) {
                            val pre = lastShotPreBalls.ifEmpty { balls }
                            val sh = lastShot ?: return@Pill
                            val res = Pool3D.simulate(pre, sh, ballR = activeBallR, pocketR = activePocketR)
                            simResult = res
                            directorEvents = buildDirectorEvents(res)
                            autoTimeScale = 1f
                            simFloatFrame = 0f
                            camYawOffset = 0f
                            isReplay = true
                            shooting = true
                        }
                    }
                    val nextCam = when (camMode) {
                        CameraRig.Mode.FOLLOW -> CameraRig.Mode.ORBIT
                        CameraRig.Mode.ORBIT -> CameraRig.Mode.TOP
                        CameraRig.Mode.TOP -> CameraRig.Mode.FOLLOW
                    }
                    Pill(camMode.label, if (camMode == CameraRig.Mode.FOLLOW) Orange else Paper, Black) {
                        camMode = nextCam
                        camYawOffset = 0f
                    }
                    Pill(if (audioMuted) "MUTE" else "SFX", if (audioMuted) Black else Paper, if (audioMuted) Paper else Black) {
                        audioMuted = !audioMuted
                        PoolAudio.muted = audioMuted
                    }
                    if (canOnline) {
                        Pill("ONLINE", if (activeOnline != null) Orange else Paper, Black) { showOnline = !showOnline }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PoolMode.entries.forEach { m ->
                    val on = activeOnline == null && mode == m
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (on) Orange else Black.copy(alpha = 0.72f))
                            .border(1.dp, if (on) Orange else Paper.copy(alpha = 0.25f), RoundedCornerShape(50))
                            .pointerInput(m) { detectTapGestures { startLocalReset(m) } }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        BasicText(m.label, style = sans(800, 10.sp, if (on) Black else Paper, tracking = 0.8.sp))
                    }
                }
                if (activeOnline == null && (mode == PoolMode.CUT || mode == PoolMode.KILLER || mode == PoolMode.ROTATION)) {
                    (2..5).forEach { n ->
                        val on = cutCount == n
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (on) Paper else Black.copy(alpha = 0.72f))
                                .pointerInput(n, mode) { detectTapGestures { cutCount = n; startLocalReset(mode, playersCut = n) } }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) { BasicText("${n}P", style = sans(800, 10.sp, if (on) Black else Paper)) }
                    }
                }
                if (activeOnline == null && mode == PoolMode.FREE) {
                    Pool3D.Preset.entries.forEach { pr ->
                        val on = preset == pr
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (on) Paper else Black.copy(alpha = 0.72f))
                                .pointerInput(pr) { detectTapGestures { startLocalReset(PoolMode.FREE, pr) } }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) { BasicText(pr.label, style = sans(800, 10.sp, if (on) Black else Paper)) }
                    }
                }
                if (isReplay) {
                    Pill(if (replayPaused) "PLAY" else "PAUSE", Orange, Black) {
                        replayPaused = !replayPaused
                    }
                    val speedLabel = when (replaySpeed) {
                        0.5f -> "0.5×"
                        1.0f -> "1×"
                        2.0f -> "2×"
                        else -> "${replaySpeed}×"
                    }
                    Pill(speedLabel, Paper, Black) {
                        replaySpeed = when {
                            replaySpeed < 0.8f -> 1.0f
                            replaySpeed < 1.5f -> 2.0f
                            else -> 0.5f
                        }
                    }
                }
                Pill(
                    when {
                        isReplay -> if (replayPaused) "REPLAY · PAUSED" else "REPLAY · ${replaySpeed}×"
                        activeMatch.winner != null -> "${activeMatch.winner} WON"
                        ballInHandActive && kitchenOnly && isSnookerMode -> "DRAG CUE · THE D"
                        ballInHandActive && kitchenOnly -> "DRAG CUE · KITCHEN"
                        ballInHandActive -> "BALL IN HAND"
                        isSpectator -> "WATCH · ${activeMatch.currentPlayer}"
                        isSnookerMode -> {
                            val tgt = when {
                                activeMatch.snookerNeedColor -> "ON COLOR"
                                balls.any { it.id in 101..115 && it.status == Pool3D.BallStatus.ON_TABLE } -> "ON RED"
                                else -> balls.filter { it.id in 202..207 && it.status == Pool3D.BallStatus.ON_TABLE }
                                    .minOfOrNull { it.id }?.let { "ON ${Pool3DRules.snookerColorName(it)}" } ?: "ON COLOR"
                            }
                            "${activeMatch.currentPlayer} · ${Pool3DRules.labelForPlayer(activeMatch, activeMatch.currentPlayer)} · $tgt"
                        }
                        else -> "${activeMatch.currentPlayer} · ${Pool3DRules.labelForPlayer(activeMatch, activeMatch.currentPlayer)}"
                    },
                    if (ballInHandActive || isReplay || activeMatch.lastFoul) Orange else Black.copy(alpha = 0.72f),
                    if (ballInHandActive || isReplay || activeMatch.lastFoul) Black else Paper,
                ) { }
            }
        }

        // Right-edge vertical pull-down power lever
        if (!shooting && !striking && !isSpectator && myTurn) {
            var leverH by remember { mutableFloatStateOf(1f) }
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp)
                    .width(44.dp)
                    .height(210.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Black.copy(alpha = 0.74f))
                    .border(1.dp, Paper.copy(alpha = 0.28f), RoundedCornerShape(22.dp))
                    .onSizeChanged { leverH = it.height.toFloat().coerceAtLeast(1f) }
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (cuePull > 0.08f) {
                                    powerFrac = cuePull.coerceIn(0.08f, 1f)
                                    fireShot(powerFrac)
                                } else {
                                    cuePull = 0f
                                }
                            },
                            onDragCancel = { cuePull = 0f },
                        ) { _, dy ->
                            cuePull = (cuePull + dy / (leverH * 0.8f)).coerceIn(0f, 1f)
                        }
                    },
                contentAlignment = Alignment.TopCenter,
            ) {
                Canvas(Modifier.fillMaxSize().padding(vertical = 18.dp)) {
                    val cx = size.width / 2f
                    drawLine(Paper.copy(alpha = 0.25f), Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
                    val ty = cuePull * size.height
                    drawLine(Orange, Offset(cx, 0f), Offset(cx, ty), strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(Orange, radius = 12.dp.toPx(), center = Offset(cx, ty))
                }
            }
        }

        // Bottom control deck (compact layout so SHOOT never clips on narrow phones)
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Black.copy(alpha = 0.80f))
                    .border(1.dp, Paper.copy(alpha = 0.24f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(horizontalAlignment = Alignment.Start) {
                    val autoLifted = effectiveElevDeg > elevDeg + 0.5 && cueConstraint.reason != null
                    BasicText(
                        if (autoLifted) "PITCH ${effectiveElevDeg.roundToInt()}° · ${cueConstraint.reason}"
                        else "PITCH ${effectiveElevDeg.roundToInt()}°",
                        style = geo(700, 9.sp, if (autoLifted) Orange else Paper.copy(alpha = 0.72f)),
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(6.0, 22.0, 44.0).forEach { deg ->
                            val on = abs(elevDeg - deg) < 5.0
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (on) Orange else Paper.copy(alpha = 0.14f))
                                    .pointerInput(deg) { detectTapGestures { elevDeg = deg } }
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                            ) { BasicText("${deg.toInt()}°", style = geo(700, 10.sp, if (on) Black else Paper)) }
                        }
                    }
                }
                // Spin pad: live-updates 3D cue stick contact point with true left/right English!
                Box(
                    Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Paper)
                        .border(1.dp, Black.copy(alpha = 0.25f), CircleShape)
                        .pointerInput(Unit) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                val r = size.width * 0.5f
                                tipX = ((change.position.x - r) / r).coerceIn(-0.75f, 0.75f).toDouble()
                                tipY = ((r - change.position.y) / r).coerceIn(-0.75f, 0.75f).toDouble()
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures { tipX = 0.0; tipY = 0.0 }
                        },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val cx = size.width * 0.5f
                        val cy = size.height * 0.5f
                        // Shade unreachable lower region of the cue ball when jacked up by rail or obstacle ball
                        if (cueConstraint.minTipY > -0.74) {
                            val blockTopY = (cy - cueConstraint.minTipY.toFloat() * cy * 0.76f).coerceIn(0f, size.height)
                            drawRect(
                                color = Black.copy(alpha = 0.42f),
                                topLeft = Offset(0f, blockTopY),
                                size = androidx.compose.ui.geometry.Size(size.width, size.height - blockTopY),
                            )
                            drawLine(Orange.copy(alpha = 0.85f), Offset(0f, blockTopY), Offset(size.width, blockTopY), strokeWidth = 1.6f)
                        }
                        // Subtle amber warning band when low tip + flat pitch risks an illegal scoop jump
                        val scoopRisk = effectiveTipY < -0.22 && effectiveElevDeg < 16.0
                        if (scoopRisk) {
                            val warnTopY = cy - (-0.22f) * cy * 0.76f
                            drawRect(
                                color = Orange.copy(alpha = 0.22f),
                                topLeft = Offset(0f, warnTopY),
                                size = androidx.compose.ui.geometry.Size(size.width, size.height - warnTopY),
                            )
                        }
                        drawLine(Black.copy(alpha = 0.16f), Offset(cx, 6f), Offset(cx, size.height - 6f), 1f)
                        drawLine(Black.copy(alpha = 0.16f), Offset(6f, cy), Offset(size.width - 6f, cy), 1f)
                        drawCircle(
                            if (scoopRisk) androidx.compose.ui.graphics.Color(0xFFFF2400) else Orange,
                            radius = 5.dp.toPx(),
                            center = Offset(cx + tipX.toFloat() * cx * 0.76f, cy - effectiveTipY.toFloat() * cy * 0.76f),
                        )
                    }
                }
            }

            if (!shooting && !striking && !isSpectator && myTurn) {
                Pill("SHOOT", Orange, Black) { fireShot(powerFrac) }
            }
        }

        // Cutthroat open-table group picker: choose which group of balls you want to DEFEND
        val picker = activeMatch.pendingGroupPicker
        if (picker != null && activeMatch.unassignedGroups.isNotEmpty() && !shooting && !striking) {
            val canPick = activeOnline == null || picker == who
            Box(
                Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Black.copy(alpha = 0.92f))
                    .border(1.5.dp, Orange, RoundedCornerShape(16.dp))
                    .padding(18.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BasicText("$picker · CHOOSE GROUP TO DEFEND", style = sans(800, 12.sp, Orange, tracking = 1.sp))
                    BasicText("Keep your group on the table. Hit other groups first.", style = sans(500, 11.sp, Paper.copy(alpha = 0.72f)))
                    if (canPick) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            activeMatch.unassignedGroups.forEachIndexed { idx, grp ->
                                val live = grp.any { id -> balls.any { it.id == id && it.status == Pool3D.BallStatus.ON_TABLE } }
                                if (live) {
                                    val label = if (grp.size == 1) "#${grp.first()}" else "${grp.first()}–${grp.last()}"
                                    Pill(label, Paper, Black) {
                                        val og = activeOnline
                                        if (og != null && canOnline) {
                                            val updatedMatch = Pool3DRules.pickCutthroatGroup(og.match, picker, idx, og.balls)
                                            GamesCloud.setDocument(
                                                GamesCloud.COL_POOL3D,
                                                og.id,
                                                pool3dOnlineToMap(og.copy(match = updatedMatch, updatedAt = System.currentTimeMillis())),
                                            )
                                        } else {
                                            match = Pool3DRules.pickCutthroatGroup(match, picker, idx, balls)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        BasicText("Waiting for $picker to pick.", style = geo(600, 10.sp, Paper.copy(alpha = 0.65f)))
                    }
                }
            }
        }

        // Full online lobby: all 6 modes (2-5P roster) + 2P tournament brackets (incl. Snooker)
        if (showOnline) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Black.copy(alpha = 0.96f))
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        BasicText("POOL 3D ONLINE", style = sans(800, 15.sp, Orange, tracking = 1.sp))
                        Pill("CLOSE", Paper, Black) { showOnline = false }
                    }

                    BasicText("MODE", style = geo(700, 9.sp, Paper.copy(alpha = 0.55f), tracking = 1.sp))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pool3DRules.GameMode.entries.forEach { gm ->
                            val on = createMode == gm
                            Pill(gm.label, if (on) Orange else Black, if (on) Black else Paper) {
                                createMode = gm
                                if (gm.maxPlayers == 2 && createPlayers.size > 2) {
                                    createPlayers = createPlayers.take(2).toSet()
                                }
                            }
                        }
                    }

                    BasicText("PLAYERS (${createPlayers.size})", style = geo(700, 9.sp, Paper.copy(alpha = 0.55f), tracking = 1.sp))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        EXTENDED_PLAYERS.forEach { name ->
                            val selected = name in createPlayers
                            Pill(name, if (selected) Paper else Black, if (selected) Black else Paper) {
                                val next = createPlayers.toMutableSet()
                                if (selected && next.size > 2) {
                                    next.remove(name)
                                } else if (!selected) {
                                    if (createMode.maxPlayers == 2 && next.size >= 2) {
                                        next.remove(next.lastOrNull { it != who } ?: next.last())
                                    }
                                    next.add(name)
                                }
                                createPlayers = next
                            }
                        }
                    }

                    val orderedPlayers = EXTENDED_PLAYERS.filter { it in createPlayers }
                    val canTourney = createMode in setOf(
                        Pool3DRules.GameMode.EIGHT_BALL,
                        Pool3DRules.GameMode.NINE_BALL,
                        Pool3DRules.GameMode.SNOOKER,
                        Pool3DRules.GameMode.ROTATION,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("START ${createMode.label}", Orange, Black) {
                            if (orderedPlayers.size < 2) return@Pill
                            val og = newOnlinePool3DGame(createMode, orderedPlayers)
                            GamesCloud.setDocument(GamesCloud.COL_POOL3D, og.id, pool3dOnlineToMap(og))
                            activeOnlineId = og.id
                            lastPlayedSeq = 0
                            balls = og.balls
                            match = og.match
                            showOnline = false
                        }
                        if (canTourney && orderedPlayers.size >= 3) {
                            Pill("START TOURNEY", Paper, Black) {
                                val t = newPool3DTourney(createMode, orderedPlayers)
                                GamesCloud.setDocument(GamesCloud.COL_POOL3D, t.id, pool3dTourneyToMap(t))
                            }
                        }
                    }

                    if (onlineTourneys.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        BasicText("TOURNAMENTS", style = geo(700, 10.sp, Orange, tracking = 1.sp))
                        onlineTourneys.forEach { t ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Paper.copy(alpha = 0.06f))
                                    .border(1.dp, Paper.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val title = if (t.champion.isNotBlank()) "${t.mode.label} · ${t.champion} WON" else "${t.mode.label} TOURNEY"
                                BasicText(title, style = sans(800, 12.sp, if (t.champion.isNotBlank()) Orange else Paper))
                                BasicText(
                                    pool3dTourneyStandings(t).joinToString("  ·  ") { "${it.first} ${it.second}" },
                                    style = geo(600, 9.sp, Paper.copy(alpha = 0.68f)),
                                )
                                t.fixtures.forEach { fx ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        val tag = if (fx.key == "F") "FINAL" else fx.key
                                        BasicText("$tag · ${fx.a} vs ${fx.b}", style = geo(600, 10.sp, Paper))
                                        when {
                                            fx.winner.isNotBlank() -> BasicText("${fx.winner} WON", style = geo(700, 9.sp, Orange))
                                            fx.matchId.isNotBlank() -> Pill("OPEN", Paper, Black) {
                                                val mg = onlineGames.firstOrNull { it.id == fx.matchId }
                                                if (mg != null) {
                                                    activeOnlineId = mg.id
                                                    lastPlayedSeq = mg.lastShot?.shotNumber ?: 0
                                                    balls = mg.balls
                                                    match = mg.match
                                                    showOnline = false
                                                }
                                            }
                                            who == fx.a || who == fx.b -> Pill("PLAY", Orange, Black) {
                                                val og = newOnlinePool3DGame(t.mode, listOf(fx.a, fx.b))
                                                GamesCloud.setDocument(GamesCloud.COL_POOL3D, og.id, pool3dOnlineToMap(og))
                                                val nextFx = t.fixtures.map { if (it.key == fx.key) it.copy(matchId = og.id) else it }
                                                GamesCloud.setDocument(GamesCloud.COL_POOL3D, t.id, pool3dTourneyToMap(t.copy(fixtures = nextFx, updatedAt = System.currentTimeMillis())))
                                                activeOnlineId = og.id
                                                lastPlayedSeq = 0
                                                balls = og.balls
                                                match = og.match
                                                showOnline = false
                                            }
                                            else -> BasicText("NEXT", style = geo(600, 9.sp, Paper.copy(alpha = 0.45f)))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    BasicText("ACTIVE MATCHES", style = geo(700, 10.sp, Paper.copy(alpha = 0.55f), tracking = 1.sp))
                    if (onlineGames.isEmpty()) {
                        BasicText("No active online matches.", style = sans(500, 13.sp, Paper.copy(alpha = 0.65f)))
                    } else {
                        onlineGames.forEach { og ->
                            val isMember = who in og.match.players
                            val isMyTurn = og.match.currentPlayer == who && og.match.winner == null
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isMyTurn) Orange.copy(alpha = 0.16f) else Paper.copy(alpha = 0.08f))
                                    .border(1.dp, if (isMyTurn) Orange else Paper.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                                    .pointerInput(og.id) {
                                        detectTapGestures {
                                            activeOnlineId = og.id
                                            lastPlayedSeq = og.lastShot?.shotNumber ?: 0
                                            balls = og.balls
                                            match = og.match
                                            showOnline = false
                                        }
                                    }
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column {
                                    BasicText("${og.match.mode.label} · ${og.match.players.joinToString(" · ")}", style = sans(800, 12.sp, Paper))
                                    val sub = if (og.match.winner != null) "${og.match.winner} WON" else "Turn: ${og.match.currentPlayer} · Shot #${og.match.shotCount}"
                                    BasicText(sub, style = geo(600, 10.sp, Paper.copy(alpha = 0.68f)))
                                }
                                BasicText(if (isMyTurn) "YOUR TURN" else if (isMember) "OPEN" else "WATCH", style = geo(700, 10.sp, Orange, tracking = 0.8.sp))
                            }
                        }
                    }
                }
            }
        }
    }
}
