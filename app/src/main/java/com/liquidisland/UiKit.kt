package com.liquidisland

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Small layout helpers built on M3 so screens stay readable. */
object UiKit {
    /** Decodes a resource downsampled so its height is at most [maxHeightPx] (saves memory). */
    fun decodeScaled(ctx: Context, resId: Int, maxHeightPx: Int): android.graphics.Bitmap? {
        return try {
            val b = ctx.resources
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeResource(b, resId, bounds)
            var sample = 1
            while (bounds.outHeight / sample > maxHeightPx * 1.5f) sample *= 2
            val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            android.graphics.BitmapFactory.decodeResource(b, resId, opts)
        } catch (e: Exception) {
            null
        }
    }

    fun lp(match: Boolean = true, w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, topDp: Int = 0, ctx: Context? = null): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(if (match) ViewGroup.LayoutParams.MATCH_PARENT else w, h)
        if (topDp > 0 && ctx != null) p.topMargin = M3.dp(ctx, topDp.toFloat())
        return p
    }

    fun col(ctx: Context, vararg children: View): LinearLayout {
        val l = LinearLayout(ctx)
        l.orientation = LinearLayout.VERTICAL
        for (c in children) l.addView(c)
        return l
    }

    fun row(ctx: Context, gravity: Int = Gravity.CENTER_VERTICAL, vararg children: View): LinearLayout {
        val l = LinearLayout(ctx)
        l.orientation = LinearLayout.HORIZONTAL
        l.gravity = gravity
        for (c in children) l.addView(c)
        return l
    }

    /** A vertical scroll container filling the parent. */
    fun scroll(ctx: Context, content: View): ScrollView {
        val s = ScrollView(ctx)
        s.isFillViewport = true
        s.overScrollMode = View.OVER_SCROLL_ALWAYS
        s.clipToPadding = false
        s.addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return s
    }

    /** A padded content column. */
    fun page(ctx: Context): LinearLayout {
        val l = LinearLayout(ctx)
        l.orientation = LinearLayout.VERTICAL
        l.setPadding(M3.dp(ctx, 16f), M3.dp(ctx, 4f), M3.dp(ctx, 16f), M3.dp(ctx, 110f))
        l.clipToPadding = false
        return l
    }

    fun space(ctx: Context, dp: Int): View {
        val v = View(ctx)
        v.layoutParams = LinearLayout.LayoutParams(1, M3.dp(ctx, dp.toFloat()))
        return v
    }

    fun hspace(ctx: Context, dp: Int): View {
        val v = View(ctx)
        v.layoutParams = LinearLayout.LayoutParams(M3.dp(ctx, dp.toFloat()), 1)
        return v
    }

    /** A big friendly hero card at the top of the Home tab. */
    fun hero(ctx: Context, c: M3.C, title: String, subtitle: String, resId: Int, heightDp: Int = 190): LinearLayout {
        val wrap = LinearLayout(ctx)
        wrap.orientation = LinearLayout.VERTICAL
        wrap.clipToOutline = true
        wrap.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, M3.dp(ctx, 28f).toFloat())
            }
        }
        wrap.setBackgroundColor(Color.BLACK)
        val iv = android.widget.ImageView(ctx)
        iv.scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
        iv.setImageBitmap(decodeScaled(ctx, resId, M3.dp(ctx, heightDp.toFloat()) * 2))
        wrap.addView(iv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, M3.dp(ctx, heightDp.toFloat())))
        // gradient scrim
        val scrim = View(ctx)
        val g = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0xAA000000.toInt()))
        scrim.background = g
        wrap.addView(scrim, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, M3.dp(ctx, heightDp.toFloat())).apply {
            topMargin = -M3.dp(ctx, heightDp.toFloat())
        })

        val texts = LinearLayout(ctx)
        texts.orientation = LinearLayout.VERTICAL
        texts.setPadding(M3.dp(ctx, 20f), 0, M3.dp(ctx, 20f), M3.dp(ctx, 18f))
        val t = M3.text(ctx, title, 26f, Color.WHITE, bold = true)
        val s = M3.text(ctx, subtitle, 14f, 0xD9FFFFFF.toInt())
        texts.addView(t)
        texts.addView(s, UiKit.lp(topDp = 4, ctx = ctx))
        wrap.addView(texts, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = -M3.dp(ctx, 84f)
        })
        return wrap
    }

    /** A status pill ("● running"). */
    fun statusPill(ctx: Context, text: String, fg: Int, bg: Int): TextView {
        val tv = M3.text(ctx, text, 12f, fg, bold = true)
        tv.setPadding(M3.dp(ctx, 12f), M3.dp(ctx, 6f), M3.dp(ctx, 12f), M3.dp(ctx, 6f))
        tv.background = M3.rounded(ctx, bg, 100f)
        return tv
    }
}


/** Adds a view to a LinearLayout with a top margin in dp. */
fun LinearLayout.addTop(v: View, topDp: Int, w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT) {
    val p = LinearLayout.LayoutParams(w, h)
    p.topMargin = M3.dp(context, topDp.toFloat())
    addView(v, p)
}
