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

    var camYawOffset by remember { mutableFloatStateOf(0f) }
    var camPitch by remember { mutableFloatStateOf(0.62f) }
    var camDist by remember { mutableFloatStateOf(1.95f) }
    var overheadCam by remember { mutableStateOf(false) }

    var simResult by remember { mutableStateOf<Pool3D.ShotResult?>(null) }
    var frameIdx by remember { mutableIntStateOf(0) }
    var shooting by remember { mutableStateOf(false) }
    var lastShot by remember { mutableStateOf<Pool3D.ShotInput?>(null) }
    var lastShotPreBalls by remember { mutableStateOf<List<Pool3D.Ball>>(emptyList()) }

    var showOnline by remember { mutableStateOf(false) }
    var onlineGames by remember { mutableStateOf<List<Pool3DOnlineGame>>(emptyList()) }
    var activeOnlineId by remember { mutableStateOf<String?>(null) }
    val activeOnline = onlineGames.firstOrNull { it.id == activeOnlineId }
    var lastPlayedSeq by remember(activeOnlineId) { mutableIntStateOf(0) }

    DisposableEffect(showOnline, canOnline) {
        val stop = if (canOnline && (showOnline || activeOnlineId != null)) {
            GamesCloud.listenCollection(GamesCloud.COL_POOL3D) { docs ->
                onlineGames = docs.mapNotNull { (id, d) -> pool3dOnlineFrom(id, d) }
                    .sortedByDescending { it.updatedAt }
            }
        } else ({})
        onDispose { stop() }
    }

    LaunchedEffect(activeOnline?.lastShot?.shotNumber, activeOnline?.id) {
        val og = activeOnline ?: return@LaunchedEffect
        val ls = og.lastShot
        if (ls != null && ls.shotNumber > lastPlayedSeq && !shooting) {
            lastPlayedSeq = ls.shotNumber
            val pre = ls.preBalls.ifEmpty { og.balls }
            lastShotPreBalls = pre
            val input = ls.toShotInput()
            lastShot = input
            simResult = Pool3D.simulate(pre, input)
            frameIdx = 0
            shooting = true
            aimYaw = ls.aimYaw
        } else if (!shooting) {
            balls = og.balls
            match = og.match
        }
    }

    fun startLocalReset(newMode: PoolMode, newPreset: Pool3D.Preset = Pool3D.Preset.RACK, playersCut: Int = cutCount) {
        activeOnlineId = null
        shooting = false
        simResult = null
        mode = newMode
        preset = newPreset
        val list = when (newMode) {
            PoolMode.FREE -> Pool3D.presetBalls(newPreset)
            PoolMode.EIGHT -> Pool3D.buildEightBallRack()
            PoolMode.CUT -> Pool3D.buildCutthroatRack()
        }
        balls = list
        val pList = if (newMode == PoolMode.CUT) {
            (listOf(who) + ORDER.filter { it != who }).take(playersCut.coerceIn(2, 5))
        } else {
            listOf(who, ORDER.firstOrNull { it != who } ?: "ARYK")
        }
        match = Pool3DRules.startMatch(
            mode = if (newMode == PoolMode.CUT) Pool3DRules.GameMode.CUTTHROAT else Pool3DRules.GameMode.EIGHT_BALL,
            players = pList,
        )
        camYawOffset = 0f
        haptic.performHapticFeedback(Hx.tick)
    }

    fun fireShot(power: Float) {
        if (shooting) return
        if (balls.none { it.id == 0 && it.status == Pool3D.BallStatus.ON_TABLE }) return
        val og = activeOnline
        if (og != null) {
            if (og.match.currentPlayer != who || og.match.winner != null) return
        } else if (mode != PoolMode.FREE && match.winner != null) {
            return
        }
        val shot = Pool3D.ShotInput(
            aimYaw = aimYaw,
            elevationDeg = elevDeg,
            tipX = tipX,
            tipY = tipY,
            power = power.coerceIn(0.05f, 1f).toDouble(),
        )
        val pre = balls
        lastShotPreBalls = pre
        lastShot = shot
        val res = Pool3D.simulate(pre, shot)
        simResult = res
        frameIdx = 0
        shooting = true
        haptic.performHapticFeedback(Hx.open)

        if (og != null && canOnline) {
            val (nextMatch, nextBalls) = Pool3DRules.evaluateShot(og.match, res)
            val updated = applyOnlineShot(og, who, pre, shot, res, nextMatch, nextBalls)
            lastPlayedSeq = updated.lastShot?.shotNumber ?: (lastPlayedSeq + 1)
            GamesCloud.setDocument(GamesCloud.COL_POOL3D, og.id, pool3dOnlineToMap(updated))
        }
    }

    // Play back 300 Hz simulation frames smoothly at display rate
    LaunchedEffect(shooting, simResult) {
        val res = simResult ?: return@LaunchedEffect
        if (!shooting) return@LaunchedEffect
        var i = 0
        while (shooting && i < res.frames.size) {
            withFrameNanos {
                frameIdx = i
                i += 1
            }
        }
        val activeState = activeOnline?.match ?: match
        val nextPair = if (mode != PoolMode.FREE || activeOnline != null) {
            Pool3DRules.evaluateShot(activeState, res)
        } else {
            activeState to res.finalBalls
        }
        if (activeOnline == null) {
            match = nextPair.first
        }
        balls = nextPair.second
        shooting = false
        cuePull = 0f
    }

    val renderBalls: List<BallRenderState> = remember(shooting, simResult, frameIdx, balls) {
        val res = simResult
        if (shooting && res != null && res.frames.isNotEmpty()) {
            res.frames[frameIdx.coerceIn(0, res.frames.size - 1)]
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
    val ballInHandActive = !shooting && !isSpectator && myTurn && mode != PoolMode.FREE && activeMatch.ballInHand
    val kitchenOnly = activeMatch.kitchenOnly
    val cueRender = renderBalls.firstOrNull { it.id == 0 }

    val aimEnd = remember(cueRender, aimYaw, renderBalls) {
        if (cueRender == null) null else {
            val fx = cos(aimYaw)
            val fy = sin(aimYaw)
            var bestT = 1.6
            renderBalls.forEach { b ->
                if (b.id == 0) return@forEach
                val dx = b.x - cueRender.x
                val dy = b.y - cueRender.y
                val proj = dx * fx + dy * fy
                if (proj <= 0.0) return@forEach
                val perp2 = (dx * dx + dy * dy) - proj * proj
                val minD = Pool3D.BALL_R * 2.0
                if (perp2 < minD * minD) {
                    val t = proj - sqrt(minD * minD - perp2)
                    if (t in 0.0..bestT) bestT = t
                }
            }
            val maxTx = if (fx > 1e-4) (Pool3D.HALF_W - Pool3D.BALL_R - cueRender.x) / fx
            else if (fx < -1e-4) (-Pool3D.HALF_W + Pool3D.BALL_R - cueRender.x) / fx else 9.0
            val maxTy = if (fy > 1e-4) (Pool3D.HALF_H - Pool3D.BALL_R - cueRender.y) / fy
            else if (fy < -1e-4) (-Pool3D.HALF_H + Pool3D.BALL_R - cueRender.y) / fy else 9.0
            val t = minOf(bestT, maxTx, maxTy).coerceAtLeast(0.05)
            Pair((cueRender.x + fx * t).toFloat(), (cueRender.y + fy * t).toFloat())
        }
    }

    val camera = if (overheadCam) {
        OrbitCamera(
            yawRad = (-PI / 2.0).toFloat(),
            pitchRad = 1.49f,
            distance = 2.15f,
            target = Vec3(0f, 0f, 0.02f),
        )
    } else {
        val baseYaw = if (cueRender != null && !isSpectator && !shooting) {
            (aimYaw + PI).toFloat() + camYawOffset
        } else {
            (-PI / 2.0).toFloat() + camYawOffset
        }
        OrbitCamera(
            yawRad = baseYaw,
            pitchRad = camPitch,
            distance = camDist,
            target = if (cueRender != null && !shooting) Vec3(cueRender.x * 0.35f, cueRender.y * 0.35f, 0.03f)
            else Vec3(0f, 0f, 0.03f),
        )
    }

    val scene = Pool3DSceneState(
        halfW = Pool3D.HALF_W.toFloat(),
        halfH = Pool3D.HALF_H.toFloat(),
        ballR = Pool3D.BALL_R.toFloat(),
        railTopZ = Pool3D.RAIL_TOP_Z.toFloat(),
        pocketR = Pool3D.POCKET_R.toFloat(),
        balls = renderBalls,
        camera = camera,
        aimYaw = aimYaw.toFloat(),
        elevRad = Math.toRadians(elevDeg).toFloat(),
        powerFrac = powerFrac,
        cuePullback = cuePull,
        showCue = !shooting && !isSpectator && myTurn && cueRender != null,
        ballInHand = ballInHandActive,
        kitchenOnly = kitchenOnly,
        aimEndX = aimEnd?.first ?: 0f,
        aimEndY = aimEnd?.second ?: 0f,
        hasAimEnd = aimEnd != null && !shooting,
    )

    Box(Modifier.fillMaxSize().background(Black)) {
        Pool3DGLView(
            scene = scene,
            modifier = Modifier.fillMaxSize(),
            onOrbit = { dYaw, dPitch ->
                if (overheadCam) overheadCam = false
                if (!shooting && cueRender != null && !isSpectator && abs(dYaw) > 0f) {
                    aimYaw += dYaw.toDouble()
                } else {
                    camYawOffset += dYaw
                }
                camPitch = (camPitch + dPitch).coerceIn(0.22f, 1.45f)
            },
            onZoom = { scale ->
                camDist = (camDist * scale).coerceIn(0.95f, 3.2f)
            },
            onDragCueBall = { x, y ->
                if (!ballInHandActive) return@Pool3DGLView
                val maxX = if (kitchenOnly) -Pool3D.HALF_W * 0.5 - Pool3D.BALL_R else Pool3D.HALF_W - Pool3D.BALL_R
                val cx = x.coerceIn(-Pool3D.HALF_W + Pool3D.BALL_R, maxX)
                val cy = y.coerceIn(-Pool3D.HALF_H + Pool3D.BALL_R, Pool3D.HALF_H - Pool3D.BALL_R)
                val blocked = balls.any {
                    it.id != 0 && it.status == Pool3D.BallStatus.ON_TABLE &&
                        hypot(it.x - cx, it.y - cy) < Pool3D.BALL_R * 2.02
                }
                if (!blocked) {
                    balls = balls.map { if (it.id == 0) it.copy(x = cx, y = cy, z = Pool3D.BALL_R) else it }
                }
            },
        )

        // Top HUD
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Pill("BACK", Paper, Black, onTap = onBack)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill(if (overheadCam) "3D CAM" else "TOP", Paper, Black) { overheadCam = !overheadCam }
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
                            .background(if (on) Orange else Black.copy(alpha = 0.68f))
                            .border(1.dp, if (on) Orange else Paper.copy(alpha = 0.25f), RoundedCornerShape(50))
                            .pointerInput(m) { detectTapGestures { startLocalReset(m) } }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        BasicText(m.label, style = sans(800, 10.sp, if (on) Black else Paper, tracking = 0.8.sp))
                    }
                }
                if (activeOnline == null && mode == PoolMode.CUT) {
                    (2..5).forEach { n ->
                        val on = cutCount == n
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (on) Paper else Black.copy(alpha = 0.68f))
                                .pointerInput(n) { detectTapGestures { cutCount = n; startLocalReset(PoolMode.CUT, playersCut = n) } }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            BasicText("${n}P", style = sans(800, 10.sp, if (on) Black else Paper))
                        }
                    }
                }
                if (activeOnline == null && mode == PoolMode.FREE) {
                    Pool3D.Preset.entries.forEach { pr ->
                        val on = preset == pr
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (on) Paper else Black.copy(alpha = 0.68f))
                                .pointerInput(pr) { detectTapGestures { startLocalReset(PoolMode.FREE, pr) } }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            BasicText(pr.label, style = sans(800, 10.sp, if (on) Black else Paper))
                        }
                    }
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (ballInHandActive) Orange else Black.copy(alpha = 0.68f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    BasicText(
                        when {
                            activeMatch.winner != null -> "${activeMatch.winner} WON"
                            ballInHandActive && kitchenOnly -> "DRAG CUE · KITCHEN"
                            ballInHandActive -> "BALL IN HAND"
                            isSpectator -> "WATCHING · ${activeMatch.currentPlayer}"
                            else -> "${activeMatch.currentPlayer} · ${activeMatch.lastCall}"
                        },
                        style = geo(700, 9.sp, if (ballInHandActive) Black else Paper, tracking = 0.6.sp),
                    )
                }
            }
        }

        // Right-edge power lever
        if (!shooting && !isSpectator && myTurn) {
            var leverH by remember { mutableFloatStateOf(1f) }
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp)
                    .width(44.dp)
                    .height(210.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Black.copy(alpha = 0.72f))
                    .border(1.dp, Paper.copy(alpha = 0.28f), RoundedCornerShape(22.dp))
                    .onSizeChanged { leverH = it.height.toFloat().coerceAtLeast(1f) }
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (cuePull > 0.08f) {
                                    powerFrac = cuePull.coerceIn(0.08f, 1f)
                                    fireShot(powerFrac)
                                }
                                cuePull = 0f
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

        // Bottom control deck
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Black.copy(alpha = 0.76f))
                    .border(1.dp, Paper.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    BasicText("PITCH ${elevDeg.roundToInt()}°", style = geo(700, 9.sp, Paper.copy(alpha = 0.7f)))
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
                            ) {
                                BasicText("${deg.toInt()}°", style = geo(700, 10.sp, if (on) Black else Paper))
                            }
                        }
                    }
                }
                Box(
                    Modifier
                        .size(44.dp)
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
                        drawCircle(Orange, radius = 4.5.dp.toPx(), center = Offset(cx + tipX.toFloat() * cx * 0.8f, cy - tipY.toFloat() * cy * 0.8f))
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (lastShot != null && !shooting) {
                    Pill("REPLAY", Paper, Black) {
                        val pre = lastShotPreBalls.ifEmpty { balls }
                        val sh = lastShot ?: return@Pill
                        simResult = Pool3D.simulate(pre, sh)
                        frameIdx = 0
                        shooting = true
                    }
                }
                if (!shooting && !isSpectator && myTurn) {
                    Pill("SHOOT", Orange, Black) { fireShot(powerFrac) }
                }
            }
        }

        // Online lobby sheet
        if (showOnline) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Black.copy(alpha = 0.94f))
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(18.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        BasicText("POOL 3D ONLINE", style = sans(800, 14.sp, Orange, tracking = 1.sp))
                        Pill("CLOSE", Paper, Black) { showOnline = false }
                    }
                    Spacer(Modifier.height(14.dp))
                    Pill("NEW 8-BALL MATCH", Orange, Black) {
                        val opp = ORDER.firstOrNull { it != who } ?: "ARYK"
                        val og = newOnlinePool3DGame(Pool3DRules.GameMode.EIGHT_BALL, listOf(who, opp))
                        GamesCloud.setDocument(GamesCloud.COL_POOL3D, og.id, pool3dOnlineToMap(og))
                        activeOnlineId = og.id
                        showOnline = false
                    }
                    Spacer(Modifier.height(18.dp))
                    if (onlineGames.isEmpty()) {
                        BasicText("No active online matches.", style = sans(500, 14.sp, Paper.copy(alpha = 0.65f)))
                    } else {
                        onlineGames.forEach { og ->
                            val isMember = who in og.match.players
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Paper.copy(alpha = 0.08f))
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
                                    BasicText(og.match.players.joinToString(" vs "), style = sans(800, 14.sp, Paper))
                                    BasicText("Turn: ${og.match.currentPlayer} · Shot #${og.match.shotCount}", style = geo(600, 10.sp, Paper.copy(alpha = 0.65f)))
                                }
                                BasicText(if (isMember) "OPEN" else "WATCH", style = geo(700, 10.sp, Orange, tracking = 1.sp))
                            }
                        }
                    }
                }
            }
        }
    }
}
