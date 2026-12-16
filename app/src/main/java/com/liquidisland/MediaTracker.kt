package com.liquidisland

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.net.URL

/**
 * Watches active media sessions (Spotify, Lark Player, ...) and reports the
 * best one through [onChange]. Callbacks always run on the main thread.
 */
class MediaTracker(
    private val ctx: Context,
    private val prefs: Prefs,
    private val onChange: (Track?, String) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val comp = ComponentName(ctx, MediaListenerService::class.java)

    private var ctrls: List<MediaController> = emptyList()
    private var current: MediaController? = null
    private var lastKey = ""
    private var started = false
    private var listening = false
    private var demoStart = 0L
    private var demoUntil = 0L
    private var cachedUri: String? = null
    private var cachedBmp: Bitmap? = null
    private var lastPaletteKey = ""
    private var lastPalette: IntArray = Palette.DEFAULT

    private val retry = Runnable { attach() }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        refresh(list ?: emptyList())
    }

    private val cb = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            publish()
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            publish()
        }

        override fun onSessionDestroyed() {
            refreshNow()
        }
    }

    fun start() {
        started = true
        attach()
    }

    fun stop() {
        started = false
        handler.removeCallbacksAndMessages(null)
        ctrls.forEach { it.unregisterCallback(cb) }
        ctrls = emptyList()
        if (listening) {
            try {
                msm.removeOnActiveSessionsChangedListener(sessionsListener)
            } catch (e: Exception) {
            }
            listening = false
        }
    }

    private fun attach() {
        if (!started) return
        try {
            if (!listening) {
                msm.addOnActiveSessionsChangedListener(sessionsListener, comp, handler)
                listening = true
            }
            refresh(msm.getActiveSessions(comp))
        } catch (e: SecurityException) {
            // Notification access not granted yet; keep trying so a later grant just works.
            listening = false
            handler.removeCallbacks(retry)
            handler.postDelayed(retry, 3000)
        }
    }

    fun refreshNow() {
        try {
            refresh(msm.getActiveSessions(comp))
        } catch (e: SecurityException) {
        }
    }

    private fun allowed(pkg: String): Boolean = AppMatcher.allowedPlayer(prefs, pkg)

    private fun refresh(list: List<MediaController>) {
        ctrls.forEach { it.unregisterCallback(cb) }
        ctrls = list.filter { allowed(it.packageName) }
        ctrls.forEach { it.registerCallback(cb, handler) }
        publish()
    }

    private fun publish() {
        if (SystemClock.elapsedRealtime() < demoUntil) return
        val c = ctrls.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: ctrls.firstOrNull { !it.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrEmpty() }
        current = c
        if (c == null) {
            lastKey = ""
            onChange(null, "none")
            return
        }
        val m = c.metadata
        val title = m?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: m?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: ""
        val artist = m?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: m?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: ""
        val album = m?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""
        var art = m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: m?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        if (art == null && m != null) {
            val uri = m.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
                ?: m.getString(MediaMetadata.METADATA_KEY_ART_URI)
                ?: m.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
            if (!uri.isNullOrEmpty()) art = loadUri(uri)
        }
        val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
        val duration = m?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val key = c.packageName + title + artist + album
        val reason = if (key != lastKey) "track" else "state"
        lastKey = key
        val paletteKey = key + "|" + (art?.hashCode() ?: 0)
        if (paletteKey != lastPaletteKey) {
            lastPaletteKey = paletteKey
            lastPalette = Palette.fromBitmap(art)
        }
        onChange(
            Track(c.packageName, title, artist, art, playing, duration, album, lastPalette),
            reason
        )
    }

    private fun loadUri(uri: String): Bitmap? {
        if (uri == cachedUri) return cachedBmp
        cachedUri = uri
        cachedBmp = null
        Thread {
            try {
                val parsed = Uri.parse(uri)
                val bmp = if (parsed.scheme == "http" || parsed.scheme == "https") {
                    URL(uri).openStream().use { BitmapFactory.decodeStream(it) }
                } else {
                    ctx.contentResolver.openInputStream(parsed)?.use { BitmapFactory.decodeStream(it) }
                }
                handler.post {
                    if (cachedUri == uri && bmp != null) {
                        cachedBmp = bmp
                        publish()
                    }
                }
            } catch (e: Exception) {
            }
        }.start()
        return null
    }

    fun position(): Long {
        val now = SystemClock.elapsedRealtime()
        if (now < demoUntil) return (now - demoStart + 30000).coerceAtMost(214000L)
        val s = current?.playbackState ?: return 0L
        var p = s.position
        if (s.state == PlaybackState.STATE_PLAYING) {
            p += ((now - s.lastPositionUpdateTime) * s.playbackSpeed).toLong()
        }
        return p.coerceAtLeast(0L)
    }

    fun playPause() {
        val c = current ?: return
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
        else c.transportControls.play()
    }

    fun next() {
        current?.transportControls?.skipToNext()
    }

    fun prev() {
        val c = current ?: return
        if (position() > 3000) c.transportControls.seekTo(0) else c.transportControls.skipToPrevious()
    }

    fun seek(fraction: Float) {
        val c = current ?: return
        val d = c.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        if (d > 0) c.transportControls.seekTo((d * fraction).toLong())
    }

    fun openApp() {
        val c = current ?: return
        try {
            val pi = c.sessionActivity
            if (pi != null) {
                pi.send()
            } else {
                ctx.packageManager.getLaunchIntentForPackage(c.packageName)?.let {
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ctx.startActivity(it)
                }
            }
        } catch (e: Exception) {
        }
    }

    /** Shows a fake track for as long as [runMs] so the island can be previewed without music. */
    fun demo(runMs: Long = 15000) {
        demoStart = SystemClock.elapsedRealtime()
        demoUntil = demoStart + runMs
        val pal = Palette.IDLE.copyOf()
        pal[0] = 0xFF00E5A8.toInt()
        pal[1] = 0xFF00B0FF.toInt()
        pal[2] = 0xFF7C4DFF.toInt()
        onChange(Track("demo", "Liquid Island", "Demo track", null, true, 214000L, "Aurora Dreams", pal, "Liquid Island"), "track")
        handler.postDelayed({
            demoUntil = 0L
            publish()
        }, runMs + 100)
    }
}
