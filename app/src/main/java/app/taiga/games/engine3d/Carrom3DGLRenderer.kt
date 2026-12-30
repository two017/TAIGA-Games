package app.taiga.games.engine3d

import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import android.view.MotionEvent
import app.taiga.games.CarromEngine
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

data class CarromSceneState(
    val camera: OrbitCamera,
    val discs: List<CarromEngine.Disc>,
    val aimGuide: CarromEngine.AimGuide?,
    val showAim: Boolean,
    val strikerValid: Boolean,
    val strikerPower: Float,
    val aimYaw: Float,
    val activeSide: Int, // 0=-Y, 1=+X, 2=+Y, 3=-X
    val isShooting: Boolean,
)

private class CarromGpuMesh(data: MeshData) {
    val indexCount = data.indices.size
    val vbo: Int
    val ibo: Int

    init {
        val bufs = IntArray(2)
        GLES30.glGenBuffers(2, bufs, 0)
        vbo = bufs[0]; ibo = bufs[1]
        val vb = ByteBuffer.allocateDirect(data.vertices.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(data.vertices); position(0) }
        val ib = ByteBuffer.allocateDirect(data.indices.size * 2)
            .order(ByteOrder.nativeOrder()).asShortBuffer().apply { put(data.indices); position(0) }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.vertices.size * 4, vb, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, data.indices.size * 2, ib, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    fun draw() {
        val stride = Mesh3D.FLOATS_PER_VERTEX * 4
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 6 * 4)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glDisableVertexAttribArray(2)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }
}

/**
 * OpenGL ES 3.0 Carrom 3D renderer:
 * - High-res 1024×1024 procedural birch plywood Carrom board with compass rose & regulation baselines
 * - Rosewood beveled hardwood outer frame + brass corner caps + dark recessed pocket wells
 * - Turned 3D cylinder discs (ivory, ebony, crimson Queen, amber-pearl striker) with soft contact shadows
 * - Analytic aim ray, ghost striker ring, target disc trajectory & rail bounce guide
 */
class Carrom3DGLRenderer : GLSurfaceView.Renderer {
    @Volatile
    var scene: CarromSceneState? = null

    private var program = 0
    private var uMvp = 0
    private var uModel = 0
    private var uColor = 0
    private var uUseTex = 0
    private var uEye = 0
    private var uSpec = 0
    private var uAlpha = 0
    private var uTex = 0

    private var width = 1
    private var height = 1
    private val mvp = FloatArray(16)

    private lateinit var boardMesh: CarromGpuMesh
    private lateinit var floorMesh: CarromGpuMesh
    private lateinit var boxMesh: CarromGpuMesh
    private lateinit var discSideMesh: CarromGpuMesh
    private lateinit var discTopMesh: CarromGpuMesh
    private lateinit var pocketMesh: CarromGpuMesh
    private lateinit var ringMesh: CarromGpuMesh

    private var texBoard = 0
    private var texFrame = 0
    private var texWhite = 0
    private var texBlack = 0
    private var texQueen = 0
    private var texStriker = 0

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glClearColor(0.045f, 0.040f, 0.036f, 1f)

        program = buildProgram(VERT_SRC, FRAG_SRC)
        uMvp = GLES30.glGetUniformLocation(program, "uMvp")
        uModel = GLES30.glGetUniformLocation(program, "uModel")
        uColor = GLES30.glGetUniformLocation(program, "uColor")
        uUseTex = GLES30.glGetUniformLocation(program, "uUseTex")
        uEye = GLES30.glGetUniformLocation(program, "uEye")
        uSpec = GLES30.glGetUniformLocation(program, "uSpec")
        uAlpha = GLES30.glGetUniformLocation(program, "uAlpha")
        uTex = GLES30.glGetUniformLocation(program, "uTex")

        val h = CarromEngine.HALF
        boardMesh = CarromGpuMesh(Mesh3D.quadXY(h, h))
        floorMesh = CarromGpuMesh(Mesh3D.quadXY(2.6f, 2.6f))
        boxMesh = CarromGpuMesh(Mesh3D.box(1f, 1f, 1f))
        discSideMesh = CarromGpuMesh(Mesh3D.taperedVerticalZ(0.98f, 1.0f, 1f, 28))
        discTopMesh = CarromGpuMesh(Mesh3D.discXY(1f, 28))
        pocketMesh = CarromGpuMesh(Mesh3D.discXY(CarromEngine.POCKET_R, 24))
        ringMesh = CarromGpuMesh(buildRingMesh(0.82f, 1.0f, 28))

        texBoard = uploadTexture(CarromTextures.boardTexture(1024))
        texFrame = uploadTexture(CarromTextures.woodFrameTexture(256))
        texWhite = uploadTexture(CarromTextures.discTopTexture(CarromEngine.DiscColor.WHITE))
        texBlack = uploadTexture(CarromTextures.discTopTexture(CarromEngine.DiscColor.BLACK))
        texQueen = uploadTexture(CarromTextures.discTopTexture(CarromEngine.DiscColor.QUEEN))
        texStriker = uploadTexture(CarromTextures.discTopTexture(CarromEngine.DiscColor.STRIKER))
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = w.coerceAtLeast(1)
        height = h.coerceAtLeast(1)
        GLES30.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        val s = scene ?: return
        val aspect = width.toFloat() / height.toFloat()
        val vp = s.camera.viewProjMatrix(aspect)
        val eye = s.camera.eye()

        GLES30.glUseProgram(program)
        GLES30.glUniform3f(uEye, eye.x, eye.y, eye.z)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glUniform1i(uTex, 0)

        fun draw(
            mesh: CarromGpuMesh,
            model: FloatArray,
            r: Float,
            g: Float,
            b: Float,
            texId: Int = 0,
            spec: Float = 0.28f,
            alpha: Float = 1f,
        ) {
            Mat4.multiply(vp, model, mvp)
            GLES30.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
            GLES30.glUniformMatrix4fv(uModel, 1, false, model, 0)
            GLES30.glUniform3f(uColor, r, g, b)
            GLES30.glUniform1f(uSpec, spec)
            GLES30.glUniform1f(uAlpha, alpha)
            if (texId != 0) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
                GLES30.glUniform1f(uUseTex, 1f)
            } else {
                GLES30.glUniform1f(uUseTex, 0f)
            }
            mesh.draw()
        }

        val h = CarromEngine.HALF
        val fw = CarromEngine.FRAME_W
        val fh = CarromEngine.FRAME_H

        // 1. Warm dark tabletop room backdrop
        draw(floorMesh, Mat4.translate(0f, 0f, -0.022f), 0.085f, 0.068f, 0.058f, spec = 0.05f)

        // 2. Playing surface (1024×1024 procedural birch plywood with full ICF art)
        draw(boardMesh, Mat4.identity(), 1f, 1f, 1f, texId = texBoard, spec = 0.26f)

        // 3. Rosewood hardwood outer frame (4 rails + dark base slab underneath)
        draw(
            boxMesh,
            Mat4.multiply(Mat4.translate(0f, 0f, -0.011f), Mat4.scale((h + fw) * 2f, (h + fw) * 2f, 0.020f)),
            0.22f, 0.12f, 0.07f, spec = 0.12f,
        )
        val railSpan = (h + fw) * 2f
        val railMid = h + fw * 0.5f
        val railZ = fh * 0.5f
        draw(boxMesh, Mat4.multiply(Mat4.translate(0f, railMid, railZ), Mat4.scale(railSpan, fw, fh)), 1f, 1f, 1f, texId = texFrame, spec = 0.42f)
        draw(boxMesh, Mat4.multiply(Mat4.translate(0f, -railMid, railZ), Mat4.scale(railSpan, fw, fh)), 1f, 1f, 1f, texId = texFrame, spec = 0.42f)
        draw(boxMesh, Mat4.multiply(Mat4.translate(railMid, 0f, railZ), Mat4.scale(fw, h * 2f, fh)), 1f, 1f, 1f, texId = texFrame, spec = 0.42f)
        draw(boxMesh, Mat4.multiply(Mat4.translate(-railMid, 0f, railZ), Mat4.scale(fw, h * 2f, fh)), 1f, 1f, 1f, texId = texFrame, spec = 0.42f)

        // Subtle brass corner accent caps on outer frame corners
        for ((sx, sy) in listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)) {
            draw(
                boxMesh,
                Mat4.multiply(Mat4.translate(sx * railMid, sy * railMid, fh + 0.001f), Mat4.scale(fw * 1.02f, fw * 1.02f, 0.003f)),
                0.76f, 0.58f, 0.28f, spec = 0.78f,
            )
        }

        // 4. Recessed corner pocket wells
        for ((px, py) in CarromEngine.POCKETS) {
            draw(pocketMesh, Mat4.translate(px, py, 0.0008f), 0.03f, 0.025f, 0.02f, spec = 0.04f)
        }

        // 5. Aim guide, ghost striker ring, rail bounce, and target coin vector
        val guide = s.aimGuide
        if (s.showAim && guide != null) {
            val zLine = 0.0025f
            fun drawSeg(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, r: Float, g: Float, b: Float, alpha: Float) {
                val dx = x1 - x0; val dy = y1 - y0
                val len = hypot(dx, dy)
                if (len < 0.003f) return
                val yaw = atan2(dy, dx)
                val model = Mat4.multiply(
                    Mat4.translate((x0 + x1) * 0.5f, (y0 + y1) * 0.5f, zLine),
                    Mat4.multiply(Mat4.rotateZ(yaw), Mat4.scale(len, width, 0.0012f)),
                )
                draw(boxMesh, model, r, g, b, spec = 0.05f, alpha = alpha)
            }
            val lr = if (s.strikerValid) 0.14f else 1f
            val lg = if (s.strikerValid) 0.90f else 0.26f
            val lb = if (s.strikerValid) 0.62f else 0.18f
            drawSeg(guide.startX, guide.startY, guide.hitX, guide.hitY, 0.0042f, lr, lg, lb, 0.88f)
            // Ghost striker outline ring at contact point
            val sr = CarromEngine.STRIKER_R
            draw(
                ringMesh,
                Mat4.multiply(Mat4.translate(guide.hitX, guide.hitY, zLine), Mat4.scale(sr, sr, 1f)),
                lr, lg, lb, spec = 0.05f, alpha = 0.82f,
            )
            // Target coin trajectory arrow
            if (guide.targetEndX != null && guide.targetEndY != null) {
                val hitCoin = s.discs.firstOrNull { it.id == guide.hitDiscId }
                if (hitCoin != null) {
                    drawSeg(hitCoin.x, hitCoin.y, guide.targetEndX, guide.targetEndY, 0.0038f, 1f, 0.72f, 0.20f, 0.86f)
                }
            }
            // Rail rebound segment
            if (guide.bounceEndX != null && guide.bounceEndY != null) {
                drawSeg(guide.hitX, guide.hitY, guide.bounceEndX, guide.bounceEndY, 0.0032f, 0.95f, 0.95f, 0.90f, 0.52f)
            }
            // Pulled-back power elastic bar behind the striker
            if (s.strikerPower > 0.04f) {
                val pullLen = 0.03f + s.strikerPower * 0.12f
                val bx = guide.startX - cos(s.aimYaw) * pullLen
                val by = guide.startY - sin(s.aimYaw) * pullLen
                drawSeg(guide.startX, guide.startY, bx, by, 0.0065f, 1f, 0.36f, 0.10f, 0.92f)
            }
        }

        // 6. Discs & Striker (side cylinder + textured top cap + soft shadow under active discs)
        for (d in s.discs) {
            if (d.pocketed && d.dropProgress >= 1f) continue
            val isStriker = d.color == CarromEngine.DiscColor.STRIKER
            val baseR = if (isStriker) CarromEngine.STRIKER_R else CarromEngine.COIN_R
            val baseH = if (isStriker) CarromEngine.STRIKER_H else CarromEngine.COIN_H
            val dp = if (d.pocketed) d.dropProgress.coerceIn(0f, 1f) else 0f
            val r = baseR * (1f - dp * 0.35f)
            val zDrop = -dp * 0.020f
            val alpha = 1f - dp * 0.9f

            // Soft contact shadow slightly offset from overhead light
            if (!d.pocketed) {
                draw(
                    discTopMesh,
                    Mat4.multiply(Mat4.translate(d.x + 0.002f, d.y - 0.002f, 0.0011f), Mat4.scale(r * 1.07f, r * 1.07f, 1f)),
                    0.06f, 0.04f, 0.02f, spec = 0f, alpha = 0.28f,
                )
            }

            // Invalid striker placement ring
            if (isStriker && !s.isShooting) {
                val rr = if (s.strikerValid) 0.14f else 1.0f
                val rg = if (s.strikerValid) 0.92f else 0.18f
                val rb = if (s.strikerValid) 0.62f else 0.16f
                draw(
                    ringMesh,
                    Mat4.multiply(Mat4.translate(d.x, d.y, 0.0018f), Mat4.scale(r * 1.32f, r * 1.32f, 1f)),
                    rr, rg, rb, spec = 0.1f, alpha = 0.72f,
                )
            }

            val (sr, sg, sb, topTex, spec) = when (d.color) {
                CarromEngine.DiscColor.WHITE -> Quint(0.86f, 0.79f, 0.66f, texWhite, 0.38f)
                CarromEngine.DiscColor.BLACK -> Quint(0.11f, 0.10f, 0.11f, texBlack, 0.56f)
                CarromEngine.DiscColor.QUEEN -> Quint(0.68f, 0.10f, 0.14f, texQueen, 0.60f)
                CarromEngine.DiscColor.STRIKER -> Quint(0.92f, 0.80f, 0.58f, texStriker, 0.85f)
            }

            draw(
                discSideMesh,
                Mat4.multiply(Mat4.translate(d.x, d.y, baseH * 0.5f + zDrop), Mat4.scale(r, r, baseH)),
                sr, sg, sb, spec = spec, alpha = alpha,
            )
            draw(
                discTopMesh,
                Mat4.multiply(Mat4.translate(d.x, d.y, baseH + zDrop + 0.0002f), Mat4.scale(r * 0.98f, r * 0.98f, 1f)),
                1f, 1f, 1f, texId = topTex, spec = spec * 0.9f, alpha = alpha,
            )
        }
    }

    private data class Quint(val r: Float, val g: Float, val b: Float, val tex: Int, val spec: Float)

    private fun uploadTexture(bmp: Bitmap): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        bmp.recycle()
        return ids[0]
    }

    private fun buildRingMesh(innerR: Float, outerR: Float, segs: Int): MeshData {
        val verts = ArrayList<Float>((segs + 1) * 2 * Mesh3D.FLOATS_PER_VERTEX)
        val idx = ArrayList<Short>(segs * 6)
        for (i in 0..segs) {
            val u = i.toFloat() / segs
            val a = u * (2f * PI.toFloat())
            val c = cos(a); val s = sin(a)
            verts.addAll(listOf(c * innerR, s * innerR, 0f, 0f, 0f, 1f, u, 0f))
            verts.addAll(listOf(c * outerR, s * outerR, 0f, 0f, 0f, 1f, u, 1f))
        }
        for (i in 0 until segs) {
            val a = (i * 2).toShort()
            val b = (a + 1).toShort()
            val c = (a + 3).toShort()
            val d = (a + 2).toShort()
            idx.addAll(listOf(a, b, c, a, c, d))
        }
        return MeshData(verts.toFloatArray(), idx.toShortArray())
    }

    private fun buildProgram(vSrc: String, fSrc: String): Int {
        fun compile(type: Int, src: String): Int {
            val sh = GLES30.glCreateShader(type)
            GLES30.glShaderSource(sh, src)
            GLES30.glCompileShader(sh)
            val status = IntArray(1)
            GLES30.glGetShaderiv(sh, GLES30.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                android.util.Log.e("Carrom3DGL", "Shader compile failed: " + GLES30.glGetShaderInfoLog(sh))
                GLES30.glDeleteShader(sh)
                return 0
            }
            return sh
        }
        val vs = compile(GLES30.GL_VERTEX_SHADER, vSrc)
        val fs = compile(GLES30.GL_FRAGMENT_SHADER, fSrc)
        if (vs == 0 || fs == 0) return 0
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val link = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, link, 0)
        if (link[0] == 0) {
            android.util.Log.e("Carrom3DGL", "Program link failed: " + GLES30.glGetProgramInfoLog(prog))
            GLES30.glDeleteProgram(prog)
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)
            return 0
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return prog
    }

    companion object {
        private val VERT_SRC = """
            #version 300 es
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec3 aNorm;
            layout(location = 2) in vec2 aUv;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            out vec3 vPos;
            out vec3 vNorm;
            out vec2 vUv;
            void main() {
                vec4 world = uModel * vec4(aPos, 1.0);
                vPos = world.xyz;
                vNorm = mat3(uModel) * aNorm;
                vUv = aUv;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """.trimIndent()

        private val FRAG_SRC = """
            #version 300 es
            precision mediump float;
            in vec3 vPos;
            in vec3 vNorm;
            in vec2 vUv;
            uniform vec3 uColor;
            uniform float uUseTex;
            uniform vec3 uEye;
            uniform float uSpec;
            uniform float uAlpha;
            uniform sampler2D uTex;
            out vec4 fragColor;
            void main() {
                vec3 N = normalize(vNorm);
                vec3 V = normalize(uEye - vPos);
                vec3 L1 = normalize(vec3(0.35, -0.45, 1.45) - vPos);
                vec3 L2 = normalize(vec3(-0.55, 0.40, 1.10) - vPos);
                vec3 base = uUseTex > 0.5 ? texture(uTex, vUv).rgb * uColor : uColor;
                float diff1 = max(dot(N, L1), 0.0);
                float diff2 = max(dot(N, L2), 0.0) * 0.35;
                vec3 H1 = normalize(L1 + V);
                float spec = pow(max(dot(N, H1), 0.0), 34.0) * uSpec;
                float distFog = smoothstep(1.3, 3.8, length(vPos - uEye));
                vec3 col = base * (0.36 + 0.62 * diff1 + diff2) + vec3(spec);
                col = mix(col, vec3(0.055, 0.048, 0.042), distFog * 0.45);
                fragColor = vec4(col, uAlpha);
            }
        """.trimIndent()
    }
}

/**
 * Interactive OpenGL ES 3.0 viewport for Carrom 3D:
 * - Single-finger drag anywhere aims smoothly (relative horizontal turn adjusts yaw)
 * - Two-finger pinch zooms the camera in/out
 */
@Composable
fun Carrom3DGLView(
    scene: CarromSceneState,
    modifier: Modifier = Modifier,
    onAimDelta: (dxPx: Float, dyPx: Float) -> Unit,
    onZoom: (scale: Float) -> Unit,
) {
    val renderer = remember { Carrom3DGLRenderer() }
    renderer.scene = scene
    val curAim by rememberUpdatedState(onAimDelta)
    val curZoom by rememberUpdatedState(onZoom)
    val viewRef = remember { arrayOfNulls<GLSurfaceView>(1) }

    DisposableEffect(Unit) {
        viewRef[0]?.onResume()
        onDispose { viewRef[0]?.onPause() }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            object : GLSurfaceView(ctx) {
                private var lastX = 0f
                private var lastY = 0f
                private var lastSpan = 0f

                override fun onTouchEvent(event: MotionEvent): Boolean {
                    if (event.pointerCount >= 2) {
                        val span = hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0))
                        if (lastSpan > 1f && span > 1f) {
                            curZoom(span / lastSpan)
                        }
                        lastSpan = span
                        return true
                    }
                    lastSpan = 0f
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            lastX = event.x
                            lastY = event.y
                            return true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val dx = event.x - lastX
                            val dy = event.y - lastY
                            lastX = event.x
                            lastY = event.y
                            curAim(dx, dy)
                            return true
                        }
                        else -> return true
                    }
                }
            }.apply {
                setEGLContextClientVersion(3)
                setRenderer(renderer)
                renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                viewRef[0] = this
            }
        },
        update = { it.requestRender() },
    )
}
