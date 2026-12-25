package app.taiga.games.engine3d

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
    val ballInHand: Boolean,
    val kitchenOnly: Boolean,
    val accentRgb: FloatArray = floatArrayOf(1f, 0.24f, 0f),
    val aimEndX: Float = 0f,
    val aimEndY: Float = 0f,
    val hasAimEnd: Boolean = false,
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
 * OpenGL ES 3.0 renderer for TAIGA Games Pool 3D.
 * Renders a complete pool-hall environment (wood plank floor, tapered legs with brass feet,
 * walnut apron & rail caps, emerald K66 cushion noses, brass pocket castings, chalk cube,
 * dual hanging lamps, atmospheric fog), Blinn-Phong + Fresnel billiard balls with quaternion
 * rolling, jump-aware contact shadows, and a responsive draw/follow/English-animated 3D cue stick.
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
    private var uEyePos = 0
    private var uUseTex = 0
    private var uTex = 0
    private var uBaseColor = 0
    private var uSpecular = 0
    private var uShininess = 0
    private var uFresnel = 0
    private var uAlpha = 0
    private var uFogColor = 0
    private var uFogStart = 0
    private var uFogEnd = 0

    private var suMvp = 0
    private var suTex = 0
    private var suAlpha = 0

    private lateinit var sphereMesh: GpuMesh
    private lateinit var floorMesh: GpuMesh
    private lateinit var feltMesh: GpuMesh
    private lateinit var railLongMesh: GpuMesh
    private lateinit var railShortMesh: GpuMesh
    private lateinit var cushionLongMesh: GpuMesh
    private lateinit var cushionShortMesh: GpuMesh
    private lateinit var apronMesh: GpuMesh
    private lateinit var legMesh: GpuMesh
    private lateinit var footMesh: GpuMesh
    private lateinit var pocketMesh: GpuMesh
    private lateinit var pocketRimMesh: GpuMesh
    private lateinit var chalkMesh: GpuMesh
    private lateinit var diamondMesh: GpuMesh
    private lateinit var shadowMesh: GpuMesh
    private lateinit var cueShaftMesh: GpuMesh
    private lateinit var cueButtMesh: GpuMesh
    private lateinit var cueFerruleMesh: GpuMesh
    private lateinit var cueTipMesh: GpuMesh
    private lateinit var ringMesh: GpuMesh
    private lateinit var aimSegMesh: GpuMesh
    private lateinit var lampShadeMesh: GpuMesh

    private val ballTex = IntArray(16)
    private var feltTex = 0
    private var walnutTex = 0
    private var floorTex = 0
    private var shadowTex = 0

    private var viewW = 1
    private var viewH = 1

    private var builtHalfW = 0f
    private var builtHalfH = 0f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glClearColor(0.06f, 0.052f, 0.048f, 1f)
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
        uEyePos = GLES30.glGetUniformLocation(program, "uEyePos")
        uUseTex = GLES30.glGetUniformLocation(program, "uUseTex")
        uTex = GLES30.glGetUniformLocation(program, "uTex")
        uBaseColor = GLES30.glGetUniformLocation(program, "uBaseColor")
        uSpecular = GLES30.glGetUniformLocation(program, "uSpecular")
        uShininess = GLES30.glGetUniformLocation(program, "uShininess")
        uFresnel = GLES30.glGetUniformLocation(program, "uFresnel")
        uAlpha = GLES30.glGetUniformLocation(program, "uAlpha")
        uFogColor = GLES30.glGetUniformLocation(program, "uFogColor")
        uFogStart = GLES30.glGetUniformLocation(program, "uFogStart")
        uFogEnd = GLES30.glGetUniformLocation(program, "uFogEnd")

        shadowProgram = buildProgram(SHADOW_VERT, SHADOW_FRAG)
        suMvp = GLES30.glGetUniformLocation(shadowProgram, "uMvp")
        suTex = GLES30.glGetUniformLocation(shadowProgram, "uTex")
        suAlpha = GLES30.glGetUniformLocation(shadowProgram, "uAlpha")

        sphereMesh = GpuMesh(Mesh3D.sphere(22, 34))
        floorMesh = GpuMesh(Mesh3D.quadXY(4.8f, 4.8f, 6.0f, 6.0f))
        shadowMesh = GpuMesh(Mesh3D.quadXY(1f, 1f))
        diamondMesh = GpuMesh(Mesh3D.discXY(0.0085f, 4))
        ringMesh = GpuMesh(Mesh3D.discXY(1f, 30))
        aimSegMesh = GpuMesh(Mesh3D.box(1f, 0.0042f, 0.0018f))
        legMesh = GpuMesh(Mesh3D.box(0.11f, 0.11f, 0.62f))
        footMesh = GpuMesh(Mesh3D.discXY(0.075f, 16))
        chalkMesh = GpuMesh(Mesh3D.box(0.024f, 0.024f, 0.022f))
        lampShadeMesh = GpuMesh(Mesh3D.box(0.42f, 0.24f, 0.05f))

        // Responsive 4-part cue stick: chalk tip, ivory ferrule, maple shaft, dark walnut butt
        cueTipMesh = GpuMesh(Mesh3D.taperedStick(0.0058f, 0.0063f, 0.011f, 14))
        cueFerruleMesh = GpuMesh(Mesh3D.taperedStick(0.0063f, 0.0068f, 0.022f, 14))
        cueShaftMesh = GpuMesh(Mesh3D.taperedStick(0.0068f, 0.0115f, 0.60f, 16))
        cueButtMesh = GpuMesh(Mesh3D.taperedStick(0.0115f, 0.0165f, 0.66f, 16))

        for (id in 0..15) {
            val bmp = PoolBallTextures.ballTexture(id)
            ballTex[id] = uploadTexture(bmp, repeat = false)
            bmp.recycle()
        }
        PoolBallTextures.feltTexture().let { feltTex = uploadTexture(it, repeat = true); it.recycle() }
        PoolBallTextures.walnutTexture().let { walnutTex = uploadTexture(it, repeat = true); it.recycle() }
        PoolBallTextures.floorPlankTexture().let { floorTex = uploadTexture(it, repeat = true); it.recycle() }
        PoolBallTextures.shadowTexture().let { shadowTex = uploadTexture(it, repeat = false); it.recycle() }

        buildTableGeometry(0.88f, 0.44f, 0.062f, 0.068f)
    }

    private fun buildTableGeometry(hw: Float, hh: Float, railTopZ: Float, pocketR: Float) {
        builtHalfW = hw; builtHalfH = hh
        val railW = 0.095f
        val cushW = 0.024f
        val railH = railTopZ + 0.022f
        feltMesh = GpuMesh(Mesh3D.quadXY(hw, hh, 3.2f, 1.6f))
        railLongMesh = GpuMesh(Mesh3D.box(hw * 2f + railW * 2f, railW, railH))
        railShortMesh = GpuMesh(Mesh3D.box(railW, hh * 2f, railH))
        cushionLongMesh = GpuMesh(Mesh3D.box(hw * 1.96f, cushW, railTopZ * 0.72f))
        cushionShortMesh = GpuMesh(Mesh3D.box(cushW, hh * 1.90f, railTopZ * 0.72f))
        apronMesh = GpuMesh(Mesh3D.box(hw * 2f + railW * 2.15f, hh * 2f + railW * 2.15f, 0.16f))
        pocketMesh = GpuMesh(Mesh3D.discXY(pocketR * 0.94f, 24))
        pocketRimMesh = GpuMesh(Mesh3D.discXY(pocketR * 1.18f, 24))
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
        GLES30.glUniform3f(uLight1, -s.halfW * 0.44f, 0f, 1.28f)
        GLES30.glUniform3f(uLight2, s.halfW * 0.44f, 0f, 1.28f)
        GLES30.glUniform3f(uEyePos, eye.x, eye.y, eye.z)
        GLES30.glUniform3f(uFogColor, 0.055f, 0.048f, 0.044f)
        GLES30.glUniform1f(uFogStart, 2.8f)
        GLES30.glUniform1f(uFogEnd, 6.8f)

        fun drawMesh(
            mesh: GpuMesh,
            model: FloatArray,
            texId: Int,
            r: Float, g: Float, b: Float,
            spec: Float, shine: Float, fresnel: Float, alpha: Float = 1f,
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
            GLES30.glUniform1f(uAlpha, alpha)
            mesh.draw(0, 1, 2)
        }

        // 1. Pool-hall wood plank floor & table legs with brass feet
        val floorZ = -0.76f
        drawMesh(floorMesh, Mat4.translate(0f, 0f, floorZ), floorTex, 1f, 1f, 1f, 0.14f, 18f, 0.03f)
        val legX = s.halfW * 0.78f
        val legY = s.halfH * 0.72f
        listOf(-legX to -legY, legX to -legY, -legX to legY, legX to legY).forEach { (lx, ly) ->
            drawMesh(legMesh, Mat4.translate(lx, ly, -0.45f), walnutTex, 1f, 1f, 1f, 0.18f, 22f, 0.05f)
            drawMesh(footMesh, Mat4.translate(lx, ly, floorZ + 0.002f), 0, 0.76f, 0.58f, 0.24f, 0.72f, 48f, 0.25f)
        }

        // 2. Table apron & worsted baize felt
        drawMesh(apronMesh, Mat4.translate(0f, 0f, -0.082f), walnutTex, 1f, 1f, 1f, 0.16f, 20f, 0.05f)
        drawMesh(feltMesh, Mat4.identity(), feltTex, 1f, 1f, 1f, 0.06f, 10f, 0.04f)

        // 3. Head string & kitchen zone highlight when ball-in-hand
        val headX = -s.halfW * 0.5f
        if (s.ballInHand && s.kitchenOnly) {
            drawMesh(
                aimSegMesh,
                Mat4.multiply(Mat4.translate(headX, 0f, 0.002f), Mat4.multiply(Mat4.rotateZ((Math.PI / 2.0).toFloat()), Mat4.scale(s.halfH * 1.98f, 1.8f, 1f))),
                0, s.accentRgb[0], s.accentRgb[1], s.accentRgb[2], 0f, 4f, 0f, 0.85f,
            )
        } else {
            drawMesh(
                aimSegMesh,
                Mat4.multiply(Mat4.translate(headX, 0f, 0.0015f), Mat4.multiply(Mat4.rotateZ((Math.PI / 2.0).toFloat()), Mat4.scale(s.halfH * 1.98f, 0.7f, 1f))),
                0, 0.96f, 0.95f, 0.91f, 0f, 4f, 0f, 0.24f,
            )
        }

        // 4. Walnut rails + emerald K66 rubber cushion noses
        val railW = 0.095f
        val railZ = s.railTopZ * 0.5f - 0.011f
        drawMesh(railLongMesh, Mat4.translate(0f, s.halfH + railW * 0.5f, railZ), walnutTex, 1f, 1f, 1f, 0.34f, 44f, 0.16f)
        drawMesh(railLongMesh, Mat4.translate(0f, -s.halfH - railW * 0.5f, railZ), walnutTex, 1f, 1f, 1f, 0.34f, 44f, 0.16f)
        drawMesh(railShortMesh, Mat4.translate(-s.halfW - railW * 0.5f, 0f, railZ), walnutTex, 1f, 1f, 1f, 0.34f, 44f, 0.16f)
        drawMesh(railShortMesh, Mat4.translate(s.halfW + railW * 0.5f, 0f, railZ), walnutTex, 1f, 1f, 1f, 0.34f, 44f, 0.16f)

        val cushZ = s.railTopZ * 0.36f
        drawMesh(cushionLongMesh, Mat4.translate(0f, s.halfH + 0.010f, cushZ), 0, 0.04f, 0.38f, 0.25f, 0.12f, 16f, 0.05f)
        drawMesh(cushionLongMesh, Mat4.translate(0f, -s.halfH - 0.010f, cushZ), 0, 0.04f, 0.38f, 0.25f, 0.12f, 16f, 0.05f)
        drawMesh(cushionShortMesh, Mat4.translate(-s.halfW - 0.010f, 0f, cushZ), 0, 0.04f, 0.38f, 0.25f, 0.12f, 16f, 0.05f)
        drawMesh(cushionShortMesh, Mat4.translate(s.halfW + 0.010f, 0f, cushZ), 0, 0.04f, 0.38f, 0.25f, 0.12f, 16f, 0.05f)

        // 5. Inlaid pearl diamond sights + Master blue chalk cube on foot rail
        val dTopZ = s.railTopZ + 0.0012f
        for (i in 1..7) {
            if (i == 4) continue
            val dx = -s.halfW + s.halfW * 2f * (i / 8f)
            drawMesh(diamondMesh, Mat4.translate(dx, s.halfH + railW * 0.5f, dTopZ), 0, 0.96f, 0.92f, 0.80f, 0.56f, 44f, 0.22f)
            drawMesh(diamondMesh, Mat4.translate(dx, -s.halfH - railW * 0.5f, dTopZ), 0, 0.96f, 0.92f, 0.80f, 0.56f, 44f, 0.22f)
        }
        drawMesh(
            chalkMesh,
            Mat4.multiply(Mat4.translate(s.halfW + railW * 0.48f, s.halfH * 0.38f, s.railTopZ + 0.011f), Mat4.rotateZ(0.32f)),
            0, 0.16f, 0.48f, 0.86f, 0.08f, 8f, 0f,
        )

        // 6. Six recessed pocket wells with brushed brass rims
        val pockets = listOf(
            -s.halfW to -s.halfH,
            0f to -s.halfH - 0.01f,
            s.halfW to -s.halfH,
            -s.halfW to s.halfH,
            0f to s.halfH + 0.01f,
            s.halfW to s.halfH,
        )
        pockets.forEach { (px, py) ->
            drawMesh(pocketRimMesh, Mat4.translate(px, py, 0.0008f), 0, 0.72f, 0.56f, 0.26f, 0.68f, 52f, 0.28f)
            drawMesh(pocketMesh, Mat4.translate(px, py, 0.0014f), 0, 0.02f, 0.02f, 0.024f, 0.03f, 8f, 0f)
        }

        // 7. Subtle overhead green-shaded lamp fixtures above table (pool-hall atmosphere)
        drawMesh(lampShadeMesh, Mat4.translate(-s.halfW * 0.44f, 0f, 1.34f), 0, 0.06f, 0.24f, 0.16f, 0.35f, 36f, 0.12f)
        drawMesh(lampShadeMesh, Mat4.translate(s.halfW * 0.44f, 0f, 1.34f), 0, 0.06f, 0.24f, 0.16f, 0.35f, 36f, 0.12f)

        // 8. Grounded contact shadows (jump-aware height scaling)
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

        // 9. 3D UV-mapped billiard balls rotated by exact simulation quaternion
        GLES30.glUseProgram(program)
        s.balls.forEach { b ->
            val rot = Mat4.fromQuat(b.qx, b.qy, b.qz, b.qw)
            val sc = Mat4.scale(s.ballR * b.scale, s.ballR * b.scale, s.ballR * b.scale)
            val tr = Mat4.translate(b.x, b.y, b.z)
            val model = Mat4.multiply(tr, Mat4.multiply(rot, sc))
            val texId = ballTex.getOrElse(b.id) { ballTex[0] }
            drawMesh(sphereMesh, model, texId, 1f, 1f, 1f, 0.92f, 108f, 0.38f, b.alpha)
        }

        // 10. Aim line, ball-in-hand halo & responsive 3D cue stick (shifted by draw/follow/English!)
        val cue = s.balls.firstOrNull { it.id == 0 }
        if (cue != null && s.showCue) {
            if (s.ballInHand) {
                val r = s.ballR * 1.58f
                drawMesh(
                    ringMesh,
                    Mat4.multiply(Mat4.translate(cue.x, cue.y, 0.0024f), Mat4.scale(r, r, 1f)),
                    0, s.accentRgb[0], s.accentRgb[1], s.accentRgb[2], 0f, 4f, 0f, 0.38f,
                )
            }
            if (s.hasAimEnd) {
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
                    drawMesh(aimSegMesh, mAim, 0, 0.98f, 0.96f, 0.92f, 0f, 4f, 0f, 0.58f)
                    val gR = s.ballR * 0.92f
                    drawMesh(
                        ringMesh,
                        Mat4.multiply(Mat4.translate(s.aimEndX, s.aimEndY, 0.0025f), Mat4.scale(gR, gR, 1f)),
                        0, 0.98f, 0.96f, 0.92f, 0f, 4f, 0f, 0.28f,
                    )
                }
            }

            // Offset cue tip contact laterally (English: tipX) and vertically (follow/draw: tipY)
            val pull = s.ballR * 1.25f + s.cuePullback * 0.34f
            val tipOffY = s.tipX * s.ballR * 0.72f
            val tipOffZ = s.tipY * s.ballR * 0.72f
            val base = Mat4.multiply(
                Mat4.translate(cue.x, cue.y, cue.z),
                Mat4.multiply(
                    Mat4.rotateZ(s.aimYaw),
                    Mat4.multiply(
                        Mat4.translate(0f, tipOffY, tipOffZ),
                        Mat4.multiply(Mat4.rotateY(-s.elevRad), Mat4.translate(-pull, 0f, 0f)),
                    ),
                ),
            )
            val ca = s.cueAlpha.coerceIn(0f, 1f)
            drawMesh(cueTipMesh, base, 0, 0.14f, 0.52f, 0.90f, 0.14f, 12f, 0f, ca)
            drawMesh(cueFerruleMesh, Mat4.multiply(base, Mat4.translate(-0.011f, 0f, 0f)), 0, 0.96f, 0.95f, 0.92f, 0.45f, 40f, 0.12f, ca)
            drawMesh(cueShaftMesh, Mat4.multiply(base, Mat4.translate(-0.033f, 0f, 0f)), 0, 0.92f, 0.80f, 0.60f, 0.48f, 44f, 0.10f, ca)
            drawMesh(cueButtMesh, Mat4.multiply(base, Mat4.translate(-0.633f, 0f, 0f)), 0, 0.16f, 0.12f, 0.11f, 0.58f, 56f, 0.18f, ca)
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
            uniform vec3 uEyePos;
            uniform int uUseTex;
            uniform sampler2D uTex;
            uniform vec3 uBaseColor;
            uniform float uSpecular;
            uniform float uShininess;
            uniform float uFresnel;
            uniform float uAlpha;
            uniform vec3 uFogColor;
            uniform float uFogStart;
            uniform float uFogEnd;
            out vec4 fragColor;
            vec3 lamp(vec3 lp, vec3 n, vec3 v, vec3 albedo) {
                vec3 lvec = lp - vWorldPos;
                float dist = length(lvec);
                vec3 l = lvec / max(dist, 0.001);
                float atten = 1.0 / (1.0 + 0.13 * dist * dist);
                float diff = max(dot(n, l), 0.0);
                vec3 h = normalize(l + v);
                float spec = pow(max(dot(n, h), 0.0), uShininess) * uSpecular;
                return (albedo * diff * 0.78 + vec3(1.0, 0.96, 0.88) * spec) * atten;
            }
            void main() {
                vec3 albedo = uUseTex == 1 ? texture(uTex, vUv).rgb : uBaseColor;
                vec3 n = normalize(vWorldNorm);
                vec3 v = normalize(uEyePos - vWorldPos);
                vec3 col = albedo * 0.28;
                col += lamp(uLight1, n, v, albedo);
                col += lamp(uLight2, n, v, albedo);
                float rim = pow(1.0 - max(dot(n, v), 0.0), 3.0) * uFresnel;
                col += vec3(0.95, 0.97, 1.0) * rim;
                float eyeDist = length(uEyePos - vWorldPos);
                float fog = clamp((eyeDist - uFogStart) / max(uFogEnd - uFogStart, 0.001), 0.0, 1.0);
                col = mix(col, uFogColor, fog * 0.78);
                fragColor = vec4(col, uAlpha);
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
