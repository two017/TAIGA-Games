package app.taiga.games

import android.opengl.GLSurfaceView
import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.taiga.games.engine3d.CameraRig
import app.taiga.games.engine3d.MarbleRaceGLRenderer
import app.taiga.games.engine3d.MarbleRaceSceneState
import app.taiga.games.engine3d.MarbleRenderItem
import app.taiga.games.engine3d.OrbitCamera
import app.taiga.games.engine3d.Vec3
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.ceil

private enum class MarbleView { SETUP, PLAY }

private enum class MarbleCamMode(val label: String) {
    LEAD("Lead"),
    PACK("Pack"),
    ORBIT("Orbit"),
}

private fun MarbleRaceEngine.TrackPreset.shortLabel(): String = when (this) {
    MarbleRaceEngine.TrackPreset.HAIRPIN -> "Hairpin"
    MarbleRaceEngine.TrackPreset.SPLIT_CANYON -> "Canyon"
    MarbleRaceEngine.TrackPreset.PINBALL -> "Pinball"
    MarbleRaceEngine.TrackPreset.SPIRAL -> "Spiral"
}

@Composable
fun MarbleRaceScreen(
    who: String,
    onlineReady: Boolean = false,
    onBack: () -> Unit,
) {
    var view by remember { mutableStateOf(MarbleView.SETUP) }
    var preset by remember { mutableStateOf(MarbleRaceEngine.TrackPreset.HAIRPIN) }
    var seed by remember { mutableLongStateOf(2026L) }
    var race by remember { mutableStateOf(MarbleRaceEngine.startRace(seed, preset)) }
    var running by remember { mutableStateOf(false) }
    var camMode by remember { mutableStateOf(MarbleCamMode.LEAD) }
    var orbitYaw by remember { mutableFloatStateOf(PI.toFloat()) }
    var orbitPitch by remember { mutableFloatStateOf(0.55f) }
    var menuOpen by remember { mutableStateOf(false) }

    // Shared RTDB room for synchronized countdown & marble picks
    var roomId by remember { mutableStateOf<String?>(null) }
    var marbleRoom by remember { mutableStateOf<Live.MarbleRoom?>(null) }
    var countdownLeft by remember { mutableIntStateOf(0) }
    var lastStartedAt by remember { mutableLongStateOf(0L) }

    LaunchedEffect(LiveNav.marbleRoomId) {
        val nav = LiveNav.marbleRoomId
        if (!nav.isNullOrBlank()) {
            roomId = nav
            LiveNav.marbleRoomId = null
            view = MarbleView.PLAY
        }
    }

    LaunchedEffect(roomId) {
        Live.setRoom(roomId ?: "")
    }
    DisposableEffect(Unit) {
        onDispose { Live.setRoom("") }
    }

    DisposableEffect(roomId, onlineReady) {
        val rid = roomId
        val stop = if (rid != null && onlineReady) {
            Live.listenMarbleRoom(rid) { mr -> marbleRoom = mr }
        } else {
            marbleRoom = null
            ({})
        }
        onDispose { stop() }
    }

    LaunchedEffect(marbleRoom?.preset, marbleRoom?.seed, marbleRoom?.status, marbleRoom?.startAt) {
        val mr = marbleRoom ?: return@LaunchedEffect
        val targetPreset = MarbleRaceEngine.TrackPreset.entries.firstOrNull { it.name == mr.preset } ?: preset
        val changedTrack = targetPreset != preset || mr.seed != seed
        if (changedTrack) {
            preset = targetPreset
            seed = mr.seed
            race = MarbleRaceEngine.startRace(seed, preset)
            running = false
        }
        if (mr.status == "countdown" && mr.startAt > 0L && mr.startAt != lastStartedAt) {
            if (race.time > 0f || race.finished) {
                race = MarbleRaceEngine.startRace(seed, preset)
            }
            running = false
            while (true) {
                val remMs = mr.startAt - System.currentTimeMillis()
                if (remMs <= 0L) {
                    countdownLeft = 0
                    lastStartedAt = mr.startAt
                    running = true
                    break
                }
                countdownLeft = ceil(remMs / 1000.0).toInt().coerceIn(1, 5)
                delay(100)
            }
        } else if (mr.status == "lobby") {
            countdownLeft = 0
        }
    }

    if (view == MarbleView.SETUP) {
        BackHandler(onBack = onBack)
        SetupPoster(
            who = who,
            word = "MARBLE RACE",
            players = EXTENDED_PLAYERS.filter { it != who }.map { p ->
                Choice(p, true) {}
            },
            modes = MarbleRaceEngine.TrackPreset.entries.map { tp ->
                Choice(tp.shortLabel(), tp == preset) {
                    preset = tp
                    race = MarbleRaceEngine.startRace(seed, tp)
                }
            },
            settings = emptyList(),
            onBack = onBack,
            offline = {
                roomId = null
                marbleRoom = null
                countdownLeft = 0
                running = false
                menuOpen = false
                race = MarbleRaceEngine.startRace(seed, preset)
                view = MarbleView.PLAY
            },
            online = if (!onlineReady) null else ({
                val rid = "mr_${System.currentTimeMillis()}"
                roomId = rid
                running = false
                menuOpen = false
                race = MarbleRaceEngine.startRace(seed, preset)
                Live.publishMarbleRoom(rid, who, preset.name, seed, "lobby", 0L)
                view = MarbleView.PLAY
            }),
            note = if (!onlineReady) "Claim seat to host a shared room." else "",
            look = CharcoalLook,
            action = "Seed #$seed" to {
                seed += 7L
                race = MarbleRaceEngine.startRace(seed, preset)
            },
        )
        return
    }

    fun leaveToSetup() {
        running = false
        roomId = null
        marbleRoom = null
        countdownLeft = 0
        menuOpen = false
        view = MarbleView.SETUP
    }

    BackHandler { leaveToSetup() }

    val isHost = roomId == null || marbleRoom == null || marbleRoom?.host == who || marbleRoom?.host.isNullOrBlank()
    val picksByMarble = remember(marbleRoom?.picks) {
        marbleRoom?.picks?.entries?.groupBy({ it.value }, { it.key }).orEmpty()
    }

    val finishArch = remember(preset) { MarbleRaceGLRenderer.buildFinishArch(preset) }
    val funnelPos = remember(preset) { MarbleRaceGLRenderer.buildFunnelPos(preset) }

    val renderer = remember { MarbleRaceGLRenderer() }
    val rig = remember {
        CameraRig(OrbitCamera(yawRad = PI.toFloat(), pitchRad = 0.55f, distance = 4.2f, target = Vec3(0.5f, 0f, 0f)))
    }
    var activeCam by remember { mutableStateOf(rig.current) }

    LaunchedEffect(running, seed, preset) {
        var prev = 0L
        while (true) {
            withFrameNanos { ns ->
                if (prev == 0L) prev = ns
                val dt = ((ns - prev) / 1e9f).coerceIn(0f, 0.04f)
                prev = ns
                if (running && !race.finished) {
                    val next = MarbleRaceEngine.step(race, dt)
                    if (next.lastBumperHit) {
                        PoolAudio.playRailHit(0.65f)
                        MemeAudio.playTrigger("bumper", cooldownMs = 1600L)
                    } else if (next.lastCollisionCount > 0) PoolAudio.playBallHit(0.45f)
                    race = next
                    if (race.finished) {
                        running = false
                        MemeAudio.playTrigger("win")
                    }
                }
                val board = MarbleRaceEngine.leaderboard(race)
                val leader = board.firstOrNull()
                val desired = when (camMode) {
                    MarbleCamMode.LEAD -> {
                        val t = if (leader != null) Vec3(leader.x, leader.y, leader.z) else Vec3(0f, 0f, 0f)
                        val tp = leader?.let { MarbleRaceEngine.trackPoint(it.s, preset) }
                        val yaw = if (tp != null) CameraRig.followHeading(tp.tx, tp.ty, PI.toFloat()) else PI.toFloat()
                        OrbitCamera(
                            yawRad = yaw + if (race.finished) 0.65f else 0.14f,
                            pitchRad = if (race.finished) 0.42f else 0.50f,
                            distance = if (race.finished) 3.4f else 4.2f,
                            target = t,
                        )
                    }
                    MarbleCamMode.PACK -> {
                        val cx = race.marbles.map { it.x }.average().toFloat()
                        val cy = race.marbles.map { it.y }.average().toFloat()
                        val cz = race.marbles.map { it.z }.average().toFloat()
                        OrbitCamera(
                            yawRad = PI.toFloat() * 0.72f,
                            pitchRad = 0.68f,
                            distance = 6.0f,
                            target = Vec3(cx, cy, cz),
                        )
                    }
                    MarbleCamMode.ORBIT -> {
                        val t = if (leader != null) Vec3(leader.x, leader.y, leader.z) else Vec3(0f, 0f, 0f)
                        OrbitCamera(
                            yawRad = orbitYaw,
                            pitchRad = orbitPitch,
                            distance = 4.8f,
                            target = t,
                        )
                    }
                }
                activeCam = rig.update(desired, dt, responsiveness = 4.8f)
            }
        }
    }

    val obstacleVisuals = remember(race.obstacles, preset) {
        MarbleRaceGLRenderer.buildObstacleVisuals(preset, race.obstacles)
    }

    renderer.scene = MarbleRaceSceneState(
        camera = activeCam,
        marbles = race.marbles.map {
            MarbleRenderItem(it.x, it.y, it.z, it.r, it.g, it.b, MarbleRaceEngine.MARBLE_R, it.rollS, it.rollLat)
        },
        preset = preset,
        obstacles = obstacleVisuals,
        finishArch = finishArch,
        funnelPos = funnelPos,
    )

    val viewRef = remember { arrayOfNulls<GLSurfaceView>(1) }
    DisposableEffect(Unit) {
        onDispose { viewRef[0]?.onPause() }
    }

    val board = remember(race) { MarbleRaceEngine.leaderboard(race) }

    Box(Modifier.fillMaxSize().background(Brand.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                object : GLSurfaceView(ctx) {
                    private var lx = 0f
                    private var ly = 0f
                    init {
                        setEGLContextClientVersion(3)
                        setEGLConfigChooser(8, 8, 8, 8, 24, 0)
                        setRenderer(renderer)
                        renderMode = RENDERMODE_CONTINUOUSLY
                    }
                    override fun onTouchEvent(ev: MotionEvent): Boolean {
                        when (ev.actionMasked) {
                            MotionEvent.ACTION_DOWN -> { lx = ev.x; ly = ev.y }
                            MotionEvent.ACTION_MOVE -> {
                                camMode = MarbleCamMode.ORBIT
                                orbitYaw -= (ev.x - lx) * 0.008f
                                orbitPitch = (orbitPitch + (ev.y - ly) * 0.006f).coerceIn(0.22f, 1.38f)
                                lx = ev.x; ly = ev.y
                            }
                        }
                        return true
                    }
                }.also { viewRef[0] = it }
            },
        )

        // Flat top HUD bar (no title, no nav arrows, back lives in Menu pill)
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
                val nextCam = when (camMode) {
                    MarbleCamMode.LEAD -> MarbleCamMode.PACK
                    MarbleCamMode.PACK -> MarbleCamMode.ORBIT
                    MarbleCamMode.ORBIT -> MarbleCamMode.LEAD
                }
                BrandPill(camMode.label, fill = Brand.Orange, ink = Brand.Black) { camMode = nextCam }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (menuOpen) {
                        if (isHost) {
                            BrandPill("Seed #$seed", fill = Brand.Charcoal, ink = Brand.White) {
                                seed += 7L
                                race = MarbleRaceEngine.startRace(seed, preset)
                                running = false
                                roomId?.let { rid ->
                                    Live.publishMarbleRoom(rid, marbleRoom?.host ?: who, preset.name, seed, "lobby", 0L)
                                }
                            }
                        }
                        if (onlineReady) {
                            BrandPill(
                                label = if (roomId == null) "Open room" else "Exit room",
                                fill = Brand.Charcoal,
                                ink = Brand.White,
                            ) {
                                if (roomId == null) {
                                    val rid = "mr_${System.currentTimeMillis()}"
                                    roomId = rid
                                    Live.publishMarbleRoom(rid, who, preset.name, seed, "lobby", 0L)
                                } else {
                                    roomId = null
                                    marbleRoom = null
                                    countdownLeft = 0
                                }
                                menuOpen = false
                            }
                        }
                        BrandPill("Leave", fill = Brand.Charcoal, ink = Brand.White) { leaveToSetup() }
                    }
                    BrandPill("Menu", fill = Brand.Charcoal, ink = Brand.White) { menuOpen = !menuOpen }
                }
            }

            // Bare live standings strip directly on flat black bar (tap any marble in a shared room to pick)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                board.forEachIndexed { idx, m ->
                    val backers = picksByMarble[m.name].orEmpty()
                    val myPick = who in backers
                    Row(
                        Modifier
                            .pointerInput(roomId, marbleRoom?.host, m.name) {
                                detectTapGestures {
                                    roomId?.let { Live.pickMarble(it, m.name) }
                                }
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        BasicText(
                            "${idx + 1}",
                            style = brandType(900, 13.sp, if (idx == 0) Brand.Orange else Brand.White),
                            maxLines = 1,
                        )
                        Box(Modifier.size(9.dp).clip(CircleShape).background(Color(m.r, m.g, m.b)))
                        BasicText(
                            m.name,
                            style = brandType(
                                if (myPick || m.name == who) 900 else 700,
                                13.sp,
                                if (myPick || m.name == who) Brand.Orange else Brand.White,
                            ),
                            maxLines = 1,
                        )
                        if (backers.isNotEmpty()) {
                            BasicText(
                                "(${backers.joinToString(",")})",
                                style = brandType(500, 12.sp, Brand.White),
                                maxLines = 1,
                            )
                        }
                        if (m.finishTime != null) {
                            BasicText(
                                String.format("%.2fs", m.finishTime),
                                style = brandType(500, 12.sp, Brand.White),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            val rid = roomId
            if (rid != null && onlineReady && menuOpen) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EXTENDED_PLAYERS.filter { it != who }.forEach { friend ->
                        BrandPill("Invite $friend", fill = Brand.Charcoal, ink = Brand.White) {
                            Live.sendChallenge(friend, "Marble Race", rid)
                        }
                    }
                }
            }
        }

        // Synchronized 3-2-1 countdown band (flat black, bare 128sp numeral)
        if (countdownLeft > 0) {
            Column(
                Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .background(Brand.Black)
                    .padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BasicText("STARTING TOGETHER", style = brandType(900, 13.sp, Brand.White), maxLines = 1)
                BasicText("$countdownLeft", style = brandType(900, 128.sp, Brand.Orange), maxLines = 1)
            }
        }

        // Live reactions inside a shared room
        val activeRid = roomId
        if (activeRid != null && onlineReady) {
            LiveReactionsHost(
                roomKey = "marble_$activeRid",
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 14.dp, bottom = 78.dp)
                    .widthIn(max = 260.dp),
            )
        }

        // Flat bottom control bar
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brand.Black)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                when {
                    countdownLeft > 0 -> "STARTING IN $countdownLeft"
                    race.finished -> "WINNER ${race.winner ?: "-"}"
                    running -> String.format("RACING %.1fs", race.time)
                    else -> "${preset.shortLabel().uppercase()} READY"
                },
                style = brandType(900, 13.sp, if (race.finished) Brand.Orange else Brand.White),
                maxLines = 1,
            )
            if (running) {
                if (roomId == null) {
                    BrandPill("Pause", fill = Brand.White, ink = Brand.Black) { running = false }
                }
            } else {
                val btnLabel = when {
                    roomId != null && !isHost -> "Waiting"
                    roomId != null -> if (race.finished) "Race again" else "Start for all"
                    race.finished -> "Race again"
                    else -> "Start race"
                }
                val canStart = roomId == null || isHost
                BrandPill(
                    label = btnLabel,
                    fill = if (canStart) Brand.Orange else Brand.Charcoal,
                    ink = if (canStart) Brand.Black else Brand.White,
                ) {
                    val rid = roomId
                    if (rid != null) {
                        if (!isHost) return@BrandPill
                        val nextSeed = if (race.finished) seed + 1L else seed
                        seed = nextSeed
                        race = MarbleRaceEngine.startRace(nextSeed, preset)
                        Live.publishMarbleRoom(
                            rid,
                            marbleRoom?.host ?: who,
                            preset.name,
                            nextSeed,
                            "countdown",
                            System.currentTimeMillis() + 3500L,
                        )
                    } else {
                        if (race.finished) {
                            seed += 1L
                            race = MarbleRaceEngine.startRace(seed, preset)
                        }
                        running = true
                    }
                }
            }
        }
    }
}
