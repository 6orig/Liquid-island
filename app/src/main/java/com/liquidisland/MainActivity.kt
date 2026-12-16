package com.liquidisland

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    companion object {
        private const val REQ_NOTIF = 11
    }

    private lateinit var prefs: Prefs
    private var c: M3.C = M3.C_FALLBACK
    private lateinit var root: FrameLayout
    private lateinit var bodyHolder: FrameLayout
    private lateinit var navHolder: FrameLayout
    private lateinit var sheetLayer: FrameLayout
    private var tab = 0
    private var rootState: Boolean? = null
    private var spotBusy = false
    private var buildCheckRunning = false
    private var sheetOpen = false
    private var previewTick: Runnable? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var pendingDeepLink = ""

    // -----------------------------------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        c = M3.colors(this)
        buildShell()
        applyIntent(intent)
        if (prefs.i("mode") == 2) checkRoot()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        applyIntent(intent)
    }

    private fun applyIntent(intent: Intent?) {
        when (intent?.action) {
            "com.liquidisland.action.DEMO15" -> runDemo(15000, IslandService.ACTION_DEMO)
            "com.liquidisland.action.TOGGLE" -> toggleEnabled()
            else -> {
                val open = intent?.getStringExtra("open") ?: ""
                if (open.isNotEmpty()) {
                    pendingDeepLink = open
                    tab = when (open) {
                        "look" -> 1
                        "island" -> 2
                        else -> 0
                    }
                    rebuild()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (tab == 0 || tab == 2) rebuild()
    }

    override fun onDestroy() {
        previewTick?.let { handler.removeCallbacks(it) }
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_NOTIF) rebuild()
    }

    // ---- shell -----------------------------------------------------------------------

    private fun dp(v: Int): Int = M3.dp(this, v.toFloat())

    private fun buildShell() {
        root = FrameLayout(this)
        root.setBackgroundColor(c.bg)
        bodyHolder = FrameLayout(this)
        root.addView(bodyHolder, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        navHolder = FrameLayout(this)
        val nlp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        nlp.gravity = Gravity.BOTTOM
        nlp.setMargins(dp(14), 0, dp(14), dp(14))
        root.addView(navHolder, nlp)
        sheetLayer = FrameLayout(this)
        sheetLayer.visibility = View.GONE
        root.addView(sheetLayer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        rebuild()
    }

    private fun rebuild() {
        bodyHolder.removeAllViews()
        navHolder.removeAllViews()
        previewTick?.let { handler.removeCallbacks(it) }
        val page = when (tab) {
            0 -> buildHome()
            1 -> buildLook()
            2 -> buildIsland()
            else -> buildMore()
        }
        bodyHolder.addView(page)
        navHolder.addView(M3.navBar(this, c, listOf(
            "●" to "Home", "◐" to "Look", "▭" to "Island", "⋯" to "More"
        ), tab) { i ->
            tab = i
            rebuild()
        })
        // fade-in animation
        bodyHolder.alpha = 0f
        bodyHolder.animate().alpha(1f).setDuration(180).start()
    }

    // ---- shared builders --------------------------------------------------------------

    private fun pageHeader(title: String, subtitle: String, hero: Int? = null): LinearLayout {
        val p = UiKit.page(this)
        val head = LinearLayout(this)
        head.orientation = LinearLayout.VERTICAL
        head.setPadding(dp(8), dp(18), dp(8), dp(8))
        head.addView(M3.text(this, title, 30f, c.onBg, bold = true))
        head.addView(M3.text(this, subtitle, 14f, c.onSurfaceVariant), UiKit.lp(topDp = 4, ctx = this))
        p.addView(head)
        if (hero != null) {
            val h = UiKit.hero(this, c, title, subtitle, hero)
            p.addTop(h, 10)
        }
        return p
    }

    private fun section(p: LinearLayout, title: String) {
        val h = M3.sectionHeader(this, c, title)
        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.VERTICAL
        wrap.setPadding(dp(8), dp(22), dp(8), dp(6))
        wrap.addView(h)
        p.addView(wrap)
    }

    private fun card(p: LinearLayout, vararg children: View): LinearLayout {
        val c1 = M3.card(this, c, 22f)
        c1.setPadding(dp(6), dp(8), dp(6), dp(8))
        for (ch in children) c1.addView(ch, UiKit.lp(ctx = this))
        p.addTop(c1, 10)
        return c1
    }

    private fun pillButton(label: String, filled: Boolean = true, onClick: () -> Unit): TextView =
        if (filled) M3.filledButton(this, c, label, onClick) else M3.tonalButton(this, c, label, onClick)

    private fun switchItem(title: String, subtitle: String, key: String, onChange: ((Boolean) -> Unit)? = null): LinearLayout {
        val k = prefs
        val row = M3.switchRow(this, c, title, subtitle, prefs.b(key)) { on ->
            prefs.setB(key, on)
            onChange?.invoke(on)
        }
        return row
    }

    private fun sliderItem(p: LinearLayout, label: String, key: String, min: Int, max: Int, unit: String = "dp", onChange: ((Int) -> Unit)? = null) {
        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.VERTICAL
        val sl = M3.slider(this, c, label, min, max, prefs.i(key).coerceIn(min, max), unit) { v ->
            prefs.setI(key, v)
            onChange?.invoke(v)
        }
        wrap.addView(sl.root)
        // quick -/+ buttons for precision
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.END
        row.setPadding(0, 0, dp(14), dp(4))
        val minus = M3.chip(this, c, "−", false) { sl.set((prefs.i(key) - 1).coerceAtLeast(min)); }
        val plus = M3.chip(this, c, "+", false) { sl.set((prefs.i(key) + 1).coerceAtMost(max)) }
        row.addView(minus)
        row.addView(UiKit.hspace(this, 6))
        row.addView(plus)
        wrap.addView(row)
        p.addTop(wrap, 4)
    }

    private fun openSheet(builder: (LinearLayout) -> Unit) {
        sheetOpen = true
        sheetLayer.visibility = View.VISIBLE
        sheetLayer.removeAllViews()
        val scrim = View(this)
        scrim.setBackgroundColor(0x88000000.toInt())
        scrim.setOnClickListener { closeSheet() }
        sheetLayer.addView(scrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val scroll = ScrollView(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(8), dp(20), dp(30))
        builder(col)
        scroll.addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val sheet = M3.sheet(this, c, scroll)
        val slp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        slp.gravity = Gravity.BOTTOM
        slp.setMargins(dp(8), dp(60), dp(8), 0)
        sheetLayer.addView(sheet, slp)
        sheet.translationY = dp(700).toFloat()
        sheet.animate().translationY(0f).setDuration(260).start()
    }

    private fun closeSheet() {
        if (!sheetOpen) return
        sheetOpen = false
        val sheet = sheetLayer.getChildAt(1)
        if (sheet != null) {
            sheet.animate().translationY(dp(800).toFloat()).setDuration(220).withEndAction {
                sheetLayer.visibility = View.GONE
                sheetLayer.removeAllViews()
            }.start()
        } else {
            sheetLayer.visibility = View.GONE
        }
    }

    override fun onBackPressed() {
        if (sheetOpen) {
            closeSheet()
            return
        }
        if (tab != 0) {
            tab = 0
            rebuild()
            return
        }
        super.onBackPressed()
    }

    // ---- HOME tab ----------------------------------------------------------------------

    private fun buildHome(): View {
        val p = UiKit.page(this)
        val head = LinearLayout(this)
        head.orientation = LinearLayout.VERTICAL
        head.setPadding(dp(8), dp(18), dp(8), dp(8))
        head.addView(M3.text(this, "M Island", 30f, c.onBg, bold = true))
        head.addView(M3.text(this, "Black. Calm. Never in your camera's way.", 14f, c.onSurfaceVariant))
        p.addView(head)

        // live status card
        val statusCard = M3.card(this, c, 24f)
        val st = LinearLayout(this)
        st.orientation = LinearLayout.HORIZONTAL
        st.gravity = Gravity.CENTER_VERTICAL
        st.setPadding(dp(12), dp(10), dp(12), dp(10))
        val dot = View(this)
        val running = IslandService.running && Settings.canDrawOverlays(this)
        val dotColor = if (running) 0xFF30D158.toInt() else c.outlineVariant
        dot.background = M3.circle(dotColor)
        st.addView(dot, LinearLayout.LayoutParams(dp(14), dp(14)))
        val stCol = LinearLayout(this)
        stCol.orientation = LinearLayout.VERTICAL
        stCol.setPadding(dp(12), 0, 0, 0)
        stCol.addView(M3.text(this, if (running) "Island is running" else "Island is off", 16f, c.onSurface, bold = true))
        stCol.addView(M3.text(this, if (running) "Tap Demo to preview, or play music" else "Turn it on below", 12.5f, c.onSurfaceVariant))
        st.addView(stCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        statusCard.addView(st)
        p.addTop(statusCard, 12)

        // big enable switch card
        val onCard = M3.card(this, c, 24f, c.primaryContainer)
        onCard.setPadding(dp(10), dp(8), dp(10), dp(8))
        val onRow = M3.switchRow(this, c, "Island enabled", "Show the floating island", prefs.b("enabled")) { on ->
            if (on) enableIsland() else disableIsland()
            handler.postDelayed({ rebuild() }, 450)
        }
        onCard.addView(onRow)
        p.addTop(onCard, 10)

        // demo buttons
        val demoRow = LinearLayout(this)
        demoRow.orientation = LinearLayout.HORIZONTAL
        demoRow.setPadding(0, dp(4), 0, 0)
        val b1 = pillButton("▶ Demo 60s") { runDemo(60000, IslandService.ACTION_DEMO_LONG) }
        val b2 = M3.tonalButton(this, c, "♪ Demo song") { runDemoSong(60000); rebuild() }
        demoRow.addView(b1, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        demoRow.addView(UiKit.hspace(this, 8))
        demoRow.addView(b2, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        p.addTop(demoRow, 12)

        if (!Settings.canDrawOverlays(this) || !hasNotifAccess()) {
            val warn = M3.card(this, c, 20f, c.errorContainerSafe())
            warn.setPadding(dp(14), dp(12), dp(14), dp(12))
            val msg = ArrayList<String>()
            if (!Settings.canDrawOverlays(this)) msg.add("• Overlay permission")
            if (!hasNotifAccess()) msg.add("• Notification access")
            warn.addView(M3.text(this, "Still needed\n" + msg.joinToString("\n"), 13.5f, c.onError, bold = true))
            val fix = M3.tonalButton(this, c, "Fix permissions with root") { grantWithRoot() }
            warn.addTop(fix, 8)
            p.addTop(warn, 10)
        }

        // quick access
        section(p, "Quick actions")
        val q = M3.card(this, c, 22f)
        q.addView(quickAction("⟳", "Restart SystemUI", "Manual — after toggling the Xiaomi island", { openSheet { col -> buildSystemUiSheet(col) } }))
        q.addView(M3.divider(this, c))
        q.addView(quickAction("◉", "Test the island", "Play the demo song and watch the beat lines", { runDemoSong(60000); rebuild() }))
        q.addView(M3.divider(this, c))
        q.addView(quickAction("◐", "Glow & content size", "Song-colour glow, smaller content, gentle motion", { tab = 1; rebuild() }))
        q.addView(M3.divider(this, c))
        q.addView(quickAction("✚", "Fix permissions", "Grant overlay, notification access and battery", { if (prefs.i("mode") == 2) grantWithRoot() else openOverlaySettings() }))
        p.addTop(q, 10)

        // what's new
        section(p, "What's inside")
        val feat = M3.card(this, c, 22f)
        val feats = listOf(
            "◐  Black island with a song-colour glow",
            "⏱  Stopwatch & timers from any clock app",
            "🔔  Notifications with app icons",
            "◐  Xiaomi Hyper Island killer (root)",
            "♡  Favourites, copy, battery, clock",
            "◌  Confetti, vinyl spin, particles"
        )
        for (f in feats) {
            val tv = M3.text(this, f, 14f, c.onSurface)
            tv.setPadding(dp(16), dp(8), dp(16), dp(8))
            feat.addView(tv)
        }
        p.addTop(feat, 10)

        // preview image
        p.addTop(M3.text(this, "Made for Android 12+ Material You", 13f, c.onSurfaceVariant), 16)
        val look = UiKit.hero(this, c, "Look & Feel", "Choose colors, shapes and motion", R.drawable.hero_q1, 150)
        look.setOnClickListener { tab = 1; rebuild() }
        p.addTop(look, 8)

        return UiKit.scroll(this, p)
    }

    private fun M3.C.errorContainerSafe(): Int = Color.argb(38, Color.red(error), Color.green(error), Color.blue(error))

    private fun quickAction(icon: String, title: String, sub: String, onClick: () -> Unit): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(14), dp(12), dp(14), dp(12))
        val chip = M3.text(this, icon, 17f, c.onSecondaryContainer)
        chip.gravity = Gravity.CENTER
        chip.background = M3.rounded(this, c.secondaryContainer, 12f)
        row.addView(chip, LinearLayout.LayoutParams(dp(40), dp(40)))
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(12), 0, 0, 0)
        col.addView(M3.text(this, title, 15f, c.onSurface, bold = true))
        col.addView(M3.text(this, sub, 12f, c.onSurfaceVariant))
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(M3.text(this, "›", 20f, c.outline))
        row.setOnClickListener { onClick() }
        row.background = M3.withRipple(this, M3.rounded(this, Color.TRANSPARENT, 16f), M3.withAlpha(c.onSurface, 0.08f))
        return row
    }

    // ---- LOOK tab ---------------------------------------------------------------------

    private fun buildLook(): View {
        val p = UiKit.page(this)
        p.addView(UiKit.hero(this, c, "Look & Feel", "Black island, a touch of song colour", R.drawable.hero_q2, 170))

        section(p, "Glow colour")
        val glow = M3.card(this, c, 22f)
        val gDesc = M3.text(this, "The island stays pure black. Only the bottom edge glows — in the colour of the current song's cover art (green cover → green glow, red → red).", 13f, c.onSurfaceVariant)
        gDesc.setPadding(dp(16), dp(8), dp(16), dp(4))
        glow.addView(gDesc)
        val srcRow = LinearLayout(this)
        srcRow.orientation = LinearLayout.HORIZONTAL
        srcRow.setPadding(dp(10), dp(4), dp(10), dp(6))
        for (m in listOf("Song colour" to 0, "Material You" to 1)) {
            srcRow.addView(M3.chip(this, c, m.first, prefs.i("colorSource") == m.second) {
                prefs.setI("colorSource", m.second); rebuild()
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        glow.addView(srcRow)
        val styleRow = LinearLayout(this)
        styleRow.orientation = LinearLayout.HORIZONTAL
        styleRow.setPadding(dp(10), dp(2), dp(10), dp(8))
        for (m in listOf("Bottom glow" to 0, "Soft tint" to 1, "Off" to 2)) {
            styleRow.addView(M3.chip(this, c, m.first, prefs.i("glowStyle") == m.second) {
                prefs.setI("glowStyle", m.second); rebuild()
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        glow.addView(styleRow)
        sliderItem(glow, "Glow size", "glowHeight", 20, 70, "%")
        sliderItem(glow, "Glow strength", "glowIntensity", 20, 100, "%")
        p.addTop(glow, 10)

        section(p, "Content size")
        val cs = M3.card(this, c, 22f)
        val csDesc = M3.text(this, "How big the text, icons and cover art inside the island are. Smaller = more breathing room.", 13f, c.onSurfaceVariant)
        csDesc.setPadding(dp(16), dp(8), dp(16), dp(2))
        cs.addView(csDesc)
        sliderItem(cs, "Content scale", "contentScale", 70, 130, "%")
        p.addTop(cs, 10)

        section(p, "Motion")
        val mot = M3.card(this, c, 22f)
        mot.addView(M3.text(this, "Spring", 14.5f, c.onSurface).apply { setPadding(dp(16), dp(10), 0, 0) })
        val springRow = LinearLayout(this)
        springRow.orientation = LinearLayout.HORIZONTAL
        springRow.setPadding(dp(10), dp(2), dp(10), dp(8))
        for ((i, n) in listOf("Gentle", "Normal", "Snappy").withIndex()) {
            springRow.addView(M3.chip(this, c, n, prefs.i("spring") == i) {
                prefs.setI("spring", i); rebuild()
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        mot.addView(springRow)
        mot.addView(switchItem("Gentle bounce on tap", "Small squish when you tap, a little stronger when you hold", "tapAnim"))
        mot.addView(switchItem("Pop the cover when expanding", "The cover art springs open with the island", "artPop"))
        mot.addView(switchItem("Marquee long titles", "Scroll very long song names", "marquee"))
        mot.addView(switchItem("Confetti on track change", "A few soft particles when the song starts", "confetti"))
        mot.addView(switchItem("Haptics", "Vibrate on interactions", "haptics"))
        mot.addView(switchItem("Calm motion", "No bounce at all, instant changes", "calmMotion"))
        mot.addView(switchItem("Show hint on sleeping pill", "Little dots on the idle pill", "idleHint"))
        p.addTop(mot, 10)

        section(p, "Pill")
        val pill = M3.card(this, c, 22f)
        pill.addView(switchItem("Progress hairline", "Thin progress line along the pill's bottom edge", "pillProgress"))
        pill.addView(switchItem("Auto-collapse", "Close the expanded card by itself", "autoCollapse"))
        sliderItem(pill, "Auto-collapse after", "autoCollapseSecs", 2, 30, "s")
        pill.addView(switchItem("Never hide behind the camera", "The expanded card slides below the camera cutout", "avoidCamera"))
        p.addTop(pill, 10)

        section(p, "Theme")
        val th = M3.card(this, c, 22f)
        val themes = listOf("System" to 0, "Light" to 1, "Dark" to 2)
        val thRow = LinearLayout(this)
        thRow.orientation = LinearLayout.HORIZONTAL
        thRow.setPadding(dp(10), dp(8), dp(10), dp(8))
        for (t in themes) {
            thRow.addView(M3.chip(this, c, t.first, prefs.i("themeMode") == t.second) {
                prefs.setI("themeMode", t.second)
                M3.clearCache()
                recreate()
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        th.addView(thRow)
        val thNote = M3.text(this, "The app uses Material You — your wallpaper colours on Android 12+ (System follows light/dark). The island stays black.", 12f, c.onSurfaceVariant)
        thNote.setPadding(dp(16), 0, dp(16), dp(10))
        th.addView(thNote)
        p.addTop(th, 10)

        return UiKit.scroll(this, p)
    }

    private val pickColors = intArrayOf(
        0xFF00E5A8.toInt(), 0xFF00B0FF.toInt(), 0xFF7C4DFF.toInt(), 0xFFFF4FD8.toInt(), 0xFFFF2E88.toInt(), 0xFFFF9100.toInt(),
        0xFFFFC300.toInt(), 0xFF00E5FF.toInt(), 0xFFB6FF00.toInt(), 0xFF5AC8FA.toInt(), 0xFFFF3D71.toInt(), 0xFFAF52DE.toInt()
    )

    // ---- ISLAND tab ------------------------------------------------------------------

    private fun buildIsland(): View {
        val p = UiKit.page(this)
        val head = LinearLayout(this)
        head.orientation = LinearLayout.VERTICAL
        head.setPadding(dp(8), dp(18), dp(8), dp(4))
        head.addView(M3.text(this, "The Island", 30f, c.onBg, bold = true))
        head.addView(M3.text(this, "Position, size and how it behaves.", 14f, c.onSurfaceVariant))
        p.addView(head)

        // live mini preview — drag inside it to place the island
        val previewCard = M3.card(this, c, 24f, Color.BLACK)
        previewCard.setPadding(dp(10), dp(10), dp(10), dp(10))
        val pv = IslandPreviewView(this, prefs)
        previewCard.addView(pv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(150)))
        p.addTop(previewCard, 10)
        val pvHint = M3.text(this, "Use the sliders below to place it. The island can never be moved by hand — it always stays exactly where the sliders put it.", 12f, c.onSurfaceVariant)
        pvHint.setPadding(dp(8), dp(6), dp(8), 0)
        p.addView(pvHint)
        previewTick = object : Runnable {
            override fun run() {
                pv.mode = (pv.mode + 1) % 3
                handler.postDelayed(this, 1500)
            }
        }
        handler.postDelayed(previewTick!!, 1500)

        section(p, "Position")
        val pos = M3.card(this, c, 22f)
        val btnRow = LinearLayout(this)
        btnRow.orientation = LinearLayout.HORIZONTAL
        btnRow.setPadding(dp(10), dp(8), dp(10), 0)
        for ((i, n) in listOf("Left", "Center", "Right").withIndex()) {
            btnRow.addView(M3.tonalButton(this, c, n) { alignX(i); rebuild() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        pos.addView(btnRow)
        sliderItem(pos, "X position", "x", -600, 600, "dp")
        sliderItem(pos, "Y position (from top)", "y", 0, 1200, "dp")
        val posHint = M3.text(this, "Position is locked: only these sliders (and the presets) can move the island.", 12f, c.onSurfaceVariant)
        posHint.setPadding(dp(16), dp(4), dp(16), dp(8))
        pos.addView(posHint)
        p.addTop(pos, 10)

        section(p, "Size")
        val size = M3.card(this, c, 22f)
        sliderItem(size, "Width (W)", "w", 40, 400)
        sliderItem(size, "Height (H)", "h", 16, 160)
        sliderItem(size, "Expanded width", "ew", 200, 600)
        sliderItem(size, "Expanded height", "eh", 140, 620)
        sliderItem(size, "Info panel width", "bw", 220, 600)
        sliderItem(size, "Info panel height", "bh", 260, 700)
        sliderItem(size, "Corner radius", "corner", 0, 200)
        sliderItem(size, "Scale", "scale", 50, 150, "%")
        val sizesChips = LinearLayout(this)
        sizesChips.orientation = LinearLayout.HORIZONTAL
        sizesChips.setPadding(dp(10), dp(4), dp(10), dp(8))
        for ((n, vals) in listOf(
            "Small" to intArrayOf(100, 30),
            "Normal" to intArrayOf(126, 37),
            "Big" to intArrayOf(150, 44),
            "Huge" to intArrayOf(190, 56)
        )) {
            sizesChips.addView(M3.chip(this, c, n, prefs.i("w") == vals[0]) {
                prefs.setI("w", vals[0]); prefs.setI("h", vals[1]); rebuild()
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        size.addView(sizesChips)
        p.addTop(size, 10)

        section(p, "Behaviour")
        val beh = M3.card(this, c, 22f)
        beh.addView(switchItem("Peek on track change", "Expand briefly when a song starts", "peek"))
        sliderItem(beh, "Peek duration", "peekSecs", 1, 15, "s")
        beh.addView(switchItem("Hide when nothing is running", "Sleep away when idle", "hideIdle"))
        val dragNote = M3.text(this, "Locked: the island never moves by touch, only from the sliders here.", 12f, c.onSurfaceVariant)
        dragNote.setPadding(dp(16), dp(2), dp(16), dp(8))
        beh.addView(dragNote)
        beh.addView(switchItem("Accent colours from album art", "Use album colours for the palette", "tint"))
        p.addTop(beh, 10)

        // advanced sizes hidden away
        section(p, "Reset")
        val reset = M3.card(this, c, 22f)
        val rr = LinearLayout(this)
        rr.orientation = LinearLayout.HORIZONTAL
        rr.setPadding(dp(10), dp(8), dp(10), dp(8))
        rr.addView(M3.tonalButton(this, c, "Reset position") { prefs.setI("x", 0); prefs.setI("y", 11); rebuild() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        rr.addView(M3.tonalButton(this, c, "Reset size") {
            mapOf("w" to 126, "h" to 37, "ew" to 350, "eh" to 180, "bw" to 370, "bh" to 430, "corner" to 40, "scale" to 100)
                .forEach { (k, v) -> prefs.setI(k, v) }
            rebuild()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        reset.addView(rr)
        val rr2 = LinearLayout(this)
        rr2.orientation = LinearLayout.HORIZONTAL
        rr2.setPadding(dp(10), dp(0), dp(10), dp(8))
        rr2.addView(M3.tonalButton(this, c, "Restart the island") {
            restartIsland()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        rr2.addView(M3.tonalButton(this, c, "♪ Test beat") {
            runDemoSong(60000)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        reset.addView(rr2)
        p.addTop(reset, 10)

        return UiKit.scroll(this, p)
    }

    // ---- MORE tab --------------------------------------------------------------------

    private fun buildMore(): View {
        val p = UiKit.page(this)
        val head = LinearLayout(this)
        head.orientation = LinearLayout.VERTICAL
        head.setPadding(dp(8), dp(18), dp(8), dp(4))
        head.addView(M3.text(this, "More", 30f, c.onBg, bold = true))
        head.addView(M3.text(this, "Access, Xiaomi island, apps and cards.", 14f, c.onSurfaceVariant))
        p.addView(head)

        section(p, "Access")
        val acc = M3.card(this, c, 22f)
        acc.addView(quickAction("☝", "Grant permissions with root", if (prefs.i("mode") == 2) "su: overlay + notifications + battery" else "Manual mode — opens overlay settings", {
            if (prefs.i("mode") == 2) grantWithRoot() else openOverlaySettings()
        }))
        acc.addView(M3.divider(this, c))
        acc.addView(quickAction("◉", "Notification access", if (hasNotifAccess()) "Granted ✓" else "Not granted — tap to open settings", {
            try { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } catch (e: Exception) { toast("Settings > Notification access") }
        }))
        acc.addView(M3.divider(this, c))
        acc.addView(quickAction("◌", "Overlay permission", if (Settings.canDrawOverlays(this)) "Granted ✓" else "Not granted — tap to open settings", { openOverlaySettings() }))
        acc.addView(M3.divider(this, c))
        acc.addView(quickAction("⚡", "Disable battery optimisation", "Keeps the island alive in the background", {
            try {
                val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                startActivity(i)
            } catch (e: Exception) { toast("Open Settings > Battery > App battery usage") }
        }))
        acc.addView(M3.divider(this, c))
        acc.addView(M3.switchRow(this, c, "Root mode", "Use su for permissions and Xiaomi control", prefs.i("mode") == 2) { on ->
            prefs.setI("mode", if (on) 2 else 0)
            if (on) checkRoot() else rootState = null
            rebuild()
        })
        acc.addView(M3.divider(this, c))
        acc.addView(switchItem("Start on boot", "Bring the island back after a reboot", "boot"))
        p.addTop(acc, 10)

        // Xiaomi section only on Xiaomi / POCO / Redmi
        if (XiaomiKiller.isXiaomi()) {
            section(p, "Xiaomi Hyper Island")
            val xm = M3.card(this, c, 22f)
            xm.addView(switchItem("Hide Xiaomi's dynamic island", "Turns off Super Island / Hyper Island and keeps it off after reboot", "killXiaomi") { on ->
                if (on) applyXiaomiDisable() else applyXiaomiRestore()
            })
            val xrow = LinearLayout(this)
            xrow.orientation = LinearLayout.HORIZONTAL
            xrow.setPadding(dp(10), dp(8), dp(10), dp(8))
            xrow.addView(M3.tonalButton(this, c, "Hide spotlight") {
                if (spotBusy) { toast("Still running…"); return@tonalButton }
                spotBusy = true
                Privileged.runRoot(XiaomiKiller.spotlightCommands()) { spotBusy = false; toast("Notification spotlight disabled") }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
            xrow.addView(M3.tonalButton(this, c, "Check state") {
                Privileged.runRoot(listOf(XiaomiKiller.statusCommand())) { out -> toast(if (out.isBlank()) "No answer from root" else out.replace("\n", " · ")) }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
            xm.addView(xrow)
            xm.addView(quickAction("⟳", "Restart SystemUI", "Manual — do it after toggling the Xiaomi island", { openSheet { col -> buildSystemUiSheet(col) } }))
            val note = M3.text(this, "Root is required. M Island sets persist.sys.feature.island=false and feature.island.debug=false, installs a small Magisk/KernelSU/APatch module so it survives reboots, and disables per-app Notification spotlight. Restart SystemUI manually with the button so HyperOS reloads the property.", 12.5f, c.onSurfaceVariant)
            note.setPadding(dp(16), dp(6), dp(16), dp(12))
            xm.addView(note)
            p.addTop(xm, 10)
        } else {
            section(p, "Xiaomi Hyper Island")
            val xm = M3.card(this, c, 22f)
            val t = M3.text(this, "This device is not a Xiaomi / Redmi / POCO phone, so the Hyper Island switch is hidden. The rest of the app works everywhere.", 13f, c.onSurfaceVariant)
            t.setPadding(dp(16), dp(14), dp(16), dp(14))
            xm.addView(t)
            p.addTop(xm, 10)
        }

        section(p, "Cards")
        val cards = M3.card(this, c, 22f)
        cards.addView(switchItem("Notifications", "Show status-bar notifications on the island", "notifs"))
        cards.addView(switchItem("Ongoing notifications", "Include ongoing ones (downloads, etc.)", "notifOngoing"))
        cards.addView(switchItem("Stopwatch & timer", "Running clock timers appear as a timer card", "timers"))
        cards.addView(switchItem("Media card in notifications", "Play / pause / next buttons in the shade", "mediaNotif"))
        p.addTop(cards, 10)

        section(p, "Quiet hours")
        val quiet = M3.card(this, c, 22f)
        quiet.addView(switchItem("Hide the island at night", "The island sleeps during your quiet hours", "quietOn"))
        sliderItem(quiet, "From hour (24h)", "quietFrom", 0, 23, "h")
        sliderItem(quiet, "To hour (24h)", "quietTo", 0, 23, "h")
        p.addTop(quiet, 10)

        section(p, "Apps")
        val apps = M3.card(this, c, 22f)
        apps.addView(switchItem("Any media player", "Do not filter by the app list below", "anyPlayer"))
        for (preset in AppMatcher.PRESETS) {
            val cb = android.widget.CheckBox(this)
            cb.text = "${preset.label}  ·  ${preset.kind.name.lowercase()}"
            cb.textSize = 14f
            cb.setTextColor(c.onSurface)
            cb.isChecked = AppMatcher.isEnabled(prefs, preset.pkg)
            cb.buttonTintList = android.content.res.ColorStateList.valueOf(c.primary)
            cb.setPadding(dp(10), dp(4), dp(10), dp(4))
            cb.setOnCheckedChangeListener { _, checked -> AppMatcher.setEnabled(prefs, preset.pkg, checked) }
            apps.addView(cb)
        }
        val addRow = LinearLayout(this)
        addRow.orientation = LinearLayout.HORIZONTAL
        addRow.setPadding(dp(10), dp(4), dp(10), dp(10))
        val input = EditText(this)
        input.hint = "add package, e.g. com.example.music"
        input.textSize = 13.5f
        input.setTextColor(c.onSurface)
        input.setHintTextColor(c.outline)
        input.inputType = InputType.TYPE_CLASS_TEXT
        input.background = M3.rounded(this, c.surfaceContainerHighest, 14f)
        input.setPadding(dp(12), dp(8), dp(12), dp(8))
        addRow.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addRow.addView(M3.filledButton(this, c, "Add") {
            val pkg = input.text.toString().trim()
            if (pkg.isEmpty() || !pkg.contains('.')) toast("Enter a package name like com.example.music")
            else {
                val cur = AppMatcher.extra(prefs).toMutableSet()
                cur.add(pkg)
                prefs.setS("extraApps", cur.joinToString(","))
                input.setText("")
                toast("Added $pkg")
            }
        })
        apps.addView(addRow)
        p.addTop(apps, 10)

        section(p, "Diagnostics")
        val diag = M3.card(this, c, 22f)
        diag.addView(quickAction("⚙", "Run diagnostics", "Check overlay, notification access, service and root", { runDiagnostics() }))
        diag.addView(M3.divider(this, c))
        diag.addView(quickAction("ⓘ", "About", "M Island 4.0 — built on pure Android framework", { openSheet { col -> buildAboutSheet(col) } }))
        p.addTop(diag, 10)

        return UiKit.scroll(this, p)
    }

    // ---- sheets ---------------------------------------------------------------------

    private fun buildSystemUiSheet(col: LinearLayout) {
        col.addView(M3.text(this, "Restart SystemUI", 22f, c.onBg, bold = true))
        col.addView(M3.text(this, "Manual restart — needed after toggling the Xiaomi island or changing its properties. The screen will flash once and your status bar comes back after a second.", 13f, c.onSurfaceVariant), UiKit.lp(topDp = 8, ctx = this))
        col.addTop(M3.filledButton(this, c, "Restart SystemUI now") {
            closeSheet()
            toast("Restarting SystemUI…")
            Privileged.runRoot(listOf(XiaomiKiller.restartSystemUi())) { out -> toast(if (out.isBlank()) "SystemUI restarted" else "SystemUI: $out") }
        }, 18)
        col.addTop(M3.tonalButton(this, c, "Soft restart (pkill -f systemui)") {
            closeSheet()
            Privileged.runRoot(listOf(XiaomiKiller.softRestartSystemUi())) { toast("SystemUI restart requested") }
        }, 8)
        col.addTop(M3.outlinedButton(this, c, "Close") { closeSheet() }, 8)
    }

    private fun buildAboutSheet(col: LinearLayout) {
        col.addView(M3.text(this, "M Island", 22f, c.onBg, bold = true))
        col.addView(M3.text(this, "Version 4.0 — M Island", 13f, c.onSurfaceVariant), UiKit.lp(topDp = 4, ctx = this))
        col.addView(M3.text(this, "A black dynamic island for Android. The bottom edge glows in the colour of the song, it stays exactly where you place it, and it never hides behind the camera. Can also hide the Xiaomi Hyper Island on rooted devices.", 13f, c.onSurfaceVariant), UiKit.lp(topDp = 10, ctx = this))
        col.addView(M3.outlinedButton(this, c, "Close") { closeSheet() }, UiKit.lp(topDp = 14, ctx = this))
    }

    // ---- access ---------------------------------------------------------------------

    private fun hasNotifAccess(): Boolean = try {
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
        enabled.contains(packageName)
    } catch (e: Exception) {
        false
    }

    private fun checkRoot() {
        rootState = null
        Privileged.checkRoot { ok, info ->
            rootState = ok
            if (!ok && info.isNotBlank()) Toast.makeText(this, info, Toast.LENGTH_SHORT).show()
        }
    }

    private fun grantWithRoot() {
        toast("Allow the su prompt…")
        Privileged.runRoot(Privileged.rootCommands(packageName)) { out ->
            val ok = out.contains("uid=0")
            rootState = ok
            toast(if (ok) "Root granted — permissions applied ✓" else "Root was not granted")
            if (ok) {
                notifyNotifierAccess()
                if (prefs.b("killXiaomi")) applyXiaomiDisable()
                if (prefs.b("enabled")) ensureService(null, 0)
                handler.postDelayed({ rebuild() }, 700)
            }
        }
    }

    private fun notifyNotifierAccess() {
        try {
            val cn = android.content.ComponentName(this, MediaListenerService::class.java)
            packageManager.setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            packageManager.setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        } catch (e: Exception) {
        }
    }

    private fun applyXiaomiDisable() {
        if (!XiaomiKiller.isXiaomi()) { toast("Not a Xiaomi device"); return }
        toast("Disabling Xiaomi Super Island (root)…")
        Privileged.runRoot(XiaomiKiller.disableCommands()) {
            Privileged.runRoot(listOf(XiaomiKiller.statusCommand())) { status ->
                val s = status.replace("\n", " · ")
                toast("Done: $s")
                // Restart SystemUI is ALWAYS manual: open the sheet with the button.
                openSheet { col -> buildSystemUiSheet(col) }
            }
        }
    }

    private fun applyXiaomiRestore() {
        toast("Restoring Xiaomi Super Island…")
        Privileged.runRoot(XiaomiKiller.restoreCommands()) {
            toast("Restored — restart SystemUI if it does not come back")
        }
    }

    private fun openOverlaySettings() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            toast("Settings > Apps > M Island > Display over other apps")
        }
    }

    private fun runDiagnostics() {
        val sb = StringBuilder()
        sb.append("Overlay permission: ").append(if (Settings.canDrawOverlays(this)) "✓" else "✗").append('\n')
        sb.append("Notification access: ").append(if (hasNotifAccess()) "✓" else "✗").append('\n')
        sb.append("Island service: ").append(if (IslandService.running) "✓ running" else "✗ stopped").append('\n')
        sb.append("Island enabled pref: ").append(if (prefs.b("enabled")) "✓" else "✗").append('\n')
        sb.append("Overlay error: ").append(if (IslandService.lastError.isEmpty()) "none" else IslandService.lastError).append('\n')
        sb.append("Root: ").append(when (rootState) { true -> "✓ granted"; false -> "✗ denied"; null -> "checking…" }).append('\n')
        sb.append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" (Android ").append(Build.VERSION.RELEASE).append(")\n")
        sb.append("Layout: x=").append(prefs.i("x")).append(" y=").append(prefs.i("y")).append(" w=").append(prefs.i("w")).append(" h=").append(prefs.i("h"))
        openSheet { col ->
            col.addView(M3.text(this, "Diagnostics", 22f, c.onBg, bold = true))
            val tv = M3.text(this, sb.toString(), 13.5f, c.onSurface)
            tv.setLineSpacing(dp(4).toFloat(), 1f)
            col.addView(tv, UiKit.lp(topDp = 10, ctx = this))
            col.addTop(M3.filledButton(this, c, "Fix permissions with root") { closeSheet(); grantWithRoot() }, 14)
            col.addTop(M3.outlinedButton(this, c, "Close") { closeSheet() }, 8)
        }
    }

    // ---- island control ------------------------------------------------------------

    private fun toggleEnabled() {
        if (!prefs.b("enabled")) enableIsland() else disableIsland()
        rebuild()
    }

    private fun enableIsland() {
        prefs.setB("enabled", true)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
        }
        if (!Settings.canDrawOverlays(this)) {
            toast("Grant overlay permission to show the island")
            openOverlaySettings()
            prefs.setB("enabled", false)
            return
        }
        ensureService(null, 0)
        toast("Island enabled")
    }

    /** Stops and re-starts the overlay service so every setting is re-applied. */
    private fun restartIsland() {
        if (!Settings.canDrawOverlays(this)) {
            toast("Grant overlay permission first")
            openOverlaySettings()
            return
        }
        prefs.setB("enabled", true)
        stopService(Intent(this, IslandService::class.java))
        handler.postDelayed({
            ensureService(null, 6)
            toast("Island restarted")
        }, 350)
    }

    private fun disableIsland() {
        prefs.setB("enabled", false)
        stopService(Intent(this, IslandService::class.java))
        toast("Island off")
    }

    private fun ensureService(action: String?, peekSecs: Int) {
        val i = Intent(this, IslandService::class.java)
        if (action != null) i.action = action
        if (peekSecs > 0) IslandService.peekOnNext = peekSecs
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
        } catch (e: Exception) {
            toast(e.message ?: "Could not start the island")
        }
    }

    private fun runDemo(ms: Long, action: String) {
        if (!Settings.canDrawOverlays(this)) {
            toast("Grant overlay permission first")
            openOverlaySettings()
            return
        }
        ensureService(action, 7)
        toast("Demo for ${ms / 1000}s — tap the island to expand")
    }

    private fun runDemoSong(ms: Long) {
        if (!Settings.canDrawOverlays(this)) {
            toast("Grant overlay permission first")
            openOverlaySettings()
            return
        }
        val i = Intent(this, IslandService::class.java)
        i.action = IslandService.ACTION_DEMO_SONG
        i.putExtra(IslandService.EXTRA_SONG, DemoLibrary.randomIndex())
        IslandService.peekOnNext = 7
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
        } catch (e: Exception) {
            toast(e.message ?: "Could not start the island")
        }
        toast("Playing a demo song with real cover art")
    }

    // ---- position helpers -----------------------------------------------------------

    private fun alignX(where: Int) {
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels / dm.density
        val islandW = prefs.i("w") * prefs.i("scale") / 100f
        val margin = 8f
        val x = when (where) {
            0 -> margin + islandW / 2f - screenW / 2f
            2 -> screenW - margin - islandW / 2f - screenW / 2f
            else -> 0f
        }.toInt()
        prefs.setI("x", x)
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}

/**
 * Preview of M Island inside the Island tab: black pill with the song-colour
 * bottom glow, smaller content, cycling idle → compact → expanded. The
 * preview is not draggable — the island's position only ever changes from the
 * sliders below it.
 */
class IslandPreviewView(context: android.content.Context, private val prefs: Prefs) : View(context) {
    var mode = 0
    private val bg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val white = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val glowP = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val txt = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val sub = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9C9CA5.toInt()
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val rect = android.graphics.RectF()
    private val dot = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private var t0 = System.nanoTime()

    private fun dp(v: Float) = v * resources.displayMetrics.density

    /** The demo song colour: green cover → green glow (or Material You when chosen). */
    private fun glowColor(): Int {
        val ctx = context
        return if (prefs.i("colorSource") == 1) M3.colors(ctx).primary else 0xFF34C759.toInt()
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0) return
        val density = resources.displayMetrics.density
        val unit = density * prefs.i("scale") / 100f
        val cs = prefs.i("contentScale").coerceIn(70, 130) / 100f
        val pillW = prefs.i("w") * unit
        val pillH = prefs.i("h") * unit
        val expW = prefs.i("ew") * unit
        val expH = prefs.i("eh") * unit
        val curW = when (mode) { 0 -> pillW; 1 -> pillW + pillH * 1.8f; else -> expW.coerceAtMost(w - 24 * density) }
        val curH = when (mode) { 0, 1 -> pillH; else -> expH.coerceAtMost(h - 24 * density) }
        val left = (w - curW) / 2f
        val top = if (mode == 2) (h - curH) / 2f else 12 * density
        rect.set(left, top, left + curW, top + curH)
        val r = curH / 2f

        // pure black body
        bg.color = 0xFF000000.toInt()
        canvas.drawRoundRect(rect, r, r, bg)

        // bottom glow in the song colour, clipped to the pill
        if (prefs.i("glowStyle") != 2 && mode > 0) {
            val col = glowColor()
            val inten = prefs.i("glowIntensity").coerceIn(20, 100) / 100f
            val topGlow = top + curH * (1f - prefs.i("glowHeight").coerceIn(20, 80) / 100f)
            val g = android.graphics.LinearGradient(0f, topGlow, 0f, top + curH,
                intArrayOf(
                    (col and 0x00FFFFFF),
                    ((0.09f * inten * 255).toInt() shl 24) or (col and 0x00FFFFFF),
                    ((0.66f * inten * 255).toInt() shl 24) or (col and 0x00FFFFFF)
                ), floatArrayOf(0f, 0.55f, 1f), android.graphics.Shader.TileMode.CLAMP)
            glowP.shader = g
            canvas.save()
            canvas.clipRect(left, top, left + curW, top + curH)
            canvas.drawRect(left, topGlow, left + curW, top + curH, glowP)
            canvas.restore()
        }

        if (mode == 0) {
            // sleeping pill: three faint dots
            dot.color = 0x55FFFFFF
            for (i in -1..1) canvas.drawCircle(left + curW / 2f + i * 6 * density, top + curH / 2f, 1.5f * density, dot)
        } else {
            // cover circle on the left, small text, all scaled by contentScale
            val m = 5 * unit
            val artS = curH - 2 * m
            rect.set(left + m, top + m, left + m + artS, top + curH - m)
            white.color = 0xFF1C1C1E.toInt()
            canvas.drawRoundRect(rect, artS / 2f, artS / 2f, white)
            white.color = 0xFF34C759.toInt()
            canvas.drawCircle(rect.centerX(), rect.centerY(), rect.width() * 0.3f, white)

            val tx = left + m + artS + 7 * cs * density
            txt.textSize = 11f * cs * density
            canvas.drawText("Now playing", tx, top + curH * 0.45f, txt)
            sub.textSize = 9f * cs * density
            canvas.drawText("M Island", tx, top + curH * 0.80f, sub)

            // hairline progress
            if (prefs.b("pillProgress")) {
                val frac = ((System.nanoTime() - t0) / 1_000_000_000.0 * 0.05 % 1.0).toFloat()
                dot.color = glowColor()
                canvas.drawRoundRect(left + m, top + curH - 2.6f * density, left + m + (curW - 2 * m) * frac, top + curH - 1.4f * density, 0.6f * density, 0.6f * density, dot)
            }
        }
        // little state dots under the preview
        for (i in 0 until 3) {
            dot.color = if (i == mode) Color.WHITE else 0x44FFFFFF
            canvas.drawCircle(w / 2f + (i - 1) * 12 * density, h - 7 * density, 3f * density, dot)
        }
        invalidate()
    }
}
