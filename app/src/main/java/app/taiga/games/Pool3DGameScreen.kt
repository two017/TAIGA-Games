package app.taiga.games

import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.foundation.layout.widthIn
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
    EIGHT_2V2("2V2"),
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
    onRequestAuth: () -> Unit = {},
    initialPosterLaunch: BilliardsLaunch? = null,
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
                starter = (0..7).random(),
            ),
        )
    }

    var aimYaw by remember { mutableDoubleStateOf(0.0) }
    var elevDeg by remember { mutableDoubleStateOf(6.0) }
    var tipX by remember { mutableDoubleStateOf(0.0) }
    var tipY by remember { mutableDoubleStateOf(0.0) }
    var powerFrac by remember { mutableFloatStateOf(1.0f) }
    var cuePull by remember { mutableFloatStateOf(0f) }
    var cueStrikeAnim by remember { mutableFloatStateOf(0f) } // negative = forward follow-through
    var cueAlpha by remember { mutableFloatStateOf(1f) }
    var striking by remember { mutableStateOf(false) }

    val viewPrefs = remember { ctx.getSharedPreferences("pool_view", android.content.Context.MODE_PRIVATE) }
    var camMode by remember(who) {
        mutableStateOf(CameraRig.Mode.entries.firstOrNull { it.name == viewPrefs.getString(who, null) } ?: CameraRig.Mode.FOLLOW)
    }
    var camYawOffset by remember { mutableFloatStateOf(0f) }
    var camPitch by remember { mutableFloatStateOf(0.56f) }
    var camDist by remember { mutableFloatStateOf(1.88f) }
    var lockedAimTargetId by remember { mutableStateOf<Int?>(null) }
    var lockedAimDist by remember { mutableFloatStateOf(1.88f) }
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

    var showOnline by remember { mutableStateOf(true) }
    var onlineError by remember { mutableStateOf<String?>(null) }
    var onlineGames by remember { mutableStateOf<List<Pool3DOnlineGame>>(emptyList()) }
    var onlineTourneys by remember { mutableStateOf<List<Pool3DTourney>>(emptyList()) }
    var activeOnlineId by remember { mutableStateOf<String?>(null) }
    val activeOnline = onlineGames.firstOrNull { it.id == activeOnlineId }
    var lastPlayedSeq by remember(activeOnlineId) { mutableIntStateOf(0) }
    var directorEvents by remember { mutableStateOf<List<CameraRig.DirectorEvent>>(emptyList()) }
    var autoTimeScale by remember { mutableFloatStateOf(1f) }
    var remoteCue by remember { mutableStateOf<Live.PoolCue?>(null) }

    // Open room directly when tapped from Home presence or an accepted challenge
    LaunchedEffect(LiveNav.poolRoomId) {
        val nav = LiveNav.poolRoomId
        if (!nav.isNullOrBlank()) {
            activeOnlineId = nav
            showOnline = false
            LiveNav.poolRoomId = null
        }
    }
    LaunchedEffect(activeOnlineId) {
        Live.setRoom(activeOnlineId ?: "")
    }
    LaunchedEffect(activeOnlineId, canOnline, who) {
        val rid = activeOnlineId
        if (rid == null || !canOnline) return@LaunchedEffect
        while (true) {
            RoomPresence.beat(GamesCloud.COL_POOL3D, rid, who)
            kotlinx.coroutines.delay(RoomPresence.BEAT_MS)
        }
    }
    val roomClock = rememberRoomClock()
    DisposableEffect(activeOnlineId, canOnline) {
        val rid = activeOnlineId
        val stopCue = if (rid != null && canOnline) {
            Live.listenPoolCue(rid) { rc -> remoteCue = rc }
        } else {
            remoteCue = null
            ({})
        }
        onDispose {
            stopCue()
            if (rid != null && canOnline) Live.clearPoolCue(rid)
        }
    }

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
            onlineError = null
            GamesCloud.listenCollection(
                GamesCloud.COL_POOL3D,
                onError = { err -> onlineError = err },
            ) { docs ->
                onlineError = null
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

    // The saved table is authoritative: re-apply it after every update, replay or shot.
    LaunchedEffect(activeOnlineId, activeOnline?.updatedAt, shooting, striking) {
        val og = activeOnline ?: return@LaunchedEffect
        if (!shooting && !striking) {
            balls = og.balls
            match = og.match
        }
    }

    fun ruleModeFor(m: PoolMode): Pool3DRules.GameMode = when (m) {
        PoolMode.FREE, PoolMode.EIGHT -> Pool3DRules.GameMode.EIGHT_BALL
        PoolMode.EIGHT_2V2 -> Pool3DRules.GameMode.EIGHT_BALL_2V2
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

    fun startLocalReset(
        newMode: PoolMode,
        newPreset: Pool3D.Preset = Pool3D.Preset.RACK,
        playersCut: Int = cutCount,
        chosen: List<String>? = null,
        useLag: Boolean = false,
    ) {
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
        powerFrac = if (useLag && newMode != PoolMode.FREE) 0.28f else 1.0f
        lockedAimTargetId = null
        draggingBall = false
        mode = newMode
        preset = newPreset
        val rm = ruleModeFor(newMode)
        val pList = when {
            chosen != null -> chosen
            newMode == PoolMode.EIGHT_2V2 -> (listOf(who) + ORDER.filter { it != who }).take(4)
            newMode == PoolMode.CUT || newMode == PoolMode.KILLER || newMode == PoolMode.ROTATION ->
                (listOf(who) + EXTENDED_PLAYERS.filter { it != who }).take(playersCut.coerceIn(2, 5))
            else -> listOf(who, ORDER.firstOrNull { it != who } ?: "ARYK")
        }
        val nextMatch = Pool3DRules.startMatch(mode = rm, players = pList, starter = (0..7).random(), useLag = useLag && newMode != PoolMode.FREE)
        match = nextMatch
        balls = if (newMode == PoolMode.FREE) Pool3D.presetBalls(newPreset) else Pool3DRules.startingBallsFor(nextMatch)
        camYawOffset = 0f
        haptic.performHapticFeedback(Hx.tick)
    }

    LaunchedEffect(initialPosterLaunch) {
        val cfg = initialPosterLaunch ?: return@LaunchedEffect
        val pm = when (cfg.mode) {
            BilliardsPick.EIGHT -> PoolMode.EIGHT
            BilliardsPick.NINE -> PoolMode.NINE
            BilliardsPick.CUT -> PoolMode.CUT
            BilliardsPick.SNOOKER -> PoolMode.SNOOKER
            BilliardsPick.ROTATION -> PoolMode.ROTATION
            BilliardsPick.KILLER -> PoolMode.KILLER
        }
        // No opponents means "show me the open matches".
        if (cfg.opponents.isEmpty()) {
            showOnline = true
            return@LaunchedEffect
        }
        val chosen = listOf(who) + cfg.opponents
        val rules = if (pm == PoolMode.EIGHT && chosen.size == 4) Pool3DRules.GameMode.EIGHT_BALL_2V2 else ruleModeFor(pm)
        when {
            !cfg.online -> {
                showOnline = false
                val local = if (rules == Pool3DRules.GameMode.EIGHT_BALL_2V2) PoolMode.EIGHT_2V2 else pm
                startLocalReset(local, Pool3D.Preset.RACK, chosen.size, chosen, useLag = cfg.useLag)
            }
            !canOnline -> showOnline = true
            cfg.tourney -> {
                val t = newPool3DTourney(rules, chosen)
                GamesCloud.setDocument(GamesCloud.COL_POOL3D, t.id, pool3dTourneyToMap(t))
                showOnline = true
            }
            else -> {
                val og = newOnlinePool3DGame(rules, chosen, useLag = cfg.useLag)
                GamesCloud.setDocument(GamesCloud.COL_POOL3D, og.id, pool3dOnlineToMap(og))
                Live.notifyMatchStart(chosen, who, "Pool 3D", og.id)
                activeOnlineId = og.id
                mode = pm
                balls = og.balls
                match = og.match
                showOnline = false
            }
        }
    }

    val cueConstraint = remember(balls, aimYaw, activeBallR, tipY) { Pool3D.cueConstraint(balls, aimYaw, activeBallR, tipY) }
    val effectiveElevDeg = elevDeg.coerceIn(cueConstraint.minElevationDeg, 75.0)
    val effectiveTipY = tipY.coerceIn(cueConstraint.minTipY, 0.75)

    fun fireShot(power: Float) {
        if (shooting || striking) return
        if (balls.none { it.id == 0 && it.status == Pool3D.BallStatus.ON_TABLE }) return
        val og = activeOnline
        if (og != null) {
            if (og.match.currentPlayer != who || og.match.winner != null || og.match.pendingGroupPicker != null || og.match.pendingBreakChoiceFor != null) return
        } else if (mode != PoolMode.FREE && (match.winner != null || match.pendingGroupPicker != null || match.pendingBreakChoiceFor != null)) {
            return
        }
        val curMatch = og?.match ?: match
        val shot = Pool3D.ShotInput(
            aimYaw = aimYaw,
            elevationDeg = effectiveElevDeg,
            tipX = tipX,
            tipY = effectiveTipY,
            power = power.coerceIn(0.05f, 1f).toDouble(),
            isBreak = !curMatch.isLag && curMatch.isBreak && (og != null || mode != PoolMode.FREE),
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
            Live.clearPoolCue(og.id)
            val (nextMatch, nextBalls) = if (og.match.isLag) {
                Pool3DRules.evaluateLagShot(og.match, res)
            } else {
                Pool3DRules.evaluateShot(og.match, res)
            }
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

    // Gesture blocks outlive recompositions, so they must call the newest fireShot.
    val latestFire = remember { arrayOfNulls<(Float) -> Unit>(1) }
    latestFire[0] = { p: Float -> fireShot(p) }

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
    val jump = remember(simResult) { findJump(simResult) }
    val smartReplay = remember(simResult, activeOnline?.match?.winner, match.winner) {
        val win = activeOnline?.match?.winner ?: match.winner
        findSmartReplay(simResult, win)
    }
    var smart by remember(simResult) { mutableStateOf(false) }
    var smartShown by remember(simResult) { mutableStateOf(false) }
    var smartEndFrame by remember(simResult) { mutableIntStateOf(-1) }
    var replaySeq by remember { mutableIntStateOf(0) }

    LaunchedEffect(shooting, simResult, isReplay, smart, replaySeq) {
        val res = simResult ?: return@LaunchedEffect
        if (!shooting) return@LaunchedEffect
        val isSmartRun = smart
        val endFrame = if (isSmartRun && smartEndFrame >= 0) {
            smartEndFrame.coerceIn(0, res.frames.lastIndex)
        } else {
            res.frames.lastIndex
        }
        val startedMs = android.os.SystemClock.uptimeMillis()
        var prev = 0L
        var lastSoundIdx = -1
        var cueOutSeen = false
        var pocketedSeen = res.frames.firstOrNull()?.count { it.status == Pool3D.BallStatus.POCKETED } ?: 0
        while (shooting && simFloatFrame < endFrame) {
            if (isSmartRun && !replayPaused && android.os.SystemClock.uptimeMillis() - startedMs > 5_000L) break
            withFrameNanos { ns ->
                if (prev == 0L) prev = ns
                val dt = ((ns - prev) / 1e9f).coerceIn(0f, 0.05f)
                prev = ns
                if (!isReplay || !replayPaused) {
                    val speedScale = when {
                        isSmartRun -> 0.45f
                        isReplay -> replaySpeed.coerceIn(0.5f, 2.0f)
                        else -> autoTimeScale
                    }
                    simFloatFrame = (simFloatFrame + dt * 60f * speedScale).coerceAtMost(endFrame.toFloat())
                }
                val idx = simFloatFrame.roundToInt().coerceIn(0, res.frames.size - 1)
                if (idx > lastSoundIdx && idx > 0) {
                    val curF = res.frames[idx]
                    val pkt = curF.count { it.status == Pool3D.BallStatus.POCKETED }
                    if (pkt > pocketedSeen) {
                        pocketedSeen = pkt
                        PoolAudio.playPocket()
                    }
                    val cueOut = curF.firstOrNull { it.id == 0 }?.status == Pool3D.BallStatus.POCKETED
                    if (cueOut && !cueOutSeen) {
                        cueOutSeen = true
                        if (!isReplay) MemeAudio.playTrigger("scratch")
                    }
                    lastSoundIdx = idx
                }
            }
        }
        val activeState = activeOnline?.match ?: match
        var postWinner: String? = activeState.winner
        if (!isReplay) {
            val nextPair = if (activeState.isLag) {
                Pool3DRules.evaluateLagShot(activeState, res)
            } else if (mode != PoolMode.FREE || activeOnline != null) {
                Pool3DRules.evaluateShot(activeState, res)
            } else {
                activeState to res.finalBalls
            }
            postWinner = nextPair.first.winner
            if (activeOnline == null) {
                match = nextPair.first
                balls = nextPair.second
            }
        }
        val wasSmart = isSmartRun
        autoTimeScale = 1f
        cuePull = 0f
        cueAlpha = 1f
        replayPaused = false
        if (!wasSmart && !smartShown && !activeState.isLag) {
            val highlight = findSmartReplay(res, postWinner)
            if (highlight != null) {
                if (highlight.kind == ReplayKind.JUMP) MemeAudio.playTrigger("jump")
                smartShown = true
                smart = true
                smartEndFrame = highlight.to.coerceIn(0, res.frames.lastIndex)
                simFloatFrame = (highlight.from - 10).coerceAtLeast(0).toFloat()
                replaySpeed = 1.0f
                isReplay = true
                shooting = true
                replaySeq += 1
                return@LaunchedEffect
            }
        }
        shooting = false
        isReplay = false
        smart = false
        smartEndFrame = -1
    }

    val curFrameIdx = if (simResult != null && simResult!!.frames.isNotEmpty()) {
        simFloatFrame.roundToInt().coerceIn(0, simResult!!.frames.size - 1)
    } else 0

    val activeMatch = activeOnline?.match ?: match
    val isSpectator = activeOnline != null && who !in activeOnline.match.players
    val myTurn = activeOnline == null || (!isSpectator && activeOnline.match.currentPlayer == who)
    val ballInHandActive = !shooting && !striking && !isSpectator && myTurn && mode != PoolMode.FREE && activeMatch.ballInHand
    val kitchenOnly = activeMatch.kitchenOnly
    val showingRemoteCue = !shooting && !striking && !myTurn && activeOnline != null &&
        remoteCue != null && remoteCue?.by == activeMatch.currentPlayer && activeMatch.winner == null

    LaunchedEffect(activeMatch.pendingBreakChoiceFor) {
        if (activeMatch.pendingBreakChoiceFor != null) MemeAudio.playTrigger("soft_break")
    }
    LaunchedEffect(activeMatch.winner) {
        if (activeMatch.winner != null) MemeAudio.playTrigger("win")
    }

    val renderBalls: List<BallRenderState> = remember(shooting, simResult, curFrameIdx, balls, showingRemoteCue, remoteCue?.bx, remoteCue?.byBall, remoteCue?.ballInHand) {
        val res = simResult
        if (shooting && res != null && res.frames.isNotEmpty()) {
            res.frames[curFrameIdx]
                .filter { it.status == Pool3D.BallStatus.ON_TABLE || (it.status == Pool3D.BallStatus.POCKETED && it.dropProgress < 1f) }
                .map {
                    val dp = if (it.status == Pool3D.BallStatus.POCKETED) it.dropProgress.coerceIn(0f, 1f) else 0f
                    BallRenderState(
                        it.id, it.x, it.y, it.z,
                        it.qx, it.qy, it.qz, it.qw,
                        scale = 1f - dp * 0.28f,
                        alpha = (1f - dp * 0.90f).coerceIn(0f, 1f),
                    )
                }
        } else {
            val rc = if (showingRemoteCue) remoteCue else null
            balls.filter { it.status == Pool3D.BallStatus.ON_TABLE }
                .map {
                    val rx = if (it.id == 0 && rc != null && rc.ballInHand) rc.bx else it.x.toFloat()
                    val ry = if (it.id == 0 && rc != null && rc.ballInHand) rc.byBall else it.y.toFloat()
                    BallRenderState(
                        it.id,
                        rx, ry, it.z.toFloat(),
                        it.qx.toFloat(), it.qy.toFloat(), it.qz.toFloat(), it.qw.toFloat(),
                    )
                }
        }
    }
    val cueRender = renderBalls.firstOrNull { it.id == 0 }

    LaunchedEffect(ballInHandActive) {
        if (!ballInHandActive) draggingBall = false
    }

    // Clear stale spin/pull state cleanly when turn switches (drops previous player's setup)
    LaunchedEffect(activeMatch.currentPlayer, activeMatch.shotCount, activeMatch.isBreak, activeMatch.isLag, activeOnlineId) {
        tipX = 0.0
        tipY = 0.0
        cuePull = 0f
        camYawOffset = 0f
        lockedAimTargetId = null
        if (activeMatch.isLag) {
            aimYaw = 0.0
            powerFrac = 0.28f
        } else if (activeMatch.isBreak) {
            powerFrac = 1.0f
        }
    }

    // Throttled live Pool cue broadcast (~4 updates/sec, ONLY while changing)
    val latestCueSnap by rememberUpdatedState(
        Triple(aimYaw.toFloat(), effectiveElevDeg.toFloat(), Triple(tipX.toFloat(), effectiveTipY.toFloat(), powerFrac)) to
            Triple(cuePull, cueRender?.x ?: 0f, cueRender?.y ?: 0f),
    )
    LaunchedEffect(activeOnlineId, myTurn, shooting, striking, canOnline, ballInHandActive, activeMatch.winner) {
        val rid = activeOnlineId
        if (rid == null || !canOnline || !myTurn || shooting || striking || activeMatch.winner != null) {
            return@LaunchedEffect
        }
        var lastSent = ""
        while (true) {
            val (a, b) = latestCueSnap
            val yaw = a.first
            val elev = a.second
            val tx = a.third.first
            val ty = a.third.second
            val pwr = a.third.third
            val pull = b.first
            val bx = b.second
            val by = b.third
            val sig = "${(yaw * 100).roundToInt()}|${elev.roundToInt()}|${(tx * 50).roundToInt()}|${(ty * 50).roundToInt()}|${(pwr * 50).roundToInt()}|${(pull * 50).roundToInt()}|${(bx * 200).roundToInt()}|${(by * 200).roundToInt()}|$ballInHandActive"
            if (sig != lastSent) {
                lastSent = sig
                Live.publishPoolCue(rid, yaw, elev, tx, ty, pwr, pull, bx, by, ballInHandActive)
            }
            kotlinx.coroutines.delay(250)
        }
    }

    val rcActive = if (showingRemoteCue) remoteCue else null
    val effectiveAimYaw = rcActive?.yaw?.toDouble() ?: aimYaw
    val effectiveCueElev = rcActive?.elev?.toDouble() ?: effectiveElevDeg
    val effectiveCueTipX = rcActive?.tipX?.toDouble() ?: tipX
    val effectiveCueTipY = rcActive?.tipY?.toDouble() ?: effectiveTipY
    val effectiveCuePower = rcActive?.power ?: powerFrac
    val effectiveBalls = remember(balls, rcActive?.bx, rcActive?.byBall, rcActive?.ballInHand) {
        if (rcActive != null && rcActive.ballInHand) {
            balls.map { if (it.id == 0) it.copy(x = rcActive.bx.toDouble(), y = rcActive.byBall.toDouble()) else it }
        } else balls
    }

    // Exact physics-backed trajectory preview reusing Pool3D.simulate.
    // Runs for waiting players and spectators too so their camera frames cue + target + pocket identically (the guide line itself stays hidden via showAimGuide).
    val aimPreview = remember(
        cueRender?.x, cueRender?.y, cueRender?.z,
        effectiveAimYaw, effectiveCueElev, effectiveCueTipX, effectiveCueTipY, effectiveCuePower,
        effectiveBalls, activeBallR, activePocketR, activeMatch.isBreak,
        shooting, striking, myTurn, isSpectator, showingRemoteCue,
    ) {
        val viewerHasCue = (myTurn && !isSpectator) || showingRemoteCue
        if (cueRender == null || shooting || striking || !viewerHasCue) null
        else {
            Pool3D.previewAim(
                initial = effectiveBalls,
                rawShot = Pool3D.ShotInput(
                    aimYaw = effectiveAimYaw,
                    elevationDeg = effectiveCueElev,
                    tipX = effectiveCueTipX,
                    tipY = effectiveCueTipY,
                    power = effectiveCuePower.coerceIn(0.05f, 1f).toDouble(),
                    isBreak = activeMatch.isBreak && (activeOnline != null || mode != PoolMode.FREE),
                ),
                ballR = activeBallR,
                pocketR = activePocketR,
            )
        }
    }

    val curAimPreview by rememberUpdatedState(aimPreview)
    val curEffectiveAimYaw by rememberUpdatedState(effectiveAimYaw)
    val curEffectiveBalls by rememberUpdatedState(effectiveBalls)
    var camPan by remember { mutableStateOf(Offset.Zero) } // world metres
    var joy by remember { mutableStateOf(Offset.Zero) }    // stick deflection, -1..1
    LaunchedEffect(activeMatch.shotCount, activeOnlineId) {
        camPan = Offset.Zero
        camDist = 1.88f
    }

    // Frame the shot once aiming settles, not on every change (shared across shooter, waiting player, and spectator)
    var framed by remember { mutableStateOf<OrbitCamera?>(null) }
    LaunchedEffect(effectiveAimYaw, aimPreview?.hitBallId, effectiveBalls, shooting, viewportAspect, showingRemoteCue) {
        if (shooting) return@LaunchedEffect
        if (framed != null) kotlinx.coroutines.delay(if (showingRemoteCue) 180 else 300)
        val preview = curAimPreview ?: return@LaunchedEffect
        val cb = curEffectiveBalls.firstOrNull { it.id == 0 && it.status == Pool3D.BallStatus.ON_TABLE } ?: return@LaunchedEffect
        val hit = curEffectiveBalls.firstOrNull { it.id == preview.hitBallId && it.status == Pool3D.BallStatus.ON_TABLE }
        val points = buildList {
            add(Vec3(cb.x.toFloat(), cb.y.toFloat(), cb.z.toFloat()))
            if (hit != null) add(Vec3(hit.x.toFloat(), hit.y.toFloat(), hit.z.toFloat()))
            (preview.pocketPos ?: preview.objPoints.lastOrNull() ?: preview.cuePoints.lastOrNull())
                ?.let { add(Vec3(it.first, it.second, 0.02f)) }
        }
        framed = CameraRig.frameShot(points, curEffectiveAimYaw.toFloat() + PI.toFloat() + camYawOffset, camPitch.coerceAtLeast(0.62f), 1f, viewportAspect)
    }
    // Playback holds one steady view of every ball that moves
    val actionCam = remember(simResult, viewportAspect) {
        val frames = simResult?.frames.orEmpty()
        val start = frames.firstOrNull().orEmpty().associateBy { it.id }
        val moved = frames.flatMap { f ->
            f.filter { b -> start[b.id]?.let { hypot(it.x - b.x, it.y - b.y) > 0.03f } == true }
        }
        if (moved.isEmpty()) null else {
            val pts = (moved + moved.mapNotNull { start[it.id] }).map {
                Vec3(it.x.coerceIn(-0.9f, 0.9f), it.y.coerceIn(-0.46f, 0.46f), 0.032f)
            }
            CameraRig.frameShot(pts, (-PI / 2.0).toFloat(), 0.95f, 1f, viewportAspect)
        }
    }

    val curActionCam by rememberUpdatedState(actionCam)

    val curSmart by rememberUpdatedState(smart)
    val curSmartReplay by rememberUpdatedState(smartReplay)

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
                    camMode == CameraRig.Mode.TOP -> CameraRig.fitTable(viewportAspect)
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
                        curActionCam?.let { it.copy(yawRad = it.yawRad + camYawOffset) } ?: directed.camera
                    }
                    else -> {
                        autoTimeScale = 1f
                        val cb = curEffectiveBalls.firstOrNull { it.id == 0 && it.status == Pool3D.BallStatus.ON_TABLE }
                        val preview = curAimPreview
                        val fit = framed
                        if (cb != null && preview != null && fit != null && !shooting) {
                            fit.copy(
                                yawRad = curEffectiveAimYaw.toFloat() + PI.toFloat() + camYawOffset,
                                pitchRad = camPitch.coerceAtLeast(0.62f),
                                distance = (fit.distance * camDist / 1.88f).coerceIn(0.95f, 6f),
                            )
                        } else {
                            // Full-table fit while waiting for the shooter's live cue signal so nothing is cropped out
                            CameraRig.fitTable(viewportAspect).copy(yawRad = (-PI / 2.0).toFloat() + camYawOffset)
                        }
                    }
                }
                val resp = when {
                    camMode == CameraRig.Mode.TOP -> 7.0f
                    shooting -> 4.6f
                    else -> 4.4f
                }
                if (joy != Offset.Zero && !shooting && camMode != CameraRig.Mode.TOP) {
                    val yaw = activeCam.yawRad
                    val step = 0.7f * dt * activeCam.distance / 2f
                    // Screen right = (-sin, cos), screen up = (-cos, -sin)
                    camPan = Offset(
                        (camPan.x + (-sin(yaw) * joy.x + cos(yaw) * joy.y) * step).coerceIn(-1.2f, 1.2f),
                        (camPan.y + (cos(yaw) * joy.x + sin(yaw) * joy.y) * step).coerceIn(-0.8f, 0.8f),
                    )
                }
                val view = curSmartReplay?.takeIf { curSmart }?.camera ?: desired
                val panned = if (shooting || camMode == CameraRig.Mode.TOP || curSmart) view else desired.copy(
                    target = Vec3(desired.target.x + camPan.x, desired.target.y + camPan.y, desired.target.z),
                )
                activeCam = rig.update(panned, dt, resp)
            }
        }
    }

    val targets = if (mode == PoolMode.FREE && activeOnline == null) emptySet() else legalTargets(activeMatch, balls)
    val glowOn = targets.size == 1 || activeMatch.snookerNeedColor
    val scene = Pool3DSceneState(
        halfW = Pool3D.HALF_W.toFloat(),
        halfH = Pool3D.HALF_H.toFloat(),
        ballR = activeBallR.toFloat(),
        railTopZ = Pool3D.RAIL_TOP_Z.toFloat(),
        pocketR = activePocketR.toFloat(),
        balls = renderBalls,
        camera = activeCam,
        aimYaw = rcActive?.yaw ?: aimYaw.toFloat(),
        elevRad = Math.toRadians((rcActive?.elev ?: effectiveElevDeg.toFloat()).toDouble()).toFloat(),
        tipX = rcActive?.tipX ?: tipX.toFloat(),
        tipY = rcActive?.tipY ?: effectiveTipY.toFloat(),
        powerFrac = rcActive?.power ?: powerFrac,
        cuePullback = if (striking) cueStrikeAnim else (rcActive?.pull ?: cuePull),
        cueAlpha = if (striking) cueAlpha else if (rcActive != null) 0.78f else 1f,
        showCue = (!shooting && !isSpectator && myTurn && cueRender != null) || striking || (rcActive != null && cueRender != null),
        showAimGuide = rcActive == null,
        ballInHand = ballInHandActive || (rcActive?.ballInHand == true),
        kitchenOnly = kitchenOnly,
        aimEndX = aimPreview?.hitX ?: 0f,
        aimEndY = aimPreview?.hitY ?: 0f,
        showGhost = aimPreview?.hitBallId != null,
        landX = aimPreview?.landing?.first ?: Float.NaN,
        landY = aimPreview?.landing?.second ?: Float.NaN,
        hasAimEnd = aimPreview != null && !shooting && !striking && myTurn && !isSpectator,
        objEndX = aimPreview?.objPoints?.lastOrNull()?.first ?: 0f,
        objEndY = aimPreview?.objPoints?.lastOrNull()?.second ?: 0f,
        hasObjPath = (aimPreview?.objPoints?.size ?: 0) >= 2 && !shooting && !striking && myTurn && !isSpectator,
        cueDeflectX = aimPreview?.deflectPoints?.lastOrNull()?.first ?: 0f,
        cueDeflectY = aimPreview?.deflectPoints?.lastOrNull()?.second ?: 0f,
        hasCueDeflect = (aimPreview?.deflectPoints?.size ?: 0) >= 2 && !shooting && !striking && myTurn && !isSpectator,
        cuePath = aimPreview?.cuePoints ?: emptyList(),
        objPath = aimPreview?.objPoints ?: emptyList(),
        deflectPath = aimPreview?.deflectPoints ?: emptyList(),
        tableCallText = if ((mode == PoolMode.FREE && activeOnline == null) || shooting) "" else activeMatch.winner?.let { "$it WINS" } ?: "${activeMatch.currentPlayer} TO SHOOT",
        wrongAim = targets.isNotEmpty() && aimPreview?.hitBallId.let { it != null && it !in targets },
        glow = if (shooting || !glowOn || rcActive != null) emptyList() else balls.filter { it.id in targets && it.status == Pool3D.BallStatus.ON_TABLE }
            .map { it.x.toFloat() to it.y.toFloat() },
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
                if (camMode == CameraRig.Mode.TOP) {
                    if (!shooting && !striking && cueRender != null && !isSpectator) aimYaw += dYaw.toDouble()
                    return@Pool3DGLView
                }
                if (!shooting && !striking && cueRender != null && !isSpectator && abs(dYaw) > 0f) {
                    aimYaw += dYaw.toDouble()
                } else {
                    camYawOffset += dYaw
                }
                camPitch = (camPitch + dPitch).coerceIn(0.22f, 1.45f)
            },
            onZoom = { scale ->
                camDist = (camDist * scale).coerceIn(0.95f, 4.6f)
                lockedAimDist = (lockedAimDist * scale).coerceIn(0.95f, 4.6f)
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
        var menuOpen by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isReplay) {
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BrandPill(
                            label = if (replayPaused) "PLAY" else "PAUSE",
                            fill = Brand.Orange,
                            ink = Brand.Black,
                        ) { replayPaused = !replayPaused }
                        val speedLabel = when (replaySpeed) {
                            0.5f -> "0.5×"
                            1.0f -> "1×"
                            2.0f -> "2×"
                            else -> "${replaySpeed}×"
                        }
                        BrandPill(
                            label = speedLabel,
                            fill = Brand.Charcoal,
                            ink = Brand.White,
                        ) {
                            replaySpeed = when {
                                replaySpeed < 0.8f -> 1.0f
                                replaySpeed < 1.5f -> 2.0f
                                else -> 0.5f
                            }
                        }
                        BrandPill(
                            label = "SKIP",
                            fill = Brand.White,
                            ink = Brand.Black,
                        ) {
                            shooting = false
                            isReplay = false
                            smart = false
                            smartEndFrame = -1
                            replayPaused = false
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    BrandPill(
                        label = "MENU",
                        fill = if (menuOpen) Brand.Orange else Brand.Charcoal,
                        ink = if (menuOpen) Brand.Black else Brand.White,
                    ) { menuOpen = !menuOpen }
                } else {
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (lastShot != null && !shooting && !striking) {
                            BrandPill(
                                label = "REPLAY",
                                fill = Brand.White,
                                ink = Brand.Black,
                            ) {
                                val pre = lastShotPreBalls.ifEmpty { balls }
                                val sh = lastShot ?: return@BrandPill
                                val res = Pool3D.simulate(pre, sh, ballR = activeBallR, pocketR = activePocketR)
                                simResult = res
                                directorEvents = buildDirectorEvents(res)
                                autoTimeScale = 1f
                                simFloatFrame = 0f
                                camYawOffset = 0f
                                smart = false
                                smartShown = true
                                smartEndFrame = -1
                                replayPaused = false
                                replaySpeed = 1.0f
                                isReplay = true
                                shooting = true
                                replaySeq += 1
                            }
                        }
                        val nextCam = when (camMode) {
                            CameraRig.Mode.FOLLOW -> CameraRig.Mode.ORBIT
                            CameraRig.Mode.ORBIT -> CameraRig.Mode.TOP
                            CameraRig.Mode.TOP -> CameraRig.Mode.FOLLOW
                        }
                        BrandPill(
                            label = camMode.label,
                            fill = if (camMode == CameraRig.Mode.FOLLOW) Brand.Orange else Brand.White,
                            ink = Brand.Black,
                        ) {
                            camMode = nextCam
                            viewPrefs.edit().putString(who, nextCam.name).apply()
                            camYawOffset = 0f
                        }
                        BrandPill(
                            label = "MENU",
                            fill = if (menuOpen) Brand.Orange else Brand.Charcoal,
                            ink = if (menuOpen) Brand.Black else Brand.White,
                        ) { menuOpen = !menuOpen }
                    }
                }
            }
            if (menuOpen) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BrandPill("LEAVE", fill = Brand.Black, ink = Brand.White, onTap = onBack)
                    BrandPill(
                        label = if (audioMuted) "MUTE" else "SFX",
                        fill = if (audioMuted) Brand.Black else Brand.White,
                        ink = if (audioMuted) Brand.White else Brand.Black,
                    ) {
                        audioMuted = !audioMuted
                        PoolAudio.muted = audioMuted
                    }
                    BrandPill(
                        label = if (canOnline) "ONLINE" else "SIGN IN",
                        fill = if (activeOnline != null || !canOnline) Brand.Orange else Brand.White,
                        ink = Brand.Black,
                    ) { showOnline = !showOnline }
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
                                .clip(CircleShape)
                                .background(if (on) Brand.Orange else Brand.Black)
                                .pointerInput(m) { detectTapGestures { startLocalReset(m) } }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        ) {
                            BasicText(m.label, style = brandType(900, 10.sp, if (on) Brand.Black else Brand.White), maxLines = 1)
                        }
                    }
                    if (activeOnline == null && (mode == PoolMode.CUT || mode == PoolMode.KILLER || mode == PoolMode.ROTATION)) {
                        (2..5).forEach { n ->
                            val on = cutCount == n
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(if (on) Brand.White else Brand.Black)
                                    .pointerInput(n, mode) { detectTapGestures { cutCount = n; startLocalReset(mode, playersCut = n) } }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                            ) { BasicText("${n}P", style = brandType(900, 10.sp, if (on) Brand.Black else Brand.White), maxLines = 1) }
                        }
                    }
                    if (activeOnline == null && mode == PoolMode.FREE) {
                        Pool3D.Preset.entries.forEach { pr ->
                            val on = preset == pr
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(if (on) Brand.White else Brand.Black)
                                    .pointerInput(pr) { detectTapGestures { startLocalReset(PoolMode.FREE, pr) } }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                            ) { BasicText(pr.label, style = brandType(900, 10.sp, if (on) Brand.Black else Brand.White), maxLines = 1) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            PoolScoreboard(
                match = activeMatch,
                balls = balls,
                note = when {
                    activeMatch.winner != null -> "${activeMatch.winner} WON"
                    activeMatch.isLag && isSpectator -> "LAG FOR BREAK · WATCHING"
                    activeMatch.isLag && activeOnline != null && !myTurn -> "LAG · WAITING FOR ${activeMatch.currentPlayer}"
                    activeMatch.isLag -> "LAG · HIT FOOT RAIL, STOP NEAR HEAD RAIL"
                    activeMatch.pendingBreakChoiceFor != null -> "SOFT BREAK · ${activeMatch.pendingBreakChoiceFor}'S CHOICE"
                    isSpectator -> "WATCHING"
                    showingRemoteCue -> "${remoteCue?.by ?: activeMatch.currentPlayer} IS AIMING"
                    activeOnline != null && !myTurn -> "WAITING FOR ${activeMatch.currentPlayer}"
                    ballInHandActive && kitchenOnly -> "PLACE CUE BALL BEHIND LINE"
                    ballInHandActive -> "BALL IN HAND"
                    activeOnline != null -> "YOUR SHOT"
                    else -> ""
                },
            )
            if (activeMatch.isLag && !showOnline) {
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Brand.Charcoal)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        activeMatch.lagPlayers.forEach { lp ->
                            val lbl = activeMatch.lagLabels[lp]
                            val isNow = lp == activeMatch.currentPlayer
                            Column {
                                BasicText(lp, style = brandType(900, 10.sp, if (isNow) Brand.Orange else Brand.White), maxLines = 1)
                                BasicText(
                                    lbl ?: if (isNow) "SHOOTING" else "WAITING",
                                    style = brandType(700, 10.sp, if (lbl == "SHORT" || lbl == "SCRATCH" || lbl == "SIDE RAIL") Brand.Orange else Brand.White),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    if (!isSpectator) {
                        BrandPill("SKIP LAG", fill = Brand.Black, ink = Brand.White) {
                            val og = activeOnline
                            if (og != null && canOnline) {
                                val (nm, nb) = Pool3DRules.skipLag(og.match)
                                balls = nb
                                match = nm
                                powerFrac = 1.0f
                                GamesCloud.setDocument(GamesCloud.COL_POOL3D, og.id, pool3dOnlineToMap(og.copy(match = nm, balls = nb, updatedAt = System.currentTimeMillis())))
                            } else {
                                val (nm, nb) = Pool3DRules.skipLag(match)
                                match = nm
                                balls = nb
                                powerFrac = 1.0f
                            }
                        }
                    }
                }
            }
        }

        smartReplay?.takeIf { smart }?.let { SmartReplayOverlay(it, activeCam) }

        val reactRoom = activeOnlineId
        if (reactRoom != null && canOnline && !showOnline) {
            LiveReactionsHost(
                roomKey = "pool_$reactRoom",
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 12.dp, bottom = 80.dp),
            )
        }

        // View joystick: pans the camera only, never the cue
        if (!shooting && !striking && camMode != CameraRig.Mode.TOP) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .navigationBarsPadding()
                    .padding(start = 12.dp, bottom = 104.dp)
                    .size(84.dp)
                    .clip(CircleShape)
                    .background(Black.copy(alpha = 0.55f))
                    .pointerInput(Unit) {
                        fun deflect(p: Offset) {
                            val r = size.width / 2f
                            val v = (p - Offset(r, r)) / r
                            val m = v.getDistance()
                            joy = if (m > 1f) v / m else v
                        }
                        detectDragGestures(
                            onDragStart = { deflect(it) },
                            onDragEnd = { joy = Offset.Zero },
                            onDragCancel = { joy = Offset.Zero },
                        ) { change, _ -> change.consume(); deflect(change.position) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .offset(x = (joy.x * 24f).dp, y = (joy.y * 24f).dp)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Paper.copy(alpha = 0.85f)),
                )
            }
        }

        // Right-edge vertical pull-down power lever
        if (!shooting && !striking && !isSpectator && myTurn) {
            var leverH by remember { mutableFloatStateOf(1f) }
            val shownPower = if (cuePull > 0.02f) cuePull else powerFrac
            Column(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BasicText(
                    "${(shownPower * 100).roundToInt()}%",
                    style = geo(700, 9.sp, if (cuePull > 0.02f || activeMatch.isBreak) Orange else Paper.copy(alpha = 0.8f)),
                )
                Box(
                    Modifier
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
                                        latestFire[0]?.invoke(powerFrac)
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
                        // Subtle tick showing preset SHOOT power level
                        val py = powerFrac.coerceIn(0f, 1f) * size.height
                        drawLine(Paper.copy(alpha = 0.55f), Offset(cx - 8.dp.toPx(), py), Offset(cx + 8.dp.toPx(), py), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                        val ty = cuePull * size.height
                        drawLine(Orange, Offset(cx, 0f), Offset(cx, ty), strokeWidth = 5.dp.toPx(), cap = StrokeCap.Round)
                        drawCircle(Orange, radius = 12.dp.toPx(), center = Offset(cx, ty))
                    }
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
                    .background(Brand.Black)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(horizontalAlignment = Alignment.Start) {
                    val autoLifted = effectiveElevDeg > elevDeg + 0.5 && cueConstraint.reason != null
                    BasicText(
                        if (autoLifted) "PITCH ${effectiveElevDeg.roundToInt()}° · ${cueConstraint.reason}"
                        else "PITCH ${effectiveElevDeg.roundToInt()}°",
                        style = brandType(700, 10.sp, if (autoLifted) Brand.Orange else Brand.White),
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(6.0, 22.0, 44.0).forEach { deg ->
                            val on = abs(elevDeg - deg) < 5.0
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(if (on) Brand.Orange else Brand.Charcoal)
                                    .pointerInput(deg) { detectTapGestures { elevDeg = deg } }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) { BasicText("${deg.toInt()}°", style = brandType(900, 10.sp, if (on) Brand.Black else Brand.White), maxLines = 1) }
                        }
                    }
                }
                // Spin pad: live-updates 3D cue stick contact point with true left/right English!
                Box(
                    Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Brand.White)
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
                                color = Brand.Charcoal,
                                topLeft = Offset(0f, blockTopY),
                                size = androidx.compose.ui.geometry.Size(size.width, size.height - blockTopY),
                            )
                            drawLine(Brand.Orange, Offset(0f, blockTopY), Offset(size.width, blockTopY), strokeWidth = 2f)
                        }
                        // Warning band when low tip + flat pitch risks an illegal scoop jump
                        val scoopRisk = effectiveTipY < -0.22 && effectiveElevDeg < 16.0
                        if (scoopRisk) {
                            val warnTopY = cy - (-0.22f) * cy * 0.76f
                            drawRect(
                                color = Brand.Orange,
                                topLeft = Offset(0f, warnTopY),
                                size = androidx.compose.ui.geometry.Size(size.width, size.height - warnTopY),
                            )
                        }
                        drawLine(Brand.Black, Offset(cx, 6f), Offset(cx, size.height - 6f), 1f)
                        drawLine(Brand.Black, Offset(6f, cy), Offset(size.width - 6f, cy), 1f)
                        drawCircle(
                            if (scoopRisk) Brand.Black else Brand.Orange,
                            radius = 5.dp.toPx(),
                            center = Offset(cx + tipX.toFloat() * cx * 0.76f, cy - effectiveTipY.toFloat() * cy * 0.76f),
                        )
                    }
                }
            }

            if (!shooting && !striking && !isSpectator && myTurn && activeMatch.pendingBreakChoiceFor == null) {
                BrandPill("SHOOT ${(powerFrac * 100).roundToInt()}%", fill = Brand.Orange, ink = Brand.Black) { latestFire[0]?.invoke(powerFrac) }
            }
        }

        // Illegal / soft break opponent 3-choice dialog: Accept, Re-break yourself, or Make breaker re-break
        val breakDecider = activeMatch.pendingBreakChoiceFor
        if (breakDecider != null && !shooting && !striking) {
            val canChoose = activeOnline == null || breakDecider == who
            fun submitChoice(choice: Pool3DRules.BreakChoice) {
                val og = activeOnline
                if (og != null && canOnline) {
                    val (nextM, nextB) = Pool3DRules.resolveBreakChoice(og.match, og.balls, choice)
                    val updated = og.copy(match = nextM, balls = nextB, updatedAt = System.currentTimeMillis())
                    balls = nextB
                    match = nextM
                    GamesCloud.setDocument(GamesCloud.COL_POOL3D, og.id, pool3dOnlineToMap(updated))
                } else {
                    val (nextM, nextB) = Pool3DRules.resolveBreakChoice(match, balls, choice)
                    match = nextM
                    balls = nextB
                }
            }
            Box(
                Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
                    .background(Brand.Black)
                    .padding(20.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    BasicText("SOFT BREAK · $breakDecider", style = brandType(900, 14.sp, Brand.Orange))
                    BasicText("Under 4 balls hit a rail and none were potted.", style = brandType(500, 12.sp, Brand.White))
                    if (canChoose) {
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            BrandPill("ACCEPT", fill = Brand.White, ink = Brand.Black) { submitChoice(Pool3DRules.BreakChoice.ACCEPT) }
                            BrandPill("I'LL RE-BREAK", fill = Brand.Orange, ink = Brand.Black) { submitChoice(Pool3DRules.BreakChoice.SELF_REBREAK) }
                            BrandPill("THEY RE-BREAK", fill = Brand.Charcoal, ink = Brand.White) { submitChoice(Pool3DRules.BreakChoice.OPP_REBREAK) }
                        }
                    } else {
                        BasicText("Waiting for $breakDecider to choose.", style = brandType(700, 11.sp, Brand.White))
                    }
                }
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
                    .background(Brand.Black)
                    .padding(20.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    BasicText("$picker · CHOOSE GROUP TO DEFEND", style = brandType(900, 14.sp, Brand.Orange))
                    BasicText("Keep your group on the table. Hit other groups first.", style = brandType(500, 12.sp, Brand.White))
                    if (canPick) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            activeMatch.unassignedGroups.forEachIndexed { idx, grp ->
                                val live = grp.any { id -> balls.any { it.id == id && it.status == Pool3D.BallStatus.ON_TABLE } }
                                if (live) {
                                    val label = if (grp.size == 1) "#${grp.first()}" else "${grp.first()}–${grp.last()}"
                                    BrandPill(label, fill = Brand.Orange, ink = Brand.Black) {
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
                        BasicText("Waiting for $picker to pick.", style = brandType(700, 11.sp, Brand.White))
                    }
                }
            }
        }

        // Full online lobby: flat 4-color neo-brutalist Open Matches screen
        if (showOnline) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brand.Charcoal)
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                ) {
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        BasicText("Open matches", style = brandType(900, 36.sp, Brand.White))

                        if (!canOnline) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .background(Brand.Black)
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                BasicText(
                                    "Sign in with your TAIGA invite code to create or join online matches.",
                                    style = brandType(500, 14.sp, Brand.White),
                                )
                                BrandPill("Claim seat", fill = Brand.Orange, ink = Brand.Black) { onRequestAuth() }
                            }
                        } else if (onlineError != null) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .background(Brand.Orange)
                                    .padding(14.dp),
                            ) {
                                BasicText("Firestore error: $onlineError", style = brandType(700, 12.sp, Brand.Black))
                            }
                        }

                        if (canOnline) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                BasicText("CHALLENGE", style = brandType(900, 11.sp, Brand.Orange))
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    EXTENDED_PLAYERS.filter { it != who }.forEach { friend ->
                                        BrandPill(friend, fill = Brand.Black, ink = Brand.White) {
                                            val rid = activeOnlineId
                                            if (rid != null) {
                                                Live.sendChallenge(friend, "Pool 3D", rid)
                                            } else {
                                                val og = newOnlinePool3DGame(Pool3DRules.GameMode.EIGHT_BALL, listOf(who, friend))
                                                GamesCloud.setDocument(GamesCloud.COL_POOL3D, og.id, pool3dOnlineToMap(og))
                                                Live.sendChallenge(friend, "Pool 3D", og.id)
                                                activeOnlineId = og.id
                                                lastPlayedSeq = 0
                                                balls = og.balls
                                                match = og.match
                                                showOnline = false
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (onlineTourneys.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                BasicText("TOURNAMENTS", style = brandType(900, 11.sp, Brand.Orange))
                                onlineTourneys.forEach { t ->
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .background(Brand.Black)
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        val title = if (t.champion.isNotBlank()) "${t.mode.label} · ${t.champion} WON" else "${t.mode.label} TOURNEY"
                                        BasicText(title, style = brandType(900, 14.sp, if (t.champion.isNotBlank()) Brand.Orange else Brand.White))
                                        BasicText(
                                            pool3dTourneyStandings(t).joinToString("  ·  ") { "${it.first} ${it.second}" },
                                            style = brandType(500, 12.sp, Brand.White),
                                        )
                                        t.fixtures.forEach { fx ->
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                val tag = if (fx.key == "F") "FINAL" else fx.key
                                                BasicText("$tag · ${fx.a} vs ${fx.b}", style = brandType(700, 12.sp, Brand.White))
                                                when {
                                                    fx.winner.isNotBlank() -> BasicText("${fx.winner} WON", style = brandType(900, 11.sp, Brand.Orange))
                                                    fx.matchId.isNotBlank() -> BrandPill("Open", fill = Brand.White, ink = Brand.Black) {
                                                        val mg = onlineGames.firstOrNull { it.id == fx.matchId }
                                                        if (mg != null) {
                                                            activeOnlineId = mg.id
                                                            lastPlayedSeq = mg.lastShot?.shotNumber ?: 0
                                                            balls = mg.balls
                                                            match = mg.match
                                                            showOnline = false
                                                        }
                                                    }
                                                    who == fx.a || who == fx.b -> BrandPill("Play", fill = Brand.Orange, ink = Brand.Black) {
                                                        val og = newOnlinePool3DGame(t.mode, listOf(fx.a, fx.b))
                                                        GamesCloud.setDocument(GamesCloud.COL_POOL3D, og.id, pool3dOnlineToMap(og))
                                                        Live.notifyMatchStart(listOf(fx.a, fx.b), who, "Pool 3D", og.id)
                                                        val nextFx = t.fixtures.map { if (it.key == fx.key) it.copy(matchId = og.id) else it }
                                                        GamesCloud.setDocument(GamesCloud.COL_POOL3D, t.id, pool3dTourneyToMap(t.copy(fixtures = nextFx, updatedAt = System.currentTimeMillis())))
                                                        activeOnlineId = og.id
                                                        lastPlayedSeq = 0
                                                        balls = og.balls
                                                        match = og.match
                                                        showOnline = false
                                                    }
                                                    else -> BasicText("NEXT", style = brandType(700, 11.sp, Brand.White))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        val liveMatches = onlineGames.filter { it.isRoomAlive(roomClock) }
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            BasicText("ACTIVE MATCHES", style = brandType(900, 11.sp, Brand.Orange))
                            if (liveMatches.isEmpty()) {
                                BasicText("No active online matches.", style = brandType(500, 14.sp, Brand.White))
                            } else {
                                liveMatches.forEach { og ->
                                    val isMember = who in og.match.players
                                    val isMyTurn = og.match.currentPlayer == who && og.match.winner == null
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .background(if (isMyTurn) Brand.Orange else Brand.Black)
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
                                        val rowInk = if (isMyTurn) Brand.Black else Brand.White
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            BasicText(
                                                "${og.match.mode.label} · ${og.match.players.joinToString(" · ")}",
                                                style = brandType(900, 13.sp, rowInk),
                                                maxLines = 1,
                                            )
                                            BasicText(
                                                "Turn: ${og.match.currentPlayer} · Shot #${og.match.shotCount}",
                                                style = brandType(500, 12.sp, rowInk),
                                                maxLines = 1,
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            if (isMember) {
                                                BrandPill(
                                                    label = "Close",
                                                    fill = if (isMyTurn) Brand.Black else Brand.Charcoal,
                                                    ink = Brand.White,
                                                ) {
                                                    GamesCloud.updateDocument(GamesCloud.COL_POOL3D, og.id, mapOf("status" to "closed"))
                                                    if (activeOnlineId == og.id) activeOnlineId = null
                                                }
                                            }
                                            BasicText(
                                                when {
                                                    isMyTurn -> "PLAY"
                                                    isMember -> "OPEN"
                                                    else -> "WATCH"
                                                },
                                                style = brandType(900, 12.sp, if (isMyTurn) Brand.Black else Brand.Orange),
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.Start) {
                        Box(Modifier.size(68.dp).press("close_online") { showOnline = false }) {
                            ArrowGlyph(68.dp, Brand.White, forward = false)
                        }
                    }
                    FitText("BILLIARDS", Brand.White, Modifier.fillMaxWidth().padding(top = 8.dp), maxSize = 64.sp)
                }
            }
        }
    }
}
