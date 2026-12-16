package com.liquidisland

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.TextPaint
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Floating confetti-like notes and particles that burst on a track change and
 * drift slowly while music is playing.
 */
class ParticleFx {
    private class P(var x: Float, var y: Float, var vx: Float, var vy: Float, var life: Float, var max: Float, var size: Float, var rot: Float, var vr: Float, var shade: Float)

    private val ps = ArrayList<P>(64)

    fun burst(cx: Float, cy: Float, n: Int, power: Float) {
        val r = Random(cx.toLong() * 31 + n)
        for (i in 0 until n) {
            if (ps.size >= 70) break
            val a = r.nextFloat() * 6.2832f
            val s = power * (0.3f + r.nextFloat() * 0.9f)
            ps.add(P(cx, cy, cos(a) * s, sin(a) * s - power * 0.25f,
                0f, 1.1f + r.nextFloat() * 1.4f, r.nextFloat() * 0.9f + 0.3f,
                r.nextFloat() * 6.28f, (r.nextFloat() - 0.5f) * 6f, r.nextFloat()))
        }
    }

    fun step(dt: Float, gravity: Float = 90f): Boolean {
        var alive = false
        val it = ps.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life += dt
            if (p.life >= p.max) {
                it.remove()
                continue
            }
            alive = true
            p.vy += gravity * dt
            p.vx *= 1f - 1.1f * dt
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.rot += p.vr * dt
        }
        return alive
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun draw(c: Canvas, palette: IntArray, unit: Float, clipW: Float, clipH: Float) {
        for (p in ps) {
            val f = 1f - p.life / p.max
            val col = Palette.pick(palette, (p.shade * 5).toInt())
            paint.color = Palette.withAlpha(Palette.opaque(col), f * 0.9f)
            if (p.y > clipH + 20 * unit || p.x < -20 * unit || p.x > clipW + 20 * unit) continue
            val s = p.size * unit * (0.6f + f * 0.8f)
            c.save()
            c.translate(p.x, p.y)
            c.rotate(p.rot * 57.2958f)
            if (p.shade > 0.5f) {
                c.drawCircle(0f, 0f, s, paint)
            } else {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.6f * unit
                c.drawCircle(0f, 0f, s, paint)
                paint.style = Paint.Style.FILL
            }
            c.restore()
        }
    }

    fun clear() = ps.clear()

    fun isEmpty() = ps.isEmpty()
}

/** A flowing sine wave ribbon drawn behind the card header. */
object WaveFx {
    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    fun draw(c: Canvas, x: Float, y: Float, w: Float, h: Float, t: Float, palette: IntArray, unit: Float, alpha: Float = 1f) {
        if (w <= 0f) return
        for (layer in 0 until 2) {
            path.reset()
            val amp = h * (0.32f - layer * 0.1f)
            val freq = 2.4f + layer * 1.3f
            val phase = t * (1.3f + layer * 0.7f) + layer * 2.1f
            val baseY = y + h * (0.55f + layer * 0.12f)
            val steps = 42
            for (i in 0..steps) {
                val fx = i / steps.toFloat()
                val xx = x + fx * w
                val yy = baseY + sin(fx * freq * 6.2832f * 0.5f + phase) * amp * (0.5f + fx * 0.9f)
                if (i == 0) path.moveTo(xx, yy) else path.lineTo(xx, yy)
            }
            paint.color = Palette.withAlpha(Palette.opaque(Palette.pick(palette, layer)), (0.55f - layer * 0.25f) * alpha)
            paint.strokeWidth = (2.4f - layer) * unit
            c.drawPath(path, paint)
        }
    }
}

/**
 * The built-in demo playlist ("Liquid Radio"). Each entry has real bundled
 * album art so the island can be previewed with rich, colourful content and
 * the built-in 60/120 second demo tracks actually play.
 */
object DemoLibrary {
    data class Entry(val id: Int, val title: String, val artist: String, val album: String, val artRes: Int, val coverRes: Int, val durationMs: Long, val note: Int)

    val entries: List<Entry> = listOf(
        Entry(1, "Aurora Drift", "Liquid Island", "Aurora Dreams", R.raw.art_01, R.raw.cover_01, 245000, 0),
        Entry(2, "Neon Pulse", "Liquid Island", "Pulse", R.raw.art_02, R.raw.cover_02, 198000, 4),
        Entry(3, "Mint Breeze", "Liquid Island", "Green Hour", R.raw.art_03, R.raw.cover_03, 232000, 7),
        Entry(4, "Amber Sky", "Liquid Island", "Sunset Tapes", R.raw.art_04, R.raw.cover_04, 210000, 9),
        Entry(5, "Violet Echo", "Liquid Island", "Submersion", R.raw.art_05, R.raw.cover_05, 264000, 12),
        Entry(6, "Rose Chrome", "Liquid Island", "Pink Steel", R.raw.art_06, R.raw.cover_06, 188000, 16),
        Entry(7, "Ice Signal", "Liquid Island", "Deep Blue", R.raw.art_07, R.raw.cover_07, 221000, 19),
        Entry(8, "Silver Tides", "Liquid Island", "Monochrome", R.raw.art_08, R.raw.cover_08, 251000, 24),
        Entry(9, "Ember Glow", "Liquid Island", "Firelight", R.raw.art_09, R.raw.cover_09, 239000, 28),
        Entry(10, "Forest Steps", "Liquid Island", "Canopy", R.raw.art_10, R.raw.cover_10, 205000, 31),
        Entry(11, "Ultraviolet", "Liquid Island", "Night Bloom", R.raw.art_11, R.raw.cover_11, 217000, 34),
        Entry(12, "Cotton Candy", "Liquid Island", "Sweet Pop", R.raw.art_12, R.raw.cover_12, 196000, 36),
        Entry(13, "Blue Hour", "Liquid Island", "Twilight", R.raw.art_13, R.raw.cover_13, 243000, 38),
        Entry(14, "Honey Drip", "Liquid Island", "Gold Rush", R.raw.art_14, R.raw.cover_14, 232000, 40),
        Entry(15, "Emerald", "Liquid Island", "Jade", R.raw.art_15, R.raw.cover_15, 226000, 42),
        Entry(16, "Magenta", "Liquid Island", "Electric Pink", R.raw.art_16, R.raw.cover_16, 209000, 45),
        Entry(17, "Glacier", "Liquid Island", "Polar", R.raw.art_17, R.raw.cover_17, 258000, 48),
        Entry(18, "Coral Reef", "Liquid Island", "Tropic", R.raw.art_18, R.raw.cover_18, 241000, 51),
        Entry(19, "Lime Light", "Liquid Island", "Citrus", R.raw.art_19, R.raw.cover_19, 213000, 54),
        Entry(20, "Fog", "Liquid Island", "Grey Atlas", R.raw.art_20, R.raw.cover_20, 267000, 57),
        Entry(21, "Crimson", "Liquid Island", "Ruby", R.raw.art_21, R.raw.cover_21, 204000, 60),
        Entry(22, "Sea Glass", "Liquid Island", "Lagoon", R.raw.art_22, R.raw.cover_22, 237000, 63),
        Entry(23, "Sunburst", "Liquid Island", "Daybreak", R.raw.art_23, R.raw.cover_23, 222000, 65),
        Entry(24, "Iridescent", "Liquid Island", "Prism", R.raw.art_24, R.raw.cover_24, 249000, 68),
        Entry(25, "Afterglow", "Liquid Island", "Dusk", R.raw.art_25, R.raw.cover_25, 236000, 71),
        Entry(26, "Tidal Wave", "Liquid Island", "Ocean Floor", R.raw.art_26, R.raw.cover_26, 254000, 74),
        Entry(27, "Static Bloom", "Liquid Island", "Electric Garden", R.raw.art_27, R.raw.cover_27, 201000, 77),
        Entry(28, "Velvet Night", "Liquid Island", "Midnight Velvet", R.raw.art_28, R.raw.cover_28, 262000, 80),
        Entry(29, "Solar Flare", "Liquid Island", "Corona", R.raw.art_29, R.raw.cover_29, 228000, 83),
        Entry(30, "Frostbite", "Liquid Island", "Winter Glass", R.raw.art_30, R.raw.cover_30, 244000, 86),
        Entry(31, "Paper Moon", "Liquid Island", "Origami", R.raw.art_31, R.raw.cover_31, 219000, 89),
        Entry(32, "Saturn Rings", "Liquid Island", "Orbital", R.raw.art_32, R.raw.cover_32, 271000, 92)
    )

    /** Picks the entry for a one-based index. */
    fun entry(n: Int): Entry = entries[((n - 1) % entries.size + entries.size) % entries.size]

    fun randomIndex(): Int = Random(System.currentTimeMillis()).nextInt(entries.size) + 1
}

/** Small helpers shared by the island drawing code. */
object IslandGfx {
    private val labelPaints = HashMap<String, TextPaint>()
    private val iconCache = HashMap<String, Bitmap>()

    fun paint(sizePx: Float, color: Int, bold: Boolean, align: Paint.Align = Paint.Align.LEFT): TextPaint {
        val key = "$sizePx|$color|$bold|${align.name}"
        return labelPaints.getOrPut(key) {
            TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = sizePx
                this.color = color
                textAlign = align
                typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
            }
        }
    }

    /** Loads an app icon bitmap (cached) for the wide panel's app grid. */
    fun appIcon(ctx: Context, pkg: String): Bitmap? {
        iconCache[pkg]?.let { return it }
        return try {
            val d: Drawable = ctx.packageManager.getApplicationIcon(pkg)
            val b = Bitmap.createBitmap(max(1, d.intrinsicWidth.coerceAtMost(192)), max(1, d.intrinsicHeight.coerceAtMost(192)), Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            d.setBounds(0, 0, c.width, c.height)
            d.draw(c)
            iconCache[pkg] = b
            b
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Decodes bundled art resources lazily. The cache is a small LRU
     * (8 bitmaps) so channel-hopping through the 32 demo songs can never
     * pile up memory.
     */
    private val artCache = object : LinkedHashMap<Int, Bitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Bitmap>?): Boolean = size > 8
    }
    fun art(ctx: Context, res: Int): Bitmap? {
        artCache[res]?.let { return it }
        return try {
            val opts = BitmapFactory.Options().apply { inScaled = false }
            val b = BitmapFactory.decodeResource(ctx.resources, res, opts)
            if (b != null) artCache[res] = b
            b
        } catch (e: Exception) {
            null
        }
    }

    /** Launches an app by package (best effort). */
    fun launch(ctx: Context, pkg: String): Boolean = try {
        val i: Intent? = ctx.packageManager.getLaunchIntentForPackage(pkg)
        if (i == null) false else {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            true
        }
    } catch (e: Exception) {
        false
    }

    /** Draws a rounded square icon with a small glyph centered. */
    fun drawBadge(c: Canvas, x: Float, y: Float, size: Float, radius: Float, color: Int, glyph: String, paint: TextPaint) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Palette.withAlpha(color, 0.22f)
        c.drawRoundRect(x, y, x + size, y + size, radius, radius, p)
        paint.textAlign = Paint.Align.CENTER
        paint.color = Palette.opaque(color)
        val old = paint.textSize
        paint.textSize = size * 0.52f
        c.drawText(glyph, x + size / 2f, y + size * 0.68f, paint)
        paint.textSize = old
    }

    fun heartPath(path: Path, cx: Float, cy: Float, s: Float) {
        path.reset()
        path.moveTo(cx, cy + s * 0.62f)
        path.cubicTo(cx - s * 1.1f, cy - s * 0.1f, cx - s * 0.55f, cy - s * 0.85f, cx, cy - s * 0.28f)
        path.cubicTo(cx + s * 0.55f, cy - s * 0.85f, cx + s * 1.1f, cy - s * 0.1f, cx, cy + s * 0.62f)
        path.close()
    }

    fun notePath(path: Path, cx: Float, cy: Float, s: Float) {
        path.reset()
        path.addCircle(cx - s * 0.3f, cy + s * 0.45f, s * 0.3f, Path.Direction.CW)
        path.addRect(cx - s * 0.08f, cy - s * 0.7f, cx + s * 0.06f, cy + s * 0.45f, Path.Direction.CW)
        path.addRect(cx - s * 0.08f, cy - s * 0.7f, cx + s * 0.55f, cy - s * 0.5f, Path.Direction.CW)
    }

    fun bellPath(path: Path, cx: Float, cy: Float, s: Float) {
        path.reset()
        path.addArc(cx - s * 0.55f, cy - s * 0.75f, cx + s * 0.55f, cy + s * 0.45f, 180f, 180f)
        path.close()
        path.addRect(cx - s * 0.7f, cy + s * 0.08f, cx + s * 0.7f, cy + s * 0.26f, Path.Direction.CW)
        path.addCircle(cx, cy + s * 0.58f, s * 0.16f, Path.Direction.CW)
    }

    fun isHeart(char: Char): Boolean = char == '♥' || char == '❤' || char == '♡'
}
