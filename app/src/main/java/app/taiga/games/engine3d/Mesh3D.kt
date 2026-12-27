package app.taiga.games.engine3d

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Interleaved vertex buffer: position(3), normal(3), uv(2) = 8 floats per vertex. */
class MeshData(val vertices: FloatArray, val indices: ShortArray)

object Mesh3D {
    const val FLOATS_PER_VERTEX = 8

    /** Builds a unit UV sphere (radius = 1) with smooth normals and equirectangular UVs. */
    fun sphere(stacks: Int = 20, slices: Int = 32): MeshData {
        val verts = ArrayList<Float>((stacks + 1) * (slices + 1) * FLOATS_PER_VERTEX)
        val idx = ArrayList<Short>(stacks * slices * 6)
        for (i in 0..stacks) {
            val v = i.toFloat() / stacks
            val phi = v * PI.toFloat()
            val sinP = sin(phi)
            val cosP = cos(phi)
            for (j in 0..slices) {
                val u = j.toFloat() / slices
                val theta = u * (2f * PI.toFloat())
                val x = sinP * cos(theta)
                val y = sinP * sin(theta)
                val z = cosP
                verts.add(x); verts.add(y); verts.add(z)
                verts.add(x); verts.add(y); verts.add(z)
                verts.add(u); verts.add(v)
            }
        }
        val row = slices + 1
        for (i in 0 until stacks) {
            for (j in 0 until slices) {
                val a = (i * row + j).toShort()
                val b = ((i + 1) * row + j).toShort()
                val c = ((i + 1) * row + j + 1).toShort()
                val d = (i * row + j + 1).toShort()
                idx.add(a); idx.add(b); idx.add(d)
                idx.add(b); idx.add(c); idx.add(d)
            }
        }
        return MeshData(verts.toFloatArray(), idx.toShortArray())
    }

    /** Builds a flat horizontal quad centered at (0, 0, 0) spanning [-hw..hw] x [-hh..hh]. */
    fun quadXY(hw: Float, hh: Float, uScale: Float = 1f, vScale: Float = 1f): MeshData {
        val v = floatArrayOf(
            -hw, -hh, 0f, 0f, 0f, 1f, 0f, vScale,
            hw, -hh, 0f, 0f, 0f, 1f, uScale, vScale,
            hw, hh, 0f, 0f, 0f, 1f, uScale, 0f,
            -hw, hh, 0f, 0f, 0f, 1f, 0f, 0f,
        )
        val i = shortArrayOf(0, 1, 2, 0, 2, 3)
        return MeshData(v, i)
    }

    /** Builds an axis-aligned box with flat-shaded face normals. */
    fun box(sx: Float, sy: Float, sz: Float): MeshData {
        val hx = sx * 0.5f; val hy = sy * 0.5f; val hz = sz * 0.5f
        val verts = ArrayList<Float>(24 * FLOATS_PER_VERTEX)
        val idx = ArrayList<Short>(36)
        fun face(nx: Float, ny: Float, nz: Float, p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray) {
            val base = (verts.size / FLOATS_PER_VERTEX).toShort()
            verts.addAll(listOf(p0[0], p0[1], p0[2], nx, ny, nz, 0f, 1f))
            verts.addAll(listOf(p1[0], p1[1], p1[2], nx, ny, nz, 1f, 1f))
            verts.addAll(listOf(p2[0], p2[1], p2[2], nx, ny, nz, 1f, 0f))
            verts.addAll(listOf(p3[0], p3[1], p3[2], nx, ny, nz, 0f, 0f))
            idx.addAll(listOf(base, (base + 1).toShort(), (base + 2).toShort(), base, (base + 2).toShort(), (base + 3).toShort()))
        }
        face(0f, 0f, 1f, floatArrayOf(-hx, -hy, hz), floatArrayOf(hx, -hy, hz), floatArrayOf(hx, hy, hz), floatArrayOf(-hx, hy, hz))
        face(0f, 0f, -1f, floatArrayOf(-hx, hy, -hz), floatArrayOf(hx, hy, -hz), floatArrayOf(hx, -hy, -hz), floatArrayOf(-hx, -hy, -hz))
        face(1f, 0f, 0f, floatArrayOf(hx, -hy, -hz), floatArrayOf(hx, hy, -hz), floatArrayOf(hx, hy, hz), floatArrayOf(hx, -hy, hz))
        face(-1f, 0f, 0f, floatArrayOf(-hx, hy, -hz), floatArrayOf(-hx, -hy, -hz), floatArrayOf(-hx, -hy, hz), floatArrayOf(-hx, hy, hz))
        face(0f, 1f, 0f, floatArrayOf(hx, hy, -hz), floatArrayOf(-hx, hy, -hz), floatArrayOf(-hx, hy, hz), floatArrayOf(hx, hy, hz))
        face(0f, -1f, 0f, floatArrayOf(-hx, -hy, -hz), floatArrayOf(hx, -hy, -hz), floatArrayOf(hx, -hy, hz), floatArrayOf(-hx, -hy, hz))
        return MeshData(verts.toFloatArray(), idx.toShortArray())
    }

    /**
     * Builds a tapered cylinder along the -X axis (tip at x = 0 with radius r0, butt at x = -length with radius r1).
     * Used for the 3D wooden cue stick!
     */
    fun taperedStick(r0: Float, r1: Float, length: Float, segs: Int = 16): MeshData {
        val verts = ArrayList<Float>((segs + 1) * 2 * FLOATS_PER_VERTEX)
        val idx = ArrayList<Short>(segs * 6)
        for (i in 0..segs) {
            val u = i.toFloat() / segs
            val a = u * (2f * PI.toFloat())
            val ny = cos(a)
            val nz = sin(a)
            verts.addAll(listOf(0f, r0 * ny, r0 * nz, 0f, ny, nz, u, 0f))
            verts.addAll(listOf(-length, r1 * ny, r1 * nz, 0f, ny, nz, u, 1f))
        }
        for (i in 0 until segs) {
            val a = (i * 2).toShort()
            val b = (a + 1).toShort()
            val c = (a + 3).toShort()
            val d = (a + 2).toShort()
            idx.addAll(listOf(a, b, d, b, c, d))
        }
        return MeshData(verts.toFloatArray(), idx.toShortArray())
    }

    /** Builds a flat disc on Z = 0 for pocket wells and table diamonds. */
    fun discXY(radius: Float, segs: Int = 20): MeshData {
        val verts = ArrayList<Float>((segs + 2) * FLOATS_PER_VERTEX)
        val idx = ArrayList<Short>(segs * 3)
        verts.addAll(listOf(0f, 0f, 0f, 0f, 0f, 1f, 0.5f, 0.5f))
        for (i in 0..segs) {
            val a = (i.toFloat() / segs) * (2f * PI.toFloat())
            val x = cos(a); val y = sin(a)
            verts.addAll(listOf(x * radius, y * radius, 0f, 0f, 0f, 1f, 0.5f + x * 0.5f, 0.5f + y * 0.5f))
        }
        for (i in 1..segs) {
            idx.addAll(listOf(0, i.toShort(), (i + 1).toShort()))
        }
        return MeshData(verts.toFloatArray(), idx.toShortArray())
    }

    /**
     * Vertical tapered cylinder centered at Z=0 spanning [-height/2 .. +height/2].
     * Used for conical bar-box table legs, flared leveling feet, and recessed pocket wells.
     */
    fun taperedVerticalZ(rTop: Float, rBot: Float, height: Float, segs: Int = 20): MeshData {
        val hz = height * 0.5f
        val verts = ArrayList<Float>((segs + 1) * 2 * FLOATS_PER_VERTEX)
        val idx = ArrayList<Short>(segs * 6)
        for (i in 0..segs) {
            val u = i.toFloat() / segs
            val a = u * (2f * PI.toFloat())
            val nx = cos(a); val ny = sin(a)
            verts.addAll(listOf(rTop * nx, rTop * ny, hz, nx, ny, 0.15f, u, 0f))
            verts.addAll(listOf(rBot * nx, rBot * ny, -hz, nx, ny, 0.15f, u, 1f))
        }
        for (i in 0 until segs) {
            val a = (i * 2).toShort()
            val b = (a + 1).toShort()
            val c = (a + 3).toShort()
            val d = (a + 2).toShort()
            idx.addAll(listOf(a, b, d, b, c, d))
        }
        return MeshData(verts.toFloatArray(), idx.toShortArray())
    }

    /**
     * Curved extruded arc collar (like a real brass/chrome pocket casting embedded around a pocket cutout).
     * Centered on the pocket well at Z=0 spanning [-height/2 .. +height/2].
     */
    fun pocketCasting(
        innerR: Float,
        outerR: Float,
        height: Float,
        startRad: Float,
        sweepRad: Float,
        segs: Int = 18,
    ): MeshData {
        val hz = height * 0.5f
        val verts = ArrayList<Float>((segs + 1) * 8 * FLOATS_PER_VERTEX)
        val idx = ArrayList<Short>(segs * 24)
        fun pushV(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float): Short {
            val id = (verts.size / FLOATS_PER_VERTEX).toShort()
            verts.addAll(listOf(x, y, z, nx, ny, nz, u, v))
            return id
        }
        for (i in 0 until segs) {
            val u0 = i.toFloat() / segs
            val u1 = (i + 1).toFloat() / segs
            val a0 = startRad + sweepRad * u0
            val a1 = startRad + sweepRad * u1
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            // Top cap
            val t0 = pushV(c0 * innerR, s0 * innerR, hz, 0f, 0f, 1f, u0, 0f)
            val t1 = pushV(c0 * outerR, s0 * outerR, hz, 0f, 0f, 1f, u0, 1f)
            val t2 = pushV(c1 * outerR, s1 * outerR, hz, 0f, 0f, 1f, u1, 1f)
            val t3 = pushV(c1 * innerR, s1 * innerR, hz, 0f, 0f, 1f, u1, 0f)
            idx.addAll(listOf(t0, t1, t2, t0, t2, t3))
            // Outer rim wall
            val o0 = pushV(c0 * outerR, s0 * outerR, hz, c0, s0, 0f, u0, 0f)
            val o1 = pushV(c0 * outerR, s0 * outerR, -hz, c0, s0, 0f, u0, 1f)
            val o2 = pushV(c1 * outerR, s1 * outerR, -hz, c1, s1, 0f, u1, 1f)
            val o3 = pushV(c1 * outerR, s1 * outerR, hz, c1, s1, 0f, u1, 0f)
            idx.addAll(listOf(o0, o1, o2, o0, o2, o3))
            // Inner pocket wall (facing inward into the pocket hole)
            val n0 = pushV(c1 * innerR, s1 * innerR, hz, -c1, -s1, 0f, u1, 0f)
            val n1 = pushV(c1 * innerR, s1 * innerR, -hz, -c1, -s1, 0f, u1, 1f)
            val n2 = pushV(c0 * innerR, s0 * innerR, -hz, -c0, -s0, 0f, u0, 1f)
            val n3 = pushV(c0 * innerR, s0 * innerR, hz, -c0, -s0, 0f, u0, 0f)
            idx.addAll(listOf(n0, n1, n2, n0, n2, n3))
        }
        return MeshData(verts.toFloatArray(), idx.toShortArray())
    }

    /** Semicircle disc on Z=0 facing -X (for Snooker "D" baulk area hatching). */
    fun semiDiscNegX(radius: Float, segs: Int = 28): MeshData {
        val verts = ArrayList<Float>((segs + 2) * FLOATS_PER_VERTEX)
        val idx = ArrayList<Short>(segs * 3)
        verts.addAll(listOf(0f, 0f, 0f, 0f, 0f, 1f, 0.5f, 0.5f))
        for (i in 0..segs) {
            val a = (PI * 0.5 + PI * (i.toDouble() / segs)).toFloat()
            val x = cos(a); val y = sin(a)
            verts.addAll(listOf(x * radius, y * radius, 0f, 0f, 0f, 1f, 0.5f + x * 0.5f, 0.5f + y * 0.5f))
        }
        for (i in 1..segs) {
            idx.addAll(listOf(0, i.toShort(), (i + 1).toShort()))
        }
        return MeshData(verts.toFloatArray(), idx.toShortArray())
    }

    /** Thin semicircular arc ribbon on Z=0 facing -X (for Snooker "D" outline). */
    fun semiArcNegX(radius: Float, width: Float, segs: Int = 32): MeshData {
        val rIn = (radius - width * 0.5f).coerceAtLeast(0.001f)
        val rOut = radius + width * 0.5f
        val verts = ArrayList<Float>((segs + 1) * 2 * FLOATS_PER_VERTEX)
        val idx = ArrayList<Short>(segs * 6)
        for (i in 0..segs) {
            val u = i.toFloat() / segs
            val a = (PI * 0.5 + PI * u).toFloat()
            val c = cos(a); val s = sin(a)
            verts.addAll(listOf(c * rIn, s * rIn, 0f, 0f, 0f, 1f, u, 0f))
            verts.addAll(listOf(c * rOut, s * rOut, 0f, 0f, 0f, 1f, u, 1f))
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

    /**
     * Beveled extruded rail/cushion segment centered on (0, 0, 0) spanning along X.
     * - Outer edge sits at y = +depth/2 from [-outerHalfLen .. +outerHalfLen]
     * - Inner edge sits at y = -depth/2 angled inward with [bevelLeft] and [bevelRight]
     *   so rails & rubber cushions taper organically into pocket throats instead of ending flat!
     */
    fun beveledBarX(
        length: Float,
        depth: Float,
        height: Float,
        bevelLeft: Float,
        bevelRight: Float,
    ): MeshData {
        val hx = length * 0.5f
        val hy = depth * 0.5f
        val hz = height * 0.5f
        val bl = bevelLeft.coerceIn(-hx * 0.6f, hx * 0.6f)
        val br = bevelRight.coerceIn(-hx * 0.6f, hx * 0.6f)
        // CCW top-view vertices: inner-left, inner-right, outer-right, outer-left
        val p0 = floatArrayOf(-hx + bl, -hy)
        val p1 = floatArrayOf(hx - br, -hy)
        val p2 = floatArrayOf(hx, hy)
        val p3 = floatArrayOf(-hx, hy)
        val verts = ArrayList<Float>(24 * FLOATS_PER_VERTEX)
        val idx = ArrayList<Short>(36)
        fun face(nx: Float, ny: Float, nz: Float, a: FloatArray, b: FloatArray, c: FloatArray, d: FloatArray, uMax: Float = 1f) {
            val base = (verts.size / FLOATS_PER_VERTEX).toShort()
            verts.addAll(listOf(a[0], a[1], a[2], nx, ny, nz, 0f, 1f))
            verts.addAll(listOf(b[0], b[1], b[2], nx, ny, nz, uMax, 1f))
            verts.addAll(listOf(c[0], c[1], c[2], nx, ny, nz, uMax, 0f))
            verts.addAll(listOf(d[0], d[1], d[2], nx, ny, nz, 0f, 0f))
            idx.addAll(listOf(base, (base + 1).toShort(), (base + 2).toShort(), base, (base + 2).toShort(), (base + 3).toShort()))
        }
        fun sideNormal(ax: Float, ay: Float, bx: Float, by: Float): Pair<Float, Float> {
            val dx = bx - ax; val dy = by - ay
            val len = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1e-5f)
            return (dy / len) to (-dx / len)
        }
        // Top cap (+Z)
        face(0f, 0f, 1f, floatArrayOf(p0[0], p0[1], hz), floatArrayOf(p1[0], p1[1], hz), floatArrayOf(p2[0], p2[1], hz), floatArrayOf(p3[0], p3[1], hz), uMax = 2f)
        // Bottom cap (-Z)
        face(0f, 0f, -1f, floatArrayOf(p3[0], p3[1], -hz), floatArrayOf(p2[0], p2[1], -hz), floatArrayOf(p1[0], p1[1], -hz), floatArrayOf(p0[0], p0[1], -hz))
        val pts = listOf(p0, p1, p2, p3)
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            val (nx, ny) = sideNormal(a[0], a[1], b[0], b[1])
            face(nx, ny, 0f, floatArrayOf(a[0], a[1], -hz), floatArrayOf(b[0], b[1], -hz), floatArrayOf(b[0], b[1], hz), floatArrayOf(a[0], a[1], hz))
        }
        return MeshData(verts.toFloatArray(), idx.toShortArray())
    }

    /** Recessed dark pocket liner wall + bottom well extending downward below Z=0. */
    /** Vertical prism over a convex footprint, centred on z = 0. */
    fun prism(foot: List<Pair<Float, Float>>, height: Float): MeshData {
        val hz = height * 0.5f
        val verts = ArrayList<Float>()
        val idx = ArrayList<Short>()
        fun face(pts: List<FloatArray>, nx: Float, ny: Float, nz: Float) {
            val base = verts.size / FLOATS_PER_VERTEX
            pts.forEach { verts.addAll(listOf(it[0], it[1], it[2], nx, ny, nz, 0f, 0f)) }
            for (i in 1 until pts.size - 1) idx.addAll(listOf(base.toShort(), (base + i).toShort(), (base + i + 1).toShort()))
        }
        // Force counter-clockwise order so mirrored footprints still face outward
        var area = 0f
        foot.indices.forEach { i ->
            val (x0, y0) = foot[i]
            val (x1, y1) = foot[(i + 1) % foot.size]
            area += x0 * y1 - x1 * y0
        }
        val f = if (area < 0f) foot.reversed() else foot
        face(f.map { floatArrayOf(it.first, it.second, hz) }, 0f, 0f, 1f)
        f.indices.forEach { i ->
            val (x0, y0) = f[i]
            val (x1, y1) = f[(i + 1) % f.size]
            val len = kotlin.math.hypot(x1 - x0, y1 - y0).coerceAtLeast(1e-5f)
            face(
                listOf(floatArrayOf(x0, y0, -hz), floatArrayOf(x1, y1, -hz), floatArrayOf(x1, y1, hz), floatArrayOf(x0, y0, hz)),
                (y1 - y0) / len, -(x1 - x0) / len, 0f,
            )
        }
        return MeshData(verts.toFloatArray(), idx.toShortArray())
    }

    fun pocketWell(radius: Float, depth: Float, segs: Int = 24): MeshData {
        val verts = ArrayList<Float>((segs + 1) * 3 * FLOATS_PER_VERTEX)
        val idx = ArrayList<Short>(segs * 9)
        for (i in 0..segs) {
            val u = i.toFloat() / segs
            val a = u * (2f * PI.toFloat())
            val c = cos(a); val s = sin(a)
            // Inner wall top & bottom facing inward toward center
            verts.addAll(listOf(c * radius, s * radius, 0f, -c, -s, 0.1f, u, 0f))
            verts.addAll(listOf(c * radius, s * radius, -depth, -c, -s, 0.1f, u, 1f))
        }
        for (i in 0 until segs) {
            val t0 = (i * 2).toShort()
            val b0 = (t0 + 1).toShort()
            val t1 = (t0 + 2).toShort()
            val b1 = (t0 + 3).toShort()
            idx.addAll(listOf(t0, t1, b1, t0, b1, b0))
        }
        val baseCenter = (verts.size / FLOATS_PER_VERTEX).toShort()
        verts.addAll(listOf(0f, 0f, -depth, 0f, 0f, 1f, 0.5f, 0.5f))
        for (i in 0..segs) {
            val a = (i.toFloat() / segs) * (2f * PI.toFloat())
            verts.addAll(listOf(cos(a) * radius, sin(a) * radius, -depth, 0f, 0f, 1f, 0.5f, 0.5f))
        }
        for (i in 1..segs) {
            idx.addAll(listOf(baseCenter, (baseCenter + i).toShort(), (baseCenter + i + 1).toShort()))
        }
        return MeshData(verts.toFloatArray(), idx.toShortArray())
    }

    /**
     * Flush corner pocket casting centered on the pocket hole at (+hw, +hh) in local +X/+Y quadrant:
     * inner face is a smooth circular pocket throat of radius [innerR]; outer face projects exactly onto
     * the rail rectangle boundaries [x = outerR, y = outerR] joining the long & short rail ends flush
     * at [x = -cutBack, y = outerR] and [x = outerR, y = -cutBack] — ZERO gaps, ZERO overhanging arcs!
     */
    fun flushCornerPocketCap(
        innerR: Float,
        outerR: Float,
        cutBack: Float,
        height: Float,
        segs: Int = 24,
    ): MeshData {
        val hz = height * 0.5f
        val verts = ArrayList<Float>((segs + 1) * 8 * FLOATS_PER_VERTEX)
        val idx = ArrayList<Short>(segs * 24)
        fun pushV(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float): Short {
            val id = (verts.size / FLOATS_PER_VERTEX).toShort()
            verts.addAll(listOf(x, y, z, nx, ny, nz, u, v))
            return id
        }
        // Trace the exact outer perimeter polyline from short rail cut (outerR, -cutBack)
        // through chamfered outer corner (outerR, outerR) to long rail cut (-cutBack, outerR)
        val aStart = kotlin.math.atan2(-cutBack, outerR)
        val aEnd = (PI * 0.5).toFloat() + kotlin.math.atan2(cutBack, outerR)
        fun outerPt(a: Float): Pair<Float, Float> {
            val dx = cos(a); val dy = sin(a)
            val tx = if (dx > 1e-4f) outerR / dx else Float.POSITIVE_INFINITY
            val ty = if (dy > 1e-4f) outerR / dy else Float.POSITIVE_INFINITY
            val t = minOf(tx, ty)
            // Soft outer corner rounding matches real cast brass caps without sticking out
            var x = (dx * t).coerceIn(-cutBack, outerR)
            var y = (dy * t).coerceIn(-cutBack, outerR)
            val r = outerR * 0.45f
            val c = outerR - r
            if (x > c && y > c) {
                val dc = (dx + dy) * c
                val tr = dc + kotlin.math.sqrt((dc * dc - 2f * c * c + r * r).coerceAtLeast(0f))
                x = dx * tr
                y = dy * tr
            }
            return x to y
        }
        for (i in 0 until segs) {
            val u0 = i.toFloat() / segs
            val u1 = (i + 1).toFloat() / segs
            val a0 = aStart + (aEnd - aStart) * u0
            val a1 = aStart + (aEnd - aStart) * u1
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val (ox0, oy0) = outerPt(a0)
            val (ox1, oy1) = outerPt(a1)
            // Top cap (+Z)
            val t0 = pushV(c0 * innerR, s0 * innerR, hz, 0f, 0f, 1f, u0, 0f)
            val t1 = pushV(ox0, oy0, hz, 0f, 0f, 1f, u0, 1f)
            val t2 = pushV(ox1, oy1, hz, 0f, 0f, 1f, u1, 1f)
            val t3 = pushV(c1 * innerR, s1 * innerR, hz, 0f, 0f, 1f, u1, 0f)
            idx.addAll(listOf(t0, t1, t2, t0, t2, t3))
            // Outer vertical wall
            val ex = ox1 - ox0; val ey = oy1 - oy0
            val eLen = kotlin.math.sqrt(ex * ex + ey * ey).coerceAtLeast(1e-5f)
            val onx = ey / eLen; val ony = -ex / eLen
            val o0 = pushV(ox0, oy0, hz, onx, ony, 0f, u0, 0f)
            val o1 = pushV(ox0, oy0, -hz, onx, ony, 0f, u0, 1f)
            val o2 = pushV(ox1, oy1, -hz, onx, ony, 0f, u1, 1f)
            val o3 = pushV(ox1, oy1, hz, onx, ony, 0f, u1, 0f)
            idx.addAll(listOf(o0, o1, o2, o0, o2, o3))
            // Inner throat wall facing hole center
            val n0 = pushV(c1 * innerR, s1 * innerR, hz, -c1, -s1, 0f, u1, 0f)
            val n1 = pushV(c1 * innerR, s1 * innerR, -hz, -c1, -s1, 0f, u1, 1f)
            val n2 = pushV(c0 * innerR, s0 * innerR, -hz, -c0, -s0, 0f, u0, 1f)
            val n3 = pushV(c0 * innerR, s0 * innerR, hz, -c0, -s0, 0f, u0, 0f)
            idx.addAll(listOf(n0, n1, n2, n0, n2, n3))
        }
        return MeshData(verts.toFloatArray(), idx.toShortArray())
    }

    /**
     * Flush side pocket liner sitting completely INSIDE the straight long rail width ([x in -halfGapX..+halfGapX],
     * [y in 0..depthY]): inner circular throat facing the felt (-Y), outer face flat along y = depthY flush with the wood rail!
     */
    fun flushSidePocketCap(
        innerR: Float,
        halfGapX: Float,
        depthY: Float,
        height: Float,
        segs: Int = 20,
    ): MeshData {
        val hz = height * 0.5f
        val verts = ArrayList<Float>((segs + 1) * 8 * FLOATS_PER_VERTEX)
        val idx = ArrayList<Short>(segs * 24)
        fun pushV(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float): Short {
            val id = (verts.size / FLOATS_PER_VERTEX).toShort()
            verts.addAll(listOf(x, y, z, nx, ny, nz, u, v))
            return id
        }
        fun outerPt(a: Float): Pair<Float, Float> {
            val dx = cos(a); val dy = sin(a)
            val tx = when {
                dx > 1e-4f -> halfGapX / dx
                dx < -1e-4f -> -halfGapX / dx
                else -> Float.POSITIVE_INFINITY
            }
            val ty = if (dy > 1e-4f) depthY / dy else Float.POSITIVE_INFINITY
            val t = minOf(tx, ty)
            return (dx * t).coerceIn(-halfGapX, halfGapX) to (dy * t).coerceIn(0f, depthY)
        }
        for (i in 0 until segs) {
            val u0 = i.toFloat() / segs
            val u1 = (i + 1).toFloat() / segs
            val a0 = (PI * u0).toFloat()
            val a1 = (PI * u1).toFloat()
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val (ox0, oy0) = outerPt(a0)
            val (ox1, oy1) = outerPt(a1)
            val t0 = pushV(c0 * innerR, s0 * innerR, hz, 0f, 0f, 1f, u0, 0f)
            val t1 = pushV(ox0, oy0, hz, 0f, 0f, 1f, u0, 1f)
            val t2 = pushV(ox1, oy1, hz, 0f, 0f, 1f, u1, 1f)
            val t3 = pushV(c1 * innerR, s1 * innerR, hz, 0f, 0f, 1f, u1, 0f)
            idx.addAll(listOf(t0, t1, t2, t0, t2, t3))
            val o0 = pushV(ox0, oy0, hz, 0f, 1f, 0f, u0, 0f)
            val o1 = pushV(ox0, oy0, -hz, 0f, 1f, 0f, u0, 1f)
            val o2 = pushV(ox1, oy1, -hz, 0f, 1f, 0f, u1, 1f)
            val o3 = pushV(ox1, oy1, hz, 0f, 1f, 0f, u1, 0f)
            idx.addAll(listOf(o0, o1, o2, o0, o2, o3))
            val n0 = pushV(c1 * innerR, s1 * innerR, hz, -c1, -s1, 0f, u1, 0f)
            val n1 = pushV(c1 * innerR, s1 * innerR, -hz, -c1, -s1, 0f, u1, 1f)
            val n2 = pushV(c0 * innerR, s0 * innerR, -hz, -c0, -s0, 0f, u0, 1f)
            val n3 = pushV(c0 * innerR, s0 * innerR, hz, -c0, -s0, 0f, u0, 0f)
            idx.addAll(listOf(n0, n1, n2, n0, n2, n3))
        }
        return MeshData(verts.toFloatArray(), idx.toShortArray())
    }
}
