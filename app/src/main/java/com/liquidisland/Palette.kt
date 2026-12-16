package com.liquidisland

import android.graphics.Bitmap
import android.graphics.Color

/**
 * Color sources for the island. Every palette is a closed loop (the first
 * colour is repeated at the end) so sweep gradients rotate without seams.
 */
object Palette {
    val IDLE = intArrayOf(0xFF3A3A3C.toInt(), 0xFF2C2C2E.toInt(), 0xFF1C1C1E.toInt())
    /** The island is classic black: every glyph / bar / accent is pure white. */
    val MONO = intArrayOf(0xFFFFFFFF.toInt(), 0xFFE4E4E8.toInt(), 0xFFB9B9C0.toInt(), 0xFFFFFFFF.toInt())
    val AURORA = intArrayOf(
        0xFF00E5A8.toInt(), 0xFF00B0FF.toInt(), 0xFF7C4DFF.toInt(), 0xFFFF4FD8.toInt(), 0xFF00E5A8.toInt()
    )
    val NEON = intArrayOf(
        0xFFFF2E88.toInt(), 0xFF00E5FF.toInt(), 0xFFB6FF00.toInt(), 0xFFFF9100.toInt(), 0xFFFF2E88.toInt()
    )
    val SUNSET = intArrayOf(
        0xFFFF5E3A.toInt(), 0xFFFF2E63.toInt(), 0xFFFFA53A.toInt(), 0xFFB14AED.toInt(), 0xFFFF5E3A.toInt()
    )
    val STOPWATCH = intArrayOf(
        0xFF00C6FF.toInt(), 0xFF7C4DFF.toInt(), 0xFF00E5A8.toInt(), 0xFF00C6FF.toInt()
    )
    val TIMER_DOWN = intArrayOf(
        0xFFFF8A00.toInt(), 0xFFFF3D71.toInt(), 0xFFFFC300.toInt(), 0xFFFF8A00.toInt()
    )
    val NOTE = intArrayOf(
        0xFF5AC8FA.toInt(), 0xFFAF52DE.toInt(), 0xFF34C759.toInt(), 0xFF5AC8FA.toInt()
    )
    val DEFAULT = AURORA

    fun custom(c1: Int, c2: Int, c3: Int) = intArrayOf(opaque(c1), opaque(c2), opaque(c3), opaque(c1))

    fun withAlpha(color: Int, f: Float): Int {
        val a = (Color.alpha(color) * f.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
        return (color and 0x00FFFFFF) or (a shl 24)
    }

    fun opaque(color: Int): Int = color or (0xFF shl 24)

    /** Picks a colour from a looped palette, skipping the wrap-around duplicate. */
    fun pick(pal: IntArray, i: Int): Int {
        if (pal.isEmpty()) return Color.WHITE
        if (pal.size <= 1) return pal[0]
        return pal[((i % (pal.size - 1)) + (pal.size - 1)) % (pal.size - 1)]
    }

    /** Extracts up to five vibrant colours (plus wrap) from album art. */
    fun fromBitmap(bmp: Bitmap?): IntArray {
        if (bmp == null) return DEFAULT
        val n = 20
        val small = try {
            Bitmap.createScaledBitmap(bmp, n, n, true)
        } catch (e: Exception) {
            return DEFAULT
        }
        val px = IntArray(n * n)
        try {
            small.getPixels(px, 0, n, 0, 0, n, n)
        } catch (e: Exception) {
            if (small !== bmp) small.recycle()
            return DEFAULT
        }
        if (small !== bmp) small.recycle()

        val w = FloatArray(12)
        val r = FloatArray(12)
        val g = FloatArray(12)
        val b = FloatArray(12)
        val hsv = FloatArray(3)
        for (p in px) {
            if (Color.alpha(p) < 128) continue
            Color.colorToHSV(p, hsv)
            val sat = hsv[1]
            val v = hsv[2]
            if (v < 0.18f || sat < 0.16f) continue
            val bucket = (hsv[0] / 30f).toInt().coerceIn(0, 11)
            val wt = sat * v
            w[bucket] += wt
            r[bucket] += Color.red(p) * wt
            g[bucket] += Color.green(p) * wt
            b[bucket] += Color.blue(p) * wt
        }
        val order = (0 until 12).sortedByDescending { w[it] }
        val out = ArrayList<Int>()
        val tmp = FloatArray(3)
        for (bucket in order) {
            if (w[bucket] <= 0.0001f || out.size >= 5) break
            val rr = (r[bucket] / w[bucket]).toInt().coerceIn(0, 255)
            val gg = (g[bucket] / w[bucket]).toInt().coerceIn(0, 255)
            val bb = (b[bucket] / w[bucket]).toInt().coerceIn(0, 255)
            Color.colorToHSV(Color.rgb(rr, gg, bb), tmp)
            tmp[1] = (tmp[1] * 1.2f).coerceAtMost(1f)
            tmp[2] = tmp[2].coerceAtLeast(0.92f)
            val c = Color.HSVToColor(tmp)
            if (out.none { hueDist(it, c) < 22f }) out.add(c)
        }
        if (out.isEmpty()) return DEFAULT
        // Grow into a multi-colour palette even when the cover is nearly monochrome.
        var i = 1
        while (out.size < 4) {
            Color.colorToHSV(out[(i - 1).coerceAtMost(out.size - 1)], tmp)
            val shift = if (i % 2 == 1) 38f else -24f
            tmp[0] = ((tmp[0] + shift) % 360f + 360f) % 360f
            out.add(Color.HSVToColor(tmp))
            i++
        }
        out.add(out[0])
        return out.toIntArray()
    }

    private fun hueDist(a: Int, b: Int): Float {
        val h1 = FloatArray(3)
        val h2 = FloatArray(3)
        Color.colorToHSV(a, h1)
        Color.colorToHSV(b, h2)
        val d = Math.abs(h1[0] - h2[0])
        return if (d > 180f) 360f - d else d
    }
}
