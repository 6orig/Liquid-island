package com.liquidisland

import android.content.Context
import android.content.SharedPreferences

class Prefs(ctx: Context) {
    val sp: SharedPreferences =
        (ctx.applicationContext ?: ctx).getSharedPreferences("island", Context.MODE_PRIVATE)

    companion object {
        val DEF: Map<String, Any> = mapOf(
            // 0 = Manual, 2 = Root
            "mode" to 2,
            "w" to 126, "h" to 37, "ew" to 350, "eh" to 180,
            "bw" to 370, "bh" to 430,
            "x" to 0, "y" to 11, "corner" to 40, "scale" to 100,
            "peekSecs" to 4, "spring" to 1,
            "peek" to true, "hideIdle" to false, "tapAnim" to true,
            "artPop" to true, "tint" to true, "eq" to true,
            "spotify" to true, "lark" to true, "anyPlayer" to false, "enabled" to false,
            // palette
            "paletteMode" to 0,
            "custom1" to 0xFF00E5A8.toInt(),
            "custom2" to 0xFF00B0FF.toInt(),
            "custom3" to 0xFF7C4DFF.toInt(),
            "colorPulse" to true,
            "glowBorder" to true,
            "bgMode" to 0,
            // xiaomi
            "killXiaomi" to false,
            // cards
            "notifs" to true,
            "notifOngoing" to false,
            "timers" to true,
            // interactions
            "drag" to false,
            "haptics" to true,
            "ripple" to true,
            "confetti" to false,
            "vinylSpin" to true,
            "waves" to true,
            "marquee" to true,
            "calmMotion" to false,
            "idleHint" to true,
            "squircle" to false,
            "eqStyle" to 0,
            // bottom glow colour (driven by the song)
            "colorSource" to 0,     // 0 = song colour, 1 = Material You
            "glowStyle" to 0,       // 0 = bottom gradient, 1 = soft tint, 2 = off
            "glowIntensity" to 65,  // %
            "glowHeight" to 38,     // % of island height
            // content size inside the pill
            "contentScale" to 100,  // %
            // never hide content behind the camera cutout
            "avoidCamera" to true,
            // pill + auto collapse
            "pillProgress" to true,
            "autoCollapse" to false,
            "autoCollapseSecs" to 8,
            // quiet hours
            "quietOn" to false,
            "quietFrom" to 23,
            "quietTo" to 7,
            // theme
            "themeMode" to 0,
            // apps
            "extraApps" to "",
            "favorites" to "",
            "boot" to true,
            "mediaNotif" to true
        )
    }

    fun i(k: String): Int = sp.getInt(k, DEF[k] as? Int ?: 0)
    fun b(k: String): Boolean = sp.getBoolean(k, DEF[k] as? Boolean ?: false)
    fun s(k: String): String = sp.getString(k, DEF[k] as? String ?: "") ?: ""
    fun setI(k: String, v: Int) = sp.edit().putInt(k, v).apply()
    fun setB(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()
    fun setS(k: String, v: String) = sp.edit().putString(k, v).apply()
}
