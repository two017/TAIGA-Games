package app.taiga.games.engine3d

import app.taiga.games.Pool3D
import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sqrt

data class BallRenderState(
    val id: Int,
    val x: Float,
    val y: Float,
    val z: Float,
    val qx: Float,
    val qy: Float,
    val qz: Float,
    val qw: Float,
    val scale: Float = 1f,
    val alpha: Float = 1f,
)

data class Pool3DSceneState(
    val halfW: Float,
    val halfH: Float,
    val ballR: Float,
    val railTopZ: Float,
    val pocketR: Float,
    val balls: List<BallRenderState>,
    val camera: OrbitCamera,
    val aimYaw: Float,
    val elevRad: Float,
    val tipX: Float = 0f,
    val tipY: Float = 0f,
    val powerFrac: Float,
    val cuePullback: Float,
    val cueAlpha: Float = 1f,
    val showCue: Boolean,
    val showAimGuide: Boolean = true,
    val ballInHand: Boolean,
    val kitchenOnly: Boolean,
    val accentRgb: FloatArray = floatArrayOf(1f, 0.24f, 0f),
    val aimEndX: Float = 0f,
    val aimEndY: Float = 0f,
    val showGhost: Boolean = false,
    val wrongAim: Boolean = false,
    val glow: List<Pair<Float, Float>> = emptyList(),
    val landX: Float = Float.NaN,
    val landY: Float = Float.NaN,
    val hasAimEnd: Boolean = false,
    val objEndX: Float = 0f,
    val objEndY: Float = 0f,
    val hasObjPath: Boolean = false,
    val cueDeflectX: Float = 0f,
    val cueDeflectY: Float = 0f,
    val hasCueDeflect: Boolean = false,
    val cuePath: List<Pair<Float, Float>> = emptyList(),
    val objPath: List<Pair<Float, Float>> = emptyList(),
    val deflectPath: List<Pair<Float, Float>> = emptyList(),
    val tableCallText: String = "",
    val tableCallIsFoul: Boolean = false,
    val isSnooker: Boolean = false,
)

private class GpuMesh(data: MeshData) {
    val indexCount = data.indices.size
    val vbo: Int
    val ibo: Int

    init {
        val bufs = IntArray(2)
        GLES30.glGenBuffers(2, bufs, 0)
        vbo = bufs[0]; ibo = bufs[1]
        val vb: FloatBuffer = ByteBuffer.allocateDirect(data.vertices.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(data.vertices); position(0)
            }
        val ib: ShortBuffer = ByteBuffer.allocateDirect(data.indices.size * 2)
            .order(ByteOrder.nativeOrder()).asShortBuffer().apply {
                put(data.indices); position(0)
            }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.vertices.size * 4, vb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, data.indices.size * 2, ib, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    fun draw(posLoc: Int, normLoc: Int, uvLoc: Int) {
        val stride = Mesh3D.FLOATS_PER_VERTEX * 4
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glEnableVertexAttribArray(posLoc)
        GLES30.glVertexAttribPointer(posLoc, 3, GLES30.GL_FLOAT, false, stride, 0)
        if (normLoc >= 0) {
            GLES30.glEnableVertexAttribArray(normLoc)
            GLES30.glVertexAttribPointer(normLoc, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
        }
        if (uvLoc >= 0) {
            GLES30.glEnableVertexAttribArray(uvLoc)
            GLES30.glVertexAttribPointer(uvLoc, 2, GLES30.GL_FLOAT, false, stride, 6 * 4)
        }
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        GLES30.glDisableVertexAttribArray(posLoc)
        if (normLoc >= 0) GLES30.glDisableVertexAttribArray(normLoc)
        if (uvLoc >= 0) GLES30.glDisableVertexAttribArray(uvLoc)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }
}

/**
 * OpenGL ES 3.0 bar-box Pool 3D renderer:
 * - Segmented rails with real embedded corner and side pocket cutouts
 * - Brushed metallic (chrome-steel/brass) pocket castings and outer rail trim
 * - Tapered conical bar-box legs with flared leveling feet + foot ball-return slot
 * - Moody atmospheric pool-hall room (wood plank floor, distant wainscot walls, warm volumetric fog)
 * - Glossy PBR-style Blinn-Phong + Fresnel + hemisphere-lit billiard balls with exact quaternion roll
 * - Right-handed cue stick that elevates upward (+rotateY), clears rails/balls, and tracks true left/right English
 */
class Pool3DGLRenderer : GLSurfaceView.Renderer {
    @Volatile
    var scene: Pool3DSceneState? = null

    private var program = 0
    private var shadowProgram = 0
    private var uMvp = 0
    private var uModel = 0
    private var uLight1 = 0
    private var uLight2 = 0
    private var uLight3 = 0
    private var uEyePos = 0
    private var uUseTex = 0
    private var uTex = 0
    private var uBaseColor = 0
    private var uSpecular = 0
    private var uShininess = 0
    private var uFresnel = 0
    private var uMetallic = 0
    private var uAlpha = 0
    private var uFogColor = 0
    private var uFogStart = 0
    private var uFogEnd = 0
    private var uUnlit = 0

    private var suMvp = 0
    private var suTex = 0
    private var suAlpha = 0

    private lateinit var sphereMesh: GpuMesh
    private lateinit var floorMesh: GpuMesh
    private lateinit var wallLongMesh: GpuMesh
    private lateinit var wallShortMesh: GpuMesh
    private lateinit var feltMesh: GpuMesh
    private lateinit var railHalfLongLMesh: GpuMesh
    private lateinit var railHalfLongRMesh: GpuMesh
    private lateinit var railShortMesh: GpuMesh
    private lateinit var trimHalfLongMesh: GpuMesh
    private lateinit var trimShortMesh: GpuMesh
    private lateinit var apronMesh: GpuMesh
    private lateinit var apronEndSlotMesh: GpuMesh
    private lateinit var legMesh: GpuMesh
    private lateinit var footMesh: GpuMesh
    private lateinit var pocketWellMesh: GpuMesh
    private lateinit var pocketHoleMesh: GpuMesh
    private lateinit var chalkMesh: GpuMesh
    private lateinit var diamondMesh: GpuMesh
    private lateinit var shadowMesh: GpuMesh
    private lateinit var cueShadowMesh: GpuMesh
    private lateinit var cushionMeshes: List<GpuMesh>
    private lateinit var snookerCushionMeshes: List<GpuMesh>
    private lateinit var pocketHardware: List<Pair<List<GpuMesh>, List<GpuMesh>>>
    private lateinit var cueShaftMesh: GpuMesh
    private lateinit var cueButtMesh: GpuMesh
    private lateinit var cueFerruleMesh: GpuMesh
    private lateinit var cueTipMesh: GpuMesh
    private lateinit var ringMesh: GpuMesh
    private lateinit var aimSegMesh: GpuMesh

    private val ballTex = IntArray(16)
    private val snookerTex = HashMap<Int, Int>()
    private var feltTex = 0
    private var walnutTex = 0
    private var floorTex = 0
    private var shadowTex = 0
    private var kitchenHatchTex = 0
    private var callDecalTex = 0
    private var lastCallKey = ""
    private lateinit var kitchenQuadMesh: GpuMesh
    private lateinit var snookerDDiscMesh: GpuMesh
    private lateinit var snookerDArcMesh: GpuMesh
    private lateinit var callDecalMesh: GpuMesh

    private var viewW = 1
    private var viewH = 1

    private var builtHalfW = 0f
    private var builtHalfH = 0f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // Warm moody charcoal-amber haze matches the atmospheric fog color seamlessly
        GLES30.glClearColor(0.082f, 0.074f, 0.068f, 1f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        program = buildProgram(MAIN_VERT, MAIN_FRAG)
        uMvp = GLES30.glGetUniformLocation(program, "uMvp")
        uModel = GLES30.glGetUniformLocation(program, "uModel")
        uLight1 = GLES30.glGetUniformLocation(program, "uLight1")
        uLight2 = GLES30.glGetUniformLocation(program, "uLight2")
        uLight3 = GLES30.glGetUniformLocation(program, "uLight3")
        uEyePos = GLES30.glGetUniformLocation(program, "uEyePos")
        uUseTex = GLES30.glGetUniformLocation(program, "uUseTex")
        uTex = GLES30.glGetUniformLocation(program, "uTex")
        uBaseColor = GLES30.glGetUniformLocation(program, "uBaseColor")
        uSpecular = GLES30.glGetUniformLocation(program, "uSpecular")
        uShininess = GLES30.glGetUniformLocation(program, "uShininess")
        uFresnel = GLES30.glGetUniformLocation(program, "uFresnel")
        uMetallic = GLES30.glGetUniformLocation(program, "uMetallic")
        uAlpha = GLES30.glGetUniformLocation(program, "uAlpha")
        uFogColor = GLES30.glGetUniformLocation(program, "uFogColor")
        uFogStart = GLES30.glGetUniformLocation(program, "uFogStart")
        uFogEnd = GLES30.glGetUniformLocation(program, "uFogEnd")
        uUnlit = GLES30.glGetUniformLocation(program, "uUnlit")

        shadowProgram = buildProgram(SHADOW_VERT, SHADOW_FRAG)
        suMvp = GLES30.glGetUniformLocation(shadowProgram, "uMvp")
        suTex = GLES30.glGetUniformLocation(shadowProgram, "uTex")
        suAlpha = GLES30.glGetUniformLocation(shadowProgram, "uAlpha")

        sphereMesh = GpuMesh(Mesh3D.sphere(24, 36))
        floorMesh = GpuMesh(Mesh3D.quadXY(5.6f, 5.6f, 7.0f, 7.0f))
        wallLongMesh = GpuMesh(Mesh3D.box(8.8f, 0.12f, 2.4f))
        wallShortMesh = GpuMesh(Mesh3D.box(0.12f, 7.2f, 2.4f))
        shadowMesh = GpuMesh(Mesh3D.quadXY(1f, 1f))
        cueShadowMesh = GpuMesh(Mesh3D.quadXY(0.58f, 0.015f))
        diamondMesh = GpuMesh(Mesh3D.discXY(0.0068f, 4))
        ringMesh = GpuMesh(Mesh3D.discXY(1f, 32))
        aimSegMesh = GpuMesh(Mesh3D.box(1f, 0.0038f, 0.0018f))
        legMesh = GpuMesh(Mesh3D.taperedVerticalZ(0.072f, 0.044f, 0.62f, 22))
        footMesh = GpuMesh(Mesh3D.taperedVerticalZ(0.056f, 0.074f, 0.036f, 22))
        chalkMesh = GpuMesh(Mesh3D.box(0.023f, 0.023f, 0.021f))
        apronEndSlotMesh = GpuMesh(Mesh3D.box(0.018f, 0.24f, 0.068f))

        // 4-part cue stick extending backward along -X from tip at (0,0,0)
        cueTipMesh = GpuMesh(Mesh3D.taperedStick(0.0056f, 0.0061f, 0.011f, 14))
        cueFerruleMesh = GpuMesh(Mesh3D.taperedStick(0.0061f, 0.0066f, 0.022f, 14))
        cueShaftMesh = GpuMesh(Mesh3D.taperedStick(0.0066f, 0.0112f, 0.60f, 16))
        cueButtMesh = GpuMesh(Mesh3D.taperedStick(0.0112f, 0.0160f, 0.66f, 16))

        for (id in 0..15) {
            val bmp = PoolBallTextures.ballTexture(id)
            ballTex[id] = uploadTexture(bmp, repeat = false)
            bmp.recycle()
        }
        // Snooker textures: 101 shared crimson red + 202..207 colors
        listOf(101, 202, 203, 204, 205, 206, 207).forEach { id ->
            val bmp = PoolBallTextures.snookerBallTexture(id)
            snookerTex[id] = uploadTexture(bmp, repeat = false)
            bmp.recycle()
        }
        PoolBallTextures.feltTexture().let { feltTex = uploadTexture(it, repeat = true); it.recycle() }
        PoolBallTextures.walnutTexture().let { walnutTex = uploadTexture(it, repeat = true); it.recycle() }
        PoolBallTextures.floorPlankTexture().let { floorTex = uploadTexture(it, repeat = true); it.recycle() }
        PoolBallTextures.shadowTexture().let { shadowTex = uploadTexture(it, repeat = false); it.recycle() }
        PoolBallTextures.kitchenHatchTexture().let { kitchenHatchTex = uploadTexture(it, repeat = true); it.recycle() }
        callDecalTex = uploadTexture(PoolBallTextures.tableCallTexture("", false), repeat = false)
        lastCallKey = ""

        buildTableGeometry(0.88f, 0.44f, 0.062f, 0.068f)
    }

    private fun buildTableGeometry(hw: Float, hh: Float, railTopZ: Float, pocketR: Float) {
        builtHalfW = hw; builtHalfH = hh
        val railW = 0.092f
        val cushW = 0.020f
        val railH = railTopZ + 0.022f
        val trimW = 0.010f
        // Exact cutout half-widths where wood rail ends meet flush pocket housings
        val cornerGap = 0.056f
        val sideGap = 0.050f

        val halfLongLen = (hw - cornerGap - sideGap).coerceAtLeast(0.15f)
        val shortLen = (hh * 2f - cornerGap * 2f).coerceAtLeast(0.2f)

        feltMesh = GpuMesh(Mesh3D.quadXY(hw + 0.018f, hh + 0.018f, 3.2f, 1.6f))
        kitchenQuadMesh = GpuMesh(Mesh3D.quadXY(hw * 0.25f, hh, 1.5f, 3.0f))
        snookerDDiscMesh = GpuMesh(Mesh3D.semiDiscNegX(0.15f, 32))
        snookerDArcMesh = GpuMesh(Mesh3D.semiArcNegX(0.15f, 0.0042f, 36))
        // Clean legible size laid along the long X-axis in the open felt
        callDecalMesh = GpuMesh(Mesh3D.quadXY(0.46f, 0.138f, 1f, 1f))

        // Crisp solid walnut rail segments meeting the flush pocket housings with ZERO gaps!
        val woodW = railW - Pool3D.CUSHION_D.toFloat() // wood starts behind the cushion
        val railBox = Mesh3D.box(halfLongLen, woodW, railH)
        railHalfLongLMesh = GpuMesh(railBox)
        railHalfLongRMesh = GpuMesh(railBox)
        railShortMesh = GpuMesh(Mesh3D.box(shortLen, woodW, railH))

        trimHalfLongMesh = GpuMesh(Mesh3D.box(halfLongLen, trimW, railH + 0.001f))
        trimShortMesh = GpuMesh(Mesh3D.box(trimW, shortLen, railH + 0.001f))

        // Cushion rubber noses cleanly aligned inside the rail segments
        val cushH = railTopZ * 0.72f
        apronMesh = GpuMesh(Mesh3D.box(hw * 2f + railW * 1.98f, hh * 2f + railW * 1.98f, 0.17f))
        pocketWellMesh = GpuMesh(Mesh3D.pocketWell(0.049f, 0.11f, 24))
        pocketHoleMesh = GpuMesh(Mesh3D.discXY(0.050f, 32))

        fun cushionSet(ballR: Double) = Pool3D.cushions(ballR).map { f ->
            GpuMesh(Mesh3D.prism(f.map { it.first.toFloat() to it.second.toFloat() }, cushH))
        }
        cushionMeshes = cushionSet(Pool3D.BALL_R)
        snookerCushionMeshes = cushionSet(Pool3D.SNOOKER_BALL_R)

        // Pocket hardware: arcs around the same centres the physics uses
        val capH = railH + 0.001f
        fun hardware(i: Int): Pair<List<GpuMesh>, List<GpuMesh>> {
            val (px, py) = Pool3D.POCKETS[i]
            val side = i == 1 || i == 4
            val sx = if (px < 0) -1f else 1f
            val sy = if (py < 0) -1f else 1f
            val r = if (side) 0.046f else 0.050f
            val offY = kotlin.math.abs(py.toFloat()) - hh
            val offX = if (side) 0f else kotlin.math.abs(px.toFloat()) - hw
            val from = if (side) -20.0 else -50.0
            val to = if (side) 200.0 else 140.0
            fun limit(c: Float, plus: Float, minus: Float) =
                if (c > 1e-4f) plus / c else if (c < -1e-4f) minus / -c else 9f
            fun at(deg: Double, radius: Float?): Pair<Float, Float> {
                val c = kotlin.math.cos(Math.toRadians(deg)).toFloat()
                val n = kotlin.math.sin(Math.toRadians(deg)).toFloat()
                val bound = minOf(
                    limit(c, if (side) sideGap else railW - offX, if (side) sideGap else cornerGap + offX),
                    limit(n, railW - offY, if (side) 0.012f else cornerGap + offY),
                )
                val t = radius?.coerceAtMost(bound) ?: bound.coerceAtMost(r + 0.055f) // rounded cap
                return px.toFloat() + sx * c * t to py.toFloat() + sy * n * t
            }
            val steps = 24
            fun ring(inner: Float, outer: Float?, h: Float) = (0 until steps).map { k ->
                val a0 = from + (to - from) * k / steps
                val a1 = from + (to - from) * (k + 1) / steps
                GpuMesh(Mesh3D.prism(listOf(at(a0, inner), at(a0, outer), at(a1, outer), at(a1, inner)), h))
            }
            return ring(r + 0.0095f, null, 0.008f) to ring(r, r + 0.009f, 0.009f) // thin plate and lip, no drum
        }
        pocketHardware = Pool3D.POCKETS.indices.map { hardware(it) }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewW = width.coerceAtLeast(1)
        viewH = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewW, viewH)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        val s = scene ?: return
        if (s.halfW != builtHalfW || s.halfH != builtHalfH) {
            buildTableGeometry(s.halfW, s.halfH, s.railTopZ, s.pocketR)
        }

        val aspect = viewW.toFloat() / viewH.toFloat()
        val vp = s.camera.viewProjMatrix(aspect)
        val eye = s.camera.eye()
        val mvp = FloatArray(16)

        GLES30.glUseProgram(program)
        // Three-point warm pool-hall lighting
        GLES30.glUniform3f(uLight1, -s.halfW * 0.45f, 0.0f, 1.32f)
        GLES30.glUniform3f(uLight2, s.halfW * 0.45f, 0.0f, 1.32f)
        GLES30.glUniform3f(uLight3, 0.0f, -1.6f, 0.95f)
        GLES30.glUniform3f(uEyePos, eye.x, eye.y, eye.z)
        // Visible warm atmospheric haze for real spatial depth
        GLES30.glUniform3f(uFogColor, 0.082f, 0.074f, 0.068f)
        GLES30.glUniform1f(uFogStart, s.camera.distance + 0.8f)
        GLES30.glUniform1f(uFogEnd, s.camera.distance + 4.5f)

        fun drawMesh(
            mesh: GpuMesh,
            model: FloatArray,
            texId: Int,
            r: Float, g: Float, b: Float,
            spec: Float, shine: Float, fresnel: Float,
            metallic: Float = 0f,
            alpha: Float = 1f,
            unlit: Boolean = false,
        ) {
            Mat4.multiply(vp, model, mvp)
            GLES30.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
            GLES30.glUniformMatrix4fv(uModel, 1, false, model, 0)
            if (texId != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
                GLES30.glUniform1i(uTex, 0)
                GLES30.glUniform1i(uUseTex, 1)
            } else {
                GLES30.glUniform1i(uUseTex, 0)
                GLES30.glUniform3f(uBaseColor, r, g, b)
            }
            GLES30.glUniform1f(uSpecular, spec)
            GLES30.glUniform1f(uShininess, shine)
            GLES30.glUniform1f(uFresnel, fresnel)
            GLES30.glUniform1f(uMetallic, metallic)
            GLES30.glUniform1f(uAlpha, alpha)
            GLES30.glUniform1i(uUnlit, if (unlit) 1 else 0)
            mesh.draw(0, 1, 2)
        }

        // 1. Moody pool-hall room: wood-plank floor + subtle enclosing wainscot walls
        val floorZ = -0.76f
        drawMesh(floorMesh, Mat4.translate(0f, 0f, floorZ), floorTex, 1f, 1f, 1f, 0.18f, 22f, 0.04f)
        drawMesh(wallLongMesh, Mat4.translate(0f, 3.4f, 0.44f), 0, 0.11f, 0.095f, 0.088f, 0.05f, 8f, 0f)
        drawMesh(wallLongMesh, Mat4.translate(0f, -3.4f, 0.44f), 0, 0.11f, 0.095f, 0.088f, 0.05f, 8f, 0f)
        drawMesh(wallShortMesh, Mat4.translate(4.2f, 0f, 0.44f), 0, 0.105f, 0.09f, 0.084f, 0.05f, 8f, 0f)
        drawMesh(wallShortMesh, Mat4.translate(-4.2f, 0f, 0.44f), 0, 0.105f, 0.09f, 0.084f, 0.05f, 8f, 0f)

        // 2. Tapered conical bar-box legs with flared dark brushed-metal feet
        val legX = s.halfW * 0.76f
        val legY = s.halfH * 0.70f
        listOf(-legX to -legY, legX to -legY, -legX to legY, legX to legY).forEach { (lx, ly) ->
            drawMesh(legMesh, Mat4.translate(lx, ly, -0.45f), 0, 0.10f, 0.10f, 0.108f, 0.34f, 36f, 0.12f, metallic = 0.25f)
            drawMesh(footMesh, Mat4.translate(lx, ly, floorZ + 0.018f), 0, 0.56f, 0.57f, 0.60f, 0.85f, 64f, 0.38f, metallic = 0.82f)
        }

        // 3. Sleek dark bar-box apron + recessed ball-return slot at head/foot
        drawMesh(apronMesh, Mat4.translate(0f, 0f, -0.088f), 0, 0.125f, 0.120f, 0.118f, 0.24f, 28f, 0.08f, metallic = 0.12f)
        drawMesh(apronEndSlotMesh, Mat4.translate(-s.halfW - 0.094f, 0f, -0.092f), 0, 0.02f, 0.02f, 0.022f, 0.02f, 6f, 0f)
        drawMesh(apronEndSlotMesh, Mat4.translate(s.halfW + 0.094f, 0f, -0.092f), 0, 0.02f, 0.02f, 0.022f, 0.02f, 6f, 0f)

        // 4. Worsted tournament baize felt
        drawMesh(feltMesh, Mat4.identity(), feltTex, 1f, 1f, 1f, 0.05f, 8f, 0.04f)

        // 5. Head string / baulk line, diagonal-hatched kitchen (or Snooker D) & big light-green felt call
        val headX = if (s.isSnooker) -s.halfW * 0.52f else -s.halfW * 0.5f
        val callKey = "${s.tableCallIsFoul}|${s.tableCallText}"
        if (callKey != lastCallKey) {
            lastCallKey = callKey
            if (callDecalTex != 0) GLES30.glDeleteTextures(1, intArrayOf(callDecalTex), 0)
            PoolBallTextures.tableCallTexture(s.tableCallText, s.tableCallIsFoul).let {
                callDecalTex = uploadTexture(it, repeat = false)
                it.recycle()
            }
        }
        if (s.ballInHand && s.kitchenOnly) {
            if (s.isSnooker) {
                drawMesh(
                    snookerDDiscMesh,
                    Mat4.translate(headX, 0f, 0.0014f),
                    kitchenHatchTex, 1f, 1f, 1f, 0f, 4f, 0f, 0f, 0.92f, unlit = true,
                )
                drawMesh(
                    snookerDArcMesh,
                    Mat4.translate(headX, 0f, 0.0020f),
                    0, 0.68f, 0.98f, 0.78f, 0f, 4f, 0f, 0f, 0.88f, unlit = true,
                )
                drawMesh(
                    aimSegMesh,
                    Mat4.multiply(Mat4.translate(headX, 0f, 0.002f), Mat4.multiply(Mat4.rotateZ((PI / 2.0).toFloat()), Mat4.scale(s.halfH * 1.98f, 1.3f, 1f))),
                    0, 0.68f, 0.98f, 0.78f, 0f, 4f, 0f, 0f, 0.76f, unlit = true,
                )
            } else {
                drawMesh(
                    kitchenQuadMesh,
                    Mat4.translate(-s.halfW * 0.75f, 0f, 0.0014f),
                    kitchenHatchTex, 1f, 1f, 1f, 0f, 4f, 0f, 0f, 0.90f, unlit = true,
                )
                drawMesh(
                    aimSegMesh,
                    Mat4.multiply(Mat4.translate(headX, 0f, 0.002f), Mat4.multiply(Mat4.rotateZ((PI / 2.0).toFloat()), Mat4.scale(s.halfH * 1.98f, 1.4f, 1f))),
                    0, 0.68f, 0.98f, 0.78f, 0f, 4f, 0f, 0f, 0.80f, unlit = true,
                )
            }
        } else {
            drawMesh(
                aimSegMesh,
                Mat4.multiply(Mat4.translate(headX, 0f, 0.0015f), Mat4.multiply(Mat4.rotateZ((PI / 2.0).toFloat()), Mat4.scale(s.halfH * 1.98f, 0.7f, 1f))),
                0, 0.90f, 0.98f, 0.92f, 0f, 4f, 0f, 0f, 0.28f, unlit = true,
            )
            if (s.isSnooker) {
                drawMesh(
                    snookerDArcMesh,
                    Mat4.translate(headX, 0f, 0.0016f),
                    0, 0.90f, 0.98f, 0.92f, 0f, 4f, 0f, 0f, 0.30f, unlit = true,
                )
            }
        }
        if (s.tableCallText.isNotBlank() && callDecalTex != 0) {
            // Laid across the long X-axis centered in the open green between kitchen and rack
            drawMesh(
                callDecalMesh,
                Mat4.translate(-0.08f, 0f, 0.0018f),
                callDecalTex, 1f, 1f, 1f, 0f, 4f, 0f, 0f, 0.90f, unlit = true,
            )
        }

        // 6. Crisp solid walnut rail segments flush with corner & side pocket housings
        val railW = 0.092f
        val railZ = s.railTopZ * 0.5f - 0.011f
        val cushZ = if (s.isSnooker) s.ballR * 0.82f else s.railTopZ * 0.36f
        val cornerGap = 0.056f
        val sideGap = 0.050f
        val segCenterX = (s.halfW - cornerGap + sideGap) * 0.5f
        val longRailY = s.halfH + (railW + Pool3D.CUSHION_D.toFloat()) * 0.5f
        val shortRailX = s.halfW + (railW + Pool3D.CUSHION_D.toFloat()) * 0.5f
        val trimLongY = s.halfH + railW + 0.003f
        val trimShortX = s.halfW + railW + 0.003f

        for (sy in listOf(-1f, 1f)) {
            for (sx in listOf(-1f, 1f)) {
                drawMesh(railHalfLongLMesh, Mat4.translate(sx * segCenterX, sy * longRailY, railZ), walnutTex, 1f, 1f, 1f, 0.30f, 38f, 0.12f)
                drawMesh(trimHalfLongMesh, Mat4.translate(sx * segCenterX, sy * trimLongY, railZ), 0, 0.62f, 0.55f, 0.40f, 0.78f, 60f, 0.40f, metallic = 0.88f)
            }
        }
        for (sx in listOf(-1f, 1f)) {
            val rot = if (sx < 0f) (PI / 2.0).toFloat() else (-PI / 2.0).toFloat()
            drawMesh(railShortMesh, Mat4.multiply(Mat4.translate(sx * shortRailX, 0f, railZ), Mat4.rotateZ(rot)), walnutTex, 1f, 1f, 1f, 0.30f, 38f, 0.12f)
            drawMesh(trimShortMesh, Mat4.translate(sx * trimShortX, 0f, railZ), 0, 0.62f, 0.55f, 0.40f, 0.78f, 60f, 0.40f, metallic = 0.88f)
        }

        // 7. Pockets
        for ((i, p) in Pool3D.POCKETS.withIndex()) {
            val px = p.first.toFloat()
            val py = p.second.toFloat()
            drawMesh(pocketHoleMesh, Mat4.translate(px, py, 0.0011f), 0, 0.014f, 0.012f, 0.012f, 0.0f, 4f, 0f, unlit = true)
            val (cast, liner) = pocketHardware[i]
            val tMat = Mat4.translate(0f, 0f, s.railTopZ - 0.0035f)
            cast.forEach { drawMesh(it, tMat, 0, 0.74f, 0.76f, 0.78f, 0.88f, 72f, 0.46f, metallic = 0.92f) }
            liner.forEach { drawMesh(it, tMat, 0, 0.012f, 0.012f, 0.012f, 0.20f, 20f, 0.06f) }
        }
        (if (s.isSnooker) snookerCushionMeshes else cushionMeshes).forEach {
            drawMesh(it, Mat4.translate(0f, 0f, cushZ), 0, 0.025f, 0.25f, 0.17f, 0.08f, 12f, 0.04f)
        }

        // 8. Warm champagne-gold inlaid diamond sights + chalk cube on foot rail
        val dTopZ = s.railTopZ + 0.0012f
        for (i in 1..7) {
            if (i == 4) continue
            val dx = -s.halfW + s.halfW * 2f * (i / 8f)
            drawMesh(diamondMesh, Mat4.translate(dx, s.halfH + (railW + Pool3D.CUSHION_D.toFloat()) * 0.5f, dTopZ), 0, 0.80f, 0.68f, 0.42f, 0.62f, 52f, 0.24f, metallic = 0.65f)
            drawMesh(diamondMesh, Mat4.translate(dx, -s.halfH - railW * 0.5f, dTopZ), 0, 0.80f, 0.68f, 0.42f, 0.62f, 52f, 0.24f, metallic = 0.65f)
        }
        drawMesh(
            chalkMesh,
            Mat4.multiply(Mat4.translate(s.halfW + railW * 0.48f, s.halfH * 0.36f, s.railTopZ + 0.0105f), Mat4.rotateZ(0.32f)),
            0, 0.16f, 0.48f, 0.86f, 0.08f, 8f, 0f,
        )

        // 9. Grounded contact shadows (jump-aware height scaling)
        GLES30.glDepthMask(false)
        GLES30.glUseProgram(shadowProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTex)
        GLES30.glUniform1i(suTex, 0)
        s.balls.forEach { b ->
            val hAbove = max(0f, b.z - s.ballR)
            val rad = s.ballR * (1.30f + hAbove * 2.4f) * b.scale
            val alpha = (0.76f * b.alpha / (1f + hAbove * 6f)).coerceIn(0f, 0.82f)
            val sm = Mat4.multiply(Mat4.translate(b.x, b.y, 0.0016f), Mat4.scale(rad, rad, 1f))
            Mat4.multiply(vp, sm, mvp)
            GLES30.glUniformMatrix4fv(suMvp, 1, false, mvp, 0)
            GLES30.glUniform1f(suAlpha, alpha)
            shadowMesh.draw(0, -1, 1)
        }
        GLES30.glDepthMask(true)

        // 10. 3D UV-mapped billiard & Snooker balls rotated by exact simulation quaternion
        GLES30.glUseProgram(program)
        s.balls.forEach { b ->
            val rot = Mat4.fromQuat(b.qx, b.qy, b.qz, b.qw)
            val sc = Mat4.scale(s.ballR * b.scale, s.ballR * b.scale, s.ballR * b.scale)
            val tr = Mat4.translate(b.x, b.y, b.z)
            val model = Mat4.multiply(tr, Mat4.multiply(rot, sc))
            val texId = when {
                b.id in 101..115 -> snookerTex[101] ?: ballTex[3]
                b.id in 202..207 -> snookerTex[b.id] ?: ballTex[8]
                else -> ballTex.getOrElse(b.id) { ballTex[0] }
            }
            drawMesh(sphereMesh, model, texId, 1f, 1f, 1f, 0.96f, 128f, 0.42f, metallic = 0.08f, alpha = b.alpha)
        }

        // 11. Aim line, ball-in-hand halo & mathematically EXACT 3D cue stick!
        // Right-handed Z-up frame:
        //   +elevRad rotates (-1, 0, 0) UPWARD (+Z)!
        //   -tipX moves tip to the RIGHT (-Y) when looking along +X!
        //   +tipY moves tip UPWARD (+Z) for follow / DOWNWARD (-Z) for draw!
        val cue = s.balls.firstOrNull { it.id == 0 }
        if (cue != null && s.showCue) {
            if (s.ballInHand) {
                val r = s.ballR * 1.78f
                drawMesh(
                    ringMesh,
                    Mat4.multiply(Mat4.translate(cue.x, cue.y, 0.0024f), Mat4.scale(r, r, 1f)),
                    0, s.accentRgb[0], s.accentRgb[1], s.accentRgb[2], 0f, 4f, 0f, 0f, 0.62f,
                )
            }
            if (s.hasAimEnd && s.showAimGuide) {
                fun drawPoly(pts: List<Pair<Float, Float>>, z: Float, widthScale: Float, r: Float, g: Float, b: Float, a: Float) {
                    for (i in 0 until pts.lastIndex) {
                        val p0 = pts[i]
                        val p1 = pts[i + 1]
                        val segDx = p1.first - p0.first
                        val segDy = p1.second - p0.second
                        val segLen = sqrt(segDx * segDx + segDy * segDy)
                        if (segLen > 0.008f) {
                            val yaw = kotlin.math.atan2(segDy, segDx)
                            val m = Mat4.multiply(
                                Mat4.translate((p0.first + p1.first) * 0.5f, (p0.second + p1.second) * 0.5f, z),
                                Mat4.multiply(Mat4.rotateZ(yaw), Mat4.scale(segLen, widthScale, 1f)),
                            )
                            drawMesh(aimSegMesh, m, 0, r, g, b, 0f, 4f, 0f, 0f, a)
                        }
                    }
                }
                if (s.cuePath.size >= 2) {
                    drawPoly(s.cuePath, 0.0028f, 1.0f, 0.98f, 0.96f, 0.92f, 0.62f)
                    val gR = s.ballR * 0.92f
                    drawMesh(
                        ringMesh,
                        Mat4.multiply(Mat4.translate(s.aimEndX, s.aimEndY, 0.0025f), Mat4.scale(gR, gR, 1f)),
                        0, if (s.wrongAim) 1f else 0.98f, if (s.wrongAim) 0.12f else 0.96f, if (s.wrongAim) 0.08f else 0.92f, 0f, 4f, 0f, 0f, if (s.wrongAim) 0.7f else if (s.showGhost) 0.34f else 0f,
                    )
                } else {
                    val dx = s.aimEndX - cue.x
                    val dy = s.aimEndY - cue.y
                    val len = sqrt(dx * dx + dy * dy)
                    if (len > s.ballR * 1.5f) {
                        val mx = (cue.x + s.aimEndX) * 0.5f
                        val my = (cue.y + s.aimEndY) * 0.5f
                        val mAim = Mat4.multiply(
                            Mat4.translate(mx, my, 0.0028f),
                            Mat4.multiply(Mat4.rotateZ(s.aimYaw), Mat4.scale(len, 1f, 1f)),
                        )
                        drawMesh(aimSegMesh, mAim, 0, 0.98f, 0.96f, 0.92f, 0f, 4f, 0f, 0f, 0.60f)
                        val gR = s.ballR * 0.92f
                        drawMesh(
                            ringMesh,
                            Mat4.multiply(Mat4.translate(s.aimEndX, s.aimEndY, 0.0025f), Mat4.scale(gR, gR, 1f)),
                            0, if (s.wrongAim) 1f else 0.98f, if (s.wrongAim) 0.12f else 0.96f, if (s.wrongAim) 0.08f else 0.92f, 0f, 4f, 0f, 0f, if (s.wrongAim) 0.7f else if (s.showGhost) 0.34f else 0f,
                        )
                    }
                }
                s.glow.forEach { (gx, gy) ->
                    drawMesh(ringMesh, Mat4.multiply(Mat4.translate(gx, gy, 0.0021f), Mat4.scale(s.ballR * 1.55f, s.ballR * 1.55f, 1f)), 0, 1f, 0.82f, 0.2f, 0f, 4f, 0f, 0f, 0.5f)
                }
                if (!s.landX.isNaN()) {
                    drawMesh(ringMesh, Mat4.multiply(Mat4.translate(s.landX, s.landY, 0.0026f), Mat4.scale(s.ballR, s.ballR, 1f)), 0, 1f, 0.45f, 0.1f, 0f, 4f, 0f, 0f, 0.55f)
                }
                if (s.objPath.size >= 2) {
                    drawPoly(s.objPath, 0.0029f, 1.15f, s.accentRgb[0], s.accentRgb[1], s.accentRgb[2], 0.74f)
                } else if (s.hasObjPath) {
                    val odx = s.objEndX - s.aimEndX
                    val ody = s.objEndY - s.aimEndY
                    val olen = sqrt(odx * odx + ody * ody)
                    if (olen > 0.03f) {
                        val oYaw = kotlin.math.atan2(ody, odx)
                        val mObj = Mat4.multiply(
                            Mat4.translate((s.aimEndX + s.objEndX) * 0.5f, (s.aimEndY + s.objEndY) * 0.5f, 0.0029f),
                            Mat4.multiply(Mat4.rotateZ(oYaw), Mat4.scale(olen, 1.15f, 1f)),
                        )
                        drawMesh(aimSegMesh, mObj, 0, s.accentRgb[0], s.accentRgb[1], s.accentRgb[2], 0f, 4f, 0f, 0f, 0.72f)
                    }
                }
                if (s.deflectPath.size >= 2) {
                    drawPoly(s.deflectPath, 0.0027f, 0.78f, 0.78f, 0.92f, 1.0f, 0.46f)
                } else if (s.hasCueDeflect) {
                    val cdx = s.cueDeflectX - s.aimEndX
                    val cdy = s.cueDeflectY - s.aimEndY
                    val clen = sqrt(cdx * cdx + cdy * cdy)
                    if (clen > 0.03f) {
                        val cYaw = kotlin.math.atan2(cdy, cdx)
                        val mDef = Mat4.multiply(
                            Mat4.translate((s.aimEndX + s.cueDeflectX) * 0.5f, (s.aimEndY + s.cueDeflectY) * 0.5f, 0.0027f),
                            Mat4.multiply(Mat4.rotateZ(cYaw), Mat4.scale(clen, 0.78f, 1f)),
                        )
                        drawMesh(aimSegMesh, mDef, 0, 0.78f, 0.92f, 1.0f, 0f, 4f, 0f, 0f, 0.44f)
                    }
                }
            }

            // Compute exact contact point on cue ball surface in cue local space
            val ox = s.tipX * s.ballR * 0.72f
            val oy = s.tipY * s.ballR * 0.72f
            val off2 = ox * ox + oy * oy
            val backLen = sqrt((s.ballR * s.ballR - off2).coerceAtLeast(0.0001f))
            val pull = backLen + 0.008f + s.cuePullback * 0.34f
            val base = Mat4.multiply(
                Mat4.translate(cue.x, cue.y, cue.z),
                Mat4.multiply(
                    Mat4.rotateZ(s.aimYaw),
                    Mat4.multiply(
                        Mat4.rotateY(s.elevRad), // POSITIVE elevRad lifts the butt UP above the table!
                        Mat4.translate(-pull, -ox, oy), // -ox puts right english (+tipX) on the RIGHT (-Y)!
                    ),
                ),
            )
            val ca = s.cueAlpha.coerceIn(0f, 1f)
            // Soft shadow cast onto the felt beneath the cue shaft (spreads slightly when jacked up)
            val shadowDist = pull + 0.58f
            val shadowMat = Mat4.multiply(
                Mat4.translate(cue.x, cue.y, 0.0018f),
                Mat4.multiply(
                    Mat4.rotateZ(s.aimYaw),
                    Mat4.translate(-shadowDist, -ox, 0f),
                ),
            )
            drawMesh(cueShadowMesh, shadowMat, 0, 0.0f, 0.0f, 0.0f, 0f, 4f, 0f, 0f, (0.28f * ca) / (1f + s.elevRad * 1.4f))
            drawMesh(cueTipMesh, base, 0, 0.14f, 0.52f, 0.92f, 0.14f, 12f, 0f, 0f, ca)
            drawMesh(cueFerruleMesh, Mat4.multiply(base, Mat4.translate(-0.011f, 0f, 0f)), 0, 0.96f, 0.95f, 0.92f, 0.45f, 40f, 0.12f, 0f, ca)
            drawMesh(cueShaftMesh, Mat4.multiply(base, Mat4.translate(-0.033f, 0f, 0f)), 0, 0.92f, 0.80f, 0.60f, 0.48f, 44f, 0.10f, 0f, ca)
            drawMesh(cueButtMesh, Mat4.multiply(base, Mat4.translate(-0.633f, 0f, 0f)), 0, 0.14f, 0.12f, 0.12f, 0.62f, 64f, 0.22f, metallic = 0.20f, alpha = ca)
        }
    }

    private fun uploadTexture(bmp: Bitmap, repeat: Boolean): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val id = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        val wrap = if (repeat) GLES30.GL_REPEAT else GLES30.GL_CLAMP_TO_EDGE
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrap)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrap)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return id
    }

    private fun buildProgram(vertSrc: String, fragSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc)
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, vs)
        GLES30.glAttachShader(p, fs)
        GLES30.glLinkProgram(p)
        return p
    }

    private fun compileShader(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        return s
    }

    companion object {
        private const val MAIN_VERT = """#version 300 es
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec3 aNormal;
            layout(location = 2) in vec2 aUv;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            out vec3 vWorldPos;
            out vec3 vWorldNorm;
            out vec2 vUv;
            void main() {
                vec4 wp = uModel * vec4(aPos, 1.0);
                vWorldPos = wp.xyz;
                vWorldNorm = normalize(mat3(uModel) * aNormal);
                vUv = aUv;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """

        private const val MAIN_FRAG = """#version 300 es
            precision mediump float;
            in vec3 vWorldPos;
            in vec3 vWorldNorm;
            in vec2 vUv;
            uniform vec3 uLight1;
            uniform vec3 uLight2;
            uniform vec3 uLight3;
            uniform vec3 uEyePos;
            uniform int uUseTex;
            uniform sampler2D uTex;
            uniform vec3 uBaseColor;
            uniform float uSpecular;
            uniform float uShininess;
            uniform float uFresnel;
            uniform float uMetallic;
            uniform float uAlpha;
            uniform vec3 uFogColor;
            uniform float uFogStart;
            uniform float uFogEnd;
            uniform int uUnlit;
            out vec4 fragColor;

            vec3 lamp(vec3 lp, vec3 lightCol, vec3 n, vec3 v, vec3 albedo, float metal) {
                vec3 lvec = lp - vWorldPos;
                float dist = length(lvec);
                vec3 l = lvec / max(dist, 0.001);
                float atten = 1.0 / (1.0 + 0.14 * dist * dist);
                float diff = max(dot(n, l), 0.0);
                vec3 h = normalize(l + v);
                float spec = pow(max(dot(n, h), 0.0), uShininess) * uSpecular;
                vec3 specCol = mix(lightCol, albedo * 1.18 + vec3(0.18), metal);
                vec3 diffTerm = albedo * diff * (1.0 - metal * 0.62) * 0.78 * lightCol;
                return (diffTerm + specCol * spec) * atten;
            }

            void main() {
                vec4 texSample = uUseTex == 1 ? texture(uTex, vUv) : vec4(uBaseColor, 1.0);
                float outAlpha = uAlpha * texSample.a;
                if (outAlpha < 0.01) discard;
                vec3 albedo = texSample.rgb;
                if (uUnlit == 1) {
                    fragColor = vec4(albedo, outAlpha);
                    return;
                }
                vec3 n = normalize(vWorldNorm);
                vec3 v = normalize(uEyePos - vWorldPos);

                // Hemisphere ambient: warm ceiling bounce above, moody wood below
                float hemi = n.z * 0.5 + 0.5;
                vec3 envCol = mix(vec3(0.12, 0.095, 0.08), vec3(0.38, 0.36, 0.33), hemi);
                vec3 col = albedo * envCol * (1.0 - uMetallic * 0.35);

                // Procedural pool-hall pendant-lamp reflection for glossy balls & brushed metal
                if (uMetallic > 0.01 || uFresnel > 0.25) {
                    vec3 refl = reflect(-v, n);
                    float skyBand = smoothstep(-0.18, 0.58, refl.z);
                    float lampStrip = smoothstep(0.62, 0.92, refl.z) * smoothstep(0.55, 0.08, abs(refl.y));
                    vec3 metalEnv = mix(vec3(0.06, 0.05, 0.04), vec3(0.72, 0.66, 0.56), skyBand) + vec3(0.55, 0.48, 0.36) * lampStrip;
                    col += metalEnv * mix(vec3(1.0), albedo * 1.15, uMetallic) * (uMetallic * 0.46 + uFresnel * 0.22);
                }

                col += lamp(uLight1, vec3(1.0, 0.94, 0.84), n, v, albedo, uMetallic) * 0.85;
                col += lamp(uLight2, vec3(1.0, 0.94, 0.84), n, v, albedo, uMetallic) * 0.85;
                col += lamp(uLight3, vec3(0.74, 0.82, 0.96), n, v, albedo, uMetallic) * 0.38;

                float rim = pow(1.0 - max(dot(n, v), 0.0), 3.0) * uFresnel;
                col += mix(vec3(0.92, 0.94, 0.98), albedo * 1.2, uMetallic) * rim * 0.72;

                // ACES filmic tone mapping prevents metallic trim from blowing out to flat white
                col = (col * (2.51 * col + 0.03)) / (col * (2.43 * col + 0.59) + 0.14);
                col = clamp(col, 0.0, 1.0);

                // Atmospheric pool-hall distance fog
                float eyeDist = length(uEyePos - vWorldPos);
                float fog = smoothstep(uFogStart, uFogEnd, eyeDist);
                col = mix(col, uFogColor, fog * 0.88);
                fragColor = vec4(col, outAlpha);
            }
        """

        private const val SHADOW_VERT = """#version 300 es
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec2 aUv;
            uniform mat4 uMvp;
            out vec2 vUv;
            void main() {
                vUv = aUv;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """

        private const val SHADOW_FRAG = """#version 300 es
            precision mediump float;
            in vec2 vUv;
            uniform sampler2D uTex;
            uniform float uAlpha;
            out vec4 fragColor;
            void main() {
                float a = texture(uTex, vUv).a * uAlpha;
                fragColor = vec4(0.0, 0.0, 0.0, a);
            }
        """
    }
}
