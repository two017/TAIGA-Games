package app.taiga.games.engine3d

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import app.taiga.games.MarbleRaceEngine
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.atan2

data class MarbleRenderItem(
    val x: Float,
    val y: Float,
    val z: Float,
    val r: Float,
    val g: Float,
    val b: Float,
    val radius: Float,
)

data class MarbleRaceSceneState(
    val camera: OrbitCamera,
    val marbles: List<MarbleRenderItem>,
    val preset: MarbleRaceEngine.TrackPreset,
    val trackSegments: List<MarbleRaceGLRenderer.TrackSegment>,
    val obstacles: List<MarbleRaceGLRenderer.ObstacleVisual>,
    val finishArch: MarbleRaceGLRenderer.FinishArch,
)

private class MarbleGpuMesh(data: MeshData) {
    val indexCount = data.indices.size
    val vbo: Int
    val ibo: Int

    init {
        val bufs = IntArray(2)
        GLES30.glGenBuffers(2, bufs, 0)
        vbo = bufs[0]; ibo = bufs[1]
        val vb = ByteBuffer.allocateDirect(data.vertices.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(data.vertices); position(0)
            }
        val ib = ByteBuffer.allocateDirect(data.indices.size * 2)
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

    fun draw() {
        val stride = Mesh3D.FLOATS_PER_VERTEX * 4
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }
}

/**
 * OpenGL ES 3.0 renderer for the 3D Marble Race with themed track presets,
 * cylindrical bumpers, speed-boost pads, lane dividers, chicane gates, finish arch,
 * ACES filmic tone mapping, and atmospheric depth fog.
 */
class MarbleRaceGLRenderer : GLSurfaceView.Renderer {

    data class TrackSegment(
        val cx: Float,
        val cy: Float,
        val cz: Float,
        val yaw: Float,
        val len: Float,
        val halfW: Float,
        val isFinish: Boolean = false,
    )

    data class ObstacleVisual(
        val x: Float,
        val y: Float,
        val z: Float,
        val yaw: Float,
        val kind: MarbleRaceEngine.ObstacleKind,
    )

    data class FinishArch(
        val x: Float,
        val y: Float,
        val z: Float,
        val yaw: Float,
        val halfW: Float,
    )

    @Volatile
    var scene: MarbleRaceSceneState? = null

    private var program = 0
    private var uMvp = 0
    private var uModel = 0
    private var uColor = 0
    private var uEye = 0
    private var uSpec = 0
    private var width = 1
    private var height = 1
    private val mvp = FloatArray(16)

    private lateinit var sphereMesh: MarbleGpuMesh
    private lateinit var segMesh: MarbleGpuMesh
    private lateinit var railMesh: MarbleGpuMesh
    private lateinit var bumperMesh: MarbleGpuMesh
    private lateinit var boostPadMesh: MarbleGpuMesh
    private lateinit var dividerMesh: MarbleGpuMesh
    private lateinit var chicaneMesh: MarbleGpuMesh
    private lateinit var pillarMesh: MarbleGpuMesh
    private lateinit var crossbarMesh: MarbleGpuMesh

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glClearColor(0.055f, 0.055f, 0.068f, 1f)
        program = buildProgram(VERT_SRC, FRAG_SRC)
        uMvp = GLES30.glGetUniformLocation(program, "uMvp")
        uModel = GLES30.glGetUniformLocation(program, "uModel")
        uColor = GLES30.glGetUniformLocation(program, "uColor")
        uEye = GLES30.glGetUniformLocation(program, "uEye")
        uSpec = GLES30.glGetUniformLocation(program, "uSpec")

        sphereMesh = MarbleGpuMesh(Mesh3D.sphere(18, 24))
        segMesh = MarbleGpuMesh(Mesh3D.box(1.08f, 1.0f, 0.09f))
        railMesh = MarbleGpuMesh(Mesh3D.box(1.10f, 0.095f, 0.24f))
        bumperMesh = MarbleGpuMesh(Mesh3D.taperedVerticalZ(0.16f, 0.19f, 0.26f, 18))
        boostPadMesh = MarbleGpuMesh(Mesh3D.box(0.86f, 0.44f, 0.024f))
        dividerMesh = MarbleGpuMesh(Mesh3D.box(1.05f, 0.16f, 0.26f))
        chicaneMesh = MarbleGpuMesh(Mesh3D.box(0.22f, 0.52f, 0.24f))
        pillarMesh = MarbleGpuMesh(Mesh3D.box(0.14f, 0.14f, 1.15f))
        crossbarMesh = MarbleGpuMesh(Mesh3D.box(0.18f, 1.0f, 0.18f))
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = w.coerceAtLeast(1)
        height = h.coerceAtLeast(1)
        GLES30.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        val s = scene ?: return
        val p = s.preset
        val aspect = width.toFloat() / height.toFloat()
        val vp = s.camera.viewProjMatrix(aspect)
        val eye = s.camera.eye()

        GLES30.glUseProgram(program)
        GLES30.glUniform3f(uEye, eye.x, eye.y, eye.z)

        fun draw(mesh: MarbleGpuMesh, model: FloatArray, r: Float, g: Float, b: Float, spec: Float = 0.42f) {
            Mat4.multiply(vp, model, mvp)
            GLES30.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
            GLES30.glUniformMatrix4fv(uModel, 1, false, model, 0)
            GLES30.glUniform3f(uColor, r, g, b)
            GLES30.glUniform1f(uSpec, spec)
            mesh.draw()
        }

        // 1. Track bed + side guardrails
        s.trackSegments.forEachIndexed { idx, seg ->
            val base = Mat4.multiply(Mat4.translate(seg.cx, seg.cy, seg.cz - 0.045f), Mat4.rotateZ(seg.yaw))
            val bedCol = when {
                seg.isFinish -> floatArrayOf(0.95f, 0.93f, 0.88f)
                idx % 2 == 0 -> p.bedRgbA
                else -> p.bedRgbB
            }
            draw(segMesh, Mat4.multiply(base, Mat4.scale(seg.len, seg.halfW * 2f, 1f)), bedCol[0], bedCol[1], bedCol[2], spec = 0.16f)

            val railL = Mat4.multiply(base, Mat4.multiply(Mat4.translate(0f, seg.halfW + 0.048f, 0.11f), Mat4.scale(seg.len, 1f, 1f)))
            val railR = Mat4.multiply(base, Mat4.multiply(Mat4.translate(0f, -seg.halfW - 0.048f, 0.11f), Mat4.scale(seg.len, 1f, 1f)))
            draw(railMesh, railL, p.railRgb[0], p.railRgb[1], p.railRgb[2], spec = 0.52f)
            draw(railMesh, railR, p.railRgb[0], p.railRgb[1], p.railRgb[2], spec = 0.52f)
        }

        // 2. Obstacles: bumpers, boost pads, lane dividers, chicanes
        s.obstacles.forEach { ob ->
            val base = Mat4.multiply(Mat4.translate(ob.x, ob.y, ob.z), Mat4.rotateZ(ob.yaw))
            when (ob.kind) {
                MarbleRaceEngine.ObstacleKind.BUMPER ->
                    draw(bumperMesh, Mat4.multiply(base, Mat4.translate(0f, 0f, 0.13f)), p.accentRgb[0], p.accentRgb[1], p.accentRgb[2], spec = 0.85f)
                MarbleRaceEngine.ObstacleKind.BOOST ->
                    draw(boostPadMesh, Mat4.multiply(base, Mat4.translate(0f, 0f, 0.015f)), 0.12f, 0.96f, 0.72f, spec = 0.92f)
                MarbleRaceEngine.ObstacleKind.DIVIDER ->
                    draw(dividerMesh, Mat4.multiply(base, Mat4.translate(0f, 0f, 0.13f)), 0.82f, 0.80f, 0.76f, spec = 0.45f)
                MarbleRaceEngine.ObstacleKind.CHICANE_L, MarbleRaceEngine.ObstacleKind.CHICANE_R ->
                    draw(chicaneMesh, Mat4.multiply(base, Mat4.translate(0f, 0f, 0.12f)), p.railRgb[0] * 0.92f, p.railRgb[1] * 0.92f, p.railRgb[2] * 0.92f, spec = 0.5f)
            }
        }

        // 3. Finish gantry arch
        val arch = s.finishArch
        val archBase = Mat4.multiply(Mat4.translate(arch.x, arch.y, arch.z), Mat4.rotateZ(arch.yaw))
        draw(pillarMesh, Mat4.multiply(archBase, Mat4.translate(0f, arch.halfW + 0.06f, 0.56f)), 0.88f, 0.86f, 0.82f, spec = 0.65f)
        draw(pillarMesh, Mat4.multiply(archBase, Mat4.translate(0f, -arch.halfW - 0.06f, 0.56f)), 0.88f, 0.86f, 0.82f, spec = 0.65f)
        draw(
            crossbarMesh,
            Mat4.multiply(archBase, Mat4.multiply(Mat4.translate(0f, 0f, 1.08f), Mat4.scale(1f, arch.halfW * 2.35f, 1f))),
            p.accentRgb[0], p.accentRgb[1], p.accentRgb[2], spec = 0.75f,
        )

        // 4. Glossy marbles
        s.marbles.forEach { m ->
            val model = Mat4.multiply(Mat4.translate(m.x, m.y, m.z), Mat4.scale(m.radius, m.radius, m.radius))
            draw(sphereMesh, model, m.r, m.g, m.b, spec = 0.95f)
        }
    }

    private fun buildProgram(vSrc: String, fSrc: String): Int {
        val vs = compile(GLES30.GL_VERTEX_SHADER, vSrc)
        val fs = compile(GLES30.GL_FRAGMENT_SHADER, fSrc)
        return GLES30.glCreateProgram().also {
            GLES30.glAttachShader(it, vs)
            GLES30.glAttachShader(it, fs)
            GLES30.glLinkProgram(it)
        }
    }

    private fun compile(type: Int, src: String): Int =
        GLES30.glCreateShader(type).also {
            GLES30.glShaderSource(it, src)
            GLES30.glCompileShader(it)
        }

    companion object {
        private val VERT_SRC = """
            #version 300 es
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec3 aNorm;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            out vec3 vWorldPos;
            out vec3 vWorldNorm;
            void main() {
                vec4 wp = uModel * vec4(aPos, 1.0);
                vWorldPos = wp.xyz;
                vWorldNorm = normalize(mat3(uModel) * aNorm);
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """.trimIndent()

        private val FRAG_SRC = """
            #version 300 es
            precision mediump float;
            in vec3 vWorldPos;
            in vec3 vWorldNorm;
            uniform vec3 uColor;
            uniform vec3 uEye;
            uniform float uSpec;
            out vec4 fragColor;
            void main() {
                vec3 N = normalize(vWorldNorm);
                vec3 L = normalize(vec3(-0.32, -0.44, 0.86));
                vec3 V = normalize(uEye - vWorldPos);
                vec3 H = normalize(L + V);
                float diff = max(dot(N, L), 0.0);
                float spec = pow(max(dot(N, H), 0.0), 56.0) * uSpec;
                float rim = pow(1.0 - max(dot(N, V), 0.0), 3.0) * 0.22;
                vec3 lit = uColor * (0.30 + 0.82 * diff) + vec3(spec) + vec3(rim * 0.95, rim * 0.72, rim * 0.45);
                // ACES filmic tone mapping for crisp glossy marbles & track highlights
                lit = (lit * (2.51 * lit + 0.03)) / (lit * (2.43 * lit + 0.59) + 0.14);
                lit = clamp(lit, 0.0, 1.0);
                float dist = length(uEye - vWorldPos);
                float fog = clamp((dist - 7.5) / 20.0, 0.0, 1.0);
                vec3 finalCol = mix(lit, vec3(0.055, 0.055, 0.068), fog);
                fragColor = vec4(finalCol, 1.0);
            }
        """.trimIndent()

        fun buildGeometry(
            preset: MarbleRaceEngine.TrackPreset,
            obstacles: List<MarbleRaceEngine.Obstacle>,
        ): Triple<List<TrackSegment>, List<ObstacleVisual>, FinishArch> {
            val samples = MarbleRaceEngine.buildTrackSamples(preset, 112)
            val segs = ArrayList<TrackSegment>(samples.size)
            for (i in 0 until samples.size - 1) {
                val p0 = samples[i]
                val p1 = samples[i + 1]
                val dx = p1.x - p0.x
                val dy = p1.y - p0.y
                val len = kotlin.math.hypot(dx, dy).coerceAtLeast(0.05f)
                segs.add(
                    TrackSegment(
                        cx = (p0.x + p1.x) * 0.5f,
                        cy = (p0.y + p1.y) * 0.5f,
                        cz = (p0.z + p1.z) * 0.5f,
                        yaw = atan2(dy, dx),
                        len = len,
                        halfW = (p0.halfW + p1.halfW) * 0.5f,
                        isFinish = i >= samples.size - 4,
                    ),
                )
            }
            val obs = obstacles.map { ob ->
                val tp = MarbleRaceEngine.trackPoint(ob.s, preset)
                ObstacleVisual(
                    x = tp.x + tp.rx * ob.lat,
                    y = tp.y + tp.ry * ob.lat,
                    z = tp.z,
                    yaw = atan2(tp.ty, tp.tx),
                    kind = ob.kind,
                )
            }
            val fin = MarbleRaceEngine.trackPoint(MarbleRaceEngine.TRACK_LEN - 0.7f, preset)
            val arch = FinishArch(
                x = fin.x,
                y = fin.y,
                z = fin.z,
                yaw = atan2(fin.ty, fin.tx),
                halfW = fin.halfW,
            )
            return Triple(segs, obs, arch)
        }
    }
}
