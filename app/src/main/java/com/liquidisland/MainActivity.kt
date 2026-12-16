package com.liquidisland

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    companion object {
        private const val REQ_NOTIF = 11
        private val ACCENT = 0xFF0A84FF.toInt()
        private val DIM = 0xFF8E8E93.toInt()
    }

    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private lateinit var statusView: TextView
    private lateinit var grantOut: TextView
    private lateinit var grantBtn: Button
    private lateinit var notifBtn: Button
    private lateinit var xiaomiBox: LinearLayout
    private lateinit var spotOut: TextView
    private lateinit var extraOut: TextView
    private lateinit var swatches: LinearLayout

    private var rootState: Boolean? = null
    private var xSetter: ((Int) -> Unit)? = null
    private var ySetter: ((Int) -> Unit)? = null
    private var custom: IntArray = intArrayOf(0xFF00E5A8.toInt(), 0xFF00B0FF.toInt(), 0xFF7C4DFF.toInt())
    private var spotBusy = false

    // ---- small helpers ------------------------------------------------------------------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun rowLp(): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.setMargins(0, dp(10), 0, 0)
        return lp
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun notifyNotifierAccess() {
        try {
            // Toggling the listener component makes the system re-bind it right away.
            val cn = android.content.ComponentName(this, MediaListenerService::class.java)
            val pm = packageManager
            pm.setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            pm.setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        } catch (e: Exception) {
        }
    }

    // ---- lifecycle -----------------------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        custom = intArrayOf(prefs.i("custom1"), prefs.i("custom2"), prefs.i("custom3"))
        buildUi()
        if (prefs.i("mode") == 2) checkRoot()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        if (prefs.b("enabled") && Settings.canDrawOverlays(this) && !IslandService.running) {
            ensureService(null, 0)
        }
    }

    // ---- UI builders ---------------------------------------------------------------------

    private fun heading(text: String) {
        val tv = TextView(this)
        tv.text = text.uppercase()
        tv.textSize = 13f
        tv.setTextColor(ACCENT)
        tv.setTypeface(Typeface.DEFAULT_BOLD)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.setMargins(0, dp(26), 0, 0)
        content.addView(tv, lp)
    }

    private fun body(text: String) {
        val tv = TextView(this)
        tv.text = text
        tv.textSize = 13f
        tv.setTextColor(DIM)
        val lp = rowLp()
        lp.setMargins(0, dp(6), 0, 0)
        content.addView(tv, lp)
    }

    private fun card(): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(14), dp(6), dp(14), dp(12))
        val bg = android.graphics.drawable.GradientDrawable()
        bg.setColor(0x14FFFFFF)
        bg.cornerRadius = dp(16).toFloat()
        c.background = bg
        val lp = rowLp()
        lp.setMargins(0, dp(10), 0, 0)
        content.addView(c, lp)
        return c
    }

    private fun button(text: String, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = text
        b.isAllCaps = false
        b.setOnClickListener { onClick() }
        return b
    }

    private fun buttonRow(vararg buttons: Button) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        buttons.forEach { b ->
            row.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        content.addView(row, rowLp())
    }

    private fun switchRow(label: String, key: String, parent: LinearLayout = content, onChange: ((Boolean) -> Unit)? = null): Switch {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val tv = TextView(this)
        tv.text = label
        tv.textSize = 15f
        row.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(this)
        sw.isChecked = prefs.b(key)
        sw.setOnCheckedChangeListener { _, checked ->
            prefs.setB(key, checked)
            onChange?.invoke(checked)
        }
        row.addView(sw)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.setMargins(0, dp(8), 0, 0)
        parent.addView(row, lp)
        return sw
    }

    private fun sliderRow(label: String, key: String, min: Int, max: Int, unit: String = "dp", parent: LinearLayout = content): (Int) -> Unit {
        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.VERTICAL

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val name = TextView(this)
        name.text = label
        name.textSize = 15f
        val valTv = TextView(this)
        valTv.textSize = 15f
        valTv.setTextColor(ACCENT)
        valTv.gravity = Gravity.END
        head.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(valTv)

        val bar = SeekBar(this)
        bar.max = max - min
        var current = prefs.i(key).coerceIn(min, max)
        bar.progress = current - min

        fun show(v: Int) {
            valTv.text = if (unit == "%") "$v%" else "$v $unit"
        }
        show(current)

        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val v = min + progress
                if (v == current) return
                current = v
                show(v)
                if (fromUser) prefs.setI(key, v)
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        wrap.addView(head)
        wrap.addView(bar)
        val lp = rowLp()
        lp.setMargins(0, dp(8), 0, 0)
        parent.addView(wrap, lp)

        return { v ->
            val c = v.coerceIn(min, max)
            current = c
            bar.progress = c - min
            show(c)
            prefs.setI(key, c)
        }
    }

    private fun choiceRow(
        label: String,
        key: String,
        options: List<Pair<String, Int>>,
        vertical: Boolean = false,
        onChange: ((Int) -> Unit)? = null
    ) {
        if (label.isNotEmpty()) {
            val tv = TextView(this)
            tv.text = label
            tv.textSize = 15f
            content.addView(tv, rowLp())
        }

        val rg = RadioGroup(this)
        rg.orientation = if (vertical) RadioGroup.VERTICAL else RadioGroup.HORIZONTAL
        val cur = prefs.i(key)
        options.forEach { (text, value) ->
            val rb = RadioButton(this)
            rb.id = View.generateViewId()
            rb.text = text
            rb.textSize = 13f
            rb.isAllCaps = false
            rb.tag = value
            val rlp = if (vertical) RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            else RadioGroup.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            rg.addView(rb, rlp)
            if (value == cur) rg.check(rb.id)
        }
        rg.setOnCheckedChangeListener { group, id ->
            val rb = group.findViewById<RadioButton>(id)
            val v = rb?.tag as? Int ?: return@setOnCheckedChangeListener
            prefs.setI(key, v)
            onChange?.invoke(v)
        }
        content.addView(rg, rowLp())
    }

    // ---- screen --------------------------------------------------------------------------

    private fun buildUi() {
        val scroll = ScrollView(this)
        scroll.isFillViewport = true
        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(dp(20), dp(12), dp(20), dp(40))
        scroll.addView(
            content,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        setContentView(scroll)

        val title = TextView(this)
        title.text = "Liquid Island"
        title.textSize = 26f
        title.setTypeface(Typeface.DEFAULT_BOLD)
        content.addView(title)

        val sub = TextView(this)
        sub.text = "Grant root, hide the Xiaomi dynamic island, pick where the island sits and how big it is."
        sub.textSize = 14f
        sub.setTextColor(DIM)
        val subLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        subLp.setMargins(0, dp(6), 0, 0)
        content.addView(sub, subLp)

        // ---- ACCESS ------------------------------------------------------------------
        heading("Access")
        choiceRow("Access mode", "mode", listOf("Root" to 2, "Manual" to 0), onChange = { v ->
            refreshStatus()
            if (v == 2) checkRoot()
        })

        grantBtn = button("Grant permissions with root") { grantWithRoot() }
        content.addView(grantBtn, rowLp())

        notifBtn = button("Open notification access settings") {
            try {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            } catch (e: Exception) {
                toast("Settings > Notification access")
            }
        }
        content.addView(notifBtn, rowLp())

        statusView = TextView(this)
        statusView.setTextColor(DIM)
        statusView.textSize = 14f
        statusView.setLineSpacing(dp(2).toFloat(), 1f)
        content.addView(statusView, rowLp())

        grantOut = TextView(this)
        grantOut.textSize = 13f
        grantOut.setTextColor(DIM)
        content.addView(grantOut, rowLp())

        // ---- XIAOMI ------------------------------------------------------------------
        heading("Xiaomi Hyper Island")
        body("When root is available, Liquid Island turns off Xiaomi's own dynamic island (Super Island / Hyper Island) and keeps it off after reboots, so only this island shows.")
        xiaomiBox = card()
        switchRow("Hide Xiaomi's dynamic island (needs root)", "killXiaomi", xiaomiBox) { on ->
            if (on) applyXiaomiDisable() else applyXiaomiRestore()
        }
        val spotBtn = button("Disable per-app Notification spotlight") {
            if (spotBusy) {
                toast("Still running…")
            } else {
                spotBusy = true
                spotOut.text = "Disabling spotlight on every installed app…"
                Privileged.runRoot(XiaomiKiller.spotlightCommands()) {
                    spotBusy = false
                    spotOut.text = if (it.isBlank() || it.lowercase().contains("denied")) {
                        "Notification spotlight disabled for all apps"
                    } else {
                        "Notification spotlight disabled for all apps"
                    }
                }
            }
        }
        xiaomiBox.addView(spotBtn, rowLp())
        val checkBtn = button("Check Xiaomi island state") {
            spotOut.text = "Reading properties…"
            Privileged.runRoot(listOf(XiaomiKiller.statusCommand())) { out ->
                spotOut.text = if (out.isBlank()) "No answer from root" else out.replace("\n", " · ")
            }
        }
        xiaomiBox.addView(checkBtn, rowLp())
        spotOut = TextView(this)
        spotOut.textSize = 13f
        spotOut.setTextColor(DIM)
        xiaomiBox.addView(spotOut, rowLp())

        // ---- ISLAND ------------------------------------------------------------------
        heading("Island")
        switchRow("Island enabled", "enabled") { on -> onEnabledChanged(on) }
        buttonRow(
            button("Demo 15s") { runDemo(15000, IslandService.ACTION_DEMO) },
            button("Demo 60s") { runDemo(60000, IslandService.ACTION_DEMO_LONG) }
        )
        buttonRow(
            button("Reset position") { resetPosition() },
            button("Reset size") { resetSize() }
        )
        body("Changes apply live, even while the island is visible. While it is awake you can drag it with your finger; the new position is saved automatically.")

        // ---- POSITION ----------------------------------------------------------------
        heading("Position")
        body("X is the offset from the horizontal centre (negative = left, positive = right). Y is the distance from the top of the screen.")
        buttonRow(
            button("Left") { alignX(0) },
            button("Center") { alignX(1) },
            button("Right") { alignX(2) }
        )
        xSetter = sliderRow("X position", "x", -600, 600, "dp")
        ySetter = sliderRow("Y position (from top)", "y", 0, 1200, "dp")

        // ---- SIZE --------------------------------------------------------------------
        heading("Size")
        body("W and H are the sleeping pill. Expanded applies to the player; the info panel opens on the second tap.")
        sliderRow("Width (W)", "w", 40, 400, "dp")
        sliderRow("Height (H)", "h", 16, 160, "dp")
        sliderRow("Expanded width", "ew", 200, 600, "dp")
        sliderRow("Expanded height", "eh", 140, 620, "dp")
        sliderRow("Info panel width", "bw", 220, 600, "dp")
        sliderRow("Info panel height", "bh", 260, 700, "dp")
        sliderRow("Corner radius", "corner", 0, 200, "dp")
        sliderRow("Scale", "scale", 50, 150, "%")

        // ---- COLORS ------------------------------------------------------------------
        heading("Colors")
        body("Colours rotate and glow while a song plays. Choose where they come from.")
        choiceRow("Palette", "paletteMode", listOf(
            "Album art colours" to 0, "Aurora" to 1, "Neon" to 2, "Sunset" to 3, "Custom colours" to 4
        ), vertical = true, onChange = { v -> refreshSwatches() })
        swatches = LinearLayout(this)
        swatches.orientation = LinearLayout.HORIZONTAL
        content.addView(swatches, rowLp())
        switchRow("Animated colour glow", "colorPulse")

        // ---- STYLE -------------------------------------------------------------------
        heading("Style & motion")
        choiceRow("Spring", "spring", listOf("Soft" to 0, "Normal" to 1, "Snappy" to 2), onChange = { })
        switchRow("Peek when the track changes", "peek")
        sliderRow("Peek duration", "peekSecs", 1, 15, "s")
        switchRow("Hide when nothing is running", "hideIdle")
        switchRow("Jelly press animation", "tapAnim")
        switchRow("Accent colours from album art", "tint")
        switchRow("Equalizer bars", "eq")
        switchRow("Drag the island to move it", "drag")

        // ---- CONTENT -----------------------------------------------------------------
        heading("Cards")
        switchRow("Notifications", "notifs")
        switchRow("Ongoing notifications", "notifOngoing")
        switchRow("Stopwatch & timer from the Clock app", "timers")
        body("A running stopwatch or countdown in any clock app appears on the island. Tap it once for the timer card, twice for the full info panel.")

        // ---- APPS --------------------------------------------------------------------
        heading("Apps")
        body("Pick which apps show up. Spotify and Lark are on by default.")
        switchRow("Any media player", "anyPlayer")
        for (p in AppMatcher.PRESETS) {
            val cb = CheckBox(this)
            cb.text = "${p.label}  ·  ${p.kind.name.lowercase()}"
            cb.textSize = 14f
            cb.isChecked = AppMatcher.isEnabled(prefs, p.pkg)
            cb.setOnCheckedChangeListener { _, checked -> AppMatcher.setEnabled(prefs, p.pkg, checked) }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.setMargins(0, dp(2), 0, 0)
            content.addView(cb, lp)
        }

        val addRow = LinearLayout(this)
        addRow.orientation = LinearLayout.HORIZONTAL
        val pkgInput = EditText(this)
        pkgInput.hint = "package name, e.g. com.example.music"
        pkgInput.textSize = 14f
        addRow.addView(pkgInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val addBtn = button("Add") {
            val pkg = pkgInput.text.toString().trim()
            if (pkg.isEmpty() || !pkg.contains('.')) {
                toast("Enter a package name like com.example.music")
            } else {
                val cur = AppMatcher.extra(prefs).toMutableSet()
                cur.add(pkg)
                prefs.setS("extraApps", cur.joinToString(","))
                pkgInput.setText("")
                extraOut.text = "Added apps: " + cur.joinToString(", ")
            }
        }
        addRow.addView(addBtn)
        content.addView(addRow, rowLp())
        extraOut = TextView(this)
        extraOut.textSize = 13f
        extraOut.setTextColor(DIM)
        extraOut.text = "Added apps: " + AppMatcher.extra(prefs).joinToString(", ").ifEmpty { "none" }
        content.addView(extraOut, rowLp())

        refreshSwatches()
    }

    private fun refreshSwatches() {
        swatches.removeAllViews()
        val mode = prefs.i("paletteMode")
        if (mode != 4) {
            val pal = when (mode) {
                0 -> Palette.AURORA
                1 -> Palette.AURORA
                2 -> Palette.NEON
                else -> Palette.SUNSET
            }
            val label = TextView(this)
            label.text = if (mode == 0) "Album colours: extracted from the cover art of the song" else "Preview"
            label.textSize = 13f
            label.setTextColor(DIM)
            swatches.addView(label)
            if (mode != 0) addSwatches(pal)
            return
        }
        for (i in 0 until 3) {
            val sw = View(this)
            val bg = android.graphics.drawable.GradientDrawable()
            bg.setColor(custom[i])
            bg.cornerRadius = dp(10).toFloat()
            bg.setStroke(dp(1), 0x33FFFFFF)
            sw.background = bg
            val lp = LinearLayout.LayoutParams(dp(34), dp(34))
            lp.setMargins(dp(4), dp(4), dp(8), dp(4))
            sw.setOnClickListener {
                custom[i] = nextPresetColor(custom[i])
                prefs.setI("custom" + (i + 1), custom[i])
                refreshSwatches()
            }
            swatches.addView(sw, lp)
        }
        val label = TextView(this)
        label.text = "Tap a swatch to cycle colours"
        label.textSize = 13f
        label.setTextColor(DIM)
        label.gravity = Gravity.CENTER_VERTICAL
        swatches.addView(label)
    }

    private fun addSwatches(pal: IntArray) {
        for (c in pal) {
            val sw = View(this)
            val bg = android.graphics.drawable.GradientDrawable()
            bg.setColor(c)
            bg.cornerRadius = dp(10).toFloat()
            sw.background = bg
            val lp = LinearLayout.LayoutParams(dp(28), dp(28))
            lp.setMargins(dp(4), dp(8), dp(4), dp(4))
            swatches.addView(sw, lp)
        }
    }

    private fun nextPresetColor(prev: Int): Int {
        val presets = intArrayOf(
            0xFF00E5A8.toInt(), 0xFF00B0FF.toInt(), 0xFF7C4DFF.toInt(), 0xFFFF4FD8.toInt(),
            0xFFFF2E88.toInt(), 0xFFFF9100.toInt(), 0xFFFFC300.toInt(), 0xFF00E5FF.toInt(),
            0xFFB6FF00.toInt(), 0xFF5AC8FA.toInt(), 0xFFFF3D71.toInt(), 0xFFAF52DE.toInt()
        )
        val i = presets.indexOf(prev)
        return presets[(i + 1) % presets.size]
    }

    // ---- access & grants ---------------------------------------------------------------

    private fun hasNotifAccess(): Boolean = try {
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
        enabled.contains(packageName)
    } catch (e: Exception) {
        false
    }

    private fun refreshStatus() {
        val overlay = Settings.canDrawOverlays(this)
        val notif = hasNotifAccess()
        val sb = StringBuilder()
        sb.append("Overlay permission: ").append(if (overlay) "granted ✓" else "not granted ✗")
        sb.append('\n').append("Notification access: ").append(if (notif) "granted ✓" else "not granted ✗")
        if (prefs.i("mode") == 2) {
            sb.append('\n').append("Root (su): ").append(
                when (rootState) {
                    true -> "granted ✓"
                    false -> "not granted ✗"
                    null -> "checking…"
                }
            )
        }
        if (XiaomiKiller.isXiaomi()) {
            sb.append('\n').append("Xiaomi device: ").append(if (prefs.b("killXiaomi")) "Hyper Island hides when root is granted" else "Hyper Island untouched")
        }
        statusView.text = sb.toString()

        val mode = prefs.i("mode")
        grantBtn.text = if (mode == 2) "Grant permissions with root" else "Open overlay permission settings"
        notifBtn.visibility = if (mode == 0) View.VISIBLE else View.GONE
    }

    private fun checkRoot() {
        rootState = null
        refreshStatus()
        Privileged.checkRoot { ok, info ->
            rootState = ok
            if (!ok) grantOut.text = info
            refreshStatus()
        }
    }

    private fun grantWithRoot() {
        grantOut.text = "Requesting root — allow the su prompt…"
        Privileged.runRoot(Privileged.rootCommands(packageName)) { out ->
            val ok = out.contains("uid=0")
            rootState = ok
            grantOut.text = when {
                ok -> "Root granted — permissions applied"
                out.isBlank() -> "Root was not granted"
                else -> "Root was not granted\n$out"
            }
            refreshStatus()
            if (ok) {
                notifyNotifierAccess()
                if (prefs.b("killXiaomi")) applyXiaomiDisable()
                if (prefs.b("enabled") && Settings.canDrawOverlays(this)) ensureService(null, 0)
            }
        }
    }

    private fun applyXiaomiDisable() {
        if (!XiaomiKiller.isXiaomi()) {
            spotOut.text = "This is not a Xiaomi device — nothing to hide."
            return
        }
        spotOut.text = "Disabling Xiaomi Super Island (root)…"
        Privileged.runRoot(XiaomiKiller.disableCommands()) { out ->
            Privileged.runRoot(listOf(XiaomiKiller.statusCommand())) { status ->
                spotOut.text = "Root status: " + (if (rootState == true) "yes" else "unknown") + "\n" + status.replace("\n", " · ")
                if (out.isNotBlank()) spotOut.text = spotOut.text.toString() + "\n" + out
            }
            refreshStatus()
        }
    }

    private fun applyXiaomiRestore() {
        if (!XiaomiKiller.isXiaomi()) return
        spotOut.text = "Restoring Xiaomi Super Island…"
        Privileged.runRoot(XiaomiKiller.restoreCommands()) {
            Privileged.runRoot(listOf(XiaomiKiller.statusCommand())) { status ->
                spotOut.text = "Restored\n" + status.replace("\n", " · ")
            }
            refreshStatus()
        }
    }

    private fun openOverlaySettings() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            toast("Settings > Apps > Liquid Island > Display over other apps")
        }
    }

    // ---- island control -----------------------------------------------------------------

    private fun onEnabledChanged(on: Boolean) {
        if (on) {
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
            }
            if (!Settings.canDrawOverlays(this)) {
                toast("Grant overlay permission to show the island")
                openOverlaySettings()
            } else {
                ensureService(null, 0)
            }
        } else {
            stopService(Intent(this, IslandService::class.java))
        }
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
        toast("Demo track for ${ms / 1000} seconds")
    }

    // ---- position helpers ---------------------------------------------------------------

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
        xSetter?.invoke(x)
    }

    private fun resetPosition() {
        xSetter?.invoke(0)
        ySetter?.invoke(11)
    }

    private fun resetSize() {
        listOf("w" to 126, "h" to 37, "ew" to 350, "eh" to 180, "bw" to 370, "bh" to 430,
            "corner" to 40, "scale" to 100).forEach { (k, v) -> prefs.setI(k, v) }
        toast("Size reset — reopen the app to see new slider values")
    }
}
