package com.liquidisland

import android.content.ClipData
import android.content.ClipboardManager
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
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The island itself. Everything is drawn on one canvas and animated by the
 * custom spring engine in Spring.kt.
 *
 *   IDLE (sleeping pill)
 *     -> COMPACT  (art + equalizer / timer glyph / bell)
 *     -> EXPANDED (player card, timer card or notification card)
 *     -> WIDE     (full info board: now playing + timer + notices + app grid)
 *
 * IMPORTANT: reload() is called from init so the view always has a valid size
 * even before the service calls reload(); forgetting that made the island a
 * 1x1 px invisible view in v2.
 */
class IslandView(context: Context, private val prefs: Prefs) : View(context) {

    interface Listener {
        fun onPlayPause()
        fun onNext()
        fun onPrev()
        fun onSeek(fraction: Float)
        fun onOpenApp()
        fun onOpenPkg(pkg: String)
        fun onUserMoved(xDp: Int, yDp: Int)
        fun onFavorite(key: String, fav: Boolean)
    }

    enum class State { IDLE, COMPACT, EXPANDED, WIDE }

    var listener: Listener? = null
    var positionProvider: () -> Long = { 0L }
    var timersProvider: () -> List<TimerCard> = { emptyList() }
    var noticesProvider: () -> List<Notice> = { emptyList() }
    var favoriteProvider: (String) -> Boolean = { false }

    /** Battery level 0..100 or -1 when unknown. */
    var batteryLevel = -1
    var charging = false

    /** Set to false while the screen is off to stop the animation loop. */
    var awake = true

    var state = State.IDLE
        private set
    var track: Track? = null
        private set

    var unit = 1f
        private set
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
    private val sE = Spring(300f, 1f)
    private val sB = Spring(300f, 1f)
    private val sPress = Spring(900f, 0.9f)
    private val sShake = Spring(500f, 0.35f)
    private val sBtn = Array(5) { Spring(900f, 0.9f) }
    private var pressedBtn = -1
    private var seekFrac = -1f
    private var vinyl = 0f
    private var marquee = 0f
    private var artBlend = 1f
    private var prevArt: Bitmap? = null
    private var paletteFrom: IntArray = Palette.DEFAULT
    private var paletteTo: IntArray = Palette.DEFAULT
    private var palette: IntArray = Palette.AURORA
    private var paletteBlend = 1f
    private var boardTimer = 0f
    private var boardIndex = 0
    private var copyFlash = 0f
    private var heartPop = 1f
    private var hintFlash = 0f

    // tap ripple
    private var ripX = 0f
    private var ripY = 0f
    private var ripA = 0f
    private var ripR = 0f

    // ---- content -------------------------------------------------------------------------
    private var active: Track? = null
    private var activeTimer: TimerCard? = null
    private var activeNotice: Notice? = null
    private var lastArt: Bitmap? = null
    private var artShader: BitmapShader? = null
    private var favOn = false

    private val fx = ParticleFx()
    private class Hit(val l: Float, val t: Float, val r: Float, val b: Float, val action: String, val pkg: String)
    private val wideHits = ArrayList<Hit>(12)

    // ---- reusable paints & shapes ---------------------------------------------------------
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
    private var gradBgPaint: Paint? = null
    private var gradBgShader: LinearGradient? = null
    private var gradBgPalette: IntArray? = null
    private var gradBgState = -1

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val artPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40FFFFFF }
    private val barFg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFFFF.toInt() }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val eqPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG)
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
    private val cardBg = Paint(Paint.ANTI_ALIAS_FLAG)

    private val rect = RectF()
    private val clipPath = Path()
    private val iconPath = Path()
    private val mtx = Matrix()
    private val auroraRect = RectF()
    private val artDst = RectF()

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
    private var downAction = -1
    private var doubleTapArmed = false
    private var lastTapAt = 0L

    private val longPress = Runnable {
        if (!moved && !dragSeek && downBtn < 0 && downAction < 0) {
            longFired = true
            val t = active
            if (t != null) listener?.onOpenApp() else activeTimer?.let { listener?.onOpenPkg(it.pkg) }
        }
    }
    private val autoCollapse = Runnable { collapse() }
    private val clearSeek = Runnable { seekFrac = -1f }

    init {
        reload()
    }

    // ---- animation loop ------------------------------------------------------------------

    private var ticking = false
    private var lastTime = 0L
    private val tick = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            val dt = if (lastTime == 0L) 0.016f else ((now - lastTime) / 1000f).coerceIn(0.001f, 0.04f)
            lastTime = now
            val prevW = sW.value
            val prevH = sH.value
            var any = false
            any = sW.step(dt) or any
            any = sH.step(dt) or any
            any = sE.step(dt) or any
            any = sB.step(dt) or any
            any = sPress.step(dt) or any
            any = sShake.step(dt) or any
            for (b in sBtn) {
                val f = b.step(dt)
                if (f) any = true
            }
            if (paletteBlend < 1f) {
                paletteBlend = min(1f, paletteBlend + dt * 1.6f)
                any = true
            }
            if (artBlend < 1f) {
                artBlend = min(1f, artBlend + dt * 2.6f)
                any = true
            }
            if (copyFlash > 0f) {
                copyFlash = max(0f, copyFlash - dt)
                any = true
            }
            if (hintFlash > 0f) {
                hintFlash = max(0f, hintFlash - dt)
                any = true
            }
            if (heartPop > 1f) {
                heartPop = max(1f, heartPop - dt * 3.5f)
                any = true
            }
            if (ripA > 0f) {
                ripR += dt * 900f * unit
                ripA = max(0f, ripA - dt * 2.6f)
                any = true
            }
            if (sW.value != prevW || sH.value != prevH) requestLayout()

            // fx particles
            if (!fx.isEmpty() && fx.step(dt)) any = true

            // board cycling while several cards are available
            val keys = boardKeys()
            if (keys.size > 1 && state != State.WIDE) {
                boardTimer += dt
                if (boardTimer >= 6f) {
                    boardTimer = 0f
                    boardIndex = (boardIndex + 1) % keys.size
                    applyPaletteForCard()
                    any = true
                }
            }

            invalidate()

            val busy = any || sW.target != sW.value || sH.target != sH.value || sE.target != sE.value || sB.target != sB.value
            val musicAlive = active?.playing == true && state != State.IDLE
            val timerAlive = activeTimer != null && state != State.IDLE
            val marqueeAlive = longTitle() && (state == State.EXPANDED || state == State.WIDE)
            if (awake && isAttachedToWindow && (busy || musicAlive || timerAlive || paletteBlend < 1f || !fx.isEmpty() || marqueeAlive || ripA > 0f)) {
                postOnAnimation(this)
            } else {
                ticking = false
                if (awake && isAttachedToWindow && (musicAlive || timerAlive)) {
                    // sleep briefly to save battery, then continue
                    ticking = true
                    postDelayed({ lastTime = 0L; postOnAnimation(this) }, 250)
                }
            }
        }
    }

    private fun longTitle(): Boolean {
        val t = active ?: return false
        return t.title.length > 18 || t.title.any { it.code > 0x2E80 }
    }

    private fun startTicker() {
        if (!ticking && isAttachedToWindow) {
            ticking = true
            lastTime = 0L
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
        val calm = prefs.b("calmMotion")
        sW.stiffness = stiff; sW.damping = if (calm) 1f else damp
        sH.stiffness = stiff * 1.15f; sH.damping = if (calm) 1f else damp
        sE.stiffness = 300f; sE.damping = 1f
        sB.stiffness = 300f; sB.damping = 1f
        sPress.stiffness = 900f; sPress.damping = 0.9f
        sShake.stiffness = 500f; sShake.damping = 0.35f
        for (b in sBtn) { b.stiffness = 900f; b.damping = 0.9f }

        refreshContent(false)
        applyState(false)
        startTicker()
    }

    // ---- content -------------------------------------------------------------------------

    private fun boardKeys(): List<String> {
        val out = ArrayList<String>(3)
        if (activeTimer != null) out.add("timer")
        if (activeNotice != null) out.add("notice")
        if (active != null) out.add("music")
        return out
    }

    private fun activeKey(): String {
        val keys = boardKeys()
        if (keys.isEmpty()) return ""
        return keys[boardIndex.coerceIn(0, keys.size - 1)]
    }

    private fun boardTimer(): TimerCard? = if (activeKey() == "timer") activeTimer else null
    private fun boardNotice(): Notice? = if (activeKey() == "notice") activeNotice else null
    private fun boardTrack(): Track? = if (activeKey() == "music" || activeKey().isEmpty()) active else null

    private fun refreshContent(animatePalette: Boolean) {
        val t = track
        val timers = timersProvider()
        val notices = noticesProvider()
        val wantTimers = prefs.b("timers")
        val wantNotifs = prefs.b("notifs")
        val timer = if (wantTimers) timers.firstOrNull() else null
        val notice = if (wantNotifs) notices.lastOrNull() else null

        val hadAnything = active != null || activeTimer != null || activeNotice != null
        val keysBefore = boardKeys()

        activeTimer = timer
        activeNotice = notice
        active = t

        if (t?.art !== lastArt) {
            prevArt = lastArt
            lastArt = t?.art
            artBlend = if (prevArt != null && lastArt != null) 0f else 1f
            updateArt()
        }
        favOn = t != null && favoriteProvider(t.key())

        val isNowEmpty = active == null && activeTimer == null && activeNotice == null
        if (isNowEmpty) {
            state = State.IDLE
            removeCallbacks(autoCollapse)
            boardIndex = 0
            fx.clear()
        } else if (!hadAnything) {
            state = State.COMPACT
            boardIndex = 0
            hintFlash = 2.2f
        }
        val keys = boardKeys()
        if (keysBefore != keys) boardTimer = 0f
        if (boardIndex >= keys.size) boardIndex = 0
        applyPaletteForCard()
        if (animatePalette) paletteBlend = 0f
        applyState(state != State.IDLE)
        startTicker()
    }

    /** Service entry point: everything that can be shown on the island. */
    fun update(t: Track?, timers: List<TimerCard>, notices: List<Notice>) {
        val prevTrackKey = track?.key() ?: ""
        track = t
        timersProvider = { timers }
        noticesProvider = { notices }
        val newKey = t?.key() ?: ""
        refreshContent(true)
        if (newKey.isNotEmpty() && newKey != prevTrackKey && t?.playing == true) {
            if (prefs.b("confetti") && !prefs.b("calmMotion")) {
                fx.burst(compW * 0.18f + pad, baseH * 0.5f + pad, 26, 240f * unit)
            }
            sShake.value = 1f
            sShake.velocity = 6f
            sShake.animateTo(0f)
            startTicker()
        }
    }

    /** Backwards-compatible entry point. */
    fun setTrack(t: Track?) {
        update(t, timersProvider(), noticesProvider())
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
                "notice" -> Palette.NOTE
                else -> modePalette(prefs.i("paletteMode"))
            }
        )
    }

    private fun setPalette(p: IntArray) {
        if (sameColors(p, palette)) return
        paletteFrom = palette
        paletteTo = p
        palette = p
        paletteBlend = if (prefs.b("calmMotion")) 1f else 0f
        gradBgState = -1
        borderPalette = null
        glowPalette = null
        auroraPalette = null
        sweepPalette = null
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

    private fun blendPalette(from: IntArray, to: IntArray, f: Float): IntArray {
        if (f >= 1f || sameColors(from, to)) return to
        val n = max(from.size, to.size).coerceAtLeast(1)
        val out = IntArray(n)
        for (i in 0 until n) {
            out[i] = mixColor(Palette.pick(from, i), Palette.pick(to, i), f)
        }
        if (n > 1) out[n - 1] = out[0]
        return out
    }

    fun expand() {
        if (boardKeys().isEmpty()) return
        collapseWideTo(State.EXPANDED)
    }

    fun expandWide() {
        if (boardKeys().isEmpty()) return
        collapseWideTo(State.WIDE)
    }

    private fun collapseWideTo(s: State) {
        state = s
        applyState(true)
        startTicker()
    }

    fun collapse() {
        state = if (boardKeys().isEmpty()) State.IDLE else State.COMPACT
        applyState(true)
        startTicker()
    }

    /** Briefly expands the island (peek), then collapses again. */
    fun peek(seconds: Int) {
        if (boardKeys().isEmpty()) return
        state = State.EXPANDED
        applyState(true)
        startTicker()
        removeCallbacks(autoCollapse)
        postDelayed(autoCollapse, seconds * 1000L)
    }

    fun onScreen(awakeNow: Boolean) {
        awake = awakeNow
        if (awakeNow) startTicker()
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
        val calm = prefs.b("calmMotion")
        if (animate && !calm) {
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
        artShader = if (a == null) null else BitmapShader(a, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }

    // ---- coordinates of the expanded/wide layouts ---------------------------------------

    private val mg get() = 20 * unit
    private val artE get() = 62 * unit
    private val barY get() = mg + artE + 20 * unit
    private val ctrlY get() = barY + 46 * unit
    private fun ctrlX(i: Int) = expW / 2f + (i - 1) * 84 * unit
    private val favX get() = expW - mg - 18 * unit
    private val favY get() = barY - 2 * unit

    private fun hitButton(ex: Float, ly: Float): Int {
        for (i in 0..2) {
            if (abs(ex - ctrlX(i)) <= 40 * unit && abs(ly - ctrlY) <= 34 * unit) return i
        }
        if (boardTrack() != null && abs(ex - favX) <= 26 * unit && abs(ly - favY) <= 26 * unit) return 3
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

    private fun stateBgMode(): Int = prefs.i("bgMode")

    private fun drawStateBackground(c: Canvas, curW: Float, curH: Float, r: Float) {
        val mode = stateBgMode()
        val awake = max(sE.value, sB.value)
        if (mode == 1 || (mode == 2 && awake > 0.01f)) {
            // palette gradient body
            val cur = blendPalette(paletteFrom, paletteTo, paletteBlend)
            if (gradBgShader == null || gradBgPalette !== cur || gradBgState != mode) {
                val colors = IntArray(cur.size) { i ->
                    val col = Palette.pick(cur, i)
                    val hsv = FloatArray(3)
                    Color.colorToHSV(col, hsv)
                    hsv[1] = min(1f, hsv[1] * 0.85f)
                    hsv[2] = max(0.10f, hsv[2] * 0.34f)
                    Color.HSVToColor(hsv)
                }
                gradBgShader = LinearGradient(0f, 0f, curW, curH, colors, null, Shader.TileMode.MIRROR)
                gradBgPalette = cur
                gradBgState = mode
            }
            if (gradBgPaint == null) gradBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            gradBgPaint!!.shader = gradBgShader
            gradBgPaint!!.alpha = if (mode == 2) (120 + 110 * awake).toInt().coerceAtMost(255) else 255
            c.drawRoundRect(rect, r, r, gradBgPaint!!)
        } else if (mode == 3) {
            // translucent "liquid glass"
            bgPaint.color = 0xCC0A0A0E.toInt()
            c.drawRoundRect(rect, r, r, bgPaint)
            bgPaint.color = Color.BLACK
        } else {
            c.drawRoundRect(rect, r, r, bgPaint)
        }
    }

    override fun onDraw(c: Canvas) {
        val curW = sW.value
        val curH = sH.value
        val e = sE.value.coerceIn(0f, 1f)
        val b = sB.value.coerceIn(0f, 1f)

        c.save()
        c.translate(pad, pad)
        if (dragDx != 0f || dragDy != 0f) c.translate(dragDx, dragDy)
        // shake on track change: rotate slightly around the top center
        if (abs(sShake.value) > 0.005f) {
            c.rotate(sShake.value * 4.5f, curW / 2f, 0f)
        }
        c.scale(sPress.value, sPress.value, curW / 2f, 0f)

        val r = min(corner, curH / 2f)
        if (prefs.b("squircle") && curH > 2 * r + 1) {
            // slightly squircle-ish rounding: keep round rect but with softer corner
        }
        rect.set(0f, 0f, curW, curH)
        drawStateBackground(c, curW, curH, r)
        clipPath.reset()
        clipPath.addRoundRect(rect, r, r, Path.Direction.CW)

        c.save()
        c.clipPath(clipPath)

        // rotating color wash while awake
        if (prefs.b("colorPulse") && (e > 0.01f || b > 0.01f) && stateBgMode() != 1) {
            drawAurora(c, curW, curH)
        }

        val keys = boardKeys()
        val key = when {
            keys.isEmpty() -> ""
            state == State.WIDE -> "board"
            else -> keys[boardIndex.coerceIn(0, keys.size - 1)]
        }
        if (keys.isNotEmpty()) {
            // compact layer
            val ac = (1f - e * 2.5f).coerceIn(0f, 1f)
            if (ac > 0.01f) {
                val l = c.saveLayerAlpha(0f, 0f, curW, curH, (ac * 255).toInt())
                c.translate((curW - compW) / 2f, 0f)
                drawCompact(c, key)
                c.restoreToCount(l)
            }
            // expanded card layer
            val ae = ((e - 0.4f) / 0.6f).coerceIn(0f, 1f) * (1f - b)
            if (ae > 0.01f) {
                val l = c.saveLayerAlpha(0f, 0f, curW, curH, (ae * 255).toInt())
                val s = 0.9f + 0.1f * ae
                c.translate((curW - expW) / 2f, 0f)
                c.scale(s, s, expW / 2f, 0f)
                drawExpanded(c, key)
                c.restoreToCount(l)
            }
            // wide info panel
            if (b > 0.01f) {
                val l = c.saveLayerAlpha(0f, 0f, curW, curH, (b * 255).toInt())
                val s = 0.92f + 0.08f * b
                c.translate((curW - wideW) / 2f, 0f)
                c.scale(s, s, wideW / 2f, 0f)
                drawWide(c)
                c.restoreToCount(l)
            }
        } else if (hintFlash > 0f && prefs.b("idleHint")) {
            // sleeping pill: show a subtle hint
            val a = min(1f, hintFlash) * 0.6f
            val p = IslandGfx.paint(baseH * 0.34f, Palette.withAlpha(Color.WHITE, a), false, Paint.Align.CENTER)
            c.drawText("•  •  •", curW / 2f, curH / 2f + baseH * 0.11f, p)
        }

        // tap ripple
        if (ripA > 0f) {
            ripplePaint.color = Palette.withAlpha(Palette.opaque(Palette.pick(palette, 0)), ripA * 0.35f)
            c.drawCircle(ripX, ripY, ripR, ripplePaint)
        }

        // particles (confetti)
        if (!fx.isEmpty()) fx.draw(c, palette, unit, curW, curH)

        // glowing border once awake
        val awake = max(e, b)
        if (awake > 0.01f && prefs.b("glowBorder")) drawGlowBorder(c, curW, curH, r, awake)

        c.restore() // clip
        c.restore() // transform
    }

    private fun drawAurora(c: Canvas, curW: Float, curH: Float) {
        val cur = blendPalette(paletteFrom, paletteTo, paletteBlend)
        if (auroraShader == null || auroraPalette !== cur) {
            val colors = IntArray(cur.size)
            for (i in cur.indices) colors[i] = Palette.withAlpha(cur[i], 0.32f)
            auroraRect.set(0f, -curH * 2f, curW, curH * 2.5f)
            auroraShader = LinearGradient(-curW * 0.4f, 0f, curW * 1.4f, curH, colors, null, Shader.TileMode.MIRROR)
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

    // ---- compact -------------------------------------------------------------------------

    private fun drawCompact(c: Canvas, key: String) {
        val wing = (compW - baseW) / 2f
        val artS = baseH * 0.62f
        when (key) {
            "timer" -> {
                drawPillGlyph(c, wing / 2f, baseH / 2f, baseH * 0.46f, true)
                if (prefs.b("eq")) drawPulse(c, compW - wing + (wing - baseH * 0.48f) / 2f, baseH / 2f, baseH * 0.48f, activeTimer?.finished() != true)
            }
            "notice" -> {
                drawPillGlyph(c, wing / 2f, baseH / 2f, baseH * 0.46f, false)
                if (prefs.b("eq")) drawBars(c, compW - wing + (wing - baseH * 0.4f) / 2f, baseH / 2f, baseH * 0.4f, baseH * 0.4f, false)
            }
            else -> {
                drawArtCrossfade(c, (wing - artS) / 2f, (baseH - artS) / 2f, artS, artS * 0.28f)
                if (prefs.b("eq")) drawBars(c, compW - wing + (wing - baseH * 0.4f) / 2f, baseH / 2f, baseH * 0.4f, baseH * 0.4f, active?.playing == true)
                // tiny playing dot on the left wing
                if (active?.playing == true) {
                    dotPaint.color = Palette.opaque(Palette.pick(palette, 0))
                    c.drawCircle(wing * 0.18f, baseH * 0.5f, baseH * 0.07f, dotPaint)
                }
            }
        }
    }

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
            IslandGfx.bellPath(iconPath, cx, cy, size)
            c.drawPath(iconPath, dotPaint)
        }
    }

    private fun drawPulse(c: Canvas, x: Float, cy: Float, w: Float, active: Boolean) {
        val col = Palette.opaque(Palette.pick(palette, 0))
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

    // ---- expanded -------------------------------------------------------------------------

    private fun drawExpanded(c: Canvas, key: String) {
        when (key) {
            "timer" -> drawTimerExpanded(c)
            "notice" -> drawNoticeExpanded(c)
            else -> drawMusicExpanded(c)
        }
    }

    private fun drawMusicExpanded(c: Canvas) {
        val t = active ?: return
        val m = mg
        // wave ribbon behind the header
        if (prefs.b("waves") && t.playing) {
            WaveFx.draw(c, 0f, 0f, expW, artE + m * 2, (System.nanoTime() / 1_000_000_000.0).toFloat(), palette, unit, 0.7f)
        }
        drawExpandedArt(c, m, m, artE)

        val tx = m + artE + 14 * unit
        val eqW = 24 * unit
        val showEq = prefs.b("eq")
        val showFav = true
        val maxW = expW - tx - m - (if (showEq) eqW + 8 * unit else 0f) - 10 * unit

        // title (marquee when long)
        val titleP = IslandGfx.paint(17 * unit, Color.WHITE, true)
        val artistP = IslandGfx.paint(14.5f * unit, 0xFFB0B0B8.toInt(), false)
        val titleY = m + 24 * unit
        val artistY = m + 44 * unit
        if (longTitle() && prefs.b("marquee") && prefs.i("marquee") == 1) {
            c.save()
            c.clipRect(tx, titleY - 18 * unit, tx + maxW, titleY + 6 * unit)
            val tw = titleP.measureText(t.title)
            val gap = 48 * unit
            marquee -= 0.6f * unit
            if (marquee < -(tw + gap)) marquee = 0f
            c.drawText(t.title, tx + marquee, titleY, titleP)
            c.drawText(t.title, tx + marquee + tw + gap, titleY, titleP)
            c.restore()
        } else {
            val title = TextUtils.ellipsize(t.title.ifEmpty { "Unknown" }, titleP, maxW, TextUtils.TruncateAt.END).toString()
            c.drawText(title, tx, titleY, titleP)
        }
        val artist = TextUtils.ellipsize(t.artist.ifEmpty { "—" }, artistP, maxW, TextUtils.TruncateAt.END).toString()
        c.drawText(artist, tx, artistY, artistP)

        if (showEq) {
            drawBars(c, expW - m - eqW, m + 24 * unit, eqW, 22 * unit, t.playing)
        }

        // progress bar with thumb
        val dur = t.durationMs
        val pos = positionProvider()
        val frac = when {
            seekFrac >= 0f -> seekFrac
            dur > 0 -> (pos.toFloat() / dur).coerceIn(0f, 1f)
            else -> 0f
        }
        val bh = 5 * unit
        val by = barY
        rect.set(m, by - bh / 2, expW - m - 42 * unit, by + bh / 2)
        c.drawRoundRect(rect, bh / 2, bh / 2, barBg)
        rect.right = m + (expW - 2 * m - 42 * unit) * frac
        if (rect.right > rect.left) {
            c.drawRoundRect(rect, bh / 2, bh / 2, barFg)
            thumbPaint.color = Palette.opaque(Palette.pick(palette, 0))
            val txp = max(m, rect.right)
            c.drawCircle(txp, by, (if (dragSeek) 9f else 6f) * unit, thumbPaint)
        }
        if (dur > 0) {
            val tp = IslandGfx.paint(11 * unit, 0xFF8E8E93.toInt(), true)
            tp.textAlign = Paint.Align.LEFT
            c.drawText(fmt((frac * dur).toLong()), m, by + 20 * unit, tp)
            tp.textAlign = Paint.Align.RIGHT
            c.drawText(fmt(dur), expW - m, by + 20 * unit, tp)
        }

        // heart (favorite) button on the right end of the progress row
        val hcx = favX
        val hcy = favY + 2 * unit
        IslandGfx.heartPath(iconPath, hcx, hcy, 13 * unit * heartPop)
        if (favOn) {
            iconP.color = 0xFFFF3B5C.toInt()
            c.drawPath(iconPath, iconP)
        } else {
            strokeP.color = 0xFF8E8E93.toInt()
            strokeP.strokeWidth = 2 * unit
            c.drawPath(iconPath, strokeP)
        }
        iconP.color = Color.WHITE

        // transport controls
        drawForward(c, ctrlX(0), ctrlY, 26 * unit, -1, scaleFor(0))
        if (t.playing) drawPause(c, ctrlX(1), ctrlY, 34 * unit, scaleFor(1))
        else drawPlay(c, ctrlX(1), ctrlY, 34 * unit, scaleFor(1))
        drawForward(c, ctrlX(2), ctrlY, 26 * unit, 1, scaleFor(2))

        // "copied" flash
        if (copyFlash > 0f) {
            val p = IslandGfx.paint(12 * unit, Palette.opaque(Palette.pick(palette, 0)), true, Paint.Align.CENTER)
            p.alpha = (min(1f, copyFlash * 1.5f) * 255).toInt()
            c.drawText("copied to clipboard", expW / 2f, expH - 6 * unit, p)
            p.alpha = 255
        }
    }

    /** Album art with crossfade between tracks and a spinning vinyl when playing (expanded). */
    private fun drawExpandedArt(c: Canvas, x: Float, y: Float, size: Float) {
        val spin = prefs.b("vinylSpin") && active?.playing == true && !prefs.b("calmMotion")
        val a = lastArt
        val sh = artShader
        if (a != null && sh != null) {
            if (spin && artBlend >= 1f) {
                vinyl += 1.15f
                val cx = x + size / 2f
                val cy = y + size / 2f
                c.save()
                // round vinyl clip
                clipPath.reset()
                clipPath.addCircle(cx, cy, size * 0.42f, Path.Direction.CW)
                c.clipPath(clipPath)
                c.translate(cx, cy)
                c.rotate(vinyl)
                c.translate(-cx, -cy)
                drawArtAt(c, sh, a, x, y, size, size * 0.42f)
                c.restore()
                // center hole
                dotPaint.color = 0xFF0D0D0F.toInt()
                c.drawCircle(cx, cy, size * 0.09f, dotPaint)
                dotPaint.color = Palette.opaque(Palette.pick(palette, 0))
                c.drawCircle(cx, cy, size * 0.045f, dotPaint)
            } else {
                drawArtAt(c, sh, a, x, y, size, 13 * unit)
                // crossfade previous cover on top while fading out
                val prev = prevArt
                if (artBlend < 1f && prev != null && prev !== a) {
                    val prevShader = BitmapShader(prev, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    val s = max(size / prev.width, size / prev.height)
                    mtx.reset()
                    mtx.setScale(s, s)
                    mtx.postTranslate(x + (size - prev.width * s) / 2f, y + (size - prev.height * s) / 2f)
                    prevShader.setLocalMatrix(mtx)
                    artPaint.shader = prevShader
                    artPaint.alpha = ((1f - artBlend) * 255).toInt()
                    c.drawRoundRect(x, y, x + size, y + size, 13 * unit, 13 * unit, artPaint)
                    artPaint.alpha = 255
                }
            }
        } else {
            // placeholder with shimmer
            rect.set(x, y, x + size, y + size)
            cardBg.color = 0xFF2C2C31.toInt()
            c.drawRoundRect(rect, 13 * unit, 13 * unit, cardBg)
            if (!prefs.b("calmMotion")) {
                val t = (System.nanoTime() / 1_000_000_000.0) % 1.6 / 1.6
                val sx = x - size + t.toFloat() * size * 2f
                c.save()
                clipPath.reset()
                clipPath.addRoundRect(rect, 13 * unit, 13 * unit, Path.Direction.CW)
                c.clipPath(clipPath)
                val g = LinearGradient(sx, y, sx + size * 0.5f, y + size, intArrayOf(0x00FFFFFF, 0x22FFFFFF, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                p.shader = g
                c.drawRect(x, y, x + size, y + size, p)
                c.restore()
            }
            noteP.textSize = size * 0.42f
            noteP.color = 0x99FFFFFF.toInt()
            c.drawText("♪", x + size / 2f, y + size * 0.66f, noteP)
        }
    }

    private fun drawArtAt(c: Canvas, sh: BitmapShader, a: Bitmap, x: Float, y: Float, size: Float, radius: Float) {
        val s = max(size / a.width, size / a.height)
        mtx.reset()
        mtx.setScale(s, s)
        mtx.postTranslate(x + (size - a.width * s) / 2f, y + (size - a.height * s) / 2f)
        sh.setLocalMatrix(mtx)
        artPaint.shader = sh
        artPaint.alpha = 255
        c.drawRoundRect(x, y, x + size, y + size, radius, radius, artPaint)
    }

    private fun drawArtCrossfade(c: Canvas, x: Float, y: Float, size: Float, radius: Float) {
        val sh = artShader
        val a = lastArt
        if (sh != null && a != null) {
            drawArtAt(c, sh, a, x, y, size, radius)
            val prev = prevArt
            if (artBlend < 1f && prev != null && prev !== a) {
                val prevShader = BitmapShader(prev, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                val s = max(size / prev.width, size / prev.height)
                mtx.reset()
                mtx.setScale(s, s)
                mtx.postTranslate(x + (size - prev.width * s) / 2f, y + (size - prev.height * s) / 2f)
                prevShader.setLocalMatrix(mtx)
                artPaint.shader = prevShader
                artPaint.alpha = ((1f - artBlend) * 255).toInt().coerceIn(0, 255)
                c.drawRoundRect(x, y, x + size, y + size, radius, radius, artPaint)
                artPaint.alpha = 255
            }
        } else {
            artPaint.shader = null
            artPaint.color = 0xFF2C2C31.toInt()
            c.drawRoundRect(x, y, x + size, y + size, radius, radius, artPaint)
            noteP.textSize = size * 0.5f
            noteP.color = 0x99FFFFFF.toInt()
            c.drawText("♪", x + size / 2f, y + size * 0.68f, noteP)
        }
        artPaint.color = Color.WHITE
    }

    private fun drawTimerExpanded(c: Canvas) {
        val tm = activeTimer ?: return
        val m = mg
        val col = Palette.opaque(Palette.pick(palette, 0))
        val col2 = Palette.opaque(Palette.pick(palette, 1))
        val label = IslandGfx.paint(10.5f * unit, Palette.withAlpha(col, 0.95f), true, Paint.Align.CENTER)
        label.letterSpacing = 0.12f
        c.drawText((tm.appLabel + "  ·  " + if (tm.countDown) "TIMER" else "STOPWATCH").uppercase(), expW / 2f, m + 14 * unit, label)

        // ring on the left
        val ringR = 17 * unit
        val ringX = m + ringR
        val ringY = m + 52 * unit
        strokeP.color = 0x33FFFFFF
        strokeP.strokeWidth = 4 * unit
        c.drawCircle(ringX, ringY, ringR, strokeP)
        val fracRing = if (tm.countDown) {
            val total = (tm.endAt - tm.baseMs).coerceAtLeast(1L)
            (tm.remainingMs().toFloat() / total).coerceIn(0f, 1f)
        } else {
            ((System.nanoTime() / 1_000_000_000.0) % 60.0 / 60.0).toFloat()
        }
        strokeP.color = if (tm.finished()) 0xFFFF453A.toInt() else col
        rect.set(ringX - ringR, ringY - ringR, ringX + ringR, ringY + ringR)
        c.drawArc(rect, -90f, 360f * fracRing, false, strokeP)
        // ring hand
        val ang = Math.toRadians(-90.0 + 360.0 * fracRing)
        c.drawLine(ringX, ringY, ringX + (cos(ang) * ringR * 0.7f).toFloat(), ringY + (sin(ang) * ringR * 0.7f).toFloat(), strokeP)

        // big monospaced clock
        val mono = TextPaint(Paint.ANTI_ALIAS_FLAG)
        mono.typeface = Typeface.create("monospace", Typeface.BOLD)
        mono.textAlign = Paint.Align.CENTER
        mono.textSize = 46 * unit
        mono.color = if (tm.finished()) 0xFFFF453A.toInt() else Color.WHITE
        c.drawText(fmtTimer(tm.elapsedMs()), expW / 2f + ringR * 0.5f, m + 72 * unit, mono)

        // linear progress for countdowns / sweeping bar for stopwatches
        val bw = expW - 2 * m
        val by = m + 100 * unit
        val bh = 6 * unit
        rect.set(m, by - bh / 2, expW - m, by + bh / 2)
        c.drawRoundRect(rect, bh / 2, bh / 2, barBg)
        val frac = if (tm.countDown) {
            val total = (tm.endAt - tm.baseMs).coerceAtLeast(1L)
            (tm.remainingMs().toFloat() / total).coerceIn(0f, 1f)
        } else {
            ((System.nanoTime() / 1_000_000_000.0) % 3.0 / 3.0).toFloat()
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

        val hint = if (tm.countDown) "ends at " + clock(tm.endAt) else "tap for the info board"
        val hp = IslandGfx.paint(12 * unit, Palette.withAlpha(col2, 0.9f), true, Paint.Align.CENTER)
        c.drawText(hint, expW / 2f, m + 138 * unit, hp)
    }

    private fun drawNoticeExpanded(c: Canvas) {
        val n = activeNotice ?: return
        val m = mg
        val col = Palette.opaque(Palette.pick(palette, 0))
        IslandGfx.drawBadge(c, m, m, 44 * unit, 13 * unit, col, initial(n.appLabel), IslandGfx.paint(20 * unit, col, true))

        val label = IslandGfx.paint(10.5f * unit, Palette.withAlpha(col, 0.95f), true)
        label.letterSpacing = 0.1f
        c.drawText(n.appLabel.uppercase(), m + 56 * unit, m + 16 * unit, label)
        val titleP = IslandGfx.paint(16.5f * unit, Color.WHITE, true)
        val maxW = expW - m - (m + 56 * unit)
        c.drawText(TextUtils.ellipsize(n.title.ifEmpty { n.appLabel }, titleP, maxW, TextUtils.TruncateAt.END).toString(), m + 56 * unit, m + 37 * unit, titleP)

        val bodyP = IslandGfx.paint(14 * unit, 0xFFB0B0B8.toInt(), false)
        val lines = wrap(n.text, bodyP, expW - 2 * m, 2)
        var y = m + 82 * unit
        for (line in lines) {
            c.drawText(line, m, y, bodyP)
            y += 22 * unit
        }
        val timeP = IslandGfx.paint(11.5f * unit, 0xFF8E8E93.toInt(), true)
        c.drawText("tap to open  ·  " + fmtAgo(n.whenMs), m, y + 12 * unit, timeP)
    }

    // ---- wide info board ----------------------------------------------------------------

    private fun drawWide(c: Canvas) {
        wideHits.clear()
        val m = 16 * unit
        // header: label + clock + battery
        val label = IslandGfx.paint(10.5f * unit, 0xFF8E8E93.toInt(), true)
        label.letterSpacing = 0.12f
        c.drawText("LIQUID ISLAND", m, m + 12 * unit, label)

        val clockTxt = clock(System.currentTimeMillis())
        val clockP = IslandGfx.paint(13 * unit, Color.WHITE, true, Paint.Align.RIGHT)
        c.drawText(clockTxt, wideW - m - 44 * unit, m + 12 * unit, clockP)
        drawBattery(c, wideW - m - 32 * unit, m + 1 * unit, 32 * unit, 14 * unit)

        // now playing card
        var y = m + 24 * unit
        val t = active
        val cardH = 88 * unit
        rect.set(m, y, wideW - m, y + cardH)
        cardBg.color = 0x16FFFFFF
        c.drawRoundRect(rect, 18 * unit, 18 * unit, cardBg)
        if (t != null && t.title.isNotEmpty()) {
            // mini art
            val artS = 56 * unit
            drawArtCrossfade(c, m + 14 * unit, y + 16 * unit, artS, 14 * unit)
            val tx = m + 14 * unit + artS + 12 * unit
            val titleP = IslandGfx.paint(15.5f * unit, Color.WHITE, true)
            val subP = IslandGfx.paint(12.5f * unit, 0xFFA8A8B0.toInt(), false)
            val maxW = wideW - tx - m - 78 * unit
            c.drawText(TextUtils.ellipsize(t.title.ifEmpty { "Unknown" }, titleP, maxW, TextUtils.TruncateAt.END).toString(), tx, y + 30 * unit, titleP)
            val sub = listOf(t.artist, t.album).filter { it.isNotEmpty() }.joinToString(" — ").ifEmpty { "—" }
            c.drawText(TextUtils.ellipsize(sub, subP, maxW, TextUtils.TruncateAt.END).toString(), tx, y + 49 * unit, subP)

            // progress
            val dur = t.durationMs
            val pos = positionProvider()
            val frac = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
            val bw = wideW - tx - m - 14 * unit
            rect.set(tx, y + 60 * unit, tx + bw, y + 64 * unit)
            c.drawRoundRect(rect, 2 * unit, 2 * unit, barBg)
            rect.right = tx + bw * frac
            if (rect.right > rect.left) c.drawRoundRect(rect, 2 * unit, 2 * unit, barFg)
            val tp = IslandGfx.paint(10 * unit, 0xFF8E8E93.toInt(), true)
            c.drawText(fmt((frac * dur).toLong()) + " / " + fmt(dur), tx, y + 78 * unit, tp)

            // action chips on the right: play/pause, heart
            val c1x = wideW - m - 58 * unit
            val c1y = y + 34 * unit
            dotPaint.color = 0x22FFFFFF
            c.drawCircle(c1x, c1y, 17 * unit, dotPaint)
            if (t.playing) drawPause(c, c1x, c1y, 15 * unit, 1f) else drawPlay(c, c1x, c1y, 15 * unit, 1f)
            iconP.color = Color.WHITE
            val c2x = wideW - m - 20 * unit
            IslandGfx.heartPath(iconPath, c2x, c1y, 10 * unit)
            if (favOn) { iconP.color = 0xFFFF3B5C.toInt(); c.drawPath(iconPath, iconP); iconP.color = Color.WHITE }
            else { strokeP.color = 0xFF9A9AA2.toInt(); strokeP.strokeWidth = 2 * unit; c.drawPath(iconPath, strokeP) }
            val copyP = IslandGfx.paint(10 * unit, 0xFFB8B8C0.toInt(), true, Paint.Align.CENTER)
            c.drawText("COPY", wideW - m - 40 * unit, y + 70 * unit, copyP)
            wideHits.add(Hit(c1x - 20 * unit, c1y - 20 * unit, c1x + 20 * unit, c1y + 20 * unit, "play", ""))
            wideHits.add(Hit(c2x - 18 * unit, c1y - 18 * unit, c2x + 18 * unit, c1y + 18 * unit, "fav", ""))
            wideHits.add(Hit(wideW - m - 70 * unit, y + 58 * unit, wideW - m - 6 * unit, y + 80 * unit, "copy", ""))
        } else {
            val p = IslandGfx.paint(14 * unit, 0xFF7A7A82.toInt(), false)
            c.drawText("Nothing playing right now", m + 18 * unit, y + 52 * unit, p)
        }
        y += cardH + 10 * unit

        // active timer strip
        val tm = activeTimer
        if (tm != null) {
            rect.set(m, y, wideW - m, y + 54 * unit)
            dotPaint.color = Palette.withAlpha(Palette.opaque(Palette.pick(tm.palette, 0)), 0.18f)
            c.drawRoundRect(rect, 16 * unit, 16 * unit, dotPaint)
            val tc = Palette.opaque(Palette.pick(tm.palette, 0))
            strokeP.color = tc
            strokeP.strokeWidth = 2.6f * unit
            c.drawCircle(m + 26 * unit, y + 27 * unit, 9 * unit, strokeP)
            c.drawLine(m + 26 * unit, y + 27 * unit, m + 26 * unit, y + 22 * unit, strokeP)
            c.drawLine(m + 26 * unit, y + 27 * unit, m + 30 * unit, y + 29 * unit, strokeP)
            val lbl = IslandGfx.paint(10 * unit, tc, true)
            c.drawText(if (tm.countDown) "TIMER" else "STOPWATCH", m + 46 * unit, y + 20 * unit, lbl)
            val mono = TextPaint(Paint.ANTI_ALIAS_FLAG)
            mono.typeface = Typeface.create("monospace", Typeface.BOLD)
            mono.textSize = 23 * unit
            mono.color = Color.WHITE
            c.drawText(fmtTimer(tm.elapsedMs()), m + 46 * unit, y + 44 * unit, mono)
            val ap = IslandGfx.paint(11 * unit, 0xFF8E8E93.toInt(), true, Paint.Align.RIGHT)
            c.drawText(tm.appLabel, wideW - m - 14 * unit, y + 30 * unit, ap)
            y += 62 * unit
        }

        // notifications
        val list = snapshotNotices()
        val maxY = wideH - m - 30 * unit
        if (list.isNotEmpty() && y + 44 * unit < maxY) {
            val hdr = IslandGfx.paint(10 * unit, 0xFF7A7A82.toInt(), true)
            hdr.letterSpacing = 0.1f
            c.drawText("LATEST NOTIFICATIONS", m, y + 10 * unit, hdr)
            y += 18 * unit
            var drawn = 0
            for (i in list.indices.reversed()) {
                if (drawn >= 2 || y + 44 * unit > maxY) break
                val nn = list[i]
                rect.set(m, y, wideW - m, y + 44 * unit)
                cardBg.color = 0x12FFFFFF
                c.drawRoundRect(rect, 14 * unit, 14 * unit, cardBg)
                val nc = Palette.opaque(Palette.pick(nn.palette, 0))
                IslandGfx.drawBadge(c, m + 8 * unit, y + 8 * unit, 28 * unit, 9 * unit, nc, initial(nn.appLabel), IslandGfx.paint(13 * unit, nc, true))
                val tw2 = wideW - (m + 46 * unit) - (m + 10 * unit)
                val ttp = IslandGfx.paint(13 * unit, Color.WHITE, true)
                c.drawText(TextUtils.ellipsize(nn.title.ifEmpty { nn.appLabel }, ttp, tw2, TextUtils.TruncateAt.END).toString(), m + 46 * unit, y + 18 * unit, ttp)
                val stp = IslandGfx.paint(11.5f * unit, 0xFFA0A0A8.toInt(), false)
                c.drawText(TextUtils.ellipsize(nn.text.ifEmpty { " " }, stp, tw2, TextUtils.TruncateAt.END).toString(), m + 46 * unit, y + 35 * unit, stp)
                wideHits.add(Hit(m, y, wideW - m, y + 44 * unit, "app", nn.pkg))
                y += 50 * unit
                drawn++
            }
        }

        // app icon grid at the bottom
        val apps = appGridPackages()
        if (apps.isNotEmpty()) {
            val rowY = wideH - m - 26 * unit
            val hdr = IslandGfx.paint(10 * unit, 0xFF7A7A82.toInt(), true)
            c.drawText("APPS", m, rowY - 8 * unit, hdr)
            var ax = m
            for (pkg in apps) {
                val bmp = IslandGfx.appIcon(context, pkg)
                rect.set(ax, rowY, ax + 22 * unit, rowY + 22 * unit)
                if (bmp != null) {
                    val sh = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    mtx.reset()
                    val s = max(rect.width() / bmp.width, rect.height() / bmp.height)
                    mtx.setScale(s, s)
                    mtx.postTranslate(rect.left, rect.top)
                    sh.setLocalMatrix(mtx)
                    artPaint.shader = sh
                    artPaint.alpha = 255
                    c.drawRoundRect(rect, 6 * unit, 6 * unit, artPaint)
                    artPaint.shader = null
                } else {
                    IslandGfx.drawBadge(c, ax, rowY, 22 * unit, 6 * unit, Palette.pick(palette, 0), initial(pkg.substringAfterLast('.')), IslandGfx.paint(11 * unit, Palette.pick(palette, 0), true))
                }
                wideHits.add(Hit(ax - 3 * unit, rowY - 3 * unit, ax + 25 * unit, rowY + 25 * unit, "app", pkg))
                ax += 28 * unit
                if (ax > wideW - m - 20 * unit) break
            }
            // hint on the right
            val hint = IslandGfx.paint(10 * unit, 0xFF6E6E76.toInt(), true, Paint.Align.RIGHT)
            c.drawText(if (copyFlash > 0f) "copied!" else "swipe ⇆ cards", wideW - m, rowY + 16 * unit, hint)
        }
    }

    private fun appGridPackages(): List<String> {
        val out = ArrayList<String>()
        for (p in AppMatcher.PRESETS) {
            if (prefs.b(AppMatcher.key(p.pkg)) && out.size < 7) out.add(p.pkg)
        }
        return out
    }

    private fun drawBattery(c: Canvas, x: Float, y: Float, w: Float, h: Float) {
        val lvl = batteryLevel
        strokeP.color = 0xFFA8A8B0.toInt()
        strokeP.strokeWidth = 1.6f * unit
        rect.set(x, y, x + w - 3 * unit, y + h)
        c.drawRoundRect(rect, 4 * unit, 4 * unit, strokeP)
        // nub
        dotPaint.color = 0xFFA8A8B0.toInt()
        c.drawRoundRect(x + w - 3 * unit, y + h * 0.3f, x + w, y + h * 0.7f, 1.5f * unit, 1.5f * unit, dotPaint)
        if (lvl >= 0) {
            val f = (lvl / 100f).coerceIn(0f, 1f)
            dotPaint.color = when {
                charging -> 0xFF30D158.toInt()
                lvl <= 15 -> 0xFFFF453A.toInt()
                lvl <= 35 -> 0xFFFFB340.toInt()
                else -> Palette.opaque(Palette.pick(palette, 0))
            }
            rect.set(x + 2 * unit, y + 2 * unit, x + 2 * unit + (w - 7 * unit) * f, y + h - 2 * unit)
            if (rect.width() > 1f) c.drawRoundRect(rect, 2.5f * unit, 2.5f * unit, dotPaint)
        }
        if (charging) {
            // little bolt
            iconP.color = 0xAAFFFFFF.toInt()
            iconPath.reset()
            val cx = x + (w - 3 * unit) / 2f
            val cy = y + h / 2f
            iconPath.moveTo(cx + 2 * unit, cy - 5 * unit)
            iconPath.lineTo(cx - 3 * unit, cy + 0.5f * unit)
            iconPath.lineTo(cx, cy + 0.5f * unit)
            iconPath.lineTo(cx - 2 * unit, cy + 5 * unit)
            iconPath.lineTo(cx + 3 * unit, cy - 1 * unit)
            iconPath.lineTo(cx, cy - 1 * unit)
            iconPath.close()
            c.drawPath(iconPath, iconP)
            iconP.color = Color.WHITE
        }
    }

    private fun snapshotNotices(): List<Notice> {
        val n = noticesProvider()
        val tm = activeTimer
        return if (tm != null) n.filter { it.pkg != tm.pkg } else n
    }

    // ---- helpers ------------------------------------------------------------------------

    private fun initial(label: String): String {
        if (label.isEmpty()) return "?"
        return label.trim().substring(0, 1).uppercase()
    }

    private fun scaleFor(i: Int) = if (pressedBtn == i) sBtn[i].value else 1f

    private fun drawBars(c: Canvas, x: Float, cy: Float, w: Float, h: Float, playing: Boolean) {
        val base = Palette.opaque(Palette.pick(palette, 0))
        val style = prefs.i("eqStyle")
        val t = System.nanoTime() / 1_000_000_000.0
        val n = when (style) { 1 -> 14; 2 -> 5; 3 -> 3; else -> 4 }
        if (n > 6) {
            // line spectrum
            val bw = w / n
            for (i in 0 until n) {
                val f = if (playing) (0.25 + 0.75 * abs(sin(t * (2.2 + i * 0.27) + i * 0.8))).toFloat() else 0.15f
                val bh = h * f
                val left = x + i * bw + bw * 0.2f
                eqPaint.color = mixColor(base, Palette.opaque(Palette.pick(palette, i % 4 + 1)), i / (n - 1f))
                c.drawRoundRect(left, cy - bh / 2, left + bw * 0.6f, cy + bh / 2, bw * 0.3f, bw * 0.3f, eqPaint)
            }
            return
        }
        val bw = w / (n * 2 - 1)
        for (i in 0 until n) {
            val f = if (playing) (0.3 + 0.7 * abs(sin(t * (2.1 + i * 0.9) + i * 1.7))).toFloat() else 0.22f
            val bh = h * f
            val left = x + i * 2 * bw
            if (style == 2 || style == 3) {
                eqPaint.color = Palette.opaque(Palette.pick(palette, i + 1))
                c.drawCircle(left + bw / 2, cy, bw / 2 * (0.5f + 0.5f * f), eqPaint)
            } else {
                eqPaint.color = mixColor(base, Palette.opaque(Palette.pick(palette, i + 1)), i / 3f)
                c.drawRoundRect(left, cy - bh / 2, left + bw, cy + bh / 2, bw / 2, bw / 2, eqPaint)
            }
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

    // ---- actions ------------------------------------------------------------------------

    private fun doCopy() {
        val t = active ?: return
        try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("Liquid Island", t.title + " — " + t.artist))
            copyFlash = 1.6f
            haptic()
            startTicker()
        } catch (e: Exception) {
        }
    }

    private fun toggleFav() {
        val t = active ?: return
        favOn = !favOn
        heartPop = 1.5f
        listener?.onFavorite(t.key(), favOn)
        haptic()
        startTicker()
    }

    private fun haptic() {
        if (prefs.b("haptics")) {
            try {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            } catch (e: Exception) {
            }
        }
    }

    /** Returns true when the tap hit an interactive element on the wide board. */
    private fun handleWideTap(wx: Float, ly: Float): Boolean {
        for (h in wideHits) {
            if (wx >= h.l && wx <= h.r && ly >= h.t && ly <= h.b) {
                when (h.action) {
                    "play" -> listener?.onPlayPause()
                    "fav" -> toggleFav()
                    "copy" -> doCopy()
                    "app" -> listener?.onOpenPkg(h.pkg)
                }
                haptic()
                return true
            }
        }
        return false
    }

    // ---- touch ---------------------------------------------------------------------------

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val lx = ev.x - pad
        val ly = ev.y - pad
        val ex = lx - (sW.value - expW) / 2f
        val wx = lx - (sW.value - wideW) / 2f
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
                downAction = -1
                if (state == State.EXPANDED && activeKey() == "music" && active != null) {
                    downBtn = hitButton(ex, ly)
                    if (downBtn < 0 && abs(ly - barY) <= 20 * unit && ex >= mg && ex <= expW - mg - 42 * unit) {
                        dragSeek = true
                        seekFrac = ((ex - mg) / (expW - 2 * mg - 42 * unit)).coerceIn(0f, 1f)
                    }
                }
                if (state == State.WIDE) {
                    // quick actions: play/pause + heart + copy
                    val t = active
                    if (t != null) {
                        val cardTop = 16 * unit + 24 * unit
                        val c1x = wideW - 16 * unit - 58 * unit
                        val c1y = cardTop + 34 * unit
                        val c2x = wideW - 16 * unit - 20 * unit
                        if (abs(wx - c1x) <= 22 * unit && abs(ly - c1y) <= 22 * unit) downAction = 0
                        else if (abs(wx - c2x) <= 22 * unit && abs(ly - c1y) <= 22 * unit) downAction = 1
                        else if (abs(wx - (wideW - 56 * unit)) <= 26 * unit && abs(ly - (cardTop + 70 * unit)) <= 16 * unit) downAction = 2
                    }
                }
                if (downBtn >= 0) {
                    pressedBtn = downBtn
                    sBtn[downBtn].stiffness = 900f; sBtn[downBtn].damping = 0.9f
                    sBtn[downBtn].animateTo(0.8f)
                } else if (downAction < 0 && !dragSeek && prefs.b("tapAnim")) {
                    sPress.stiffness = 900f; sPress.damping = 0.9f
                    sPress.animateTo(0.95f)
                }
                postDelayed(longPress, 450)
                startTicker()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragSeek) {
                    seekFrac = ((ex - mg) / (expW - 2 * mg - 42 * unit)).coerceIn(0f, 1f)
                    invalidate()
                } else if (!moved && (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop)) {
                    moved = true
                    removeCallbacks(longPress)
                    if (prefs.b("drag") && downBtn < 0 && downAction < 0) {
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
                for (b in sBtn) { b.stiffness = 520f; b.damping = 0.45f; b.animateTo(1f) }
                if (ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                    seekFrac = -1f
                    dragDx = 0f
                    dragDy = 0f
                    dragging = false
                    return true
                }
                val dx = ev.x - downX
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
                    // long press handled open-app
                } else if (downAction >= 0) {
                    when (downAction) {
                        0 -> listener?.onPlayPause()
                        1 -> toggleFav()
                        2 -> doCopy()
                    }
                    haptic()
                } else if (downBtn >= 0) {
                    val hit = hitButton(ex, ly)
                    if (hit == downBtn) {
                        when (downBtn) {
                            0 -> listener?.onPrev()
                            1 -> listener?.onPlayPause()
                            2 -> listener?.onNext()
                            3 -> toggleFav()
                        }
                        haptic()
                    }
                } else if (!moved) {
                    // ripple at the touch point
                    if (prefs.b("ripple") && !prefs.b("calmMotion")) {
                        ripX = lx
                        ripY = ly
                        ripR = 0f
                        ripA = 1f
                        startTicker()
                    }
                    val now = SystemClock.uptimeMillis()
                    if (state == State.COMPACT && now - lastTapAt < 280L) {
                        // double tap in compact = play/pause
                        listener?.onPlayPause()
                        haptic()
                        lastTapAt = 0L
                    } else {
                        lastTapAt = now
                        onTap(lx, ly)
                    }
                } else {
                    // swipe gestures
                    if (abs(dx) > abs(dy) * 1.3f && abs(dx) > slop * 3) {
                        if (state == State.WIDE) {
                            // switch info board card / cycle
                            val keys = boardKeys()
                            if (keys.size > 1) {
                                boardIndex = (boardIndex + (if (dx < 0) 1 else keys.size - 1)) % keys.size
                                applyPaletteForCard()
                                haptic()
                                startTicker()
                            }
                        } else if (state == State.EXPANDED && activeKey() == "music") {
                            if (dx < 0) listener?.onNext() else listener?.onPrev()
                            haptic()
                        }
                    } else if (dy < -slop * 2 && (state == State.EXPANDED || state == State.WIDE)) {
                        collapse()
                    } else if (dy > slop * 2) {
                        if (state == State.COMPACT) expand()
                        else if (state == State.IDLE) { /* nothing */ }
                    }
                }
                return true
            }
        }
        return true
    }

    private fun onTap(lx: Float, ly: Float) {
        when (state) {
            State.COMPACT -> expand()
            State.EXPANDED -> {
                if (activeKey() == "notice") {
                    activeNotice?.let { listener?.onOpenPkg(it.pkg) }
                    collapse()
                } else if (activeKey() == "timer" && activeTimer != null) {
                    expandWide()
                } else {
                    expandWide()
                }
            }
            State.WIDE -> {
                val wx = lx - (sW.value - wideW) / 2f
                if (!handleWideTap(wx, ly)) collapse()
            }
            State.IDLE -> {
                sW.animateTo(baseW * 1.15f)
                postDelayed({ applyState(true) }, 140)
            }
        }
        haptic()
        startTicker()
    }
}
