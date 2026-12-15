package com.liquidisland

import android.content.Context
import android.content.SharedPreferences

class Prefs(ctx: Context) {
    val sp: SharedPreferences =
        ctx.applicationContext.getSharedPreferences("island", Context.MODE_PRIVATE)

    companion object {
        val DEF: Map<String, Any> = mapOf(
            // 0 = Manual, 1 = Shizuku, 2 = Root
            "mode" to 2, "w" to 126, "h" to 37, "ew" to 350, "eh" to 180,
            "x" to 0, "y" to 11, "corner" to 40, "scale" to 100,
            "peekSecs" to 4, "spring" to 1,
            "peek" to true, "hideIdle" to false, "tapAnim" to true, "tint" to true, "eq" to true,
            "spotify" to true, "lark" to true, "anyPlayer" to false, "enabled" to false
        )
    }

    fun i(k: String): Int = sp.getInt(k, DEF[k] as Int)
    fun b(k: String): Boolean = sp.getBoolean(k, DEF[k] as Boolean)
    fun setI(k: String, v: Int) = sp.edit().putInt(k, v).apply()
    fun setB(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()
}
