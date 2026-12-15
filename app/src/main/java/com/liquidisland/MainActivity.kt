package com.liquidisland

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import rikka.shizuku.Shizuku

class MainActivity : Activity() {

    companion object {
        private const val REQ_NOTIF = 11
        private const val REQ_SHIZUKU = 12
        private val ACCENT = 0xFF0A84FF.toInt()
        private val DIM = 0xFF8E8E93.toInt()
    }

    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private lateinit var statusView: TextView
    private lateinit var grantOut: TextView
    private lateinit var grantBtn: Button
    private lateinit var notifBtn: Button

    private var rootState: Boolean? = null
    private var xSetter: ((Int) -> Unit)? = null
    private var ySetter: ((Int) -> Unit)? = null

    private val shizukuListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == REQ_SHIZUKU) {
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                grantWithShizuku()
            } else {
                grantOut.text = "Shizuku permission denied"
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        buildUi()
        try {
            Shizuku.addRequestPermissionResultListener(shizukuListener)
        } catch (_: Throwable) {
        }
        if (prefs.i("mode") == 2) checkRoot()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        if (prefs.b("enabled") && Settings.canDrawOverlays(this) && !IslandService.running) {
            ensureService(null)
        }
    }

    override fun onDestroy() {
        try {
            Shizuku.removeRequestPermissionResultListener(shizukuListener)
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    // ---- UI ----------------------------------------------------------------------------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun rowLp(): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.setMargins(0, dp(10), 0, 0)
        return lp
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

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

    private fun switchRow(label: String, key: String, onChange: ((Boolean) -> Unit)? = null) {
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
        content.addView(row, rowLp())
    }

    private fun sliderRow(label: String, key: String, min: Int, max: Int, unit: String = "dp"): (Int) -> Unit {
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
        content.addView(wrap, rowLp())

        return { v ->
            val c = v.coerceIn(min, max)
            current = c
            bar.progress = c - min
            show(c)
            prefs.setI(key, c)
        }
    }

    private fun choiceRow(label: String, key: String, options: List<Pair<String, Int>>) {
        val tv = TextView(this)
        tv.text = label
        tv.textSize = 15f
        content.addView(tv, rowLp())

        val rg = RadioGroup(this)
        rg.orientation = RadioGroup.HORIZONTAL
        val cur = prefs.i(key)
        options.forEach { (text, value) ->
            val rb = RadioButton(this)
            rb.id = View.generateViewId()
            rb.text = text
            rb.textSize = 14f
            rb.isAllCaps = false
            rb.tag = value
            rg.addView(rb, RadioGroup.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (value == cur) rg.check(rb.id)
        }
        rg.setOnCheckedChangeListener { group, id ->
            val rb = group.findViewById<RadioButton>(id)
            val v = rb?.tag as? Int ?: return@setOnCheckedChangeListener
            prefs.setI(key, v)
            onChoiceChanged(key, v)
        }
        content.addView(rg, rowLp())
    }

    private fun onChoiceChanged(key: String, value: Int) {
        if (key == "mode") {
            refreshStatus()
            if (value == 2) checkRoot()
        }
    }

    private fun buildUi() {
        val scroll = ScrollView(this)
        scroll.isFillViewport = true
        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(dp(20), dp(12), dp(20), dp(32))
        scroll.addView(
            content,
            ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        setContentView(scroll)

        val title = TextView(this)
        title.text = "Liquid Island"
        title.textSize = 26f
        title.setTypeface(Typeface.DEFAULT_BOLD)
        content.addView(title)

        val sub = TextView(this)
        sub.text = "Grant root so the app can enable its own permissions, then choose where the island sits and its size."
        sub.textSize = 14f
        sub.setTextColor(DIM)
        val subLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        subLp.setMargins(0, dp(6), 0, 0)
        content.addView(sub, subLp)

        // ---- ACCESS ------------------------------------------------------------------
        heading("Access")
        choiceRow("Access mode", "mode", listOf("Root" to 2, "Shizuku" to 1, "Manual" to 0))

        grantBtn = button("Grant permissions with root") { onGrantClick() }
        content.addView(grantBtn, rowLp())

        notifBtn = button("Open notification access settings") {
            try {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            } catch (e: Exception) {
                toast("Open Settings > Notification access")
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

        // ---- ISLAND ------------------------------------------------------------------
        heading("Island")
        switchRow("Island enabled", "enabled") { on -> onEnabledChanged(on) }
        buttonRow(button("Show demo") { runDemo() }, button("Reset position") { resetPosition() })
        body("The demo plays a fake track for 15 seconds so you can preview the island without music. Changes to position and size apply live, even while the island is visible.")

        // ---- POSITION ----------------------------------------------------------------
        heading("Position")
        body("Presets snap the sleeping pill to the left, centre or right. X is the offset from the horizontal centre (negative = left, positive = right). Y is the distance from the top of the screen.")
        buttonRow(
            button("Left") { alignX(0) },
            button("Center") { alignX(1) },
            button("Right") { alignX(2) }
        )
        xSetter = sliderRow("X position", "x", -600, 600, "dp")
        ySetter = sliderRow("Y position (from top)", "y", 0, 1200, "dp")

        // ---- SIZE --------------------------------------------------------------------
        heading("Size")
        body("W and H are the idle pill. Expanded width and height apply when the player opens.")
        sliderRow("Width (W)", "w", 40, 400, "dp")
        sliderRow("Height (H)", "h", 16, 160, "dp")
        sliderRow("Expanded width", "ew", 200, 600, "dp")
        sliderRow("Expanded height", "eh", 140, 620, "dp")
        sliderRow("Corner radius", "corner", 0, 200, "dp")
        sliderRow("Scale", "scale", 50, 150, "%")

        // ---- STYLE -------------------------------------------------------------------
        heading("Style")
        choiceRow("Spring", "spring", listOf("Soft" to 0, "Normal" to 1, "Snappy" to 2))
        switchRow("Peek when the track changes", "peek")
        sliderRow("Peek duration", "peekSecs", 1, 15, "s")
        switchRow("Hide when nothing is playing", "hideIdle")
        switchRow("Jelly press animation", "tapAnim")
        switchRow("Accent tint from album art", "tint")
        switchRow("Equalizer bars", "eq")

        // ---- PLAYERS -----------------------------------------------------------------
        heading("Players")
        switchRow("Spotify", "spotify")
        switchRow("Lark Player", "lark")
        switchRow("Any media player", "anyPlayer")
    }

    // ---- access & grants ---------------------------------------------------------------

    private fun hasNotifAccess(): Boolean = try {
        NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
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
        statusView.text = sb.toString()

        val mode = prefs.i("mode")
        grantBtn.text = when (mode) {
            2 -> "Grant permissions with root"
            1 -> "Grant permissions with Shizuku"
            else -> "Open overlay permission settings"
        }
        notifBtn.visibility = if (mode == 0) View.VISIBLE else View.GONE
    }

    private fun onGrantClick() {
        when (prefs.i("mode")) {
            2 -> grantWithRoot()
            1 -> grantWithShizuku()
            else -> openOverlaySettings()
        }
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
            if (ok && prefs.b("enabled") && Settings.canDrawOverlays(this)) ensureService(null)
        }
    }

    private fun grantWithShizuku() {
        try {
            if (!Shizuku.pingBinder()) {
                grantOut.text = "Shizuku is not running. Start Shizuku first, then tap again."
                return
            }
            if (Shizuku.isPreV11()) {
                grantOut.text = "Shizuku v11 or newer is required."
                return
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                grantOut.text = "Allow the Shizuku prompt…"
                Shizuku.requestPermission(REQ_SHIZUKU)
                return
            }
            grantOut.text = "Running Shizuku commands…"
            Privileged.runShizuku(this, Privileged.commands(packageName)) { out ->
                val bad = out.contains("Exception", true) || out.contains("error", true) ||
                    out.contains("denied", true) || out.contains("not found", true)
                grantOut.text = if (bad) "Shizuku: $out" else "Permissions granted with Shizuku"
                refreshStatus()
                if (!bad && prefs.b("enabled") && Settings.canDrawOverlays(this)) ensureService(null)
            }
        } catch (e: Throwable) {
            grantOut.text = "Shizuku error: ${e.message}"
        }
    }

    private fun openOverlaySettings() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            toast("Open Settings > Apps > Liquid Island > Display over other apps")
        }
    }

    // ---- island control -----------------------------------------------------------------

    private fun onEnabledChanged(on: Boolean) {
        if (on) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
            }
            if (!Settings.canDrawOverlays(this)) {
                toast("Grant overlay permission to show the island")
                openOverlaySettings()
            } else {
                ensureService(null)
            }
        } else {
            stopService(Intent(this, IslandService::class.java))
        }
    }

    private fun ensureService(action: String?) {
        val i = Intent(this, IslandService::class.java)
        if (action != null) i.action = action
        try {
            ContextCompat.startForegroundService(this, i)
        } catch (e: Exception) {
            toast(e.message ?: "Could not start the island")
        }
    }

    private fun runDemo() {
        if (!Settings.canDrawOverlays(this)) {
            toast("Grant overlay permission first")
            openOverlaySettings()
            return
        }
        ensureService(IslandService.ACTION_DEMO)
        toast("Demo track for 15 seconds")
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
}
