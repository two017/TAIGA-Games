package app.taiga.games.engine3d

import android.opengl.GLES30
import android.opengl.GLSurfaceView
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
    val trackLen: Float,
    val trackHalfW: Float,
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
 * Lightweight OpenGL ES 3.0 renderer for the 3D Marble Race.
 * Reuses TAIGA-Games engine3d math/meshes with warm overhead lighting and atmospheric fog.
 */
class MarbleRaceGLRenderer(
    private val trackSegments: List<TrackSegment>,
) : GLSurfaceView.Renderer {

    data class TrackSegment(
        val cx: Float,
        val cy: Float,
        val cz: Float,
        val yaw: Float,
        val len: Float,
        val halfW: Float,
        val isFinish: Boolean = false,
        val isBumper: Boolean = false,
    )

    @Volatile
    var scene: MarbleRaceSceneState? = null

    private var program = 0
    private var uMvp = 0
    private var uModel = 0
    private var uColor = 0
    private var uEye = 0
    private var width = 1
    private var height = 1
    private val mvp = FloatArray(16)

    private lateinit var sphereMesh: MarbleGpuMesh
    private lateinit var segMesh: MarbleGpuMesh
    private lateinit var railMesh: MarbleGpuMesh
    private lateinit var bumperMesh: MarbleGpuMesh

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glClearColor(0.06f, 0.06f, 0.07f, 1f)
        program = buildProgram(VERT_SRC, FRAG_SRC)
        uMvp = GLES30.glGetUniformLocation(program, "uMvp")
        uModel = GLES30.glGetUniformLocation(program, "uModel")
        uColor = GLES30.glGetUniformLocation(program, "uColor")
        uEye = GLES30.glGetUniformLocation(program, "uEye")

        sphereMesh = MarbleGpuMesh(Mesh3D.sphere(14, 18))
        segMesh = MarbleGpuMesh(Mesh3D.box(1.06f, 1.0f, 0.08f))
        railMesh = MarbleGpuMesh(Mesh3D.box(1.08f, 0.09f, 0.22f))
        bumperMesh = MarbleGpuMesh(Mesh3D.box(0.28f, 0.28f, 0.24f))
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
        val eye = s.camera.eyePosition()

        GLES30.glUseProgram(program)
        GLES30.glUniform3f(uEye, eye.x, eye.y, eye.z)

        fun draw(mesh: MarbleGpuMesh, model: FloatArray, r: Float, g: Float, b: Float) {
            Mat4.multiply(vp, model, mvp)
            GLES30.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
            GLES30.glUniformMatrix4fv(uModel, 1, false, model, 0)
            GLES30.glUniform3f(uColor, r, g, b)
            mesh.draw()
        }

        // Draw track bed, side rails, bumpers & finish stripe
        trackSegments.forEachIndexed { idx, seg ->
            val base = Mat4.multiply(Mat4.translate(seg.cx, seg.cy, seg.cz - 0.04f), Mat4.rotateZ(seg.yaw))
            val bedCol = when {
                seg.isFinish -> floatArrayOf(0.98f, 0.96f, 0.92f)
                idx % 2 == 0 -> floatArrayOf(0.14f, 0.16f, 0.20f)
                else -> floatArrayOf(0.18f, 0.20f, 0.25f)
            }
            draw(segMesh, Mat4.multiply(base, Mat4.scale(seg.len, seg.halfW * 2f, 1f)), bedCol[0], bedCol[1], bedCol[2])

            val railL = Mat4.multiply(base, Mat4.multiply(Mat4.translate(0f, seg.halfW + 0.045f, 0.11f), Mat4.scale(seg.len, 1f, 1f)))
            val railR = Mat4.multiply(base, Mat4.multiply(Mat4.translate(0f, -seg.halfW - 0.045f, 0.11f), Mat4.scale(seg.len, 1f, 1f)))
            draw(railMesh, railL, 0.92f, 0.34f, 0.12f)
            draw(railMesh, railR, 0.92f, 0.34f, 0.12f)

            if (seg.isBumper) {
                val bMat = Mat4.multiply(base, Mat4.translate(0f, 0f, 0.14f))
                draw(bumperMesh, bMat, 0.98f, 0.78f, 0.18f)
            }
        }

        // Draw marbles
        s.marbles.forEach { m ->
            val model = Mat4.multiply(Mat4.translate(m.x, m.y, m.z), Mat4.scale(m.radius, m.radius, m.radius))
            draw(sphereMesh, model, m.r, m.g, m.b)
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
            out vec4 fragColor;
            void main() {
                vec3 N = normalize(vWorldNorm);
                vec3 L = normalize(vec3(-0.35, -0.45, 0.85));
                vec3 V = normalize(uEye - vWorldPos);
                vec3 H = normalize(L + V);
                float diff = max(dot(N, L), 0.0);
                float spec = pow(max(dot(N, H), 0.0), 48.0) * 0.55;
                float rim = pow(1.0 - max(dot(N, V), 0.0), 3.0) * 0.18;
                vec3 lit = uColor * (0.34 + 0.72 * diff) + vec3(spec) + vec3(rim * 0.9, rim * 0.6, rim * 0.4);
                float dist = length(uEye - vWorldPos);
                float fog = clamp((dist - 7.0) / 18.0, 0.0, 1.0);
                vec3 finalCol = mix(lit, vec3(0.06, 0.06, 0.07), fog);
                fragColor = vec4(finalCol, 1.0);
            }
        """.trimIndent()

        fun buildSegments(samples: List<Pair<Float, Pair<Float, Float>>>, halfW: Float): List<MarbleRaceGLRenderer.TrackSegment> {
            val out = ArrayList<TrackSegment>(samples.size)
            for (i in 0 until samples.size - 1) {
                val (s0, p0) = samples[i]
                val (_, p1) = samples[i + 1]
                val dx = p1.first - p0.first
                val dy = p1.second - p0.second
                val len = kotlin.math.hypot(dx, dy).coerceAtLeast(0.05f)
                out.add(
                    TrackSegment(
                        cx = (p0.first + p1.first) * 0.5f,
                        cy = (p0.second + p1.second) * 0.5f,
                        cz = -s0 * 0.16f + kotlin.math.sin(s0 * 0.34f) * 0.28f,
                        yaw = atan2(dy, dx),
                        len = len,
                        halfW = halfW,
                        isFinish = i >= samples.size - 4,
                        isBumper = (i > 4 && i < samples.size - 6 && i % 10 == 0),
                    ),
                )
            }
            return out
        }
    }
}
