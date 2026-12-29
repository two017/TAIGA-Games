package app.taiga.games.engine3d

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import app.taiga.games.CarromEngine
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Generates crisp procedural textures for Carrom 3D (zero external PNG assets):
 * - 1024×1024 polished Indian birch plywood playing surface with regulation markings:
 *   compass rose center mandala, crimson Queen ring, 4 double baselines with red end circles,
 *   4 diagonal corner arrows with curved hooks, soft wood grain & subtle boric powder sheen
 * - 256×256 turned wooden/acrylic disc top textures (ivory, ebony, crimson Queen, amber-pearl striker)
 * - 256×256 rosewood hardwood frame texture
 */
object CarromTextures {
    fun boardTexture(size: Int = 1024): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val s = size.toFloat()
        val half = s * 0.5f
        val scale = s / (CarromEngine.HALF * 2f)
        fun wx(x: Float) = half + x * scale
        // Note: OpenGL quadXY maps v=0 at +Y, v=1 at -Y (top of bitmap = +Y)
        fun wy(y: Float) = half - y * scale

        // 1. Warm polished birch wood base
        c.drawColor(Color.rgb(228, 200, 152))

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Subtle vertical birch wood grain lines
        for (i in 0 until size step 2) {
            val wave = sin(i * 0.032f) * 6f + sin(i * 0.091f) * 3f + sin(i * 0.21f) * 1.5f
            val alpha = (10 + (wave + 10.5f) * 0.9f).toInt().coerceIn(6, 32)
            p.color = Color.argb(alpha, 158, 114, 62)
            p.strokeWidth = 2f
            c.drawLine(i.toFloat(), 0f, i.toFloat(), s, p)
        }
        // Subtle boric-powder glow in the center play zone
        p.shader = RadialGradient(
            half, half, half * 0.92f,
            intArrayOf(
                Color.argb(38, 255, 248, 232),
                Color.argb(12, 255, 244, 220),
                Color.argb(34, 84, 52, 24),
            ),
            floatArrayOf(0f, 0.62f, 1f),
            Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, s, s, p)
        p.shader = null

        val ink = Color.rgb(34, 24, 18)
        val crimson = Color.rgb(196, 38, 32)
        val gold = Color.rgb(198, 148, 54)

        // 2. Center Queen dot & outer compass mandala (classic tournament Carrom art)
        val outerR = CarromEngine.COIN_R * 4.75f * scale
        val midR = CarromEngine.COIN_R * 4.25f * scale
        val queenRingR = CarromEngine.COIN_R * 1.18f * scale

        // Decorative 8-point starburst petals
        val starPath = Path()
        for (i in 0 until 8) {
            val a = i * (PI / 4.0)
            val aL = a - 0.17
            val aR = a + 0.17
            val rTip = outerR * if (i % 2 == 0) 1.0f else 0.78f
            val rBase = queenRingR * 1.45f
            starPath.reset()
            starPath.moveTo(half + (cos(aL) * rBase).toFloat(), half - (sin(aL) * rBase).toFloat())
            starPath.lineTo(half + (cos(a) * rTip).toFloat(), half - (sin(a) * rTip).toFloat())
            starPath.lineTo(half + (cos(a) * (rBase * 1.12f)).toFloat(), half - (sin(a) * (rBase * 1.12f)).toFloat())
            starPath.close()
            p.style = Paint.Style.FILL
            p.color = if (i % 2 == 0) crimson else ink
            c.drawPath(starPath, p)

            starPath.reset()
            starPath.moveTo(half + (cos(aR) * rBase).toFloat(), half - (sin(aR) * rBase).toFloat())
            starPath.lineTo(half + (cos(a) * rTip).toFloat(), half - (sin(a) * rTip).toFloat())
            starPath.lineTo(half + (cos(a) * (rBase * 1.12f)).toFloat(), half - (sin(a) * (rBase * 1.12f)).toFloat())
            starPath.close()
            p.color = if (i % 2 == 0) gold else Color.rgb(66, 48, 36)
            c.drawPath(starPath, p)
        }

        // Center rings
        p.style = Paint.Style.STROKE
        p.strokeWidth = 5f
        p.color = ink
        c.drawCircle(half, half, outerR, p)
        p.strokeWidth = 2.5f
        c.drawCircle(half, half, midR, p)
        p.style = Paint.Style.FILL
        p.color = Color.rgb(228, 200, 152)
        c.drawCircle(half, half, queenRingR * 1.38f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 4f
        p.color = ink
        c.drawCircle(half, half, queenRingR * 1.38f, p)
        p.style = Paint.Style.FILL
        p.color = crimson
        c.drawCircle(half, half, queenRingR * 0.94f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = Color.rgb(245, 224, 182)
        c.drawCircle(half, half, queenRingR * 0.94f, p)

        // 3. Four double baselines with crimson end circles
        val bOff = CarromEngine.BASELINE_OFF
        val bSpan = CarromEngine.BASELINE_HALF_SPAN
        val band = CarromEngine.STRIKER_R * 0.88f
        val endR = CarromEngine.STRIKER_R * 0.88f * scale

        fun drawBaseline(horiz: Boolean, sign: Float) {
            p.style = Paint.Style.STROKE
            p.color = ink
            val p1 = if (horiz) -bSpan else bOff * sign - band
            val p2 = if (horiz) bSpan else bOff * sign + band
            if (horiz) {
                val yA = wy(bOff * sign - band)
                val yB = wy(bOff * sign + band)
                p.strokeWidth = 5.5f
                c.drawLine(wx(-bSpan), yA, wx(bSpan), yA, p)
                c.drawLine(wx(-bSpan), yB, wx(bSpan), yB, p)
                p.strokeWidth = 2.2f
                c.drawLine(wx(-bSpan), wy(bOff * sign), wx(bSpan), wy(bOff * sign), p)
                for (sx in listOf(-bSpan, bSpan)) {
                    val cx = wx(sx); val cy = wy(bOff * sign)
                    p.style = Paint.Style.FILL
                    p.color = crimson
                    c.drawCircle(cx, cy, endR, p)
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = 4f
                    p.color = ink
                    c.drawCircle(cx, cy, endR, p)
                    p.style = Paint.Style.FILL
                    p.color = Color.rgb(228, 200, 152)
                    c.drawCircle(cx, cy, endR * 0.34f, p)
                }
            } else {
                val xA = wx(p1)
                val xB = wx(p2)
                p.strokeWidth = 5.5f
                c.drawLine(xA, wy(-bSpan), xA, wy(bSpan), p)
                c.drawLine(xB, wy(-bSpan), xB, wy(bSpan), p)
                p.strokeWidth = 2.2f
                c.drawLine(wx(bOff * sign), wy(-bSpan), wx(bOff * sign), wy(bSpan), p)
                for (sy in listOf(-bSpan, bSpan)) {
                    val cx = wx(bOff * sign); val cy = wy(sy)
                    p.style = Paint.Style.FILL
                    p.color = crimson
                    c.drawCircle(cx, cy, endR, p)
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = 4f
                    p.color = ink
                    c.drawCircle(cx, cy, endR, p)
                    p.style = Paint.Style.FILL
                    p.color = Color.rgb(228, 200, 152)
                    c.drawCircle(cx, cy, endR * 0.34f, p)
                }
            }
        }
        drawBaseline(horiz = true, sign = -1f)
        drawBaseline(horiz = true, sign = 1f)
        drawBaseline(horiz = false, sign = -1f)
        drawBaseline(horiz = false, sign = 1f)

        // 4. Four diagonal corner arrows with classic curved base arcs
        for ((sx, sy) in listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)) {
            val startX = wx(sx * 0.115f)
            val startY = wy(sy * 0.115f)
            val endX = wx(sx * 0.312f)
            val endY = wy(sy * 0.312f)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 3.5f
            p.color = ink
            c.drawLine(startX, startY, endX, endY, p)

            // Decorative curved base arc near inner tail
            val arcR = 38f
            val tailX = wx(sx * 0.145f)
            val tailY = wy(sy * 0.145f)
            val baseAngle = Math.toDegrees(kotlin.math.atan2(-(sy).toDouble(), sx.toDouble())).toFloat()
            c.drawArc(
                tailX - arcR, tailY - arcR, tailX + arcR, tailY + arcR,
                baseAngle - 75f, 150f, false, p,
            )

            // Crimson arrowhead pointing toward the pocket
            val dx = endX - startX
            val dy = endY - startY
            val len = kotlin.math.hypot(dx, dy).coerceAtLeast(1f)
            val ux = dx / len; val uy = dy / len
            val px = -uy; val py = ux
            val arrowPath = Path().apply {
                moveTo(endX, endY)
                lineTo(endX - ux * 26f + px * 11f, endY - uy * 26f + py * 11f)
                lineTo(endX - ux * 18f, endY - uy * 18f)
                lineTo(endX - ux * 26f - px * 11f, endY - uy * 26f - py * 11f)
                close()
            }
            p.style = Paint.Style.FILL
            p.color = crimson
            c.drawPath(arrowPath, p)
        }

        // 5. Recessed corner pocket silhouettes painted smoothly into the board corners
        val pocketPx = CarromEngine.POCKET_R * scale * 1.04f
        for ((px, py) in CarromEngine.POCKETS) {
            val cx = wx(px); val cy = wy(py)
            p.style = Paint.Style.FILL
            p.color = Color.rgb(18, 14, 12)
            c.drawCircle(cx, cy, pocketPx, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 5f
            p.color = Color.rgb(74, 48, 30)
            c.drawCircle(cx, cy, pocketPx, p)
        }

        return bmp
    }

    fun discTopTexture(color: CarromEngine.DiscColor, size: Int = 256): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val half = size * 0.5f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (color) {
            CarromEngine.DiscColor.WHITE -> {
                c.drawColor(Color.rgb(242, 228, 198))
                p.style = Paint.Style.STROKE
                p.color = Color.argb(65, 138, 108, 68)
                for (r in listOf(0.84f, 0.64f, 0.42f, 0.22f)) {
                    p.strokeWidth = if (r == 0.64f) 5f else 3f
                    c.drawCircle(half, half, half * r, p)
                }
            }
            CarromEngine.DiscColor.BLACK -> {
                c.drawColor(Color.rgb(34, 30, 32))
                p.style = Paint.Style.STROKE
                p.color = Color.argb(85, 180, 165, 140)
                for (r in listOf(0.84f, 0.64f, 0.42f, 0.22f)) {
                    p.strokeWidth = if (r == 0.64f) 5f else 3f
                    c.drawCircle(half, half, half * r, p)
                }
            }
            CarromEngine.DiscColor.QUEEN -> {
                c.drawColor(Color.rgb(198, 34, 40))
                p.style = Paint.Style.STROKE
                p.color = Color.rgb(242, 202, 112)
                p.strokeWidth = 6f
                c.drawCircle(half, half, half * 0.78f, p)
                p.strokeWidth = 4f
                c.drawCircle(half, half, half * 0.50f, p)
                p.style = Paint.Style.FILL
                c.drawCircle(half, half, half * 0.20f, p)
            }
            CarromEngine.DiscColor.STRIKER -> {
                p.shader = RadialGradient(
                    half, half, half,
                    intArrayOf(
                        Color.rgb(255, 246, 224),
                        Color.rgb(240, 198, 118),
                        Color.rgb(244, 244, 240),
                    ),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP,
                )
                c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), p)
                p.shader = null
                p.style = Paint.Style.STROKE
                p.color = Color.rgb(214, 78, 36)
                p.strokeWidth = 7f
                c.drawCircle(half, half, half * 0.70f, p)
                p.strokeWidth = 4f
                for (i in 0 until 8) {
                    val a = i * (PI / 4.0)
                    c.drawLine(
                        half + (cos(a) * half * 0.25f).toFloat(),
                        half + (sin(a) * half * 0.25f).toFloat(),
                        half + (cos(a) * half * 0.62f).toFloat(),
                        half + (sin(a) * half * 0.62f).toFloat(),
                        p,
                    )
                }
            }
        }
        return bmp
    }

    fun woodFrameTexture(size: Int = 256): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(74, 42, 24))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (y in 0 until size step 2) {
            val w = sin(y * 0.05f) * 10f + sin(y * 0.14f) * 5f
            val alpha = (24 + (w + 15f) * 1.4f).toInt().coerceIn(8, 65)
            p.color = Color.argb(alpha, 128, 72, 38)
            p.strokeWidth = 2f
            c.drawLine(0f, y.toFloat(), size.toFloat(), y.toFloat(), p)
        }
        return bmp
    }
}
