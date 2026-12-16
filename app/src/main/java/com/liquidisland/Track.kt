package com.liquidisland

import android.content.Context
import android.graphics.Bitmap

data class Track(
    val pkg: String,
    val title: String,
    val artist: String,
    val art: Bitmap?,
    val playing: Boolean,
    val durationMs: Long,
    val album: String = "",
    val palette: IntArray = Palette.DEFAULT,
    val appLabel: String = "",
    /** Audio session of the player, so the beat engine can analyse real audio. */
    val sessionId: Int = 0
) {
    fun key(): String = "$pkg|$title|$artist|$album"

    /** Friendly app name for the info panel. */
    fun source(ctx: Context?): String {
        if (appLabel.isNotEmpty()) return appLabel
        if (pkg == "demo") return "Liquid Island"
        if (ctx != null) {
            try {
                val pm = ctx.packageManager
                val label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                if (label.isNotEmpty()) return label
            } catch (e: Exception) {
            }
        }
        return when (pkg) {
            "com.spotify.music" -> "Spotify"
            "com.dywx.larkplayer" -> "Lark Player"
            else -> pkg
        }
    }
}

/** An active notification surfaced on the island. */
data class Notice(
    val key: String,
    val pkg: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val whenMs: Long,
    val palette: IntArray
)

/** A notification that is a running stopwatch or countdown timer. */
data class TimerCard(
    val key: String,
    val pkg: String,
    val appLabel: String,
    val title: String,
    val baseMs: Long,
    val countDown: Boolean,
    val endAt: Long,
    val palette: IntArray
) {
    fun now(): Long = System.currentTimeMillis()

    fun elapsedMs(): Long = if (countDown) (endAt - now()).coerceAtLeast(0L) else (now() - endAt).coerceAtLeast(0L)

    fun remainingMs(): Long = if (countDown) (endAt - now()).coerceAtLeast(0L) else 0L

    fun finished(): Boolean = countDown && remainingMs() <= 0L
}
