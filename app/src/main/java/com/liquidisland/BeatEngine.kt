package com.liquidisland

import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Drives the beat-reactive equalizer ("beat lines").
 *
 * When RECORD_AUDIO is granted the engine attaches a system [Visualizer] to the
 * active media session, reads the live spectrum, tracks the bass energy and
 * fires a beat whenever the low end jumps above its moving average. When the
 * permission is missing (or for the silent built-in demo radio) a synthetic
 * ~115 BPM groove with accented downbeats keeps the lines dancing.
 *
 * Everything runs on the main thread from the island's animation loop and
 * allocates nothing per frame (the [bars] array is reused).
 */
object BeatEngine {
    const val BANDS = 16

    /** 1 → 0 pulse fired on every beat. */
    var beat = 0f
        private set
    /** Strength (0..1) of the last beat. */
    var beatStrength = 0f
        private set
    /** 0..1 energy per band, updated every frame. */
    val bars = FloatArray(BANDS)
    /** 1..10 from the settings slider → energy / threshold scaling. */
    var sensitivity: Float = 1f

    /** True while a real audio Visualizer is feeding us spectrum data. */
    var live: Boolean = false
        private set

    private var viz: Visualizer? = null
    private var session = -1
    @Volatile
    private var haveData = false
    @Volatile
    private var lastDataAt = 0L
    private val spectrum = FloatArray(64)
    private val smooth = FloatArray(64)

    private var time = 0f
    private var sinceBeat = 0f
    private var nextBeatIn = 0.30f
    private var beatCount = 0
    private var avgBass = 0.03f
    private val rnd = Random(1337)

    private val capture = object : Visualizer.OnDataCaptureListener {
        override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, samplingRate: Int) {
        }

        override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, samplingRate: Int) {
            if (fft == null) return
            val n = min(fft.size / 2, spectrum.size)
            for (i in 0 until n) {
                val re = fft[2 * i].toInt()
                val im = fft[2 * i + 1].toInt()
                spectrum[i] = sqrt((re * re + im * im).toFloat()) / 128f
            }
            haveData = true
            lastDataAt = System.currentTimeMillis()
        }
    }

    /**
     * Called by the service whenever the playing track changes. Real players
     * are analysed through the global output mix (session 0); the silent demo
     * radio uses the synthetic beat instead.
     */
    fun attach(ctx: Context, audioSession: Int, demo: Boolean) {
        if (demo) {
            if (viz != null) detachViz()
            live = false
            session = 0
            return
        }
        // MediaController doesn't expose the player's audio session, so we
        // listen to the global output mix (session 0). Needs RECORD_AUDIO.
        val sess = if (audioSession > 0) audioSession else 0
        if (viz != null && session == sess) return
        detachViz()
        session = sess
        val granted = try {
            ctx.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        } catch (e: Exception) {
            false
        }
        if (!granted) {
            live = false
            return
        }
        try {
            val v = Visualizer(session)
            try {
                val range = Visualizer.getCaptureSizeRange()
                var size = 512
                if (range != null && range.size >= 2) size = size.coerceIn(range[0], range[1])
                v.captureSize = size
            } catch (e: Exception) {
            }
            val rate = max(1, Visualizer.getMaxCaptureRate() / 2)
            v.setDataCaptureListener(capture, rate, false, true)
            v.enabled = true
            viz = v
            live = true
            haveData = false
            for (i in spectrum.indices) {
                spectrum[i] = 0f
                smooth[i] = 0f
            }
        } catch (e: Exception) {
            live = false
            viz = null
        }
    }

    fun detach() {
        detachViz()
        live = false
    }

    private fun detachViz() {
        try {
            viz?.setDataCaptureListener(null, 0, false, false)
        } catch (e: Exception) {
        }
        try {
            viz?.enabled = false
        } catch (e: Exception) {
        }
        try {
            viz?.release()
        } catch (e: Exception) {
        }
        viz = null
        haveData = false
    }

    /**
     * Advances the beat detector one frame. [playing] false decays everything
     * to rest. Called from the island's animation loop.
     */
    fun tick(dt: Float, playing: Boolean) {
        time += dt
        if (beat > 0f) beat = max(0f, beat - dt * 3.2f)
        if (!playing) {
            for (i in 0 until BANDS) bars[i] = max(0f, bars[i] - dt * 5f)
            sinceBeat = 0f
            return
        }
        val sens = sensitivity.coerceIn(0.3f, 3f)
        val fresh = live && haveData && System.currentTimeMillis() - lastDataAt < 900
        if (fresh) {
            // ---- real audio: spectrum analysis -------------------------------------------
            var bass = 0f
            for (i in 1..6) {
                smooth[i] = smooth[i] * 0.55f + spectrum[i] * 0.45f
                bass += smooth[i]
            }
            bass /= 6f
            avgBass = avgBass * 0.95f + bass * 0.05f
            sinceBeat += dt
            val thresh = max(0.035f, avgBass * (1.55f - 0.07f * sens))
            if (bass > thresh && sinceBeat > 0.12f) {
                fire(min(1f, 0.35f + (bass - avgBass) * 5f * sens))
                sinceBeat = 0f
            }
            for (i in 0 until BANDS) {
                val lo = 1 + i * 3
                val hi = min(lo + 3, spectrum.size)
                var e = 0f
                for (k in lo until hi) e += smooth[k] * 0.55f + spectrum[k] * 0.45f
                e /= max(1, hi - lo)
                val wob = ((sin((time * 4.0 + i * 0.6).toDouble()) + 1.0) * 0.5).toFloat()
                val spec = (e * 5.5f * sens).coerceIn(0f, 1f)
                val target = (0.10f + 0.30f * spec + beat * beatStrength * (0.55f + 0.35f * wob)).coerceIn(0f, 1f)
                bars[i] = max(bars[i] * (1f - dt * 7f), target)
            }
        } else {
            // ---- synthetic groove (demo radio / no mic permission): ~115 BPM ------------
            sinceBeat += dt
            if (sinceBeat >= nextBeatIn) {
                sinceBeat = 0f
                beatCount++
                val strong = beatCount % 4 == 1
                fire(if (strong) 0.88f + rnd.nextFloat() * 0.12f else 0.42f + rnd.nextFloat() * 0.22f)
                nextBeatIn = 0.52f + (rnd.nextFloat() - 0.5f) * 0.03f
            }
            for (i in 0 until BANDS) {
                val wob = ((sin((time * (2.4 + i * 0.33) + i * 1.7).toDouble()) + 1.0) * 0.5).toFloat()
                val target = (0.13f + 0.18f * wob + beat * beatStrength * (0.50f + 0.42f * wob)).coerceIn(0f, 1f)
                bars[i] = max(bars[i] * (1f - dt * 9f), target)
            }
        }
    }

    /** True while any bar still has visible energy (keeps the loop alive to decay). */
    fun anyBar(): Boolean {
        for (b in bars) if (b > 0.01f) return true
        return false
    }

    private fun fire(strength: Float) {
        beat = 1f
        beatStrength = strength
    }
}
