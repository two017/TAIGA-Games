package app.taiga.games

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.taiga.games.engine3d.CameraRig
import app.taiga.games.engine3d.Carrom3DGLView
import app.taiga.games.engine3d.CarromSceneState
import app.taiga.games.engine3d.OrbitCamera
import app.taiga.games.engine3d.Vec3
import kotlinx.coroutines.delay
import kotlin.math.hypot
import kotlin.math.roundToInt

private enum class CarromView { LOBBY, PLAY }

/**
 * Finds the minimum distance keeping all 4 outer board corners (and pockets) strictly inside
 * the unobstructed screen band between the flat black top status bar and bottom slider dock.
 */
private fun fitCarromDistance(
    aspect: Float,
    yawRad: Float,
    pitchRad: Float,
    target: Vec3,
): Float {
    val a = aspect.coerceIn(0.35f, 2.5f)
    val outer = CarromEngine.HALF + CarromEngine.FRAME_W + 0.015f
    val corners = listOf(
        Vec3(-outer, -outer, 0.01f),
        Vec3(outer, -outer, 0.01f),
        Vec3(-outer, outer, 0.01f),
        Vec3(outer, outer, 0.01f),
        Vec3(-outer, -outer, CarromEngine.FRAME_H),
        Vec3(outer, -outer, CarromEngine.FRAME_H),
        Vec3(-outer, outer, CarromEngine.FRAME_H),
        Vec3(outer, outer, CarromEngine.FRAME_H),
    )
    val maxScreenX = 0.94f
    val minScreenY = if (a < 0.85f) 0.16f else 0.08f
    val maxScreenY = if (a < 0.85f) 0.74f else 0.86f
    val w = a * 1000f
    val h = 1000f
    fun fits(dist: Float): Boolean {
        val cam = OrbitCamera(yawRad = yawRad, pitchRad = pitchRad, distance = dist, target = target)
        return corners.all { c ->
            val p = cam.projectToScreen(c, w, h) ?: return false
            val nx = p.first / w
            val ny = p.second / h
            nx in (1f - maxScreenX)..maxScreenX && ny in minScreenY..maxScreenY
        }
    }
    var lo = 0.85f
    var hi = 4.6f
    repeat(14) {
        val mid = (lo + hi) * 0.5f
        if (fits(mid)) hi = mid else lo = mid
    }
    return hi
}

@Composable
fun Carrom3DScreen(
    who: String,
    onlineReady: Boolean,
    onRequestAuth: () -> Unit = {},
    onBack: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    var view by remember { mutableStateOf(CarromView.LOBBY) }
    var onlineRooms by remember { mutableStateOf<List<CarromOnline.OnlineRoom>>(emptyList()) }
    var onlineErr by remember { mutableStateOf<String?>(null) }
    var activeRoomId by remember { mutableStateOf<String?>(null) }
    var localMatch by remember { mutableStateOf(CarromEngine.newMatch(CarromEngine.Mode.TWO_PLAYER, listOf("ARYR", "ARYK"))) }
    var oppPick by remember { mutableStateOf(ORDER.firstOrNull { it != who } ?: "ARYK") }
    var modePick by remember { mutableStateOf(CarromEngine.Mode.TWO_PLAYER) }
    var onlineBusy by remember { mutableStateOf(false) }

    // Listen to live Carrom rooms in Firestore
    DisposableEffect(onlineReady) {
        val stop = if (onlineReady) {
            CarromOnline.listenRooms(onError = { onlineErr = it }) { rooms ->
                onlineErr = null
                onlineRooms = rooms
            }
        } else ({})
        onDispose { stop() }
    }

    // Jump straight into a challenged/joined room from Home presence
    LaunchedEffect(LiveNav.carromRoomId) {
        val target = LiveNav.carromRoomId ?: return@LaunchedEffect
        LiveNav.carromRoomId = null
        activeRoomId = target
        view = CarromView.PLAY
    }

    val activeRoom = onlineRooms.firstOrNull { it.id == activeRoomId }
    LaunchedEffect(activeRoomId) {
        Live.setRoom(activeRoomId ?: "")
    }
    DisposableEffect(Unit) {
        onDispose { Live.setRoom("") }
    }

    // Presence heartbeat every 20s while inside an online room
    LaunchedEffect(activeRoomId, onlineReady, who) {
        val rid = activeRoomId ?: return@LaunchedEffect
        if (!onlineReady) return@LaunchedEffect
        while (true) {
            CarromOnline.heartbeat(rid, who)
            delay(20_000L)
        }
    }

    if (view == CarromView.LOBBY) {
        val twoVTwo = modePick == CarromEngine.Mode.TWO_V_TWO
        val playerChoices = if (twoVTwo) {
            ORDER.filter { it != who }.map { p ->
                Choice(p, true) {}
            }
        } else {
            EXTENDED_PLAYERS.filter { it != who }.map { p ->
                Choice(p, p == oppPick) { oppPick = p }
            }
        }
        val lobbyNote = when {
            onlineBusy -> "Opening…"
            onlineErr != null -> onlineErr!!
            !onlineReady -> "Claim your seat to play online."
            else -> ""
        }
        SetupPoster(
            who = who,
            word = "CARROM",
            players = playerChoices,
            modes = listOf(
                Choice("1v1", modePick == CarromEngine.Mode.TWO_PLAYER) { modePick = CarromEngine.Mode.TWO_PLAYER },
                Choice("2v2", modePick == CarromEngine.Mode.TWO_V_TWO) { modePick = CarromEngine.Mode.TWO_V_TWO },
            ),
            settings = emptyList(),
            onBack = onBack,
            offline = {
                activeRoomId = null
                localMatch = if (modePick == CarromEngine.Mode.TWO_V_TWO) {
                    CarromEngine.newMatch(CarromEngine.Mode.TWO_V_TWO, listOf("ARYR", "ARYK", "NIKK", "AYUR"))
                } else {
                    CarromEngine.newMatch(CarromEngine.Mode.TWO_PLAYER, listOf(who, oppPick))
                }
                view = CarromView.PLAY
            },
            online = {
                if (!onlineReady) {
                    onRequestAuth()
                } else if (!onlineBusy) {
                    onlineBusy = true
                    val seats = if (modePick == CarromEngine.Mode.TWO_V_TWO) {
                        (listOf(who) + ORDER.filter { it != who }).take(4)
                    } else {
                        listOf(who, oppPick)
                    }
                    CarromOnline.createRoom(who, modePick, seats) { rid ->
                        onlineBusy = false
                        if (rid != null) {
                            activeRoomId = rid
                            view = CarromView.PLAY
                        }
                    }
                }
            },
            note = lobbyNote,
            rooms = onlineRooms.map { r ->
                val mLabel = if (r.match.mode == CarromEngine.Mode.TWO_V_TWO) "2v2" else "1v1"
                SetupRoom(
                    text = "${r.match.players.joinToString(" · ")} · $mLabel · W ${r.match.whiteLeft} B ${r.match.blackLeft} · ${r.match.currentPlayer}'s turn",
                    action = if (who in r.match.players) "JOIN" else "WATCH",
                    onOpen = {
                        activeRoomId = r.id
                        view = CarromView.PLAY
                    },
                )
            },
            look = WhiteLook,
        )
        return
    }

    // ───────────────────────── Active 3D Carrom Gameplay ─────────────────────────
    val match = activeRoom?.match ?: localMatch
    val isOnline = activeRoom != null
    val isSpectator = isOnline && who !in match.players
    val myTurn = !isOnline || (!isSpectator && match.currentPlayer == who)

    var strikerPos by remember(match.shotCount, activeRoomId) { mutableFloatStateOf(match.strikerPos) }
    var aimYaw by remember(match.shotCount, match.turnIdx, activeRoomId) {
        mutableFloatStateOf(CarromEngine.defaultYaw(match.turnIdx, match.mode))
    }
    var power by remember(match.shotCount, activeRoomId) { mutableFloatStateOf(0.68f) }
    var topDown by remember { mutableStateOf(false) }
    var viewportAspect by remember { mutableFloatStateOf(0.46f) }
    var aspectMeasured by remember { mutableStateOf(false) }
    var zoomScale by remember { mutableFloatStateOf(1.0f) }
    var menuOpen by remember(activeRoomId) { mutableStateOf(false) }

    // Shot simulation playback state
    var shooting by remember { mutableStateOf(false) }
    var isRemoteReplay by remember { mutableStateOf(false) }
    var simResult by remember { mutableStateOf<CarromEngine.ShotResult?>(null) }
    var simFloatFrame by remember { mutableFloatStateOf(0f) }
    var seenOnlineShotCount by remember(activeRoomId) { mutableIntStateOf(activeRoom?.match?.shotCount ?: 0) }
    var prevOnlineDiscs by remember(activeRoomId) { mutableStateOf<List<CarromEngine.Disc>?>(activeRoom?.match?.discs) }
    var remoteCue by remember(activeRoomId) { mutableStateOf<Live.CarromCue?>(null) }

    // Listen to RTDB live striker position & aim preview
    DisposableEffect(activeRoomId, onlineReady) {
        val rid = activeRoomId
        val stop = if (rid != null && onlineReady) {
            Live.listenCarromCue(rid) { remoteCue = it }
        } else ({})
        onDispose {
            stop()
            if (rid != null) Live.clearCarromCue(rid)
        }
    }

    // Publish live striker position & aim line (~6 Hz throttled) while aiming on my turn
    LaunchedEffect(activeRoomId, myTurn, shooting, strikerPos, aimYaw, power, match.winnerTeam) {
        val rid = activeRoomId ?: return@LaunchedEffect
        if (!onlineReady || !myTurn || shooting || match.winnerTeam != null) return@LaunchedEffect
        delay(140L)
        Live.publishCarromCue(rid, strikerPos, aimYaw, power)
    }

    // Trigger smooth 60 fps replay for opponents & spectators whenever Firestore increments shotCount
    LaunchedEffect(activeRoom?.match?.shotCount) {
        val room = activeRoom ?: return@LaunchedEffect
        val shot = room.lastShot
        val curCount = room.match.shotCount
        if (shot != null && curCount > seenOnlineShotCount) {
            seenOnlineShotCount = curCount
            val before = prevOnlineDiscs
            prevOnlineDiscs = room.match.discs
            if (!shooting && before != null) {
                val res = CarromEngine.simulateShot(before, shot, room.match.mode)
                PoolAudio.playStrike(shot.power)
                haptic.performHapticFeedback(Hx.tick)
                isRemoteReplay = true
                simFloatFrame = 0f
                simResult = res
                shooting = true
            }
        } else if (curCount == seenOnlineShotCount) {
            prevOnlineDiscs = room.match.discs
        }
    }

    // Effective striker position & aim (live RTDB preview for opponents/spectators!)
    val showingRemote = !myTurn && !shooting && remoteCue != null && remoteCue?.by == match.currentPlayer && match.winnerTeam == null
    val viewStrikerPos = if (showingRemote) remoteCue!!.pos else strikerPos
    val viewAimYaw = if (showingRemote) remoteCue!!.yaw else aimYaw
    val viewPower = if (showingRemote) remoteCue!!.power else power

    val frameDiscs = if (shooting && simResult != null && simResult!!.frames.isNotEmpty()) {
        simResult!!.frames[simFloatFrame.roundToInt().coerceIn(0, simResult!!.frames.lastIndex)]
    } else {
        CarromEngine.withStrikerPlaced(match.discs, match.turnIdx, viewStrikerPos, match.mode)
    }
    val strikerValid = CarromEngine.isStrikerValid(match.discs, match.turnIdx, viewStrikerPos, match.mode)
    val aimGuide = if (!shooting && match.winnerTeam == null) {
        CarromEngine.computeAimGuide(match.discs, match.turnIdx, viewStrikerPos, viewAimYaw, match.mode)
    } else null

    // Smart camera: always fits all 4 corner pockets inside the unobstructed band while subtly framing 3D aim/action
    val targetYaw = CarromEngine.seatCameraYaw(match.turnIdx, match.mode)
    val desiredPitch = if (topDown) 1.52f else 0.90f
    val smartTarget = if (topDown) {
        Vec3(0f, 0f, 0.01f)
    } else if (shooting) {
        var wx = 0f; var wy = 0f; var wSum = 0f
        frameDiscs.forEach { d ->
            if (!d.pocketed) {
                val sp = hypot(d.vx, d.vy)
                if (sp > 0.05f) {
                    val w = sp * sp
                    wx += d.x * w
                    wy += d.y * w
                    wSum += w
                }
            }
        }
        if (wSum > 0.001f) {
            Vec3((wx / wSum).coerceIn(-0.09f, 0.09f), (wy / wSum).coerceIn(-0.09f, 0.09f), 0.01f)
        } else {
            Vec3(0f, 0f, 0.01f)
        }
    } else if (aimGuide != null) {
        val mx = ((aimGuide.startX + aimGuide.hitX) * 0.5f * 0.28f).coerceIn(-0.07f, 0.07f)
        val my = ((aimGuide.startY + aimGuide.hitY) * 0.5f * 0.28f).coerceIn(-0.07f, 0.07f)
        Vec3(mx, my, 0.01f)
    } else {
        Vec3(0f, 0f, 0.01f)
    }
    val fitDist = remember(viewportAspect, targetYaw, desiredPitch, topDown) {
        fitCarromDistance(viewportAspect, targetYaw, desiredPitch, Vec3(0f, 0f, 0.01f))
    }
    val desiredCam = OrbitCamera(
        yawRad = targetYaw,
        pitchRad = desiredPitch,
        distance = (fitDist * zoomScale).coerceIn(0.95f, 4.2f),
        target = smartTarget,
    )
    val rig = remember { CameraRig(desiredCam) }
    var activeCam by remember { mutableStateOf(rig.current) }
    LaunchedEffect(aspectMeasured) {
        if (aspectMeasured) {
            rig.snapTo(desiredCam)
            activeCam = desiredCam
        }
    }
    val curDesiredCam by rememberUpdatedState(desiredCam)
    val curMatch by rememberUpdatedState(match)
    val curActiveRoom by rememberUpdatedState(activeRoom)

    // Frame loop: smooth camera interpolation + 60 fps physics shot replay
    LaunchedEffect(shooting, simResult) {
        val res = simResult
        var prev = 0L
        var lastPktCount = res?.frames?.firstOrNull()?.count { it.pocketed } ?: 0
        var lastIdx = -1
        while (true) {
            withFrameNanos { ns ->
                if (prev == 0L) prev = ns
                val dt = ((ns - prev) / 1e9f).coerceIn(0f, 0.04f)
                prev = ns
                activeCam = rig.update(curDesiredCam, dt, responsiveness = 6.5f)
                if (shooting && res != null && res.frames.isNotEmpty()) {
                    simFloatFrame = (simFloatFrame + dt * 60f).coerceAtMost(res.frames.lastIndex.toFloat())
                    val idx = simFloatFrame.roundToInt().coerceIn(0, res.frames.lastIndex)
                    if (idx > lastIdx) {
                        val pktNow = res.frames[idx].count { it.pocketed }
                        if (pktNow > lastPktCount) {
                            lastPktCount = pktNow
                            PoolAudio.playPocket()
                        }
                        lastIdx = idx
                    }
                    if (simFloatFrame >= res.frames.lastIndex.toFloat()) {
                        val mNow = curMatch
                        if (isRemoteReplay) {
                            if (mNow.lastEvents.any { it.contains("FOUL") }) MemeAudio.playTrigger("scratch")
                            else if (mNow.lastEvents.any { it.contains("QUEEN") || it.contains("DOUBLE") }) MemeAudio.playTrigger("boom")
                            if (mNow.winnerTeam != null) MemeAudio.playTrigger("win")
                            isRemoteReplay = false
                        } else {
                            val shotInput = CarromEngine.ShotInput(mNow.turnIdx, strikerPos, aimYaw, power)
                            val next = CarromEngine.evaluateShot(mNow, res)
                            if (next.lastEvents.any { it.contains("FOUL") }) MemeAudio.playTrigger("scratch")
                            else if (next.lastEvents.any { it.contains("QUEEN") || it.contains("DOUBLE") }) MemeAudio.playTrigger("boom")
                            if (next.winnerTeam != null) MemeAudio.playTrigger("win")
                            val roomNow = curActiveRoom
                            if (roomNow != null) {
                                seenOnlineShotCount = next.shotCount
                                prevOnlineDiscs = next.discs
                                CarromOnline.saveShot(roomNow, next, shotInput)
                            } else {
                                localMatch = next
                            }
                            strikerPos = next.strikerPos
                            aimYaw = CarromEngine.defaultYaw(next.turnIdx, next.mode)
                        }
                        shooting = false
                        simResult = null
                        simFloatFrame = 0f
                    }
                }
            }
        }
    }

    val scene = CarromSceneState(
        camera = activeCam,
        discs = frameDiscs,
        aimGuide = aimGuide,
        showAim = !shooting && match.winnerTeam == null,
        strikerValid = strikerValid,
        strikerPower = if (shooting) 0f else viewPower,
        aimYaw = viewAimYaw,
        activeSide = CarromEngine.visualSide(match.turnIdx, match.mode),
        isShooting = shooting,
    )

    val canShoot = myTurn && !shooting && strikerValid && match.winnerTeam == null
    val curCanShoot by rememberUpdatedState(canShoot)

    fun fireShot() {
        if (!curCanShoot) return
        val shot = CarromEngine.ShotInput(match.turnIdx, strikerPos, aimYaw, power)
        val res = CarromEngine.simulateShot(match.discs, shot, match.mode)
        PoolAudio.playStrike(power)
        haptic.performHapticFeedback(Hx.land)
        activeRoomId?.let { Live.clearCarromCue(it) }
        isRemoteReplay = false
        simFloatFrame = 0f
        simResult = res
        shooting = true
    }

    fun leaveToLobby() {
        menuOpen = false
        activeRoomId = null
        view = CarromView.LOBBY
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brand.Black)
            .onSizeChanged { sz ->
                if (sz.height > 0 && sz.width > 0) {
                    viewportAspect = sz.width.toFloat() / sz.height.toFloat()
                    aspectMeasured = true
                }
            },
    ) {
        Carrom3DGLView(
            scene = scene,
            modifier = Modifier.fillMaxSize(),
            onAimDelta = { dx, dy ->
                if (!shooting && myTurn && match.winnerTeam == null) {
                    aimYaw -= dx * 0.0046f
                    power = (power + dy * 0.0018f).coerceIn(0.10f, 1.0f)
                }
            },
            onZoom = { scale ->
                zoomScale = (zoomScale / scale).coerceIn(0.62f, 1.35f)
            },
        )

        // Flat top status bar & controls (no title, no nav arrows, back lives in Menu pill)
        Column(
            Modifier
                .fillMaxWidth()
                .background(Brand.Black)
                .statusBarsPadding()
                .padding(horizontal = 24.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BrandPill(
                    label = if (topDown) "3D cam" else "Top cam",
                    fill = Brand.Charcoal,
                    ink = Brand.White,
                ) { topDown = !topDown }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (menuOpen) {
                        if (activeRoomId != null && who in match.players) {
                            BrandPill("Close match", fill = Brand.Charcoal, ink = Brand.White) {
                                activeRoomId?.let { CarromOnline.closeRoom(it) }
                                leaveToLobby()
                            }
                        }
                        BrandPill("Leave", fill = Brand.Charcoal, ink = Brand.White) { leaveToLobby() }
                    }
                    BrandPill("Menu", fill = Brand.Charcoal, ink = Brand.White) { menuOpen = !menuOpen }
                }
            }

            // Bare scoreboard directly on flat black bar
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(Brand.White))
                    BasicText(
                        "W ${match.whiteLeft}",
                        style = brandType(900, 14.sp, if (match.currentTeam == 0 && match.winnerTeam == null) Brand.Orange else Brand.White),
                        maxLines = 1,
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val qLabel = when (match.queenStatus) {
                        CarromEngine.QueenStatus.ON_BOARD -> "QUEEN ON"
                        CarromEngine.QueenStatus.PENDING_COVER -> "COVER QUEEN!"
                        CarromEngine.QueenStatus.COVERED -> if (match.queenTeam == 0) "W + QUEEN" else "B + QUEEN"
                    }
                    BasicText(
                        if (match.winnerTeam != null) "${if (match.winnerTeam == 0) "WHITE" else "BLACK"} WINS!"
                        else "${match.currentPlayer} · $qLabel",
                        style = brandType(
                            900,
                            13.sp,
                            if (match.winnerTeam != null || match.queenStatus == CarromEngine.QueenStatus.PENDING_COVER) Brand.Orange else Brand.White,
                        ),
                        maxLines = 1,
                    )
                    if (match.lastNote.isNotBlank()) {
                        BasicText(match.lastNote, style = brandType(500, 12.sp, Brand.White), maxLines = 1)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        "B ${match.blackLeft}",
                        style = brandType(900, 14.sp, if (match.currentTeam == 1 && match.winnerTeam == null) Brand.Orange else Brand.White),
                        maxLines = 1,
                    )
                    Box(Modifier.size(10.dp).clip(CircleShape).background(Brand.Charcoal))
                }
            }
        }

        // Live reactions & soundboard overlay on online matches
        val roomKey = activeRoomId
        if (roomKey != null) {
            LiveReactionsHost(
                roomKey = roomKey,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp),
            )
        }

        // Flat bottom control dock (Brand colors only, no rounded cards/borders/translucency)
        if (match.winnerTeam != null) {
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brand.Black)
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            ) {
                BrandPill("Rematch", fill = Brand.Orange, ink = Brand.Black) {
                    val next = CarromEngine.newMatch(match.mode, match.players)
                    if (activeRoom != null) {
                        CarromOnline.createRoom(who, match.mode, match.players) { rid ->
                            if (rid != null) activeRoomId = rid
                        }
                    } else {
                        localMatch = next
                    }
                    strikerPos = 0f
                    aimYaw = CarromEngine.defaultYaw(0, match.mode)
                }
                BrandPill("Lobby", fill = Brand.Charcoal, ink = Brand.White) { leaveToLobby() }
            }
        } else if (myTurn && !shooting) {
            val sliderKey = activeRoomId to activeRoom?.id
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brand.Black)
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    BasicText(
                        if (strikerValid) "STRIKER BASELINE" else "BLOCKED · SLIDE CLEAR",
                        style = brandType(700, 12.sp, if (strikerValid) Brand.White else Brand.Orange),
                        maxLines = 1,
                    )
                    BasicText(
                        "POWER ${(power * 100).roundToInt()}%",
                        style = brandType(700, 12.sp, Brand.White),
                        maxLines = 1,
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CarromSlider(
                        value = ((strikerPos / CarromEngine.BASELINE_HALF_SPAN) * 0.5f + 0.5f).coerceIn(0f, 1f),
                        accent = if (strikerValid) Brand.White else Brand.Orange,
                        key = sliderKey,
                        modifier = Modifier.weight(1.2f),
                    ) { frac ->
                        strikerPos = ((frac - 0.5f) * 2f * CarromEngine.BASELINE_HALF_SPAN)
                            .coerceIn(-CarromEngine.BASELINE_HALF_SPAN, CarromEngine.BASELINE_HALF_SPAN)
                    }
                    CarromSlider(
                        value = power,
                        accent = Brand.Orange,
                        key = sliderKey,
                        modifier = Modifier.weight(0.8f),
                    ) { frac ->
                        power = frac.coerceIn(0.08f, 1.0f)
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        "Drag board to aim, pinch to zoom",
                        style = brandType(500, 12.sp, Brand.White),
                        maxLines = 1,
                    )
                    BrandPill(
                        label = if (strikerValid) "Strike" else "Blocked",
                        fill = if (strikerValid) Brand.Orange else Brand.Charcoal,
                        ink = if (strikerValid) Brand.Black else Brand.White,
                        onTap = { fireShot() },
                    )
                }
            }
        } else {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp)
                    .clip(CircleShape)
                    .background(Brand.Black)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    if (shooting) "SHOOTING…" else "${match.currentPlayer} IS AIMING…",
                    style = brandType(900, 13.sp, Brand.White),
                    maxLines = 1,
                )
            }
        }
    }
}

/** Tactile flat slider bar using Brand.kt colors only. */
@Composable
private fun CarromSlider(
    value: Float,
    accent: Color,
    key: Any? = Unit,
    modifier: Modifier = Modifier,
    onChange: (Float) -> Unit,
) {
    val curOnChange by rememberUpdatedState(onChange)
    val clamped = value.coerceIn(0f, 1f)
    BoxWithConstraints(
        modifier
            .height(28.dp)
            .clip(CircleShape)
            .background(Brand.Charcoal)
            .pointerInput(key) {
                detectTapGestures { pos ->
                    if (size.width > 0) curOnChange((pos.x / size.width).coerceIn(0f, 1f))
                }
            }
            .pointerInput(key) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    if (size.width > 0) curOnChange((change.position.x / size.width).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val w = constraints.maxWidth.toFloat()
        val thumbPx = 22f
        val xOff = ((w - thumbPx) * clamped).roundToInt().coerceAtLeast(0)
        Box(
            Modifier
                .fillMaxWidth(clamped)
                .height(6.dp)
                .padding(start = 6.dp)
                .clip(CircleShape)
                .background(accent),
        )
        Box(
            Modifier
                .offset { IntOffset(xOff, 0) }
                .size(18.dp)
                .clip(CircleShape)
                .background(accent),
        )
    }
}
