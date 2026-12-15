package com.liquidisland

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The island itself. Everything is drawn on one canvas and animated with springs:
 * IDLE pill -> COMPACT (art + equalizer wings) -> EXPANDED (full player).
 */
class IslandView(context: Context, private val prefs: Prefs) : View(context) {

    interface Listener {
        fun onPlayPause()
        fun onNext()
        fun onPrev()
        fun onSeek(fraction: Float)
        fun onOpenApp()
    }

    enum class State { IDLE, COMPACT, EXPANDED }

    var listener: Listener? = null
    var positionProvider: () -> Long = { 0L }

    var state = State.IDLE
        private set
    var track: Track? = null
        private set

    /** Pixels per dp including the user's scale setting. */
    var unit = 1f
        private set

    /** Transparent margin around the island so bounces are not clipped. */
    var pad = 0f
        private set

    private var baseW = 0f
    private var baseH = 0f
    private var compW = 0f
    private var expW = 0f
    private var expH = 0f
    private var corner = 0f

    private var curW = 0f
    private var curH = 0f
    private var e = 0f
    private var press = 1f
    private var btnScale = 1f
    private var pressedBtn = -1
    private var seekFrac = -1f

    private var tint = Color.WHITE
    private var lastArt: Bitmap? = null
    private var artShader: BitmapShader? = null

    // ---- springs -------------------------------------------------------------------------

    private fun prop(name: String, get: () -> Float, set: (Float) -> Unit): FloatPropertyCompat<IslandView> =
        object : FloatPropertyCompat<IslandView>(name) {
            override fun getValue(o: IslandView): Float = get()
            override fun setValue(o: IslandView, value: Float) {
                set(value)
            }
        }

    private val pW = prop("w", { curW }, { curW = it; requestLayout(); invalidate() })
    private val pH = prop("h", { curH }, { curH = it; requestLayout(); invalidate() })
    private val pE = prop("e", { e }, { e = it; invalidate() })
    private val pPress = prop("press", { press }, { press = it; invalidate() })
    private val pBtn = prop("btn", { btnScale }, { btnScale = it; invalidate() })

    private val aW = SpringAnimation(this, pW)
    private val aH = SpringAnimation(this, pH)
    private val aE = SpringAnimation(this, pE)
    private val aP = SpringAnimation(this, pPress)
    private val aB = SpringAnimation(this, pBtn)

    private fun setSpring(a: SpringAnimation, stiffness: Float, damping: Float, minChange: Float) {
        a.setSpring(SpringForce().setStiffness(stiffness).setDampingRatio(damping))
        a.setMinimumVisibleChange(minChange)
    }

    private fun tune(a: SpringAnimation, stiffness: Float, damping: Float) {
        a.spring.setStiffness(stiffness).setDampingRatio(damping)
    }

    // ---- paints --------------------------------------------------------------------------

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val artPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val titleP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val subP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFA1A1A8.toInt()
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val timeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF8E8E93.toInt()
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val barBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40FFFFFF }
    private val barFg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFFFF.toInt() }
    private val eqPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL_AND_STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val noteP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x99FFFFFF.toInt()
        textAlign = Paint.Align.CENTER
    }

    private val rect = RectF()
    private val clipPath = Path()
    private val iconPath = Path()
    private val mtx = Matrix()

    // ---- touch state ---------------------------------------------------------------------

    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var longFired = false
    private var dragSeek = false
    private var downBtn = -1

    private val longPress = Runnable {
        if (!moved && !dragSeek && downBtn < 0 && track != null) {
            longFired = true
            listener?.onOpenApp()
        }
    }
    private val autoCollapse = Runnable { collapse() }
    private val clearSeek = Runnable { seekFrac = -1f }

    private var ticking = false
    private val tick = object : Runnable {
        override fun run() {
            invalidate()
            if (isAttachedToWindow && (track?.playing == true || state == State.EXPANDED || e > 0.01f)) {
                postOnAnimation(this)
            } else {
                ticking = false
            }
        }
    }

    // ---- configuration -------------------------------------------------------------------

    fun reload() {
        unit = resources.displayMetrics.density * prefs.i("scale") / 100f
        baseW = prefs.i("w") * unit
        baseH = prefs.i("h") * unit
        compW = baseW + baseH * 2.1f
        expW = max(prefs.i("ew") * unit, compW)
        expH = max(prefs.i("eh") * unit, baseH)
        corner = prefs.i("corner") * unit
        pad = 8 * unit

        val stiff: Float
        val damp: Float
        when (prefs.i("spring")) {
            0 -> { stiff = 220f; damp = 0.82f }
            2 -> { stiff = 700f; damp = 0.62f }
            else -> { stiff = 400f; damp = 0.72f }
        }
        setSpring(aW, stiff, damp, DynamicAnimation.MIN_VISIBLE_CHANGE_PIXELS)
        setSpring(aH, stiff * 1.15f, damp, DynamicAnimation.MIN_VISIBLE_CHANGE_PIXELS)
        setSpring(aE, 300f, 1f, DynamicAnimation.MIN_VISIBLE_CHANGE_ALPHA)
        setSpring(aP, 900f, 0.9f, DynamicAnimation.MIN_VISIBLE_CHANGE_ALPHA)
        setSpring(aB, 900f, 0.9f, DynamicAnimation.MIN_VISIBLE_CHANGE_ALPHA)

        titleP.textSize = 17 * unit
        subP.textSize = 15 * unit
        timeP.textSize = 11 * unit
        noteP.textSize = 28 * unit
        iconP.strokeWidth = 3 * unit

        updateArt()
        applyState(false)
    }

    fun setTrack(t: Track?) {
        track = t
        if (t?.art !== lastArt) {
            lastArt = t?.art
            updateArt()
        }
        if (t == null) {
            state = State.IDLE
            removeCallbacks(autoCollapse)
        } else if (state == State.IDLE) {
            state = State.COMPACT
        }
        applyState(true)
        startTicker()
    }

    fun expand() {
        if (track == null) return
        state = State.EXPANDED
        applyState(true)
        startTicker()
    }

    fun collapse() {
        state = if (track == null) State.IDLE else State.COMPACT
        applyState(true)
    }

    fun peek(seconds: Int) {
        expand()
        removeCallbacks(autoCollapse)
        postDelayed(autoCollapse, seconds * 1000L)
    }

    private fun applyState(animate: Boolean) {
        val tw: Float
        val th: Float
        val te: Float
        when (state) {
            State.IDLE -> { tw = baseW; th = baseH; te = 0f }
            State.COMPACT -> { tw = compW; th = baseH; te = 0f }
            State.EXPANDED -> { tw = expW; th = expH; te = 1f }
        }
        if (animate) {
            aW.animateToFinalPosition(tw)
            aH.animateToFinalPosition(th)
            aE.animateToFinalPosition(te)
        } else {
            aW.cancel(); aH.cancel(); aE.cancel()
            curW = tw
            curH = th
            e = te
            requestLayout()
            invalidate()
        }
    }

    private fun updateArt() {
        val a = lastArt
        if (a == null) {
            artShader = null
            tint = Color.WHITE
        } else {
            artShader = BitmapShader(a, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            tint = if (prefs.b("tint")) computeTint(a) else Color.WHITE
        }
    }

    private fun computeTint(a: Bitmap): Int {
        val px = try {
            Bitmap.createScaledBitmap(a, 1, 1, true).getPixel(0, 0)
        } catch (ex: Exception) {
            return Color.WHITE
        }
        val hsv = FloatArray(3)
        Color.colorToHSV(px, hsv)
        if (hsv[1] < 0.15f) return Color.WHITE
        hsv[1] = min(1f, hsv[1] * 1.2f)
        hsv[2] = max(hsv[2], 0.9f)
        return Color.HSVToColor(hsv)
    }

    private fun startTicker() {
        if (!ticking && isAttachedToWindow) {
            ticking = true
            postOnAnimation(tick)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startTicker()
    }

    override fun onDetachedFromWindow() {
        ticking = false
        removeCallbacks(tick)
        removeCallbacks(autoCollapse)
        removeCallbacks(longPress)
        aW.cancel(); aH.cancel(); aE.cancel(); aP.cancel(); aB.cancel()
        super.onDetachedFromWindow()
    }

    // ---- layout of the expanded player (in expanded-space pixels) ------------------------

    private val mg get() = 20 * unit
    private val artE get() = 62 * unit
    private val barY get() = mg + artE + 20 * unit
    private val ctrlY get() = barY + 46 * unit
    private fun ctrlX(i: Int) = expW / 2f + (i - 1) * 84 * unit

    private fun hitButton(ex: Float, ly: Float): Int {
        for (i in 0..2) {
            if (abs(ex - ctrlX(i)) <= 40 * unit && abs(ly - ctrlY) <= 34 * unit) return i
        }
        return -1
    }

    // ---- measuring & drawing -------------------------------------------------------------

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            (curW + 2 * pad).toInt().coerceAtLeast(1),
            (curH + 2 * pad).toInt().coerceAtLeast(1)
        )
    }

    override fun onDraw(c: Canvas) {
        c.save()
        c.translate(pad, pad)
        c.scale(press, press, curW / 2f, 0f)

        val r = min(corner, curH / 2f)
        rect.set(0f, 0f, curW, curH)
        c.drawRoundRect(rect, r, r, bgPaint)
        clipPath.reset()
        clipPath.addRoundRect(rect, r, r, Path.Direction.CW)

        c.save()
        c.clipPath(clipPath)

        val t = track
        if (t != null) {
            val ac = (1f - e * 2.5f).coerceIn(0f, 1f)
            if (ac > 0.01f) {
                val l = c.saveLayerAlpha(0f, 0f, curW, curH, (ac * 255).toInt())
                c.translate((curW - compW) / 2f, 0f)
                drawCompact(c, t)
                c.restoreToCount(l)
            }
            val ae = ((e - 0.4f) / 0.6f).coerceIn(0f, 1f)
            if (ae > 0.01f) {
                val l = c.saveLayerAlpha(0f, 0f, curW, curH, (ae * 255).toInt())
                val s = 0.9f + 0.1f * ae
                c.translate((curW - expW) / 2f, 0f)
                c.scale(s, s, expW / 2f, 0f)
                drawExpanded(c, t)
                c.restoreToCount(l)
            }
        }
        c.restore()
        c.restore()
    }

    private fun drawCompact(c: Canvas, t: Track) {
        val wing = (compW - baseW) / 2f
        val artS = baseH * 0.62f
        drawArt(c, (wing - artS) / 2f, (baseH - artS) / 2f, artS, artS * 0.28f)
        if (prefs.b("eq")) {
            val w = baseH * 0.4f
            drawBars(c, compW - wing + (wing - w) / 2f, baseH / 2f, w, baseH * 0.4f, t.playing)
        }
    }

    private fun drawExpanded(c: Canvas, t: Track) {
        val m = mg
        drawArt(c, m, m, artE, 13 * unit)

        val tx = m + artE + 14 * unit
        val eqW = 24 * unit
        val showEq = prefs.b("eq")
        val maxW = expW - tx - m - (if (showEq) eqW + 8 * unit else 0f)
        val title = TextUtils.ellipsize(t.title.ifEmpty { "Unknown" }, titleP, maxW, TextUtils.TruncateAt.END).toString()
        c.drawText(title, tx, m + 26 * unit, titleP)
        val artist = TextUtils.ellipsize(t.artist, subP, maxW, TextUtils.TruncateAt.END).toString()
        c.drawText(artist, tx, m + 48 * unit, subP)
        if (showEq) drawBars(c, expW - m - eqW, m + 22 * unit, eqW, 22 * unit, t.playing)

        // progress
        val dur = t.durationMs
        val pos = positionProvider()
        val frac = when {
            seekFrac >= 0f -> seekFrac
            dur > 0 -> (pos.toFloat() / dur).coerceIn(0f, 1f)
            else -> 0f
        }
        val bh = 5 * unit
        val by = barY
        rect.set(m, by - bh / 2, expW - m, by + bh / 2)
        c.drawRoundRect(rect, bh / 2, bh / 2, barBg)
        rect.right = m + (expW - 2 * m) * frac
        if (rect.right > rect.left) c.drawRoundRect(rect, bh / 2, bh / 2, barFg)
        if (dur > 0) {
            timeP.textAlign = Paint.Align.LEFT
            c.drawText(fmt((frac * dur).toLong()), m, by + 20 * unit, timeP)
            timeP.textAlign = Paint.Align.RIGHT
            c.drawText("-" + fmt(dur - (frac * dur).toLong()), expW - m, by + 20 * unit, timeP)
        }

        // controls
        drawForward(c, ctrlX(0), ctrlY, 26 * unit, -1, scaleFor(0))
        if (t.playing) drawPause(c, ctrlX(1), ctrlY, 34 * unit, scaleFor(1))
        else drawPlay(c, ctrlX(1), ctrlY, 34 * unit, scaleFor(1))
        drawForward(c, ctrlX(2), ctrlY, 26 * unit, 1, scaleFor(2))
    }

    private fun scaleFor(i: Int) = if (pressedBtn == i) btnScale else 1f

    private fun drawArt(c: Canvas, x: Float, y: Float, size: Float, radius: Float) {
        val sh = artShader
        val a = lastArt
        if (sh != null && a != null) {
            val s = max(size / a.width, size / a.height)
            mtx.reset()
            mtx.setScale(s, s)
            mtx.postTranslate(x + (size - a.width * s) / 2f, y + (size - a.height * s) / 2f)
            sh.setLocalMatrix(mtx)
            artPaint.shader = sh
        } else {
            artPaint.shader = null
            artPaint.color = 0xFF2C2C31.toInt()
        }
        c.drawRoundRect(x, y, x + size, y + size, radius, radius, artPaint)
        if (sh == null || a == null) {
            noteP.textSize = size * 0.5f
            c.drawText("♪", x + size / 2f, y + size * 0.68f, noteP)
        }
    }

    private fun drawBars(c: Canvas, x: Float, cy: Float, w: Float, h: Float, playing: Boolean) {
        val n = 4
        val bw = w / (n * 2 - 1)
        val t = System.nanoTime() / 1_000_000_000.0
        eqPaint.color = tint
        for (i in 0 until n) {
            val f = if (playing) (0.3 + 0.7 * abs(sin(t * (2.1 + i * 0.9) + i * 1.7))).toFloat() else 0.22f
            val bh = h * f
            val left = x + i * 2 * bw
            c.drawRoundRect(left, cy - bh / 2, left + bw, cy + bh / 2, bw / 2, bw / 2, eqPaint)
        }
    }

    private fun drawPlay(c: Canvas, cx: Float, cy: Float, s: Float, sc: Float) {
        c.save()
        c.scale(sc, sc, cx, cy)
        iconPath.reset()
        iconPath.moveTo(cx - s * 0.32f, cy - s * 0.5f)
        iconPath.lineTo(cx - s * 0.32f, cy + s * 0.5f)
        iconPath.lineTo(cx + s * 0.55f, cy)
        iconPath.close()
        c.drawPath(iconPath, iconP)
        c.restore()
    }

    private fun drawPause(c: Canvas, cx: Float, cy: Float, s: Float, sc: Float) {
        c.save()
        c.scale(sc, sc, cx, cy)
        val w = s * 0.26f
        val gap = s * 0.24f
        c.drawRect(cx - gap / 2 - w, cy - s / 2, cx - gap / 2, cy + s / 2, iconP)
        c.drawRect(cx + gap / 2, cy - s / 2, cx + gap / 2 + w, cy + s / 2, iconP)
        c.restore()
    }

    /** dir = +1 for next, -1 for previous. */
    private fun drawForward(c: Canvas, cx: Float, cy: Float, s: Float, dir: Int, sc: Float) {
        c.save()
        c.scale(sc, sc, cx, cy)
        val d = dir.toFloat()
        iconPath.reset()
        iconPath.moveTo(cx - d * s * 0.55f, cy - s * 0.4f)
        iconPath.lineTo(cx - d * s * 0.55f, cy + s * 0.4f)
        iconPath.lineTo(cx - d * s * 0.02f, cy)
        iconPath.close()
        iconPath.moveTo(cx - d * s * 0.02f, cy - s * 0.4f)
        iconPath.lineTo(cx - d * s * 0.02f, cy + s * 0.4f)
        iconPath.lineTo(cx + d * s * 0.55f, cy)
        iconPath.close()
        c.drawPath(iconPath, iconP)
        c.restore()
    }

    private fun fmt(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }

    // ---- touch ---------------------------------------------------------------------------

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val lx = ev.x - pad
        val ly = ev.y - pad
        val ex = lx - (curW - expW) / 2f
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                removeCallbacks(autoCollapse)
                removeCallbacks(clearSeek)
                downX = ev.x
                downY = ev.y
                moved = false
                longFired = false
                dragSeek = false
                downBtn = -1
                if (state == State.EXPANDED) {
                    downBtn = hitButton(ex, ly)
                    if (downBtn < 0 && abs(ly - barY) <= 18 * unit && ex >= mg && ex <= expW - mg) {
                        dragSeek = true
                        seekFrac = ((ex - mg) / (expW - 2 * mg)).coerceIn(0f, 1f)
                    }
                }
                if (downBtn >= 0) {
                    pressedBtn = downBtn
                    tune(aB, 900f, 0.9f)
                    aB.animateToFinalPosition(0.8f)
                } else if (!dragSeek && prefs.b("tapAnim")) {
                    tune(aP, 900f, 0.9f)
                    aP.animateToFinalPosition(0.95f)
                }
                postDelayed(longPress, 450)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragSeek) {
                    seekFrac = ((ex - mg) / (expW - 2 * mg)).coerceIn(0f, 1f)
                    invalidate()
                } else if (!moved && (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop)) {
                    moved = true
                    removeCallbacks(longPress)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                tune(aP, 420f, 0.38f)
                aP.animateToFinalPosition(1f)
                tune(aB, 520f, 0.45f)
                aB.animateToFinalPosition(1f)
                if (ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                    seekFrac = -1f
                    return true
                }
                val dy = ev.y - downY
                if (dragSeek) {
                    listener?.onSeek(seekFrac)
                    postDelayed(clearSeek, 600)
                } else if (longFired) {
                    // handled by long press
                } else if (downBtn >= 0) {
                    if (hitButton(ex, ly) == downBtn) {
                        when (downBtn) {
                            0 -> listener?.onPrev()
                            1 -> listener?.onPlayPause()
                            2 -> listener?.onNext()
                        }
                    }
                } else if (!moved) {
                    onTap()
                } else if (dy < -slop * 2 && state == State.EXPANDED) {
                    collapse()
                } else if (dy > slop * 2 && state == State.COMPACT) {
                    expand()
                }
                return true
            }
        }
        return true
    }

    private fun onTap() {
        when (state) {
            State.COMPACT -> expand()
            State.EXPANDED -> collapse()
            State.IDLE -> {
                // little wobble so tapping an empty island still feels alive
                aW.animateToFinalPosition(baseW * 1.15f)
                postDelayed({ applyState(true) }, 140)
            }
        }
    }
}
