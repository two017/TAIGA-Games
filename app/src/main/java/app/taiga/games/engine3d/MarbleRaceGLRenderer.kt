package app.taiga.games.engine3d

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import app.taiga.games.MarbleRaceEngine
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class MarbleRenderItem(
    val x: Float,
    val y: Float,
    val z: Float,
    val r: Float,
    val g: Float,
    val b: Float,
    val radius: Float,
    val rollS: Float,
    val rollLat: Float,
)

data class MarbleRaceSceneState(
    val camera: OrbitCamera,
    val marbles: List<MarbleRenderItem>,
    val preset: MarbleRaceEngine.TrackPreset,
    val obstacles: List<MarbleRaceGLRenderer.ObstacleVisual>,
    val finishArch: MarbleRaceGLRenderer.FinishArch,
    val funnelPos: Vec3,
)

private class MarbleGpuMesh(data: MeshData) {
    var indexCount = data.indices.size
    val vbo: Int
    val ibo: Int

    init {
        val bufs = IntArray(2)
        GLES30.glGenBuffers(2, bufs, 0)
        vbo = bufs[0]; ibo = bufs[1]
        upload(data)
    }

    fun upload(data: MeshData) {
        indexCount = data.indices.size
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
 * OpenGL ES 3.0 Marble Race renderer with:
 * - Continuous smooth extruded spline track ribbon & continuous guardrails (zero stairs!)
 * - Mid-course 3D vortex funnel / pinhole drop-in bowl linking upper & lower track tiers
 * - Exact-dimension obstacles (flashing bumpers, boost pads, split dividers, chicanes)
 * - Glossy cat-eye swirl marbles with live rolling spin
 */
class MarbleRaceGLRenderer : GLSurfaceView.Renderer {

    data class ObstacleVisual(
        val x: Float,
        val y: Float,
        val z: Float,
        val yaw: Float,
        val halfLen: Float,
        val halfW: Float,
        val kind: MarbleRaceEngine.ObstacleKind,
        val hitFlash: Float = 0f,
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
    private var uStripe = 0
    private var uGlow = 0
    private var width = 1
    private var height = 1
    private val mvp = FloatArray(16)
    private var builtPreset: MarbleRaceEngine.TrackPreset? = null

    private lateinit var bedRibbonMesh: MarbleGpuMesh
    private lateinit var railsRibbonMesh: MarbleGpuMesh
    private lateinit var funnelBowlMesh: MarbleGpuMesh
    private lateinit var funnelHoleMesh: MarbleGpuMesh
    private lateinit var sphereMesh: MarbleGpuMesh
    private lateinit var unitBoxMesh: MarbleGpuMesh
    private lateinit var cylMesh: MarbleGpuMesh

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glClearColor(0.055f, 0.055f, 0.068f, 1f)
        program = buildProgram(VERT_SRC, FRAG_SRC)
        uMvp = GLES30.glGetUniformLocation(program, "uMvp")
        uModel = GLES30.glGetUniformLocation(program, "uModel")
        uColor = GLES30.glGetUniformLocation(program, "uColor")
        uEye = GLES30.glGetUniformLocation(program, "uEye")
        uSpec = GLES30.glGetUniformLocation(program, "uSpec")
        uStripe = GLES30.glGetUniformLocation(program, "uStripe")
        uGlow = GLES30.glGetUniformLocation(program, "uGlow")

        sphereMesh = MarbleGpuMesh(Mesh3D.sphere(20, 28))
        unitBoxMesh = MarbleGpuMesh(Mesh3D.box(1f, 1f, 1f))
        cylMesh = MarbleGpuMesh(Mesh3D.taperedVerticalZ(0.92f, 1.0f, 1f, 20))
        funnelBowlMesh = MarbleGpuMesh(buildFunnelBowlMesh(outerR = 1.65f, innerR = 0.28f, depth = 1.55f, segs = 28))
        funnelHoleMesh = MarbleGpuMesh(Mesh3D.discXY(0.28f, 20))

        val initialPreset = MarbleRaceEngine.TrackPreset.HAIRPIN
        bedRibbonMesh = MarbleGpuMesh(buildTrackBedRibbon(initialPreset))
        railsRibbonMesh = MarbleGpuMesh(buildTrackRailsRibbon(initialPreset))
        builtPreset = initialPreset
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
        if (builtPreset != p) {
            bedRibbonMesh.upload(buildTrackBedRibbon(p))
            railsRibbonMesh.upload(buildTrackRailsRibbon(p))
            builtPreset = p
        }
        val aspect = width.toFloat() / height.toFloat()
        val vp = s.camera.viewProjMatrix(aspect)
        val eye = s.camera.eye()

        GLES30.glUseProgram(program)
        GLES30.glUniform3f(uEye, eye.x, eye.y, eye.z)

        fun draw(mesh: MarbleGpuMesh, model: FloatArray, r: Float, g: Float, b: Float, spec: Float = 0.42f, stripe: Float = 0f, glow: Float = 0f) {
            Mat4.multiply(vp, model, mvp)
            GLES30.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
            GLES30.glUniformMatrix4fv(uModel, 1, false, model, 0)
            GLES30.glUniform3f(uColor, r, g, b)
            GLES30.glUniform1f(uSpec, spec)
            GLES30.glUniform1f(uStripe, stripe)
            GLES30.glUniform1f(uGlow, glow)
            mesh.draw()
        }

        val id = Mat4.identity()
        // 1. Continuous silky-smooth track bed & raised guardrails (ZERO staircase!)
        draw(bedRibbonMesh, id, p.bedRgbA[0], p.bedRgbA[1], p.bedRgbA[2], spec = 0.22f)
        draw(railsRibbonMesh, id, p.railRgb[0], p.railRgb[1], p.railRgb[2], spec = 0.56f)

        // 2. Iconic mid-course 3D vortex funnel / drop-in bowl with center pinhole!
        val fp = s.funnelPos
        draw(funnelBowlMesh, Mat4.translate(fp.x, fp.y, fp.z + 0.08f), p.bedRgbB[0] + 0.06f, p.bedRgbB[1] + 0.06f, p.bedRgbB[2] + 0.08f, spec = 0.58f, glow = 0.08f)
        draw(funnelHoleMesh, Mat4.translate(fp.x, fp.y, fp.z - 1.44f), 0.02f, 0.02f, 0.025f, spec = 0.05f)

        // 3. Exact-dimension obstacles with hit-flash recoil!
        s.obstacles.forEach { ob ->
            val base = Mat4.multiply(Mat4.translate(ob.x, ob.y, ob.z), Mat4.rotateZ(ob.yaw))
            val f = ob.hitFlash.coerceIn(0f, 1f)
            when (ob.kind) {
                MarbleRaceEngine.ObstacleKind.BUMPER -> {
                    val pulse = 1f + f * 0.22f
                    val rCol = (p.accentRgb[0] * (1f - f) + f).coerceIn(0f, 1f)
                    val gCol = (p.accentRgb[1] * (1f - f) + f).coerceIn(0f, 1f)
                    val bCol = (p.accentRgb[2] * (1f - f) + f).coerceIn(0f, 1f)
                    draw(
                        cylMesh,
                        Mat4.multiply(base, Mat4.multiply(Mat4.translate(0f, 0f, 0.16f), Mat4.scale(ob.halfW * pulse, ob.halfW * pulse, 0.32f))),
                        rCol, gCol, bCol, spec = 0.88f, glow = f * 0.7f,
                    )
                    draw(
                        cylMesh,
                        Mat4.multiply(base, Mat4.multiply(Mat4.translate(0f, 0f, 0.33f), Mat4.scale(ob.halfW * 0.62f * pulse, ob.halfW * 0.62f * pulse, 0.04f))),
                        0.10f, 0.10f, 0.12f, spec = 0.4f,
                    )
                }
                MarbleRaceEngine.ObstacleKind.BOOST -> {
                    draw(
                        unitBoxMesh,
                        Mat4.multiply(base, Mat4.multiply(Mat4.translate(0f, 0f, 0.015f), Mat4.scale(ob.halfLen * 2f, ob.halfW * 2f, 0.03f))),
                        0.08f, 0.94f, 0.74f, spec = 0.92f, glow = 0.38f + f * 0.45f,
                    )
                }
                MarbleRaceEngine.ObstacleKind.DIVIDER -> {
                    draw(
                        unitBoxMesh,
                        Mat4.multiply(base, Mat4.multiply(Mat4.translate(0f, 0f, 0.16f), Mat4.scale(ob.halfLen * 2f, ob.halfW * 2f, 0.32f))),
                        (0.82f + f * 0.16f).coerceAtMost(1f), (0.79f + f * 0.16f).coerceAtMost(1f), (0.74f + f * 0.16f).coerceAtMost(1f), spec = 0.50f, glow = f * 0.25f,
                    )
                    draw(
                        cylMesh,
                        Mat4.multiply(base, Mat4.multiply(Mat4.translate(-ob.halfLen, 0f, 0.16f), Mat4.scale(ob.halfW * 1.05f, ob.halfW * 1.05f, 0.33f))),
                        p.accentRgb[0], p.accentRgb[1], p.accentRgb[2], spec = 0.7f,
                    )
                }
                MarbleRaceEngine.ObstacleKind.CHICANE_L, MarbleRaceEngine.ObstacleKind.CHICANE_R -> {
                    draw(
                        unitBoxMesh,
                        Mat4.multiply(base, Mat4.multiply(Mat4.translate(0f, 0f, 0.16f), Mat4.scale(ob.halfLen * 2f, ob.halfW * 2f, 0.32f))),
                        (p.railRgb[0] + f * 0.4f).coerceAtMost(1f),
                        (p.railRgb[1] + f * 0.4f).coerceAtMost(1f),
                        (p.railRgb[2] + f * 0.4f).coerceAtMost(1f),
                        spec = 0.52f, glow = f * 0.35f,
                    )
                }
            }
        }

        // 4. Finish gantry arch + bright finish line bar
        val arch = s.finishArch
        val archBase = Mat4.multiply(Mat4.translate(arch.x, arch.y, arch.z), Mat4.rotateZ(arch.yaw))
        draw(unitBoxMesh, Mat4.multiply(archBase, Mat4.multiply(Mat4.translate(0f, 0f, 0.015f), Mat4.scale(0.32f, arch.halfW * 2.0f, 0.025f))), 0.96f, 0.94f, 0.90f, spec = 0.4f, glow = 0.18f)
        draw(unitBoxMesh, Mat4.multiply(archBase, Mat4.multiply(Mat4.translate(0f, arch.halfW + 0.08f, 0.65f), Mat4.scale(0.16f, 0.16f, 1.3f))), 0.88f, 0.86f, 0.82f, spec = 0.65f)
        draw(unitBoxMesh, Mat4.multiply(archBase, Mat4.multiply(Mat4.translate(0f, -arch.halfW - 0.08f, 0.65f), Mat4.scale(0.16f, 0.16f, 1.3f))), 0.88f, 0.86f, 0.82f, spec = 0.65f)
        draw(unitBoxMesh, Mat4.multiply(archBase, Mat4.multiply(Mat4.translate(0f, 0f, 1.24f), Mat4.scale(0.20f, arch.halfW * 2.4f, 0.22f))), p.accentRgb[0], p.accentRgb[1], p.accentRgb[2], spec = 0.78f, glow = 0.20f)

        // 5. Rolling glossy glass marbles with visible equatorial swirl stripe
        s.marbles.forEach { m ->
            val rot = Mat4.multiply(Mat4.rotateY(m.rollS), Mat4.rotateX(m.rollLat))
            val model = Mat4.multiply(
                Mat4.translate(m.x, m.y, m.z),
                Mat4.multiply(rot, Mat4.scale(m.radius, m.radius, m.radius)),
            )
            draw(sphereMesh, model, m.r, m.g, m.b, spec = 0.96f, stripe = 1.0f)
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
            out vec3 vLocalPos;
            void main() {
                vec4 wp = uModel * vec4(aPos, 1.0);
                vWorldPos = wp.xyz;
                vWorldNorm = normalize(mat3(uModel) * aNorm);
                vLocalPos = aPos;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """.trimIndent()

        private val FRAG_SRC = """
            #version 300 es
            precision mediump float;
            in vec3 vWorldPos;
            in vec3 vWorldNorm;
            in vec3 vLocalPos;
            uniform vec3 uColor;
            uniform vec3 uEye;
            uniform float uSpec;
            uniform float uStripe;
            uniform float uGlow;
            out vec4 fragColor;
            void main() {
                vec3 base = uColor;
                if (uStripe > 0.5) {
                    float band = smoothstep(0.18, 0.04, abs(vLocalPos.z - sin(vLocalPos.x * 3.0) * 0.16));
                    base = mix(base, vec3(0.96, 0.96, 0.98), band * 0.72);
                }
                vec3 N = normalize(vWorldNorm);
                vec3 L = normalize(vec3(-0.32, -0.44, 0.86));
                vec3 V = normalize(uEye - vWorldPos);
                vec3 H = normalize(L + V);
                float diff = max(dot(N, L), 0.0);
                float spec = pow(max(dot(N, H), 0.0), 64.0) * uSpec;
                float rim = pow(1.0 - max(dot(N, V), 0.0), 3.0) * 0.24;
                vec3 lit = base * (0.32 + 0.80 * diff + uGlow) + vec3(spec) + vec3(rim * 0.95, rim * 0.72, rim * 0.45);
                lit = (lit * (2.51 * lit + 0.03)) / (lit * (2.43 * lit + 0.59) + 0.14);
                lit = clamp(lit, 0.0, 1.0);
                float dist = length(uEye - vWorldPos);
                float fog = clamp((dist - 9.0) / 24.0, 0.0, 1.0);
                vec3 finalCol = mix(lit, vec3(0.055, 0.055, 0.068), fog);
                fragColor = vec4(finalCol, 1.0);
            }
        """.trimIndent()

        /** Continuous smooth ribbon connecting spline cross-sections (ZERO stairs!). */
        private fun buildTrackBedRibbon(preset: MarbleRaceEngine.TrackPreset): MeshData {
            val samples = MarbleRaceEngine.buildTrackSamples(preset, 150)
            val verts = ArrayList<Float>(samples.size * 2 * Mesh3D.FLOATS_PER_VERTEX)
            val idx = ArrayList<Short>((samples.size - 1) * 6)
            for (i in samples.indices) {
                val p = samples[i]
                val pNext = samples.getOrElse(i + 1) { p }
                val pPrev = samples.getOrElse(i - 1) { p }
                val tx = pNext.x - pPrev.x
                val ty = pNext.y - pPrev.y
                val tz = pNext.z - pPrev.z
                // Smooth surface normal = right x tangent
                var nx = p.ry * tz
                var ny = -p.rx * tz
                var nz = p.rx * ty - p.ry * tx
                val nLen = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
                nx /= nLen; ny /= nLen; nz /= nLen
                if (nz < 0f) { nx = -nx; ny = -ny; nz = -nz }

                val u = i.toFloat() / (samples.size - 1)
                val lx = p.x - p.rx * p.halfW; val ly = p.y - p.ry * p.halfW
                val rx = p.x + p.rx * p.halfW; val ry = p.y + p.ry * p.halfW
                verts.addAll(listOf(lx, ly, p.z, nx, ny, nz, u, 0f))
                verts.addAll(listOf(rx, ry, p.z, nx, ny, nz, u, 1f))
            }
            for (i in 0 until samples.size - 1) {
                if (preset.hasFunnel) {
                    val midS = (samples[i].s + samples[i + 1].s) * 0.5f
                    if (midS > MarbleRaceEngine.FUNNEL_ENTRY_S + 0.05f && midS < MarbleRaceEngine.FUNNEL_EXIT_S - 0.15f) continue
                }
                val a = (i * 2).toShort()
                val b = (a + 1).toShort()
                val c = (a + 2).toShort()
                val d = (a + 3).toShort()
                idx.addAll(listOf(a, b, d, a, d, c))
            }
            return MeshData(verts.toFloatArray(), idx.toShortArray())
        }

        /** Continuous raised left & right sidewalls following the smooth spline slope. */
        private fun buildTrackRailsRibbon(preset: MarbleRaceEngine.TrackPreset): MeshData {
            val samples = MarbleRaceEngine.buildTrackSamples(preset, 150)
            val verts = ArrayList<Float>(samples.size * 8 * Mesh3D.FLOATS_PER_VERTEX)
            val idx = ArrayList<Short>((samples.size - 1) * 24)
            val wallH = 0.28f
            val wallT = 0.10f
            fun addWallSide(sign: Float) {
                val baseOffset = verts.size / Mesh3D.FLOATS_PER_VERTEX
                for (i in samples.indices) {
                    val p = samples[i]
                    val inOff = p.halfW * sign
                    val outOff = (p.halfW + wallT) * sign
                    val ix = p.x + p.rx * inOff; val iy = p.y + p.ry * inOff
                    val ox = p.x + p.rx * outOff; val oy = p.y + p.ry * outOff
                    val nx = -p.rx * sign; val ny = -p.ry * sign
                    val u = i.toFloat() / (samples.size - 1)
                    // 0=inBot, 1=inTop, 2=outTop, 3=outBot
                    verts.addAll(listOf(ix, iy, p.z, nx, ny, 0.2f, u, 0f))
                    verts.addAll(listOf(ix, iy, p.z + wallH, nx, ny, 0.6f, u, 0.5f))
                    verts.addAll(listOf(ox, oy, p.z + wallH, -nx, -ny, 0.6f, u, 0.7f))
                    verts.addAll(listOf(ox, oy, p.z, -nx, -ny, 0.2f, u, 1f))
                }
                for (i in 0 until samples.size - 1) {
                    if (preset.hasFunnel) {
                        val midS = (samples[i].s + samples[i + 1].s) * 0.5f
                        if (midS > MarbleRaceEngine.FUNNEL_ENTRY_S + 0.05f && midS < MarbleRaceEngine.FUNNEL_EXIT_S - 0.15f) continue
                    }
                    val b0 = baseOffset + i * 4
                    val b1 = baseOffset + (i + 1) * 4
                    // inner face
                    idx.addAll(listOf(b0.toShort(), (b0 + 1).toShort(), (b1 + 1).toShort(), b0.toShort(), (b1 + 1).toShort(), b1.toShort()))
                    // top cap
                    idx.addAll(listOf((b0 + 1).toShort(), (b0 + 2).toShort(), (b1 + 2).toShort(), (b0 + 1).toShort(), (b1 + 2).toShort(), (b1 + 1).toShort()))
                    // outer face
                    idx.addAll(listOf((b0 + 2).toShort(), (b0 + 3).toShort(), (b1 + 3).toShort(), (b0 + 2).toShort(), (b1 + 3).toShort(), (b1 + 2).toShort()))
                }
            }
            addWallSide(-1f)
            addWallSide(1f)
            return MeshData(verts.toFloatArray(), idx.toShortArray())
        }

        /** Smooth hyperbolic vortex funnel / drop-in bowl with a central pinhole drop. */
        private fun buildFunnelBowlMesh(outerR: Float, innerR: Float, depth: Float, segs: Int): MeshData {
            val rings = 10
            val verts = ArrayList<Float>((rings + 1) * (segs + 1) * Mesh3D.FLOATS_PER_VERTEX)
            val idx = ArrayList<Short>(rings * segs * 6)
            for (r in 0..rings) {
                val t = r.toFloat() / rings
                val rad = outerR * (1f - t) + innerR * t
                val z = -depth * (t * t)
                for (s in 0..segs) {
                    val u = s.toFloat() / segs
                    val a = u * (2f * PI.toFloat())
                    val c = cos(a); val sn = sin(a)
                    verts.addAll(listOf(c * rad, sn * rad, z, -c * 0.6f, -sn * 0.6f, 0.8f, u, t))
                }
            }
            val row = segs + 1
            for (r in 0 until rings) {
                for (s in 0 until segs) {
                    val a = (r * row + s).toShort()
                    val b = (a + 1).toShort()
                    val c = ((r + 1) * row + s).toShort()
                    val d = (c + 1).toShort()
                    idx.addAll(listOf(a, c, d, a, d, b))
                }
            }
            return MeshData(verts.toFloatArray(), idx.toShortArray())
        }

        fun buildFinishArch(preset: MarbleRaceEngine.TrackPreset): FinishArch {
            val fin = MarbleRaceEngine.trackPoint(MarbleRaceEngine.TRACK_LEN - 0.7f, preset)
            return FinishArch(fin.x, fin.y, fin.z, atan2(fin.ty, fin.tx), fin.halfW)
        }

        fun buildFunnelPos(preset: MarbleRaceEngine.TrackPreset): Vec3 {
            val fp = MarbleRaceEngine.trackPoint(MarbleRaceEngine.FUNNEL_CENTER_S - 0.6f, preset)
            return Vec3(fp.x, fp.y, fp.z)
        }

        fun buildObstacleVisuals(
            preset: MarbleRaceEngine.TrackPreset,
            obstacles: List<MarbleRaceEngine.Obstacle>,
        ): List<ObstacleVisual> = obstacles.map { ob ->
            val tp = MarbleRaceEngine.trackPoint(ob.s, preset)
            ObstacleVisual(
                x = tp.x + tp.rx * ob.lat,
                y = tp.y + tp.ry * ob.lat,
                z = tp.z,
                yaw = atan2(tp.ty, tp.tx),
                halfLen = ob.halfLen,
                halfW = ob.halfW,
                kind = ob.kind,
                hitFlash = ob.hitFlash,
            )
        }
    }
}
