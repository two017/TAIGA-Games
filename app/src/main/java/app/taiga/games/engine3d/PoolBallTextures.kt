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
 * - Equirectangular 256×128 textures for all 16 billiard balls (pro-cup measles cue, solids 1–7, 8-ball, stripes 9–15)
 * - Tournament worsted baize felt texture with subtle directional nap & weave
 * - Warm walnut wood grain texture for rails & legs
 * - Dark herringbone wood plank floor texture for the pool hall room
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
            p.color = Color.rgb(215, 42, 34)
            val spots = listOf(
                Pair(64f, 64f), Pair(128f, 64f), Pair(192f, 64f), Pair(256f, 64f),
                Pair(128f, 20f), Pair(128f, 108f),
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
                val nap = (sin(x * 0.075 + y * 0.02) * 2.8).toInt()
                val n = (weave * 0.42f).toInt() + nap
                // Classic rich Simonis tournament green worsted cloth (deeper so light-green markings read cleanly)
                val r = (9 + n).coerceIn(0, 255)
                val g = (76 + n).coerceIn(0, 255)
                val b = (54 + n).coerceIn(0, 255)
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
            Color.rgb(74, 38, 20),
            Color.rgb(38, 19, 10),
            Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        p.strokeWidth = 1.8f
        for (i in 0..22) {
            p.color = if (i % 3 == 0) Color.argb(54, 118, 66, 34) else Color.argb(38, 24, 11, 6)
            val y0 = i * 6f
            var prevX = 0f; var prevY = y0
            for (x in 8..w step 8) {
                val yy = y0 + sin((x * 0.036 + i * 1.15)).toFloat() * 2.8f
                c.drawLine(prevX, prevY, x.toFloat(), yy, p)
                prevX = x.toFloat(); prevY = yy
            }
        }
        return bmp
    }

    fun floorPlankTexture(): Bitmap {
        val w = 256; val h = 256
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val plankH = 32f
        val shades = intArrayOf(
            Color.rgb(38, 30, 25),
            Color.rgb(32, 25, 21),
            Color.rgb(44, 34, 28),
            Color.rgb(29, 23, 19),
        )
        var row = 0
        var y = 0f
        while (y < h) {
            p.color = shades[row % shades.size]
            c.drawRect(0f, y, w.toFloat(), y + plankH, p)
            // Subtle grain lines
            p.color = Color.argb(26, 120, 92, 68)
            p.strokeWidth = 1.5f
            for (k in 0..3) {
                val gy = y + 5f + k * 7f
                c.drawLine(0f, gy, w.toFloat(), gy + sin(row + k.toDouble()).toFloat() * 1.5f, p)
            }
            // Plank seam
            p.color = Color.argb(120, 8, 6, 5)
            p.strokeWidth = 2f
            c.drawLine(0f, y, w.toFloat(), y, p)
            val jointX = ((row * 97 + 40) % w).toFloat()
            c.drawLine(jointX, y, jointX, y + plankH, p)
            y += plankH
            row++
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
                val a = if (d2 >= 1f) 0 else ((1f - d2) * (1f - d2) * 155f).toInt().coerceIn(0, 255)
                px[y * s + x] = Color.argb(a, 0, 0, 0)
            }
        }
        bmp.setPixels(px, 0, s, 0, 0, s, s)
        return bmp
    }

    /** Equirectangular glossy texture for Snooker balls (reds 101..115, colors 202..207). */
    fun snookerBallTexture(id: Int): Bitmap {
        val w = 128; val h = 64
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val col = when (id) {
            in 101..115 -> Color.rgb(178, 26, 30)   // crimson red
            202 -> Color.rgb(240, 198, 30)          // yellow
            203 -> Color.rgb(22, 126, 66)           // green
            204 -> Color.rgb(122, 70, 36)           // brown
            205 -> Color.rgb(22, 82, 192)           // blue
            206 -> Color.rgb(236, 124, 160)         // pink
            207 -> Color.rgb(22, 22, 24)            // black
            else -> Color.rgb(178, 26, 30)
        }
        c.drawColor(col)
        return bmp
    }

    /** Subtle light-green diagonal hatching directly over the dark green felt (zero dark backdrop). */
    fun kitchenHatchTexture(): Bitmap {
        val w = 256; val h = 256
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.TRANSPARENT)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(148, 174, 248, 198)
            strokeWidth = 4.2f
        }
        var x = -h
        while (x < w + h) {
            c.drawLine(x.toFloat(), 0f, (x - h).toFloat(), h.toFloat(), p)
            x += 32
        }
        return bmp
    }

    /** Crisp subtle light-green stencil text painted directly onto the felt, cleanly wrapped at · / • bullets. */
    fun tableCallTexture(text: String, isFoul: Boolean): Bitmap {
        val w = 960; val h = 288
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.TRANSPARENT)
        if (text.isBlank()) return bmp

        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            // Always crisp light green directly on the dark green baize (slightly brighter on fouls)
            color = if (isFoul) Color.argb(228, 196, 255, 214) else Color.argb(198, 164, 242, 188)
            textAlign = Paint.Align.CENTER
            textSize = 54f
            letterSpacing = 0.06f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        // Split cleanly at bullet separators so long calls wrap nicely without clipping
        val parts = text.uppercase().split("·", "•").map { it.trim() }.filter { it.isNotEmpty() }
        val lines = mutableListOf<String>()
        var cur = ""
        val maxLineW = w - 64f
        for (part in parts) {
            val cand = if (cur.isEmpty()) part else "$cur · $part"
            if (cur.isNotEmpty() && tp.measureText(cand) > maxLineW) {
                lines.add(cur)
                cur = part
            } else {
                cur = cand
            }
        }
        if (cur.isNotEmpty()) lines.add(cur)

        // Scale down gently if more than 3 lines or a single wide segment
        val widest = lines.maxOfOrNull { tp.measureText(it) } ?: 1f
        if (widest > maxLineW) tp.textSize *= (maxLineW / widest).coerceAtLeast(0.50f)
        if (lines.size > 3) tp.textSize *= (3f / lines.size).coerceAtLeast(0.58f)

        val lineH = tp.textSize * 1.30f
        val fm = tp.fontMetrics
        val totalH = lineH * lines.size
        var y = (h - totalH) * 0.5f + lineH * 0.5f - (fm.ascent + fm.descent) * 0.5f
        lines.forEach { ln ->
            c.drawText(ln, w * 0.5f, y, tp)
            y += lineH
        }
        return bmp
    }
}
