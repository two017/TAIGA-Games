package app.taiga.games

import android.opengl.GLSurfaceView
import android.view.MotionEvent
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import kotlin.math.PI

private enum class MarbleCamMode(val label: String) {
    LEAD("LEAD"),
    PACK("PACK"),
    ORBIT("ORBIT"),
}

@Composable
fun MarbleRaceScreen(
    who: String,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    var seed by remember { mutableLongStateOf(2026L) }
    var race by remember { mutableStateOf(MarbleRaceEngine.startRace(seed)) }
    var running by remember { mutableStateOf(false) }
    var camMode by remember { mutableStateOf(MarbleCamMode.LEAD) }
    var orbitYaw by remember { mutableFloatStateOf(PI.toFloat()) }
    var orbitPitch by remember { mutableFloatStateOf(0.55f) }

    val trackSegments = remember {
        val samples = MarbleRaceEngine.buildTrackSamples(92)
        MarbleRaceGLRenderer.buildSegments(
            samples.map { it.s to (it.x to it.y) },
            MarbleRaceEngine.TRACK_HALF_W,
        )
    }

    val renderer = remember { MarbleRaceGLRenderer(trackSegments) }
    val rig = remember {
        CameraRig(OrbitCamera(yawRad = PI.toFloat(), pitchRad = 0.55f, distance = 4.2f, target = Vec3(0.5f, 0f, 0f)))
    }
    var activeCam by remember { mutableStateOf(rig.current) }

    LaunchedEffect(running, seed) {
        var prev = 0L
        while (true) {
            withFrameNanos { ns ->
                if (prev == 0L) prev = ns
                val dt = ((ns - prev) / 1e9f).coerceIn(0f, 0.04f)
                prev = ns
                if (running && !race.finished) {
                    race = MarbleRaceEngine.step(race, dt)
                    if (race.finished) running = false
                }
                val board = MarbleRaceEngine.leaderboard(race)
                val leader = board.firstOrNull()
                val desired = when (camMode) {
                    MarbleCamMode.LEAD -> {
                        val t = if (leader != null) Vec3(leader.x, leader.y, leader.z) else Vec3(0f, 0f, 0f)
                        OrbitCamera(
                            yawRad = PI.toFloat() + 0.18f,
                            pitchRad = 0.52f,
                            distance = 3.6f,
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
                            distance = 5.4f,
                            target = Vec3(cx, cy, cz),
                        )
                    }
                    MarbleCamMode.ORBIT -> {
                        val t = if (leader != null) Vec3(leader.x, leader.y, leader.z) else Vec3(0f, 0f, 0f)
                        OrbitCamera(
                            yawRad = orbitYaw,
                            pitchRad = orbitPitch,
                            distance = 4.5f,
                            target = t,
                        )
                    }
                }
                activeCam = rig.update(desired, dt, responsiveness = 4.8f)
            }
        }
    }

    renderer.scene = MarbleRaceSceneState(
        camera = activeCam,
        marbles = race.marbles.map {
            MarbleRenderItem(it.x, it.y, it.z, it.r, it.g, it.b, MarbleRaceEngine.MARBLE_R)
        },
        trackLen = MarbleRaceEngine.TRACK_LEN,
        trackHalfW = MarbleRaceEngine.TRACK_HALF_W,
    )

    val viewRef = remember { arrayOfNulls<GLSurfaceView>(1) }
    DisposableEffect(Unit) {
        onDispose { viewRef[0]?.onPause() }
    }

    val board = remember(race) { MarbleRaceEngine.leaderboard(race) }

    Box(Modifier.fillMaxSize().background(Black)) {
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

        // Top HUD
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Pill("BACK", Paper, Black, onTap = onBack)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val nextCam = when (camMode) {
                        MarbleCamMode.LEAD -> MarbleCamMode.PACK
                        MarbleCamMode.PACK -> MarbleCamMode.ORBIT
                        MarbleCamMode.ORBIT -> MarbleCamMode.LEAD
                    }
                    Pill(camMode.label, Orange, Black) { camMode = nextCam }
                    Pill("SEED #$seed", Paper.copy(alpha = 0.9f), Black) {
                        seed += 7L
                        race = MarbleRaceEngine.startRace(seed)
                        running = false
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            // Compact live leaderboard
            Column(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Black.copy(alpha = 0.72f))
                    .border(1.dp, Paper.copy(alpha = 0.2f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                board.forEachIndexed { idx, m ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BasicText("${idx + 1}", style = geo(700, 10.sp, if (idx == 0) Orange else Paper.copy(alpha = 0.6f)))
                        Box(Modifier.size(8.dp).clip(CircleShape).background(Color(m.r, m.g, m.b)))
                        BasicText(m.name, style = sans(800, 11.sp, if (m.name == who) Orange else Paper))
                        if (m.finishTime != null) {
                            BasicText(String.format("%.2fs", m.finishTime), style = geo(600, 9.sp, Paper.copy(alpha = 0.75f)))
                        }
                    }
                }
            }
        }

        // Bottom control bar
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Black.copy(alpha = 0.78f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                BasicText(
                    when {
                        race.finished -> "WINNER · ${race.winner ?: "-"}"
                        running -> String.format("RACING · %.1fs", race.time)
                        else -> "READY · 3D TRACK"
                    },
                    style = geo(700, 11.sp, if (race.finished) Orange else Paper, tracking = 0.8.sp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (running) {
                    Pill("PAUSE", Paper, Black) { running = false }
                } else {
                    Pill(if (race.finished) "RACE AGAIN" else "START RACE", Orange, Black) {
                        if (race.finished) {
                            seed += 1L
                            race = MarbleRaceEngine.startRace(seed)
                        }
                        running = true
                    }
                }
            }
        }
    }
}
