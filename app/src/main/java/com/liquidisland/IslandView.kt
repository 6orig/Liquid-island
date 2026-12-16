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
import android.graphics.RectF
import android.graphics.Shader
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
 * M Island — the floating island itself.
 *
 * Calm by design. The body is always pure black; the only colour is a small
 * gradient at the bottom edge taken from the song's cover (or from Material
 * You when selected in the settings). Tapping gives a gentle bounce, holding
 * deepens the press a little, and expanding pops the cover art up with the
 * same spring.
 *
 *   IDLE (sleeping pill)
 *     -> COMPACT   (music: art + title + artist · timer · notice)
 *     -> EXPANDED  (music card: big art, text, progress, controls)
 *     -> WIDE      (info board: now playing, timer, notifications, apps)
 *
 * Two hard rules:
 *  - it can NEVER be moved by touch (position comes from the settings only), and
 *  - it never hides content behind the camera cutout (see [insetFor]).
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

    /** False while the screen is off (stops the animation loop). */
    var awake = true

    /** Camera cutout in screen pixels (0 when unknown). Filled in by the service. */
    var cameraLeft = 0
    var cameraRight = 0
    var cameraBottom = 0

    var state = State.IDLE
        private set
    var track: Track? = null
        private set

    var unit = 1f
        private set
    var pad = 0f
        private set

    // ---- configuration ---------------------------------------------------------------------
    private var baseW = 0f
    private var baseH = 0f
    private var compW = 0f
    private var expW = 0f
    private var expH = 0f
    private var wideW = 0f
    private var wideH = 0f
    private var corner = 0f

    /** Content scale: fonts and icons inside the island. 0.7 .. 1.3 */
    private val contentScale: Float
        get() = prefs.i("contentScale").coerceIn(70, 130) / 100f
    /** Content unit: dp unit for everything *inside* the pill/cards. */
    private val cu: Float
        get() = unit * contentScale

    // ---- animated values -------------------------------------------------------------------
    private val sW = Spring(380f, 0.78f)
    private val sH = Spring(380f, 0.78f)
    private val sE = Spring(320f, 1f)
    private val sB = Spring(320f, 1f)
    private val sPress = Spring(700f, 1f)
    private val sArt = Spring(420f, 0.52f)
    private val sBtn = Array(4) { Spring(900f, 0.9f) }
    private var pressedBtn = -1
    private var seekFrac = -1f
    private var marquee = 0f
    private var artBlend = 1f
    private var prevArt: Bitmap? = null

    // accent (the song colour or Material You colour)
    private var accentFrom = Color.WHITE
    private var accentTo = Color.WHITE
    private var accentBlend = 1f
    private var accent = Color.WHITE

    private var boardTimer = 0f
    private var boardIndex = 0
    private var copyFlash = 0f
    private var heartPop = 1f
    private var hintFlash = 0f
    private var autoOpenTime = 0f

    // ---- content ---------------------------------------------------------------------------
    private var active: Track? = null
    private var activeTimer: TimerCard? = null
    private var activeNotice: Notice? = null
    private var lastArt: Bitmap? = null
    private var artShader: BitmapShader? = null
    private var favOn = false

    private val fx = ParticleFx()
    private class Hit(val l: Float, val t: Float, val r: Float, val b: Float, val action: String, val pkg: String)
    private val wideHits = ArrayList<Hit>(12)

    // ---- reusable paints & shapes ----------------------------------------------------------
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val artPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
    private val barFg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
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
    private val cardBg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val monoP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("monospace", Typeface.BOLD) }
    private val softP = Paint(Paint.ANTI_ALIAS_FLAG)

    // bottom glow cache
    private var glowPaint: Paint? = null
    private var glowShader: LinearGradient? = null
    private var glowKey = ""

    private val rect = RectF()
    private val clipPath = Path()
    private val iconPath = Path()
    private val mtx = Matrix()

    // ---- touch state -------------------------------------------------------------------------
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var longFired = false
    private var pressHeld = false
    private var dragSeek = false
    private var downBtn = -1
    private var lastTapAt = 0L

    /** Deepens the press while the finger is held down ("it gets a little stronger"). */
    private val holdPress = Runnable {
        if (!moved && !longFired && !dragSeek && downBtn < 0) {
            pressHeld = true
            if (!prefs.b("calmMotion")) {
                sPress.stiffness = 480f
                sPress.damping = 1f
                sPress.animateTo(0.90f)
                startTicker()
            }
            hapticStrong()
        }
    }
    private val longPress = Runnable {
        if (!moved && !dragSeek && downBtn < 0) {
            longFired = true
            val t = active
            if (t != null) listener?.onOpenApp() else {
                activeTimer?.let { listener?.onOpenPkg(it.pkg) }
                activeNotice?.let { listener?.onOpenPkg(it.pkg) }
            }
        }
    }
    private val autoCollapse = Runnable { collapse() }
    private val clearSeek = Runnable { seekFrac = -1f }

    init {
        reload()
    }

    // ---- animation loop ---------------------------------------------------------------------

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
            any = sArt.step(dt) or any
            for (i in 0 until 3) {
                if (sBtn[i].step(dt)) any = true
            }
            if (accentBlend < 1f) {
                accentBlend = min(1f, accentBlend + dt * 1.8f)
                if (accentBlend >= 1f) glowKey = ""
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
            if (sW.value != prevW || sH.value != prevH) requestLayout()

            if (!fx.isEmpty() && fx.step(dt)) any = true

            // auto-collapse the expanded card after N seconds
            if ((state == State.EXPANDED || state == State.WIDE) && prefs.b("autoCollapse")) {
                autoOpenTime += dt
                if (autoOpenTime >= prefs.i("autoCollapseSecs").coerceIn(2, 60)) {
                    autoOpenTime = 0f
                    if (state == State.WIDE) collapseWideTo(State.EXPANDED) else collapse()
                }
            } else {
                autoOpenTime = 0f
            }

            // cycle cards when several are available
            val keys = boardKeys()
            if (keys.size > 1 && state != State.WIDE) {
                boardTimer += dt
                if (boardTimer >= 6f) {
                    boardTimer = 0f
                    boardIndex = (boardIndex + 1) % keys.size
                    applyAccentForCard()
                    any = true
                }
            }

            invalidate()

            val busy = any || sW.target != sW.value || sH.target != sH.value ||
                sE.target != sE.value || sB.target != sB.value || sArt.target != sArt.value ||
                sPress.target != sPress.value
            val musicAlive = active?.playing == true && state != State.IDLE
            val timerAlive = activeTimer != null && state != State.IDLE
            val marqueeAlive = longTitle() && prefs.b("marquee") && (state == State.EXPANDED || state == State.WIDE)
            if (awake && isAttachedToWindow && (busy || musicAlive || timerAlive || marqueeAlive || !fx.isEmpty() || copyFlash > 0f || hintFlash > 0f)) {
                postOnAnimation(this)
            } else {
                ticking = false
            }
        }
    }

    private fun longTitle(): Boolean {
        val t = active ?: return false
        return t.title.length > 16 || t.title.any { it.code > 0x2E80 }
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
        post { captureCamera() }
    }

    /**
     * Finds the camera cutout in window coordinates (falls back when the
     * service could not read it on Android 12). Only ever sets real values.
     */
    private fun captureCamera() {
        try {
            if (android.os.Build.VERSION.SDK_INT < 28) return
            val ins = rootWindowInsets ?: return
            val dc = ins.displayCutout ?: return
            val loc = IntArray(2)
            getLocationOnScreen(loc)
            val rect: android.graphics.Rect? = if (android.os.Build.VERSION.SDK_INT >= 29) {
                val r = dc.boundingRectTop
                if (r != null && !r.isEmpty) r else dc.boundingRects.firstOrNull()
            } else dc.boundingRects.firstOrNull()
            if (rect != null && !rect.isEmpty) {
                cameraLeft = loc[0] + rect.left
                cameraRight = loc[0] + rect.right
                cameraBottom = loc[1] + rect.bottom
            } else if (dc.safeInsetTop > 0) {
                // cutout exists but its rect is not exposed to this window:
                // assume a centred camera at the top of the display
                val dm = resources.displayMetrics
                val cx = dm.widthPixels / 2
                val half = (dm.widthPixels * 0.11f).toInt().coerceAtLeast((24 * unit).toInt())
                cameraLeft = cx - half
                cameraRight = cx + half
                cameraBottom = loc[1] + dc.safeInsetTop
            }
            // the camera inset may now apply: re-target the current state
            applyState(true)
        } catch (e: Exception) {
        }
    }

    override fun onDetachedFromWindow() {
        ticking = false
        removeCallbacks(tick)
        removeCallbacks(autoCollapse)
        removeCallbacks(longPress)
        removeCallbacks(holdPress)
        removeCallbacks(clearSeek)
        super.onDetachedFromWindow()
    }

    // ---- configuration -----------------------------------------------------------------------

    fun reload() {
        unit = resources.displayMetrics.density * prefs.i("scale") / 100f
        baseW = prefs.i("w") * unit
        baseH = prefs.i("h") * unit
        compW = baseW + baseH * 1.8f
        expW = max(prefs.i("ew") * unit, compW)
        expH = max(prefs.i("eh") * unit, baseH)
        wideW = max(prefs.i("bw") * unit, expW)
        wideH = max(prefs.i("bh") * unit, expH)
        corner = prefs.i("corner") * unit
        pad = 8 * unit

        val stiff: Float
        val damp: Float
        when (prefs.i("spring")) {
            0 -> { stiff = 260f; damp = 0.86f }   // gentle
            2 -> { stiff = 620f; damp = 0.64f }   // snappy
            else -> { stiff = 380f; damp = 0.78f } // normal
        }
        val calm = prefs.b("calmMotion")
        sW.stiffness = stiff; sW.damping = if (calm) 1f else damp
        sH.stiffness = stiff * 1.1f; sH.damping = if (calm) 1f else damp
        sE.stiffness = 320f; sE.damping = 1f
        sB.stiffness = 320f; sB.damping = 1f
        sPress.stiffness = 700f; sPress.damping = 1f
        sArt.stiffness = if (calm) 600f else 420f
        sArt.damping = if (calm) 1f else 0.52f
        for (b in sBtn) { b.stiffness = 900f; b.damping = 0.9f }
        glowKey = ""
        // The press spring scales the whole island: it must rest at 1 (full
        // size). Left at 0 the island would be drawn with scale 0 — invisible —
        // until the first tap. Same for the cover-art pop spring.
        if (sPress.target == 0f && sPress.value == 0f) sPress.snapTo(1f)
        if (sArt.value == 0f) sArt.snapTo(1f)

        refreshContent(false)
        applyState(false)
        startTicker()
    }

    // ---- content -----------------------------------------------------------------------------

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

    private fun boardTrack(): Track? = if (activeKey() == "music" || activeKey().isEmpty()) active else null

    private fun refreshContent(animateAccent: Boolean) {
        val t = track
        val timers = timersProvider()
        val notices = noticesProvider()
        val timer = if (prefs.b("timers")) timers.firstOrNull() else null
        val notice = if (prefs.b("notifs")) notices.lastOrNull() else null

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
            hintFlash = 1.6f
        }
        val keys = boardKeys()
        if (keysBefore != keys) boardTimer = 0f
        if (boardIndex >= keys.size) boardIndex = 0

        // accent colour for the bottom glow
        val target = computeAccent(activeKey())
        if (target != accent) {
            accentFrom = blendAccent()
            accentTo = target
            accent = target
            accentBlend = if (animateAccent && !prefs.b("calmMotion")) 0f else 1f
        }

        applyState(state != State.IDLE)
        startTicker()
    }

    /** Service entry point: everything that can be shown on the island. */
    fun update(t: Track?, timers: List<TimerCard>, notices: List<Notice>) {
        val prevKey = track?.key() ?: ""
        val wasPlaying = track?.playing == true
        track = t
        timersProvider = { timers }
        noticesProvider = { notices }
        refreshContent(true)
        val newKey = t?.key() ?: ""
        // A new song: subtle confetti only if the user turned it on (off by default)
        if (newKey.isNotEmpty() && newKey != prevKey && t?.playing == true && !wasPlaying) {
            if (prefs.b("confetti") && !prefs.b("calmMotion")) {
                fx.burst(compW * 0.2f + pad, baseH * 0.5f + pad, 18, 180f * unit)
            }
            startTicker()
        }
    }

    /** Backwards-compatible entry point. */
    fun setTrack(t: Track?) {
        update(t, timersProvider(), noticesProvider())
    }

    private fun applyAccentForCard() {
        val target = computeAccent(activeKey())
        if (target != accent) {
            accentFrom = blendAccent()
            accentTo = target
            accent = target
            accentBlend = if (prefs.b("calmMotion")) 1f else 0f
            glowKey = ""
        }
    }

    /**
     * The island's colour: the song's own colour (first colour of the cover's
     * palette) or the Material You wallpaper colour, depending on the
     * "colour source" setting. Made vivid enough to read on black.
     */
    private fun computeAccent(key: String): Int {
        if (key == "timer" || key == "notice") {
            if (prefs.i("colorSource") == 1) return vivid(M3.colors(context).primary)
            val p = if (key == "timer") activeTimer?.palette else activeNotice?.palette
            if (p != null && p.isNotEmpty()) return vivid(Palette.pick(p, 0))
            return if (prefs.i("colorSource") == 1) vivid(M3.colors(context).primary) else 0xFF5AC8FA.toInt()
        }
        if (prefs.i("colorSource") == 1) return vivid(M3.colors(context).primary)
        val p = active?.palette
        if (p == null || p.isEmpty()) return 0xFF8E8E93.toInt()
        return vivid(Palette.pick(p, 0))
    }

    /** Makes a colour readable as a glow on black (keeps its hue). */
    private fun vivid(color: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(Palette.opaque(color), hsv)
        hsv[1] = min(1f, max(0.45f, hsv[1] * 1.15f))
        hsv[2] = min(1f, max(0.72f, hsv[2]))
        return Color.HSVToColor(hsv)
    }

    private fun mixColor(a: Int, b: Int, f: Float): Int {
        return Color.argb(
            (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * f).toInt(),
            (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt()
        )
    }

    private fun blendAccent(): Int = mixColor(accentFrom, accentTo, accentBlend.coerceIn(0f, 1f))

    // ---- state changes -----------------------------------------------------------------------

    fun expand() {
        if (boardKeys().isEmpty()) return
        collapseWideTo(State.EXPANDED)
    }

    fun expandWide() {
        if (boardKeys().isEmpty()) return
        collapseWideTo(State.WIDE)
    }

    /** The cover art pops up with the same gentle spring as the island. */
    private fun popArt() {
        if (prefs.b("artPop") && !prefs.b("calmMotion")) {
            sArt.snapTo(0.4f)
            sArt.animateTo(1f)
        } else {
            sArt.snapTo(1f)
        }
    }

    private fun collapseWideTo(s: State) {
        val was = state
        state = s
        if (s == State.EXPANDED && was != State.EXPANDED) popArt()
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
        val was = state
        state = State.EXPANDED
        if (was != State.EXPANDED) popArt()
        applyState(true)
        startTicker()
        removeCallbacks(autoCollapse)
        postDelayed(autoCollapse, seconds * 1000L)
    }

    fun onScreen(awakeNow: Boolean) {
        awake = awakeNow
        if (awakeNow) startTicker()
    }

    /**
     * How far down the whole island sits so the camera cutout can never hide
     * any content. 0 when it does not overlap the camera (or the camera is
     * unknown / the "avoid camera" setting is off).
     *
     * The value is computed for the widest box (expanded card) and used for
     * every state, so expanding never makes the island jump.
     */
    private fun insetNow(): Float {
        if (!prefs.b("avoidCamera") || cameraBottom <= 0) return 0f
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f + prefs.i("x") * unit
        val half = max(expW, wideW) / 2f + pad
        val top = prefs.i("y") * unit - pad
        if (cx + half <= cameraLeft || cx - half >= cameraRight) return 0f
        if (top >= cameraBottom) return 0f
        return (cameraBottom - top) + 3 * unit
    }

    private fun applyState(animate: Boolean) {
        val tw: Float
        val th: Float
        val te: Float
        val tb: Float
        val ins = insetNow()
        when (state) {
            State.IDLE -> { tw = baseW; th = baseH + ins; te = 0f; tb = 0f }
            State.COMPACT -> { tw = compW; th = baseH + ins; te = 0f; tb = 0f }
            State.EXPANDED -> { tw = expW; th = expH + ins; te = 1f; tb = 0f }
            State.WIDE -> { tw = wideW; th = wideH + ins; te = 1f; tb = 1f }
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

    // ---- layout of the expanded music card -----------------------------------------------------
    // (all helpers are in content units `cu`)

    private val expM get() = 14 * cu
    private val expArtX get() = 14 * cu
    private val expArtD get() = 46 * cu
    private val expTx get() = expArtX + expArtD + 12 * cu
    private val expTitleY get() = expH * 0.29f
    private val expArtistY get() = expTitleY + 17 * cu
    private val expBarY get() = expArtistY + 17 * cu
    private val expCtrlY get() = expH - 21 * cu
    private val expHeartX get() = expW - expM - 8 * cu
    private val expHeartY get() = 25 * cu
    private fun ctrlX(i: Int): Float {
        val tx = expTx
        val cx = tx + (expW - expM - tx) / 2f
        return cx + (i - 1) * 44 * cu
    }

    private fun hitButton(ex: Float, ly: Float): Int {
        for (i in 0..2) {
            if (abs(ex - ctrlX(i)) <= 23 * cu && abs(ly - expCtrlY) <= 20 * cu) return i
        }
        if (boardTrack() != null && abs(ex - expHeartX) <= 14 * cu && abs(ly - expHeartY) <= 14 * cu) return 3
        return -1
    }

    // ---- measuring & drawing -------------------------------------------------------------------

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
        // The camera-safe inset: the whole island is drawn below the camera
        // cutout, so no content can ever be hidden behind it.
        val ins = insetNow()
        c.translate(pad, pad + ins)
        val bodyH = (curH - ins).coerceAtLeast(1f)
        // gentle press / bounce: scale around the middle of the island
        if (prefs.b("tapAnim") || pressHeld) {
            c.scale(sPress.value, sPress.value, curW / 2f, bodyH / 2f)
        }

        val r = min(corner, bodyH / 2f)
        rect.set(0f, 0f, curW, bodyH)
        // pure black body, always
        c.drawRoundRect(rect, r, r, bgPaint)

        clipPath.reset()
        clipPath.addRoundRect(rect, r, r, Path.Direction.CW)
        c.save()
        c.clipPath(clipPath)

        // the only colour: a small bottom gradient driven by the song
        drawGlow(c, curW, bodyH, r)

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
                val l = c.saveLayerAlpha(0f, 0f, curW, bodyH, (ac * 255).toInt())
                c.translate((curW - compW) / 2f, 0f)
                drawCompact(c, key)
                c.restoreToCount(l)
            }
            // expanded card layer
            val ae = ((e - 0.4f) / 0.6f).coerceIn(0f, 1f) * (1f - b)
            if (ae > 0.01f) {
                val l = c.saveLayerAlpha(0f, 0f, curW, bodyH, (ae * 255).toInt())
                val s = 0.94f + 0.06f * ae
                c.translate((curW - expW) / 2f, 0f)
                c.scale(s, s, expW / 2f, 0f)
                drawExpanded(c, key)
                c.restoreToCount(l)
            }
            // wide info board
            if (b > 0.01f) {
                val l = c.saveLayerAlpha(0f, 0f, curW, bodyH, (b * 255).toInt())
                val s = 0.95f + 0.05f * b
                c.translate((curW - wideW) / 2f, 0f)
                c.scale(s, s, wideW / 2f, 0f)
                drawWide(c)
                c.restoreToCount(l)
            }
        } else if (hintFlash > 0f && prefs.b("idleHint")) {
            // sleeping pill: quiet hint dots
            val a = min(1f, hintFlash) * 0.55f
            val p = IslandGfx.paint(baseH * 0.30f, Palette.withAlpha(Color.WHITE, a), false, Paint.Align.CENTER)
            c.drawText("•  •  •", curW / 2f, bodyH / 2f + baseH * 0.10f, p)
        }

        // confetti (off by default)
        if (!fx.isEmpty()) fx.draw(c, intArrayOf(accent, accent, accent, accent), unit, curW, bodyH)

        c.restore() // clip
        c.restore() // transform
    }

    /**
     * The song-coloured gradient: only the lower part of the island gets
     * colour, fading to black above it. `glowStyle`: 0 bottom gradient,
     * 1 soft full tint, 2 off.
     */
    private fun drawGlow(c: Canvas, curW: Float, curH: Float, r: Float) {
        val style = prefs.i("glowStyle")
        if (style == 2) return
        val strength = when (state) {
            State.IDLE -> 0f
            State.COMPACT -> if (active?.playing == true) 1f else 0.45f
            else -> 1f
        }
        if (strength <= 0.01f) return
        val col = blendAccent()
        val inten = prefs.i("glowIntensity").coerceIn(20, 100) / 100f * strength
        if (style == 1) {
            softP.color = Palette.withAlpha(col, 0.10f * inten)
            c.drawRoundRect(rect, r, r, softP)
            return
        }
        val hFrac = prefs.i("glowHeight").coerceIn(20, 80) / 100f
        val top = curH * (1f - hFrac)
        val key = "${curW.toInt()}|${curH.toInt()}|$col|$hFrac"
        if (glowPaint == null) glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (glowKey != key || glowShader == null) {
            glowShader = LinearGradient(
                0f, top, 0f, curH,
                intArrayOf(
                    Palette.withAlpha(col, 0f),
                    Palette.withAlpha(col, 0.09f * inten),
                    Palette.withAlpha(col, 0.66f * inten)
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            glowKey = key
        }
        glowPaint!!.shader = glowShader
        glowPaint!!.alpha = 255
        c.drawRect(0f, top, curW, curH, glowPaint!!)
    }

    // ---- compact --------------------------------------------------------------------------------

    private fun drawCompact(c: Canvas, key: String) {
        val m = 5 * cu
        val artS = baseH - 2 * m
        when (key) {
            "timer" -> {
                drawPillGlyph(c, m + artS / 2f, baseH / 2f, artS * 0.72f, true)
                val tm = activeTimer
                if (tm != null) {
                    val tp = IslandGfx.paint(11 * cu, Color.WHITE, true, Paint.Align.RIGHT)
                    c.drawText(fmtTimer(tm.elapsedMs()), compW - m, baseH / 2f + 4 * cu, tp)
                }
            }
            "notice" -> {
                drawPillGlyph(c, m + artS / 2f, baseH / 2f, artS * 0.72f, false)
                val n = activeNotice
                if (n != null) {
                    val tp = IslandGfx.paint(11 * cu, Color.WHITE, true)
                    val maxW = compW - (m + artS + 8 * cu) - m
                    c.drawText(TextUtils.ellipsize(n.title.ifEmpty { n.appLabel }, tp, maxW, TextUtils.TruncateAt.END).toString(), m + artS + 8 * cu, baseH / 2f + 4 * cu, tp)
                }
            }
            else -> {
                drawArtCrossfade(c, m, (baseH - artS) / 2f, artS, artS / 2f)
                val t = active
                if (t != null) {
                    val tx = m + artS + 8 * cu
                    val maxW = compW - tx - m
                    if (maxW > 20 * cu) {
                        val tp = IslandGfx.paint(11.5f * cu, Color.WHITE, true)
                        val ap = IslandGfx.paint(9.5f * cu, 0xFF9C9CA5.toInt(), false)
                        c.drawText(TextUtils.ellipsize(t.title.ifEmpty { "Now playing" }, tp, maxW, TextUtils.TruncateAt.END).toString(), tx, baseH * 0.45f, tp)
                        val sub = t.artist.ifEmpty { t.album }
                        if (sub.isNotEmpty()) c.drawText(TextUtils.ellipsize(sub, ap, maxW, TextUtils.TruncateAt.END).toString(), tx, baseH * 0.80f, ap)
                    }
                }
            }
        }
        // thin progress hairline along the bottom edge, in the song colour
        if (prefs.b("pillProgress") && key != "timer" && key != "notice") {
            val t = active
            val dur = t?.durationMs ?: 0L
            if (t != null && dur > 0) {
                val frac = (positionProvider().toFloat() / dur).coerceIn(0f, 1f)
                if (frac > 0.004f) {
                    val w = (compW - 2 * m) * frac
                    barFg.color = Palette.withAlpha(blendAccent(), 0.95f)
                    rect.set(m, baseH - 3.2f * cu, m + w, baseH - 1.6f * cu)
                    c.drawRoundRect(rect, 0.8f * cu, 0.8f * cu, barFg)
                }
            }
        }
    }

    private fun drawPillGlyph(c: Canvas, cx: Float, cy: Float, size: Float, watch: Boolean) {
        val col = Color.WHITE
        strokeP.color = col
        strokeP.strokeWidth = 2.2f * cu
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

    // ---- expanded -------------------------------------------------------------------------------

    private fun drawExpanded(c: Canvas, key: String) {
        when (key) {
            "timer" -> drawTimerExpanded(c)
            "notice" -> drawNoticeExpanded(c)
            else -> drawMusicExpanded(c)
        }
    }

    private fun drawMusicExpanded(c: Canvas) {
        val t = active ?: return
        val m = expM

        // cover art — circular, pops up with the same spring as the island
        val pop = sArt.value.coerceIn(0.2f, 1.25f)
        val artD = expArtD * (0.62f + 0.38f * pop)
        val artCx = expArtX + expArtD / 2f
        val artCy = expH / 2f
        drawArtCrossfade(c, artCx - artD / 2f, artCy - artD / 2f, artD, artD / 2f)

        val tx = expTx
        val heartW = 26 * cu
        val maxW = expW - tx - m - heartW
        val titleP = IslandGfx.paint(15 * cu, Color.WHITE, true)
        val artistP = IslandGfx.paint(12 * cu, 0xFF9C9CA5.toInt(), false)

        if (longTitle() && prefs.b("marquee")) {
            val titleY = expTitleY
            val tw = titleP.measureText(t.title)
            val gap = 40 * cu
            c.save()
            c.clipRect(tx, titleY - 16 * cu, tx + maxW, titleY + 4 * cu)
            marquee -= 0.5f * cu
            if (marquee < -(tw + gap)) marquee = 0f
            c.drawText(t.title, tx + marquee, titleY, titleP)
            c.drawText(t.title, tx + marquee + tw + gap, titleY, titleP)
            c.restore()
        } else {
            c.drawText(TextUtils.ellipsize(t.title.ifEmpty { "Unknown" }, titleP, maxW, TextUtils.TruncateAt.END).toString(), tx, expTitleY, titleP)
        }
        c.drawText(TextUtils.ellipsize(t.artist.ifEmpty { "—" }, artistP, maxW, TextUtils.TruncateAt.END).toString(), tx, expArtistY, artistP)

        // heart
        IslandGfx.heartPath(iconPath, expHeartX, expHeartY, 9 * cu * heartPop)
        if (favOn) {
            iconP.color = 0xFFFF3B5C.toInt()
            c.drawPath(iconPath, iconP)
            iconP.color = Color.WHITE
        } else {
            strokeP.color = 0xFF6E6E76.toInt()
            strokeP.strokeWidth = 1.8f * cu
            c.drawPath(iconPath, strokeP)
        }

        // progress bar with a thumb in the song colour
        val dur = t.durationMs
        val pos = positionProvider()
        val frac = when {
            seekFrac >= 0f -> seekFrac
            dur > 0 -> (pos.toFloat() / dur).coerceIn(0f, 1f)
            else -> 0f
        }
        val by = expBarY
        val barH = 3.6f * cu
        val x1 = tx
        val x2 = expW - m
        rect.set(x1, by - barH / 2f, x2, by + barH / 2f)
        c.drawRoundRect(rect, barH / 2f, barH / 2f, barBg)
        rect.right = x1 + (x2 - x1) * frac
        if (rect.right > rect.left) {
            barFg.color = blendAccent()
            c.drawRoundRect(rect, barH / 2f, barH / 2f, barFg)
            thumbPaint.color = Color.WHITE
            c.drawCircle(max(x1, rect.right), by, (if (dragSeek) 6.5f else 4.5f) * cu, thumbPaint)
        }
        if (dur > 0) {
            val tp = IslandGfx.paint(9.5f * cu, 0xFF8E8E93.toInt(), true)
            tp.textAlign = Paint.Align.LEFT
            c.drawText(fmt((frac * dur).toLong()), x1, by + 12 * cu, tp)
            tp.textAlign = Paint.Align.RIGHT
            c.drawText(fmt(dur), x2, by + 12 * cu, tp)
        }

        // transport controls
        drawForward(c, ctrlX(0), expCtrlY, 16 * cu, -1, scaleFor(0))
        if (t.playing) drawPause(c, ctrlX(1), expCtrlY, 23 * cu, scaleFor(1))
        else drawPlay(c, ctrlX(1), expCtrlY, 23 * cu, scaleFor(1))
        drawForward(c, ctrlX(2), expCtrlY, 16 * cu, 1, scaleFor(2))

        // "copied" flash
        if (copyFlash > 0f) {
            val p = IslandGfx.paint(11 * cu, Color.WHITE, true, Paint.Align.CENTER)
            p.alpha = (min(1f, copyFlash * 1.5f) * 255).toInt()
            c.drawText("copied", expW / 2f, expH - 4 * cu, p)
            p.alpha = 255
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
            artPaint.color = 0xFF1C1C1E.toInt()
            c.drawRoundRect(x, y, x + size, y + size, radius, radius, artPaint)
            noteP.textSize = size * 0.5f
            noteP.color = 0x99FFFFFF.toInt()
            c.drawText("♪", x + size / 2f, y + size * 0.68f, noteP)
        }
        artPaint.color = Color.WHITE
    }

    private fun drawTimerExpanded(c: Canvas) {
        val tm = activeTimer ?: return
        val m = 14 * cu
        val label = IslandGfx.paint(9.5f * cu, 0xFF9C9CA5.toInt(), true, Paint.Align.CENTER)
        label.letterSpacing = 0.12f
        c.drawText((tm.appLabel + "  ·  " + if (tm.countDown) "TIMER" else "STOPWATCH").uppercase(), expW / 2f, 17 * cu, label)

        val ringR = 13 * cu
        val ringX = m + ringR
        val ringY = expH * 0.48f
        strokeP.color = 0x33FFFFFF
        strokeP.strokeWidth = 3.4f * cu
        c.drawCircle(ringX, ringY, ringR, strokeP)
        val fracRing = if (tm.countDown) {
            val total = (tm.endAt - tm.baseMs).coerceAtLeast(1L)
            (tm.remainingMs().toFloat() / total).coerceIn(0f, 1f)
        } else {
            ((System.nanoTime() / 1_000_000_000.0) % 60.0 / 60.0).toFloat()
        }
        strokeP.color = if (tm.finished()) 0xFFFF453A.toInt() else Color.WHITE
        rect.set(ringX - ringR, ringY - ringR, ringX + ringR, ringY + ringR)
        c.drawArc(rect, -90f, 360f * fracRing, false, strokeP)
        val ang = Math.toRadians(-90.0 + 360.0 * fracRing)
        c.drawLine(ringX, ringY, ringX + (cos(ang) * ringR * 0.7f).toFloat(), ringY + (sin(ang) * ringR * 0.7f).toFloat(), strokeP)

        monoP.textAlign = Paint.Align.CENTER
        monoP.textSize = 31 * cu
        monoP.color = if (tm.finished()) 0xFFFF453A.toInt() else Color.WHITE
        c.drawText(fmtTimer(tm.elapsedMs()), expW / 2f + ringR * 0.5f, expH * 0.54f, monoP)
        monoP.textAlign = Paint.Align.LEFT

        val bw = expW - 2 * m
        val by = expH - 30 * cu
        val bh = 4 * cu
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
            barFg.color = Palette.withAlpha(blendAccent(), 0.95f)
            c.drawRoundRect(rect, bh / 2, bh / 2, barFg)
        }
        val hint = if (tm.countDown) "ends at " + clock(tm.endAt) else "tap for more"
        val hp = IslandGfx.paint(9.5f * cu, 0xFF8E8E93.toInt(), true, Paint.Align.CENTER)
        c.drawText(hint, expW / 2f, expH - 10 * cu, hp)
    }

    private fun drawNoticeExpanded(c: Canvas) {
        val n = activeNotice ?: return
        val m = 12 * cu
        IslandGfx.drawBadge(c, m, m, 34 * cu, 10 * cu, Color.WHITE, initial(n.appLabel), IslandGfx.paint(15 * cu, Color.WHITE, true))

        val label = IslandGfx.paint(9.5f * cu, 0xFF9C9CA5.toInt(), true)
        label.letterSpacing = 0.1f
        c.drawText(n.appLabel.uppercase(), m + 42 * cu, m + 11 * cu, label)
        val titleP = IslandGfx.paint(14 * cu, Color.WHITE, true)
        val maxW = expW - 2 * m - 42 * cu
        c.drawText(TextUtils.ellipsize(n.title.ifEmpty { n.appLabel }, titleP, maxW, TextUtils.TruncateAt.END).toString(), m + 42 * cu, m + 28 * cu, titleP)

        val bodyP = IslandGfx.paint(12 * cu, 0xFFA6A6AE.toInt(), false)
        val lines = wrap(n.text, bodyP, expW - 2 * m, 2)
        var y = m + 52 * cu
        for (line in lines) {
            c.drawText(line, m, y, bodyP)
            y += 16 * cu
        }
        val timeP = IslandGfx.paint(9.5f * cu, 0xFF7E7E86.toInt(), true)
        c.drawText("tap to open  ·  " + fmtAgo(n.whenMs), m, max(y + 10 * cu, expH - 10 * cu), timeP)
    }

    // ---- wide info board ------------------------------------------------------------------------

    private fun drawWide(c: Canvas) {
        wideHits.clear()
        val m = 13 * unit
        // header
        val label = IslandGfx.paint(9.5f * unit, 0xFF8E8E93.toInt(), true)
        label.letterSpacing = 0.12f
        c.drawText("M ISLAND", m, m + 10 * unit, label)

        val clockTxt = clock(System.currentTimeMillis())
        val clockP = IslandGfx.paint(12 * unit, Color.WHITE, true, Paint.Align.RIGHT)
        c.drawText(clockTxt, wideW - m - 40 * unit, m + 10 * unit, clockP)
        drawBattery(c, wideW - m - 30 * unit, m, 30 * unit, 13 * unit)

        // now playing card
        var y = m + 20 * unit
        val t = active
        val cardH = 78 * unit
        rect.set(m, y, wideW - m, y + cardH)
        cardBg.color = 0x14FFFFFF
        c.drawRoundRect(rect, 16 * unit, 16 * unit, cardBg)
        if (t != null && t.title.isNotEmpty()) {
            val artS = 46 * unit
            drawArtCrossfade(c, m + 12 * unit, y + 16 * unit, artS, artS / 2f)
            val tx = m + 12 * unit + artS + 10 * unit
            val titleP = IslandGfx.paint(13.5f * unit, Color.WHITE, true)
            val subP = IslandGfx.paint(11 * unit, 0xFFA8A8B0.toInt(), false)
            val maxW = wideW - tx - m - 62 * unit
            c.drawText(TextUtils.ellipsize(t.title.ifEmpty { "Unknown" }, titleP, maxW, TextUtils.TruncateAt.END).toString(), tx, y + 30 * unit, titleP)
            val sub = listOf(t.artist, t.album).filter { it.isNotEmpty() }.joinToString(" — ").ifEmpty { "—" }
            c.drawText(TextUtils.ellipsize(sub, subP, maxW, TextUtils.TruncateAt.END).toString(), tx, y + 46 * unit, subP)

            // progress
            val dur = t.durationMs
            val frac = if (dur > 0) (positionProvider().toFloat() / dur).coerceIn(0f, 1f) else 0f
            val bw = wideW - tx - m - 12 * unit
            rect.set(tx, y + 56 * unit, tx + bw, y + 60 * unit)
            c.drawRoundRect(rect, 2 * unit, 2 * unit, barBg)
            rect.right = tx + bw * frac
            if (rect.right > rect.left) {
                barFg.color = blendAccent()
                c.drawRoundRect(rect, 2 * unit, 2 * unit, barFg)
            }
            val tp = IslandGfx.paint(9 * unit, 0xFF8E8E93.toInt(), true)
            c.drawText(fmt((frac * dur).toLong()) + " / " + fmt(dur), tx, y + 72 * unit, tp)

            // play/pause circle
            val c1x = wideW - m - 24 * unit
            val c1y = y + 27 * unit
            dotPaint.color = 0x22FFFFFF
            c.drawCircle(c1x, c1y, 15 * unit, dotPaint)
            if (t.playing) drawPause(c, c1x, c1y, 13 * unit, 1f) else drawPlay(c, c1x, c1y, 13 * unit, 1f)
            // heart
            val c2x = wideW - m - 24 * unit
            val c2y = y + 58 * unit
            IslandGfx.heartPath(iconPath, c2x, c2y, 8.5f * unit)
            if (favOn) {
                iconP.color = 0xFFFF3B5C.toInt()
                c.drawPath(iconPath, iconP)
                iconP.color = Color.WHITE
            } else {
                strokeP.color = 0xFF8E8E93.toInt()
                strokeP.strokeWidth = 1.8f * unit
                c.drawPath(iconPath, strokeP)
            }
            wideHits.add(Hit(c1x - 18 * unit, c1y - 18 * unit, c1x + 18 * unit, c1y + 18 * unit, "play", ""))
            wideHits.add(Hit(c2x - 14 * unit, c2y - 14 * unit, c2x + 14 * unit, c2y + 14 * unit, "fav", ""))
            wideHits.add(Hit(tx, y + 62 * unit, tx + 64 * unit, y + 78 * unit, "copy", ""))
        } else {
            val p = IslandGfx.paint(12.5f * unit, 0xFF7A7A82.toInt(), false)
            c.drawText("Nothing playing right now", m + 16 * unit, y + 46 * unit, p)
        }
        y += cardH + 8 * unit

        // active timer strip
        val tm = activeTimer
        if (tm != null) {
            rect.set(m, y, wideW - m, y + 46 * unit)
            dotPaint.color = 0x14FFFFFF
            c.drawRoundRect(rect, 14 * unit, 14 * unit, dotPaint)
            val tc = Color.WHITE
            strokeP.color = tc
            strokeP.strokeWidth = 2.2f * unit
            c.drawCircle(m + 22 * unit, y + 23 * unit, 8 * unit, strokeP)
            c.drawLine(m + 22 * unit, y + 23 * unit, m + 22 * unit, y + 18 * unit, strokeP)
            c.drawLine(m + 22 * unit, y + 23 * unit, m + 26 * unit, y + 25 * unit, strokeP)
            val lbl = IslandGfx.paint(9 * unit, 0xFF9C9CA5.toInt(), true)
            c.drawText(if (tm.countDown) "TIMER" else "STOPWATCH", m + 40 * unit, y + 17 * unit, lbl)
            monoP.textSize = 19 * unit
            monoP.color = Color.WHITE
            c.drawText(fmtTimer(tm.elapsedMs()), m + 40 * unit, y + 38 * unit, monoP)
            val ap = IslandGfx.paint(9.5f * unit, 0xFF8E8E93.toInt(), true, Paint.Align.RIGHT)
            c.drawText(tm.appLabel, wideW - m - 12 * unit, y + 26 * unit, ap)
            y += 54 * unit
        }

        // notifications (up to 2)
        val list = snapshotNotices()
        val maxY = wideH - m - 30 * unit
        if (list.isNotEmpty() && y + 40 * unit < maxY) {
            val hdr = IslandGfx.paint(9 * unit, 0xFF7A7A82.toInt(), true)
            hdr.letterSpacing = 0.1f
            c.drawText("NOTIFICATIONS", m, y + 8 * unit, hdr)
            y += 14 * unit
            var drawn = 0
            for (i in list.indices.reversed()) {
                if (drawn >= 2 || y + 40 * unit > maxY) break
                val nn = list[i]
                rect.set(m, y, wideW - m, y + 38 * unit)
                cardBg.color = 0x10FFFFFF
                c.drawRoundRect(rect, 12 * unit, 12 * unit, cardBg)
                IslandGfx.drawBadge(c, m + 7 * unit, y + 7 * unit, 24 * unit, 8 * unit, Color.WHITE, initial(nn.appLabel), IslandGfx.paint(11 * unit, Color.WHITE, true))
                val tw2 = wideW - (m + 38 * unit) - (m + 8 * unit)
                val ttp = IslandGfx.paint(12 * unit, Color.WHITE, true)
                c.drawText(TextUtils.ellipsize(nn.title.ifEmpty { nn.appLabel }, ttp, tw2, TextUtils.TruncateAt.END).toString(), m + 38 * unit, y + 16 * unit, ttp)
                val stp = IslandGfx.paint(10.5f * unit, 0xFFA0A0A8.toInt(), false)
                c.drawText(TextUtils.ellipsize(nn.text.ifEmpty { " " }, stp, tw2, TextUtils.TruncateAt.END).toString(), m + 38 * unit, y + 31 * unit, stp)
                wideHits.add(Hit(m, y, wideW - m, y + 38 * unit, "app", nn.pkg))
                y += 44 * unit
                drawn++
            }
        }

        // app icon row
        val apps = appGridPackages()
        if (apps.isNotEmpty()) {
            val rowY = wideH - m - 22 * unit
            val hdr = IslandGfx.paint(9 * unit, 0xFF7A7A82.toInt(), true)
            c.drawText("APPS", m, rowY - 6 * unit, hdr)
            var ax = m
            for (pkg in apps) {
                val bmp = IslandGfx.appIcon(context, pkg)
                rect.set(ax, rowY, ax + 20 * unit, rowY + 20 * unit)
                if (bmp != null) {
                    val sh = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    mtx.reset()
                    val s = max(rect.width() / bmp.width, rect.height() / bmp.height)
                    mtx.setScale(s, s)
                    mtx.postTranslate(rect.left, rect.top)
                    sh.setLocalMatrix(mtx)
                    artPaint.shader = sh
                    artPaint.alpha = 255
                    c.drawRoundRect(rect, 5 * unit, 5 * unit, artPaint)
                    artPaint.shader = null
                } else {
                    IslandGfx.drawBadge(c, ax, rowY, 20 * unit, 5 * unit, Color.WHITE, initial(pkg.substringAfterLast('.')), IslandGfx.paint(10 * unit, Color.WHITE, true))
                }
                wideHits.add(Hit(ax - 3 * unit, rowY - 3 * unit, ax + 23 * unit, rowY + 23 * unit, "app", pkg))
                ax += 26 * unit
                if (ax > wideW - m - 20 * unit) break
            }
            val hint = IslandGfx.paint(9 * unit, 0xFF6E6E76.toInt(), true, Paint.Align.RIGHT)
            c.drawText(if (copyFlash > 0f) "copied!" else "swipe ⇆ cards", wideW - m, rowY + 14 * unit, hint)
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
        strokeP.strokeWidth = 1.5f * unit
        rect.set(x, y, x + w - 3 * unit, y + h)
        c.drawRoundRect(rect, 4 * unit, 4 * unit, strokeP)
        dotPaint.color = 0xFFA8A8B0.toInt()
        c.drawRoundRect(x + w - 3 * unit, y + h * 0.3f, x + w, y + h * 0.7f, 1.5f * unit, 1.5f * unit, dotPaint)
        if (lvl >= 0) {
            val f = (lvl / 100f).coerceIn(0f, 1f)
            dotPaint.color = when {
                charging -> 0xFF30D158.toInt()
                lvl <= 15 -> 0xFFFF453A.toInt()
                lvl <= 35 -> 0xFFFFB340.toInt()
                else -> 0xFFFFFFFF.toInt()
            }
            rect.set(x + 2 * unit, y + 2 * unit, x + 2 * unit + (w - 7 * unit) * f, y + h - 2 * unit)
            if (rect.width() > 1f) c.drawRoundRect(rect, 2.5f * unit, 2.5f * unit, dotPaint)
        }
        if (charging) {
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

    // ---- helpers ---------------------------------------------------------------------------------

    private fun initial(label: String): String {
        if (label.isEmpty()) return "?"
        return label.trim().substring(0, 1).uppercase()
    }

    private fun scaleFor(i: Int) = if (pressedBtn == i) sBtn[i].value else 1f

    private fun drawPlay(c: Canvas, cx: Float, cy: Float, s: Float, sc: Float) {
        c.save()
        c.scale(sc, sc, cx, cy)
        iconPath.reset()
        iconPath.moveTo(cx - s * 0.32f, cy - s * 0.5f)
        iconPath.lineTo(cx - s * 0.32f, cy + s * 0.5f)
        iconPath.lineTo(cx + s * 0.55f, cy)
        iconPath.close()
        iconP.color = Color.WHITE
        c.drawPath(iconPath, iconP)
        c.restore()
    }

    private fun drawPause(c: Canvas, cx: Float, cy: Float, s: Float, sc: Float) {
        c.save()
        c.scale(sc, sc, cx, cy)
        val w = s * 0.26f
        val h = s * 0.5f
        val gap = s * 0.14f
        rect.set(cx - gap - w, cy - h, cx - gap, cy + h)
        iconP.color = Color.WHITE
        c.drawRoundRect(rect, w / 2f, w / 2f, iconP)
        rect.set(cx + gap, cy - h, cx + gap + w, cy + h)
        c.drawRoundRect(rect, w / 2f, w / 2f, iconP)
        c.restore()
    }

    /** Skip / previous glyph: two triangles. */
    private fun drawForward(c: Canvas, cx: Float, cy: Float, s: Float, dir: Int, sc: Float) {
        c.save()
        c.scale(sc, sc, cx, cy)
        iconPath.reset()
        val w = s * 0.62f
        val h = s * 0.5f
        if (dir > 0) {
            iconPath.moveTo(cx - w * 0.42f, cy - h)
            iconPath.lineTo(cx - w * 0.42f, cy + h)
            iconPath.lineTo(cx + w * 0.08f, cy)
            iconPath.close()
            iconPath.moveTo(cx + w * 0.08f, cy - h)
            iconPath.lineTo(cx + w * 0.08f, cy + h)
            iconPath.lineTo(cx + w * 0.58f, cy)
            iconPath.close()
        } else {
            iconPath.moveTo(cx + w * 0.42f, cy - h)
            iconPath.lineTo(cx + w * 0.42f, cy + h)
            iconPath.lineTo(cx - w * 0.08f, cy)
            iconPath.close()
            iconPath.moveTo(cx - w * 0.08f, cy - h)
            iconPath.lineTo(cx - w * 0.08f, cy + h)
            iconPath.lineTo(cx - w * 0.58f, cy)
            iconPath.close()
        }
        iconP.color = Color.WHITE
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

    // ---- actions ---------------------------------------------------------------------------------

    private fun doCopy() {
        val t = active ?: return
        try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("M Island", t.title + " — " + t.artist))
            copyFlash = 1.4f
            haptic()
            startTicker()
        } catch (e: Exception) {
        }
    }

    private fun toggleFav() {
        val t = active ?: return
        favOn = !favOn
        heartPop = 1.4f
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

    private fun hapticStrong() {
        if (prefs.b("haptics")) {
            try {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            } catch (e: Exception) {
            }
        }
    }

    /** Gentle bounce when the finger lifts. */
    private fun bounceBack() {
        pressHeld = false
        if (prefs.b("calmMotion") || !prefs.b("tapAnim")) {
            sPress.snapTo(1f)
        } else {
            sPress.stiffness = 560f
            sPress.damping = 0.52f
            sPress.animateTo(1f)
        }
        startTicker()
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

    // ---- touch -------------------------------------------------------------------------------------

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val lx = ev.x - pad
        val ly = ev.y - pad - insetNow()
        val ex = lx - (sW.value - expW) / 2f
        val wx = lx - (sW.value - wideW) / 2f
        val lyE = ly
        val lyW = ly

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                removeCallbacks(autoCollapse)
                removeCallbacks(clearSeek)
                removeCallbacks(longPress)
                removeCallbacks(holdPress)
                downX = ev.x
                downY = ev.y
                moved = false
                longFired = false
                pressHeld = false
                dragSeek = false
                downBtn = -1
                if (state == State.EXPANDED && activeKey() == "music" && active != null) {
                    downBtn = hitButton(ex, lyE)
                    if (downBtn < 0 && abs(lyE - expBarY) <= 14 * cu && ex >= expTx && ex <= expW - expM) {
                        dragSeek = true
                        seekFrac = ((ex - expTx) / (expW - expM - expTx)).coerceIn(0f, 1f)
                    }
                }
                if (downBtn >= 0) {
                    pressedBtn = downBtn
                    sBtn[downBtn].stiffness = 900f; sBtn[downBtn].damping = 0.9f
                    sBtn[downBtn].animateTo(0.82f)
                } else if (!dragSeek && prefs.b("tapAnim") && !prefs.b("calmMotion")) {
                    // gentle press
                    sPress.stiffness = 720f; sPress.damping = 1f
                    sPress.animateTo(0.965f)
                }
                postDelayed(holdPress, 170)
                postDelayed(longPress, 520)
                startTicker()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragSeek) {
                    seekFrac = ((ex - expTx) / (expW - expM - expTx)).coerceIn(0f, 1f)
                    invalidate()
                } else if (!moved && (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop)) {
                    moved = true
                    removeCallbacks(longPress)
                    removeCallbacks(holdPress)
                    if (pressHeld) {
                        pressHeld = false
                        sPress.stiffness = 560f; sPress.damping = 1f
                        sPress.animateTo(1f)
                    }
                }
                // dragging is impossible by design: the island never moves by touch
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                removeCallbacks(holdPress)
                for (b in sBtn) { b.stiffness = 520f; b.damping = 0.45f; b.animateTo(1f) }
                if (ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                    seekFrac = -1f
                    bounceBack()
                    return true
                }
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (dragSeek) {
                    listener?.onSeek(seekFrac)
                    postDelayed(clearSeek, 600)
                    bounceBack()
                    return true
                }
                if (longFired) {
                    bounceBack()
                    return true
                }
                if (downBtn >= 0) {
                    val hit = hitButton(ex, lyE)
                    if (hit == downBtn) {
                        when (downBtn) {
                            0 -> listener?.onPrev()
                            1 -> listener?.onPlayPause()
                            2 -> listener?.onNext()
                            3 -> toggleFav()
                        }
                        haptic()
                    }
                    pressedBtn = -1
                    bounceBack()
                    return true
                }
                if (!moved) {
                    val now = SystemClock.uptimeMillis()
                    if (state == State.COMPACT && now - lastTapAt < 280L) {
                        // double-tap in compact = play/pause
                        listener?.onPlayPause()
                        haptic()
                        lastTapAt = 0L
                    } else {
                        lastTapAt = now
                        onTap(lx, ly)
                    }
                    haptic()
                } else {
                    // swipe gestures
                    if (abs(dx) > abs(dy) * 1.3f && abs(dx) > slop * 3) {
                        if (state == State.WIDE) {
                            val keys = boardKeys()
                            if (keys.size > 1) {
                                boardIndex = (boardIndex + (if (dx < 0) 1 else keys.size - 1)) % keys.size
                                applyAccentForCard()
                                haptic()
                            }
                        } else if (state == State.EXPANDED && activeKey() == "music") {
                            if (dx < 0) listener?.onNext() else listener?.onPrev()
                            haptic()
                        }
                    } else if (dy < -slop * 2 && (state == State.EXPANDED || state == State.WIDE)) {
                        collapse()
                    } else if (dy > slop * 2) {
                        if (state == State.COMPACT) expand()
                    }
                }
                bounceBack()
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
                } else {
                    expandWide()
                }
            }
            State.WIDE -> {
                val wx = lx - (sW.value - wideW) / 2f
                if (!handleWideTap(wx, ly)) collapse()
            }
            State.IDLE -> {
                // nothing to open; the bounce is the whole answer
            }
        }
        haptic()
        startTicker()
    }
}
