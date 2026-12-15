package com.liquidisland

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager

class IslandService : Service() {

    companion object {
        const val ACTION_DEMO = "com.liquidisland.DEMO"
        private const val CHANNEL = "island"

        @Volatile
        var running = false
    }

    private lateinit var prefs: Prefs
    private lateinit var wm: WindowManager
    private lateinit var tracker: MediaTracker
    private val handler = Handler(Looper.getMainLooper())
    private var view: IslandView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var current: Track? = null

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> onPref(key) }

    private val poll = object : Runnable {
        override fun run() {
            syncOverlay()
            handler.postDelayed(this, 3000)
        }
    }

    private val stopAfterDemo = Runnable {
        if (!prefs.b("enabled")) stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        prefs = Prefs(this)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        createChannel()
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
        tracker = MediaTracker(this, prefs) { t, reason -> onTrack(t, reason) }
        tracker.start()
        prefs.sp.registerOnSharedPreferenceChangeListener(prefListener)
        handler.post(poll)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null && !prefs.b("enabled")) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_DEMO) {
            tracker.demo()
            handler.removeCallbacks(stopAfterDemo)
            if (!prefs.b("enabled")) handler.postDelayed(stopAfterDemo, 16000)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacks(poll)
        handler.removeCallbacks(stopAfterDemo)
        prefs.sp.unregisterOnSharedPreferenceChangeListener(prefListener)
        tracker.stop()
        removeOverlay()
        super.onDestroy()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Liquid Island", NotificationManager.IMPORTANCE_MIN)
        )
    }

    private fun buildNotification(): Notification =
        Notification.Builder(this, CHANNEL)
            .setContentTitle("Liquid Island is running")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .build()

    private fun onTrack(t: Track?, reason: String) {
        current = t
        syncOverlay()
        view?.setTrack(t)
        if (t != null && t.playing && reason == "track" && prefs.b("peek")) {
            view?.peek(prefs.i("peekSecs"))
        }
    }

    private fun onPref(key: String?) {
        when (key) {
            "spotify", "lark", "anyPlayer" -> tracker.refreshNow()
            "mode" -> {}
            "enabled" -> {
                if (!prefs.b("enabled")) stopSelf() else syncOverlay()
            }
            else -> {
                view?.reload()
                val v = view
                val p = lp
                if (v != null && p != null) {
                    place(p, v)
                    try {
                        wm.updateViewLayout(v, p)
                    } catch (e: Exception) {
                    }
                }
                syncOverlay()
            }
        }
    }

    private fun syncOverlay() {
        val want = Settings.canDrawOverlays(this) && !(prefs.b("hideIdle") && current == null)
        if (want && view == null) addOverlay() else if (!want && view != null) removeOverlay()
    }

    private fun place(p: WindowManager.LayoutParams, v: IslandView) {
        p.x = (prefs.i("x") * v.unit).toInt()
        p.y = (prefs.i("y") * v.unit - v.pad).toInt()
    }

    private fun addOverlay() {
        val v = IslandView(this, prefs)
        v.listener = object : IslandView.Listener {
            override fun onPlayPause() = tracker.playPause()
            override fun onNext() = tracker.next()
            override fun onPrev() = tracker.prev()
            override fun onSeek(fraction: Float) = tracker.seek(fraction)
            override fun onOpenApp() = tracker.openApp()
        }
        v.positionProvider = { tracker.position() }
        v.reload()
        v.setTrack(current)
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        p.title = "LiquidIsland"
        if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        place(p, v)
        try {
            wm.addView(v, p)
            view = v
            lp = p
        } catch (e: Exception) {
        }
    }

    private fun removeOverlay() {
        view?.let {
            try {
                wm.removeView(it)
            } catch (e: Exception) {
            }
        }
        view = null
        lp = null
    }
}
