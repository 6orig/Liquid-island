package com.liquidisland

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.OvalShape
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/**
 * Material You design system built directly on the framework: the palette
 * comes from @color/m3_* which is the system Monet palette on Android 12+
 * (values-v31) and a Material 3 baseline everywhere else. Includes a light /
 * dark / system mode override that does not need the AppCompat library.
 */
object M3 {
    data class C(
        val primary: Int,
        val onPrimary: Int,
        val primaryContainer: Int,
        val onPrimaryContainer: Int,
        val secondary: Int,
        val onSecondary: Int,
        val secondaryContainer: Int,
        val onSecondaryContainer: Int,
        val tertiary: Int,
        val onTertiary: Int,
        val tertiaryContainer: Int,
        val onTertiaryContainer: Int,
        val surface: Int,
        val onSurface: Int,
        val onSurfaceVariant: Int,
        val surfaceVariant: Int,
        val surfaceContainer: Int,
        val surfaceContainerHigh: Int,
        val surfaceContainerHighest: Int,
        val surfaceContainerLow: Int,
        val outline: Int,
        val outlineVariant: Int,
        val error: Int,
        val onError: Int,
        val bg: Int,
        val onBg: Int,
        val dark: Boolean
    )

    /** Safe colour set used before the Activity is attached (never touches Context). */
    val C_FALLBACK: C get() = LIGHT

    // Baseline M3 light / dark (fallback when the dynamic colours are unavailable).
    private val LIGHT = C(
        0xFF6750A4.toInt(), 0xFFFFFFFF.toInt(), 0xFFEADDFF.toInt(), 0xFF21005D.toInt(),
        0xFF625B71.toInt(), 0xFFFFFFFF.toInt(), 0xFFE8DEF8.toInt(), 0xFF1D192B.toInt(),
        0xFF7D5260.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFD8E4.toInt(), 0xFF31111D.toInt(),
        0xFFFEF7FF.toInt(), 0xFF1D1B20.toInt(), 0xFF49454F.toInt(), 0xFFE7E0EC.toInt(),
        0xFFF3EDF7.toInt(), 0xFFECE6F0.toInt(), 0xFFE6E0E9.toInt(), 0xFFF7F2FA.toInt(),
        0xFF79747E.toInt(), 0xFFCAC4D0.toInt(), 0xFFB3261E.toInt(), 0xFFFFFFFF.toInt(),
        0xFFFEF7FF.toInt(), 0xFF1D1B20.toInt(), false
    )
    private val DARK = C(
        0xFFD0BCFF.toInt(), 0xFF381E72.toInt(), 0xFF4F378B.toInt(), 0xFFEADDFF.toInt(),
        0xFFCCC2DC.toInt(), 0xFF332D41.toInt(), 0xFF4A4458.toInt(), 0xFFE8DEF8.toInt(),
        0xFFEFB8C8.toInt(), 0xFF492532.toInt(), 0xFF633B48.toInt(), 0xFFFFD8E4.toInt(),
        0xFF141218.toInt(), 0xFFE6E0E9.toInt(), 0xFFCAC4D0.toInt(), 0xFF49454F.toInt(),
        0xFF211F26.toInt(), 0xFF2B2930.toInt(), 0xFF36343B.toInt(), 0xFF1D1B20.toInt(),
        0xFF938F99.toInt(), 0xFF49454F.toInt(), 0xFFF2B8B5.toInt(), 0xFF601410.toInt(),
        0xFF141218.toInt(), 0xFFE6E0E9.toInt(), true
    )

    private var cachedCtx: Context? = null
    private var cached: C? = null

    /**
     * Material colour scheme for the current context and the user's
     * light / dark preference. On Android 12+ the @color/m3_* resources
     * resolve to the wallpaper-derived Monet colours.
     */
    fun colors(ctx: Context): C {
        val prefs = Prefs(ctx)
        val wantDark = when (prefs.i("themeMode")) {
            1 -> false
            2 -> true
            else -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
        if (cachedCtx === ctx && cached != null && cached!!.dark == wantDark) return cached!!
        val base = if (wantDark) DARK else LIGHT
        val mode = if (wantDark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        val cfg = Configuration(ctx.resources.configuration)
        cfg.uiMode = (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
        val themed = try {
            ctx.createConfigurationContext(cfg)
        } catch (e: Exception) {
            ctx
        }
        fun col(id: Int, fallback: Int): Int = try {
            themed.getColor(id)
        } catch (e: Exception) {
            fallback
        }
        val c = C(
            col(R.color.m3_primary, base.primary),
            col(R.color.m3_on_primary, base.onPrimary),
            col(R.color.m3_primary_container, base.primaryContainer),
            col(R.color.m3_on_primary_container, base.onPrimaryContainer),
            col(R.color.m3_secondary, base.secondary),
            col(R.color.m3_on_secondary, base.onSecondary),
            col(R.color.m3_secondary_container, base.secondaryContainer),
            col(R.color.m3_on_secondary_container, base.onSecondaryContainer),
            col(R.color.m3_tertiary, base.tertiary),
            col(R.color.m3_on_tertiary, base.onTertiary),
            col(R.color.m3_tertiary_container, base.tertiaryContainer),
            col(R.color.m3_on_tertiary_container, base.onTertiaryContainer),
            col(R.color.m3_surface, base.surface),
            col(R.color.m3_on_surface, base.onSurface),
            col(R.color.m3_on_surface_variant, base.onSurfaceVariant),
            col(R.color.m3_surface_variant, base.surfaceVariant),
            col(R.color.m3_surface_container, base.surfaceContainer),
            col(R.color.m3_surface_container_high, base.surfaceContainerHigh),
            col(R.color.m3_surface_container_highest, base.surfaceContainerHighest),
            col(R.color.m3_surface_container_low, base.surfaceContainerLow),
            col(R.color.m3_outline, base.outline),
            col(R.color.m3_outline_variant, base.outlineVariant),
            col(R.color.m3_error, base.error),
            col(R.color.m3_on_error, base.onError),
            col(R.color.m3_bg, base.bg),
            col(R.color.m3_on_bg, base.onBg),
            wantDark
        )
        cachedCtx = ctx
        cached = c
        return c
    }

    fun clearCache() {
        cached = null
        cachedCtx = null
    }

    fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    /** A filled rounded shape with an optional ripple. */
    fun rounded(ctx: Context, fill: Int, radiusDp: Float, ripple: Int? = null, stroke: Int = 0, strokeWidth: Int = 0): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.RECTANGLE
        g.cornerRadius = dp(ctx, radiusDp).toFloat()
        g.setColor(fill)
        if (stroke != 0 && strokeWidth > 0) g.setStroke(dp(ctx, strokeWidth.toFloat()), stroke)
        return g
    }

    fun withRipple(ctx: Context, shape: GradientDrawable, rippleColor: Int): RippleDrawable {
        return RippleDrawable(android.content.res.ColorStateList.valueOf(rippleColor), shape, null)
    }

    fun circle(color: Int): ShapeDrawable = ShapeDrawable(OvalShape()).apply { paint.color = color }

    // ---- text styles --------------------------------------------------------------------

    fun text(ctx: Context, t: String, sizeSp: Float, color: Int, bold: Boolean = false, letterSpacing: Float = 0f): TextView {
        val tv = TextView(ctx)
        tv.text = t
        tv.textSize = sizeSp
        tv.setTextColor(color)
        if (bold) tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
        if (letterSpacing != 0f) tv.letterSpacing = letterSpacing
        tv.setLineSpacing(dp(ctx, 2f).toFloat(), 1f)
        return tv
    }

    fun styleTitle(ctx: Context, tv: TextView, c: C) {
        tv.setTextColor(c.onBg)
        tv.textSize = 28f
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
        tv.letterSpacing = -0.01f
    }

    // ---- containers ----------------------------------------------------------------------

    /** A Material 3 card: rounded surface-container fill, optional elevation-like stroke. */
    fun card(ctx: Context, c: C, radiusDp: Float = 20f, fill: Int = c.surfaceContainer, stroke: Boolean = true): LinearLayout {
        val ll = LinearLayout(ctx)
        ll.orientation = LinearLayout.VERTICAL
        val pad = dp(ctx, 16f)
        ll.setPadding(pad, pad, pad, pad)
        val bg = rounded(ctx, fill, radiusDp, stroke = if (stroke) c.outlineVariant else 0, strokeWidth = if (stroke) 1 else 0)
        ll.background = bg
        return ll
    }

    /** A horizontal setting row: icon chip + title/subtitle + trailing view. */
    fun row(ctx: Context, c: C, icon: String, title: String, subtitle: String, trailing: View, iconTint: Int = c.primary, iconBg: Int = c.secondaryContainer, iconFg: Int = c.onSecondaryContainer): LinearLayout {
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(ctx, 14f), dp(ctx, 10f), dp(ctx, 12f), dp(ctx, 10f))

        val chip = TextView(ctx)
        chip.text = icon
        chip.textSize = 16f
        chip.gravity = Gravity.CENTER
        chip.setTextColor(iconFg)
        chip.background = M3.rounded(ctx, iconBg, 12f)
        row.addView(chip, LinearLayout.LayoutParams(dp(ctx, 40f), dp(ctx, 40f)))

        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL
        val pad = dp(ctx, 12f)
        col.setPadding(pad, 0, dp(ctx, 8f), 0)
        val t = text(ctx, title, 15f, c.onSurface)
        val s = text(ctx, subtitle, 12.5f, c.onSurfaceVariant)
        col.addView(t)
        if (subtitle.isNotEmpty()) col.addView(s)
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(trailing)
        return row
    }

    fun sectionHeader(ctx: Context, c: C, text: String): TextView {
        return text(ctx, text.uppercase(), 11.5f, c.primary, bold = true, letterSpacing = 0.08f)
    }

    /** Filled button. */
    fun filledButton(ctx: Context, c: C, label: String, onClick: () -> Unit): TextView {
        val b = text(ctx, label, 14f, c.onPrimary, bold = true)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(ctx, 20f), dp(ctx, 13f), dp(ctx, 20f), dp(ctx, 13f))
        b.background = withRipple(ctx, rounded(ctx, c.primary, 100f), withAlpha(c.onPrimary, 0.18f))
        b.setOnClickListener { onClick() }
        b.isClickable = true
        b.isFocusable = true
        return b
    }

    /** Tonal button. */
    fun tonalButton(ctx: Context, c: C, label: String, onClick: () -> Unit): TextView {
        val b = text(ctx, label, 14f, c.onSecondaryContainer, bold = true)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(ctx, 18f), dp(ctx, 12f), dp(ctx, 18f), dp(ctx, 12f))
        b.background = withRipple(ctx, rounded(ctx, c.secondaryContainer, 100f), withAlpha(c.onSecondaryContainer, 0.16f))
        b.setOnClickListener { onClick() }
        b.isClickable = true
        b.isFocusable = true
        return b
    }

    /** Outlined button. */
    fun outlinedButton(ctx: Context, c: C, label: String, onClick: () -> Unit): TextView {
        val b = text(ctx, label, 14f, c.primary, bold = true)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(ctx, 18f), dp(ctx, 12f), dp(ctx, 18f), dp(ctx, 12f))
        b.background = withRipple(ctx, rounded(ctx, Color.TRANSPARENT, 100f, stroke = c.outline, strokeWidth = 1), withAlpha(c.primary, 0.12f))
        b.setOnClickListener { onClick() }
        b.isClickable = true
        b.isFocusable = true
        return b
    }

    /** Material 3 filter chip (selectable). */
    fun chip(ctx: Context, c: C, label: String, selected: Boolean, onClick: () -> Unit): TextView {
        val b = text(ctx, label, 13f, if (selected) c.onSecondaryContainer else c.onSurfaceVariant, bold = selected)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(ctx, 14f), dp(ctx, 8f), dp(ctx, 14f), dp(ctx, 8f))
        val bg = if (selected) rounded(ctx, c.secondaryContainer, 100f)
        else rounded(ctx, Color.TRANSPARENT, 100f, stroke = c.outlineVariant, strokeWidth = 1)
        b.background = withRipple(ctx, bg, withAlpha(c.onSurface, 0.12f))
        b.setOnClickListener { onClick() }
        b.isClickable = true
        b.isFocusable = true
        return b
    }

    /** Image chip used for the colour picker. */
    fun swatch(ctx: Context, color: Int, selected: Boolean, sizeDp: Int, ringColor: Int, onClick: () -> Unit): View {
        val v = View(ctx)
        val ring = cRing(ctx, color, selected, ringColor)
        v.background = ring
        v.setOnClickListener { onClick() }
        val lp = LinearLayout.LayoutParams(dp(ctx, sizeDp.toFloat()), dp(ctx, sizeDp.toFloat()))
        val m = dp(ctx, 4f)
        lp.setMargins(m, m, m, m)
        v.layoutParams = lp
        return v
    }

    private fun cRing(ctx: Context, color: Int, selected: Boolean, ringColor: Int): android.graphics.drawable.Drawable {
        val outer = GradientDrawable()
        outer.shape = GradientDrawable.OVAL
        outer.setColor(if (selected) ringColor else 0)
        outer.setStroke(dp(ctx, if (selected) 3f else 1f), if (selected) ringColor else withAlpha(ringColor, 0.35f))
        val inner = GradientDrawable()
        inner.shape = GradientDrawable.OVAL
        inner.setColor(color)
        val ins = dp(ctx, if (selected) 4f else 1f)
        val layer = android.graphics.drawable.LayerDrawable(arrayOf(outer, inner))
        layer.setLayerInset(1, ins, ins, ins, ins)
        return layer
    }

    fun withAlpha(color: Int, f: Float): Int = Palette.withAlpha(color, f)

    // ---- sliders -------------------------------------------------------------------------

    class Slider(val root: LinearLayout, val set: (Int) -> Unit)

    /**
     * Material You slider: a track filled with the primary colour and a thumb
     * that the framework draws. [onChange] fires on every move.
     */
    fun slider(ctx: Context, c: C, label: String, min: Int, max: Int, value: Int, unit: String, onChange: (Int) -> Unit): Slider {
        val wrap = LinearLayout(ctx)
        wrap.orientation = LinearLayout.VERTICAL
        wrap.setPadding(dp(ctx, 14f), dp(ctx, 8f), dp(ctx, 14f), dp(ctx, 4f))

        val head = LinearLayout(ctx)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val name = text(ctx, label, 14.5f, c.onSurface)
        val valTv = text(ctx, "", 14f, c.primary, bold = true)
        head.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(valTv)
        wrap.addView(head)

        val bar = SeekBar(ctx)
        bar.max = max - min
        bar.progress = (value - min).coerceIn(0, max - min)
        bar.progressTintList = android.content.res.ColorStateList.valueOf(c.primary)
        bar.thumbTintList = android.content.res.ColorStateList.valueOf(c.primary)
        bar.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(c.surfaceContainerHighest)
        bar.setPadding(0, 0, 0, 0)
        bar.splitTrack = false

        fun show(v: Int) {
            valTv.text = if (unit == "%" || unit == "x") "$v$unit" else "$v $unit"
        }
        show(value)
        var cur = value
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val v = min + progress
                if (v == cur) return
                cur = v
                show(v)
                if (fromUser) onChange(v)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        wrap.addView(bar)
        return Slider(wrap) { v ->
            val cv = v.coerceIn(min, max)
            cur = cv
            bar.progress = cv - min
            show(cv)
            onChange(cv)
        }
    }

    /** Material 3 switch row (uses the framework Switch, which is Material-styled). */
    fun switchRow(ctx: Context, c: C, title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        val row = LinearLayout(ctx)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(ctx, 16f), dp(ctx, 10f), dp(ctx, 12f), dp(ctx, 10f))
        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL
        col.addView(text(ctx, title, 15f, c.onSurface))
        if (subtitle.isNotEmpty()) col.addView(text(ctx, subtitle, 12.5f, c.onSurfaceVariant))
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(ctx)
        sw.isChecked = checked
        sw.thumbTintList = android.content.res.ColorStateList.valueOf(
            if (checked) c.onPrimary else c.outline
        )
        sw.trackTintList = android.content.res.ColorStateList.valueOf(
            if (checked) c.primary else c.surfaceContainerHighest
        )
        sw.setOnCheckedChangeListener { _, on ->
            sw.thumbTintList = android.content.res.ColorStateList.valueOf(if (on) c.onPrimary else c.outline)
            sw.trackTintList = android.content.res.ColorStateList.valueOf(if (on) c.primary else c.surfaceContainerHighest)
            onChange(on)
        }
        row.addView(sw)
        return row
    }

    /** Material 3 navigation bar (bottom): pill indicator behind the active tab. */
    fun navBar(ctx: Context, c: C, items: List<Pair<String, String>>, selected: Int, onSelect: (Int) -> Unit): LinearLayout {
        val bar = LinearLayout(ctx)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER
        bar.setPadding(dp(ctx, 8f), dp(ctx, 6f), dp(ctx, 8f), dp(ctx, 6f))
        bar.background = rounded(ctx, c.surfaceContainer, 28f)
        items.forEachIndexed { i, (icon, label) ->
            val item = LinearLayout(ctx)
            item.orientation = LinearLayout.VERTICAL
            item.gravity = Gravity.CENTER
            item.setPadding(dp(ctx, 4f), dp(ctx, 6f), dp(ctx, 4f), dp(ctx, 6f))
            val ic = text(ctx, icon, 19f, if (i == selected) c.onSecondaryContainer else c.onSurfaceVariant)
            ic.gravity = Gravity.CENTER
            val pill = rounded(ctx, if (i == selected) c.secondaryContainer else Color.TRANSPARENT, 16f)
            ic.background = pill
            ic.setPadding(dp(ctx, 20f), dp(ctx, 2f), dp(ctx, 20f), dp(ctx, 2f))
            val lb = text(ctx, label, 11f, if (i == selected) c.onSurface else c.onSurfaceVariant, bold = i == selected)
            lb.gravity = Gravity.CENTER
            item.addView(ic)
            item.addView(lb)
            item.setOnClickListener {
                onSelect(i)
            }
            bar.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        return bar
    }

    // ---- misc ----------------------------------------------------------------------------

    fun imageView(ctx: Context, resId: Int, radiusDp: Float): ImageView {
        val iv = ImageView(ctx)
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        iv.setImageResource(resId)
        iv.clipToOutline = true
        val g = rounded(ctx, 0, radiusDp)
        iv.background = g
        iv.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, dp(ctx, radiusDp).toFloat())
            }
        }
        return iv
    }

    fun divider(ctx: Context, c: C): View {
        val v = View(ctx)
        v.background = rounded(ctx, c.outlineVariant, 1f)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1f))
        lp.setMargins(dp(ctx, 16f), 0, dp(ctx, 16f), 0)
        v.layoutParams = lp
        return v
    }

    /** Wraps content in a Material bottom sheet look (drag handle + rounded top). */
    fun sheet(ctx: Context, c: C, content: View, fill: Int = c.surfaceContainerHigh): LinearLayout {
        val wrap = LinearLayout(ctx)
        wrap.orientation = LinearLayout.VERTICAL
        wrap.background = rounded(ctx, fill, 28f)
        val handle = View(ctx)
        handle.background = rounded(ctx, c.outlineVariant, 3f)
        val hlp = LinearLayout.LayoutParams(dp(ctx, 36f), dp(ctx, 5f))
        hlp.gravity = Gravity.CENTER_HORIZONTAL
        hlp.setMargins(0, dp(ctx, 10f), 0, dp(ctx, 4f))
        wrap.addView(handle, hlp)
        wrap.addView(content)
        return wrap
    }

    fun ellipsize(tv: TextView, max: Int = 1) {
        tv.ellipsize = TextUtils.TruncateAt.END
        tv.maxLines = max
    }

    fun stickyHeader(ctx: Context, c: C, title: String): LinearLayout {
        val l = LinearLayout(ctx)
        l.orientation = LinearLayout.HORIZONTAL
        l.setPadding(dp(ctx, 20f), dp(ctx, 20f), dp(ctx, 20f), dp(ctx, 8f))
        l.addView(text(ctx, title, 21f, c.onBg, bold = true))
        return l
    }
}
