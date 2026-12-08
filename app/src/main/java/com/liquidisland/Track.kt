package com.liquidisland

import android.graphics.Bitmap

data class Track(
    val pkg: String,
    val title: String,
    val artist: String,
    val art: Bitmap?,
    val playing: Boolean,
    val durationMs: Long
)
