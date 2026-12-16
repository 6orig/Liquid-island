package com.liquidisland

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The island itself. Everything is drawn on one canvas and animated with a
 * custom spring engine:
 *
 *   IDLE (pill) <-> COMPACT (art + equalizer) <-> EXPANDED (player) <-> WIDE (full info panel)
 *
 * Besides music it can show a running stopwatch / countdown timer or a
 * notification, each with its own colour palette.
 */
class IslandView(context: Context, private val prefs: Prefs) : View(context) {

    interface Listener {
        fun onPlayPause()
        fun onNext()
        fun onPrev()
        fun onSeek(fraction: Float)
        fun onOpenApp()
        fun onOpenPkg(pkg: String)
        fun onExpandWide()
        fun onUserMoved(xDp: Int, yDp: Int)
    }

    enum class State { IDLE, COMPACT, EXPANDED, WIDE }

    var listener: Listener? = null
    var positionProvider: () -> Long = { 0L }
    var timersProvider: () -> List<TimerCard> = { emptyList() }
    var noticesProvider: () -> List<Notice> = { emptyList() }

    var state = State.IDLE
        private set

    /** Latest music track, if any. */
    var track: Track? = null
        private set

    /** Pixels per dp including the user's scale setting. */
    var unit = 1f
        private set

    /** Transparent margin around the island so bounces are not clipped. */
    var pad = 0f
        private set

    // ---- configuration -------------------------------------------------------------------
    private var baseW = 0f
    private var baseH = 0f
    private var compW = 0f
    private var expW = 0f
    private var expH = 0f
    private var wideW = 0f
    private var wideH = 0f
    private var corner = 0f

    // ---- animated values -----------------------------------------------------------------
    private val sW = Spring(400f, 0.72f)
    private val sH = Spring(400f, 0.72f)
    private val sE = Spring(300f, 1f)       // 0..1 expanded blend
    private val sB = Spring(300f, 1f)       // 0..1 wide blend
    private val sPress = Spring(900f, 0.9f)
    private val sBtn = Spring(900f, 0.9f)
    private var pressedBtn = -1
    private var seekFrac = -1f

    // ---- content -------------------------------------------------------------------------
    private var active: Track? = null
    private var activeTimer: TimerCard? = null
    private var activeNotice: Notice? = null
    private var boardIndex = 0
    private var palette: IntArray = Palette.DEFAULT
    private var paletteFrom: IntArray = Palette.DEFAULT
    private var paletteTo: IntArray = Palette.DEFAULT
    private var paletteBlend = 1f
    private var lastArt: Bitmap? = null
    private var artShader: BitmapShader? = null
    private var lastBoard = ""
    private var boardTimer = 0f

    // ---- memoryless paint objects ---------------------------------------------------------
    private var sweepPaint: Paint? = null
    private var sweepShader: SweepGradient? = null
    private var sweepPalette: IntArray? = null
    private var glowPaint: Paint? = null
    private var glowShader: RadialGradient? = null
    private var glowPalette: IntArray? = null
    private var borderPaint: Paint? = null
    private var borderShader: LinearGradient? = null
    private var borderPalette: IntArray? = null
    private var auroraPaint: Paint? = null
    private var auroraShader: LinearGradient? = null
    private var auroraPalette: IntArray? = null
    private var auroraRect = RectF()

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
    private val timeP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF8E8E93.toInt()
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val monoP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val labelP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF6E6E76.toInt()
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val barBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40FFFFFF }
    private val barFg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFFFF.toInt() }
    private val eqPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL_AND_STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val noteP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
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
    private var dragging = false
    private var dragDx = 0f
    private var dragDy = 0f
    private var longFired = false
    private var dragSeek = false
    private var downBtn = -1

    private val longPress = Runnable {
        if (!moved && !dragSeek && downBtn < 0) {
            longFired = true
            val t = active
            if (t != null) listener?.onOpenApp() else activeTimer?.let { listener?.onOpenPkg(it.pkg) }
        }
    }
    private val autoCollapse = Runnable { collapse() }
    private val clearSeek = Runnable { seekFrac = -1f }

    // ---- animation loop ------------------------------------------------------------------
    private var ticking = false
    private val tick = object : Runnable {
        override fun run() {
            val last = mLastTime
            val now = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 0.016f else ((now - last) / 1000f).coerceIn(0.001f, 0.033f)
            mLastTime = now
            val prevW = sW.value
            val prevH = sH.value
            var any = false
            any = sW.step(dt) or any
            any = sH.step(dt) or any
            any = sE.step(dt) or any
            any = sB.step(dt) or any
            any = sPress.step(dt) or any
            any = sBtn.step(dt) or any
            if (paletteBlend < 1f) {
                paletteBlend = min(1f, paletteBlend + dt * 1.8f)
                any = true
            }
            if (sW.value != prevW || sH.value != prevH) requestLayout()
            // rotate the info board if several cards are available
            val cards = boardKeys()
            if (cards.size > 1) {
                boardTimer += dt
                if (boardTimer >= 5f) {
                    boardTimer = 0f
                    boardIndex = (boardIndex + 1) % cards.size
                    applyPaletteForCard()
                    any = true
                }
            } else {
                boardTimer = 0f
            }
            invalidate()
            val stillMoving = any || sW.target != sW.value || sE.target != sE.value
            val timeRunning = activeTimer != null && state.ordinal >= 2
            val musicRunning = active?.playing == true
            val eqRunning = prefs.b("eq") && state == State.COMPACT && active != null
            if (isAttachedToWindow && (stillMoving || timeRunning || musicRunning || eqRunning || paletteBlend < 1f)) {
                postOnAnimation(this)
            } else {
                ticking = false
            }
        }
    }
    private var mLastTime = 0L

    // ---- configuration -------------------------------------------------------------------

    fun reload() {
        unit = resources.displayMetrics.density * prefs.i("scale") / 100f
        baseW = prefs.i("w") * unit
        baseH = prefs.i("h") * unit
        compW = baseW + baseH * 2.1f
        expW = max(prefs.i("ew") * unit, compW)
        expH = max(prefs.i("eh") * unit, baseH)
        wideW = max(prefs.i("bw") * unit, expW)
        wideH = max(prefs.i("bh") * unit, expH)
        corner = prefs.i("corner") * unit
        pad = 8 * unit

        val stiff: Float
        val damp: Float
        when (prefs.i("spring")) {
            0 -> { stiff = 220f; damp = 0.82f }
            2 -> { stiff = 700f; damp = 0.62f }
            else -> { stiff = 400f; damp = 0.72f }
        }
        sW.stiffness = stiff; sW.damping = damp
        sH.stiffness = stiff * 1.15f; sH.damping = damp
        sE.stiffness = 300f; sE.damping = 1f
        sB.stiffness = 300f; sB.damping = 1f
        sPress.stiffness = 900f; sPress.damping = 0.9f
        sBtn.stiffness = 900f; sBtn.damping = 0.9f

        titleP.textSize = 17 * unit
        subP.textSize = 15 * unit
        timeP.textSize = 11 * unit
        labelP.textSize = 10 * unit
        monoP.textSize = 36 * unit
        noteP.textSize = 28 * unit
        iconP.strokeWidth = 3 * unit
        strokeP.strokeWidth = 4 * unit

        refreshContent(false)
        applyState(false)
    }

    // ---- content -------------------------------------------------------------------------

    private fun boardKeys(): List<String> {
        val out = ArrayList<String>(3)
        if (activeTimer != null) out.add("timer")
        if (activeNotice != null) out.add("notice")
        if (active != null) out.add("music")
        return out
    }

    private fun refreshContent(animatePalette: Boolean) {
        val t = track
        val timers = timersProvider()
        val notices = noticesProvider()
        val timer = timers.firstOrNull { prefs.b("timers") }
        val notice = notices.lastOrNull { prefs.b("notifs") }

        val hadTimer = activeTimer != null
        val hadNotice = activeNotice != null

        activeTimer = timer
        activeNotice = notice
        active = t

        if (t?.art !== lastArt) {
            lastArt = t?.art
            updateArt()
        }

        val wasEmpty = active == null && !hadTimer && !hadNotice
        val isNowEmpty = active == null && activeTimer == null && activeNotice == null
        if (isNowEmpty) {
            state = State.IDLE
            removeCallbacks(autoCollapse)
            boardIndex = 0
        } else if (wasEmpty) {
            state = State.COMPACT
            boardIndex = 0
        }

        val keys = boardKeys()
        if (boardIndex >= keys.size) boardIndex = 0
        applyPaletteForCard()
        if (animatePalette) paletteBlend = 0f

        applyState(true)
        startTicker()
    }

    /** Called by the service whenever media, timers or notices change. */
    fun update(t: Track?, timers: List<TimerCard>, notices: List<Notice>) {
        track = t
        timersProvider = { timers }
        noticesProvider = { notices }
        refreshContent(true)
    }

    /** Backwards-compatible entry point used by the service. */
    fun setTrack(t: Track?) {
        update(t, timersProvider(), noticesProvider())
    }

    private fun applyPaletteForCard() {
        val keys = boardKeys()
        if (keys.isEmpty()) {
            setPalette(Palette.IDLE)
            return
        }
        val key = keys[boardIndex.coerceIn(0, keys.size - 1)]
        setPalette(
            when (key) {
                "timer" -> activeTimer?.palette ?: Palette.STOPWATCH
                "notice" -> activeNotice?.palette ?: Palette.NOTE
                else -> modePalette(prefs.i("paletteMode"))
            }
        )
    }

    private fun modePalette(mode: Int): IntArray = when (mode) {
        0 -> {
            val t = track
            if (t != null && t.pkg != "demo" && prefs.b("tint")) t.palette else Palette.AURORA
        }
        1 -> Palette.AURORA
        2 -> Palette.NEON
        3 -> Palette.SUNSET
        else -> Palette.custom(prefs.i("custom1"), prefs.i("custom2"), prefs.i("custom3"))
    }

    private fun setPalette(p: IntArray) {
        if (sameColors(p, palette)) return
        paletteFrom = palette
        paletteTo = p
        palette = p
        paletteBlend = if (prefs.b("tapAnim")) 0f else 1f
    }

    private fun sameColors(a: IntArray, b: IntArray): Boolean {
        if (a.size != b.size) return false
        for (i in a.indices) if (a[i] != b[i]) return false
        return true
    }

    private fun mixColor(a: Int, b: Int, f: Float): Int {
        return Color.argb(
            (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * f).toInt(),
            (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt()
        )
    }

    fun expand() {
        if (boardKeys().isEmpty()) return
        state = State.EXPANDED
        applyState(true)
        startTicker()
    }

    fun collapse() {
        state = if (boardKeys().isEmpty()) State.IDLE else State.COMPACT
        applyState(true)
    }

    fun expandWide() {
        if (boardKeys().isEmpty()) return
        state = State.WIDE
        applyState(true)
        startTicker()
    }

    /** Briefly shows the island (peek) and expands it, then collapses again. */
    fun peek(seconds: Int) {
        if (boardKeys().isEmpty()) return
        if (state == State.IDLE) state = State.COMPACT
        state = State.EXPANDED
        applyState(true)
        startTicker()
        removeCallbacks(autoCollapse)
        postDelayed(autoCollapse, seconds * 1000L)
    }

    private fun applyState(animate: Boolean) {
        val tw: Float
        val th: Float
        val te: Float
        val tb: Float
        when (state) {
            State.IDLE -> { tw = baseW; th = baseH; te = 0f; tb = 0f }
            State.COMPACT -> { tw = compW; th = baseH; te = 0f; tb = 0f }
            State.EXPANDED -> { tw = expW; th = expH; te = 1f; tb = 0f }
            State.WIDE -> { tw = wideW; th = wideH; te = 1f; tb = 1f }
        }
        if (animate) {
            sW.animateTo(tw)
            sH.animateTo(th)
            sE.animateTo(te)
            sB.animateTo(tb)
            startTicker()
        } else {
            sW.snapTo(tw)
            sH.snapTo(th)
            sE.snapTo(te)
            sB.snapTo(tb)
            requestLayout()
            invalidate()
        }
    }

    private fun updateArt() {
        val a = lastArt
        if (a == null) {
            artShader = null
        } else {
            artShader = BitmapShader(a, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
    }

    private fun startTicker() {
        if (!ticking && isAttachedToWindow) {
            ticking = true
            mLastTime = 0L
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
        val w = sW.value
        val h = sH.value
        setMeasuredDimension(
            (w + 2 * pad).toInt().coerceAtLeast(1),
            (h + 2 * pad).toInt().coerceAtLeast(1)
        )
    }

    override fun onDraw(c: Canvas) {
        val curW = sW.value
        val curH = sH.value
        val e = sE.value.coerceIn(0f, 1f)
        val b = sB.value.coerceIn(0f, 1f)

        c.save()
        c.translate(pad, pad)
        if (dragDx != 0f || dragDy != 0f) c.translate(dragDx, dragDy)
        c.scale(sPress.value, sPress.value, curW / 2f, 0f)

        val r = min(corner, curH / 2f)
        rect.set(0f, 0f, curW, curH)
        c.drawRoundRect(rect, r, r, bgPaint)
        clipPath.reset()
        clipPath.addRoundRect(rect, r, r, Path.Direction.CW)

        c.save()
        c.clipPath(clipPath)

        // ---- aurora / colour wash behind the content ----
        if (prefs.b("colorPulse") && (e > 0.01f || b > 0.01f)) {
            drawAurora(c, curW, curH)
        }

        val keys = boardKeys()
        val key = when {
            keys.isEmpty() -> ""
            b > 0.5f -> "board"
            else -> keys[boardIndex.coerceIn(0, keys.size - 1)]
        }
        val t = active
        if (t != null || activeTimer != null || activeNotice != null) {
            // compact layer (art + eq / stopwatch / bell)
            val ac = (1f - e * 2.5f).coerceIn(0f, 1f)
            if (ac > 0.01f) {
                val l = c.saveLayerAlpha(0f, 0f, curW, curH, (ac * 255).toInt())
                c.translate((curW - compW) / 2f, 0f)
                drawCompact(c, key)
                c.restoreToCount(l)
            }
            // expanded player layer
            val ae = ((e - 0.4f) / 0.6f).coerceIn(0f, 1f) * (1f - b)
            if (ae > 0.01f) {
                val l = c.saveLayerAlpha(0f, 0f, curW, curH, (ae * 255).toInt())
                val s = 0.9f + 0.1f * ae
                c.translate((curW - expW) / 2f, 0f)
                c.scale(s, s, expW / 2f, 0f)
                drawExpanded(c, key)
                c.restoreToCount(l)
            }
            // wide info layer
            if (b > 0.01f) {
                val l = c.saveLayerAlpha(0f, 0f, curW, curH, (b * 255).toInt())
                val s = 0.92f + 0.08f * b
                c.translate((curW - wideW) / 2f, 0f)
                c.scale(s, s, wideW / 2f, 0f)
                drawWide(c)
                c.restoreToCount(l)
            }
        }

        // ---- glowing border once the island is awake ----
        val awake = max(e, b)
        if (awake > 0.01f) drawGlowBorder(c, curW, curH, r, awake)

        c.restore() // clip
        c.restore() // transform
    }

    private fun drawAurora(c: Canvas, curW: Float, curH: Float) {
        val cur = blendPalette(paletteFrom, paletteTo, paletteBlend)
        if (auroraShader == null || auroraPalette !== cur) {
            val colors = IntArray(cur.size)
            for (i in cur.indices) colors[i] = Palette.withAlpha(cur[i], 0.34f)
            auroraRect.set(0f, -curH * 2f, curW, curH * 2.5f)
            auroraShader = LinearGradient(-curW * 0.4f, 0f, curW * 1.4f, curH,
                colors, null, Shader.TileMode.MIRROR)
            auroraPalette = cur
        }
        if (auroraPaint == null) auroraPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        auroraPaint!!.shader = auroraShader
        val t = System.nanoTime() / 1_000_000_000.0
        c.save()
        c.rotate((t * 12.0 % 360.0).toFloat(), curW / 2f, curH / 2f)
        c.drawRect(auroraRect, auroraPaint!!)
        c.restore()
    }

    private fun drawGlowBorder(c: Canvas, curW: Float, curH: Float, r: Float, alpha: Float) {
        val cur = blendPalette(paletteFrom, paletteTo, paletteBlend)
        // outer soft glow
        if (glowShader == null || glowPalette !== cur) {
            val colors = intArrayOf(
                Palette.withAlpha(cur[0], 0.55f),
                Palette.withAlpha(Palette.pick(cur, 1), 0.28f),
                Palette.withAlpha(Palette.pick(cur, 2), 0f)
            )
            glowShader = RadialGradient(curW / 2f, curH / 2f, max(curW, curH) * 0.72f, colors, floatArrayOf(0.55f, 0.82f, 1f), Shader.TileMode.CLAMP)
            glowPalette = cur
        }
        if (glowPaint == null) glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        glowPaint!!.shader = glowShader
        glowPaint!!.alpha = (170 * alpha).toInt().coerceIn(0, 255)
        rect.set(-5 * unit, -5 * unit, curW + 5 * unit, curH + 5 * unit)
        c.drawRoundRect(rect, r + 5 * unit, r + 5 * unit, glowPaint!!)

        // thin rotating gradient border
        if (borderShader == null || borderPalette !== cur) {
            val colors = IntArray(cur.size)
            for (i in cur.indices) colors[i] = Palette.withAlpha(cur[i], 0.95f)
            borderShader = LinearGradient(0f, 0f, curW, curH, colors, null, Shader.TileMode.MIRROR)
            borderPalette = cur
        }
        if (borderPaint == null) borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2 * unit
        }
        borderPaint!!.shader = borderShader
        borderPaint!!.alpha = (230 * alpha).toInt().coerceIn(0, 255)
        rect.set(1 * unit, 1 * unit, curW - 1 * unit, curH - 1 * unit)
        c.drawRoundRect(rect, r, r, borderPaint!!)
    }

    private fun blendPalette(from: IntArray, to: IntArray, f: Float): IntArray {
        if (f >= 1f || sameColors(from, to)) return to
        val n = max(from.size, to.size).coerceAtLeast(1)
        val out = IntArray(n)
        for (i in 0 until n) {
            out[i] = mixColor(Palette.pick(from, i), Palette.pick(to, i), f)
        }
        // close the loop for gradients
        if (n > 1) out[n - 1] = out[0]
        return out
    }

    // ---- compact -------------------------------------------------------------------------

    private fun drawCompact(c: Canvas, key: String) {
        val wing = (compW - baseW) / 2f
        val artS = baseH * 0.62f
        if (key == "timer") {
            drawPillGlyph(c, wing / 2f, baseH / 2f, baseH * 0.46f, true)
            if (prefs.b("eq")) {
                val w = baseH * 0.48f
                drawPulse(c, compW - wing + (wing - w) / 2f, baseH / 2f, w, activeTimer?.finished() != true)
            }
            return
        }
        if (key == "notice") {
            drawPillGlyph(c, wing / 2f, baseH / 2f, baseH * 0.46f, false)
            if (prefs.b("eq")) {
                val w = baseH * 0.4f
                drawBars(c, compW - wing + (wing - w) / 2f, baseH / 2f, w, baseH * 0.4f, false)
            }
            return
        }
        drawArt(c, (wing - artS) / 2f, (baseH - artS) / 2f, artS, artS * 0.28f)
        if (prefs.b("eq")) {
            val w = baseH * 0.4f
            drawBars(c, compW - wing + (wing - w) / 2f, baseH / 2f, w, baseH * 0.4f, active?.playing == true)
        }
    }

    /** Small glyph in the left wing: stopwatch for timers, bell for notices. */
    private fun drawPillGlyph(c: Canvas, cx: Float, cy: Float, size: Float, watch: Boolean) {
        val col = Palette.opaque(Palette.pick(palette, 0))
        strokeP.color = col
        strokeP.strokeWidth = 2.4f * unit
        dotPaint.color = col
        if (watch) {
            val r = size * 0.36f
            c.drawCircle(cx, cy + size * 0.08f, r, strokeP)
            c.drawLine(cx, cy + size * 0.08f, cx, cy - size * 0.12f, strokeP)
            c.drawLine(cx, cy + size * 0.08f, cx + r * 0.55f, cy + size * 0.16f, strokeP)
            c.drawLine(cx - size * 0.14f, cy + size * 0.08f - r - size * 0.12f, cx + size * 0.14f, cy + size * 0.08f - r - size * 0.12f, strokeP)
        } else {
            // little bell
            val r = size * 0.34f
            iconPath.reset()
            iconPath.addArc(cx - r, cy - r, cx + r, cy + r * 0.6f, 180f, 180f)
            iconPath.close()
            iconPath.addRect(cx - r * 1.15f, cy + r * 0.28f, cx + r * 1.15f, cy + r * 0.46f, Path.Direction.CW)
            c.drawPath(iconPath, dotPaint)
            c.drawCircle(cx, cy + r * 0.72f, r * 0.18f, dotPaint)
            c.drawCircle(cx, cy - r * 0.86f, r * 0.14f, dotPaint)
        }
    }

    private fun drawPulse(c: Canvas, x: Float, cy: Float, w: Float, active: Boolean) {
        val col = Palette.opaque(Palette.pick(palette, 0))
        strokeP.color = Palette.withAlpha(col, 0.25f)
        strokeP.strokeWidth = 2 * unit
        val t = System.nanoTime() / 1_000_000_000.0
        val n = 3
        val dots = w / (n * 2 - 1)
        for (i in 0 until n) {
            val cx = x + i * (dots * 2) + dots / 2
            val ph = if (active) ((sin(t * 5.0 - i * 0.9) + 1) / 2.0).toFloat() else 0.3f
            dotPaint.color = Palette.withAlpha(col, 0.35f + 0.65f * ph)
            c.drawCircle(cx, cy, dots * 0.5f * (0.6f + 0.4f * ph), dotPaint)
        }
    }

    // ---- expanded (player) ---------------------------------------------------------------

    private fun drawExpanded(c: Canvas, key: String) {
        if (key == "timer") { drawTimerExpanded(c); return }
        if (key == "notice") { drawNoticeExpanded(c); return }
        drawMusicExpanded(c)
    }

    private fun drawMusicExpanded(c: Canvas, t: Track? = active) {
        if (t == null) return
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
        if (showEq) {
            val tcol = Palette.opaque(Palette.pick(palette, 0))
            eqPaint.color = tcol
            drawBarsColored(c, expW - m - eqW, m + 22 * unit, eqW, 22 * unit, t.playing, tcol)
        }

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

    private fun drawTimerExpanded(c: Canvas) {
        val tm = activeTimer ?: return
        val m = mg
        val col = Palette.opaque(Palette.pick(palette, 0))
        val col2 = Palette.opaque(Palette.pick(palette, 1))
        labelP.textAlign = Paint.Align.CENTER
        labelP.color = Palette.withAlpha(col, 0.95f)
        labelP.letterSpacing = 0.12f
        c.drawText((tm.appLabel + " · " + if (tm.countDown) "TIMER" else "STOPWATCH").uppercase(), expW / 2f, m + 16 * unit, labelP)

        monoP.textAlign = Paint.Align.CENTER
        monoP.textSize = 46 * unit
        monoP.color = if (tm.finished()) 0xFFFF453A.toInt() else Color.WHITE
        c.drawText(fmtTimer(tm.elapsedMs()), expW / 2f, m + 78 * unit, monoP)

        // progress for countdowns, animated sweep for stopwatches
        val bw = expW - 2 * m
        val by = m + 104 * unit
        val bh = 6 * unit
        rect.set(m, by - bh / 2, expW - m, by + bh / 2)
        c.drawRoundRect(rect, bh / 2, bh / 2, barBg)
        val frac = if (tm.countDown) {
            val total = (tm.endAt - tm.baseMs).coerceAtLeast(1L)
            (tm.remainingMs().toFloat() / total).coerceIn(0f, 1f)
        } else {
            val t = System.nanoTime() / 1_000_000_000.0
            ((t % 3.0) / 3.0).toFloat()
        }
        rect.left = m
        rect.right = m + bw * frac
        if (rect.right > rect.left) {
            barFg.color = if (tm.countDown) 0xFFFFB340.toInt() else col
            c.drawRoundRect(rect, bh / 2, bh / 2, barFg)
            barFg.color = 0xE6FFFFFF.toInt()
        }
        if (!tm.countDown) {
            dotPaint.color = col2
            c.drawCircle(m + bw * frac, by, bh * 0.9f, dotPaint)
        }

        // subtle side accents
        timeP.textAlign = Paint.Align.CENTER
        timeP.textSize = 12 * unit
        timeP.color = Palette.withAlpha(col2, 0.9f)
        val hint = if (tm.countDown) "ends at " + clock(tm.endAt) else "tap for full info"
        c.drawText(hint, expW / 2f, m + 140 * unit, timeP)
        timeP.textSize = 11 * unit
    }

    private fun drawNoticeExpanded(c: Canvas) {
        val n = activeNotice ?: return
        val m = mg
        val col = Palette.opaque(Palette.pick(palette, 0))
        // app badge
        rect.set(m, m, m + 42 * unit, m + 42 * unit)
        dotPaint.color = Palette.withAlpha(col, 0.22f)
        c.drawRoundRect(rect, 12 * unit, 12 * unit, dotPaint)
        labelP.textAlign = Paint.Align.CENTER
        labelP.color = col
        labelP.textSize = 18 * unit
        c.drawText(initial(n.appLabel), m + 21 * unit, m + 29 * unit, labelP)
        labelP.textSize = 10 * unit

        labelP.textAlign = Paint.Align.LEFT
        labelP.color = Palette.withAlpha(col, 0.95f)
        c.drawText(n.appLabel.uppercase(), m + 54 * unit, m + 16 * unit, labelP)
        titleP.textAlign = Paint.Align.LEFT
        titleP.color = Color.WHITE
        val maxW = expW - m - (m + 54 * unit)
        c.drawText(TextUtils.ellipsize(n.title.ifEmpty { n.appLabel }, titleP, maxW, TextUtils.TruncateAt.END).toString(), m + 54 * unit, m + 38 * unit, titleP)

        subP.textAlign = Paint.Align.LEFT
        subP.color = 0xFFA1A1A8.toInt()
        val lines = wrap(n.text, subP, expW - 2 * m, 2)
        var y = m + 84 * unit
        for (line in lines) {
            c.drawText(line, m, y, subP)
            y += 22 * unit
        }
        timeP.textAlign = Paint.Align.LEFT
        timeP.color = 0xFF8E8E93.toInt()
        c.drawText("tap to open · " + fmtAgo(n.whenMs), m, y + 8 * unit, timeP)
    }

    // ---- wide info board ----------------------------------------------------------------

    private fun drawWide(c: Canvas) {
        val m = 18 * unit
        labelP.textAlign = Paint.Align.LEFT
        labelP.color = 0xFF8E8E93.toInt()
        labelP.letterSpacing = 0.12f
        c.drawText("LIQUID ISLAND", m, m + 8 * unit, labelP)
        drawWideAvatar(c, wideW - m - 44 * unit, m - 6 * unit, 44 * unit)

        val t = active
        val tm = activeTimer

        var y = m + 34 * unit
        // ---- what is running right now ----
        labelP.color = 0xFF6E6E76.toInt()
        c.drawText("NOW PLAYING", m, y, labelP)
        y += 10 * unit
        if (t != null && t.title.isNotEmpty()) {
            titleP.textAlign = Paint.Align.LEFT
            titleP.color = Color.WHITE
            val w1 = TextUtils.ellipsize(t.title, titleP, wideW - 2 * m, TextUtils.TruncateAt.END).toString()
            c.drawText(w1, m, y + 18 * unit, titleP)
            subP.textAlign = Paint.Align.LEFT
            subP.color = 0xFFA1A1A8.toInt()
            val sub = listOf(t.artist, t.album).filter { it.isNotEmpty() }.joinToString(" — ")
            val w2 = TextUtils.ellipsize(if (sub.isEmpty()) "—" else sub, subP, wideW - 2 * m, TextUtils.TruncateAt.END).toString()
            c.drawText(w2, m, y + 40 * unit, subP)
            y += 58 * unit
            // progress
            val dur = t.durationMs
            val pos = positionProvider()
            val frac = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
            rect.set(m, y, wideW - m, y + 5 * unit)
            c.drawRoundRect(rect, 2.5f * unit, 2.5f * unit, barBg)
            rect.right = m + (wideW - 2 * m) * frac
            if (rect.right > rect.left) c.drawRoundRect(rect, 2.5f * unit, 2.5f * unit, barFg)
            timeP.textAlign = Paint.Align.LEFT
            timeP.color = 0xFF8E8E93.toInt()
            c.drawText(fmt((frac * dur).toLong()) + " / " + fmt(dur), m, y + 20 * unit, timeP)
            y += 32 * unit
        } else {
            subP.textAlign = Paint.Align.LEFT
            subP.color = 0xFF6E6E76.toInt()
            c.drawText("nothing playing", m, y + 16 * unit, subP)
            y += 28 * unit
        }

        // ---- active timer card ----
        if (tm != null) {
            y += 6 * unit
            rect.set(m, y, wideW - m, y + 62 * unit)
            dotPaint.color = Palette.withAlpha(Palette.opaque(Palette.pick(tm.palette, 0)), 0.16f)
            c.drawRoundRect(rect, 16 * unit, 16 * unit, dotPaint)
            val tc = Palette.opaque(Palette.pick(tm.palette, 0))
            strokeP.color = tc
            strokeP.strokeWidth = 2.6f * unit
            val gx = m + 26 * unit
            val gy = y + 31 * unit
            c.drawCircle(gx, gy, 9 * unit, strokeP)
            c.drawLine(gx, gy, gx, gy - 5 * unit, strokeP)
            c.drawLine(gx, gy, gx + 4 * unit, gy + 2 * unit, strokeP)
            labelP.color = tc
            c.drawText(if (tm.countDown) "TIMER" else "STOPWATCH", m + 46 * unit, y + 24 * unit, labelP)
            monoP.textAlign = Paint.Align.LEFT
            monoP.textSize = 26 * unit
            monoP.color = Color.WHITE
            c.drawText(fmtTimer(tm.elapsedMs()), m + 46 * unit, y + 50 * unit, monoP)
            monoP.textSize = 36 * unit
            timeP.textAlign = Paint.Align.RIGHT
            timeP.color = 0xFF8E8E93.toInt()
            c.drawText(tm.appLabel, wideW - m - 14 * unit, y + 32 * unit, timeP)
            y += 70 * unit
        }

        // ---- notifications ----
        y += 4 * unit
        labelP.textAlign = Paint.Align.LEFT
        labelP.color = 0xFF6E6E76.toInt()
        c.drawText("LATEST NOTIFICATIONS", m, y, labelP)
        y += 8 * unit
        val list = snapshotNotices()
        if (list.isEmpty()) {
            subP.textAlign = Paint.Align.LEFT
            subP.color = 0xFF6E6E76.toInt()
            c.drawText("no notifications yet", m, y + 20 * unit, subP)
            y += 32 * unit
        } else {
            var drawn = 0
            for (i in list.indices.reversed()) {
                if (drawn >= 3) break
                val nn = list[i]
                if (y + 48 * unit > wideH - m - 36 * unit) break
                rect.set(m, y, wideW - m, y + 46 * unit)
                dotPaint.color = 0x14FFFFFF
                c.drawRoundRect(rect, 14 * unit, 14 * unit, dotPaint)
                // badge
                rect.set(m + 10 * unit, y + 9 * unit, m + 38 * unit, y + 37 * unit)
                dotPaint.color = Palette.withAlpha(Palette.opaque(Palette.pick(nn.palette, 0)), 0.25f)
                c.drawRoundRect(rect, 9 * unit, 9 * unit, dotPaint)
                labelP.textAlign = Paint.Align.CENTER
                labelP.color = Palette.opaque(Palette.pick(nn.palette, 0))
                labelP.textSize = 13 * unit
                c.drawText(initial(nn.appLabel), m + 24 * unit, y + 26 * unit, labelP)
                labelP.textSize = 10 * unit
                titleP.textAlign = Paint.Align.LEFT
                titleP.color = Color.WHITE
                val tw2 = wideW - (m + 48 * unit) - (m + 8 * unit)
                c.drawText(TextUtils.ellipsize(nn.title.ifEmpty { nn.appLabel }, titleP, tw2, TextUtils.TruncateAt.END).toString(), m + 48 * unit, y + 20 * unit, titleP)
                subP.textAlign = Paint.Align.LEFT
                subP.color = 0xFFA1A1A8.toInt()
                c.drawText(TextUtils.ellipsize(nn.text.ifEmpty { " " }, subP, tw2, TextUtils.TruncateAt.END).toString(), m + 48 * unit, y + 37 * unit, subP)
                y += 52 * unit
                drawn++
            }
        }

        // ---- apps in the island ----
        val y2 = wideH - m - 14 * unit
        labelP.textAlign = Paint.Align.LEFT
        labelP.color = 0xFF6E6E76.toInt()
        val apps = "Supported: " + AppMatcher.PRESETS.filter { prefs.b(AppMatcher.key(it.pkg)) }.joinToString(", ") { it.label }.ifEmpty { "enable apps in the app" }
        c.drawText(TextUtils.ellipsize(apps, labelP, wideW - 2 * m, TextUtils.TruncateAt.END).toString(), m, y2, labelP)
    }

    private fun drawWideAvatar(c: Canvas, x: Float, y: Float, size: Float) {
        val t = active
        if (t?.art != null) {
            drawArt(c, x, y, size, size * 0.36f)
            return
        }
        val col2 = Palette.opaque(Palette.pick(palette, 1))
        if (sweepShader == null || sweepPalette !== palette) {
            val colors = IntArray(palette.size)
            for (i in palette.indices) colors[i] = Palette.opaque(palette[i])
            sweepShader = SweepGradient(0f, 0f, colors, null)
            sweepPalette = palette
        }
        if (sweepPaint == null) sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        sweepPaint!!.shader = sweepShader
        val pivX = x + size / 2f
        val pivY = y + size / 2f
        mtx.reset()
        mtx.setTranslate(pivX, pivY)
        mtx.postRotate(((System.nanoTime() / 1_000_000_000.0) * 90.0 % 360.0).toFloat())
        sweepShader!!.setLocalMatrix(mtx)
        rect.set(x, y, x + size, y + size)
        c.drawRoundRect(rect, size * 0.36f, size * 0.36f, sweepPaint!!)
        dotPaint.color = Palette.withAlpha(col2, 0.8f)
        c.drawCircle(pivX + size * 0.18f, pivY + size * 0.18f, size * 0.1f, dotPaint)
    }

    // ---- helpers ------------------------------------------------------------------------

    private fun snapshotNotices(): List<Notice> {
        val n = noticesProvider()
        val t = activeTimer
        return if (t != null) n.filter { it.pkg != t.pkg } else n
    }

    private fun initial(label: String): String {
        if (label.isEmpty()) return "?"
        return label.trim().substring(0, 1).uppercase()
    }

    private fun scaleFor(i: Int) = if (pressedBtn == i) sBtn.value else 1f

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
        drawBarsColored(c, x, cy, w, h, playing, Palette.opaque(Palette.pick(palette, 0)))
    }

    private fun drawBarsColored(c: Canvas, x: Float, cy: Float, w: Float, h: Float, playing: Boolean, base: Int) {
        val n = 4
        val bw = w / (n * 2 - 1)
        val t = System.nanoTime() / 1_000_000_000.0
        for (i in 0 until n) {
            val f = if (playing) (0.3 + 0.7 * abs(sin(t * (2.1 + i * 0.9) + i * 1.7))).toFloat() else 0.22f
            val bh = h * f
            val left = x + i * 2 * bw
            eqPaint.color = mixColor(base, Palette.opaque(Palette.pick(palette, i + 1)), i / 3f)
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

    private fun fmtTimer(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "$h:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
        else "${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    }

    private fun clock(ms: Long): String {
        val d = java.util.Calendar.getInstance()
        d.timeInMillis = ms
        return String.format(java.util.Locale.US, "%02d:%02d", d.get(java.util.Calendar.HOUR_OF_DAY), d.get(java.util.Calendar.MINUTE))
    }

    private fun fmtAgo(ms: Long): String {
        val d = (System.currentTimeMillis() - ms).coerceAtLeast(0) / 1000
        return when {
            d < 60 -> "${d}s ago"
            d < 3600 -> "${d / 60}m ago"
            d < 86400 -> "${d / 3600}h ago"
            else -> "${d / 86400}d ago"
        }
    }

    /** Very small text wrapper that fits words into [maxWidth] and [maxLines]. */
    private fun wrap(text: String, p: TextPaint, maxWidth: Float, maxLines: Int): List<String> {
        if (text.isEmpty()) return emptyList()
        val words = text.split(' ')
        val out = ArrayList<String>()
        var line = ""
        for (w in words) {
            val candidate = if (line.isEmpty()) w else "$line $w"
            if (p.measureText(candidate) <= maxWidth) {
                line = candidate
            } else {
                if (line.isNotEmpty()) out.add(line)
                line = w
                if (out.size == maxLines - 1) break
            }
        }
        if (line.isNotEmpty() && out.size < maxLines) {
            out.add(TextUtils.ellipsize(line, p, maxWidth, TextUtils.TruncateAt.END).toString())
        }
        return out
    }

    // ---- touch ---------------------------------------------------------------------------

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val lx = ev.x - pad
        val ly = ev.y - pad
        val ex = lx - (sW.value - expW) / 2f
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                removeCallbacks(autoCollapse)
                removeCallbacks(clearSeek)
                downX = ev.x
                downY = ev.y
                moved = false
                longFired = false
                dragSeek = false
                dragging = false
                dragDx = 0f
                dragDy = 0f
                downBtn = -1
                if (state == State.EXPANDED && boardKey() == "music") {
                    downBtn = hitButton(ex, ly)
                    if (downBtn < 0 && abs(ly - barY) <= 18 * unit && ex >= mg && ex <= expW - mg) {
                        dragSeek = true
                        seekFrac = ((ex - mg) / (expW - 2 * mg)).coerceIn(0f, 1f)
                    }
                }
                if (downBtn >= 0) {
                    pressedBtn = downBtn
                    sBtn.stiffness = 900f; sBtn.damping = 0.9f
                    sBtn.animateTo(0.8f)
                } else if (!dragSeek && prefs.b("tapAnim")) {
                    sPress.stiffness = 900f; sPress.damping = 0.9f
                    sPress.animateTo(0.95f)
                }
                postDelayed(longPress, 450)
                startTicker()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragSeek) {
                    seekFrac = ((ex - mg) / (expW - 2 * mg)).coerceIn(0f, 1f)
                    invalidate()
                } else if (!moved && (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop)) {
                    moved = true
                    removeCallbacks(longPress)
                    if (prefs.b("drag") && downBtn < 0) {
                        dragging = true
                        sPress.stiffness = 300f; sPress.damping = 1f
                        sPress.animateTo(1f)
                    }
                }
                if (dragging) {
                    dragDx = ev.x - downX
                    dragDy = ev.y - downY
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                sPress.stiffness = 420f; sPress.damping = 0.38f
                sPress.animateTo(1f)
                sBtn.stiffness = 520f; sBtn.damping = 0.45f
                sBtn.animateTo(1f)
                if (ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                    seekFrac = -1f
                    dragDx = 0f
                    dragDy = 0f
                    dragging = false
                    return true
                }
                val dy = ev.y - downY
                if (dragging) {
                    val nx = prefs.i("x") + (dragDx / unit).toInt()
                    val ny = (prefs.i("y") + (dragDy / unit).toInt()).coerceAtLeast(0)
                    dragDx = 0f
                    dragDy = 0f
                    dragging = false
                    listener?.onUserMoved(nx, ny)
                    return true
                }
                if (dragSeek) {
                    listener?.onSeek(seekFrac)
                    postDelayed(clearSeek, 600)
                } else if (longFired) {
                    // handled by long press
                } else if (downBtn >= 0) {
                    if (hitButton(ex, ly) == downBtn && boardKey() == "music") {
                        when (downBtn) {
                            0 -> listener?.onPrev()
                            1 -> listener?.onPlayPause()
                            2 -> listener?.onNext()
                        }
                    }
                } else if (!moved) {
                    onTap()
                } else if (dy < -slop * 2 && (state == State.EXPANDED || state == State.WIDE)) {
                    if (state == State.WIDE) collapse() else collapse()
                } else if (dy > slop * 2 && state == State.COMPACT) {
                    expand()
                }
                return true
            }
        }
        return true
    }

    private fun boardKey(): String {
        val keys = boardKeys()
        if (keys.isEmpty()) return ""
        return keys[boardIndex.coerceIn(0, keys.size - 1)]
    }

    private fun onTap() {
        when (state) {
            State.COMPACT -> expand()
            State.EXPANDED -> expandWide()
            State.WIDE -> collapse()
            State.IDLE -> {
                // little wobble so tapping an empty island still feels alive
                sW.animateTo(baseW * 1.15f)
                postDelayed({ applyState(true) }, 140)
            }
        }
        startTicker()
    }
}
