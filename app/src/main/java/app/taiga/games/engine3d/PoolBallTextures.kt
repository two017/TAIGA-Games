package app.taiga.games.engine3d

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.sin

/**
 * Generates crisp procedural textures on the fly (zero external PNG assets needed):
 * - Equirectangular 256×128 textures for all 16 billiard balls (cue, solids 1–7, 8-ball, stripes 9–15)
 * - Tournament worsted baize felt texture with subtle weave
 * - Warm walnut wood grain texture for rails
 * - Soft radial contact shadow texture
 */
object PoolBallTextures {
    private val BALL_COLORS = mapOf(
        1 to Color.rgb(245, 200, 32),   // yellow
        2 to Color.rgb(22, 85, 195),    // blue
        3 to Color.rgb(215, 38, 32),    // red
        4 to Color.rgb(92, 42, 148),    // purple
        5 to Color.rgb(245, 108, 22),   // orange
        6 to Color.rgb(24, 134, 72),    // green
        7 to Color.rgb(132, 26, 36),    // maroon
        8 to Color.rgb(20, 20, 22),     // black
        9 to Color.rgb(245, 200, 32),
        10 to Color.rgb(22, 85, 195),
        11 to Color.rgb(215, 38, 32),
        12 to Color.rgb(92, 42, 148),
        13 to Color.rgb(245, 108, 22),
        14 to Color.rgb(24, 134, 72),
        15 to Color.rgb(132, 26, 36),
    )

    fun ballTexture(id: Int): Bitmap {
        val w = 256; val h = 128
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val ivory = Color.rgb(248, 245, 236)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        if (id == 0) {
            c.drawColor(ivory)
            // Classic pro-cup red measles spots so spin is immediately visible in 3D
            p.color = Color.rgb(215, 42, 34)
            val spots = listOf(
                Pair(64f, 64f), Pair(128f, 64f), Pair(192f, 64f), Pair(256f, 64f),
                Pair(128f, 22f), Pair(128f, 106f),
            )
            spots.forEach { (x, y) -> c.drawCircle(x, y, 7.5f, p) }
            return bmp
        }

        val col = BALL_COLORS[id] ?: Color.GRAY
        val isStripe = id in 9..15
        if (isStripe) {
            c.drawColor(ivory)
            p.color = col
            c.drawRect(0f, h * 0.24f, w.toFloat(), h * 0.76f, p)
        } else {
            c.drawColor(col)
        }

        // Two opposite white number discs at equator
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(16, 16, 18)
            textAlign = Paint.Align.CENTER
            textSize = 24f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val numText = id.toString()
        listOf(w * 0.25f, w * 0.75f).forEach { cx ->
            p.color = ivory
            c.drawCircle(cx, h * 0.5f, 19f, p)
            val fm = tp.fontMetrics
            val by = h * 0.5f - (fm.ascent + fm.descent) * 0.5f
            c.drawText(numText, cx, by, tp)
        }
        return bmp
    }

    fun feltTexture(): Bitmap {
        val w = 256; val h = 256
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val px = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val weave = (((x * 17 + y * 31) xor (x * 7)) and 15) - 7
                val n = (weave * 0.45f).toInt()
                val r = (16 + n).coerceIn(0, 255)
                val g = (104 + n).coerceIn(0, 255)
                val b = (68 + n).coerceIn(0, 255)
                px[y * w + x] = Color.rgb(r, g, b)
            }
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h)
        return bmp
    }

    fun walnutTexture(): Bitmap {
        val w = 256; val h = 128
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            Color.rgb(74, 42, 24),
            Color.rgb(52, 28, 16),
            Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        p.color = Color.argb(38, 118, 72, 42)
        p.strokeWidth = 2f
        for (i in 0..14) {
            val y0 = i * 9f
            var prevX = 0f; var prevY = y0
            for (x in 8..w step 8) {
                val yy = y0 + sin((x * 0.04 + i * 1.1)).toFloat() * 2.5f
                c.drawLine(prevX, prevY, x.toFloat(), yy, p)
                prevX = x.toFloat(); prevY = yy
            }
        }
        return bmp
    }

    fun shadowTexture(): Bitmap {
        val s = 64
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val px = IntArray(s * s)
        val half = (s - 1) * 0.5f
        for (y in 0 until s) {
            for (x in 0 until s) {
                val dx = (x - half) / half
                val dy = (y - half) / half
                val d2 = dx * dx + dy * dy
                val a = if (d2 >= 1f) 0 else ((1f - d2) * (1f - d2) * 145f).toInt().coerceIn(0, 255)
                px[y * s + x] = Color.argb(a, 0, 0, 0)
            }
        }
        bmp.setPixels(px, 0, s, 0, 0, s, s)
        return bmp
    }
}
